package com.example.applicationoneapp.data

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

/**
 * 成绩仓库：来源为「内置浏览器 → 导入成绩」抓下来的正方成绩表。
 *
 * 与 [TimetableStore] 同一套范式：SharedPreferences 存 JSON 字符串，没导入时为空态。
 * 成绩不存示例数据——写死的分数会误导人，空态明确提示去教务系统导入。
 */
object GradeStore {

    private const val SP = "unihub_grades"
    private const val KEY_ITEMS = "items-json"
    private const val KEY_UPDATED = "updated-at"
    private const val KEY_SOURCE = "source"

    /**
     * 一门课的原始成绩记录。字段尽量只做搬运，不在存储层做口径换算。
     *
     * @param point 页面给的绩点；-1 表示页面没提供（此时展示层按分数兜底换算）
     * @param xfjd  学分绩点；-1 表示没提供
     */
    data class GradeItem(
        val year: String = "",       // 学年 "2025-2026"
        val term: String = "",       // 学期原始值 "1" / "2" / "3"
        val code: String = "",       // 课程代码 kch
        val name: String,            // 课程名称 kcmc
        val nature: String = "",     // 课程性质 kcxzmc
        val credit: Double = 0.0,    // 学分 xf
        val score: String = "",      // 成绩 cj，保留字符串（可能是"优秀""通过"）
        val point: Double = -1.0,    // 绩点 jd
        val remark: String = "",     // 成绩备注 cjbz
        val examType: String = "",   // 成绩性质 ksxz
        val teacher: String = "",    // 任课教师 jsxm
        val xfjd: Double = -1.0,     // 学分绩点 xfjd
    ) {
        /** 分数数值；非数字成绩（等级制）返回 -1 */
        val scoreNumber: Double get() = score.trim().toDoubleOrNull() ?: -1.0

        /** 是否不及格；等级制成绩不参与判断 */
        val isFail: Boolean get() {
            val s = scoreNumber
            return s in 0.0..<60.0
        }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)

    fun isEmpty(ctx: Context): Boolean = sp(ctx).getString(KEY_ITEMS, null).isNullOrBlank()

    fun load(ctx: Context): List<GradeItem> {
        val raw = sp(ctx).getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching { decode(raw) }.getOrElse { emptyList() }
    }

    fun save(ctx: Context, items: List<GradeItem>, source: String) {
        sp(ctx).edit {
            putString(KEY_ITEMS, encode(items))
            putString(KEY_UPDATED, System.currentTimeMillis().toString())
            putString(KEY_SOURCE, source)
        }
    }

    fun clear(ctx: Context) {
        sp(ctx).edit { remove(KEY_ITEMS); remove(KEY_UPDATED); remove(KEY_SOURCE) }
    }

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
        if (at <= 0L) return "未导入成绩"
        val f = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
        return "导入于 " + f.format(java.util.Date(at))
    }

    /**
     * 数据里出现过的学期，按学年+学期倒序去重。返回 (学年, 学期) 对，
     * 供展示层生成「2025-2026 第2学期」这类分段按钮。
     */
    fun terms(ctx: Context): List<Pair<String, String>> =
        load(ctx).asSequence()
            .map { it.year.trim() to it.term.trim() }
            .filter { it.first.isNotEmpty() || it.second.isNotEmpty() }
            .distinct()
            .sortedWith(compareByDescending<Pair<String, String>> { it.first }.thenByDescending { it.second })
            .toList()

    // ------------------------------------------------------------ 编解码

    private fun encode(items: List<GradeItem>): String {
        val arr = JSONArray()
        items.forEach { g ->
            arr.put(JSONObject().apply {
                put("y", g.year)
                put("t", g.term)
                put("c", g.code)
                put("n", g.name)
                put("na", g.nature)
                put("cr", g.credit)
                put("s", g.score)
                put("p", g.point)
                put("r", g.remark)
                put("et", g.examType)
                put("te", g.teacher)
                put("xj", g.xfjd)
            })
        }
        return arr.toString()
    }

    private fun decode(raw: String): List<GradeItem> {
        val arr = JSONArray(raw)
        val out = ArrayList<GradeItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val name = o.optString("n").trim()
            if (name.isEmpty()) continue
            out.add(
                GradeItem(
                    year = o.optString("y").trim(),
                    term = o.optString("t").trim(),
                    code = o.optString("c").trim(),
                    name = name,
                    nature = o.optString("na").trim(),
                    credit = o.optString("cr").toDoubleOrNull() ?: 0.0,
                    score = o.optString("s").trim(),
                    point = o.optString("p").toDoubleOrNull() ?: -1.0,
                    remark = o.optString("r").trim(),
                    examType = o.optString("et").trim(),
                    teacher = o.optString("te").trim(),
                    xfjd = o.optString("xj").toDoubleOrNull() ?: -1.0,
                )
            )
        }
        return out
    }
}
