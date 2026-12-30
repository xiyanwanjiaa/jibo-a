package com.haodaer.cinema.a

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Kazumi 现成规则运行时：规则不抄进包，启动/播放时从公开规则仓拉
 * index.json + 各规则 JSON（MIT，Predidit/KazumiRules 上游），本机缓存。
 * 支持 api 模式（MacCMS JSON，直达选集直链）与 XPath 模式
 * （searchList/searchName/searchResult/chapterRoads/chapterResult 五段，
 * 播放页嗅探 m3u8/mp4 直链）。规则只做选择器，不执行远程代码。
 */
object Kazumi {
    private val REPOS = listOf(
        "https://raw.githubusercontent.com/JHeyzo/KazumiRules/main/",
        "https://cdn.jsdelivr.net/gh/JHeyzo/KazumiRules@main/"
    )
    private val http = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()

    data class Rule(
        val name: String, val baseUrl: String, val searchUrl: String,
        val searchList: String, val searchName: String, val searchResult: String,
        val chapterRoads: String, val chapterResult: String,
        val usePost: Boolean, val userAgent: String, val referer: String,
        val searchMode: String, val chapterMode: String,
        val searchApiUrl: String, val chapterApiUrl: String,
        val sourceTemplate: String
    )

    @Volatile private var cached: List<Rule>? = null

    private fun getText(url: String, ua: String = "", referer: String = ""): String {
        val b = Request.Builder().url(url)
            .header("User-Agent", ua.ifEmpty { "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36" })
        if (referer.isNotEmpty()) b.header("Referer", referer)
        http.newCall(b.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
            return text
        }
    }

    private fun parseRule(o: JSONObject): Rule? {
        val name = o.optString("name"); if (name.isEmpty()) return null
        val sApi = o.optJSONObject("searchApiConfig")
        val cApi = o.optJSONObject("chapterApiConfig")
        return Rule(
            name = name,
            baseUrl = o.optString("baseURL"),
            searchUrl = o.optString("searchURL"),
            searchList = o.optString("searchList"),
            searchName = o.optString("searchName"),
            searchResult = o.optString("searchResult"),
            chapterRoads = o.optString("chapterRoads"),
            chapterResult = o.optString("chapterResult"),
            usePost = o.optBoolean("usePost", false),
            userAgent = o.optString("userAgent"),
            referer = o.optString("referer"),
            searchMode = o.optString("searchMode"),
            chapterMode = o.optString("chapterMode"),
            searchApiUrl = sApi?.optJSONObject("request")?.optString("url") ?: "",
            chapterApiUrl = cApi?.optJSONObject("request")?.optString("url") ?: "",
            sourceTemplate = sApi?.optString("sourceTemplate") ?: ""
        )
    }

    /** 拉规则（本机缓存优先，缓存缺失才联网；失败返回空并记日志不崩）。 */
    fun rules(context: Context?): List<Rule> {
        cached?.let { return it }
        val dir = context?.let { File(it.filesDir, "kazumi_rules") }
        val out = mutableListOf<Rule>()
        // 先读本机缓存
        dir?.listFiles { f -> f.name.endsWith(".json") && f.name != "index.json" }
            ?.forEach { f ->
                runCatching { parseRule(JSONObject(f.readText()))?.let(out::add) }
            }
        if (out.isEmpty()) {
            for (repo in REPOS) {
                if (out.isNotEmpty()) break
                runCatching {
                    val index = JSONArray(getText(repo + "index.json"))
                    val fetched = mutableListOf<Rule>()
                    for (i in 0 until index.length()) {
                        val name = index.optJSONObject(i)?.optString("name") ?: continue
                        runCatching {
                            val text = getText(repo + name + ".json")
                            parseRule(JSONObject(text))?.let { r ->
                                fetched.add(r)
                                dir?.mkdirs()
                                dir?.let { File(it, "$name.json").writeText(text) }
                            }
                        }.onFailure { DiagLog.log("源", "Kazumi 规则 $name 拉取失败") }
                    }
                    if (fetched.isNotEmpty()) { out += fetched }
                }.onFailure { DiagLog.log("源", "Kazumi 规则仓拉取失败，换镜像") }
            }
        }
        val result = out.distinctBy { it.name }
        if (result.isNotEmpty()) cached = result
        DiagLog.log("源", "Kazumi 规则 ${result.size} 条就绪")
        return result
    }

    private fun abs(base: String, href: String): String = when {
        href.startsWith("http") -> href
        href.startsWith("//") -> "https:$href"
        href.startsWith("/") -> {
            val u = runCatching { java.net.URL(base) }.getOrNull()
            if (u != null) "${u.protocol}://${u.host}$href" else href
        }
        else -> base.trimEnd('/') + "/" + href
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    /** api 模式规则的 CMS 接口基址（给现有 CMS 解析器当线路）。 */
    fun cmsSites(context: Context?): List<AnimeApi.TvSite> =
        rules(context).filter { it.searchApiUrl.contains("api.php") }
            .map { AnimeApi.TvSite("kaz-${it.name}", it.name, it.searchApiUrl.trimEnd('/'), 1) }

    /**
     * XPath 规则按番名找播放线路：搜索→详情→线路选集→播放页嗅探直链。
     * 返回 (线路名, 集名 to 直链) 列表；单条规则失败只记日志不挡其他规则。
     */
    fun linesForTitle(context: Context?, title: String, episodeIndex: Int): List<Pair<String, List<Pair<String, String>>>> {
        val out = mutableListOf<Pair<String, List<Pair<String, String>>>>()
        for (rule in rules(context)) {
            if (rule.searchMode == "api" || rule.searchList.isEmpty()) continue
            runCatching {
                val searchUrl = abs(rule.baseUrl, rule.searchUrl
                    .replace("@keyword", enc(title)).replace("@", enc(title)))
                val html = getText(searchUrl, rule.userAgent, rule.referer)
                val doc = Jsoup.parse(html, searchUrl)
                val nodes = doc.selectXpath(rule.searchList)
                var detailUrl = ""
                for (node in nodes) {
                    val name = runCatching {
                        node.selectXpath(rule.searchName).firstOrNull()?.text()?.trim().orEmpty()
                    }.getOrDefault("")
                    val href = runCatching {
                        val el = node.selectXpath(rule.searchResult).firstOrNull()
                        el?.attr("href")?.ifEmpty { el.attr("abs:href") }.orEmpty()
                    }.getOrDefault("")
                    if (href.isEmpty()) continue
                    if (name.contains(title) || title.contains(name)) { detailUrl = abs(searchUrl, href); break }
                    if (detailUrl.isEmpty()) detailUrl = abs(searchUrl, href)
                }
                if (detailUrl.isEmpty()) return@runCatching
                val detailHtml = getText(detailUrl, rule.userAgent, rule.referer)
                val detail = Jsoup.parse(detailHtml, detailUrl)
                val roads = detail.selectXpath(rule.chapterRoads)
                roads.forEachIndexed { ri, road ->
                    val eps = runCatching { road.selectXpath(rule.chapterResult) }.getOrDefault(emptyList())
                    val epLinks = eps.mapNotNull { el ->
                        val href = el.attr("href").ifEmpty { el.attr("abs:href") }
                        if (href.isEmpty()) null else el.text().trim() to abs(detailUrl, href)
                    }
                    if (epLinks.isEmpty()) return@forEachIndexed
                    // 只嗅探目标集播放页（集号匹配优先，退回同序）
                    val target = epLinks.firstOrNull {
                        Regex("(\\d+)").find(it.first)?.groupValues?.get(1)?.toIntOrNull() == episodeIndex
                    } ?: epLinks.getOrNull(episodeIndex - 1) ?: return@forEachIndexed
                    val stream = sniff(target.second, rule)
                    if (stream.isNotEmpty()) {
                        out.add("${rule.name}·线路${ri + 1}" to listOf(target.first to stream))
                    }
                }
            }.onFailure {
                DiagLog.log("源", "Kazumi 规则 ${rule.name} 取播放失败：${SourceHosts.mask(it.message)}")
            }
        }
        return out
    }

    /** 播放页嗅探直链：m3u8/mp4（反转义后正则取首个，iframe 再跟一层）。 */
    private fun sniff(pageUrl: String, rule: Rule, depth: Int = 0): String {
        if (pageUrl.contains(".m3u8") || pageUrl.contains(".mp4")) return pageUrl
        val html = runCatching { getText(pageUrl, rule.userAgent, rule.referer) }.getOrDefault("")
        if (html.isEmpty()) return ""
        val text = html.replace("\\/", "/").replace("&amp;", "&")
        Regex("""https?://[^\s"'<>\\]+?\.(?:m3u8|mp4)(?:\?[^\s"'<>\\]*)?""")
            .find(text)?.value?.let { return it }
        if (depth < 1) {
            val iframe = Regex("""<iframe[^>]+src=["']([^"']+)["']""").find(text)?.groupValues?.get(1)
            if (!iframe.isNullOrEmpty()) return sniff(abs(pageUrl, iframe), rule, depth + 1)
        }
        return ""
    }
}
