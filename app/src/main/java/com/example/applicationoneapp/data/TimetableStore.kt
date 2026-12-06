package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit
import com.example.applicationoneapp.R
import org.json.JSONArray
import org.json.JSONObject

/**
 * 课表数据仓库。
 *
 * 来源有两条：内置示例（[demo]）与「内置浏览器 → 导入课表」抓下来的真实数据。
 * 存 SharedPreferences（JSON 字符串），够小、无需数据库；导入后覆盖整张表。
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
        val raw = sp(ctx).getString(KEY_COURSES, null) ?: return demo()
        return runCatching { decode(raw) }.getOrElse { demo() }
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
        if (at <= 0L) return "内置示例课表"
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
        val raw = startDate(ctx)
        if (raw.isBlank()) return 0
        return runCatching {
            val f = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            val start = f.parse(raw) ?: return 0
            val today = java.util.Calendar.getInstance()
            val diffDays = ((today.timeInMillis - start.time) / 86_400_000L).toInt()
            if (diffDays < 0) 0 else diffDays / 7 + 1
        }.getOrDefault(0)
    }

    /**
     * 判断一门课在第 [week] 周是否上课。
     *
     * [weeks] 是导入时剥下来的原始周次串，形态多样：
     *   `1-16周`、`1-8周`、`(1-8周)`、`1,3,5,7周`、`1-8周(单)`、`1-16周(双)`、
     *   `单周`、`双周`、`1-4,9-12周`、空串（无周次信息 = 每周都上）。
     *
     * 空串按「全程上课」处理——示例课表周次写的都是区间，但用户手填 / 某些系统
     * 可能没有周次，此时不显示反而丢课。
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

    /** 内置示例：没有导入数据时用它撑起界面 */
    fun demo(): List<CourseItem> = listOf(
        CourseItem(1, 3, 2, "创新创业教育", "本部思源楼-335", "1-16周"),
        CourseItem(3, 3, 2, "综合英语IV", "本部思源楼-236", "1-16周"),
        CourseItem(4, 3, 2, "网络安全技术与实践", "本部第二实验楼 仿真实验", "1-8周"),
        CourseItem(1, 5, 2, "Web程序设计(C)", "本部计算机基础实验室-3(5)", "1-16周"),
        CourseItem(4, 5, 2, "计算机组成原理", "本部第二实验楼-402-403", "1-16周"),
        CourseItem(2, 7, 2, "计算机组成原理", "本部第二实验楼-402-403", "1-16周"),
        CourseItem(3, 7, 2, "毛泽东思想和中国特色社会主义理论体系概论", "本部", "1-16周"),
        CourseItem(4, 7, 2, "Web程序设计(C)", "本部计算机基础实验室-3(5)", "1-16周"),
    )
}
