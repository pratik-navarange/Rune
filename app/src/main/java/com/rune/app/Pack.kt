package com.rune.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/** Downloads the full dictionary pack once and imports it. Needs Config.PACK_URL. */
object Pack {
    var state by mutableIntStateOf(0)     // 0 not installed, 1 downloading, 2 installed, 3 failed
    var percent by mutableIntStateOf(0)
    var count by mutableIntStateOf(0)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun refresh() { count = Store.packCount(); state = if (count > 0) 2 else 0 }
    fun remove() { Store.packClear(); refresh() }

    fun start(ctx: Context) {
        if (state == 1 || Config.PACK_URL.isBlank()) return
        val dir = ctx.applicationContext.cacheDir
        state = 1
        percent = 0
        scope.launch {
            try {
                val tmp = File(dir, "pack.tsv.gz")
                val c = URL(Config.PACK_URL).openConnection() as HttpURLConnection
                c.connectTimeout = 10000
                c.readTimeout = 30000
                if (c.responseCode != 200) throw IllegalStateException("HTTP " + c.responseCode)
                val total = c.contentLengthLong
                c.inputStream.use { ins ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) percent = (done * 90 / total).toInt()
                        }
                    }
                }
                percent = 92
                GZIPInputStream(tmp.inputStream()).bufferedReader().useLines { Store.packImport(it) }
                tmp.delete()
                refresh()
            } catch (e: Exception) { state = 3 }
        }
    }
}
