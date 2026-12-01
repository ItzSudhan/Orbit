package dev.orbit.desktop.model

import java.io.File
import java.io.PrintWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Tiny logger: stderr + `<dataDir>/orbit.log` (rotated at 2 MB). */
object Log {
    private var writer: PrintWriter? = null
    private val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS")

    @Synchronized
    fun setup(dir: File) {
        runCatching {
            dir.mkdirs()
            val f = File(dir, "orbit.log")
            if (f.length() > 2_000_000) f.renameTo(File(dir, "orbit.log.1"))
            writer = PrintWriter(f.outputStream().let { java.io.FileOutputStream(f, true) }.bufferedWriter(), true)
        }
    }

    @Synchronized
    private fun write(level: String, msg: String) {
        val line = "${LocalDateTime.now().format(fmt)} $level $msg"
        System.err.println(line)
        writer?.println(line)
    }

    fun info(msg: String) = write("INFO ", msg)
    fun warn(msg: String) = write("WARN ", msg)
    fun error(msg: String) = write("ERROR", msg)
    fun debug(msg: String) { if (System.getenv("ORBIT_VERBOSE") == "1") write("DEBUG", msg) }
}
