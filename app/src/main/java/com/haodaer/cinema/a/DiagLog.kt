package com.haodaer.cinema.a

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 本机诊断日志：只存本机，一键反馈预览后点发送才联网。 */
object DiagLog {
    @Volatile private var logFile: File? = null
    private val fmt = SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA)

    fun init(ctx: Context) {
        logFile = File(ctx.applicationContext.filesDir, "diag.log")
    }

    fun file(ctx: Context): File {
        init(ctx)
        return logFile!!
    }

    @Synchronized
    fun log(tag: String, rawMsg: String) {
        // 诊断输出不露源域名：写入与 logcat 前统一打码
        val msg = SourceHosts.mask(rawMsg)
        val f = logFile ?: return
        runCatching {
            if (f.exists() && f.length() > 256 * 1024) {
                val tail = f.readText().takeLast(128 * 1024)
                f.writeText(tail)
            }
            f.appendText("${fmt.format(Date())} [$tag] $msg\n")
        }
        android.util.Log.i("JiboA", "[$tag] $msg")
    }
}
