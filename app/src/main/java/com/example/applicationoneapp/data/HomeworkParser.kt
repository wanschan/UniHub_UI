package com.example.applicationoneapp.data

import java.util.Calendar

/**
 * 学习通作业解析器：把 HOMEWORK_EXTRACT_JS 抓回的原始条目转成 [HomeworkStore.Homework]。
 *
 * 抓取脚本只负责「把每个候选块里的标题 / 时间 / 状态 / 链接搬回来」，
 * 标题清洗、时间归一、状态归一、去重、排序全在这里 —— 页面改版只改脚本，
 * 时间格式漏了只改这里，两边都不需要动页面。
 *
 * 自带 [MiniJson]：不依赖 android.jar 的 org.json，JVM 单测可直接断言。
 */
object HomeworkParser {

    data class Report(
        val blocks: Int,                       // 页面里识别到的候选块数
        val kept: Int,                         // 去重后留下的作业条数
        val detail: String,                    // 诊断正文，抓不到时给人看
        val error: String? = null,
        val items: List<HomeworkStore.Homework> = emptyList(),
        /** 页面里嵌套的 frame 地址（当前页只是课程外壳时，Kotlin 侧据此自动钻进去） */
        val frames: List<String> = emptyList(),
        /** 页面里像「作业入口」的链接（顶部导航的「作业」/ worklist 之类） */
        val navWorkUrls: List<String> = emptyList(),
        /** 当前页是不是带侧栏「作业」导航的课程外壳页（Kotlin 侧据此去点「作业」） */
        val hasWorkTab: Boolean = false,
        /** 抓取时页面地址：条目自己没有作业链接时，用它当「点开去作业界面」的兜底链接 */
        val pageUrl: String = "",
        /** 页面里同时带 courseid & clazzid 的学习页链接数（≥2 说明这是「我的课程」页） */
        val courseCards: Int = 0,
    )

    /** 主入口：解析不出有效作业时返回空列表 */
    fun parse(raw: String, now: Long = System.currentTimeMillis()): List<HomeworkStore.Homework> =
        inspect(raw, now).items

    /**
     * 解析并给出诊断。抓取脚本返回
     * `{items:[{title,course,time,status,href}],diag:{blocks,...},pageText:"..."}`。
     *
     * 只有「有标题」的条目算有效；同一门课同名的重复块（列表 + 侧栏同时出现）按
     * 标题 + 链接去重。
     */
    fun inspect(raw: String, now: Long = System.currentTimeMillis()): Report {
        val text = unwrap(raw)
        if (text.isBlank()) return Report(0, 0, "没有拿到页面数据", "empty")

        val root = runCatching { MiniJson(text).parse() }.getOrNull() as? Map<*, *>
            ?: return Report(0, 0, text.take(600), "json")

        val error = root["error"] as? String
        val diag = root["diag"] as? Map<*, *>
        val blocks = str(diag?.get("blocks")).toIntOrNull() ?: 0
        val pageText = str(root["pageText"])
        val rawItems = root["items"] as? List<*>
        val frames = strList(root["frames"])
        val navWork = strList(root["navWork"])
        val pageUrl = str(root["pageUrl"]).let { if (it.startsWith("http")) it else "" }
        val workTabRaw = root["workTab"]
        val hasWorkTab = workTabRaw == true || str(workTabRaw) == "1" || str(workTabRaw) == "true"
        val courseCards = str(root["courseCards"]).toIntOrNull()
            ?: str(diag?.get("courseCards")).toIntOrNull() ?: 0

        if (rawItems == null) {
            return Report(
                blocks = blocks,
                kept = 0,
                detail = buildDetail(diag, pageText, null, frames, navWork),
                error = error ?: "noitems",
                items = emptyList(),
                frames = frames,
                navWorkUrls = navWork,
                hasWorkTab = hasWorkTab,
                pageUrl = pageUrl,
                courseCards = courseCards,
            )
        }

        val seen = HashSet<String>()
        val kept = ArrayList<HomeworkStore.Homework>()
        val samples = ArrayList<String>(6)
        for (row in rawItems) {
            val map = row as? Map<*, *> ?: continue
            val title = cleanTitle(str(map["title"]))
            if (title.isBlank()) continue
            val course = cleanCourse(str(map["course"]), title)
            val timeText = str(map["time"])
            val status = HomeworkStore.normalizeStatus(str(map["status"]))
            val href = str(map["href"])
                .let { if (it.startsWith("http")) it else "" }
                .ifEmpty { pageUrl }
            val key = (if (href.isNotEmpty()) href else course + "|" + title).lowercase()
            if (!seen.add(key)) continue
            kept.add(
                HomeworkStore.Homework(
                    course = course,
                    title = title,
                    dueAt = parseDue(timeText, now),
                    status = status,
                    url = href,
                )
            )
            if (samples.size < 6) {
                samples.add(
                    "· $title" + (if (timeText.isBlank()) "" else " | $timeText") +
                        (if (status.isBlank()) "" else " | $status")
                )
            }
        }

        // 有截止的在前（近的在上），没截止的按原顺序后置
        val sorted = kept.sortedWith(
            compareBy<HomeworkStore.Homework> { it.dueAt == 0L }
                .thenBy { if (it.dueAt == 0L) Long.MAX_VALUE else it.dueAt }
        )
        return Report(
            blocks = blocks,
            kept = sorted.size,
            detail = buildDetail(diag, pageText, samples, frames, navWork),
            error = error,
            items = sorted,
            frames = frames,
            navWorkUrls = navWork,
            hasWorkTab = hasWorkTab,
            pageUrl = pageUrl,
            courseCards = courseCards,
        )
    }

    // ------------------------------------------------------------ 标题 / 课程清洗

    /** 列表页标题里常混进「未交」「剩余2天」这类状态词，剥掉不影响识别 */
    private val TITLE_NOISE = listOf(
        "未交", "已完成", "已交", "已提交", "待批阅", "已批阅", "待完成", "未开始",
        "进行中", "已截止", "已过期", "去作答", "去完成", "查看", "作 答", "作业详情",
    )

    /** 课程卡片 / 导航 / 状态文案被误当成作业标题时的黑名单 */
    private val JUNK_TITLES = setOf(
        "课程已结束", "课程已开始", "课程结束", "已结束", "已截止", "已过期", "全部",
        "已完成", "未完成", "未交", "已交", "待批阅", "已批阅", "待评分", "已评分",
        "作业", "考试", "智能分析", "查看", "详情", "进入课程", "课程门户",
        "任务", "章节", "讨论", "资料",
    )

    private fun cleanTitle(raw: String): String {
        var t = raw.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()
        if (t in JUNK_TITLES) return ""
        if (!t.contains("作业") && (t.contains("已结束") || t.contains("已截止"))) return ""
        // 去掉纯装饰的前后缀（「【作业】」「· 」）
        t = t.replace(Regex("^[【\\[（(]\\s*(作业|任务)\\s*[】\\]）)]\\s*"), "")
        for (noise in TITLE_NOISE) {
            if (t == noise) return ""
            if (t.startsWith(noise) && t.length > noise.length + 1) t = t.removePrefix(noise).trim()
        }
        // 超长标题（把整块文本当标题了）截到第一句
        if (t.length > 60) {
            val cut = t.indexOfAny(charArrayOf('。', '；', '\n'))
            t = if (cut in 1..60) t.substring(0, cut) else t.take(60)
        }
        return t.trim()
    }

    /**
     * 课程名：块里抓到的优先；抓不到时从标题里猜（标题常以课程名开头，
     * 形如「概率论与数理统计A 第三章作业」），猜不出就留空。
     */
    private fun cleanCourse(raw: String, title: String): String {
        val c = raw.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()
        if (c.isNotEmpty() && c.length <= 40) return c
        val head = title.split(' ', '　').firstOrNull().orEmpty()
        return if (head.length in 3..20 && head != title) head else ""
    }

    // ------------------------------------------------------------ 时间解析

    private val NO_YEAR = Regex("(\\d{1,2})\\s*[-/月.]\\s*(\\d{1,2})\\s*日?\\s*(\\d{1,2})[:：](\\d{2})")
    private val FULL = Regex("(\\d{4})\\s*[-/年.]\\s*(\\d{1,2})\\s*[-/月.]\\s*(\\d{1,2})\\s*日?\\s*(?:(\\d{1,2})[:：](\\d{2}))?")
    private val LEFT_DAY = Regex("(?:剩余|还有|剩)\\s*(\\d+)\\s*天\\s*(?:(\\d+)\\s*(?:小时|时))?")
    private val LEFT_HOUR = Regex("(?:剩余|还有|剩)\\s*(\\d+)\\s*(?:小时|时)")
    private val LEFT_MIN = Regex("(?:剩余|还有|剩)\\s*(\\d+)\\s*分钟")
    private val REL_DAY = Regex("(今天|明天|后天)\\s*(\\d{1,2})[:：](\\d{2})")

    /**
     * 把页面上的时间文案换成截止时间戳；认不出返回 0。
     *
     * 支持：`2026-12-20 23:59` / `2026/12/20` / `2026年12月20日 23:59` /
     * `12-20 23:59`（无年份按「最近的将来」补年份）/ `剩余 2 天 3 小时` /
     * `还有 5 小时` / `明天 09:00`。带 `已截止` 且没有具体时间的返回 0。
     */
    fun parseDue(text: String, now: Long = System.currentTimeMillis()): Long {
        val t = text.replace('\u00a0', ' ').replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty()) return 0L

        FULL.find(t)?.let { m ->
            val y = m.groupValues[1].toIntOrNull() ?: return@let
            val mo = m.groupValues[2].toIntOrNull() ?: return@let
            val d = m.groupValues[3].toIntOrNull() ?: return@let
            val h = m.groupValues[4].toIntOrNull() ?: 23
            val mi = m.groupValues[5].toIntOrNull() ?: 59
            return at(y, mo, d, h, mi)
        }

        NO_YEAR.find(t)?.let { m ->
            val mo = m.groupValues[1].toIntOrNull() ?: return@let
            val d = m.groupValues[2].toIntOrNull() ?: return@let
            val h = m.groupValues[3].toIntOrNull() ?: 23
            val mi = m.groupValues[4].toIntOrNull() ?: 59
            val year = nearestYear(mo, d, h, mi, now)
            return at(year, mo, d, h, mi)
        }

        REL_DAY.find(t)?.let { m ->
            val base = Calendar.getInstance().apply {
                timeInMillis = now
                when (m.groupValues[1]) {
                    "明天" -> add(Calendar.DAY_OF_YEAR, 1)
                    "后天" -> add(Calendar.DAY_OF_YEAR, 2)
                }
            }
            val h = m.groupValues[2].toIntOrNull() ?: 23
            val mi = m.groupValues[3].toIntOrNull() ?: 59
            return at(
                base.get(Calendar.YEAR), base.get(Calendar.MONTH) + 1,
                base.get(Calendar.DAY_OF_MONTH), h, mi,
            )
        }

        LEFT_DAY.find(t)?.let { m ->
            val days = m.groupValues[1].toLongOrNull() ?: return@let
            val hours = m.groupValues[2].toLongOrNull() ?: 0L
            return now + days * 86_400_000L + hours * 3_600_000L
        }
        LEFT_HOUR.find(t)?.let { m ->
            val hours = m.groupValues[1].toLongOrNull() ?: return@let
            return now + hours * 3_600_000L
        }
        LEFT_MIN.find(t)?.let { m ->
            val minutes = m.groupValues[1].toLongOrNull() ?: return@let
            return now + minutes * 60_000L
        }
        return 0L
    }

    /** 无年份的 `MM-DD` 取「距现在最近的那个将来」，跨年时补到下一年 */
    private fun nearestYear(month: Int, day: Int, hour: Int, minute: Int, now: Long): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val year = cal.get(Calendar.YEAR)
        val thisYear = at(year, month, day, hour, minute)
        if (thisYear <= 0L) return year
        return if (thisYear < now - 180L * 86_400_000L) year + 1 else year
    }

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long {
        if (month !in 1..12 || day !in 1..31 || hour !in 0..23 || minute !in 0..59) return 0L
        val cal = Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }
        // Calendar 会把 2 月 31 日这类非法日期滚到下个月，回读校验一次
        if (cal.get(Calendar.MONTH) != month - 1 || cal.get(Calendar.DAY_OF_MONTH) != day) return 0L
        return cal.timeInMillis
    }

    // ------------------------------------------------------------ 诊断

    private fun buildDetail(
        diag: Map<*, *>?,
        pageText: String,
        samples: List<String>?,
        frames: List<String>,
        navWork: List<String>,
    ): String {
        val sb = StringBuilder()
        if (diag != null) {
            diag.forEach { (k, v) -> sb.append(k).append(" = ").append(str(v)).append('\n') }
        } else {
            sb.append("(脚本未返回诊断信息)\n")
        }
        if (samples != null) {
            sb.append("\n识别到的条目：\n")
            if (samples.isEmpty()) sb.append("(无)\n") else samples.forEach { sb.append(it).append('\n') }
        }
        if (frames.isNotEmpty()) {
            sb.append("\n内嵌 frame（").append(frames.size).append(" 个）：\n")
            frames.take(8).forEach { sb.append("· ").append(it).append('\n') }
        }
        if (navWork.isNotEmpty()) {
            sb.append("\n作业入口链接（").append(navWork.size).append(" 个）：\n")
            navWork.take(8).forEach { sb.append("· ").append(it).append('\n') }
        }
        val text = pageText.replace(Regex("\\s+"), " ").trim()
        if (text.isNotEmpty()) {
            sb.append("\n页面文字（前 600 字）：\n").append(text.take(600))
        }
        return sb.toString()
    }

    private fun strList(v: Any?): List<String> =
        (v as? List<*>)?.mapNotNull { row ->
            (row as? String)?.trim()?.takeIf { it.isNotEmpty() }
        } ?: emptyList()

    private fun str(v: Any?): String = when (v) {
        null -> ""
        is String -> v.trim()
        else -> v.toString().trim()
    }

    /** evaluateJavascript 返回的是被 JSON 编码的字符串，外层可能带引号 */
    private fun unwrap(raw: String): String {
        val t = raw.trim()
        if (t.length >= 2 && t[0] == '"' && t[t.length - 1] == '"') {
            val v = runCatching { MiniJson(t).parse() }.getOrNull()
            if (v is String) return v
        }
        return t
    }

    // ------------------------------------------------------------ 极简 JSON（够用，JVM 可跑）

    private class MiniJson(private val src: String) {
        private var i = 0

        fun parse(): Any? {
            ws(); val v = value(); ws(); return v
        }

        private fun ws() {
            while (i < src.length && src[i] in " \t\r\n") i++
        }

        private fun value(): Any? {
            ws()
            if (i >= src.length) return null
            return when (src[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> string()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> number()
            }
        }

        private fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            ws()
            if (i < src.length && src[i] == '}') { i++; return m }
            while (i < src.length) {
                ws()
                val k = string()
                ws()
                if (i < src.length && src[i] == ':') i++
                m[k] = value()
                ws()
                if (i < src.length && src[i] == ',') { i++; continue }
                if (i < src.length && src[i] == '}') { i++; break }
                break
            }
            return m
        }

        private fun arr(): List<Any?> {
            val a = ArrayList<Any?>()
            i++
            ws()
            if (i < src.length && src[i] == ']') { i++; return a }
            while (i < src.length) {
                a.add(value())
                ws()
                if (i < src.length && src[i] == ',') { i++; continue }
                if (i < src.length && src[i] == ']') { i++; break }
                break
            }
            return a
        }

        private fun string(): String {
            val sb = StringBuilder()
            if (i < src.length && src[i] == '"') i++
            while (i < src.length) {
                val c = src[i++]
                if (c == '"') break
                if (c == '\\' && i < src.length) {
                    when (src[i++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (i + 4 <= src.length) {
                                sb.append(src.substring(i, i + 4).toIntOrNull(16)?.toChar() ?: '?')
                                i += 4
                            }
                        }
                        else -> sb.append(c)
                    }
                } else {
                    sb.append(c)
                }
            }
            return sb.toString()
        }

        /** 数字按原始串返回，避免 4.0 被吞成 4 */
        private fun number(): String {
            val start = i
            while (i < src.length && (src[i].isDigit() || src[i] in "-+.eE")) i++
            return src.substring(start, i)
        }
    }
}
