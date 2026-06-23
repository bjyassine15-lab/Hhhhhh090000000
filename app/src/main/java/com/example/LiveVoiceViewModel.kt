package com.example

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.TimeUnit

enum class Sender {
    USER, MODEL, SYSTEM
}

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val sender: Sender,
    val text: String,
    val timestamp: Long = System.currentTimeMillis()
)

class LiveVoiceViewModel : ViewModel() {

    private val TAG = "LiveVoiceViewModel"

    // Exposed States
    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _isConnected = MutableStateFlow(false)
    val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _isModelSpeaking = MutableStateFlow(false)
    val isModelSpeaking: StateFlow<Boolean> = _isModelSpeaking.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    // Configurable parameters (States for Jetpack Compose UI)
    var selectedVoice by mutableStateOf("Kore") // Puck, Charon, Fenrir, Kore, Aoede
    var systemInstruction by mutableStateOf("You are a helpful, fast voice assistant. Keep your responses natural, conversational, and extremely brief (typically 1 to 2 sentences maximum).")
    var inAppApiKey by mutableStateOf("")

    // Network and Media Variables
    private var client: OkHttpClient? = null
    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var appContext: android.content.Context? = null

    // Background Jobs
    private var recordingJob: Job? = null
    private var audioPlaybackJob: Job? = null

    // Thread-safe Audio Buffer Queue for playing back speech chunks smoothly
    private val audioPlaybackQueue = java.util.concurrent.LinkedBlockingQueue<ByteArray>()

    // Determine the active API key to use
    fun getEffectiveApiKey(): String {
        return inAppApiKey.trim().ifEmpty {
            try {
                BuildConfig.GEMINI_API_KEY
            } catch (e: Exception) {
                ""
            }
        }
    }

    fun startConversation(context: android.content.Context, hasRecordPermission: Boolean) {
        if (!hasRecordPermission) {
            _error.value = "Microphone recording permission is required to start the voice conversation."
            return
        }

        this.appContext = context.applicationContext

        val apiKey = getEffectiveApiKey()
        if (apiKey.isEmpty() || apiKey == "MY_GEMINI_API_KEY") {
            _error.value = "API Key not found. Please add your key in AI Studio Secrets OR paste it inside the Settings Panel."
            return
        }

        _error.value = null
        _messages.value = listOf(ChatMessage(sender = Sender.SYSTEM, text = "Starting secure connection to Gemini Live..."))

        viewModelScope.launch {
            try {
                connectWebSocket(apiKey)
                initAudioTrack()
            } catch (e: Exception) {
                Log.e(TAG, "Initialization failed", e)
                _error.value = "Connection initialization failed: ${e.message}"
                addMessage(Sender.SYSTEM, "Failed to start conversation.")
                cleanup()
            }
        }
    }

    private fun connectWebSocket(apiKey: String) {
        val okHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
        client = okHttpClient

        // Gemini Live bidirectional real-time WebSocket URL
        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1alpha.GenerativeService.BidiGenerateContent?key=$apiKey"
        val request = Request.Builder().url(url).build()

        webSocket = okHttpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                Log.d(TAG, "WebSocket Opened")
                _isConnected.value = true
                _error.value = null
                addMessage(Sender.SYSTEM, "Connected to Gemini Live!")

                // 1. Send BidiGenerateContentSetup Config
                sendSetupMessage(webSocket)

                // 2. Start capturing and uploading AudioRecord chunks
                startRecording()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleServerMessage(text)
            }

            override fun onMessage(webSocket: WebSocket, bytes: ByteString) {
                handleServerMessage(bytes.utf8())
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "WebSocket Closing: $code / $reason")
                _isConnected.value = false
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                Log.d(TAG, "WebSocket Closed: $code / $reason")
                _isConnected.value = false
                cleanup()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                Log.e(TAG, "WebSocket Failure", t)
                _isConnected.value = false
                _error.value = "WebSocket connection failed: ${t.localizedMessage ?: "Unknown error"}"
                addMessage(Sender.SYSTEM, "Connection lost.")
                cleanup()
            }
        })
    }

    private fun sendSetupMessage(ws: WebSocket) {
        try {
            val setupPayload = JSONObject().apply {
                put("setup", JSONObject().apply {
                    put("model", "models/gemini-3.1-flash-live-preview")
                    put("generationConfig", JSONObject().apply {
                        put("responseModalities", JSONArray().apply { put("AUDIO") })
                        put("speechConfig", JSONObject().apply {
                            put("voiceConfig", JSONObject().apply {
                                put("prebuiltVoiceConfig", JSONObject().apply {
                                    put("voiceName", selectedVoice)
                                })
                            })
                        })
                    })
                    if (systemInstruction.trim().isNotEmpty()) {
                        put("systemInstruction", JSONObject().apply {
                            put("parts", JSONArray().apply {
                                put(JSONObject().apply {
                                    put("text", systemInstruction)
                                })
                            })
                        })
                    }
                })
            }
            Log.d(TAG, "Sending Setup Frame: $setupPayload")
            ws.send(setupPayload.toString())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to create setup message", e)
        }
    }

    fun onManualTextInput(text: String) {
        if (text.trim().isEmpty()) return
        val ws = webSocket
        if (ws == null || !_isConnected.value) {
            _error.value = "Active connection required before sending messages."
            return
        }

        // Add user typed text to local chat transcript
        addMessage(Sender.USER, text)

        viewModelScope.launch(Dispatchers.IO) {
            try {
                // ClientContent turns representation matching Live WebSocket API
                val contentPayload = JSONObject().apply {
                    put("clientContent", JSONObject().apply {
                        put("turns", JSONArray().apply {
                            put(JSONObject().apply {
                                put("role", "user")
                                put("parts", JSONArray().apply {
                                    put(JSONObject().apply {
                                        put("text", text)
                                    })
                                })
                            })
                        })
                        put("turnComplete", true)
                    })
                }
                ws.send(contentPayload.toString())
            } catch (e: Exception) {
                Log.e(TAG, "Manual input send fail", e)
            }
        }
    }

    private fun handleServerMessage(jsonText: String) {
        try {
            val root = JSONObject(jsonText)

            // 1. Check if model interrupted (user spoke over model)
            if (root.has("serverContent")) {
                val serverContent = root.getJSONObject("serverContent")
                if (serverContent.optBoolean("interrupted", false)) {
                    Log.d(TAG, "Model speaking Interrupted by user activity!")
                    interruptPlayback()
                    return
                }

                // 2. Parse modelTurn (contains streaming text and speech inline data)
                if (serverContent.has("modelTurn")) {
                    val modelTurn = serverContent.getJSONObject("modelTurn")
                    if (modelTurn.has("parts")) {
                        val parts = modelTurn.getJSONArray("parts")
                        for (i in 0 until parts.length()) {
                            val part = parts.getJSONObject(i)

                            // Append model text subtitles if available
                            if (part.has("text")) {
                                val textValue = part.getString("text")
                                _messages.value = _messages.value.let { list ->
                                    val last = list.lastOrNull()
                                    if (last != null && last.sender == Sender.MODEL) {
                                        // Append text to existing continuous block
                                        list.dropLast(1) + last.copy(text = last.text + textValue)
                                    } else {
                                        list + ChatMessage(sender = Sender.MODEL, text = textValue)
                                    }
                                }
                            }

                            // Fetch raw binary sound data and queue it for playback
                            if (part.has("inlineData")) {
                                val inlineData = part.getJSONObject("inlineData")
                                val base64Data = inlineData.optString("data", "")
                                if (base64Data.isNotEmpty()) {
                                    val pcmData = Base64.decode(base64Data, Base64.NO_WRAP)
                                    audioPlaybackQueue.put(pcmData) // Thread-safe blocking queue insertion
                                }
                            }
                        }
                    }
                }

                if (serverContent.optBoolean("turnComplete", false)) {
                    Log.d(TAG, "Turn Completed")
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing server message", e)
        }
    }

    @SuppressLint("MissingPermission")
    private fun startRecording() {
        _isRecording.value = true
        recordingJob = viewModelScope.launch(Dispatchers.IO) {
            val sampleRate = 16000
            val channelConfig = AudioFormat.CHANNEL_IN_MONO
            val audioFormat = AudioFormat.ENCODING_PCM_16BIT
            val minBufSize = AudioRecord.getMinBufferSize(sampleRate, channelConfig, audioFormat)
            val bufferSize = (minBufSize * 2).coerceAtLeast(1024)

            try {
                val context = appContext
                val recorder = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S && context != null) {
                    val attributionContext = context.createAttributionContext("microphone")
                    AudioRecord.Builder()
                        .setAudioSource(MediaRecorder.AudioSource.MIC)
                        .setAudioFormat(
                            AudioFormat.Builder()
                                .setEncoding(audioFormat)
                                .setSampleRate(sampleRate)
                                .setChannelMask(channelConfig)
                                .build()
                        )
                        .setBufferSizeInBytes(bufferSize)
                        .setContext(attributionContext)
                        .build()
                } else {
                    AudioRecord(
                        MediaRecorder.AudioSource.MIC,
                        sampleRate,
                        channelConfig,
                        audioFormat,
                        bufferSize
                    )
                }
                audioRecord = recorder

                if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                    _error.value = "Failed to initialize microphone hardware. Check recording permissions."
                    _isRecording.value = false
                    return@launch
                }

                recorder.startRecording()
                val buffer = ByteArray(2048) // stable chunks (2048 bytes ~ 64ms)

                while (recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = recorder.read(buffer, 0, buffer.size)
                    if (read > 0) {
                        val chunk = buffer.copyOf(read)
                        val base64Data = Base64.encodeToString(chunk, Base64.NO_WRAP)

                        // RealtimeInput matching Gemini BiDi streaming API
                        val inputPayload = JSONObject().apply {
                            put("realtimeInput", JSONObject().apply {
                                put("mediaChunks", JSONArray().apply {
                                    put(JSONObject().apply {
                                        put("mimeType", "audio/pcm;rate=16000")
                                        put("data", base64Data)
                                    })
                                })
                            })
                        }
                        webSocket?.send(inputPayload.toString())
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Voice record error", e)
            } finally {
                _isRecording.value = false
            }
        }
    }

    private fun initAudioTrack() {
        val sampleRate = 24000 // Voice modality default output is 24kHz
        val channelConfig = AudioFormat.CHANNEL_OUT_MONO
        val audioFormat = AudioFormat.ENCODING_PCM_16BIT
        val minBufSize = AudioTrack.getMinBufferSize(sampleRate, channelConfig, audioFormat)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANT)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(audioFormat)
                    .setSampleRate(sampleRate)
                    .setChannelMask(channelConfig)
                    .build()
            )
            .setBufferSizeInBytes((minBufSize * 3).coerceAtLeast(2048))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack?.play()

        // Dedicated job playing back PCM chunks in sequence
        audioPlaybackJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                while (true) {
                    // Pull next PCM array, block if empty
                    val pcmData = audioPlaybackQueue.take()
                    _isModelSpeaking.value = true
                    audioTrack?.write(pcmData, 0, pcmData.size)

                    // Briefly check if there is an idle state in the playback queue
                    if (audioPlaybackQueue.isEmpty()) {
                        // Check after brief delay to prevent visual flickering on short gap
                        delay(200)
                        if (audioPlaybackQueue.isEmpty()) {
                            _isModelSpeaking.value = false
                        }
                    }
                }
            } catch (e: InterruptedException) {
                Log.d(TAG, "Audios playback loop stopped")
            } catch (e: Exception) {
                Log.e(TAG, "Playback error", e)
            } finally {
                _isModelSpeaking.value = false
            }
        }
    }

    private fun interruptPlayback() {
        audioPlaybackQueue.clear()
        _isModelSpeaking.value = false
        try {
            audioTrack?.apply {
                if (playState == AudioTrack.PLAYSTATE_PLAYING) {
                    pause()
                    flush()
                    play() // ready for next speech turn
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Interrupt flush failed", e)
        }
    }

    fun stopConversation() {
        addMessage(Sender.SYSTEM, "Conversation stopped.")
        cleanup()
    }

    private fun cleanup() {
        try {
            recordingJob?.cancel()
            recordingJob = null
        } catch (e: Exception) {}

        try {
            audioPlaybackJob?.cancel()
            audioPlaybackJob = null
        } catch (e: Exception) {}

        try {
            audioRecord?.apply {
                if (state == AudioRecord.STATE_INITIALIZED) {
                    stop()
                }
                release()
            }
            audioRecord = null
        } catch (e: Exception) {}

        try {
            audioTrack?.apply {
                if (state == AudioTrack.STATE_INITIALIZED) {
                    stop()
                    release()
                }
            }
            audioTrack = null
        } catch (e: Exception) {}

        webSocket?.close(1000, "User ended session")
        webSocket = null
        client = null

        audioPlaybackQueue.clear()
        _isConnected.value = false
        _isRecording.value = false
        _isModelSpeaking.value = false
    }

    private fun addMessage(sender: Sender, text: String) {
        _messages.value = _messages.value + ChatMessage(sender = sender, text = text)
    }

    override fun onCleared() {
        super.onCleared()
        cleanup()
    }
}
