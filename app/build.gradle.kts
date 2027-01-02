import java.net.URL

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.chessai.assistant"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.chessai.assistant"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "0.8.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk {
            // Keep the ARM64 phone target and x86_64 CI emulators; drop unsupported 32-bit ABIs.
            abiFilters += listOf("arm64-v8a", "x86_64")
        }
    }

    val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
    if (!releaseKeystorePath.isNullOrBlank()) {
        signingConfigs {
            create("release") {
                storeFile = file(releaseKeystorePath)
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                    ?: error("ANDROID_KEYSTORE_PASSWORD is missing")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                    ?: error("ANDROID_KEY_ALIAS is missing")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: storePassword
            }
        }
    }
    buildTypes {
        getByName("release") {
            if (!releaseKeystorePath.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = false
        }
    }

    packaging { jniLibs { useLegacyPackaging = true } }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.32.0")
}

val downloadChessPieceModel by tasks.registering {
    val modelFile = layout.projectDirectory.file("src/main/assets/modelo_cnn.onnx").asFile
    outputs.file(modelFile)
    doLast {
        if (!modelFile.exists() || modelFile.length() < 1_000_000L) {
            modelFile.parentFile.mkdirs()
            val url = URL("https://huggingface.co/tuliovianna/chess-diagram-to-fen/resolve/main/modelo_cnn.onnx")
            url.openStream().use { input -> modelFile.outputStream().use { output -> input.copyTo(output) } }
            check(modelFile.length() > 1_000_000L) { "Chess model download failed or file is incomplete" }
        }
    }
}

tasks.named("preBuild").configure { dependsOn(downloadChessPieceModel) }

tasks.withType<Test>().configureEach {
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStandardStreams = true
    }
}


val downloadStockfishAndroid by tasks.registering {
    val nativeDir = layout.projectDirectory.dir("src/main/jniLibs/arm64-v8a").asFile
    val engineFile = nativeDir.resolve("libstockfish.so")
    val archive = layout.buildDirectory.file("downloads/stockfish-android-arm64-universal.tar.gz").get().asFile
    outputs.file(engineFile)
    doLast {
        if (!engineFile.exists() || engineFile.length() < 10_000_000L) {
            archive.parentFile.mkdirs()
            archive.delete()
            URL("https://github.com/official-stockfish/Stockfish/releases/download/sf_19/stockfish-android-arm64-universal.tar.gz").openStream().use { input ->
                archive.outputStream().use { output -> input.copyTo(output) }
            }
            check(archive.length() > 50_000_000L) { "Stockfish archive download incomplete" }
            val extractDir = layout.buildDirectory.dir("stockfish-extract").get().asFile
            project.delete(extractDir)
            extractDir.mkdirs()
            project.exec {
                commandLine("tar", "-xzf", archive.absolutePath, "-C", extractDir.absolutePath)
            }
            val binary = extractDir.walkTopDown().firstOrNull {
                it.isFile && (it.name == "stockfish-android-arm64-universal" || it.name == "stockfish")
            } ?: error("Stockfish Android executable not found in official archive")
            nativeDir.mkdirs()
            binary.copyTo(engineFile, overwrite = true)
            engineFile.setExecutable(true, false)
            val license = extractDir.walkTopDown().firstOrNull { it.isFile && it.name == "Copying.txt" }
            if (license != null) {
                val licenseDir = layout.projectDirectory.dir("src/main/assets/licenses").asFile
                licenseDir.mkdirs()
                license.copyTo(licenseDir.resolve("Stockfish-Copying.txt"), overwrite = true)
            }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(downloadStockfishAndroid) }
