package com.openhands.stockfishoverlay

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.widget.Button
import android.widget.CheckBox
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.File

class MainActivity : Activity() {

    private lateinit var tvEngineStatus: TextView
    private lateinit var tvDepth: TextView
    private lateinit var tvThreads: TextView
    private lateinit var tvHash: TextView
    private lateinit var tvOpacity: TextView
    private lateinit var sbDepth: SeekBar
    private lateinit var sbThreads: SeekBar
    private lateinit var sbHash: SeekBar
    private lateinit var sbOpacity: SeekBar
    private lateinit var cbAuto: CheckBox
    private lateinit var btnSideWhite: Button
    private lateinit var btnSideBlack: Button
    private lateinit var btnSideBoth: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvEngineStatus = findViewById(R.id.tvEngineStatus)
        tvDepth = findViewById(R.id.tvDepth)
        tvThreads = findViewById(R.id.tvThreads)
        tvHash = findViewById(R.id.tvHash)
        tvOpacity = findViewById(R.id.tvOpacity)
        sbDepth = findViewById(R.id.sbDepth)
        sbThreads = findViewById(R.id.sbThreads)
        sbHash = findViewById(R.id.sbHash)
        sbOpacity = findViewById(R.id.sbOpacity)
        cbAuto = findViewById(R.id.cbAuto)
        btnSideWhite = findViewById(R.id.btnSideWhite)
        btnSideBlack = findViewById(R.id.btnSideBlack)
        btnSideBoth = findViewById(R.id.btnSideBoth)

        sbDepth.max = Prefs.MAX_DEPTH - Prefs.MIN_DEPTH
        sbDepth.progress = Prefs.depth(this) - Prefs.MIN_DEPTH
        sbThreads.max = Prefs.MAX_THREADS - 1
        sbThreads.progress = Prefs.threads(this) - 1
        sbHash.max = Prefs.HASH_STEPS.size - 1
        sbHash.progress = Prefs.HASH_STEPS.indexOf(Prefs.hash(this)).coerceAtLeast(0)
        sbOpacity.max = Prefs.MAX_OPACITY - Prefs.MIN_OPACITY
        sbOpacity.progress = Prefs.opacity(this) - Prefs.MIN_OPACITY
        cbAuto.isChecked = Prefs.autoAnalyze(this)

        onSeek(sbDepth) { Prefs.setDepth(this, it + Prefs.MIN_DEPTH) }
        onSeek(sbThreads) { Prefs.setThreads(this, it + 1) }
        onSeek(sbHash) { Prefs.setHash(this, Prefs.HASH_STEPS[it]) }
        onSeek(sbOpacity) { Prefs.setOpacity(this, it + Prefs.MIN_OPACITY) }
        cbAuto.setOnCheckedChangeListener { _, checked -> Prefs.setAutoAnalyze(this, checked) }
        btnSideWhite.setOnClickListener { chooseAnalysisSide(Prefs.SIDE_WHITE) }
        btnSideBlack.setOnClickListener { chooseAnalysisSide(Prefs.SIDE_BLACK) }
        btnSideBoth.setOnClickListener { chooseAnalysisSide(Prefs.SIDE_BOTH) }

        findViewById<Button>(R.id.btnShow).setOnClickListener { startOverlay() }
        findViewById<Button>(R.id.btnHide).setOnClickListener {
            stopService(Intent(this, FloatingWindowService::class.java))
            toast("Jendela melayang dihentikan")
        }
        findViewById<Button>(R.id.btnPermission).setOnClickListener { openOverlaySettings() }
        findViewById<Button>(R.id.btnBattery).setOnClickListener {
            requestIgnoreBatteryOptimizations()
        }

        updateLabels()
        requestNotificationPermission()
    }

    override fun onResume() {
        super.onResume()
        updateLabels()
        updateEngineStatus()
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            toast(getString(R.string.toast_no_overlay_permission))
            openOverlaySettings()
            return
        }
        val intent = Intent(this, FloatingWindowService::class.java)
            .setAction(FloatingWindowService.ACTION_SHOW)
        startForegroundService(intent)
    }

    private fun openOverlaySettings() {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        startActivity(intent)
    }

    private fun updateLabels() {
        tvDepth.text = getString(R.string.depth_label, Prefs.depth(this))
        tvThreads.text = getString(R.string.threads_label, Prefs.threads(this))
        tvHash.text = getString(R.string.hash_label, Prefs.HASH_STEPS[sbHash.progress])
        tvOpacity.text = getString(R.string.opacity_label, Prefs.opacity(this))
        val mode = Prefs.analysisSide(this)
        styleAnalysisSideButton(btnSideWhite, mode == Prefs.SIDE_WHITE)
        styleAnalysisSideButton(btnSideBlack, mode == Prefs.SIDE_BLACK)
        styleAnalysisSideButton(btnSideBoth, mode == Prefs.SIDE_BOTH)
    }

    private fun chooseAnalysisSide(mode: Int) {
        if (Prefs.analysisSide(this) == mode) return
        Prefs.setAnalysisSide(this, mode)
        updateLabels()
        toast(getString(R.string.analysis_side_changed, analysisSideName()))
    }

    private fun styleAnalysisSideButton(button: Button, selected: Boolean) {
        button.alpha = if (selected) 1f else 0.55f
        button.setTypeface(null, if (selected) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun analysisSideName(): String = getString(
        when (Prefs.analysisSide(this)) {
            Prefs.SIDE_WHITE -> R.string.mode_white
            Prefs.SIDE_BLACK -> R.string.mode_black
            else -> R.string.mode_both
        },
    )

    private fun updateEngineStatus() {
        val binary = File(applicationInfo.nativeLibraryDir, "libstockfish.so")
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "?"
        val overlay = if (Settings.canDrawOverlays(this)) "OK" else "BELUM"
        val engine = if (binary.exists()) "ADA" else "TIDAK ADA"
        val power = getSystemService(POWER_SERVICE) as PowerManager
        val battery = if (power.isIgnoringBatteryOptimizations(packageName)) "OK" else "BELUM"
        tvEngineStatus.text = buildString {
            appendLine("ABI perangkat : $abi")
            appendLine("Izin overlay : $overlay")
            appendLine("Baterai      : $battery")
            appendLine("Engine       : $engine")
            append(binary.absolutePath)
        }
    }

    private fun requestIgnoreBatteryOptimizations() {
        val power = getSystemService(POWER_SERVICE) as PowerManager
        if (power.isIgnoringBatteryOptimizations(packageName)) {
            toast(getString(R.string.battery_optimization_done))
            return
        }
        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                ),
            )
        } catch (_: Throwable) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Throwable) {
                toast(getString(R.string.battery_optimization_failed))
            }
        }
    }

    private fun onSeek(bar: SeekBar, onChange: (Int) -> Unit) {
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                onChange(progress)
                updateLabels()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
