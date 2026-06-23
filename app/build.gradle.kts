import java.net.URL
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.BufferedInputStream
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipInputStream
import java.util.zip.ZipEntry

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.kotlin.compose)
  alias(libs.plugins.google.devtools.ksp)
  alias(libs.plugins.roborazzi)
  alias(libs.plugins.secrets)
}

android {
  namespace = "com.example"
  compileSdk { version = release(36) { minorApiLevel = 1 } }

  defaultConfig {
    applicationId = "com.aistudio.geminilivevoice.voicb"
    minSdk = 24
    targetSdk = 36
    versionCode = 1
    versionName = "1.0"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    create("release") {
      val keystorePath = System.getenv("KEYSTORE_PATH") ?: "${rootDir}/my-upload-key.jks"
      storeFile = file(keystorePath)
      storePassword = System.getenv("STORE_PASSWORD")
      keyAlias = "upload"
      keyPassword = System.getenv("KEY_PASSWORD")
    }
    create("debugConfig") {
      storeFile = file("${rootDir}/debug.keystore")
      storePassword = "android"
      keyAlias = "androiddebugkey"
      keyPassword = "android"
    }
  }

  buildTypes {
    release {
      isCrunchPngs = false
      isMinifyEnabled = false
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
      signingConfig = signingConfigs.getByName("release")
    }
    debug {
      signingConfig = signingConfigs.getByName("debugConfig")
    }
  }
  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_11
    targetCompatibility = JavaVersion.VERSION_11
  }
  buildFeatures {
    compose = true
    buildConfig = true
  }
  testOptions { unitTests { isIncludeAndroidResources = true } }
}

// Configure the Secrets Gradle Plugin to use .env and .env.example files
// to match the convention used in Web projects.
secrets {
  propertiesFileName = ".env"
  defaultPropertiesFileName = ".env.example"
}

// Some unused dependencies are commented out below instead of being removed.
// This makes it easy to add them back in the future if needed.
dependencies {
  implementation(platform(libs.androidx.compose.bom))
  implementation(platform(libs.firebase.bom))
  implementation(libs.accompanist.permissions)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.camera.camera2)
  implementation(libs.androidx.camera.core)
  implementation(libs.androidx.camera.lifecycle)
  implementation(libs.androidx.camera.view)
  implementation(libs.androidx.compose.material.icons.core)
  implementation(libs.androidx.compose.material.icons.extended)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.graphics)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.core.ktx)
  // implementation(libs.androidx.datastore.preferences)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  // implementation(libs.androidx.navigation.compose)
  implementation(libs.androidx.room.ktx)
  implementation(libs.androidx.room.runtime)
  implementation(libs.coil.compose)
  implementation(libs.converter.moshi)
  implementation(libs.firebase.ai)
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.coroutines.core)
  implementation(libs.logging.interceptor)
  implementation(libs.moshi.kotlin)
  implementation(libs.okhttp)
  // implementation(libs.play.services.location)
  implementation(libs.retrofit)
  implementation("com.google.mlkit:barcode-scanning:17.3.0")
  implementation("androidx.constraintlayout:constraintlayout-compose:1.1.0")
  testImplementation(libs.androidx.compose.ui.test.junit4)
  testImplementation(libs.androidx.core)
  testImplementation(libs.androidx.junit)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
  testImplementation(libs.robolectric)
  testImplementation(libs.roborazzi)
  testImplementation(libs.roborazzi.compose)
  testImplementation(libs.roborazzi.junit.rule)
  androidTestImplementation(platform(libs.androidx.compose.bom))
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.espresso.core)
  androidTestImplementation(libs.androidx.junit)
  androidTestImplementation(libs.androidx.runner)
  debugImplementation(libs.androidx.compose.ui.test.manifest)
  debugImplementation(libs.androidx.compose.ui.tooling)
  "ksp"(libs.androidx.room.compiler)
  "ksp"(libs.moshi.kotlin.codegen)
}

tasks.register("downloadAndMergeGitHub") {
    doLast {
        val zipUrl = URL("https://github.com/bjyassine15-lab/Hhhhhh09/archive/refs/heads/main.zip")
        val tempZip = file("${project.layout.buildDirectory.get().asFile}/tmp/repo.zip")
        tempZip.parentFile.mkdirs()
        println("Downloading zip from $zipUrl ...")
        
        var input: InputStream? = null
        var output: OutputStream? = null
        try {
            input = zipUrl.openStream()
            output = FileOutputStream(tempZip)
            val buffer = ByteArray(4096)
            var bytesRead = input.read(buffer)
            while (bytesRead != -1) {
                output.write(buffer, 0, bytesRead)
                bytesRead = input.read(buffer)
            }
        } finally {
            input?.close()
            output?.close()
        }
        
        println("Downloaded to ${tempZip.absolutePath}. Unzipping...")
        
        val destDir = file("${project.layout.buildDirectory.get().asFile}/tmp/unzipped")
        destDir.deleteRecursively()
        destDir.mkdirs()
        
        var zipInput: ZipInputStream? = null
        try {
            zipInput = ZipInputStream(FileInputStream(tempZip))
            var entry: ZipEntry? = zipInput.nextEntry
            while (entry != null) {
                val outFile = file("${destDir}/${entry.name}")
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile.mkdirs()
                    var entryOutput: OutputStream? = null
                    try {
                        entryOutput = FileOutputStream(outFile)
                        val buffer = ByteArray(4096)
                        var bytesRead = zipInput.read(buffer)
                        while (bytesRead != -1) {
                            entryOutput.write(buffer, 0, bytesRead)
                            bytesRead = zipInput.read(buffer)
                        }
                    } finally {
                        entryOutput?.close()
                    }
                }
                zipInput.closeEntry()
                entry = zipInput.nextEntry
            }
        } finally {
            zipInput?.close()
        }
        
        println("Unzipped successfully. Merging files...")
        
        val extractedRoot = file("${destDir}/Hhhhhh09-main")
        if (extractedRoot.exists()) {
            val srcMainJava = file("${project.projectDir}/src/main/java")
            val extractedJava = file("${extractedRoot}/app/src/main/java")
            if (extractedJava.exists()) {
                println("Copying Java/Kotlin files from $extractedJava to $srcMainJava")
                extractedJava.copyRecursively(srcMainJava, overwrite = true)
            }
            
            val srcMainRes = file("${project.projectDir}/src/main/res")
            val extractedRes = file("${extractedRoot}/app/src/main/res")
            if (extractedRes.exists()) {
                println("Copying resources from $extractedRes to $srcMainRes")
                extractedRes.copyRecursively(srcMainRes, overwrite = true)
            }
            
            val manifestFile = file("${project.projectDir}/src/main/AndroidManifest.xml")
            val extractedManifest = file("${extractedRoot}/app/src/main/AndroidManifest.xml")
            if (extractedManifest.exists()) {
                println("Copying AndroidManifest.xml")
                extractedManifest.copyTo(manifestFile, overwrite = true)
            }
        } else {
            println("Error: Extracted root 'Hhhhhh09-main' not found!")
        }
        
        println("Merge completed successfully!")
    }
}



