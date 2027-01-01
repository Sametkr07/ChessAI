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
        versionCode = 13
        versionName = "0.8.1"
    }

    signingConfigs {
        create("release") {
            val keystorePath = providers.environmentVariable("ANDROID_KEYSTORE_PATH").orNull
            val keystorePassword = providers.environmentVariable("ANDROID_KEYSTORE_PASSWORD").orNull
            val keyAliasValue = providers.environmentVariable("ANDROID_KEY_ALIAS").orNull
            val keyPasswordValue = providers.environmentVariable("ANDROID_KEY_PASSWORD").orNull ?: keystorePassword
            if (keystorePath != null && keystorePassword != null && keyAliasValue != null && keyPasswordValue != null) {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = keyAliasValue
                keyPassword = keyPasswordValue
            }
        }
    }
    buildTypes {
        getByName("release") {
            signingConfig = signingConfigs.getByName("release")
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
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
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
