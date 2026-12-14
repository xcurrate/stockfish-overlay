package com.openhands.stockfishoverlay.scan

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast
import com.openhands.stockfishoverlay.FloatingWindowService
import com.openhands.stockfishoverlay.R

/**
 * Invisible activity that asks the system for one-shot screen capture permission.
 * The result is handed to [FloatingWindowService], which performs the capture after
 * this activity has finished so the underlying chess app is visible again.
 */
@SuppressLint("Deprecated")
class ScreenCapturePermissionActivity : Activity() {

    companion object {
        private const val REQUEST_CAPTURE = 1001
    }

    private var quickScan = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            finish()
            return
        }
        quickScan = intent.getBooleanExtra(FloatingWindowService.EXTRA_QUICK_SCAN, false)
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return

        if (resultCode == RESULT_OK && data != null) {
            startForegroundService(
                Intent(this, FloatingWindowService::class.java)
                    .setAction(FloatingWindowService.ACTION_CAPTURE_SCREEN)
                    .putExtra(FloatingWindowService.EXTRA_RESULT_CODE, resultCode)
                    .putExtra(FloatingWindowService.EXTRA_RESULT_DATA, data)
                    .putExtra(FloatingWindowService.EXTRA_QUICK_SCAN, quickScan),
            )
        } else {
            Toast.makeText(this, R.string.scan_permission_denied, Toast.LENGTH_SHORT).show()
            startForegroundService(
                Intent(this, FloatingWindowService::class.java)
                    .setAction(FloatingWindowService.ACTION_SCAN_CANCELLED),
            )
        }
        finish()
    }
}
