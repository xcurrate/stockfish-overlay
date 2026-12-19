package com.openhands.stockfishoverlay

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    private const val NAME = "stockfish_overlay_prefs"

    const val KEY_ANALYSIS_SIDE = "analysis_side"
    const val KEY_OPACITY = "opacity"

    private const val KEY_DEPTH = "depth"
    private const val KEY_THREADS = "threads"
    private const val KEY_HASH = "hash"
    private const val KEY_AUTO = "auto"
    private const val KEY_PREDICTION = "prediction"
    private const val KEY_QUICK_WHITE = "quick_white"
    private const val KEY_SCAN_CORNERS = "scan_corners"
    private const val KEY_OVERLAY_X = "overlay_x"
    private const val KEY_OVERLAY_Y = "overlay_y"
    private const val KEY_CONTROL_X = "control_x"
    private const val KEY_CONTROL_Y = "control_y"
    private const val KEY_OVERLAY_MINIMIZED = "overlay_minimized"
    private const val KEY_OVERLAY_FLIPPED = "overlay_flipped"
    private const val KEY_LAYOUT_VERSION = "overlay_layout_version"

    const val LAYOUT_VERSION = 2

    const val MIN_DEPTH = 5
    const val MAX_DEPTH = 30
    const val MAX_THREADS = 8
    const val MIN_OPACITY = 30
    const val MAX_OPACITY = 100

    const val SIDE_BOTH = 0
    const val SIDE_WHITE = 1
    const val SIDE_BLACK = 2

    val HASH_STEPS = intArrayOf(16, 32, 64, 128, 256, 512, 1024)

    fun depth(c: Context): Int = sp(c).getInt(KEY_DEPTH, 18).coerceIn(MIN_DEPTH, MAX_DEPTH)

    fun threads(c: Context): Int = sp(c).getInt(KEY_THREADS, 2).coerceIn(1, MAX_THREADS)

    fun hash(c: Context): Int = sp(c).getInt(KEY_HASH, 128)

    fun opacity(c: Context): Int =
        sp(c).getInt(KEY_OPACITY, MAX_OPACITY).coerceIn(MIN_OPACITY, MAX_OPACITY)

    fun setOpacity(c: Context, v: Int) =
        sp(c).edit().putInt(KEY_OPACITY, v.coerceIn(MIN_OPACITY, MAX_OPACITY)).apply()

    fun autoAnalyze(c: Context): Boolean = sp(c).getBoolean(KEY_AUTO, true)

    fun analysisSide(c: Context): Int =
        sp(c).getInt(KEY_ANALYSIS_SIDE, SIDE_BOTH).coerceIn(SIDE_BOTH, SIDE_BLACK)

    fun setAnalysisSide(c: Context, v: Int) =
        sp(c).edit().putInt(KEY_ANALYSIS_SIDE, v.coerceIn(SIDE_BOTH, SIDE_BLACK)).apply()

    fun predictionEnabled(c: Context): Boolean = sp(c).getBoolean(KEY_PREDICTION, true)

    fun setPredictionEnabled(c: Context, v: Boolean) =
        sp(c).edit().putBoolean(KEY_PREDICTION, v).apply()

    fun quickScanWhiteToMove(c: Context): Boolean = sp(c).getBoolean(KEY_QUICK_WHITE, true)

    fun setQuickScanWhiteToMove(c: Context, v: Boolean) =
        sp(c).edit().putBoolean(KEY_QUICK_WHITE, v).apply()

    fun overlayX(c: Context): Int = sp(c).getInt(KEY_OVERLAY_X, Int.MIN_VALUE)

    fun overlayY(c: Context): Int = sp(c).getInt(KEY_OVERLAY_Y, Int.MIN_VALUE)

    fun setOverlayPosition(c: Context, x: Int, y: Int) {
        sp(c).edit().putInt(KEY_OVERLAY_X, x).putInt(KEY_OVERLAY_Y, y).apply()
    }

    fun controlX(c: Context): Int = sp(c).getInt(KEY_CONTROL_X, Int.MIN_VALUE)

    fun controlY(c: Context): Int = sp(c).getInt(KEY_CONTROL_Y, Int.MIN_VALUE)

    fun setControlPosition(c: Context, x: Int, y: Int) {
        sp(c).edit().putInt(KEY_CONTROL_X, x).putInt(KEY_CONTROL_Y, y).apply()
    }

    fun overlayMinimized(c: Context): Boolean = sp(c).getBoolean(KEY_OVERLAY_MINIMIZED, false)

    fun setOverlayMinimized(c: Context, v: Boolean) =
        sp(c).edit().putBoolean(KEY_OVERLAY_MINIMIZED, v).apply()

    fun overlayFlipped(c: Context): Boolean = sp(c).getBoolean(KEY_OVERLAY_FLIPPED, false)

    fun setOverlayFlipped(c: Context, v: Boolean) =
        sp(c).edit().putBoolean(KEY_OVERLAY_FLIPPED, v).apply()

    fun overlayLayoutVersion(c: Context): Int = sp(c).getInt(KEY_LAYOUT_VERSION, 0)

    fun setOverlayLayoutVersion(c: Context, v: Int) =
        sp(c).edit().putInt(KEY_LAYOUT_VERSION, v).apply()

    fun setDepth(c: Context, v: Int) = sp(c).edit().putInt(KEY_DEPTH, v).apply()

    fun setThreads(c: Context, v: Int) = sp(c).edit().putInt(KEY_THREADS, v).apply()

    fun setHash(c: Context, v: Int) = sp(c).edit().putInt(KEY_HASH, v).apply()

    fun setAutoAnalyze(c: Context, v: Boolean) = sp(c).edit().putBoolean(KEY_AUTO, v).apply()

    fun scanCorners(c: Context): FloatArray? {
        val raw = sp(c).getString(KEY_SCAN_CORNERS, null) ?: return null
        val values = raw.split(',').mapNotNull { it.toFloatOrNull() }
        if (values.size != 8) return null
        return values.toFloatArray()
    }

    fun setScanCorners(c: Context, corners: FloatArray) {
        if (corners.size != 8) return
        sp(c).edit().putString(KEY_SCAN_CORNERS, corners.joinToString(",")).apply()
    }

    fun registerListener(c: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp(c).registerOnSharedPreferenceChangeListener(listener)
    }

    fun unregisterListener(c: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener) {
        sp(c).unregisterOnSharedPreferenceChangeListener(listener)
    }

    private fun sp(c: Context) = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)
}
