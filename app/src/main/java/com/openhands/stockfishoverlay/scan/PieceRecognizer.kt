package com.openhands.stockfishoverlay.scan

import android.content.Context
import android.graphics.Bitmap
import org.tensorflow.lite.Interpreter
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Runs the bundled 13-class TFLite chess-piece classifier on an already-warped
 * 1024x1024 board image. The model expects 64x64 RGB squares normalized to [0,1].
 *
 * Class order is fixed and must match tools/train_piece_classifier.py:
 * empty, white P/N/B/R/Q/K, black p/n/b/r/q/k.
 */
class PieceRecognizer(context: Context) : Closeable {

    companion object {
        const val INPUT_SIZE = 64
        const val NUM_CLASSES = 13
        const val CONFIDENCE_THRESHOLD = 0.70f
        const val CLASS_EMPTY = 0

        val CLASS_CHARS = charArrayOf(
            '\u0000', 'P', 'N', 'B', 'R', 'Q', 'K',
            'p', 'n', 'b', 'r', 'q', 'k',
        )

        private const val MODEL_ASSET = "chess_pieces.tflite"

        // Must match MARGIN_FRAC in tools/train_piece_classifier.py.
        private const val MARGIN_FRAC = 0.0f
    }

    data class Result(
        val squares: Array<Char?>,
        val confidences: FloatArray,
    ) {
        val averageConfidence: Float
            get() = if (confidences.isEmpty()) 0f else confidences.average().toFloat()

        val pieceCount: Int
            get() = squares.count { it != null }

        fun uncertain(threshold: Float = CONFIDENCE_THRESHOLD): BooleanArray =
            BooleanArray(confidences.size) { confidences[it] < threshold }
    }

    private val interpreter: Interpreter
    private val inputBuffer: ByteBuffer
    private val outputBuffer: Array<FloatArray>

    init {
        val model = loadModel(context)
        interpreter = Interpreter(model, Interpreter.Options().apply { setNumThreads(2) })

        val inputShape = interpreter.getInputTensor(0).shape()
        val outputShape = interpreter.getOutputTensor(0).shape()
        require(
            inputShape.size == 4 &&
                inputShape[1] == INPUT_SIZE &&
                inputShape[2] == INPUT_SIZE &&
                inputShape[3] == 3
        ) { "Unexpected model input shape: ${inputShape.contentToString()}" }
        require(
            outputShape.size == 2 &&
                outputShape[0] == 1 &&
                outputShape[1] == NUM_CLASSES
        ) { "Unexpected model output shape: ${outputShape.contentToString()}" }

        inputBuffer = ByteBuffer
            .allocateDirect(4 * INPUT_SIZE * INPUT_SIZE * 3)
            .order(ByteOrder.nativeOrder())
        outputBuffer = Array(1) { FloatArray(NUM_CLASSES) }
    }

    fun recognize(board: Bitmap): Result {
        val side = minOf(board.width, board.height)
        val cell = side / 8
        require(cell > 0) { "Board bitmap too small" }

        val squares = arrayOfNulls<Char>(64)
        val confidences = FloatArray(64)
        val pixels = IntArray(INPUT_SIZE * INPUT_SIZE)
        val margin = (cell * MARGIN_FRAC).toInt()
        val squareSize = cell - 2 * margin

        for (rank in 0 until 8) {
            for (file in 0 until 8) {
                val crop = Bitmap.createBitmap(
                    board,
                    file * cell + margin,
                    rank * cell + margin,
                    squareSize,
                    squareSize,
                )
                val scaled = Bitmap.createScaledBitmap(crop, INPUT_SIZE, INPUT_SIZE, true)
                if (crop !== scaled) crop.recycle()
                scaled.getPixels(pixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)
                scaled.recycle()

                inputBuffer.rewind()
                for (pixel in pixels) {
                    inputBuffer.putFloat(((pixel shr 16) and 0xFF) / 255f)
                    inputBuffer.putFloat(((pixel shr 8) and 0xFF) / 255f)
                    inputBuffer.putFloat((pixel and 0xFF) / 255f)
                }
                inputBuffer.rewind()

                interpreter.run(inputBuffer, outputBuffer)
                val probs = outputBuffer[0]
                var best = 0
                for (i in 1 until NUM_CLASSES) {
                    if (probs[i] > probs[best]) best = i
                }
                val index = rank * 8 + file
                squares[index] = if (best == CLASS_EMPTY) null else CLASS_CHARS[best]
                confidences[index] = probs[best]
            }
        }
        return Result(squares, confidences)
    }

    override fun close() {
        interpreter.close()
    }

    private fun loadModel(context: Context): ByteBuffer {
        context.assets.openFd(MODEL_ASSET).use { fd ->
            FileInputStream(fd.fileDescriptor).channel.use { channel ->
                return channel.map(
                    FileChannel.MapMode.READ_ONLY,
                    fd.startOffset,
                    fd.declaredLength,
                )
            }
        }
    }
}
