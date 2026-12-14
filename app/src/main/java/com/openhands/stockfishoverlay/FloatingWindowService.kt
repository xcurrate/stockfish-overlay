package com.openhands.stockfishoverlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.github.bhlangonijr.chesslib.Square
import com.openhands.stockfishoverlay.engine.EngineInfo
import com.openhands.stockfishoverlay.engine.UciEngine
import com.openhands.stockfishoverlay.scan.BoardCropActivity
import com.openhands.stockfishoverlay.scan.ScreenCapture
import com.openhands.stockfishoverlay.scan.ScreenCapturePermissionActivity
import com.openhands.stockfishoverlay.ui.ChessBoardView
import java.io.File
import java.io.FileOutputStream
import java.util.Locale

/**
 * Foreground service that owns the floating chess board window and the Stockfish process.
 */
class FloatingWindowService : Service(), UciEngine.Listener {

    companion object {
        const val ACTION_SHOW = "com.openhands.stockfishoverlay.action.SHOW"
        const val ACTION_HIDE = "com.openhands.stockfishoverlay.action.HIDE"
        const val ACTION_CAPTURE_SCREEN = "com.openhands.stockfishoverlay.action.CAPTURE_SCREEN"
        const val ACTION_SET_FEN = "com.openhands.stockfishoverlay.action.SET_FEN"
        const val ACTION_SCAN_CANCELLED = "com.openhands.stockfishoverlay.action.SCAN_CANCELLED"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_FEN = "fen"

        private const val CHANNEL_ID = "overlay"
        private const val NOTIFICATION_ID = 42
        private const val ENGINE_LIB = "libstockfish.so"
        private const val CAPTURE_DELAY_MS = 1000L
        private const val SCAN_TIMEOUT_MS = 300_000L
        private const val MAX_CAPTURE_DIMENSION = 1920
    }

    private val engine = UciEngine()

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var boardView: ChessBoardView? = null
    private var tvEval: TextView? = null
    private var tvPv: TextView? = null
    private var tvStatus: TextView? = null
    private var btnAnalyze: TextView? = null
    private var overlayBody: View? = null
    private var btnMinimize: TextView? = null

    private var engineStarted = false
    private var engineReady = false
    private var configured = false
    private var analyzing = false
    private var pendingAnalyze = false
    private var minimized = false
    private var analyzedFen: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private var scanInProgress = false
    private var captureRunnable: Runnable? = null
    private val scanTimeout = Runnable {
        if (scanInProgress) {
            scanInProgress = false
            rootView?.visibility = View.VISIBLE
            toast(getString(R.string.scan_timeout))
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine.listener = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
        startInForeground(false)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> {
                hideOverlay()
                stopSelf()
            }
            ACTION_CAPTURE_SCREEN -> {
                @Suppress("DEPRECATION")
                val data = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                captureScreen(intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0, data)
            }
            ACTION_SET_FEN -> applyScannedFen(intent?.getStringExtra(EXTRA_FEN))
            ACTION_SCAN_CANCELLED -> restoreOverlayAfterScan(true)
            else -> {
                showOverlay()
                ensureEngine()
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(scanTimeout)
        captureRunnable?.let { handler.removeCallbacks(it) }
        scanInProgress = false
        engine.quit()
        hideOverlay()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- overlay

    @SuppressLint("InflateParams")
    private fun showOverlay() {
        val existing = rootView
        if (existing != null) {
            existing.visibility = View.VISIBLE
            return
        }
        val wm = windowManager ?: return

        val themed = ContextThemeWrapper(this, R.style.Theme_StockfishOverlay_Overlay)
        val view = LayoutInflater.from(themed).inflate(R.layout.overlay_window, null)

        val dm = resources.displayMetrics
        val width = minOf(dm.widthPixels - dp(24), dp(340)).coerceAtLeast(dp(220))

        val lp = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(120)
        }

        try {
            wm.addView(view, lp)
        } catch (t: Throwable) {
            toast(getString(R.string.toast_no_overlay_permission))
            stopSelf()
            return
        }

        rootView = view
        params = lp

        boardView = view.findViewById<ChessBoardView>(R.id.boardView).also {
            it.onPositionChanged = { _ -> onPositionChanged() }
        }
        tvEval = view.findViewById(R.id.tvEval)
        tvPv = view.findViewById(R.id.tvPv)
        tvStatus = view.findViewById(R.id.tvStatus)
        btnAnalyze = view.findViewById(R.id.btnAnalyze)
        overlayBody = view.findViewById(R.id.overlayBody)
        btnMinimize = view.findViewById(R.id.btnMinimize)

        view.findViewById<TextView>(R.id.btnFlip).setOnClickListener { boardView?.flip() }
        view.findViewById<TextView>(R.id.btnReset).setOnClickListener { boardView?.reset() }
        view.findViewById<TextView>(R.id.btnPaste).setOnClickListener { pasteFen() }
        view.findViewById<TextView>(R.id.btnCopy).setOnClickListener { copyFen() }
        view.findViewById<TextView>(R.id.btnClose).setOnClickListener {
            hideOverlay()
            stopSelf()
        }
        btnMinimize?.setOnClickListener { toggleMinimize() }
        btnAnalyze?.setOnClickListener {
            if (analyzing) {
                engine.stop()
            } else {
                analyzeNow()
            }
        }
        view.findViewById<TextView>(R.id.btnScan).setOnClickListener { startScan() }

        setUpDrag(view.findViewById(R.id.header), view, lp)
        updateAnalyzeButton()
        updateStatus(getString(R.string.status_idle))
        tvEval?.text = "—"
    }

    private fun setUpDrag(handle: View, windowView: View, lp: WindowManager.LayoutParams) {
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dm = resources.displayMetrics
                    val maxX = (dm.widthPixels - lp.width).coerceAtLeast(0)
                    val maxY = (dm.heightPixels - dp(80)).coerceAtLeast(0)
                    lp.x = (startX + (event.rawX - downRawX).toInt()).coerceIn(0, maxX)
                    lp.y = (startY + (event.rawY - downRawY).toInt()).coerceIn(0, maxY)
                    try {
                        windowManager?.updateViewLayout(windowView, lp)
                    } catch (_: Throwable) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handle.performClick()
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleMinimize() {
        minimized = !minimized
        overlayBody?.visibility = if (minimized) View.GONE else View.VISIBLE
        btnMinimize?.text = if (minimized) "+" else getString(R.string.btn_minimize)
    }

    private fun hideOverlay() {
        val view = rootView ?: return
        try {
            windowManager?.removeView(view)
        } catch (_: Throwable) {
        }
        rootView = null
        params = null
        boardView = null
        tvEval = null
        tvPv = null
        tvStatus = null
        btnAnalyze = null
        overlayBody = null
        btnMinimize = null
    }

    // ---------------------------------------------------------------- screen scan

    private fun startScan() {
        if (scanInProgress) return
        if (!Settings.canDrawOverlays(this)) {
            toast(getString(R.string.toast_no_overlay_permission))
            return
        }
        scanInProgress = true
        handler.removeCallbacks(scanTimeout)
        handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)

        val intent = Intent(this, ScreenCapturePermissionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        try {
            startActivity(intent)
        } catch (_: Throwable) {
            scanInProgress = false
            rootView?.visibility = View.VISIBLE
            handler.removeCallbacks(scanTimeout)
            toast(getString(R.string.scan_start_failed))
        }
    }

    private fun captureScreen(resultCode: Int, data: Intent?) {
        if (data == null) {
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }
        // Hide only after consent is granted; the overlay stays visible while the
        // system dialog is up, which keeps background activity launch exemptions happy.
        rootView?.visibility = View.GONE
        try {
            startInForeground(true)
        } catch (_: Throwable) {
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val capture = Runnable {
            if (!scanInProgress) return@Runnable
            val projection = try {
                manager.getMediaProjection(resultCode, data)
            } catch (_: Throwable) {
                null
            }
            if (projection == null) {
                startInForeground(false)
                restoreOverlayAfterScan(false)
                toast(getString(R.string.scan_capture_failed))
                return@Runnable
            }

            val metrics = realDisplayMetrics()
            val largest = maxOf(metrics.widthPixels, metrics.heightPixels)
            val scale = if (largest > MAX_CAPTURE_DIMENSION) {
                MAX_CAPTURE_DIMENSION.toFloat() / largest
            } else {
                1f
            }
            val width = (metrics.widthPixels * scale).toInt().coerceAtLeast(1)
            val height = (metrics.heightPixels * scale).toInt().coerceAtLeast(1)
            val density = (metrics.densityDpi * scale).toInt().coerceAtLeast(1)
            ScreenCapture.capture(projection, width, height, density) { bitmap ->
                try {
                    startInForeground(false)
                } catch (_: Throwable) {
                }
                onScreenCaptured(bitmap)
            }
        }
        captureRunnable = capture
        handler.postDelayed(capture, CAPTURE_DELAY_MS)
    }

    private fun onScreenCaptured(bitmap: Bitmap?) {
        if (!scanInProgress) {
            bitmap?.recycle()
            return
        }
        if (bitmap == null) {
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }

        val file = File(cacheDir, "scan-${System.currentTimeMillis()}.png")
        val saved = try {
            FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: Throwable) {
            false
        }
        bitmap.recycle()
        if (!saved) {
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }

        val intent = Intent(this, BoardCropActivity::class.java)
            .putExtra(BoardCropActivity.EXTRA_IMAGE_PATH, file.absolutePath)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        try {
            startActivity(intent)
        } catch (_: Throwable) {
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_start_failed))
        }
    }

    private fun applyScannedFen(fen: String?) {
        restoreOverlayAfterScan(false)
        if (fen.isNullOrBlank()) {
            toast(getString(R.string.fen_invalid_generic))
            return
        }
        if (rootView == null) {
            showOverlay()
            ensureEngine()
        }

        val board = boardView
        if (board == null) {
            toast(getString(R.string.fen_send_failed))
            return
        }
        if (!board.setFen(fen)) {
            toast(getString(R.string.fen_invalid_generic))
            return
        }
        if (!Prefs.autoAnalyze(this)) analyzeNow()
    }

    private fun restoreOverlayAfterScan(showToast: Boolean) {
        handler.removeCallbacks(scanTimeout)
        scanInProgress = false
        if (rootView == null) {
            showOverlay()
        } else {
            rootView?.visibility = View.VISIBLE
        }
        if (showToast) toast(getString(R.string.scan_cancelled))
    }

    private fun realDisplayMetrics(): DisplayMetrics {
        val metrics = DisplayMetrics()
        val displayManager = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val display = displayManager.getDisplay(Display.DEFAULT_DISPLAY)
        if (display != null) {
            @Suppress("DEPRECATION")
            display.getRealMetrics(metrics)
        } else {
            metrics.setTo(resources.displayMetrics)
        }
        return metrics
    }

    // ---------------------------------------------------------------- engine

    private fun ensureEngine() {
        if (engineStarted) return
        val binary = File(applicationInfo.nativeLibraryDir, ENGINE_LIB)
        if (!binary.exists()) {
            updateStatus("${getString(R.string.status_engine_missing)}\n${binary.absolutePath}")
            return
        }
        engineStarted = engine.start(binary.absolutePath)
        if (!engineStarted) {
            updateStatus("Engine gagal dijalankan")
        }
    }

    private fun applyOptions() {
        engine.setOption("Threads", Prefs.threads(this))
        engine.setOption("Hash", Prefs.hash(this))
        engine.setOption("MultiPV", 1)
    }

    private fun analyzeNow() {
        if (!engineStarted) {
            pendingAnalyze = true
            ensureEngine()
            return
        }
        if (!engineReady) {
            pendingAnalyze = true
            return
        }
        if (analyzing) {
            pendingAnalyze = true
            engine.stop()
            return
        }
        doAnalyze()
    }

    private fun doAnalyze() {
        val board = boardView ?: return
        val fen = board.currentFen()
        analyzedFen = fen
        board.clearBestMove()
        applyOptions()
        engine.newGame()
        engine.setPosition(fen)
        engine.goDepth(Prefs.depth(this))
        analyzing = true
        updateAnalyzeButton()
        updateStatus(getString(R.string.status_thinking))
    }

    private fun onPositionChanged() {
        tvEval?.text = "—"
        tvPv?.text = ""
        if (Prefs.autoAnalyze(this)) {
            analyzeNow()
        } else {
            if (analyzing) engine.stop()
            analyzing = false
            updateAnalyzeButton()
            updateStatus(getString(R.string.status_idle))
        }
    }

    override fun onReady() {
        if (!configured) {
            configured = true
            applyOptions()
            engine.send("isready")
            return
        }
        engineReady = true
        updateStatus(getString(R.string.status_engine_ready))
        if (pendingAnalyze || Prefs.autoAnalyze(this)) {
            pendingAnalyze = false
            doAnalyze()
        }
    }

    override fun onInfo(info: EngineInfo) {
        if (info.multipv != 1) return
        val board = boardView ?: return
        val score = info.scoreText(board.whiteToMove())
        val nodes = String.format(Locale.US, "%,d", info.nodes)
        tvEval?.text = getString(R.string.eval_line, score, info.depth, nodes)
        tvPv?.text = info.pvText()
    }

    override fun onBestMove(move: String) {
        analyzing = false
        updateAnalyzeButton()
        val board = boardView
        if (move.isNotEmpty() && move != "(none)" && board != null && analyzedFen == board.currentFen()) {
            applyBestMove(move)
            updateStatus("Langkah terbaik: $move")
        } else {
            updateStatus(getString(R.string.status_idle))
        }
        if (pendingAnalyze) {
            pendingAnalyze = false
            doAnalyze()
        }
    }

    private fun applyBestMove(uci: String) {
        if (uci.length < 4) return
        try {
            val from = Square.valueOf(uci.substring(0, 2).uppercase(Locale.US))
            val to = Square.valueOf(uci.substring(2, 4).uppercase(Locale.US))
            boardView?.setBestMove(from, to)
        } catch (_: Throwable) {
        }
    }

    override fun onError(message: String) {
        updateStatus(message)
        toast(message)
    }

    override fun onExit() {
        engineStarted = false
        engineReady = false
        configured = false
        analyzing = false
        boardView?.clearBestMove()
        updateAnalyzeButton()
        if (rootView != null) {
            updateStatus(getString(R.string.status_engine_missing))
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun pasteFen() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()
        val board = boardView ?: return
        if (text.isNullOrBlank() || !board.setFen(text)) {
            toast(getString(R.string.toast_clipboard_empty))
        }
    }

    private fun copyFen() {
        val board = boardView ?: return
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("FEN", board.currentFen()))
        toast(getString(R.string.toast_fen_copied))
    }

    private fun updateAnalyzeButton() {
        btnAnalyze?.text = getString(if (analyzing) R.string.btn_stop else R.string.btn_analyze)
    }

    private fun updateStatus(text: String) {
        tvStatus?.text = text
    }

    private fun toast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------- notification

    private fun createNotificationChannel() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        )
        channel.setShowBadge(false)
        nm.createNotificationChannel(channel)
    }

    private fun startInForeground(mediaProjection: Boolean) {
        val notification = buildNotification()
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> {
                val type = if (mediaProjection) {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                } else {
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                }
                startForeground(NOTIFICATION_ID, notification, type)
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                if (mediaProjection) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
            else -> startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun buildNotification(): Notification {
        val intent = Intent(this, MainActivity::class.java)
        val pending = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_chess)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text))
            .setContentIntent(pending)
            .setOngoing(true)
            .build()
    }
}
