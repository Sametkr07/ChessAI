package com.chessai.assistant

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
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.WindowManager
import java.util.concurrent.atomic.AtomicInteger

class ScreenCaptureService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val handler = Handler(Looper.getMainLooper())
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private val framesSinceUpdate = AtomicInteger(0)
    private var captureStartedAt = 0L
    @Volatile private var boardStatus = "Satranç tahtası aranıyor…"
    private var lastDetectionAt = 0L
    private var pieceRecognizer: PieceRecognizer? = null
    @Volatile private var stockfishEngine: StockfishEngine? = null
    @Volatile private var analysisInProgress = false
    @Volatile private var lastAnalyzedFen: String? = null
    private var lastPlacement: String? = null
    private var stablePlacementFrames = 0
    @Volatile private var engineStatus = "Stockfish hazırlanıyor…"

    private val statsUpdater = object : Runnable {
        override fun run() {
            val now = System.currentTimeMillis()
            val elapsed = (now - captureStartedAt).coerceAtLeast(1L)
            // Capture callbacks and this timer run on different threads.
            val frameCount = framesSinceUpdate.getAndSet(0)
            val fps = frameCount * 1000f / elapsed
            updateNotification("Canlı • %.1f FPS • %s".format(fps, boardStatus))
            captureStartedAt = System.currentTimeMillis()
            handler.postDelayed(this, 5000L)
        }
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, 0)
        val resultData = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        if (resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val initial = buildNotification("Ekran akışı başlatılıyor…")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, initial, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
            } else startForeground(NOTIFICATION_ID, initial)
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = manager.getMediaProjection(resultCode, resultData)
            projection?.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { stopSelf() }
            }, handler)
            startCapture()
        } catch (_: Exception) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startCapture() {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(metrics)
        val width = metrics.widthPixels.coerceAtLeast(1)
        val height = metrics.heightPixels.coerceAtLeast(1)
        captureThread = HandlerThread("ChessFrameProcessor").also { it.start() }
        captureHandler = Handler(captureThread!!.looper)
        imageReader = ImageReader.newInstance(width, height, android.graphics.PixelFormat.RGBA_8888, 3)
        imageReader?.setOnImageAvailableListener({ reader ->
            val frame = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                framesSinceUpdate.incrementAndGet()
                val now = System.currentTimeMillis()
                if (now - lastDetectionAt >= 3000L) {
                    lastDetectionAt = now
                    val candidate = ChessboardDetector.detect(frame)
                    boardStatus = if (candidate != null) {
                        val recognizer = pieceRecognizer ?: PieceRecognizer(applicationContext).also { pieceRecognizer = it }
                        val result = recognizer.recognize(frame, candidate)
                        if (result != null) {
                            val whiteAtBottom = getSharedPreferences("chess_settings", MODE_PRIVATE)
                                .getBoolean("white_at_bottom", true)
                            val normalizedPlacement = BoardOrientationNormalizer.normalize(result.placement, whiteAtBottom)
                            val validation = if (normalizedPlacement != null) {
                                BoardPositionValidator.validate(normalizedPlacement)
                            } else BoardPositionValidator.Validation(false, "Tahta yönü veya taş yerleşimi geçersiz")
                            stablePlacementFrames = if (validation.valid && normalizedPlacement == lastPlacement) stablePlacementFrames + 1 else if (validation.valid) 1 else 0
                            lastPlacement = if (validation.valid) normalizedPlacement else null
                            val stable = validation.valid && stablePlacementFrames >= 2
                            getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                                .putString("placement", normalizedPlacement)
                                .putString("validation", validation.reason)
                                .putBoolean("valid", validation.valid)
                                .putBoolean("stable", stable)
                                .putInt("recognized", result.recognized)
                                .putFloat("confidence", result.meanConfidence)
                                .putLong("updated_at", now)
                                .apply()
                            if (!stable) {
                                getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                                    .remove("best_move")
                                    .putString("move_status", "Tahta doğrulanıyor… eski hamle gösterilmiyor.")
                                    .apply()
                            }
                            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                            if (stable) {
                                normalizedPlacement?.let { requestPositionAnalysis(it) }
                                "Tahta doğrulandı • sabit • ${result.recognized}/64 kare"
                            } else if (validation.valid) {
                                "Tahta adayı • ardışık doğrulama bekleniyor • ${result.recognized}/64"
                            } else {
                                "Tahta adayı • ${result.recognized}/64 • Güveni düşük: ${result.uncertainSquares.joinToString()} • ${validation.reason}"
                            }
                        } else {
                            lastPlacement = null
                            lastAnalyzedFen = null
                            stablePlacementFrames = 0
                            getSharedPreferences("chess_analysis", MODE_PRIVATE).edit().clear().apply()
                            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                            "Tahta bulundu • taş analizi bekleniyor"
                        }
                    } else {
                        lastPlacement = null
                        lastAnalyzedFen = null
                        stablePlacementFrames = 0
                        getSharedPreferences("chess_analysis", MODE_PRIVATE).edit().clear().apply()
                        sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                        "Satranç tahtası aranıyor"
                    }
                }
            } finally {
                frame.close()
            }
        }, captureHandler)
        virtualDisplay = projection?.createVirtualDisplay(
            "ChessAI-LiveScreen", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, captureHandler
        )
        if (virtualDisplay == null) {
            stopSelf()
            return
        }
        captureStartedAt = System.currentTimeMillis()
        Thread({
            val engine = StockfishEngine(applicationContext)
            val status = engine.startAndCheck()
            val testMove = if (status == "Stockfish 19 hazır") {
                engine.analyze("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1", 8)
            } else null
            engineStatus = if (testMove != null) "Stockfish 19 hazır • test: $testMove" else status
            getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                .putString("engine_status", engineStatus)
                .putBoolean("engine_ready", testMove != null)
                .apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
            if (testMove == null) engine.close() else stockfishEngine = engine
        }, "StockfishStartup").start()
        handler.postDelayed(statsUpdater, 5000L)
        updateNotification("Canlı ekran akışı etkin • satranç tahtası aranıyor")
    }

    private fun requestPositionAnalysis(placement: String) {
        val prefs = getSharedPreferences("chess_analysis", MODE_PRIVATE)
        val metadata = getSharedPreferences("chess_settings", MODE_PRIVATE)
            .getString("fen_metadata", "").orEmpty()
        val fen = FenBuilder.build(placement, metadata)
        if (fen == null) {
            prefs.edit().remove("best_move")
                .putString("move_status", "Geçerli tam FEN için oyun bilgilerini gir veya düzelt.").apply()
            sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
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
        prefs.edit().remove("best_move").putString("move_status", "Konum Stockfish tarafından analiz ediliyor…").apply()
        sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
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
                if (resultStillMatchesPosition && move != null) {
                    prefs.edit().putString("best_move", move)
                        .putString("move_status", "Stockfish önerisi • derinlik 12").apply()
                } else if (resultStillMatchesPosition) {
                    lastAnalyzedFen = null
                    prefs.edit().remove("best_move")
                        .putString("move_status", "Bu konum için hamle üretilemedi; FEN bilgilerini kontrol et.").apply()
                }
            } catch (_: Exception) {
                lastAnalyzedFen = null
                prefs.edit().remove("best_move").putString("move_status", "Analiz sırasında hata oluştu.").apply()
            } finally {
                analysisInProgress = false
                sendBroadcast(Intent(ACTION_ANALYSIS_UPDATED).setPackage(packageName))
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
        handler.removeCallbacks(statsUpdater)
        virtualDisplay?.release()
        virtualDisplay = null
        imageReader?.setOnImageAvailableListener(null, null)
        imageReader?.close()
        imageReader = null
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        projection?.stop()
        projection = null
        try { pieceRecognizer?.close() } catch (_: Exception) { }
        try { stockfishEngine?.close() } catch (_: Exception) { }
        stockfishEngine = null
        pieceRecognizer = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val ACTION_STOP = "com.chessai.assistant.STOP_CAPTURE"
        const val ACTION_ANALYSIS_UPDATED = "com.chessai.assistant.ANALYSIS_UPDATED"
        private const val CHANNEL_ID = "chess_capture"
        private const val NOTIFICATION_ID = 1002
    }
}
