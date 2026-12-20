package com.kivora.tv.util

import com.kivora.tv.ServiceLocator
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tiny persistent event log (Settings > Diagnostic) to explain data problems after the fact. */
object Diag {
    private val fmt = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)
    private fun file() = File(ServiceLocator.app.filesDir, "diag.log")

    @Synchronized fun log(msg: String) {
        runCatching {
            val f = file()
            f.appendText("${fmt.format(Date())}  $msg\n")
            if (f.length() > 64_000) f.writeText(f.readLines().takeLast(250).joinToString("\n") + "\n")
        }
    }

    fun tail(n: Int = 60): List<String> = runCatching { file().readLines().takeLast(n).reversed() }.getOrDefault(emptyList())
}
