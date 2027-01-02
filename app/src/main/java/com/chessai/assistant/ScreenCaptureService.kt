package com.chessai.assistant

import android.app.Activity
import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.WindowManager
import java.io.PrintWriter
import java.io.StringWriter
import java.util.concurrent.atomic.AtomicInteger

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val framesSinceUpdate = AtomicInteger(0)
    private val processedFramesSinceUpdate = AtomicInteger(0)
    private var captureStartedAt = 0L
    private var previousCpuTimeMs = 0L
    private var previousStatsAtMs = 0L
    @Volatile private var boardStatus = "Satranç tahtası aranıyor…"
    private var lastDetectionAt = 0L
    private var pieceRecognizer: PieceRecognizer? = null
    @Volatile private var stockfishEngine: StockfishEngine? = null
    @Volatile private var analysisInProgress = false
    @Volatile private var lastAnalyzedFen: String? = null
    private var lastGrid: ChessboardDetector.BoardGrid? = null
    private var stableGridFrames = 0
    private var lastPlacement: String? = null
    private var stablePlacementFrames = 0
    @Volatile private var engineStatus = "Stockfish hazırlanıyor…"

    @Volatile private var stopping = false
    private var foregroundStarted = false
    private var sessionStarted = false
    private var displayManager: DisplayManager? = null
    private var displayListenerRegistered = false
    private var captureWidth = 0
    private var captureHeight = 0
    private var captureDensityDpi = 0

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            Log.i(TAG, "MediaProjection session stopped by the system or user")
            if (!stopping) stopSelf()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            requestCaptureResize(width, height, captureDensityDpi)
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit

        override fun onDisplayChanged(displayId: Int) {
            if (displayId != Display.DEFAULT_DISPLAY || stopping) return
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
            requestCaptureResize(metrics.widthPixels, metrics.heightPixels, metrics.densityDpi)
        }
    }

    private val statsUpdater = object : Runnable {
        override fun run() {
            if (stopping) return

            val now = SystemClock.elapsedRealtime()
            val elapsed = (now - captureStartedAt).coerceAtLeast(1L)
            val captureCount = framesSinceUpdate.getAndSet(0)
            val processedCount = processedFramesSinceUpdate.getAndSet(0)
            val captureFps = captureCount * 1000f / elapsed
            val processingFps = processedCount * 1000f / elapsed

            val cpuTime = Process.getElapsedCpuTime()
            val cpuElapsed = (cpuTime - previousCpuTimeMs).coerceAtLeast(0L)
            val wallElapsed = (now - previousStatsAtMs).coerceAtLeast(1L)
            val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
            val cpuPercent = (cpuElapsed * 100f / (wallElapsed * cores)).coerceIn(0f, 100f)
            val memoryMb = readProcessMemoryMb()
            val thermalStatus = readThermalStatus()

            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                .putFloat(KEY_CAPTURE_FPS, captureFps)
                .putFloat(KEY_PROCESSING_FPS, processingFps)
                .putFloat(KEY_PROCESS_CPU_PERCENT, cpuPercent)
                .putFloat(KEY_PROCESS_MEMORY_MB, memoryMb)
                .putString(KEY_THERMAL_STATUS, thermalStatus)
                .apply()

            try {
                updateNotification(
                    "Yakalama %.1f FPS • analiz %.1f • CPU %.0f%% • RAM %.0f MB • Isı %s".format(
                        captureFps, processingFps, cpuPercent, memoryMb, thermalStatus
                    )
                )
            } catch (error: Exception) {
                Log.w(TAG, "Unable to refresh capture notification", error)
            }

            captureStartedAt = now
            previousStatsAtMs = now
            previousCpuTimeMs = cpuTime
            handler.postDelayed(this, STATS_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (stopping) return START_NOT_STICKY

        // A MediaProjection consent result and MediaProjection instance are single-use
        // for virtual-display creation on Android 14+. Never consume a repeated Intent.
        if (projection != null || virtualDisplay != null || sessionStarted) {
            Log.i(TAG, "Ignoring duplicate screen-capture start request")
            publishCaptureState(if (virtualDisplay != null) STATE_RUNNING else STATE_STARTING)
            return START_NOT_STICKY
        }

        if (intent == null) {
            failCaptureStart(IllegalArgumentException("Ekran yakalama başlatma isteği eksik."), startId)
            return START_NOT_STICKY
        }

        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultCode != Activity.RESULT_OK || resultData == null) {
            failCaptureStart(SecurityException("Ekran yakalama izni alınmadı veya süresi doldu."), startId)
            return START_NOT_STICKY
        }

        publishCaptureState(STATE_STARTING)
        try {
            promoteToForeground()
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val newProjection = manager.getMediaProjection(resultCode, resultData)
                ?: throw SecurityException("Android MediaProjection oturumu oluşturulamadı.")
            projection = newProjection
            newProjection.registerCallback(projectionCallback, handler)
            startCapture()
            sessionStarted = true
            publishCaptureState(STATE_RUNNING)
            Log.i(TAG, "MediaProjection capture session started")
        } catch (error: Exception) {
            failCaptureStart(error, startId)
        }
        return START_NOT_STICKY
    }

    private fun promoteToForeground() {
        if (foregroundStarted) return
        val initial = buildNotification("Ekran akışı başlatılıyor…")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }
        foregroundStarted = true
    }

    private fun startCapture() {
        val metrics = readDisplayMetrics()
        captureWidth = metrics.widthPixels.coerceAtLeast(1)
        captureHeight = metrics.heightPixels.coerceAtLeast(1)
        captureDensityDpi = metrics.densityDpi.coerceAtLeast(1)
        persistCaptureDimensions()

        val worker = HandlerThread("ChessFrameProcessor")
        worker.uncaughtExceptionHandler = Thread.UncaughtExceptionHandler { _, error ->
            Log.e(TAG, "Uncaught frame-processing thread failure", error)
            failCapture(error)
        }
        worker.start()
        captureThread = worker
        val workerHandler = Handler(worker.looper)
        captureHandler = workerHandler

        val reader = ImageReader.newInstance(
            captureWidth,
            captureHeight,
            android.graphics.PixelFormat.RGBA_8888,
            MAX_IMAGE_COUNT
        )
        imageReader = reader
        reader.setOnImageAvailableListener({ source -> handleImageAvailable(source) }, workerHandler)

        val manager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        displayManager = manager
        manager.registerDisplayListener(displayListener, workerHandler)
        displayListenerRegistered = true

        virtualDisplay = projection?.createVirtualDisplay(
            "ChessAI-LiveScreen",
            captureWidth,
            captureHeight,
            captureDensityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            workerHandler
        ) ?: throw IllegalStateException("Android sanal ekranı oluşturamadı.")

        captureStartedAt = SystemClock.elapsedRealtime()
        previousStatsAtMs = captureStartedAt
        previousCpuTimeMs = Process.getElapsedCpuTime()
        handler.postDelayed(statsUpdater, STATS_INTERVAL_MS)
        updateNotification("Ekran akışı etkin • satranç tahtası aranıyor")

        Thread({
            val engine = StockfishEngine(applicationContext)
            try {
                val status = engine.startAndCheck()
                if (stopping) {
                    engine.close()
                    return@Thread
                }
                val testMove = if (status == "Stockfish 19 hazır") {
                    engine.analyze(
                        "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1",
                        8
                    )
                } else null

                if (stopping) {
                    engine.close()
                    return@Thread
                }

                engineStatus = when {
                    testMove != null -> "Stockfish 19 hazır • test: $testMove"
                    status == "Stockfish 19 hazır" -> "Stockfish öz testi başarısız; motor kullanıma açılmadı."
                    else -> status
                }
                if (!stopping) {
                    getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                        .putString("engine_status", engineStatus)
                        .putBoolean("engine_ready", testMove != null)
                        .apply()
                    sendAnalysisUpdated()
                }

                if (testMove == null || stopping) {
                    engine.close()
                } else {
                    stockfishEngine = engine
                }
            } catch (error: Exception) {
                Log.e(TAG, "Stockfish startup failed while screen capture was starting", error)
                engine.close()
                if (!stopping) {
                    engineStatus = "Stockfish başlatılamadı: ${error.javaClass.simpleName}"
                    getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                        .putString("engine_status", engineStatus)
                        .putBoolean("engine_ready", false)
                        .apply()
                    sendAnalysisUpdated()
                }
            }
        }, "StockfishStartup").start()
    }

    private fun readDisplayMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        return metrics
    }

    private fun handleImageAvailable(reader: ImageReader) {
        if (stopping) return
        val image = try {
            reader.acquireLatestImage()
        } catch (error: Exception) {
            Log.e(TAG, "ImageReader.acquireLatestImage failed", error)
            boardStatus = "Ekran karesi alınamadı: ${error.javaClass.simpleName}"
            return
        } ?: return

        try {
            framesSinceUpdate.incrementAndGet()
            val now = SystemClock.elapsedRealtime()
            if (now - lastDetectionAt >= DETECTION_INTERVAL_MS) {
                lastDetectionAt = now
                processedFramesSinceUpdate.incrementAndGet()
                val screenFrame = ScreenFrame.fromImage(image)
                val grid = ChessboardDetector.detect(screenFrame)
                boardStatus = if (grid != null) {
                    processDetectedBoard(screenFrame, grid, System.currentTimeMillis())
                } else {
                    resetBoardState(System.currentTimeMillis())
                    "Satranç tahtası bulunamadı"
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Screen frame processing failed", error)
            boardStatus = "Görüntü işleme hatası: ${error.javaClass.simpleName}"
            clearDisplayedMove("Görüntü işleme güvenilir değil; eski hamle gösterilmiyor.")
        } finally {
            try {
                image.close()
            } catch (error: Exception) {
                Log.w(TAG, "Unable to close acquired Image", error)
            }
        }
    }

    private fun requestCaptureResize(width: Int, height: Int, densityDpi: Int) {
        if (width <= 0 || height <= 0 || densityDpi <= 0 || stopping) return
        val workerHandler = captureHandler ?: return
        workerHandler.post {
            if (stopping) return@post
            val display = virtualDisplay ?: return@post
            if (width == captureWidth && height == captureHeight && densityDpi == captureDensityDpi) {
                return@post
            }

            val resizedReader = try {
                ImageReader.newInstance(
                    width,
                    height,
                    android.graphics.PixelFormat.RGBA_8888,
                    MAX_IMAGE_COUNT
                )
            } catch (error: Exception) {
                failCapture(error)
                return@post
            }
            resizedReader.setOnImageAvailableListener(
                { source -> handleImageAvailable(source) },
                workerHandler
            )

            val previousReader = imageReader
            try {
                display.resize(width, height, densityDpi)
                display.setSurface(resizedReader.surface)
                imageReader = resizedReader
                captureWidth = width
                captureHeight = height
                captureDensityDpi = densityDpi
                persistCaptureDimensions()

                previousReader?.setOnImageAvailableListener(null, null)
                previousReader?.close()
                resetBoardState(System.currentTimeMillis())
                boardStatus = "Ekran boyutu değişti • tahta yeniden aranıyor"
                Log.i(TAG, "Capture surface resized to ${width}x${height} @ ${densityDpi}dpi")
            } catch (error: Exception) {
                resizedReader.setOnImageAvailableListener(null, null)
                try {
                    resizedReader.close()
                } catch (closeError: Exception) {
                    Log.w(TAG, "Unable to close failed resized ImageReader", closeError)
                }
                Log.e(TAG, "Unable to resize MediaProjection surface", error)
                failCapture(error)
            }
        }
    }

    private fun persistCaptureDimensions() {
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putInt(KEY_CAPTURE_WIDTH, captureWidth)
            .putInt(KEY_CAPTURE_HEIGHT, captureHeight)
            .putInt(KEY_CAPTURE_DENSITY_DPI, captureDensityDpi)
            .apply()
    }

    private fun readProcessMemoryMb(): Float {
        return try {
            Debug.getPss() / 1024f
        } catch (error: Exception) {
            Log.w(TAG, "Unable to read process memory usage", error)
            -1f
        }
    }

    private fun readThermalStatus(): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "n/a"
        return try {
            val powerManager = getSystemService(PowerManager::class.java)
            when (powerManager.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "normal"
                PowerManager.THERMAL_STATUS_LIGHT -> "light"
                PowerManager.THERMAL_STATUS_MODERATE -> "moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "critical"
                PowerManager.THERMAL_STATUS_EMERGENCY -> "emergency"
                PowerManager.THERMAL_STATUS_SHUTDOWN -> "shutdown"
                else -> "unknown"
            }
        } catch (error: Exception) {
            Log.w(TAG, "Unable to read device thermal status", error)
            "unknown"
        }
    }

    /**
     * Geometry must be stable across two independent scans before the classifier
     * is even invoked. This keeps board localization testable on its own and
     * prevents uncertain geometry from contaminating all 64 square crops.
     */
    private fun processDetectedBoard(
        frame: ScreenFrame,
        grid: ChessboardDetector.BoardGrid,
        now: Long
    ): String {
        val previousGrid = lastGrid
        stableGridFrames = if (previousGrid != null && grid.isStableWith(previousGrid)) {
            stableGridFrames + 1
        } else {
            1
        }
        lastGrid = grid

        val prefs = getSharedPreferences("chess_analysis", MODE_PRIVATE)
        prefs.edit()
            .putBoolean("grid_detected", true)
            .putFloat("grid_confidence", grid.confidence)
            .putString("grid_method", grid.method.name)
            .putString("grid_x_lines", grid.xLines.joinToString(","))
            .putString("grid_y_lines", grid.yLines.joinToString(","))
            .putLong("updated_at", now)
            .apply()

        if (stableGridFrames < 2) {
            lastPlacement = null
            stablePlacementFrames = 0
            lastAnalyzedFen = null
            clearDisplayedMove("Tahta sınırları doğrulanıyor; eski hamle gösterilmiyor.")
            prefs.edit().putBoolean("stable", false).putBoolean("valid", false).apply()
            sendAnalysisUpdated()
            return "8×8 tahta bulundu • sınırlar doğrulanıyor • %.0f%%".format(grid.confidence * 100f)
        }

        val recognizer = pieceRecognizer
            ?: PieceRecognizer(applicationContext).also { pieceRecognizer = it }
        val result = recognizer.recognize(frame, grid)
        if (result == null) {
            lastPlacement = null
            stablePlacementFrames = 0
            lastAnalyzedFen = null
            clearDisplayedMove("Model çıktısı doğrulanamadı; hamle gösterilmiyor.")
            prefs.edit().putBoolean("valid", false).putBoolean("stable", false).apply()
            sendAnalysisUpdated()
            return "Tahta doğrulandı • taş modeli çıktısı okunamadı"
        }

        val whiteAtBottom = getSharedPreferences("chess_settings", MODE_PRIVATE)
            .getBoolean("white_at_bottom", true)
        val normalizedPlacement = BoardOrientationNormalizer.normalize(result.placement, whiteAtBottom)
        val validation = if (normalizedPlacement != null) {
            BoardPositionValidator.validate(normalizedPlacement)
        } else {
            BoardPositionValidator.Validation(false, "Eksik veya belirsiz taş tanıma")
        }

        stablePlacementFrames = if (validation.valid && normalizedPlacement == lastPlacement) {
            stablePlacementFrames + 1
        } else if (validation.valid) {
            1
        } else {
            0
        }
        lastPlacement = if (validation.valid) normalizedPlacement else null
        val stable = validation.valid && stableGridFrames >= 2 && stablePlacementFrames >= 2

        prefs.edit()
            .putString("placement", normalizedPlacement)
            .putString("validation", validation.reason)
            .putBoolean("valid", validation.valid)
            .putBoolean("stable", stable)
            .putInt("recognized", result.recognized)
            .putFloat("confidence", result.meanConfidence)
            .putFloat("minimum_confidence", result.minimumConfidence)
            .putLong("updated_at", now)
            .apply()

        if (!stable) {
            clearDisplayedMove("Tahta/taş yerleşimi doğrulanıyor; eski hamle gösterilmiyor.")
        }
        sendAnalysisUpdated()

        if (stable) {
            normalizedPlacement?.let { requestPositionAnalysis(it) }
            return "Tahta doğrulandı • ${result.recognized}/64 taş • ızgara %.0f%%".format(grid.confidence * 100f)
        }
        if (validation.valid) {
            return "Tahta bulundu • ardışık konum doğrulaması bekleniyor • ${result.recognized}/64"
        }
        return "Tahta bulundu • ${result.recognized}/64 • Güveni düşük: ${result.uncertainSquares.joinToString()}"
    }

    private fun resetBoardState(now: Long) {
        lastGrid = null
        stableGridFrames = 0
        lastPlacement = null
        stablePlacementFrames = 0
        lastAnalyzedFen = null
        getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
            .remove("placement")
            .remove("validation")
            .remove("best_move")
            .remove("recognized")
            .remove("confidence")
            .remove("minimum_confidence")
            .remove("grid_confidence")
            .remove("grid_method")
            .remove("grid_x_lines")
            .remove("grid_y_lines")
            .putBoolean("grid_detected", false)
            .putBoolean("valid", false)
            .putBoolean("stable", false)
            .putLong("updated_at", now)
            .putString("move_status", "Tahta aranıyor; geçerli konum bulunamadı.")
            .apply()
        sendAnalysisUpdated()
    }

    private fun clearDisplayedMove(status: String) {
        getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
            .remove("best_move")
            .putString("move_status", status)
            .apply()
    }

    private fun sendAnalysisUpdated() {
        sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
    }

    private fun requestPositionAnalysis(placement: String) {
        if (stopping) return
        val prefs = getSharedPreferences("chess_analysis", MODE_PRIVATE)
        val metadata = getSharedPreferences("chess_settings", MODE_PRIVATE)
            .getString("fen_metadata", "").orEmpty()
        val fen = FenBuilder.build(placement, metadata)
        if (fen == null) {
            prefs.edit().remove("best_move")
                .putString("move_status", "Geçerli tam FEN için oyun bilgilerini gir veya düzelt.").apply()
            sendAnalysisUpdated()
            return
        }
        if (fen == lastAnalyzedFen || analysisInProgress) return
        val engine = stockfishEngine
        if (engine == null) {
            prefs.edit().putString("move_status", "Stockfish hazırlanıyor…").apply()
            return
        }
        analysisInProgress = true
        lastAnalyzedFen = fen
        prefs.edit().remove("best_move")
            .putString("move_status", "Konum Stockfish tarafından analiz ediliyor…").apply()
        sendAnalysisUpdated()
        Thread({
            try {
                val move = engine.analyze(fen, 12)
                val currentPlacement = prefs.getString("placement", null)
                val currentIsStable = prefs.getBoolean("stable", false)
                val currentMetadata = getSharedPreferences("chess_settings", MODE_PRIVATE)
                    .getString("fen_metadata", "").orEmpty()
                val currentFen = currentPlacement?.takeIf { currentIsStable }
                    ?.let { FenBuilder.build(it, currentMetadata) }
                val resultStillMatchesPosition = currentFen == fen
                if (!stopping && resultStillMatchesPosition && move != null) {
                    prefs.edit().putString("best_move", move)
                        .putString("move_status", "Stockfish önerisi • derinlik 12").apply()
                } else if (!stopping && resultStillMatchesPosition) {
                    lastAnalyzedFen = null
                    prefs.edit().remove("best_move")
                        .putString("move_status", "Bu konum için hamle üretilemedi; FEN bilgilerini kontrol et.").apply()
                }
            } catch (error: Exception) {
                Log.e(TAG, "Stockfish position analysis failed", error)
                lastAnalyzedFen = null
                if (!stopping) {
                    prefs.edit().remove("best_move")
                        .putString("move_status", "Analiz sırasında hata oluştu: ${error.javaClass.simpleName}")
                        .apply()
                }
            } finally {
                analysisInProgress = false
                if (!stopping) sendAnalysisUpdated()
            }
        }, "StockfishPositionAnalysis").start()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Chess screen capture", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setContentTitle("Chess AI Assistant")
            .setContentText(message).setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true).build()
    }

    private fun updateNotification(message: String) {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification(message))
    }

    override fun onDestroy() {
        stopping = true
        handler.removeCallbacks(statsUpdater)

        if (displayListenerRegistered) {
            try {
                displayManager?.unregisterDisplayListener(displayListener)
            } catch (error: Exception) {
                Log.w(TAG, "Unable to unregister display listener", error)
            } finally {
                displayListenerRegistered = false
            }
        }
        displayManager = null

        try {
            virtualDisplay?.release()
        } catch (error: Exception) {
            Log.w(TAG, "Unable to release VirtualDisplay", error)
        }
        virtualDisplay = null

        val readerToClose = imageReader
        imageReader = null
        try {
            readerToClose?.setOnImageAvailableListener(null, null)
        } catch (error: Exception) {
            Log.w(TAG, "Unable to detach ImageReader listener", error)
        }

        val oldProjection = projection
        projection = null
        if (oldProjection != null) {
            try {
                oldProjection.unregisterCallback(projectionCallback)
            } catch (error: Exception) {
                Log.w(TAG, "Unable to unregister MediaProjection callback", error)
            }
            try {
                oldProjection.stop()
            } catch (error: Exception) {
                Log.w(TAG, "Unable to stop MediaProjection", error)
            }
        }

        val worker = captureThread
        val workerHandler = captureHandler
        captureThread = null
        captureHandler = null
        if (worker != null && workerHandler != null) {
            val cleanupPosted = workerHandler.post {
                try {
                    readerToClose?.close()
                } catch (error: Exception) {
                    Log.w(TAG, "Unable to close ImageReader", error)
                }
                try {
                    pieceRecognizer?.close()
                } catch (error: Exception) {
                    Log.e(TAG, "Unable to close ONNX recognizer", error)
                } finally {
                    pieceRecognizer = null
                }
                worker.quitSafely()
            }
            if (!cleanupPosted) {
                worker.quitSafely()
                Thread({
                    try {
                        worker.join()
                    } catch (error: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@Thread
                    }
                    try {
                        readerToClose?.close()
                    } catch (error: Exception) {
                        Log.w(TAG, "Fallback ImageReader cleanup failed", error)
                    }
                    try {
                        pieceRecognizer?.close()
                    } catch (error: Exception) {
                        Log.e(TAG, "Fallback ONNX cleanup failed", error)
                    } finally {
                        pieceRecognizer = null
                    }
                }, "ChessCaptureCleanup").start()
            }
        } else {
            try {
                readerToClose?.close()
            } catch (error: Exception) {
                Log.w(TAG, "Unable to close ImageReader without worker", error)
            }
            try {
                pieceRecognizer?.close()
            } catch (error: Exception) {
                Log.e(TAG, "Unable to close ONNX recognizer without worker", error)
            } finally {
                pieceRecognizer = null
            }
        }

        val engine = stockfishEngine
        stockfishEngine = null
        if (engine != null) {
            Thread({
                try {
                    engine.close()
                } catch (error: Exception) {
                    Log.e(TAG, "Unable to close Stockfish engine", error)
                }
            }, "ChessEngineCleanup").start()
        }

        val state = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
            .getString(KEY_CAPTURE_STATE, null)
        if (state != STATE_FAILED) publishCaptureState(STATE_STOPPED)
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        Log.i(TAG, "ScreenCaptureService destroyed; capture resources released")
        super.onDestroy()
    }

    private fun failCaptureStart(error: Exception, startId: Int) {
        stopping = true
        Log.e(
            TAG,
            "Screen capture startup failed (sdk=${Build.VERSION.SDK_INT}, targetSdk=${applicationInfo.targetSdkVersion}, manufacturer=${Build.MANUFACTURER}, device=${Build.DEVICE})",
            error
        )
        publishCaptureFailure(error)
        stopForeground(STOP_FOREGROUND_REMOVE)
        foregroundStarted = false
        stopSelfResult(startId)
    }

    private fun failCapture(error: Throwable) {
        if (stopping) return
        stopping = true
        Log.e(TAG, "Screen capture session failed", error)
        val exception = if (error is Exception) error else IllegalStateException(error)
        publishCaptureFailure(exception)
        stopSelf()
    }

    private fun publishCaptureFailure(error: Exception) {
        val stack = StringWriter().also { writer ->
            error.printStackTrace(PrintWriter(writer))
        }.toString()
        val reason = "${error.javaClass.simpleName}: ${error.message ?: "Ayrıntı yok"}"
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_CAPTURE_STATE, STATE_FAILED)
            .putString(KEY_CAPTURE_ERROR, reason)
            .putString(KEY_CAPTURE_STACKTRACE, stack.take(MAX_STACKTRACE_LENGTH))
            .putString(
                KEY_CAPTURE_DIAGNOSTICS,
                "sdk=${Build.VERSION.SDK_INT}; targetSdk=${applicationInfo.targetSdkVersion}; manufacturer=${Build.MANUFACTURER}; device=${Build.DEVICE}"
            )
            .apply()
        sendCaptureStateBroadcast(STATE_FAILED, reason)
    }

    private fun publishCaptureState(state: String) {
        val editor = getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_CAPTURE_STATE, state)
        if (state == STATE_STARTING || state == STATE_RUNNING) {
            editor.remove(KEY_CAPTURE_ERROR).remove(KEY_CAPTURE_STACKTRACE)
        }
        editor.apply()
        sendCaptureStateBroadcast(state, null)
    }

    private fun sendCaptureStateBroadcast(state: String, error: String?) {
        val intent = Intent(ACTION_STATE_CHANGED)
            .setPackage(packageName)
            .putExtra(EXTRA_STATE, state)
        if (error != null) intent.putExtra(EXTRA_ERROR, error)
        sendBroadcast(intent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ChessAI.ScreenCaptureService"
        private const val PREFERENCES = "chess_analysis"
        private const val MAX_IMAGE_COUNT = 3
        private const val MAX_STACKTRACE_LENGTH = 16_000
        private const val CLEANUP_JOIN_TIMEOUT_MS = 3_000L
        private const val STATS_INTERVAL_MS = 5_000L

        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val ACTION_STOP = "com.chessai.assistant.STOP_CAPTURE"
        const val ACTION_ANALYSIS_UPDATED = "com.chessai.assistant.ANALYSIS_UPDATED"
        const val ACTION_STATE_CHANGED = "com.chessai.assistant.CAPTURE_STATE_CHANGED"
        const val EXTRA_STATE = "capture_state"
        const val EXTRA_ERROR = "capture_error"

        const val KEY_CAPTURE_STATE = "capture_state"
        const val KEY_CAPTURE_ERROR = "capture_error"
        const val KEY_CAPTURE_STACKTRACE = "capture_error_stacktrace"
        const val KEY_CAPTURE_DIAGNOSTICS = "capture_diagnostics"
        const val KEY_CAPTURE_WIDTH = "capture_width"
        const val KEY_CAPTURE_HEIGHT = "capture_height"
        const val KEY_CAPTURE_DENSITY_DPI = "capture_density_dpi"
        const val KEY_CAPTURE_FPS = "capture_fps"
        const val KEY_PROCESSING_FPS = "processing_fps"
        const val KEY_PROCESS_CPU_PERCENT = "process_cpu_percent"
        const val KEY_PROCESS_MEMORY_MB = "process_memory_mb"
        const val KEY_THERMAL_STATUS = "thermal_status"

        const val STATE_STARTING = "starting"
        const val STATE_RUNNING = "running"
        const val STATE_FAILED = "failed"
        const val STATE_STOPPED = "stopped"

        private const val DETECTION_INTERVAL_MS = 1_500L
        private const val CHANNEL_ID = "chess_capture"
        private const val NOTIFICATION_ID = 1002
    }
}
