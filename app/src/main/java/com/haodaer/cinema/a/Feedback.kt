package com.haodaer.cinema.a

import android.content.Context
import org.json.JSONObject

/**
 * 一键反馈（一 APP 一仓）：极播A私发版（反馈通道未接通，发送会明说失败）
 * （marker jibo-a-feedback-v1）。
 * 经极系列中继 Worker 转发，细粒度令牌只在 Worker 侧，不进包。
 * 预览与发送共用 buildPayload 逐字一致，用户点发送才联网。
 * 日志发往公开仓，先打码，预览看全再发。
 */
object Feedback {
    private const val RELAY_URL = "https://jiqing-feedback.1210614916.workers.dev/feedback"
    private const val BODY_MAX = 19000

    data class Payload(val title: String, val body: String, val version: String, val marker: String)

    fun maskSensitive(text: String): String {
        // 反馈预览/发送不露源域名（用户手写粘贴的也抹）
        var s = SourceHosts.mask(text)
        s = s.replace(Regex("://[^/@\\s:]+:[^/@\\s]+@"), "://***:***@")
        s = s.replace(Regex("(?i)(api[_-]?key|token|password|passwd|secret)=[^&\\s\"']+"), "$1=***")
        s = s.replace(Regex("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"), "***@***")
        s = s.replace(Regex("(?i)Bearer\\s+[A-Za-z0-9._~+/=-]+"), "Bearer ***")
        s = s.replace(Regex("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{4,}"), "***")
        s = s.replace(
            Regex("(?i)(\"(?:password|passwd|token|accessToken|userToken|secret|api[_-]?key)\"\\s*:\\s*\")[^\"]*(\")"),
            "$1***$2"
        )
        s = s.replace(Regex("\\b\\d{1,3}(\\.\\d{1,3}){3}\\b"), "***")
        s = s.replace(Regex("/(storage|sdcard|data|mnt|home)/[^\\s\"'\\]]*"), "/***")
        // 接口地址与密钥不外泄
        s = s.replace(Regex("(?i)(device_id|iid|cdid)[=:\\s]+[A-Za-z0-9-]{6,}"), "$1=***")
        return s
    }

    fun buildPayload(ctx: Context, note: String): Payload {
        val version = runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        }.getOrNull() ?: "?"
        val cleanNote = maskSensitive(note.trim()).replace("@", "@\u200b")
        val title = (cleanNote.lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "极播A v$version 反馈").take(100)
        val rawLog = runCatching {
            val f = DiagLog.file(ctx)
            if (f.exists()) f.readText() else ""
        }.getOrDefault("")
        val log = maskSensitive(rawLog)
        val head = buildString {
            if (cleanNote.isNotEmpty()) { appendLine(cleanNote); appendLine() }
            appendLine("- 极播A 版本：v$version")
            appendLine()
            appendLine("```")
        }
        val tail = "\n```"
        val room = (BODY_MAX - head.length - tail.length).coerceAtLeast(0)
        val logPart = when {
            log.isBlank() -> "（暂无诊断日志）"
            log.length > room -> "（日志太长，前段截断）\n" + log.takeLast(room)
            else -> log
        }
        return Payload(title, head + logPart + tail, version, "jibo-a-feedback-v1")
    }

    /** 同步发送（调用方放后台线程）。返回人话结果，成功带 Issue 编号。 */
    fun send(payload: Payload): String {
        val json = JSONObject()
            .put("app", payload.marker)
            .put("version", payload.version)
            .put("title", payload.title)
            .put("body", payload.body)
            .toString()
        var conn: java.net.HttpURLConnection? = null
        return try {
            conn = (java.net.URL(RELAY_URL).openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 20000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            conn.outputStream.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val resp = runCatching {
                (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText() ?: ""
            }.getOrDefault("")
            val obj = runCatching { JSONObject(resp) }.getOrNull()
            if (code == 200 && obj?.optBoolean("ok") == true) {
                DiagLog.log("反馈", "已发送 编号#${obj.optInt("number")}")
                "反馈已发送（编号 #${obj.optInt("number")}），谢谢。"
            } else {
                val err = obj?.optString("error")?.takeIf { it.isNotEmpty() }
                    ?: "反馈没发出去（HTTP $code），请稍后再试。"
                DiagLog.log("反馈", "发送失败 HTTP$code $err")
                err
            }
        } catch (e: Exception) {
            DiagLog.log("反馈", "发送异常 ${e.javaClass.simpleName}")
            "连不上反馈中继，检查网络后再试。"
        } finally {
            conn?.disconnect()
        }
    }
}
