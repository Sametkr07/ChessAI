package com.chessai.assistant

import android.content.Context
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.TimeUnit

/** Stockfish runs as a separate UCI process. Call methods off the main thread. */
class StockfishEngine(context: Context) : AutoCloseable {
    private val executable = File(context.applicationInfo.nativeLibraryDir, "libstockfish.so")
    private var process: Process? = null
    private var input: BufferedWriter? = null
    private var output: BufferedReader? = null

    @Synchronized
    fun startAndCheck(): String {
        if (!executable.exists()) return "Stockfish dosyası bulunamadı"
        if (process?.isAlive == true) return "Stockfish 19 hazır"
        return try {
            val started = ProcessBuilder(executable.absolutePath).redirectErrorStream(true).start()
            process = started
            input = BufferedWriter(OutputStreamWriter(started.outputStream))
            output = BufferedReader(InputStreamReader(started.inputStream))
            send("uci")
            if (!readUntil("uciok", 12)) throw IllegalStateException("UCI başlatma yanıtı alınamadı")
            send("isready")
            if (!readUntil("readyok", 8)) throw IllegalStateException("Stockfish hazır yanıtı vermedi")
            "Stockfish 19 hazır"
        } catch (error: Exception) {
            close()
            "Stockfish başlatılamadı: ${error.message ?: "bilinmeyen hata"}"
        }
    }

    @Synchronized
    fun analyze(fen: String, depth: Int = 12): String? {
        if (startAndCheck() != "Stockfish 19 hazır") return null
        if (fen.trim().split(Regex("\\s+")).size != 6) return null
        return try {
            send("ucinewgame")
            send("position fen $fen")
            send("go depth ${depth.coerceIn(8, 18)}")
            var best: String? = null
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12)
            while (System.nanoTime() < deadline) {
                val line = output?.readLine() ?: break
                if (line.startsWith("bestmove ")) {
                    best = line.split(Regex("\\s+")).getOrNull(1)
                    break
                }
            }
            if (best == null) send("stop")
            best?.takeIf { it.matches(Regex("[a-h][1-8][a-h][1-8][qrbn]?")) }
        } catch (_: Exception) {
            close()
            null
        }
    }

    private fun send(command: String) {
        input?.apply { write(command); newLine(); flush() }
            ?: throw IllegalStateException("UCI giriş kanalı kapalı")
    }

    private fun readUntil(expected: String, timeoutSeconds: Long): Boolean {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(timeoutSeconds)
        while (System.nanoTime() < deadline) {
            val line = output?.readLine() ?: return false
            if (line.trim() == expected) return true
        }
        return false
    }

    @Synchronized
    override fun close() {
        try { input?.write("quit\\n"); input?.flush() } catch (_: Exception) { }
        try { process?.destroy() } catch (_: Exception) { }
        process = null
        input = null
        output = null
    }
}
