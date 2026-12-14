package com.openhands.stockfishoverlay.scan

import android.app.Activity
import android.content.ClipboardManager
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import com.github.bhlangonijr.chesslib.Board
import com.openhands.stockfishoverlay.FloatingWindowService
import com.openhands.stockfishoverlay.R

/**
 * Focused, transparent activity used to read the clipboard on Android 10+.
 * Overlay windows are not focusable, so clipboard reads from the service are denied.
 */
class PasteFenActivity : Activity() {

    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && !handled) {
            handled = true
            pasteFromClipboard()
        }
    }

    private fun pasteFromClipboard() {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val text = cm.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        if (text.isNullOrBlank()) {
            showAndFinish(R.string.toast_clipboard_empty)
            return
        }

        try {
            Board().loadFromFen(text)
        } catch (_: Throwable) {
            showAndFinish(R.string.toast_clipboard_empty)
            return
        }

        try {
            startForegroundService(
                Intent(this, FloatingWindowService::class.java)
                    .setAction(FloatingWindowService.ACTION_SET_FEN)
                    .putExtra(FloatingWindowService.EXTRA_FEN, text),
            )
            showAndFinish(R.string.fen_sent)
        } catch (_: Throwable) {
            showAndFinish(R.string.fen_send_failed)
        }
    }

    private fun showAndFinish(message: Int) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        finish()
    }
}
