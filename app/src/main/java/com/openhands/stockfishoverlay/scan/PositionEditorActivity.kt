package com.openhands.stockfishoverlay.scan

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.github.bhlangonijr.chesslib.Board
import com.openhands.stockfishoverlay.FloatingWindowService
import com.openhands.stockfishoverlay.R
import com.openhands.stockfishoverlay.ui.BoardSetupView

/**
 * Manual digitizer: the captured board image is a reference, while the user assigns
 * pieces to the 8x8 overlay. The resulting FEN is sent to the floating overlay.
 */
class PositionEditorActivity : Activity() {

    companion object {
        const val EXTRA_IMAGE_PATH = "image_path"
        const val EXTRA_AUTO_RECOGNIZE = "auto_recognize"
        const val EXTRA_WHITE_TO_MOVE = "white_to_move"
    }

    private lateinit var boardView: BoardSetupView
    private lateinit var tvFen: TextView
    private lateinit var etEnPassant: EditText
    private lateinit var cbK: CheckBox
    private lateinit var cbQ: CheckBox
    private lateinit var cbk: CheckBox
    private lateinit var cbq: CheckBox
    private lateinit var btnSide: Button
    private lateinit var btnAuto: Button
    private lateinit var btnAnalyze: Button
    private lateinit var btnValidate: Button
    private lateinit var btnUndoSetup: Button
    private lateinit var btnRedoSetup: Button
    private lateinit var tvAutoStatus: TextView

    private val paletteViews = mutableListOf<TextView>()
    private var selectedPalette: TextView? = null
    private var whiteToMove = true
    private var boardBitmap: Bitmap? = null
    private var autoRunning = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_position_editor)

        boardView = findViewById(R.id.boardSetup)
        tvFen = findViewById(R.id.tvFen)
        etEnPassant = findViewById(R.id.etEnPassant)
        cbK = findViewById(R.id.cbK)
        cbQ = findViewById(R.id.cbQ)
        cbk = findViewById(R.id.cbk)
        cbq = findViewById(R.id.cbq)
        btnSide = findViewById(R.id.btnSide)
        btnAuto = findViewById(R.id.btnAuto)
        btnAnalyze = findViewById(R.id.btnAnalyze)
        btnValidate = findViewById(R.id.btnValidate)
        btnUndoSetup = findViewById(R.id.btnUndoSetup)
        btnRedoSetup = findViewById(R.id.btnRedoSetup)
        tvAutoStatus = findViewById(R.id.tvAutoStatus)

        val path = intent.getStringExtra(EXTRA_IMAGE_PATH)
        val bitmap = path?.let { BitmapFactory.decodeFile(it) }
        if (bitmap == null) {
            Toast.makeText(this, R.string.scan_capture_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        boardBitmap = bitmap
        whiteToMove = intent.getBooleanExtra(EXTRA_WHITE_TO_MOVE, true)
        boardView.setBitmap(bitmap)
        boardView.onChanged = {
            updateFen()
            updateUndoRedoButtons()
        }

        setupPalette()
        updateSideButton()
        updateFen()
        updateUndoRedoButtons()

        btnSide.setOnClickListener {
            whiteToMove = !whiteToMove
            updateSideButton()
            updateFen()
        }
        cbK.setOnCheckedChangeListener { _, _ -> updateFen() }
        cbQ.setOnCheckedChangeListener { _, _ -> updateFen() }
        cbk.setOnCheckedChangeListener { _, _ -> updateFen() }
        cbq.setOnCheckedChangeListener { _, _ -> updateFen() }
        etEnPassant.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) = updateFen()
        })

        findViewById<Button>(R.id.btnRotate).setOnClickListener {
            boardView.toggleRotation()
        }
        findViewById<Button>(R.id.btnStart).setOnClickListener {
            boardView.setInitialPosition()
        }
        findViewById<Button>(R.id.btnClear).setOnClickListener {
            boardView.clearBoard()
        }
        btnUndoSetup.setOnClickListener {
            boardView.undo()
            updateUndoRedoButtons()
        }
        btnRedoSetup.setOnClickListener {
            boardView.redo()
            updateUndoRedoButtons()
        }
        btnAuto.setOnClickListener { runAutoRecognition() }
        btnValidate.setOnClickListener {
            val error = validatePosition()
            val message = if (error == null) {
                getString(R.string.fen_valid)
            } else {
                getString(R.string.fen_invalid, error)
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }
        btnAnalyze.setOnClickListener { sendFen() }
        findViewById<Button>(R.id.btnCancel).setOnClickListener { finish() }

        if (intent.getBooleanExtra(EXTRA_AUTO_RECOGNIZE, true)) {
            runAutoRecognition()
        }
    }

    private fun runAutoRecognition() {
        if (autoRunning) return
        val bitmap = boardBitmap ?: return
        autoRunning = true
        btnAuto.isEnabled = false
        btnAnalyze.isEnabled = false
        btnValidate.isEnabled = false
        tvAutoStatus.text = getString(R.string.auto_running)

        Thread {
            var result: PieceRecognizer.Result? = null
            var failure: Throwable? = null
            try {
                val recognizer = PieceRecognizer(this)
                try {
                    result = recognizer.recognize(bitmap)
                } finally {
                    recognizer.close()
                }
            } catch (t: Throwable) {
                failure = t
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                autoRunning = false
                btnAuto.isEnabled = true
                btnAnalyze.isEnabled = true
                btnValidate.isEnabled = true
                val recognized = result
                if (recognized == null) {
                    tvAutoStatus.text = getString(R.string.auto_failed)
                    Toast.makeText(
                        this,
                        failure?.message ?: getString(R.string.auto_failed),
                        Toast.LENGTH_LONG,
                    ).show()
                } else {
                    applyAutoRecognition(recognized)
                }
            }
        }.start()
    }

    private fun applyAutoRecognition(result: PieceRecognizer.Result) {
        val squares = result.squares
        val uncertain = result.uncertain()
        boardView.setSquares(squares, uncertain)

        val rights = FenBuilder.sanitizeCastling(squares, "KQkq")
        cbK.isChecked = 'K' in rights
        cbQ.isChecked = 'Q' in rights
        cbk.isChecked = 'k' in rights
        cbq.isChecked = 'q' in rights
        updateFen()

        val average = (result.averageConfidence * 100).toInt()
        val low = uncertain.count { it }
        tvAutoStatus.text = getString(R.string.auto_result, result.pieceCount, average, low)

        val error = FenBuilder.validate(squares, rights, etEnPassant.text.toString())
        if (error != null) {
            tvAutoStatus.append("\n" + getString(R.string.fen_invalid, error))
        }
    }

    private fun setupPalette() {
        val container = findViewById<LinearLayout>(R.id.palette)
        for (piece in "KQRBNPkqrbnp") {
            addPaletteItem(container, piece, glyphFor(piece))
        }
        addEraseItem(container)
    }

    @SuppressLint("SetTextI18n")
    private fun addPaletteItem(container: LinearLayout, piece: Char, glyph: String) {
        val view = TextView(this).apply {
            text = glyph
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.BLACK)
            background = getDrawable(R.drawable.bg_palette)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginEnd = dp(4)
            }
        }
        view.setOnClickListener {
            boardView.setCurrentPiece(piece)
            markSelected(view)
            boardView.selectedCell()?.let { boardView.setPieceAt(it, piece) }
        }
        container.addView(view)
        paletteViews.add(view)
    }

    @SuppressLint("SetTextI18n")
    private fun addEraseItem(container: LinearLayout) {
        val view = TextView(this).apply {
            text = getString(R.string.palette_empty)
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#FFD32F2F"))
            background = getDrawable(R.drawable.bg_palette)
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply {
                marginStart = dp(6)
            }
        }
        view.setOnClickListener {
            boardView.setEraseMode()
            markSelected(view)
            boardView.selectedCell()?.let { boardView.setPieceAt(it, null) }
        }
        container.addView(view)
        paletteViews.add(view)
    }

    private fun markSelected(view: TextView) {
        selectedPalette?.isSelected = false
        selectedPalette = view
        view.isSelected = true
    }

    private fun updateSideButton() {
        btnSide.text = getString(if (whiteToMove) R.string.side_white else R.string.side_black)
    }

    private fun updateUndoRedoButtons() {
        btnUndoSetup.isEnabled = boardView.canUndo()
        btnUndoSetup.alpha = if (btnUndoSetup.isEnabled) 1f else 0.4f
        btnRedoSetup.isEnabled = boardView.canRedo()
        btnRedoSetup.alpha = if (btnRedoSetup.isEnabled) 1f else 0.4f
    }

    private fun updateFen() {
        tvFen.text = buildFen()
    }

    private fun buildFen(): String {
        return FenBuilder.toFen(
            boardView.getSquares(),
            whiteToMove,
            castlingString(),
            etEnPassant.text.toString(),
        )
    }

    private fun castlingString(): String = buildString {
        if (cbK.isChecked) append('K')
        if (cbQ.isChecked) append('Q')
        if (cbk.isChecked) append('k')
        if (cbq.isChecked) append('q')
    }

    /** Returns null when valid, otherwise an error message. */
    private fun validatePosition(): String? {
        val squares = boardView.getSquares()
        val castling = castlingString()
        val enPassant = etEnPassant.text.toString()
        val error = FenBuilder.validate(squares, castling, enPassant)
        if (error != null) return error

        val fen = FenBuilder.toFen(squares, whiteToMove, castling, enPassant)
        return try {
            Board().loadFromFen(fen)
            null
        } catch (t: Throwable) {
            t.message ?: getString(R.string.fen_invalid_generic)
        }
    }

    private fun sendFen() {
        val error = validatePosition()
        if (error != null) {
            Toast.makeText(this, getString(R.string.fen_invalid, error), Toast.LENGTH_SHORT).show()
            return
        }
        val fen = buildFen()
        try {
            startForegroundService(
                Intent(this, FloatingWindowService::class.java)
                    .setAction(FloatingWindowService.ACTION_SET_FEN)
                    .putExtra(FloatingWindowService.EXTRA_FEN, fen),
            )
            Toast.makeText(this, R.string.fen_sent, Toast.LENGTH_SHORT).show()
            finishAffinity()
        } catch (_: Throwable) {
            Toast.makeText(this, R.string.fen_send_failed, Toast.LENGTH_SHORT).show()
        }
    }

    private fun glyphFor(piece: Char): String = when (piece) {
        'K' -> "\u2654"
        'Q' -> "\u2655"
        'R' -> "\u2656"
        'B' -> "\u2657"
        'N' -> "\u2658"
        'P' -> "\u2659"
        'k' -> "\u265A"
        'q' -> "\u265B"
        'r' -> "\u265C"
        'b' -> "\u265D"
        'n' -> "\u265E"
        'p' -> "\u265F"
        else -> ""
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
