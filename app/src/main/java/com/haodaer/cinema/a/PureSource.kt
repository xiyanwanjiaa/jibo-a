package com.haodaer.cinema.a

/**
 * 接口地址纯逻辑（无 Android 依赖）：TVBox 配置 URL / CMS api 基址归一化，
 * 界面/日志/反馈露出前打码。包内自带 TVBox 配置槽位（assets/tvbox_builtin.json）
 * 与解析器；用户在「我的」填的接口覆盖自带槽位，清空恢复自带。
 */
object SourceHosts {
    fun normalize(raw: String?): String {
        val value = raw?.trim()?.trimEnd('/') ?: return ""
        if (!value.startsWith("https://") && !value.startsWith("http://")) return ""
        val authority = value.substringAfter("://").substringBefore('/')
        if (!authority.contains('.') || !authority.all { it.isLetterOrDigit() || it in ".-:" }) return ""
        return value
    }
    fun candidates(raw: String?): List<String> =
        normalize(raw).takeIf { it.isNotEmpty() }?.let { listOf(it) } ?: emptyList()
    fun effective(raw: String?): String = normalize(raw)
    fun mask(text: String?): String {
        val out = text ?: ""
        return Regex("(?i)https?://[^\\s\"']+").replace(out) { m ->
            if (m.value.contains("github.com", true)) m.value else "***"
        }
    }
    fun isBuiltin(raw: String?): Boolean = normalize(raw).isEmpty()
}
