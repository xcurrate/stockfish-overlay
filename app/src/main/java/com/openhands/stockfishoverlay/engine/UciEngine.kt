package com.openhands.stockfishoverlay.engine

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStreamWriter

/**
 * Minimal UCI engine client. Runs the engine as a separate process and talks to it
 * over stdin/stdout. Callbacks are delivered on the reader thread.
 */
class UciEngine {

    interface Listener {
        fun onReady()
        fun onInfo(info: EngineInfo)
        fun onBestMove(move: String)
        fun onError(message: String)
        fun onExit()
    }

    @Volatile
    var listener: Listener? = null

    @Volatile
    private var process: Process? = null

    @Volatile
    private var writer: BufferedWriter? = null

    @Volatile
    var isRunning: Boolean = false
        private set

    fun start(enginePath: String): Boolean {
        if (isRunning) return true
        return try {
            val binary = File(enginePath)
            if (!binary.exists()) {
                listener?.onError("Engine tidak ditemukan: $enginePath")
                return false
            }
            val builder = ProcessBuilder(enginePath)
            builder.directory(binary.parentFile)
            builder.redirectErrorStream(true)
            val p = builder.start()
            process = p
            writer = BufferedWriter(OutputStreamWriter(p.outputStream))
            isRunning = true
            Thread({ readLoop(p) }, "uci-reader").apply {
                isDaemon = true
                start()
            }
            send("uci")
            true
        } catch (t: Throwable) {
            isRunning = false
            listener?.onError("Gagal menjalankan engine: ${t.message}")
            false
        }
    }

    private fun readLoop(p: Process) {
        try {
            BufferedReader(InputStreamReader(p.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    dispatch(line)
                }
            }
        } catch (_: Throwable) {
            // Process ended or stream closed; handled in finally.
        } finally {
            isRunning = false
            writer = null
            listener?.onExit()
        }
    }

    private fun dispatch(line: String) {
        when {
            line == "uciok" -> send("isready")
            line == "readyok" -> listener?.onReady()
            line.startsWith("bestmove") -> {
                val move = line.split(' ').getOrNull(1) ?: ""
                listener?.onBestMove(move)
            }
            line.startsWith("info ") && line.contains(" pv ") -> {
                listener?.onInfo(EngineInfo.parse(line))
            }
        }
    }

    fun send(command: String) {
        val w = writer ?: return
        try {
            synchronized(this) {
                w.write(command)
                w.newLine()
                w.flush()
            }
        } catch (t: Throwable) {
            listener?.onError("Gagal mengirim perintah ke engine: ${t.message}")
        }
    }

    fun setOption(name: String, value: Any) = send("setoption name $name value $value")

    fun newGame() = send("ucinewgame")

    fun setPosition(fen: String) = send("position fen $fen")

    fun goDepth(depth: Int) = send("go depth $depth")

    fun goMovetime(millis: Long) = send("go movetime $millis")

    fun stop() = send("stop")

    fun quit() {
        send("quit")
        try {
            process?.destroy()
        } catch (_: Throwable) {
        }
        isRunning = false
    }
}
