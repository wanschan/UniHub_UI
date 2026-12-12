package com.example.applicationoneapp.data

/**
 * 成绩解析器：把 GRADE_EXTRACT_JS 抓回的原始字段行转成 [GradeStore.GradeItem]。
 *
 * 抓取脚本只负责「把表格每行的字段名和值搬回来」，不认字段、不做换算；
 * 字段名归一、学分/绩点容错、诊断全在这里，改规则不用改抓取脚本也不用重装。
 *
 * 自带 [MiniJson]：不依赖 android.jar 的 org.json，方便在 JVM 单测里直接断言。
 */
object GradeParser {

    data class Report(
        val rows: Int,
        val tableCount: Int,
        val picked: Int,
        val detail: String,
        val error: String? = null,
        val items: List<GradeStore.GradeItem> = emptyList(),
    )

    private const val K_YEAR = "year"
    private const val K_TERM = "term"
    private const val K_CODE = "code"
    private const val K_NAME = "name"
    private const val K_NATURE = "nature"
    private const val K_CREDIT = "credit"
    private const val K_SCORE = "score"
    private const val K_POINT = "point"
    private const val K_REMARK = "remark"
    private const val K_EXAM = "exam"
    private const val K_TEACHER = "teacher"
    private const val K_XFJD = "xfjd"

    /** 标准字段 → 可接受的输入键（正方 jqGrid 名 + 常见中文表头），顺序即优先级 */
    private val KEYS: List<Pair<String, List<String>>> = listOf(
        K_NAME to listOf("kcmc", "课程名称", "课程名", "课程"),
        K_CODE to listOf("kch", "kcdm", "课程代码", "课程编号"),
        K_YEAR to listOf("xnmmc", "xnm", "学年"),
        K_TERM to listOf("xqmmc", "xqm", "学期"),
        K_NATURE to listOf("kcxzmc", "kcxz", "课程性质"),
        K_CREDIT to listOf("xf", "学分"),
        K_SCORE to listOf("cj", "成绩", "分数", "考试结果"),
        K_POINT to listOf("jd", "绩点", "课程绩点"),
        K_XFJD to listOf("xfjd", "学分绩点"),
        K_REMARK to listOf("cjbz", "成绩备注", "备注"),
        K_EXAM to listOf("ksxz", "ksxzmc", "考试性质", "成绩性质", "考核方式"),
        K_TEACHER to listOf("jsxm", "任课教师", "教师"),
    )

    /** 主入口：返回可存入仓库的成绩条目；解析不出有效行返回空列表 */
    fun parse(raw: String): List<GradeStore.GradeItem> = inspect(raw).items

    /**
     * 解析并给出诊断。抓取脚本返回 `{rows:[{字段名:值}],diag:{...}}`。
     * 只有「有课名且有成绩」的行算有效；表头行、空行会被丢弃。
     */
    fun inspect(raw: String): Report {
        val text = unwrap(raw)
        if (text.isBlank()) return Report(0, 0, -1, "没有拿到页面数据", "empty")

        val root = runCatching { MiniJson(text).parse() }.getOrNull() as? Map<*, *>
            ?: return Report(0, 0, -1, text.take(600), "json")

        val error = root["error"] as? String
        val diag = root["diag"] as? Map<*, *>
        val tableCount = str(diag?.get("tables")).toIntOrNull() ?: 0
        val picked = str(diag?.get("picked")).toIntOrNull() ?: -1
        val rawRows = root["rows"] as? List<*>
            ?: return Report(0, tableCount, picked, dump(diag), error ?: "norows")

        val items = ArrayList<GradeStore.GradeItem>()
        val samples = ArrayList<String>()
        for (row in rawRows) {
            val map = row as? Map<*, *> ?: continue
            val all = normKeys(map)
            val name = str(all[K_NAME])
            if (name.isBlank()) continue
            val score = str(all[K_SCORE])
            if (score.isBlank()) continue
            items.add(
                GradeStore.GradeItem(
                    year = str(all[K_YEAR]),
                    term = str(all[K_TERM]),
                    code = str(all[K_CODE]),
                    name = name,
                    nature = str(all[K_NATURE]),
                    credit = str(all[K_CREDIT]).toDoubleOrNull() ?: 0.0,
                    score = score,
                    point = str(all[K_POINT]).toDoubleOrNull() ?: -1.0,
                    remark = str(all[K_REMARK]),
                    examType = str(all[K_EXAM]),
                    teacher = str(all[K_TEACHER]),
                    xfjd = str(all[K_XFJD]).toDoubleOrNull() ?: -1.0,
                )
            )
            if (samples.size < 4) samples.add("$name / $score / ${str(all[K_CREDIT])} 学分")
        }

        val detail = buildString {
            append("识别成绩行 ${items.size} 条；页面表格 $tableCount 张，选中第 ${picked + 1} 张\n")
            if (samples.isNotEmpty()) {
                append("样例：\n")
                samples.forEach { append("  · $it\n") }
            }
            if (items.isEmpty() && error != null) append("错误：$error\n")
            append(dump(diag))
        }
        return Report(
            rows = items.size, tableCount = tableCount, picked = picked, detail = detail,
            error = if (items.isEmpty()) (error ?: "empty") else null,
            items = items,
        )
    }

    private fun normKeys(map: Map<*, *>): Map<String, Any?> {
        val out = HashMap<String, Any?>()
        for ((std, aliases) in KEYS) {
            for (a in aliases) {
                if (map.containsKey(a)) { out[std] = map[a]; break }
            }
        }
        return out
    }

    private fun str(v: Any?): String = when (v) {
        null -> ""
        is String -> v.trim()
        else -> v.toString().trim()
    }

    private fun dump(diag: Map<*, *>?): String {
        if (diag == null) return "(脚本未返回诊断信息)"
        return buildString { diag.forEach { (k, v) -> append("$k = ${str(v)}\n") } }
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
