package com.haodaer.cinema.a

import java.io.File

/**
 * 合并计划纯逻辑（无 Android 依赖，可 JVM 离线验）：
 * 学小果合并形态：重复集只留一份、缺集明说、按集号排序。
 */
object MergePlan {
    data class Plan(
        val episodes: List<Int>,
        val missing: List<Int>,
        val duplicatesDropped: List<Int>
    ) {
        val canMerge: Boolean get() = episodes.size >= 2
        fun describe(): String = buildString {
            append("共 ${episodes.size} 集（第 ${episodes.firstOrNull() ?: 0}–${episodes.lastOrNull() ?: 0} 集）")
            if (missing.isNotEmpty()) append("，缺第 ${missing.joinToString("、")} 集")
            if (duplicatesDropped.isNotEmpty()) {
                append("，重复的第 ${duplicatesDropped.distinct().joinToString("、")} 集只留一份")
            }
        }
    }

    /** 输入已下载集号（可乱序可重复），输出去重排序计划 + 缺集清单。 */
    fun plan(downloadedEpisodes: List<Int>): Plan {
        val valid = downloadedEpisodes.filter { it > 0 }
        val unique = valid.distinct().sorted()
        val duplicates = valid.groupBy { it }.filterValues { it.size > 1 }.keys.sorted()
        val missing = if (unique.isEmpty()) emptyList()
        else (unique.first()..unique.last()).filter { it !in unique }
        return Plan(unique, missing, duplicates)
    }

    /** 合集文件名：剧名-合集（第X-Y集）.mp4，清洗非法字符。 */
    fun mergedFileName(title: String, plan: Plan): String {
        val safe = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40).ifEmpty { "短剧" }
        val range = if (plan.episodes.isEmpty()) "" else "-第${plan.episodes.first()}-${plan.episodes.last()}集"
        return "$safe-合集$range.mp4"
    }

    fun episodeFileName(title: String, episodeIndex: Int): String {
        val safe = title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(40).ifEmpty { "短剧" }
        return "$safe-第${episodeIndex}集.mp4"
    }
}

/**
 * 原子落盘：先写 .part，成功才改名覆盖；失败删 .part、已有文件原样保留。
 * 纯文件逻辑，JVM 可验。
 */
object AtomicFile {
    fun commit(part: File, target: File): Boolean {
        if (!part.exists() || part.length() == 0L) return false
        val backup = File(target.parentFile, target.name + ".bak")
        if (backup.exists()) backup.delete()
        val hadTarget = target.exists()
        if (hadTarget && !target.renameTo(backup)) return false
        return if (part.renameTo(target)) {
            if (backup.exists()) backup.delete()
            true
        } else {
            // 改名失败：恢复旧文件，不丢已有成果
            if (hadTarget && backup.exists()) backup.renameTo(target)
            false
        }
    }
}
