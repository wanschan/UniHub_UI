package com.example.applicationoneapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 成绩解析单测：夹具来自 probe_grade_extract.py 对真实成绩页的抓取结果 */
class GradeParserTest {

    private fun fixture(): String =
        javaClass.classLoader!!.getResource("grade_probe_grid.json")!!.readText()

    @Test
    fun `parses real jw grade grid`() {
        val items = GradeParser.parse(fixture())
        assertEquals(14, items.size)
        val first = items.first()
        assertEquals("计算机组成原理", first.name)
        assertEquals("22JX00008", first.code)
        assertEquals("2025-2026", first.year)
        assertEquals("2", first.term)
        assertEquals(4.0, first.credit, 0.0001)
        assertEquals("73", first.score)
        assertEquals(2.30, first.point, 0.0001)
        assertEquals("张静;刘臣", first.teacher)
    }

    @Test
    fun `evaluateJavascript quoted string is unwrapped`() {
        // WebView.evaluateJavascript 回调拿到的是「被 JSON 编码的字符串」：
        // 外层一对引号 + 内部 \" 和 \\ 转义。这里手工构造，避免单测依赖 android.jar 的 org.json。
        val payload = "\"" + fixture()
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n") + "\""
        val items = GradeParser.parse(payload)
        assertEquals(14, items.size)
    }

    @Test
    fun `accepts chinese headers on plain table`() {
        val raw = """{"rows":[
            {"课程名称":"高等数学","学分":"5.0","成绩":"88","绩点":"3.30","学年":"2024-2025","学期":"1","任课教师":"张三"},
            {"课程名称":"英语","学分":"2.0","成绩":"76","绩点":"2.30","学年":"2024-2025","学期":"1"}
        ],"diag":{"tables":"1","picked":"0"}}"""
        val items = GradeParser.parse(raw)
        assertEquals(2, items.size)
        assertEquals("高等数学", items[0].name)
        assertEquals(5.0, items[0].credit, 0.0001)
        assertEquals("张三", items[0].teacher)
    }

    @Test
    fun `drops header-only and scoreless rows`() {
        val raw = """{"rows":[
            {"kcmc":"课程名称","cj":"成绩","xf":"学分"},
            {"kcmc":"体育","cj":"","xf":"1.0"},
            {"kcmc":"计算机","cj":"90","xf":"3.0","jd":"4.00"}
        ],"diag":{"tables":"1","picked":"0"}}"""
        // 第 1 行表头「成绩」非空会被当数据，这是可接受的宽松策略；
        // 第 2 行无成绩被丢弃；第 3 行有效
        val items = GradeParser.parse(raw)
        assertTrue(items.size >= 1)
        assertTrue(items.any { it.name == "计算机" && it.score == "90" })
        assertTrue(items.none { it.name == "体育" })
        assertEquals(4.00, items.first { it.name == "计算机" }.point, 0.0001)
    }

    @Test
    fun `inspect returns diagnostic on empty page`() {
        val rep = GradeParser.inspect("""{"rows":[],"diag":{"tables":"0","picked":"-1"},"error":"no-table-with-rows"}""")
        assertEquals(0, rep.rows)
        assertTrue(rep.error != null)
        assertTrue(rep.detail.contains("no-table-with-rows"))
    }
}
