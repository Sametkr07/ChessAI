import java.net.URL
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

fun sha256Hex(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            digest.update(buffer, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
}

android {
    namespace = "com.chessai.assistant"
    compileSdk = 35
    ndkVersion = "28.2.13676358"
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
    val expectedSha256 = "bf458f258f9d7662cd27fbf5444d4ec19e4d21baa2e13e501535d3c88c6babdd"
    inputs.property("chessModelSha256", expectedSha256)
    outputs.file(modelFile)
    doLast {
        if (modelFile.exists() && sha256Hex(modelFile) != expectedSha256) {
            modelFile.delete()
        }
        if (!modelFile.exists()) {
            modelFile.parentFile.mkdirs()
            val url = URL("https://huggingface.co/tuliovianna/chess-diagram-to-fen/resolve/main/modelo_cnn.onnx")
            url.openStream().use { input -> modelFile.outputStream().use { output -> input.copyTo(output) } }
        }
        check(modelFile.length() > 1_000_000L) { "Chess model download failed or file is incomplete" }
        check(sha256Hex(modelFile) == expectedSha256) {
            "ChessTal ONNX model SHA-256 mismatch; refusing to package an unverified model"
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
    val archive = layout.buildDirectory.file("downloads/stockfish-sf_19-source.tar.gz").get().asFile
    val extractDir = layout.buildDirectory.dir("stockfish-source").get().asFile
    val ndkVersion = "28.2.13676358"
    val buildSpec = "sf_19-arm64-universal-ndk-$ndkVersion-16kb"
    val markerFile = layout.buildDirectory.file("stockfish-build-metadata/arm64.txt").get().asFile
    val sdkRoot = File(
        System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME")
            ?: error("ANDROID_SDK_ROOT or ANDROID_HOME is required")
    )
    val toolchainBin = sdkRoot.resolve("ndk/$ndkVersion/toolchains/llvm/prebuilt/linux-x86_64/bin")

    inputs.property("stockfishBuildSpec", buildSpec)
    outputs.file(engineFile)
    outputs.file(markerFile)
    doLast {
        if (!engineFile.exists() || engineFile.length() < 50_000_000L ||
            !markerFile.exists() || markerFile.readText() != buildSpec
        ) {
            check(toolchainBin.isDirectory) {
                "Android NDK $ndkVersion was not found at $toolchainBin"
            }
            archive.parentFile.mkdirs()
            if (!archive.exists() || archive.length() < 1_000_000L) {
                archive.delete()
                URL("https://github.com/official-stockfish/Stockfish/archive/refs/tags/sf_19.tar.gz")
                    .openStream().use { input ->
                        archive.outputStream().use { output -> input.copyTo(output) }
                    }
            }
            check(archive.length() > 100_000L) {
                "Stockfish sf_19 source archive is incomplete (" + archive.length() + " bytes)"
            }
            println("Stockfish sf_19 source archive downloaded: " + archive.length() + " bytes")

            project.delete(extractDir)
            extractDir.mkdirs()
            project.exec {
                commandLine("tar", "-xzf", archive.absolutePath, "-C", extractDir.absolutePath)
            }
            val sourceDir = extractDir.walkTopDown().firstOrNull {
                it.isDirectory && it.name == "src" && it.resolve("Makefile").isFile
            } ?: error("Stockfish sf_19 source directory was not found")

            val currentPath = System.getenv("PATH") ?: ""
            project.exec {
                workingDir(sourceDir)
                environment("PATH", toolchainBin.absolutePath + File.pathSeparator + currentPath)
                commandLine(
                    "make",
                    "-j2",
                    "build",
                    "ARCH=arm64-universal",
                    "COMP=ndk",
                    "OBJCOPY=llvm-objcopy",
                    "STRIP=llvm-strip",
                    "EXTRALDFLAGS=-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
                )
            }
            project.exec {
                workingDir(sourceDir)
                environment("PATH", toolchainBin.absolutePath + File.pathSeparator + currentPath)
                commandLine("make", "strip", "ARCH=arm64-universal", "COMP=ndk", "STRIP=llvm-strip")
            }

            val binary = sourceDir.resolve("stockfish")
            check(binary.isFile && binary.length() > 50_000_000L) {
                "The 16 KB-aligned Stockfish ARM64 executable was not produced"
            }
            nativeDir.mkdirs()
            binary.copyTo(engineFile, overwrite = true)
            engineFile.setExecutable(true, false)
            markerFile.parentFile.mkdirs()
            markerFile.writeText(buildSpec)

            val license = extractDir.walkTopDown().firstOrNull {
                it.isFile && it.name == "Copying.txt"
            }
            if (license != null) {
                val licenseDir = layout.projectDirectory.dir("src/main/assets/licenses").asFile
                licenseDir.mkdirs()
                license.copyTo(licenseDir.resolve("Stockfish-Copying.txt"), overwrite = true)
            }
        }
    }
}
tasks.named("preBuild").configure { dependsOn(downloadStockfishAndroid) }
val buildStockfishX86_64Test by tasks.registering {
    // Android executes native binaries from nativeLibraryDir; app cache/data is noexec.
    // This test-only binary is packaged into debug APKs and never enters release APKs.
    val testNativeDir = layout.projectDirectory.dir("src/debug/jniLibs/x86_64").asFile
    val testBinary = testNativeDir.resolve("libstockfish.so")
    val extractDir = layout.buildDirectory.dir("stockfish-source").get().asFile
    val ndkVersion = "28.2.13676358"
    val sdkRoot = File(
        System.getenv("ANDROID_SDK_ROOT") ?: System.getenv("ANDROID_HOME")
            ?: error("ANDROID_SDK_ROOT or ANDROID_HOME is required")
    )
    val toolchainBin = sdkRoot.resolve("ndk/$ndkVersion/toolchains/llvm/prebuilt/linux-x86_64/bin")

    onlyIf { System.getenv("BUILD_STOCKFISH_X86_64_TEST") == "true" }
    inputs.property("stockfishTestBuildSpec", "sf_19-x86-64-universal-ndk-$ndkVersion-16kb")
    outputs.file(testBinary)
    dependsOn(downloadStockfishAndroid)
    doLast {
        check(toolchainBin.isDirectory) { "Android NDK $ndkVersion was not found at $toolchainBin" }
        val sourceDir = extractDir.walkTopDown().firstOrNull {
            it.isDirectory && it.name == "src" && it.resolve("Makefile").isFile
        } ?: error("Stockfish source directory was not found for x86_64 test build")
        val currentPath = System.getenv("PATH") ?: ""
        project.exec {
            workingDir(sourceDir)
            environment("PATH", toolchainBin.absolutePath + File.pathSeparator + currentPath)
            commandLine("make", "clean", "ARCH=arm64-universal", "COMP=ndk")
        }
        project.exec {
            workingDir(sourceDir)
            environment("PATH", toolchainBin.absolutePath + File.pathSeparator + currentPath)
            commandLine(
                "make",
                "-j2",
                "build",
                "ARCH=x86-64-universal",
                "COMP=ndk",
                "OBJCOPY=llvm-objcopy",
                "STRIP=llvm-strip",
                "EXTRALDFLAGS=-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
            )
        }
        project.exec {
            workingDir(sourceDir)
            environment("PATH", toolchainBin.absolutePath + File.pathSeparator + currentPath)
            commandLine("make", "strip", "ARCH=x86-64-universal", "COMP=ndk", "STRIP=llvm-strip")
        }
        val binary = sourceDir.resolve("stockfish")
        check(binary.isFile && binary.length() > 50_000_000L) {
            "The 16 KB-aligned Stockfish x86_64 test executable was not produced"
        }
        testNativeDir.mkdirs()
        binary.copyTo(testBinary, overwrite = true)
        testBinary.setExecutable(true, false)
    }
}

tasks.named("preBuild").configure { dependsOn(buildStockfishX86_64Test) }
