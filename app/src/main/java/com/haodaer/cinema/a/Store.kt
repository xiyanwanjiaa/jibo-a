package com.haodaer.cinema.a

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class HistoryEntry(
    val drama: Drama, val episodeIndex: Int, val positionMs: Long, val updatedAt: Long
)
data class DownloadEntry(
    val dramaId: String, val title: String, val episodeIndex: Int,
    val filePath: String, val sizeBytes: Long, val doneAt: Long
)

/** 本地账本：追更 / 观看历史（续播）/ 下载记录，纯本地不联网。 */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("jibo_a", 0)

    // ---- 源与设备（内置源默认，空/占位落回内置主源） ----
    var sourceHost: String
        get() = SourceHosts.effective(prefs.getString("source_host", ""))
        set(value) = prefs.edit().putString("source_host", SourceHosts.effective(value)).apply()
    /** 下载目录 SAF tree uri，空=默认本机应用目录。 */
    var downloadDirUri: String
        get() = prefs.getString("download_dir_uri", "") ?: ""
        set(value) = prefs.edit().putString("download_dir_uri", value).apply()
    var downloadDirName: String
        get() = prefs.getString("download_dir_name", "") ?: ""
        set(value) = prefs.edit().putString("download_dir_name", value).apply()
    /** 里模式：默认关；开后才放行 NSFW 条目与里番分类。不接 I 站。 */
    var liMode: Boolean
        get() = prefs.getBoolean("li_mode", false)
        set(value) = prefs.edit().putBoolean("li_mode", value).apply()
    var dandanAppId: String
        get() = prefs.getString("dandan_app_id", "") ?: ""
        set(value) = prefs.edit().putString("dandan_app_id", value.trim()).apply()
    var dandanAppSecret: String
        get() = prefs.getString("dandan_app_secret", "") ?: ""
        set(value) = prefs.edit().putString("dandan_app_secret", value.trim()).apply()
    var deviceId: String
        get() = prefs.getString("device_id", "") ?: ""
        set(value) = prefs.edit().putString("device_id", value).apply()
    var installId: String
        get() = prefs.getString("install_id", "") ?: ""
        set(value) = prefs.edit().putString("install_id", value).apply()
    var agreed: Boolean
        get() = prefs.getBoolean("agreed", false)
        set(value) = prefs.edit().putBoolean("agreed", value).apply()

    // ---- 主题：0跟随系统 1白天 2黑夜；色号见 MainActivity THEMES ----
    var themeMode: Int
        get() = prefs.getInt("theme_mode", 0)
        set(value) = prefs.edit().putInt("theme_mode", value).apply()
    var themeColor: Int
        get() = prefs.getInt("theme_color", 0)
        set(value) = prefs.edit().putInt("theme_color", value).apply()
    var danmakuOn: Boolean
        get() = prefs.getBoolean("danmaku_on", true)
        set(value) = prefs.edit().putBoolean("danmaku_on", value).apply()
    var danmakuDensity: Int
        get() = prefs.getInt("danmaku_density", 1)
        set(value) = prefs.edit().putInt("danmaku_density", value).apply()
    var danmakuFont: Int
        get() = prefs.getInt("danmaku_font", 1)
        set(value) = prefs.edit().putInt("danmaku_font", value).apply()
    var danmakuSpeed: Int
        get() = prefs.getInt("danmaku_speed", 1)
        set(value) = prefs.edit().putInt("danmaku_speed", value).apply()
    var danmakuArea: Int
        get() = prefs.getInt("danmaku_area", 0)
        set(value) = prefs.edit().putInt("danmaku_area", value).apply()
    var danmakuStroke: Boolean
        get() = prefs.getBoolean("danmaku_stroke", true)
        set(value) = prefs.edit().putBoolean("danmaku_stroke", value).apply()
    var danmakuBlock: String
        get() = prefs.getString("danmaku_block", "") ?: ""
        set(value) = prefs.edit().putString("danmaku_block", value).apply()
    var danmakuAlpha: Float
        get() = prefs.getFloat("danmaku_alpha", 0.9f)
        set(value) = prefs.edit().putFloat("danmaku_alpha", value).apply()
    /** 播放内核：exo（默认，HLS 直连最稳）/ mpv / ijk */
    var playerKernel: String
        get() = prefs.getString("player_kernel", "exo") ?: "exo"
        set(value) = prefs.edit().putString("player_kernel", value).apply()
    /** 臻彩滤镜（仅MPV，动漫档）：默认关（照极播G v0.1.30 同步，
     * 没手动开过的升级后为关，手动开过保持）；打开自动切 MPV。 */
    var zhencaiOn: Boolean
        get() = prefs.getBoolean("zhencai_on", false)
        set(value) = prefs.edit().putBoolean("zhencai_on", value).apply()
    /** Anime4K 超分（仅MPV，与臻彩互斥）：默认关，打开自动切 MPV。 */
    var superResOn: Boolean
        get() = prefs.getBoolean("super_res_on", false)
        set(value) = prefs.edit().putBoolean("super_res_on", value).apply()
    /** ROOT GPU 调度：默认关；无 root 自动降级明说，退出播放恢复。 */
    var rootSchedOn: Boolean
        get() = prefs.getBoolean("root_sched_on", false)
        set(value) = prefs.edit().putBoolean("root_sched_on", value).apply()
    var tabletMode: Boolean
        get() = prefs.getBoolean("tablet_mode", false)
        set(value) = prefs.edit().putBoolean("tablet_mode", value).apply()
    // ---- 下载设置（照小果形态真接线）----
    var dlQuality: Int // 0自动优先高清 720 1080
        get() = prefs.getInt("dl_quality", 0)
        set(v) = prefs.edit().putInt("dl_quality", v).apply()
    var dlConcurrency: Int // 同时下载数量，默认2保守，可选1/2/3/6
        get() = prefs.getInt("dl_concurrency", 2).coerceIn(1, 6)
        set(v) = prefs.edit().putInt("dl_concurrency", v.coerceIn(1, 6)).apply()
    var dlByDramaDir: Boolean
        get() = prefs.getBoolean("dl_by_drama", false)
        set(v) = prefs.edit().putBoolean("dl_by_drama", v).apply()
    var dlCacheDanmaku: Boolean
        get() = prefs.getBoolean("dl_cache_danmaku", true)
        set(v) = prefs.edit().putBoolean("dl_cache_danmaku", v).apply()
    var dlAutoExport: Boolean
        get() = prefs.getBoolean("dl_auto_export", false)
        set(v) = prefs.edit().putBoolean("dl_auto_export", v).apply()
    var dlExportDeleteCopy: Boolean
        get() = prefs.getBoolean("dl_export_delete", false)
        set(v) = prefs.edit().putBoolean("dl_export_delete", v).apply()
    // ---- 播放设置（照小果逻辑）----
    var playSwipeAdjust: Boolean // 左亮度右音量，与上下滑切集互斥
        get() = prefs.getBoolean("play_swipe_adjust", false)
        set(v) = prefs.edit().putBoolean("play_swipe_adjust", v).apply()
    var playSwipeEpisode: Boolean
        get() = prefs.getBoolean("play_swipe_episode", true)
        set(v) = prefs.edit().putBoolean("play_swipe_episode", v).apply()
    var playAutoHide: Boolean
        get() = prefs.getBoolean("play_auto_hide", true)
        set(v) = prefs.edit().putBoolean("play_auto_hide", v).apply()
    var playStatusFollow: Boolean
        get() = prefs.getBoolean("play_status_follow", true)
        set(v) = prefs.edit().putBoolean("play_status_follow", v).apply()
    var playFsShowTime: Boolean
        get() = prefs.getBoolean("play_fs_time", false)
        set(v) = prefs.edit().putBoolean("play_fs_time", v).apply()
    var playFsShowSpeed: Boolean
        get() = prefs.getBoolean("play_fs_speed", false)
        set(v) = prefs.edit().putBoolean("play_fs_speed", v).apply()
    var playBgPlay: Boolean
        get() = prefs.getBoolean("play_bg", false)
        set(v) = prefs.edit().putBoolean("play_bg", v).apply()
    var playPipAuto: Boolean
        get() = prefs.getBoolean("play_pip", false)
        set(v) = prefs.edit().putBoolean("play_pip", v).apply()
    /** 语音提醒总开关（休息/下载完成/追更更新共用），默认开。 */
    var ttsReminder: Boolean
        get() = prefs.getBoolean("tts_reminder", true)
        set(v) = prefs.edit().putBoolean("tts_reminder", v).apply()
    /** 累计实际播放时长（毫秒，暂停不计），满5小时提醒后清零。 */
    var restAccumMs: Long
        get() = prefs.getLong("rest_accum_ms", 0L)
        set(v) = prefs.edit().putLong("rest_accum_ms", v.coerceAtLeast(0L)).apply()
    /** 设置分组折叠状态（按组 key 记，杀进程恢复）；无记录返回 null 走默认。 */
    fun settingsFolded(key: String): Boolean? =
        if (prefs.contains("fold_$key")) prefs.getBoolean("fold_$key", false) else null
    fun setSettingsFolded(key: String, folded: Boolean) =
        prefs.edit().putBoolean("fold_$key", folded).apply()
    /** 追更已报集数基线：同一更新只报一次；无基线返回 -1（首次只记不报）。 */
    fun followSeenEpisodes(dramaId: String): Int {
        val obj = runCatching {
            JSONObject(prefs.getString("follow_seen", "{}") ?: "{}")
        }.getOrDefault(JSONObject())
        return if (obj.has(dramaId)) obj.optInt(dramaId, -1) else -1
    }
    @Synchronized fun setFollowSeenEpisodes(dramaId: String, episodes: Int) {
        val obj = runCatching {
            JSONObject(prefs.getString("follow_seen", "{}") ?: "{}")
        }.getOrDefault(JSONObject())
        obj.put(dramaId, episodes)
        prefs.edit().putString("follow_seen", obj.toString()).apply()
    }

    /** 弹幕字号倍率 0.8-1.4 / 速度倍率 0.8-1.5（v0.1.23 字体弹幕定版）。 */
    var danmakuFontScale: Float
        get() = prefs.getFloat("danmaku_font_scale", 1f).coerceIn(0.8f, 1.4f)
        set(v) = prefs.edit().putFloat("danmaku_font_scale", v.coerceIn(0.8f, 1.4f)).apply()
    var danmakuSpeedScale: Float
        get() = prefs.getFloat("danmaku_speed_scale", 1f).coerceIn(0.8f, 1.5f)
        set(v) = prefs.edit().putFloat("danmaku_speed_scale", v.coerceIn(0.8f, 1.5f)).apply()
    // ---- 搜索历史（芯片，最新在前，去重封顶12）----
    fun searchHistory(): List<String> {
        val arr = JSONArray(prefs.getString("search_history", "[]") ?: "[]")
        return (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotEmpty() }
    }
    @Synchronized fun addSearchHistory(q: String) {
        val t = q.trim(); if (t.isEmpty()) return
        val next = (listOf(t) + searchHistory().filter { it != t }).take(12)
        prefs.edit().putString("search_history", JSONArray(next).toString()).apply()
    }
    fun clearSearchHistory() = prefs.edit().remove("search_history").apply()
    // ---- 按剧记忆：倍速/清晰度/跳过片头片尾（v0.1.23 小极四件）----
    private fun dramaPrefs(): JSONObject = runCatching {
        JSONObject(prefs.getString("drama_prefs", "{}") ?: "{}")
    }.getOrDefault(JSONObject())
    private fun dramaPref(id: String): JSONObject = dramaPrefs().optJSONObject(id) ?: JSONObject()
    @Synchronized private fun putDramaPref(id: String, key: String, value: Any?) {
        val all = dramaPrefs(); val one = all.optJSONObject(id) ?: JSONObject()
        if (value == null) one.remove(key) else one.put(key, value)
        all.put(id, one); prefs.edit().putString("drama_prefs", all.toString()).apply()
    }
    fun dramaSpeed(id: String): Float? =
        dramaPref(id).takeIf { it.has("speed") }?.optDouble("speed")?.toFloat()
    fun setDramaSpeed(id: String, v: Float) = putDramaPref(id, "speed", v.toDouble())
    fun dramaQuality(id: String): Int = dramaPref(id).optInt("quality", 0)
    fun setDramaQuality(id: String, q: Int) = putDramaPref(id, "quality", q)
    /** 片头跳过点（毫秒，0=未标记）：每集播到此点前自动跳过。 */
    fun skipIntroMs(id: String): Long = dramaPref(id).optLong("skip_intro", 0L)
    fun setSkipIntroMs(id: String, ms: Long) =
        putDramaPref(id, "skip_intro", if (ms > 0) ms else null)
    /** 片尾距结尾毫秒（0=未标记）：播到结尾前这么久自动下一集。 */
    fun skipOutroFromEndMs(id: String): Long = dramaPref(id).optLong("skip_outro_end", 0L)
    fun setSkipOutroFromEndMs(id: String, ms: Long) =
        putDramaPref(id, "skip_outro_end", if (ms > 0) ms else null)
    var playSpeed: Float
        get() = prefs.getFloat("play_speed", 1f)
        set(value) = prefs.edit().putFloat("play_speed", value).apply()

    private fun dramaJson(d: Drama): JSONObject = JSONObject()
        .put("id", d.id).put("title", d.title).put("cover", d.cover)
        .put("intro", d.intro).put("episodes", d.episodes).put("remark", d.remark)
        .put("tags", JSONArray(d.tags))

    private fun dramaFrom(o: JSONObject): Drama {
        val tags = mutableListOf<String>()
        o.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotEmpty() }?.let(tags::add)
        }
        return Drama(
            o.optString("id"), o.optString("title"), o.optString("cover"),
            o.optString("intro"), o.optInt("episodes"), o.optString("remark"), tags
        )
    }

    // ---- 追更 ----
    fun follows(): List<Drama> {
        val arr = JSONArray(prefs.getString("follows", "[]") ?: "[]")
        return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::dramaFrom) }
            .filter { it.id.isNotEmpty() }
    }

    fun isFollowing(id: String): Boolean = follows().any { it.id == id }

    @Synchronized fun toggleFollow(drama: Drama): Boolean {
        val current = follows().toMutableList()
        val nowFollowing = if (current.any { it.id == drama.id }) {
            current.removeAll { it.id == drama.id }; false
        } else {
            current.add(0, drama); true
        }
        prefs.edit().putString(
            "follows", JSONArray(current.map(::dramaJson)).toString()
        ).apply()
        setFollowMeta(drama.id, System.currentTimeMillis(), deleted = !nowFollowing)
        return nowFollowing
    }


    // ---- 轻账号同步（端到端加密） ----
    var syncUser: String
        get() = prefs.getString("sync_user", "") ?: ""
        set(v) = prefs.edit().putString("sync_user", v).apply()
    var syncToken: String
        get() = prefs.getString("sync_token", "") ?: ""
        set(v) = prefs.edit().putString("sync_token", v).apply()
    var syncEncKey: String
        get() = prefs.getString("sync_enc_key", "") ?: ""
        set(v) = prefs.edit().putString("sync_enc_key", v).apply()
    var syncLastAt: Long
        get() = prefs.getLong("sync_last_at", 0L)
        set(v) = prefs.edit().putLong("sync_last_at", v).apply()
    fun followMeta(): Map<String, Pair<Long, Boolean>> {
        val obj = runCatching { JSONObject(prefs.getString("follow_meta", "{}") ?: "{}") }.getOrDefault(JSONObject())
        val out = mutableMapOf<String, Pair<Long, Boolean>>()
        obj.keys().forEach { k -> obj.optJSONObject(k)?.let { out[k] = it.optLong("t") to it.optBoolean("del") } }
        return out
    }
    @Synchronized fun setFollowMeta(id: String, t: Long, deleted: Boolean) {
        val obj = runCatching { JSONObject(prefs.getString("follow_meta", "{}") ?: "{}") }.getOrDefault(JSONObject())
        obj.put(id, JSONObject().put("t", t).put("del", deleted))
        prefs.edit().putString("follow_meta", obj.toString()).apply()
    }
    fun followTomb(): Map<String, Long> = followMeta().filterValues { it.second }.mapValues { it.value.first }
    @Synchronized fun applySync(history: List<HistoryEntry>, follows: List<Pair<Drama, Long>>, tomb: Map<String, Long>) {
        val meta = JSONObject()
        follows.forEach { (d, t) -> meta.put(d.id, JSONObject().put("t", t).put("del", false)) }
        tomb.forEach { (id, t) -> meta.put(id, JSONObject().put("t", t).put("del", true)) }
        prefs.edit()
            .putString("history", JSONArray(history.take(100).map {
                JSONObject().put("drama", dramaJson(it.drama)).put("episode", it.episodeIndex)
                    .put("position", it.positionMs).put("updated", it.updatedAt)
            }).toString())
            .putString("follows", JSONArray(follows.map { dramaJson(it.first) }).toString())
            .putString("follow_meta", meta.toString()).apply()
    }
    fun dramaJsonPublic(d: Drama): JSONObject = dramaJson(d)
    fun dramaFromPublic(o: JSONObject): Drama = dramaFrom(o)

    // ---- 历史 / 续播 ----
    fun history(): List<HistoryEntry> {
        val arr = JSONArray(prefs.getString("history", "[]") ?: "[]")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val drama = o.optJSONObject("drama")?.let(::dramaFrom) ?: return@mapNotNull null
            HistoryEntry(drama, o.optInt("episode", 1), o.optLong("position"), o.optLong("updated"))
        }.filter { it.drama.id.isNotEmpty() }
    }

    @Synchronized fun saveHistory(drama: Drama, episodeIndex: Int, positionMs: Long) {
        val current = history().filter { it.drama.id != drama.id }.toMutableList()
        current.add(0, HistoryEntry(drama, episodeIndex, positionMs, System.currentTimeMillis()))
        val trimmed = current.take(100)
        prefs.edit().putString(
            "history",
            JSONArray(trimmed.map {
                JSONObject().put("drama", dramaJson(it.drama)).put("episode", it.episodeIndex)
                    .put("position", it.positionMs).put("updated", it.updatedAt)
            }).toString()
        ).apply()
    }

    fun historyFor(dramaId: String): HistoryEntry? = history().firstOrNull { it.drama.id == dramaId }

    fun clearHistory() = prefs.edit().remove("history").apply()

    // ---- 下载 ----
    fun downloads(): List<DownloadEntry> {
        val arr = JSONArray(prefs.getString("downloads", "[]") ?: "[]")
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            DownloadEntry(
                o.optString("dramaId"), o.optString("title"), o.optInt("episode"),
                o.optString("path"), o.optLong("size"), o.optLong("done")
            )
        }.filter { it.filePath.isNotEmpty() }
    }

    @Synchronized fun addDownload(entry: DownloadEntry) {
        val current = downloads()
            .filter { !(it.dramaId == entry.dramaId && it.episodeIndex == entry.episodeIndex) }
            .toMutableList()
        current.add(0, entry)
        prefs.edit().putString(
            "downloads",
            JSONArray(current.map {
                JSONObject().put("dramaId", it.dramaId).put("title", it.title)
                    .put("episode", it.episodeIndex).put("path", it.filePath)
                    .put("size", it.sizeBytes).put("done", it.doneAt)
            }).toString()
        ).apply()
    }

    @Synchronized fun removeDownload(entry: DownloadEntry) {
        val current = downloads().filter { it.filePath != entry.filePath }
        prefs.edit().putString(
            "downloads",
            JSONArray(current.map {
                JSONObject().put("dramaId", it.dramaId).put("title", it.title)
                    .put("episode", it.episodeIndex).put("path", it.filePath)
                    .put("size", it.sizeBytes).put("done", it.doneAt)
            }).toString()
        ).apply()
    }
}
