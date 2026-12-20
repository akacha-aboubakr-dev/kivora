package com.kivora.tv.data.remote

import okhttp3.*
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object Http {
    const val DEFAULT_UA = "Mozilla/5.0 (Linux; Android 11; AndroidTV) AppleWebKit/537.36 Kivora/1.0"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .followRedirects(true).followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    fun request(url: String, ua: String = ""): Request =
        Request.Builder().url(url).header("User-Agent", ua.ifBlank { DEFAULT_UA }).build()

    fun get(url: String, ua: String = ""): Response {
        val r = client.newCall(request(url, ua)).execute()
        if (!r.isSuccessful) { val c = r.code; r.close(); throw IOException("HTTP $c") }
        return r
    }

    /** Downloads [url] to [dest]; transparently unzips gzip payloads. */
    fun download(url: String, dest: File, ua: String = "", onBytes: (Long) -> Unit = {}) {
        get(url, ua).use { resp ->
            val body = resp.body ?: throw IOException("empty body")
            body.byteStream().buffered(64 * 1024).use { raw ->
                raw.mark(2)
                val b0 = raw.read(); val b1 = raw.read()
                raw.reset()
                val src = if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(raw, 64 * 1024) else raw
                dest.outputStream().buffered(64 * 1024).use { out ->
                    val buf = ByteArray(64 * 1024); var total = 0L
                    while (true) {
                        val n = src.read(buf); if (n < 0) break
                        out.write(buf, 0, n); total += n; onBytes(total)
                    }
                }
            }
        }
    }
}
