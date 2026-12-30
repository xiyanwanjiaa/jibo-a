package com.haodaer.cinema.a

/**
 * 更新下载慢路看门狗纯逻辑（无 Android 依赖，可 JVM 离线验）。
 * 旧行为：一路镜像再慢也下到底，慢路把整包拖死。
 * 新行为：宽限期后平均速度低于门槛、且按此速度还要下很久，
 * 就断开这一路，已下部分 .part 保留，下一路 Range 续传。
 */
object PureUpdate {
    /** 宽限期：刚连上速度不稳，不判。 */
    const val GRACE_MS = 12_000L
    /** 慢路/慢层门槛（2026-12-29 老大定版）：整层均速低于 400KB/s 切下一层。
     *  旧 150KB/s 门槛让 0.2MB/s 的路卡在门槛上方不换、整包拖死。 */
    const val SLOW_BYTES_PER_SEC = 400L * 1024
    /** 预计剩余时间超过此值才值得换路（快下完的不折腾）。 */
    const val MIN_REMAINING_MS = 60_000L
    /** 无新数据停滞上限，超过判死路。 */
    const val STALL_MS = 10_000L

    /**
     * @param elapsedMs 本路已耗时
     * @param bytesThisLane 本路已下字节（不含续传前已有）
     * @param remainingBytes 还剩字节，未知传 -1
     * @param sinceLastByteMs 距上次收到数据毫秒
     */
    fun shouldAbortLane(
        elapsedMs: Long,
        bytesThisLane: Long,
        remainingBytes: Long,
        sinceLastByteMs: Long,
        isLastLane: Boolean = false
    ): Boolean {
        // 最后一路再慢也下到底：换无可换，断了只会整包失败，.part 续传也救不回本轮
        if (isLastLane) return false
        if (sinceLastByteMs > STALL_MS && elapsedMs > GRACE_MS) return true
        if (elapsedMs < GRACE_MS) return false
        if (remainingBytes in 0..(512L * 1024)) return false // 快下完了，不换
        val avgPerSec = bytesThisLane * 1000 / elapsedMs.coerceAtLeast(1)
        if (avgPerSec >= SLOW_BYTES_PER_SEC) return false
        if (remainingBytes < 0) return true // 不知总量又慢，换路试
        val etaMs = remainingBytes * 1000 / avgPerSec.coerceAtLeast(1)
        return etaMs > MIN_REMAINING_MS
    }

    /** 分片区间：total 字节切 chunkSize 片，返回每片 [start,end] 闭区间，
     *  片序即下标、互不重叠、并集恰为 [0,total)。 */
    fun segmentRanges(total: Long, chunkSize: Long): List<Pair<Long, Long>> {
        if (total <= 0 || chunkSize <= 0) return emptyList()
        val out = mutableListOf<Pair<Long, Long>>(); var start = 0L
        while (start < total) {
            val end = minOf(start + chunkSize - 1, total - 1)
            out.add(start to end); start = end + 1
        }
        return out
    }

    /** 整层切层判据：宽限期后本层均速低于 400KB/s 且剩余还多，切下一层
     *  （已下分片保留、下一层只补缺片）。快下完不折腾。 */
    fun shouldSwitchLayer(elapsedMs: Long, bytesThisLayer: Long, remainingBytes: Long): Boolean {
        if (elapsedMs < GRACE_MS) return false
        if (remainingBytes in 0..(4L * 1024 * 1024)) return false
        val avgPerSec = bytesThisLayer * 1000 / elapsedMs.coerceAtLeast(1)
        return avgPerSec < SLOW_BYTES_PER_SEC
    }

    /** 渠道健康分：历史测速 EMA 越高越靠前，连续失败降权；
     *  无记录按 500KB/s 中性分，不把新渠道一棍子打死也不盲目优先。 */
    fun channelScore(failStreak: Int, emaKBs: Double): Double =
        (if (emaKBs > 0) emaKBs else 500.0) / (1.0 + failStreak.coerceAtLeast(0))

    /** 瞬时滑动平均测速：只看最近 windowMs 的字节增量，
     *  不用全程均速冒充当前速度（换层/加速后显示立刻跟上）。 */
    class SpeedMeter(private val windowMs: Long = 3_000L) {
        private val samples = ArrayDeque<Pair<Long, Long>>() // (时刻ms, 累计字节)
        @Synchronized fun add(nowMs: Long, totalBytes: Long): Double {
            samples.addLast(nowMs to totalBytes)
            while (samples.size > 2 && nowMs - samples.first().first > windowMs) samples.removeFirst()
            val (t0, b0) = samples.first()
            val dt = nowMs - t0
            if (dt < 300) return 0.0
            return (totalBytes - b0).coerceAtLeast(0) / 1048576.0 / (dt / 1000.0) // MB/s
        }
    }

    /** TTS 批次合并：去重保序，上限 5 条逐条念、超出只报条数，
     * 免得追更一多连珠炮念半天；空批返回空串。 */
    fun mergeTtsBatch(texts: List<String>): String {
        val clean = texts.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        if (clean.size <= 5) return clean.joinToString(" ")
        return clean.take(5).joinToString(" ") + " 另有 ${clean.size - 5} 条更新。"
    }
}
