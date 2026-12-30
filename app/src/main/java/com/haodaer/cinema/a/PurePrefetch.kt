package com.haodaer.cinema.a

/**
 * 切集流畅度纯逻辑（无 Android 依赖，可 JVM 离线验）：
 * 下一集预取缓存的 TTL/淘汰、同剧切集比例占位、MPV 换集时
 * 旧文件迟到事件的守卫状态机。小果切集不卡靠播放器复用+
 * 下一集预加载，这三件是补齐那套手感的决策层。
 */
object PurePrefetch {

    /** 签名播放地址时效未知，缓存只活这么久，过期现取不冒险。 */
    const val PLAY_INFO_TTL_MS = 180_000L

    /** 预取缓存最多留几集（当前集+下一集+回切余量），多了淘汰最旧。 */
    const val PLAY_INFO_CACHE_MAX = 4

    /** CENC 布局缓存最多留几条（当前集+预取的下一集+余量）。 */
    const val LAYOUT_CACHE_MAX = 4

    /**
     * 带 TTL 的小缓存：get 只认新鲜条目（过期即删、返回 null，
     * 调用方现取）；put 超上限淘汰写入最旧的。时间由调用方传入，
     * 纯逻辑不读时钟，离线可验。
     */
    class TtlCache<K, V>(private val ttlMs: Long, private val maxEntries: Int) {
        private val entries = LinkedHashMap<K, Pair<Long, V>>()

        fun get(key: K, nowMs: Long): V? {
            val hit = entries[key] ?: return null
            if (nowMs - hit.first > ttlMs) {
                entries.remove(key)
                return null
            }
            return hit.second
        }

        /** 条目在不在且新鲜（不删过期条目之外的副作用）。 */
        fun isFresh(key: K, nowMs: Long): Boolean = get(key, nowMs) != null

        fun put(key: K, value: V, nowMs: Long) {
            entries.remove(key)
            entries[key] = nowMs to value
            while (entries.size > maxEntries) {
                val eldest = entries.keys.firstOrNull() ?: break
                entries.remove(eldest)
            }
        }

        val size: Int get() = entries.size
    }

    /**
     * 同剧切集比例占位：保留上一集比例当容器占位，新集尺寸回调
     * 再校正——清零会让容器翻档、表面尺寸来回跳、vo 反复重挂。
     * 换剧或本就没有比例时归零，等新尺寸。
     */
    fun aspectOnEpisodeSwitch(currentAspect: Float, sameDrama: Boolean): Float =
        if (sameDrama && currentAspect > 0f) currentAspect else 0f

    /**
     * MPV 同引擎换集的迟到事件守卫：loadfile replace 后，旧文件
     * 的 end-file（stop/迟到 error）先于新文件的 start-file 到达。
     * beginLoad 后、start-file 前且在短窗口内的 end-file 是旧文件
     * 的，忽略；start-file/file-loaded 之后、或窗口外到达的
     * end-file 照常处理——真错误不被吞，桥若不发 start-file 也
     * 只多等一个窗口。file-loaded 永远可信并解除等待。
     */
    class LoadEventGuard {
        var loadSeq: Int = 0
            private set
        private var awaitingStartFile = false
        private var beginAtMs = 0L

        /** 发起一次 loadfile，返回本次序号。 */
        fun beginLoad(nowMs: Long): Int {
            loadSeq++
            awaitingStartFile = true
            beginAtMs = nowMs
            return loadSeq
        }

        fun onStartFile() {
            awaitingStartFile = false
        }

        fun onFileLoaded() {
            awaitingStartFile = false
        }

        /** 还在等新文件 start-file 的短窗口内（旧尺寸/旧事件不可信）。 */
        fun isAwaitingStart(nowMs: Long): Boolean =
            awaitingStartFile && nowMs - beginAtMs <= STALE_EVENT_WINDOW_MS

        /** 当前 end-file 是否旧文件迟到事件（该忽略）。 */
        fun ignoreEndFile(nowMs: Long): Boolean = isAwaitingStart(nowMs)

        companion object {
            const val STALE_EVENT_WINDOW_MS = 1500L
        }
    }
}
