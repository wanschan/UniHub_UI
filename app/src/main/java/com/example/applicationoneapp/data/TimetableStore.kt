package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit
import com.example.applicationoneapp.R
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * 课表数据仓库。
 *
 * 来源：「内置浏览器 → 导入课表」抓下来的真实数据，存 SharedPreferences（JSON 字符串）。
 * 没有导入数据时课表页为空态，长按课表页可清空。
 */
object TimetableStore {

    private const val SP = "unihub_timetable"
    private const val KEY_COURSES = "courses-json"
    private const val KEY_UPDATED = "updated-at"
    private const val KEY_SOURCE = "source"

    // ---- 周数状态（可自定义，默认值可逆）
    private const val KEY_CUR_WEEK = "cur-week"
    private const val KEY_TOTAL_WEEKS = "total-weeks"
    private const val KEY_START_DATE = "start-date" // 开学那周的周一，yyyy-MM-dd，空则用默认当前周

    // ---- 节次作息（可自定义）：12 组 `开始-结束`，单位「当日 00:00 起的分钟」
    private const val KEY_PERIOD_SLOTS = "period-slots"

    /** 默认总周数：一学期 20 周 */
    const val DEFAULT_TOTAL_WEEKS = 20

    /** 固定色板：同一门课在整个 App 里颜色一致，取模分配 */
    private val PALETTE = listOf(
        R.color.tint_blue_bg to R.color.tint_blue_fg,
        R.color.tint_purple_bg to R.color.tint_purple_fg,
        R.color.tint_sand_bg to R.color.tint_sand_fg,
        R.color.tint_clay_bg to R.color.tint_clay_fg,
        R.color.tint_sage_bg to R.color.tint_sage_fg,
        R.color.tint_rose_bg to R.color.tint_rose_fg,
    )

    fun colorOf(index: Int): Pair<Int, Int> = PALETTE[((index % PALETTE.size) + PALETTE.size) % PALETTE.size]

    /**
     * 一节连排的课程块。
     *
     * @param day   周几，1 = 周一 … 7 = 周日
     * @param start 起始节次，1..12（第 9-12 节是晚上，正方类系统都有）
     * @param span  连排节数，1..12
     */
    data class CourseItem(
        val day: Int,
        val start: Int,
        val span: Int,
        val name: String,
        val place: String,
        val weeks: String = "",
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun isEmpty(ctx: Context): Boolean = sp(ctx).getString(KEY_COURSES, null).isNullOrBlank()

    fun load(ctx: Context): List<CourseItem> {
        val raw = sp(ctx).getString(KEY_COURSES, null) ?: return emptyList()
        return runCatching { decode(raw) }.getOrElse { emptyList() }
    }

    fun save(ctx: Context, courses: List<CourseItem>, source: String) {
        sp(ctx).edit {
            putString(KEY_COURSES, encode(courses))
            putString(KEY_UPDATED, System.currentTimeMillis().toString())
            putString(KEY_SOURCE, source)
        }
    }

    fun clear(ctx: Context) {
        sp(ctx).edit { remove(KEY_COURSES); remove(KEY_UPDATED); remove(KEY_SOURCE) }
    }

    /**
     * 导入时间。写入侧 [save] 存的是字符串（见 KEY_UPDATED），
     * 早期版本曾按 Long 写，所以这里两种类型都要兼容，
     * 否则导入过课表的机器下次启动会在 getLong 处抛 ClassCastException。
     */
    fun updatedAt(ctx: Context): Long {
        val v = sp(ctx).all[KEY_UPDATED] ?: return 0L
        return when (v) {
            is Long -> v
            is Int -> v.toLong()
            is String -> v.toLongOrNull() ?: 0L
            else -> 0L
        }
    }

    fun source(ctx: Context): String = sp(ctx).getString(KEY_SOURCE, "") ?: ""

    fun summary(ctx: Context): String {
        val at = updatedAt(ctx)
        if (at <= 0L) return "未导入课表"
        val f = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        return "导入于 " + f.format(java.util.Date(at))
    }

    // ------------------------------------------------------------ 周数

    /**
     * 当前正在看 / 处于的那一周。
     *
     * 默认值：若设过开学日期（[KEY_START_DATE]）就按它推算到今天；否则取 1。
     * 推算逻辑见 [weekOfToday]，跨学期 / 日期错乱时用 `coerceIn(1, totalWeeks)` 兜底。
     */
    fun currentWeek(ctx: Context): Int {
        val saved = sp(ctx).getInt(KEY_CUR_WEEK, 0)
        if (saved > 0) return saved.coerceIn(1, totalWeeks(ctx))
        val derived = weekOfToday(ctx)
        return if (derived > 0) derived else 1
    }

    fun setCurrentWeek(ctx: Context, week: Int) {
        sp(ctx).edit { putInt(KEY_CUR_WEEK, week.coerceIn(1, totalWeeks(ctx))) }
    }

    fun totalWeeks(ctx: Context): Int =
        sp(ctx).getInt(KEY_TOTAL_WEEKS, DEFAULT_TOTAL_WEEKS).coerceIn(1, 30)

    fun setTotalWeeks(ctx: Context, weeks: Int) {
        sp(ctx).edit { putInt(KEY_TOTAL_WEEKS, weeks.coerceIn(1, 30)) }
    }

    /** 开学那周的周一，`yyyy-MM-dd`；空串表示没设置 */
    fun startDate(ctx: Context): String = sp(ctx).getString(KEY_START_DATE, "") ?: ""

    fun setStartDate(ctx: Context, date: String) {
        sp(ctx).edit { putString(KEY_START_DATE, date) }
    }

    /**
     * 按开学日期推算今天是第几周（开学那周 = 第 1 周）。
     * 日期没设 / 解析失败 / 今天早于开学日 → 返回 0（调用方自行兜底）。
     */
    fun weekOfToday(ctx: Context): Int {
        val start = parseDate(startDate(ctx)) ?: return 0
        val diffDays = ((System.currentTimeMillis() - start) / 86_400_000L).toInt()
        return if (diffDays < 0) 0 else diffDays / 7 + 1
    }

    // ------------------------------------------------------------ 星期与日期

    /** 今天所在那周的周一（00:00:00），用于表头日期与「今天」高亮判定 */
    fun mondayThisWeek(now: Long = System.currentTimeMillis()): Calendar {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1 = 周日 … 7 = 周六
        val offset = if (dow == Calendar.SUNDAY) -6 else Calendar.MONDAY - dow
        cal.add(Calendar.DAY_OF_MONTH, offset)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        return cal
    }

    /**
     * 第 [week] 周对应的周一。
     *
     * - 设了开学日期：`开学周一 + (week - 1) * 7`，与导入的校历同步；
     * - 没设：以「今天所在周 = 当前周」为锚点前后平移。
     */
    fun mondayOfWeek(ctx: Context, week: Int): Calendar {
        val start = parseDate(startDate(ctx))
        val base = if (start != null) {
            Calendar.getInstance().apply {
                timeInMillis = start
                add(Calendar.DAY_OF_MONTH, (week - 1) * 7)
            }
        } else {
            mondayThisWeek().apply {
                add(Calendar.DAY_OF_MONTH, (week - currentWeek(ctx)) * 7)
            }
        }
        base.set(Calendar.HOUR_OF_DAY, 0)
        base.set(Calendar.MINUTE, 0)
        base.set(Calendar.SECOND, 0)
        base.set(Calendar.MILLISECOND, 0)
        return base
    }

    /** `yyyy-MM-dd` → 毫秒；空串 / 格式不对返回 null */
    fun parseDate(raw: String): Long? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        return runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).parse(text)?.time
        }.getOrNull()
    }

    // ------------------------------------------------------------ 节次作息（页面共用，可自定义）

    /** 一节课的时间段，单位「当日 00:00 起的分钟」 */
    data class PeriodSlot(val startMin: Int, val endMin: Int)

    /** 默认作息：上午 8:00 起、下午 14:00 起、晚上 19:00 起，每节 50 分钟 + 10 分钟课间 */
    private val DEFAULT_SLOTS: List<PeriodSlot> = listOf(
        PeriodSlot(8 * 60, 8 * 60 + 50),
        PeriodSlot(9 * 60, 9 * 60 + 50),
        PeriodSlot(10 * 60 + 10, 10 * 60 + 60),
        PeriodSlot(11 * 60 + 10, 11 * 60 + 60),
        PeriodSlot(14 * 60, 14 * 60 + 50),
        PeriodSlot(15 * 60, 15 * 60 + 50),
        PeriodSlot(16 * 60 + 10, 16 * 60 + 60),
        PeriodSlot(17 * 60 + 10, 17 * 60 + 60),
        PeriodSlot(19 * 60, 19 * 60 + 50),
        PeriodSlot(20 * 60, 20 * 60 + 50),
        PeriodSlot(21 * 60, 21 * 60 + 50),
        PeriodSlot(22 * 60, 22 * 60 + 50),
    )

    /** 节次总数（1..12，与 [TimetableParser.MAX_PERIOD] 对齐） */
    val periodTotal: Int get() = DEFAULT_SLOTS.size

    fun defaultSlots(): List<PeriodSlot> = DEFAULT_SLOTS

    /**
     * 全部节次作息，永远返回 [periodTotal] 条。
     *
     * 存储形态：`480-530,540-590,...`（分钟区间，逗号分隔）。
     * 解析失败 / 条数不对 / 脏数据 → 整体回退默认，不会只坏一两节。
     */
    fun periodSlots(ctx: Context): List<PeriodSlot> {
        val raw = sp(ctx).getString(KEY_PERIOD_SLOTS, null)
        if (raw.isNullOrBlank()) return DEFAULT_SLOTS
        val parsed = runCatching { decodeSlots(raw) }.getOrNull() ?: return DEFAULT_SLOTS
        if (parsed.size != DEFAULT_SLOTS.size) return DEFAULT_SLOTS
        return parsed
    }

    /** 写入作息；非法条目（结束不晚于开始 / 越界）单条回退默认值 */
    fun setPeriodSlots(ctx: Context, slots: List<PeriodSlot>) {
        val fixed = ArrayList<PeriodSlot>(DEFAULT_SLOTS.size)
        for (i in DEFAULT_SLOTS.indices) {
            val given = slots.getOrNull(i)
            val fallback = DEFAULT_SLOTS[i]
            val ok = given != null &&
                given.startMin in 0..(24 * 60 - 1) &&
                given.endMin in 1..(24 * 60) &&
                given.endMin > given.startMin
            fixed.add(if (ok) given!! else fallback)
        }
        // 顺带把跨节重叠收一收：后一节开始早于前一节结束，就整段回退默认
        val clean = if (isMonotonic(fixed)) fixed else DEFAULT_SLOTS
        sp(ctx).edit { putString(KEY_PERIOD_SLOTS, encodeSlots(clean)) }
    }

    fun resetPeriodSlots(ctx: Context) {
        sp(ctx).edit { remove(KEY_PERIOD_SLOTS) }
    }

    private fun isMonotonic(slots: List<PeriodSlot>): Boolean {
        for (i in 1 until slots.size) {
            if (slots[i].startMin < slots[i - 1].endMin) return false
        }
        return true
    }

    private fun encodeSlots(slots: List<PeriodSlot>): String =
        slots.joinToString(",") { "${it.startMin}-${it.endMin}" }

    private fun decodeSlots(raw: String): List<PeriodSlot> =
        raw.split(',').map { part ->
            val p = part.trim().split('-')
            val s = p.getOrNull(0)?.trim()?.toIntOrNull() ?: -1
            val e = p.getOrNull(1)?.trim()?.toIntOrNull() ?: -1
            PeriodSlot(s, e)
        }

    /** 第 [period] 节（1..12）的作息；越界时取首/末节 */
    fun periodSlot(ctx: Context, period: Int): PeriodSlot {
        val list = periodSlots(ctx)
        val idx = (period - 1).coerceIn(0, list.lastIndex)
        return list[idx]
    }

    /** 节次 → 开始分钟（当日 00:00 起） */
    fun periodStartMin(ctx: Context, period: Int): Int = periodSlot(ctx, period).startMin

    /** 节次 → 结束分钟（该节下课时间，不含课间） */
    fun periodEndMin(ctx: Context, period: Int): Int = periodSlot(ctx, period).endMin

    /** 分钟 → `HH:mm` */
    fun formatHhmm(min: Int): String {
        val m = min.coerceIn(0, 24 * 60)
        return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60)
    }

    /** `HH:mm` / `H:mm` / `HHmm` → 分钟；非法返回 null */
    fun parseHhmm(text: String): Int? {
        val t = text.trim()
        if (t.isEmpty()) return null
        if (t.contains(':')) {
            val parts = t.split(':')
            val h = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: return null
            val mi = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
            if (h !in 0..24 || mi !in 0..59) return null
            return (h * 60 + mi).takeIf { it in 0..(24 * 60) }
        }
        val digits = t.toIntOrNull() ?: return null
        return when {
            digits in 0..2359 -> (digits / 100) * 60 + digits % 100
            else -> null
        }?.takeIf { it in 0..(24 * 60) }
    }

    /** 周几（1 = 周一 … 7 = 周日）的中文数字 */
    fun dayName(day: Int): String = when (day.coerceIn(1, 7)) {
        1 -> "一"
        2 -> "二"
        3 -> "三"
        4 -> "四"
        5 -> "五"
        6 -> "六"
        else -> "日"
    }

    /** 今天周几，1 = 周一 … 7 = 周日（Calendar 的周日 = 1，这里换算） */
    fun todayDay(now: Long = System.currentTimeMillis()): Int {
        val dow = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.DAY_OF_WEEK)
        return if (dow == Calendar.SUNDAY) 7 else dow - 1
    }

    /** 今天过了多少分钟（自 00:00） */
    fun nowMinute(now: Long = System.currentTimeMillis()): Int {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
    }

    /**
     * 最近要上的一节。
     *
     * @param dayOffset 0 = 今天（且还没下课），1 = 明天 … 6 = 六天后
     * @param course    原始课程块
     * @param dayLabel  卡片上的标签文案：「今日课程 / 明日课程 / 周三课程」
     * @param startMin  开始分钟，用于排序与展示
     */
    data class Upcoming(
        val dayOffset: Int,
        val course: CourseItem,
        val dayLabel: String,
        val startMin: Int,
    )

    /**
     * 从「现在」往后找最近的几节要上的课（含正在上的那节）。
     *
     * 规则：
     *  - 今天只看「还没下课」的课，已经上完的不再出现在「最近要上的课」里；
     *  - 往后最多看 7 天，按周次过滤（单双周 / 起止周都走 [weekMatches]）；
     *  - 结果按时间先后排序，最多 [limit] 条。
     */
    fun upcoming(
        ctx: Context,
        limit: Int = 4,
        now: Long = System.currentTimeMillis(),
    ): List<Upcoming> {
        val courses = load(ctx)
        if (courses.isEmpty()) return emptyList()
        val today = todayDay(now)
        val nowMin = nowMinute(now)
        val week = currentWeek(ctx)
        val slots = periodSlots(ctx)
        val out = ArrayList<Upcoming>()

        fun startOf(period: Int): Int = slots[(period - 1).coerceIn(0, slots.lastIndex)].startMin
        fun endOf(period: Int): Int = slots[(period - 1).coerceIn(0, slots.lastIndex)].endMin

        for (offset in 0..6) {
            val abs = today - 1 + offset
            val day = abs % 7 + 1
            val targetWeek = week + abs / 7
            val label = when (offset) {
                0 -> "今日课程"
                1 -> "明日课程"
                else -> "周${dayName(day)}课程"
            }
            courses.asSequence()
                .filter { it.day == day && weekMatches(it.weeks, targetWeek) }
                .filter { if (offset == 0) endOf(it.start + it.span - 1) > nowMin else true }
                .sortedBy { it.start }
                .forEach { out.add(Upcoming(offset, it, label, startOf(it.start))) }
            if (out.size >= limit) break
        }
        return out.take(limit)
    }

    /**
     * 判断一门课在第 [week] 周是否上课。
     *
     * [weeks] 是导入时剥下来的原始周次串，形态多样：
     *   `1-16周`、`1-8周`、`(1-8周)`、`1,3,5,7周`、`1-8周(单)`、`1-16周(双)`、
     *   `单周`、`双周`、`1-4,9-12周`、空串（无周次信息 = 每周都上）。
     *
     * 空串按「全程上课」处理——教务系统不写周次 / 用户手填的情况直接当每周都上。
     */
    fun weekMatches(weeks: String, week: Int): Boolean {
        val w = weeks.trim()
        if (w.isEmpty()) return true

        val oddOnly = w.contains("单") && !w.contains("双")
        val evenOnly = w.contains("双")
        if (oddOnly && week % 2 == 0) return false
        if (evenOnly && week % 2 == 1) return false

        // 提取所有 `数字-数字` 或 `数字,数字` 的周次片段
        val ranges = Regex("""\d+\s*[-~]\s*\d+""").findAll(w)
            .map { m ->
                val pair = m.value.split(Regex("""[-~]"""))
                pair[0].trim().toIntOrNull() to pair[1].trim().toIntOrNull()
            }
            .filter { it.first != null && it.second != null }
            .map { (it.first ?: 0) to (it.second ?: 0) }
            .toList()

        if (ranges.isNotEmpty()) {
            return ranges.any { (a, b) -> week in a..b }
        }

        // 没有区间（纯「单周 / 双周」或「1,3,5周」的离散写法）
        val singles = Regex("""\d+""").findAll(w)
            .map { it.value.toIntOrNull() }
            .filterNotNull()
            .toList()
        if (singles.isNotEmpty()) {
            return singles.any { it == week }
        }

        // 只剩「单周 / 双周」且没有数字：奇偶已在上方过滤，这里视为全程
        return true
    }

    // ------------------------------------------------------------ 编解码

    private fun encode(courses: List<CourseItem>): String {
        val arr = JSONArray()
        courses.forEach { c ->
            arr.put(
                JSONObject().apply {
                    put("d", c.day)
                    put("s", c.start)
                    put("n", c.span)
                    put("name", c.name)
                    put("place", c.place)
                    put("weeks", c.weeks)
                }
            )
        }
        return arr.toString()
    }

    private fun decode(raw: String): List<CourseItem> {
        val arr = JSONArray(raw)
        val out = ArrayList<CourseItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val name = o.optString("name").trim()
            if (name.isEmpty()) continue
            out.add(
                CourseItem(
                    day = o.optInt("d", 1).coerceIn(1, 7),
                    start = o.optInt("s", 1).coerceIn(1, TimetableParser.MAX_PERIOD),
                    span = o.optInt("n", 1).coerceIn(1, TimetableParser.MAX_PERIOD),
                    name = name,
                    place = o.optString("place").trim(),
                    weeks = o.optString("weeks").trim(),
                )
            )
        }
        return out
    }
}
