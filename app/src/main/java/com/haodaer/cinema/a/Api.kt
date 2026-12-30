package com.haodaer.cinema.a

import android.content.Context
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64
import java.util.Calendar
import java.util.concurrent.TimeUnit

data class Drama(
    val id: String, val title: String, val cover: String, val intro: String,
    val episodes: Int, val remark: String = "", val tags: List<String> = emptyList(),
    val rank: Int = 0, val metric: String = ""
)
data class Episode(val id: String, val index: Int, val title: String)
data class PlayInfo(
    val url: String, val quality: Int, val codec: String,
    val durationMs: Long = 0
)
data class HomePage(val items: List<Drama>, val nextOffset: Int, val hasMore: Boolean, val sessionId: String)
data class RankContext(
    val cellId: String, val sessionId: String, val rankVersion: String,
    val nextOffset: Int, val rankBase: Int
)
data class RankPage(
    val items: List<Drama>, val context: RankContext?, val hasMore: Boolean,
    val boardName: String, val updatedText: String
)
data class Season(val number: Int, val drama: Drama, val onlineDate: String = "")
data class DanmakuItem(val id: String, val text: String, val timeMs: Long, val colorArgb: Long = 0L)
data class DanmakuPage(val items: List<DanmakuItem>, val nextMs: Long, val total: Int)

/**
 * 动漫版源层（底盘照极播G，只换源）：
 * - Bangumi（api.bgm.tv）管资料：每日放送 / 本季 / 热门 / 高分 / 搜索 / 详情 / 章节。
 * - TVBox 接口管播放：包内自带配置槽位 assets/tvbox_builtin.json + 解析器，
 *   「我的」可填 TVBox 配置 URL 或苹果CMS api 基址覆盖；只接 type=1（CMS JSON）
 *   多线路，type=3 远程 spider.jar 不执行（明说跳过）。
 * - 弹弹play 管弹幕：需用户在「我的」填 AppId/AppSecret，按番名+集数匹配。
 * - 里模式：本机开关，默认关；开后才放行 Bangumi NSFW 条目与 TVBox 里番分类。
 *   不接 I 站、不联动极播I。里番具体站源走用户填的 TVBox 接口，不内嵌抓取解析。
 * 接口/流地址不进界面日志反馈（SourceHosts.mask）。
 */
class AnimeApi(private val appContext: Context? = null) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(25, TimeUnit.SECONDS).build()

    @Volatile var customHost: String = ""
    @Volatile var deviceId: String = ""
    @Volatile var installId: String = ""
    @Volatile var liMode: Boolean = false
    @Volatile var dandanAppId: String = ""
    @Volatile var dandanAppSecret: String = ""
    var onDeviceChanged: ((String, String) -> Unit)? = null
    var onHostSwitched: ((String) -> Unit)? = null
    @Volatile var lastHostNote: String = ""
        private set

    data class TagCategory(val id: String, val name: String)
    data class TvSite(val key: String, val name: String, val api: String, val type: Int)

    private val titleCache = mutableMapOf<String, String>()
    private val dandanEpisodeCache = mutableMapOf<String, Long>()
    private var sitesCache: Pair<String, List<TvSite>>? = null

    private fun getText(url: String, headers: Map<String, String> = emptyMap()): String {
        val b = Request.Builder().url(url)
            .header("User-Agent", "JiboA/0.1.0 (Android)")
            .header("Accept", "application/json")
        headers.forEach { (k, v) -> b.header(k, v) }
        http.newCall(b.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("接口 HTTP ${resp.code}")
            return text
        }
    }

    private fun getJson(url: String): JSONObject {
        val text = getText(url)
        return try { JSONObject(text) } catch (_: Exception) {
            throw IllegalStateException("接口返回格式异常")
        }
    }

    private fun postJson(url: String, body: JSONObject, headers: Map<String, String> = emptyMap()): JSONObject {
        val b = Request.Builder().url(url)
            .header("User-Agent", "JiboA/0.1.0 (Android)")
            .header("Accept", "application/json")
            .post(body.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
        headers.forEach { (k, v) -> b.header(k, v) }
        http.newCall(b.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IllegalStateException("接口 HTTP ${resp.code}")
            return try { JSONObject(text) } catch (_: Exception) {
                throw IllegalStateException("接口返回格式异常")
            }
        }
    }

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // ---------------- Bangumi ----------------
    private fun bgmDrama(o: JSONObject): Drama? {
        val id = o.optInt("id", 0); if (id <= 0) return null
        val nsfw = o.optBoolean("nsfw", false)
        if (nsfw && !liMode) return null
        val title = o.optString("name_cn").ifEmpty { o.optString("name") }
        if (title.isEmpty()) return null
        val images = o.optJSONObject("images")
        val cover = images?.optString("large")?.ifEmpty { images.optString("common") } ?: ""
        val rating = o.optJSONObject("rating")
        val score = rating?.optDouble("score", 0.0) ?: 0.0
        val rank = rating?.optInt("rank", 0) ?: 0
        val eps = o.optInt("eps", 0).takeIf { it > 0 } ?: o.optInt("total_episodes", 0)
        val tags = mutableListOf<String>()
        o.optJSONArray("tags")?.let { arr ->
            for (i in 0 until minOf(arr.length(), 6)) {
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotEmpty() }?.let(tags::add)
            }
        }
        if (nsfw) tags.add(0, "里")
        val remark = listOf(
            if (score > 0) "★%.1f".format(score) else "",
            o.optString("date"),
            if (eps > 0) "共${eps}集" else ""
        ).filter { it.isNotEmpty() }.joinToString(" · ")
        val drama = Drama(
            id = "bgm:$id", title = title, cover = cover,
            intro = o.optString("summary"), episodes = eps,
            remark = remark, tags = tags, rank = rank,
            metric = if (score > 0) "%.1f".format(score) else ""
        )
        synchronized(titleCache) { titleCache[drama.id] = title }
        return drama
    }

    private fun bgmSearch(keyword: String, sort: String, offset: Int, nsfw: Boolean?, airRange: Pair<String, String>? = null): HomePage {
        val filter = JSONObject().put("type", JSONArray().put(2))
        if (nsfw != null) filter.put("nsfw", nsfw)
        if (airRange != null) filter.put("air_date", JSONArray().put(">=" + airRange.first).put("<" + airRange.second))
        val body = JSONObject().put("keyword", keyword).put("sort", sort).put("filter", filter)
        val json = postJson(
            "https://api.bgm.tv/v0/search/subjects?limit=24&offset=$offset", body
        )
        val data = json.optJSONArray("data") ?: JSONArray()
        val items = (0 until data.length()).mapNotNull { data.optJSONObject(it)?.let(::bgmDrama) }
        val total = json.optInt("total", items.size)
        return HomePage(items, offset + 24, offset + 24 < total, "")
    }

    private fun seasonRange(): Pair<String, String> {
        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR); val month = cal.get(Calendar.MONTH) + 1
        val startMonth = when (month) { in 1..3 -> 1; in 4..6 -> 4; in 7..9 -> 7; else -> 10 }
        val endYear = if (startMonth == 10) year + 1 else year
        val endMonth = if (startMonth == 10) 1 else startMonth + 3
        return "%04d-%02d-01".format(year, startMonth) to "%04d-%02d-01".format(endYear, endMonth)
    }

    private fun calendarDay(weekdayId: Int): List<Drama> {
        val text = getText("https://api.bgm.tv/calendar")
        val arr = try { JSONArray(text) } catch (_: Exception) {
            throw IllegalStateException("Bangumi 放送表返回格式异常")
        }
        for (i in 0 until arr.length()) {
            val day = arr.optJSONObject(i) ?: continue
            if (day.optJSONObject("weekday")?.optInt("id", 0) == weekdayId) {
                val items = day.optJSONArray("items") ?: JSONArray()
                return (0 until items.length()).mapNotNull { items.optJSONObject(it)?.let(::bgmDrama) }
            }
        }
        return emptyList()
    }

    private fun todayWeekdayId(): Int {
        // Bangumi weekday.id: 1=周一 … 7=周日
        return when (Calendar.getInstance().get(Calendar.DAY_OF_WEEK)) {
            Calendar.MONDAY -> 1; Calendar.TUESDAY -> 2; Calendar.WEDNESDAY -> 3
            Calendar.THURSDAY -> 4; Calendar.FRIDAY -> 5; Calendar.SATURDAY -> 6
            else -> 7
        }
    }

    // ---------------- TVBox / CMS ----------------
    fun tvSites(): List<TvSite> {
        val key = customHost.trim()
        sitesCache?.let { if (it.first == key) return it.second }
        val sites = mutableListOf<TvSite>()
        var skippedType3 = 0
        fun addFromConfig(json: JSONObject) {
            val arr = json.optJSONArray("sites") ?: return
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val type = s.optInt("type", -1)
                val api = s.optString("api").trim()
                if (type == 3) { skippedType3++; continue }
                if (type != 1 || !api.startsWith("http")) continue
                sites.add(
                    TvSite(
                        key = s.optString("key").ifEmpty { "site$i" },
                        name = s.optString("name").ifEmpty { "线路${i + 1}" },
                        api = api.trimEnd('/'), type = type
                    )
                )
            }
        }
        val custom = SourceHosts.normalize(customHost)
        if (custom.isNotEmpty()) {
            if (custom.contains("api.php") || custom.contains("/provide/vod")) {
                sites.add(TvSite("custom", "自填线路", custom, 1))
            } else {
                addFromConfig(getJson(custom))
            }
        } else {
            // 自带配置槽位 + Kazumi 现成规则 api 线路（开箱即看，不用填接口）
            val text = appContext?.assets?.open("tvbox_builtin.json")
                ?.bufferedReader()?.use { it.readText() }
            if (!text.isNullOrBlank()) runCatching { addFromConfig(JSONObject(text)) }
            sites.addAll(Kazumi.cmsSites(appContext))
        }
        if (skippedType3 > 0) {
            lastHostNote = "TVBox 接口里 $skippedType3 个 type3 源需远程代码，已跳过不执行"
            onHostSwitched?.invoke(lastHostNote)
        }
        val result = sites.distinctBy { it.key + it.api }
        sitesCache = key to result
        return result
    }

    private fun cmsUrl(site: TvSite, params: Map<String, String>): String {
        val sep = if (site.api.contains('?')) "&" else "?"
        return site.api + sep + params.entries.joinToString("&") { "${it.key}=${enc(it.value)}" }
    }

    private fun cmsDrama(site: TvSite, o: JSONObject): Drama? {
        val vodId = o.optString("vod_id"); if (vodId.isEmpty()) return null
        val title = o.optString("vod_name"); if (title.isEmpty()) return null
        val typeName = o.optString("type_name")
        val isLi = typeName.contains("里番") || typeName.contains("伦理") ||
            o.optString("vod_class").contains("里番")
        if (isLi && !liMode) return null
        val drama = Drama(
            id = "cms:${site.key}:$vodId", title = title,
            cover = o.optString("vod_pic"),
            intro = o.optString("vod_content").replace(Regex("<[^>]+>"), "").trim(),
            episodes = 0,
            remark = o.optString("vod_remarks"),
            tags = listOf(typeName, site.name).filter { it.isNotEmpty() }
        )
        synchronized(titleCache) { titleCache[drama.id] = title }
        return drama
    }

    private fun cmsList(site: TvSite, params: Map<String, String>): List<JSONObject> {
        val json = getJson(cmsUrl(site, params))
        val list = json.optJSONArray("list") ?: JSONArray()
        return (0 until list.length()).mapNotNull { list.optJSONObject(it) }
    }

    private fun cmsSearchAll(keyword: String): List<Drama> {
        val out = mutableListOf<Drama>()
        for (site in tvSites()) {
            runCatching {
                cmsList(site, mapOf("ac" to "videolist", "wd" to keyword, "pg" to "1"))
                    .mapNotNull { cmsDrama(site, it) }
            }.onSuccess { out += it }
                .onFailure { DiagLog.log("源", "线路 ${site.name} 搜索失败：${SourceHosts.mask(it.message)}") }
        }
        return out.distinctBy { it.id }
    }

    /** 解析 vod_play_from / vod_play_url：线路 $$$ 分隔，集 # 分隔，名$地址。 */
    private fun parsePlayLines(o: JSONObject): List<Pair<String, List<Pair<String, String>>>> {
        val froms = o.optString("vod_play_from").split("\$\$\$")
        val urls = o.optString("vod_play_url").split("\$\$\$")
        return urls.mapIndexed { i, group ->
            val lineName = froms.getOrNull(i)?.trim()?.ifEmpty { "线路${i + 1}" } ?: "线路${i + 1}"
            val eps = group.split('#').mapNotNull { part ->
                val p = part.trim(); if (p.isEmpty()) return@mapNotNull null
                val name = p.substringBefore('$').trim()
                val url = p.substringAfter('$', "").trim()
                if (url.startsWith("http")) name.ifEmpty { "正片" } to url else null
            }
            lineName to eps
        }.filter { it.second.isNotEmpty() }
    }

    private fun epIndexFromName(name: String, fallback: Int): Int {
        val m = Regex("(\\d+)").find(name)
        return m?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..9999 } ?: fallback
    }

    private fun encodeEpisode(title: String, index: Int): String {
        val raw = "$title\u0001$index"
        return "ep:" + Base64.getUrlEncoder().withoutPadding()
            .encodeToString(raw.toByteArray(Charsets.UTF_8))
    }

    private fun decodeEpisode(id: String): Pair<String, Int>? {
        if (!id.startsWith("ep:")) return null
        return runCatching {
            val raw = String(Base64.getUrlDecoder().decode(id.removePrefix("ep:")), Charsets.UTF_8)
            raw.substringBefore('\u0001') to (raw.substringAfter('\u0001').toIntOrNull() ?: 1)
        }.getOrNull()
    }

    // ---------------- 首页 / 榜单 / 类目 ----------------
    fun home(offset: Int = 0, sessionId: String = "", genre: String = "today"): HomePage {
        return when {
            genre == "today" -> HomePage(calendarDay(todayWeekdayId()), 0, false, "")
            genre.startsWith("week:") -> HomePage(
                calendarDay(genre.removePrefix("week:").toIntOrNull() ?: todayWeekdayId()), 0, false, ""
            )
            genre == "season" -> bgmSearch("", "heat", offset, if (liMode) null else false, seasonRange())
            genre == "hot" -> bgmSearch("", "heat", offset, if (liMode) null else false)
            genre == "rank" -> bgmSearch("", "rank", offset, if (liMode) null else false)
            genre == "li" -> {
                if (!liMode) throw IllegalStateException("里模式未开，去「我的」打开后再看")
                bgmSearch("", "heat", offset, true)
            }
            genre.startsWith("cms:") -> {
                val parts = genre.split(":", limit = 3)
                val site = tvSites().firstOrNull { it.key == parts.getOrNull(1) }
                    ?: throw IllegalStateException("这条 TVBox 线路不在当前接口里，换接口后重试")
                val page = offset / 24 + 1
                val items = cmsList(
                    site, mapOf(
                        "ac" to "videolist", "pg" to page.toString(),
                        "t" to (parts.getOrNull(2) ?: "")
                    )
                ).mapNotNull { cmsDrama(site, it) }
                HomePage(items, offset + 24, items.size >= 20, "")
            }
            else -> HomePage(calendarDay(todayWeekdayId()), 0, false, "")
        }
    }

    fun ranking(group: String, sub: String, context: RankContext? = null): RankPage {
        val offset = context?.nextOffset ?: 0
        val page = when (sub) {
            "rank" -> bgmSearch("", "rank", offset, if (liMode) null else false)
            "season" -> bgmSearch("", "heat", offset, if (liMode) null else false, seasonRange())
            "li" -> {
                if (!liMode) throw IllegalStateException("里模式未开，去「我的」打开后再看")
                bgmSearch("", "heat", offset, true)
            }
            else -> bgmSearch("", "heat", offset, if (liMode) null else false)
        }
        val ctx = if (page.hasMore) RankContext("", "", "", page.nextOffset, offset) else null
        return RankPage(page.items, ctx, page.hasMore, "Bangumi", "")
    }

    fun tagCategories(): List<TagCategory> {
        val out = mutableListOf<TagCategory>()
        listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日").forEachIndexed { i, name ->
            out.add(TagCategory("week:${i + 1}", name + "放送"))
        }
        // TVBox 各线路分类（拉不到的线路明说日志，不挡 Bangumi 类目）
        for (site in tvSites()) {
            runCatching {
                val json = getJson(cmsUrl(site, mapOf("ac" to "list")))
                val cls = json.optJSONArray("class") ?: JSONArray()
                for (i in 0 until cls.length()) {
                    val c = cls.optJSONObject(i) ?: continue
                    val typeId = c.optString("type_id"); val typeName = c.optString("type_name")
                    if (typeId.isEmpty() || typeName.isEmpty()) continue
                    val isLi = typeName.contains("里番") || typeName.contains("伦理")
                    if (isLi && !liMode) continue
                    out.add(TagCategory("cms:${site.key}:$typeId", "${site.name}·$typeName"))
                }
            }.onFailure {
                DiagLog.log("源", "线路 ${site.name} 分类拉取失败：${SourceHosts.mask(it.message)}")
            }
        }
        return out
    }

    fun tagPage(cateId: String, offset: Int = 0, sessionId: String = ""): HomePage =
        home(offset, sessionId, cateId)

    fun search(keyword: String, offset: Int = 0): List<Drama> {
        val kw = keyword.trim(); if (kw.isEmpty()) return emptyList()
        val bgm = runCatching {
            bgmSearch(kw, "match", offset, if (liMode) null else false).items
        }.getOrElse {
            DiagLog.log("源", "Bangumi 搜索失败：${SourceHosts.mask(it.message)}")
            emptyList()
        }
        val cms = if (offset == 0) cmsSearchAll(kw) else emptyList()
        // Bangumi 资料在前（详情选集齐），TVBox 直达条目在后（能直接播）
        return (bgm + cms).distinctBy { it.id }
    }

    // ---------------- 详情 / 选集 ----------------
    fun detail(seriesId: String): Pair<Drama?, List<Episode>> {
        return when {
            seriesId.startsWith("bgm:") -> {
                val id = seriesId.removePrefix("bgm:")
                val subject = getJson("https://api.bgm.tv/v0/subjects/$id")
                val drama = bgmDrama(subject)
                    ?: throw IllegalStateException("这条 Bangumi 条目不可见（里模式未开或条目已删）")
                val eps = mutableListOf<Episode>()
                var offset = 0
                while (eps.size < 1000) {
                    val json = getJson(
                        "https://api.bgm.tv/v0/episodes?subject_id=$id&type=0&limit=100&offset=$offset"
                    )
                    val data = json.optJSONArray("data") ?: JSONArray()
                    if (data.length() == 0) break
                    for (i in 0 until data.length()) {
                        val e = data.optJSONObject(i) ?: continue
                        val sort = e.optDouble("sort", (eps.size + 1).toDouble()).toInt()
                        val index = if (sort > 0) sort else eps.size + 1
                        val name = e.optString("name_cn").ifEmpty { e.optString("name") }
                        eps.add(Episode(encodeEpisode(drama.title, index), index, name))
                    }
                    offset += data.length()
                    if (offset >= json.optInt("total", offset)) break
                }
                if (eps.isEmpty()) {
                    val count = drama.episodes.takeIf { it > 0 } ?: 1
                    for (i in 1..count) eps.add(Episode(encodeEpisode(drama.title, i), i, ""))
                }
                drama.copy(episodes = eps.size) to eps.distinctBy { it.index }.sortedBy { it.index }
            }
            seriesId.startsWith("cms:") -> {
                val parts = seriesId.split(":", limit = 3)
                val site = tvSites().firstOrNull { it.key == parts.getOrNull(1) }
                    ?: throw IllegalStateException("这条 TVBox 线路不在当前接口里，换接口后重试")
                val vodId = parts.getOrNull(2) ?: throw IllegalStateException("条目编号缺失")
                val rows = cmsList(site, mapOf("ac" to "videolist", "ids" to vodId))
                val row = rows.firstOrNull() ?: throw IllegalStateException("线路没返回这部番的详情")
                val drama = cmsDrama(site, row) ?: throw IllegalStateException("这部番不可见（里模式未开）")
                val lines = parsePlayLines(row)
                if (lines.isEmpty()) throw IllegalStateException("线路没给播放地址（可能要解析，当前只接直链）")
                val maxCount = lines.maxOf { it.second.size }
                val eps = (1..maxCount).map { i ->
                    Episode(encodeEpisode(drama.title, i), i, "")
                }
                // 直达条目的线路地址先缓存，播放时按集号取，避免再搜一遍
                synchronized(playCache) { playCache[drama.title] = lines }
                drama.copy(episodes = eps.size) to eps
            }
            else -> throw IllegalStateException("未知条目来源")
        }
    }

    fun seasons(drama: Drama): List<Season> {
        // Bangumi 相关条目里找同系列季（relations），拉不到返回空不假报
        if (!drama.id.startsWith("bgm:")) return emptyList()
        val id = drama.id.removePrefix("bgm:")
        val text = getText("https://api.bgm.tv/v0/subjects/$id/subjects")
        val arr = try { JSONArray(text) } catch (_: Exception) { return emptyList() }
        val out = mutableListOf<Season>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val relation = o.optString("relation")
            if (relation !in listOf("续集", "前传", "主线故事", "相同世界观")) continue
            val sid = o.optInt("id", 0); if (sid <= 0) continue
            val title = o.optString("name_cn").ifEmpty { o.optString("name") }
            if (title.isEmpty()) continue
            out.add(
                Season(
                    out.size + 1,
                    Drama("bgm:$sid", title, o.optJSONObject("images")?.optString("large") ?: "", "", 0, relation),
                    o.optString("date")
                )
            )
        }
        return out
    }

    // ---------------- 播放 ----------------
    private val playCache = mutableMapOf<String, List<Pair<String, List<Pair<String, String>>>>>()

    private fun linesForTitle(title: String, episodeIndex: Int = 1): List<Pair<String, List<Pair<String, String>>>> {
        synchronized(playCache) { playCache["$title#$episodeIndex"]?.let { return it } }
        val sites = tvSites()
        val merged = mutableListOf<Pair<String, List<Pair<String, String>>>>()
        for (site in sites) {
            runCatching {
                val rows = cmsList(site, mapOf("ac" to "videolist", "wd" to title, "pg" to "1"))
                val best = rows.firstOrNull {
                    it.optString("vod_name").contains(title) || title.contains(it.optString("vod_name"))
                } ?: rows.firstOrNull()
                if (best != null) {
                    parsePlayLines(best).forEach { (line, eps) ->
                        merged.add("${site.name}·$line" to eps)
                    }
                }
            }.onFailure {
                DiagLog.log("源", "线路 ${site.name} 取播放失败：${SourceHosts.mask(it.message)}")
            }
        }
        // Kazumi XPath 规则线路（番剧站现成规则，播放页嗅探直链）
        merged.addAll(Kazumi.linesForTitle(appContext, title, episodeIndex))
        if (merged.isEmpty()) {
            throw IllegalStateException("内置线路里没搜到《$title》，等线路更新或在「我的」填 TVBox 接口")
        }
        synchronized(playCache) { playCache["$title#$episodeIndex"] = merged }
        return merged
    }

    fun playInfo(videoId: String): PlayInfo = playInfos(videoId).first()

    fun playInfos(videoId: String): List<PlayInfo> {
        val (title, index) = decodeEpisode(videoId)
            ?: throw IllegalStateException("集编号无法识别，返回详情重进")
        val lines = linesForTitle(title, index)
        val out = mutableListOf<PlayInfo>()
        for ((lineName, eps) in lines) {
            val hit = eps.firstOrNull { epIndexFromName(it.first, -1) == index }
                ?: eps.getOrNull(index - 1)
                ?: continue
            val quality = when {
                hit.second.contains("1080") || hit.first.contains("1080") -> 1080
                hit.second.contains("720") || hit.first.contains("720") -> 720
                hit.second.contains("480") || hit.first.contains("480") -> 480
                else -> 0
            }
            out.add(PlayInfo(url = hit.second, quality = quality, codec = lineName))
        }
        if (out.isEmpty()) throw IllegalStateException("线路里没有第${index}集，可能还没更新到这集")
        return out
    }

    // ---------------- 弹弹play 弹幕 ----------------
    private fun dandanSign(path: String): Map<String, String> {
        if (dandanAppId.isBlank() || dandanAppSecret.isBlank()) {
            throw IllegalStateException("弹弹play 密钥未填，去「我的」填 AppId/AppSecret 后才有弹幕")
        }
        val ts = (System.currentTimeMillis() / 1000).toString()
        val raw = dandanAppId + ts + path + dandanAppSecret
        val sig = Base64.getEncoder().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        )
        return mapOf("X-AppId" to dandanAppId, "X-Timestamp" to ts, "X-Signature" to sig)
    }

    private fun dandanEpisodeId(title: String, index: Int): Long {
        val cacheKey = "$title#$index"
        synchronized(dandanEpisodeCache) { dandanEpisodeCache[cacheKey]?.let { return it } }
        val path = "/api/v2/match"
        val body = JSONObject()
            .put("fileName", "$title 第${index}集")
            .put("matchMode", "hashAndFileName")
        val json = postJson("https://api.dandanplay.net$path", body, dandanSign(path))
        val matches = json.optJSONArray("matches") ?: JSONArray()
        val first = matches.optJSONObject(0)
            ?: throw IllegalStateException("弹弹play 没匹配到《$title》第${index}集弹幕")
        val epId = first.optLong("episodeId", 0)
        if (epId <= 0) throw IllegalStateException("弹弹play 匹配结果缺集编号")
        synchronized(dandanEpisodeCache) { dandanEpisodeCache[cacheKey] = epId }
        return epId
    }

    fun danmaku(seriesId: String, videoId: String, startMs: Long, durationMs: Long): DanmakuPage {
        val (title, index) = decodeEpisode(videoId)
            ?: (synchronized(titleCache) { titleCache[seriesId] } ?: throw IllegalStateException("弹幕缺番名")) to 1
        val epId = dandanEpisodeId(title, index)
        val path = "/api/v2/comment/$epId"
        val json = getJsonWithHeaders(
            "https://api.dandanplay.net$path?withRelated=true&chConvert=1", dandanSign(path)
        )
        val comments = json.optJSONArray("comments") ?: JSONArray()
        val all = mutableListOf<DanmakuItem>()
        for (i in 0 until comments.length()) {
            val c = comments.optJSONObject(i) ?: continue
            // p: 时间(秒),模式,颜色,用户
            val p = c.optString("p").split(',')
            val timeMs = ((p.getOrNull(0)?.toDoubleOrNull() ?: continue) * 1000).toLong()
            val color = p.getOrNull(2)?.toLongOrNull() ?: 0L
            val text = c.optString("m"); if (text.isEmpty()) continue
            all.add(
                DanmakuItem(
                    id = c.optString("cid").ifEmpty { "dd-$i-$timeMs" },
                    text = text, timeMs = timeMs,
                    colorArgb = if (color > 0) (0xFF000000L or color) else 0L
                )
            )
        }
        all.sortBy { it.timeMs }
        val windowEnd = if (durationMs > 0) minOf(startMs + 120_000, durationMs) else startMs + 120_000
        val items = all.filter { it.timeMs in startMs until windowEnd }
        return DanmakuPage(items, windowEnd, all.size)
    }

    private fun getJsonWithHeaders(url: String, headers: Map<String, String>): JSONObject {
        val text = getText(url, headers)
        return try { JSONObject(text) } catch (_: Exception) {
            throw IllegalStateException("接口返回格式异常")
        }
    }
}
