package com.haodaer.cinema.a

/**
 * 系列多季纯逻辑（无 Android 依赖，可 JVM 离线验）：
 * album_info 拿不到多季时的兜底——从标题解析季数、剥出剧名基底，
 * 再把搜索结果按基底同名组卡。宁缺毋滥：基底对不上不收，
 * 组不出含当前剧的 ≥2 季就不显，不拿同名异剧冒充。
 */
object PureSeason {
    data class Candidate(val id: String, val title: String, val episodes: Int = 0)

    private val cnDigits = mapOf(
        '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9, '十' to 10
    )

    /** 中文/阿拉伯数字 → Int（支持 十一、二十、二十一 这类两字组合），解析不了返回 null。 */
    fun parseNumber(raw: String): Int? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        s.toIntOrNull()?.let { return if (it in 1..99) it else null }
        if (s.length == 1) return cnDigits[s[0]]
        if (s.length == 2) {
            val a = cnDigits[s[0]] ?: return null
            val b = cnDigits[s[1]] ?: return null
            return when {
                s[0] == '十' -> 10 + b
                s[1] == '十' -> a * 10
                else -> null
            }
        }
        if (s.length == 3 && s[1] == '十') {
            val a = cnDigits[s[0]] ?: return null
            val b = cnDigits[s[2]] ?: return null
            return a * 10 + b
        }
        return null
    }

    // 第X季 / 第X部 / 第X辑，X 为中文或阿拉伯数字
    private val seasonPattern = Regex("""第\s*([0-9]{1,2}|[一二两三四五六七八九十]{1,3})\s*[季部辑]""")
    private val seasonEnPattern = Regex("""(?i)\bseason\s*([0-9]{1,2})\b""")

    /** 标题里的季数；没有季标记返回 null（不默认当第一季，组卡时再判）。 */
    fun seasonNumber(title: String): Int? {
        seasonPattern.find(title)?.let { return parseNumber(it.groupValues[1]) }
        seasonEnPattern.find(title)?.let { return parseNumber(it.groupValues[1]) }
        return null
    }

    /**
     * 剥掉季标记与尾部修饰，得到剧名基底用于同名匹配。
     * 例：「某某第十八季」→「某某」；「某某2」尾数不剥（可能是剧名本体）。
     */
    fun baseTitle(title: String): String {
        var s = title.trim()
        s = seasonPattern.replace(s, "")
        s = seasonEnPattern.replace(s, "")
        // 尾部常见修饰括号/标点
        s = s.trim().trimEnd('：', ':', '·', '-', '—', ' ', '（', '(')
        // 全角/半角括号尾注整段去掉，如「某某（上）」
        s = s.replace(Regex("""[（(][^（）()]{1,8}[）)]\s*$"""), "").trim()
        return s.trimEnd('：', ':', '·', '-', '—', ' ')
    }

    /**
     * 把搜索候选组为多季：基底与当前剧基底完全一致才收；
     * 无季标记的按第 1 季（红果惯例：首季标题常不带季标记）；
     * 同季多条取集数多者；当前剧必须在组内且总季数 ≥2 才返回，
     * 否则返回空（不显假季度）。返回按季序排列的 (季号, 候选)。
     */
    fun groupSeasons(current: Candidate, candidates: List<Candidate>): List<Pair<Int, Candidate>> {
        val base = baseTitle(current.title)
        if (base.isEmpty()) return emptyList()
        // 基底太短（1 字）同名误组概率高，宁少显不硬凑
        if (base.length < 2) return emptyList()
        val bySeason = mutableMapOf<Int, Candidate>()
        val ambiguous = mutableSetOf<Int>()
        for (c in candidates + current) {
            if (c.id.isEmpty()) continue
            if (baseTitle(c.title) != base) continue
            val number = seasonNumber(c.title) ?: 1
            val old = bySeason[number]
            when {
                old == null || c.id == current.id -> bySeason[number] = c
                old.id == current.id -> Unit
                c.episodes > old.episodes -> bySeason[number] = c
                // 同季两条不同剧、集数又分不出高下（同名翻拍嫌疑）：
                // 这一季宁可不显，不拿任意一条冒充
                c.id != old.id && c.episodes == old.episodes -> ambiguous.add(number)
            }
        }
        ambiguous.forEach { bySeason.remove(it) }
        if (bySeason.size < 2) return emptyList()
        if (bySeason.values.none { it.id == current.id }) return emptyList()
        // 季号须从 1 起连续性不强求，但跨度过大（误匹配）不收
        val numbers = bySeason.keys.sorted()
        if (numbers.size > 60 || numbers.last() - numbers.first() > 60) return emptyList()
        return numbers.map { it to bySeason.getValue(it) }
    }
}

/** 组出的季号是否从 1 起连续齐全（齐全才值得缓存，缺季不缓存锁死）。 */
fun PureSeason.isCompleteGroup(grouped: List<Pair<Int, PureSeason.Candidate>>): Boolean =
    grouped.isNotEmpty() && grouped.map { it.first } == (1..grouped.size).toList()
