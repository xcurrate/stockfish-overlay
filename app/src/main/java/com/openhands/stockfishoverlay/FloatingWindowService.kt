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
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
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
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import com.github.bhlangonijr.chesslib.Square
import com.openhands.stockfishoverlay.engine.EngineInfo
import com.openhands.stockfishoverlay.engine.PredictionFormatter
import com.openhands.stockfishoverlay.engine.UciEngine
import com.openhands.stockfishoverlay.scan.BoardCropActivity
import com.openhands.stockfishoverlay.scan.BoardWarp
import com.openhands.stockfishoverlay.scan.FenBuilder
import com.openhands.stockfishoverlay.scan.PasteFenActivity
import com.openhands.stockfishoverlay.scan.PieceRecognizer
import com.openhands.stockfishoverlay.scan.PositionEditorActivity
import com.openhands.stockfishoverlay.scan.ScreenCapture
import com.openhands.stockfishoverlay.scan.ScreenCapturePermissionActivity
import com.openhands.stockfishoverlay.scan.ScreenCaptureSession
import com.openhands.stockfishoverlay.ui.ChessBoardView
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import kotlin.math.abs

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
        const val EXTRA_QUICK_SCAN = "quick_scan"

        private const val CHANNEL_ID = "overlay"
        private const val NOTIFICATION_ID = 42
        private const val ENGINE_LIB = "libstockfish.so"
        private const val CAPTURE_DELAY_MS = 1000L
        private const val SCAN_TIMEOUT_MS = 300_000L
        private const val MAX_CAPTURE_DIMENSION = 1920
        private const val QUICK_SCAN_DELAY_MS = 350L
        private const val QUICK_SCAN_TIMEOUT_MS = 15_000L
        private const val QUICK_SCAN_CONFIDENCE = 0.75f
        private const val QUICK_SCAN_MAX_LOW = 4
        private const val MAX_HISTORY = 200
    }

    private enum class AnalysisState { IDLE, RUNNING, DONE, ERROR }

    private val engine = UciEngine()

    private var windowManager: WindowManager? = null
    private var rootView: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var header: View? = null
    private var iconView: View? = null
    private var iconParams: WindowManager.LayoutParams? = null
    private var analysisIndicator: View? = null
    private var expandedWidth = 0
    private var boardView: ChessBoardView? = null
    private var tvEval: TextView? = null
    private var tvPv: TextView? = null
    private var tvPrediction: TextView? = null
    private var btnPredictionToggle: TextView? = null
    private var btnQuickSide: TextView? = null
    private var btnSideWhite: TextView? = null
    private var btnSideBlack: TextView? = null
    private var btnSideBoth: TextView? = null
    private var tvStatus: TextView? = null
    private var btnAnalyze: TextView? = null
    private var overlayBody: View? = null

    private var engineStarted = false
    private var engineReady = false
    private var configured = false
    private var analyzing = false
    private var pendingAnalyze = false
    private var minimized = false
    private var analyzedFen: String? = null
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private var currentPositionFen: String? = null
    private var lastInfo: EngineInfo? = null
    private var bestMoveUci: String? = null
    private var suppressHistory = false
    private var btnUndo: TextView? = null
    private var btnRedo: TextView? = null
    private var btnApplyBest: TextView? = null

    private val handler = Handler(Looper.getMainLooper())
    private val prefsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            Prefs.KEY_ANALYSIS_SIDE -> handler.post { onAnalysisModeChanged() }
            Prefs.KEY_OPACITY -> handler.post { applyWindowOpacity() }
        }
    }
    private var scanInProgress = false
    private var captureRunnable: Runnable? = null
    private var captureSession: ScreenCaptureSession? = null
    private var quickScanInProgress = false
    private var quickScanRequested = false
    private var stoppingSession = false
    private val scanTimeout = Runnable {
        if (scanInProgress) {
            scanInProgress = false
            setOverlayVisible(true)
            toast(getString(R.string.scan_timeout))
        }
    }
    private val quickScanTimeout = Runnable {
        if (quickScanInProgress) {
            quickScanInProgress = false
            setOverlayVisible(true)
            toast(getString(R.string.scan_timeout))
        }
    }

    override fun onCreate() {
        super.onCreate()
        engine.listener = this
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        Prefs.registerListener(this, prefsListener)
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
                val data = intent.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
                captureScreen(
                    intent.getIntExtra(EXTRA_RESULT_CODE, 0),
                    data,
                    intent.getBooleanExtra(EXTRA_QUICK_SCAN, false),
                )
            }
            ACTION_SET_FEN -> applyScannedFen(intent.getStringExtra(EXTRA_FEN))
            ACTION_SCAN_CANCELLED -> {
                quickScanInProgress = false
                quickScanRequested = false
                if (captureSession == null) {
                    try {
                        startInForeground(false)
                    } catch (_: Throwable) {
                    }
                }
                restoreOverlayAfterScan(true)
            }
            else -> {
                showOverlay()
                ensureEngine()
            }
        }
        return if (intent?.action == ACTION_HIDE) START_NOT_STICKY else START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (rootView == null) {
            showOverlay()
            ensureEngine()
        }
        super.onTaskRemoved(rootIntent)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handler.removeCallbacks(scanTimeout)
        handler.removeCallbacks(quickScanTimeout)
        captureRunnable?.let { handler.removeCallbacks(it) }
        scanInProgress = false
        stopQuickScanSession(restoreOverlay = false)
        Prefs.unregisterListener(this, prefsListener)
        engine.quit()
        hideOverlay()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- overlay

    @SuppressLint("InflateParams")
    private fun showOverlay() {
        val existing = rootView
        if (existing != null) {
            setOverlayVisible(true)
            return
        }
        val wm = windowManager ?: return

        val themed = ContextThemeWrapper(this, R.style.Theme_StockfishOverlay_Overlay)
        val view = LayoutInflater.from(themed).inflate(R.layout.overlay_window, null)

        val dm = resources.displayMetrics
        val width = minOf(dm.widthPixels - dp(24), dp(340)).coerceAtLeast(dp(220))
        expandedWidth = width
        val savedX = Prefs.overlayX(this)
        val savedY = Prefs.overlayY(this)
        val maxX = (dm.widthPixels - width).coerceAtLeast(0)
        val maxY = (dm.heightPixels - dp(80)).coerceAtLeast(0)

        val lp = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (savedX == Int.MIN_VALUE) dp(16) else savedX.coerceIn(0, maxX)
            y = if (savedY == Int.MIN_VALUE) dp(120) else savedY.coerceIn(0, maxY)
        }

        try {
            wm.addView(view, lp)
        } catch (t: Throwable) {
            toast(getString(R.string.toast_no_overlay_permission))
            stopSelf()
            return
        }

        val iconSize = dp(56)
        val icon = LayoutInflater.from(themed).inflate(R.layout.overlay_icon, null)
        val iconLp = WindowManager.LayoutParams(
            iconSize,
            iconSize,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val savedIconX = Prefs.iconX(this@FloatingWindowService)
            val savedIconY = Prefs.iconY(this@FloatingWindowService)
            x = if (savedIconX == Int.MIN_VALUE) {
                (dm.widthPixels - iconSize - dp(12)).coerceAtLeast(0)
            } else {
                savedIconX.coerceIn(0, (dm.widthPixels - iconSize).coerceAtLeast(0))
            }
            y = if (savedIconY == Int.MIN_VALUE) {
                dp(40)
            } else {
                savedIconY.coerceIn(0, (dm.heightPixels - iconSize).coerceAtLeast(0))
            }
        }
        try {
            wm.addView(icon, iconLp)
        } catch (_: Throwable) {
            try {
                wm.removeView(view)
            } catch (_: Throwable) {
            }
            toast(getString(R.string.toast_no_overlay_permission))
            stopSelf()
            return
        }

        rootView = view
        params = lp
        iconView = icon
        iconParams = iconLp
        analysisIndicator = icon.findViewById(R.id.analysisIndicator)
        header = view.findViewById(R.id.header)

        boardView = view.findViewById<ChessBoardView>(R.id.boardView).also {
            it.onPositionChanged = { _ -> onPositionChanged() }
        }
        tvEval = view.findViewById(R.id.tvEval)
        tvPv = view.findViewById(R.id.tvPv)
        tvPrediction = view.findViewById(R.id.tvPrediction)
        btnPredictionToggle = view.findViewById(R.id.btnPredictionToggle)
        btnQuickSide = view.findViewById(R.id.btnQuickSide)
        btnSideWhite = view.findViewById(R.id.btnSideWhite)
        btnSideBlack = view.findViewById(R.id.btnSideBlack)
        btnSideBoth = view.findViewById(R.id.btnSideBoth)
        tvStatus = view.findViewById(R.id.tvStatus)
        btnAnalyze = view.findViewById(R.id.btnAnalyze)
        overlayBody = view.findViewById(R.id.overlayBody)
        btnUndo = view.findViewById(R.id.btnUndo)
        btnRedo = view.findViewById(R.id.btnRedo)
        btnApplyBest = view.findViewById(R.id.btnApplyBest)

        minimized = Prefs.overlayMinimized(this)
        Prefs.setOverlayLayoutVersion(this, Prefs.LAYOUT_VERSION)
        if (Prefs.overlayFlipped(this)) boardView?.flip()

        currentPositionFen = boardView?.currentFen()
        analyzedFen = null
        lastInfo = null
        bestMoveUci = null
        undoStack.clear()
        redoStack.clear()
        btnUndo?.setOnClickListener { undoPosition() }
        btnRedo?.setOnClickListener { redoPosition() }
        btnPredictionToggle?.setOnClickListener { togglePrediction() }
        btnQuickSide?.setOnClickListener {
            val white = !Prefs.quickScanWhiteToMove(this)
            Prefs.setQuickScanWhiteToMove(this, white)
            updateQuickSideButton()
            toast(
                getString(
                    R.string.quick_side_changed,
                    getString(if (white) R.string.quick_side_white else R.string.quick_side_black),
                ),
            )
        }
        updatePredictionToggle()
        updateQuickSideButton()
        updateAnalysisSideButton()
        updateHistoryButtons()

        view.findViewById<TextView>(R.id.btnFlip).setOnClickListener { flipBoard() }
        view.findViewById<TextView>(R.id.btnReset).setOnClickListener { boardView?.reset() }
        view.findViewById<TextView>(R.id.btnPaste).setOnClickListener { pasteFen() }
        view.findViewById<TextView>(R.id.btnCopy).setOnClickListener { copyFen() }
        view.findViewById<TextView>(R.id.btnClose).setOnClickListener {
            hideOverlay()
            stopSelf()
        }
        icon.setOnClickListener { toggleMinimize() }
        btnSideWhite?.setOnClickListener { chooseAnalysisSide(Prefs.SIDE_WHITE) }
        btnSideBlack?.setOnClickListener { chooseAnalysisSide(Prefs.SIDE_BLACK) }
        btnSideBoth?.setOnClickListener { chooseAnalysisSide(Prefs.SIDE_BOTH) }
        btnAnalyze?.setOnClickListener {
            if (analyzing) {
                engine.stop()
            } else {
                analyzeNow()
            }
        }
        btnApplyBest?.setOnClickListener { applyBestMoveNow() }
        view.findViewById<TextView>(R.id.btnScan).setOnClickListener { startScan() }
        view.findViewById<TextView>(R.id.btnQuickScan).setOnClickListener { startQuickScan() }

        setUpDrag(view.findViewById(R.id.header), view, lp) {
            Prefs.setOverlayPosition(this, lp.x, lp.y)
        }
        setUpDrag(icon, icon, iconLp) {
            Prefs.setIconPosition(this, iconLp.x, iconLp.y)
        }
        setAnalysisState(AnalysisState.IDLE)
        applyMinimizedState()
        updateAnalyzeButton()
        updateApplyBestButton()
        updateStatus(getString(R.string.status_idle))
        tvEval?.text = "—"
    }

    private fun setUpDrag(
        handle: View,
        windowView: View,
        lp: WindowManager.LayoutParams,
        onMoved: () -> Unit,
    ) {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var moved = false
        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = lp.x
                    startY = lp.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (abs(event.rawX - downRawX) > touchSlop ||
                        abs(event.rawY - downRawY) > touchSlop
                    ) {
                        moved = true
                    }
                    val dm = resources.displayMetrics
                    val windowWidth = if (windowView.width > 0) {
                        windowView.width
                    } else if (lp.width > 0) {
                        lp.width
                    } else {
                        dp(80)
                    }
                    val windowHeight = if (windowView.height > 0) {
                        windowView.height
                    } else if (lp.height > 0) {
                        lp.height
                    } else {
                        dp(80)
                    }
                    val maxX = (dm.widthPixels - windowWidth).coerceAtLeast(0)
                    val maxY = (dm.heightPixels - windowHeight).coerceAtLeast(0)
                    lp.x = (startX + (event.rawX - downRawX).toInt()).coerceIn(0, maxX)
                    lp.y = (startY + (event.rawY - downRawY).toInt()).coerceIn(0, maxY)
                    try {
                        windowManager?.updateViewLayout(windowView, lp)
                    } catch (_: Throwable) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    onMoved()
                    if (!moved) handle.performClick()
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    onMoved()
                    true
                }
                else -> false
            }
        }
    }

    private fun toggleMinimize() {
        minimized = !minimized
        Prefs.setOverlayMinimized(this, minimized)
        applyMinimizedState()
    }

    private fun applyMinimizedState() {
        val root = rootView ?: return
        val lp = params ?: return
        if (minimized) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            root.visibility = View.GONE
            try {
                windowManager?.updateViewLayout(root, lp)
            } catch (_: Throwable) {
            }
        } else {
            lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            root.visibility = View.VISIBLE
            root.setBackgroundResource(R.drawable.bg_overlay)
            val pad = dp(10)
            root.setPadding(pad, pad, pad, pad)
            header?.visibility = View.VISIBLE
            overlayBody?.visibility = View.VISIBLE
            lp.width = expandedWidth
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT
            clampWindowToScreen(lp)
            try {
                windowManager?.updateViewLayout(root, lp)
            } catch (_: Throwable) {
            }
            applyWindowOpacity()
            Prefs.setOverlayPosition(this, lp.x, lp.y)
        }
        updateIconState()
    }

    private fun updateIconState() {
        iconView?.contentDescription = getString(
            if (minimized) R.string.icon_show_board_desc else R.string.icon_hide_board_desc,
        )
        iconView?.visibility = View.VISIBLE
    }

    private fun applyWindowOpacity() {
        val root = rootView ?: return
        root.alpha = if (minimized) 1f else Prefs.opacity(this) / 100f
    }

    private fun clampWindowToScreen(lp: WindowManager.LayoutParams) {
        val dm = resources.displayMetrics
        val width = if (lp.width > 0) lp.width else expandedWidth.coerceAtLeast(dp(56))
        val height = if (lp.height > 0) lp.height else dp(80)
        val maxX = (dm.widthPixels - width).coerceAtLeast(0)
        val maxY = (dm.heightPixels - height).coerceAtLeast(0)
        lp.x = lp.x.coerceIn(0, maxX)
        lp.y = lp.y.coerceIn(0, maxY)
    }

    private fun setAnalysisState(state: AnalysisState) {
        val color = getColor(
            when (state) {
                AnalysisState.IDLE -> R.color.status_idle
                AnalysisState.RUNNING -> R.color.status_running
                AnalysisState.DONE -> R.color.status_done
                AnalysisState.ERROR -> R.color.status_error
            },
        )
        analysisIndicator?.backgroundTintList = ColorStateList.valueOf(color)
    }

    private fun flipBoard() {
        boardView?.flip()
        Prefs.setOverlayFlipped(this, boardView?.flipped == true)
    }

    private fun setOverlayVisible(visible: Boolean) {
        val root = rootView
        val lp = params
        if (visible) {
            iconView?.visibility = View.VISIBLE
            root?.visibility = if (minimized) View.GONE else View.VISIBLE
            if (lp != null) {
                lp.flags = if (minimized) {
                    lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                } else {
                    lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
                }
            }
        } else {
            root?.visibility = View.GONE
            iconView?.visibility = View.GONE
            if (lp != null) {
                lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            }
        }
        if (root != null && lp != null) {
            try {
                windowManager?.updateViewLayout(root, lp)
            } catch (_: Throwable) {
            }
        }
    }

    private fun hideOverlay() {
        stopQuickScanSession(restoreOverlay = false)
        params?.let { Prefs.setOverlayPosition(this, it.x, it.y) }
        iconParams?.let { Prefs.setIconPosition(this, it.x, it.y) }
        rootView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Throwable) {
            }
        }
        iconView?.let {
            try {
                windowManager?.removeView(it)
            } catch (_: Throwable) {
            }
        }
        rootView = null
        params = null
        iconView = null
        iconParams = null
        header = null
        analysisIndicator = null
        expandedWidth = 0
        boardView = null
        tvEval = null
        tvPv = null
        tvPrediction = null
        btnPredictionToggle = null
        btnQuickSide = null
        btnSideWhite = null
        btnSideBlack = null
        btnSideBoth = null
        tvStatus = null
        btnAnalyze = null
        overlayBody = null
        btnUndo = null
        btnRedo = null
        btnApplyBest = null
        bestMoveUci = null
    }

    // ---------------------------------------------------------------- screen scan

    private fun startScan() {
        if (scanInProgress || quickScanInProgress) return
        if (!Settings.canDrawOverlays(this)) {
            toast(getString(R.string.toast_no_overlay_permission))
            return
        }
        stopQuickScanSession(restoreOverlay = false)
        scanInProgress = true
        handler.removeCallbacks(scanTimeout)
        handler.postDelayed(scanTimeout, SCAN_TIMEOUT_MS)

        val intent = Intent(this, ScreenCapturePermissionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        try {
            startActivity(intent)
        } catch (_: Throwable) {
            scanInProgress = false
            setOverlayVisible(true)
            handler.removeCallbacks(scanTimeout)
            toast(getString(R.string.scan_start_failed))
        }
    }

    private fun captureScreen(resultCode: Int, data: Intent?, quickScan: Boolean) {
        if (data == null) {
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }
        if (quickScan) {
            startQuickScanSession(resultCode, data)
            return
        }
        // Hide only after consent is granted; the overlay stays visible while the
        // system dialog is up, which keeps background activity launch exemptions happy.
        setOverlayVisible(false)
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

    private fun startQuickScan() {
        if (scanInProgress || quickScanInProgress) return
        if (!Settings.canDrawOverlays(this)) {
            toast(getString(R.string.toast_no_overlay_permission))
            return
        }
        if (Prefs.scanCorners(this) == null) {
            toast(getString(R.string.quick_scan_needs_calibration))
            startScan()
            return
        }
        if (captureSession != null) {
            doQuickScan()
            return
        }

        quickScanInProgress = true
        quickScanRequested = true
        val intent = Intent(this, ScreenCapturePermissionActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            .putExtra(EXTRA_QUICK_SCAN, true)
        try {
            startActivity(intent)
        } catch (_: Throwable) {
            quickScanInProgress = false
            quickScanRequested = false
            toast(getString(R.string.scan_start_failed))
        }
    }

    private fun startQuickScanSession(resultCode: Int, data: Intent) {
        try {
            startInForeground(true)
        } catch (_: Throwable) {
            quickScanInProgress = false
            quickScanRequested = false
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = try {
            manager.getMediaProjection(resultCode, data)
        } catch (_: Throwable) {
            null
        }
        if (projection == null) {
            startInForeground(false)
            quickScanInProgress = false
            quickScanRequested = false
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                handler.post { stopQuickScanSession() }
            }
        }, handler)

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
        val session = try {
            ScreenCaptureSession(projection, width, height, density, handler)
        } catch (_: Throwable) {
            null
        }
        if (session == null) {
            try {
                projection.stop()
            } catch (_: Throwable) {
            }
            startInForeground(false)
            quickScanInProgress = false
            quickScanRequested = false
            restoreOverlayAfterScan(false)
            toast(getString(R.string.scan_capture_failed))
            return
        }

        captureSession = session
        quickScanRequested = false
        quickScanInProgress = false
        doQuickScan()
    }

    private fun doQuickScan() {
        val session = captureSession ?: return
        if (quickScanInProgress) return
        quickScanInProgress = true
        handler.removeCallbacks(quickScanTimeout)
        handler.postDelayed(quickScanTimeout, QUICK_SCAN_TIMEOUT_MS)
        session.discardPending()
        setOverlayVisible(false)
        updateStatus(getString(R.string.quick_scan_running))
        handler.postDelayed({
            if (!quickScanInProgress) return@postDelayed
            session.capture { bitmap -> onQuickScanCaptured(bitmap) }
        }, QUICK_SCAN_DELAY_MS)
    }

    private fun onQuickScanCaptured(bitmap: Bitmap?) {
        setOverlayVisible(true)
        handler.removeCallbacks(quickScanTimeout)
        quickScanInProgress = false
        if (bitmap == null) {
            toast(getString(R.string.quick_scan_failed))
            return
        }

        val corners = Prefs.scanCorners(this)
        if (corners == null) {
            bitmap.recycle()
            toast(getString(R.string.quick_scan_needs_calibration))
            return
        }
        val points = FloatArray(8) { index ->
            if (index % 2 == 0) {
                corners[index] * bitmap.width
            } else {
                corners[index] * bitmap.height
            }
        }
        val warped = try {
            BoardWarp.warp(bitmap, points)
        } catch (_: Throwable) {
            null
        }
        bitmap.recycle()
        if (warped == null) {
            toast(getString(R.string.quick_scan_failed))
            return
        }

        val file = File(cacheDir, "quick-${System.currentTimeMillis()}.png")
        val saved = try {
            FileOutputStream(file).use { warped.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } catch (_: Throwable) {
            false
        }
        if (!saved) {
            warped.recycle()
            toast(getString(R.string.quick_scan_failed))
            return
        }

        Thread {
            var result: PieceRecognizer.Result? = null
            try {
                val recognizer = PieceRecognizer(this)
                try {
                    result = recognizer.recognize(warped)
                } finally {
                    recognizer.close()
                }
            } catch (_: Throwable) {
            } finally {
                warped.recycle()
            }
            handler.post {
                val recognized = result
                if (recognized == null) {
                    toast(getString(R.string.quick_scan_failed))
                } else {
                    applyQuickScanResult(file, recognized)
                }
            }
        }.start()
    }

    private fun applyQuickScanResult(file: File, result: PieceRecognizer.Result) {
        val squares = result.squares
        val uncertain = result.uncertain()
        val rights = FenBuilder.sanitizeCastling(squares, "KQkq")
        val error = FenBuilder.validate(squares, rights, "")
        val confidence = result.averageConfidence
        val low = uncertain.count { it }

        val whiteToMove = Prefs.quickScanWhiteToMove(this)
        if (error == null && confidence >= QUICK_SCAN_CONFIDENCE && low <= QUICK_SCAN_MAX_LOW) {
            val fen = FenBuilder.toFen(squares, whiteToMove, rights, "")
            val board = boardView
            if (board != null && board.setFen(fen)) {
                val message = getString(
                    R.string.quick_scan_ok,
                    result.pieceCount,
                    (confidence * 100).toInt(),
                )
                updateStatus(message)
                toast(message)
                return
            }
        }

        toast(getString(R.string.quick_scan_review))
        setOverlayVisible(false)
        try {
            startActivity(
                Intent(this, PositionEditorActivity::class.java)
                    .putExtra(PositionEditorActivity.EXTRA_IMAGE_PATH, file.absolutePath)
                    .putExtra(PositionEditorActivity.EXTRA_AUTO_RECOGNIZE, true)
                    .putExtra(PositionEditorActivity.EXTRA_WHITE_TO_MOVE, whiteToMove)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
            )
        } catch (_: Throwable) {
            setOverlayVisible(true)
            toast(getString(R.string.scan_start_failed))
        }
    }

    private fun stopQuickScanSession(restoreOverlay: Boolean = true) {
        if (stoppingSession) return
        stoppingSession = true
        handler.removeCallbacks(quickScanTimeout)
        val wasQuickScanning = quickScanInProgress
        quickScanInProgress = false
        quickScanRequested = false
        val session = captureSession
        captureSession = null
        try {
            session?.close()
        } catch (_: Throwable) {
        }
        try {
            startInForeground(false)
        } catch (_: Throwable) {
        }
        stoppingSession = false
        if (restoreOverlay && wasQuickScanning && !scanInProgress) {
            restoreOverlayAfterScan(false)
        }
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
            setOverlayVisible(true)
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
            setAnalysisState(AnalysisState.ERROR)
            updateStatus("${getString(R.string.status_engine_missing)}\n${binary.absolutePath}")
            return
        }
        engineStarted = engine.start(binary.absolutePath)
        if (!engineStarted) {
            setAnalysisState(AnalysisState.ERROR)
            updateStatus("Engine gagal dijalankan")
        }
    }

    private fun applyOptions() {
        engine.setOption("Threads", Prefs.threads(this))
        engine.setOption("Hash", Prefs.hash(this))
        engine.setOption("MultiPV", 1)
    }

    private fun analyzeNow() {
        if (!isAnalysisSideAllowed()) {
            setAnalysisState(AnalysisState.IDLE)
            updateAnalyzeButton()
            updateStatus(getString(R.string.status_waiting_side, sideModeName()))
            return
        }
        setAnalysisState(AnalysisState.RUNNING)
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
        if (!isAnalysisSideAllowed()) {
            setAnalysisState(AnalysisState.IDLE)
            updateAnalyzeButton()
            updateStatus(getString(R.string.status_waiting_side, sideModeName()))
            return
        }
        val fen = board.currentFen()
        analyzedFen = fen
        lastInfo = null
        bestMoveUci = null
        board.clearBestMove()
        tvPv?.text = ""
        if (Prefs.predictionEnabled(this)) {
            tvPrediction?.text = ""
            tvPrediction?.alpha = 1f
        } else {
            tvPrediction?.text = getString(R.string.prediction_disabled)
            tvPrediction?.alpha = 0.6f
        }
        applyOptions()
        engine.newGame()
        engine.setPosition(fen)
        engine.goDepth(Prefs.depth(this))
        analyzing = true
        setAnalysisState(AnalysisState.RUNNING)
        updateAnalyzeButton()
        updateApplyBestButton()
        updateStatus(getString(R.string.status_thinking))
    }

    private fun onPositionChanged() {
        val fen = boardView?.currentFen() ?: return
        if (!suppressHistory) {
            val previous = currentPositionFen
            if (previous != null && previous != fen) {
                undoStack.addLast(previous)
                while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
                redoStack.clear()
            }
        }
        currentPositionFen = fen
        analyzedFen = null
        lastInfo = null
        bestMoveUci = null
        updateHistoryButtons()
        updateApplyBestButton()

        tvEval?.text = "—"
        tvPv?.text = ""
        if (Prefs.predictionEnabled(this)) {
            tvPrediction?.text = ""
            tvPrediction?.alpha = 1f
        } else {
            tvPrediction?.text = getString(R.string.prediction_disabled)
            tvPrediction?.alpha = 0.6f
        }
        if (!isAnalysisSideAllowed()) {
            if (analyzing) engine.stop()
            analyzing = false
            pendingAnalyze = false
            boardView?.clearBestMove()
            boardView?.clearPredictionArrows()
            setAnalysisState(AnalysisState.IDLE)
            updateAnalyzeButton()
            updateStatus(getString(R.string.status_waiting_side, sideModeName()))
            return
        }
        if (Prefs.autoAnalyze(this)) {
            analyzeNow()
        } else {
            if (analyzing) engine.stop()
            analyzing = false
            setAnalysisState(AnalysisState.IDLE)
            updateAnalyzeButton()
            updateStatus(getString(R.string.status_idle))
        }
    }

    private fun undoPosition() {
        if (undoStack.isEmpty()) return
        val target = undoStack.removeLast()
        currentPositionFen?.let {
            redoStack.addLast(it)
            while (redoStack.size > MAX_HISTORY) redoStack.removeFirst()
        }
        applyHistoryPosition(target)
    }

    private fun redoPosition() {
        if (redoStack.isEmpty()) return
        val target = redoStack.removeLast()
        currentPositionFen?.let {
            undoStack.addLast(it)
            while (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        }
        applyHistoryPosition(target)
    }

    private fun applyHistoryPosition(fen: String) {
        suppressHistory = true
        try {
            boardView?.setFen(fen)
        } finally {
            suppressHistory = false
        }
        updateHistoryButtons()
    }

    private fun updateHistoryButtons() {
        val canUndo = undoStack.isNotEmpty()
        val canRedo = redoStack.isNotEmpty()
        btnUndo?.isEnabled = canUndo
        btnUndo?.alpha = if (canUndo) 1f else 0.4f
        btnRedo?.isEnabled = canRedo
        btnRedo?.alpha = if (canRedo) 1f else 0.4f
    }

    private fun updateQuickSideButton() {
        val white = Prefs.quickScanWhiteToMove(this)
        btnQuickSide?.text =
            getString(if (white) R.string.quick_side_white else R.string.quick_side_black)
    }

    private fun sideModeName(): String = getString(
        when (Prefs.analysisSide(this)) {
            Prefs.SIDE_WHITE -> R.string.mode_white
            Prefs.SIDE_BLACK -> R.string.mode_black
            else -> R.string.mode_both
        },
    )

    private fun chooseAnalysisSide(mode: Int) {
        if (Prefs.analysisSide(this) == mode) return
        Prefs.setAnalysisSide(this, mode)
        updateAnalysisSideButton()
    }

    private fun updateAnalysisSideButton() {
        val mode = Prefs.analysisSide(this)
        styleAnalysisSideButton(btnSideWhite, mode == Prefs.SIDE_WHITE)
        styleAnalysisSideButton(btnSideBlack, mode == Prefs.SIDE_BLACK)
        styleAnalysisSideButton(btnSideBoth, mode == Prefs.SIDE_BOTH)
    }

    private fun styleAnalysisSideButton(button: TextView?, selected: Boolean) {
        button ?: return
        button.setBackgroundResource(
            if (selected) R.drawable.bg_chip_primary else R.drawable.bg_chip,
        )
        button.setTextColor(
            getColor(if (selected) android.R.color.white else R.color.overlay_text),
        )
    }

    private fun isAnalysisSideAllowed(): Boolean {
        val mode = Prefs.analysisSide(this)
        if (mode == Prefs.SIDE_BOTH) return true
        val fen = boardView?.currentFen() ?: return false
        val whiteToMove = fen.split(' ').getOrNull(1) == "w"
        return if (mode == Prefs.SIDE_WHITE) whiteToMove else !whiteToMove
    }

    private fun clearAnalysisDisplay() {
        analyzedFen = null
        lastInfo = null
        bestMoveUci = null
        updateApplyBestButton()
        tvEval?.text = "—"
        tvPv?.text = ""
        val prediction = Prefs.predictionEnabled(this)
        tvPrediction?.text = if (prediction) "" else getString(R.string.prediction_disabled)
        tvPrediction?.alpha = if (prediction) 1f else 0.6f
        boardView?.clearBestMove()
        boardView?.clearPredictionArrows()
    }

    private fun onAnalysisModeChanged() {
        updateAnalysisSideButton()
        val allowed = isAnalysisSideAllowed()
        val auto = Prefs.autoAnalyze(this)
        if (analyzing) {
            pendingAnalyze = allowed && auto
            analyzedFen = null
            bestMoveUci = null
            updateApplyBestButton()
            engine.stop()
        } else {
            pendingAnalyze = false
            if (allowed && auto) {
                analyzeNow()
                return
            }
        }
        clearAnalysisDisplay()
        setAnalysisState(AnalysisState.IDLE)
        updateAnalyzeButton()
        updateStatus(
            if (allowed) {
                getString(R.string.status_idle)
            } else {
                getString(R.string.status_waiting_side, sideModeName())
            },
        )
    }

    private fun updatePredictionToggle() {
        val enabled = Prefs.predictionEnabled(this)
        btnPredictionToggle?.text =
            getString(if (enabled) R.string.prediction_on else R.string.prediction_off)
        btnPredictionToggle?.setTextColor(
            getColor(if (enabled) R.color.accent else R.color.overlay_text_dim),
        )
        if (!enabled) {
            tvPrediction?.alpha = 0.6f
            tvPrediction?.text = getString(R.string.prediction_disabled)
        } else {
            tvPrediction?.alpha = 1f
        }
    }

    private fun togglePrediction() {
        val enabled = !Prefs.predictionEnabled(this)
        Prefs.setPredictionEnabled(this, enabled)
        updatePredictionToggle()

        val board = boardView ?: return
        if (!enabled) {
            val first = board.firstPredictionArrow()
            if (first != null) {
                board.setBestMove(first.first, first.second)
            } else {
                board.clearBestMove()
            }
            tvPrediction?.alpha = 0.6f
            tvPrediction?.text = getString(R.string.prediction_disabled)
            return
        }

        tvPrediction?.alpha = 1f
        val info = lastInfo
        val fen = board.currentFen()
        if (info != null && analyzedFen == fen) {
            setAnalysisState(AnalysisState.DONE)
            renderInfo(info, board, fen)
        } else {
            tvPrediction?.text = getString(R.string.prediction_waiting)
            analyzeNow()
        }
    }

    override fun onReady() {
        handler.post {
            if (!configured) {
                configured = true
                applyOptions()
                engine.send("isready")
                return@post
            }
            engineReady = true
            updateStatus(getString(R.string.status_engine_ready))
            if (pendingAnalyze || Prefs.autoAnalyze(this)) {
                pendingAnalyze = false
                doAnalyze()
            } else {
                setAnalysisState(AnalysisState.IDLE)
            }
        }
    }

    override fun onInfo(info: EngineInfo) {
        handler.post {
            if (info.multipv != 1) return@post
            val board = boardView ?: return@post
            val fen = board.currentFen()
            if (analyzedFen != fen) return@post
            lastInfo = info
            renderInfo(info, board, fen)
        }
    }

    private fun renderInfo(info: EngineInfo, board: ChessBoardView, fen: String) {
        bestMoveUci = info.pv.firstOrNull()
        updateApplyBestButton()
        val score = info.scoreText(board.whiteToMove())
        val nodes = String.format(Locale.US, "%,d", info.nodes)
        tvEval?.text = getString(R.string.eval_line, score, info.depth, nodes)
        tvPv?.text = info.pvText()

        if (!Prefs.predictionEnabled(this)) {
            board.clearPredictionArrows()
            tvPrediction?.alpha = 0.6f
            tvPrediction?.text = getString(R.string.prediction_disabled)
            return
        }

        tvPrediction?.alpha = 1f
        val arrows = info.pv.take(3).mapNotNull { uci ->
            if (uci.length < 4) return@mapNotNull null
            try {
                Square.valueOf(uci.substring(0, 2).uppercase(Locale.US)) to
                    Square.valueOf(uci.substring(2, 4).uppercase(Locale.US))
            } catch (_: Throwable) {
                null
            }
        }
        board.setPredictionArrows(arrows)
        val prediction = PredictionFormatter.format(fen, info.pv, 3)
        tvPrediction?.text = if (prediction.isEmpty()) {
            ""
        } else {
            getString(R.string.prediction_line, prediction)
        }
    }

    override fun onBestMove(move: String) {
        handler.post {
            val board = boardView
            val wasCurrent = board != null && analyzedFen == board.currentFen()
            analyzing = false
            updateAnalyzeButton()
            if (!isAnalysisSideAllowed()) {
                pendingAnalyze = false
                bestMoveUci = null
                board?.clearBestMove()
                updateApplyBestButton()
                setAnalysisState(AnalysisState.IDLE)
                updateStatus(getString(R.string.status_waiting_side, sideModeName()))
                return@post
            }
            if (move.isNotEmpty() && move != "(none)" && board != null && wasCurrent) {
                bestMoveUci = move
                if (!board.hasPredictionArrows()) applyBestMove(move)
                updateStatus("Langkah terbaik: $move")
            } else {
                bestMoveUci = null
                board?.clearBestMove()
                updateStatus(getString(R.string.status_idle))
            }
            updateApplyBestButton()
            if (pendingAnalyze) {
                pendingAnalyze = false
                doAnalyze()
            } else {
                setAnalysisState(
                    if (wasCurrent) AnalysisState.DONE else AnalysisState.IDLE,
                )
            }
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

    private fun applyBestMoveNow() {
        val board = boardView ?: return
        val uci = bestMoveUci ?: return
        if (analyzedFen != board.currentFen()) {
            bestMoveUci = null
            board.clearBestMove()
            updateApplyBestButton()
            return
        }
        if (!board.playUci(uci)) {
            toast(getString(R.string.toast_best_move_failed))
            bestMoveUci = null
            board.clearBestMove()
            updateApplyBestButton()
        }
    }

    override fun onError(message: String) {
        handler.post {
            bestMoveUci = null
            boardView?.clearBestMove()
            updateApplyBestButton()
            setAnalysisState(AnalysisState.ERROR)
            updateStatus(message)
            toast(message)
        }
    }

    override fun onExit() {
        handler.post {
            engineStarted = false
            engineReady = false
            configured = false
            analyzing = false
            bestMoveUci = null
            updateApplyBestButton()
            setAnalysisState(AnalysisState.ERROR)
            boardView?.clearBestMove()
            updateAnalyzeButton()
            if (rootView != null) {
                updateStatus(getString(R.string.status_engine_missing))
            }
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun pasteFen() {
        try {
            startActivity(
                Intent(this, PasteFenActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: Throwable) {
            toast(getString(R.string.toast_paste_failed))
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

    private fun updateApplyBestButton() {
        val board = boardView
        val uci = bestMoveUci
        val available = board != null && uci != null && analyzedFen == board.currentFen()
        btnApplyBest?.isEnabled = available
        btnApplyBest?.alpha = if (available) 1f else 0.4f
        btnApplyBest?.text = if (available && uci != null) {
            getString(R.string.btn_apply_best_move, uci)
        } else {
            getString(R.string.btn_apply_best)
        }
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
