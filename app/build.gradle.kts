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
        versionCode = 10
        versionName = "0.7.3"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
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
