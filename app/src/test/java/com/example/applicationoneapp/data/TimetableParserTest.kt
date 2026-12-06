package com.example.applicationoneapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拿真实教务系统（正方 kbgrid）抓下来的网格跑解析。
 *
 * 夹具 `zf_kb_grid.json` 是 `BrowserActivity.EXTRACT_JS` 在
 * `个人课表查询` 页面上的原始输出：9 列（时间段 / 节次 / 星期一…星期日）、
 * 14 行、含标题行、含一格多课、含晚上 9-12 节。
 */
class TimetableParserTest {

    private fun fixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("zf_kb_grid.json")
        requireNotNull(stream) { "缺少测试夹具 zf_kb_grid.json" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** 离线样例页（`assets/timetable_zf_sample.html`）经 EXTRACT_JS 抓出来的网格 */
    private fun sampleFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("zf_sample_grid.json")
        requireNotNull(stream) { "缺少测试夹具 zf_sample_grid.json（跑 tools/probe_extract.py 生成）" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /**
     * 回归夹具：`hidden_timetable.html` 的抓取结果。
     * 场景是用户实际报的「选中了 12 列 × 3 行、0 个有字格子的空壳表」——
     * 真课表被 `display:none` 藏起来，`innerText` 读不到，换 DOM 取文本后才拿得出来。
     */
    private fun hiddenFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("hidden_grid.json")
        requireNotNull(stream) { "缺少测试夹具 hidden_grid.json（跑 tools/probe_extract.py 生成）" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** 同一张课表的纵排版（`星期 | 节次 | 课表信息`，31 行 × 4 列），正方「打印视图」的形态 */
    private fun verticalFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("zf_vertical_grid.json")
        requireNotNull(stream) { "缺少测试夹具 zf_vertical_grid.json" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /** 页面上只有纵排版、没有周课表时，抓取脚本退化成选它（`vertical_list.html` 的抓取结果） */
    private fun verticalSmallFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("vertical_small_grid.json")
        requireNotNull(stream) { "缺少测试夹具 vertical_small_grid.json" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    /**
     * 正方 URP「每个星期一个 tbody」的真实课表结构（`urp_tbody.html` 的抓取结果）。
     * 这套课表不是横排周课表，`dayRow` 恒为 1，常规 grid 路径永远选不中，
     * JS 侧 `urpExtract()` 按 `tbody[id^="xq_"]` 语义提取出结构化行，Kotlin 走 `fromUrpRows`。
     */
    private fun urpTbodyFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("urp_tbody_grid.json")
        requireNotNull(stream) { "缺少测试夹具 urp_tbody_grid.json（跑 tools/probe_extract.py 生成）" }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun `解析正方网格能得到课程`() {
        val courses = TimetableParser.parse(fixture())
        assertTrue("应该解析出课程，实际 ${courses.size} 条", courses.size >= 15)
    }

    @Test
    fun `表头与节次列都认得`() {
        val courses = TimetableParser.parse(fixture())
        // 星期四第 1-2 节：移动互联网技术〇 / 本部 第一实验楼机房C104 / 1-16周
        val c = requireNotNull(courses.firstOrNull { it.name == "移动互联网技术" && it.day == 4 && it.start == 1 }) {
            "没找到星期四 1-2 节的移动互联网技术，全部：$courses"
        }
        assertEquals(2, c.span)
        assertTrue("地点不该带节次前缀：${c.place}", c.place.contains("第一实验楼机房C104"))
        assertFalse("地点里不该有 (1-2节)：${c.place}", c.place.contains("节)"))
        assertEquals("1-16周", c.weeks)
    }

    @Test
    fun `一格两门课要拆开`() {
        val courses = TimetableParser.parse(fixture())
        val same = courses.filter { it.day == 5 && it.start == 1 && it.name.contains("微机系统与接口技术") }
        assertEquals("同一格里 1-9 周和 10-12 周应拆成两条，实际 $same", 2, same.size)
        assertTrue(same.any { it.weeks.contains("10-12") })
    }

    @Test
    fun `晚上 9 到 12 节不能丢`() {
        val courses = TimetableParser.parse(fixture())
        val evening = courses.filter { it.start >= 9 }
        assertTrue("晚上课被丢了：${courses.map { it.start }}", evening.isNotEmpty())
        assertTrue(evening.any { it.name.contains("物联网架构与技术") })
        assertTrue(evening.all { it.start in 9..12 })
    }

    @Test
    fun `课程名不含标记符号和调课前缀`() {
        val courses = TimetableParser.parse(fixture())
        courses.forEach { c ->
            assertFalse("课程名带标记：${c.name}", c.name.any { it in "★☆〇■◆" })
            assertFalse("课程名带【调】：${c.name}", c.name.startsWith("【调】"))
        }
    }

    @Test
    fun `抓取结果被 JSON 多包一层也能解析`() {
        val payload = fixture()
        // evaluateJavascript 会把字符串结果再编码一层，这里模拟那个形态
        val wrapped = "\"" + payload.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\""
        val courses = TimetableParser.parse(wrapped)
        assertEquals(TimetableParser.parse(payload).size, courses.size)
    }

    @Test
    fun `空白或坏数据返回空而不是抛异常`() {
        assertTrue(TimetableParser.parse("null").isEmpty())
        assertTrue(TimetableParser.parse("").isEmpty())
        assertTrue(TimetableParser.parse("{\"rows\":0,\"cols\":0,\"cells\":[]}").isEmpty())
        assertTrue(TimetableParser.parse("{oops").isEmpty())
        assertTrue(TimetableParser.parse("\"不是 JSON\"").isEmpty())
    }

    @Test
    fun `单元格文本的直接解析`() {
        // 正方：课程名 / (x-y节)周次 / 地点 / 教师
        val one = TimetableParser.parseCellCourses(
            "【调】计算机网络原理★\n(9-10节)9周\n本部 思源楼-210-智慧教室\n马旭峰(主讲)"
        )
        assertEquals(1, one.size)
        assertEquals("计算机网络原理", one[0].first)
        assertEquals("本部 思源楼-210-智慧教室", one[0].second)
        assertEquals("9周", one[0].third)

        // 没有 (x-y节) 行的普通写法
        val two = TimetableParser.parseCellText("高等数学\n张三\n教三楼201\n1-16周")
        requireNotNull(two)
        assertEquals("高等数学", two.first)
        assertEquals("教三楼201", two.second)
        assertEquals("1-16周", two.third)

        // 只有节次/时间的格子不算课
        assertTrue(TimetableParser.parseCellCourses("3").isEmpty())
        assertTrue(TimetableParser.parseCellCourses("08:00\n08:50").isEmpty())
        assertTrue(TimetableParser.parseCellCourses("上午").isEmpty())
    }

    /**
     * textContent 兜底时拿到的是「整格糊成一行」，没有任何换行。
     * 解析器要能靠 `(x-y节)` / `本部 ` / `姓名(主讲)` 这些标记自己把行拆回来。
     */
    @Test
    fun `整格糊成一行的正方格子也能解析`() {
        val one = TimetableParser.parseCellCourses(
            "移动互联网技术〇(1-2节)1-16周本部 第一实验楼机房C104杨沫(主讲)"
        )
        assertEquals("糊成一行的格子应该解析出 1 门课，实际 $one", 1, one.size)
        assertEquals("移动互联网技术", one[0].first)
        assertEquals("1-16周", one[0].third)
        assertTrue("地点不对：${one[0].second}", one[0].second.contains("第一实验楼机房C104"))
        assertFalse("地点里不该混进教师：${one[0].second}", one[0].second.contains("主讲"))

        // 一格两门课 + 糊成一行
        val two = TimetableParser.parseCellCourses(
            "微机系统与接口技术★(1-2节)1-9周本部 思源楼-404孙俊卿(主讲)" +
                "微机系统与接口技术★(1-2节)10-12周本部 第一实验楼机房C104孙俊卿(主讲)"
        )
        assertEquals("一格两门课应该拆成 2 条，实际 $two", 2, two.size)
        assertTrue(two.any { it.third.contains("10-12") })
    }

    @Test
    fun `诊断信息能指出表格数量`() {
        val text = TimetableParser.describe(fixture())
        assertTrue(text.contains("9 列"))
        assertTrue(text.contains("有内容单元格"))
    }

    /**
     * 离线样例页是给用户「不登教务系统也能验证导入链路」用的，
     * 它抓出来的网格必须和真实页解析出同样的课程——否则样例通了、真实页还是不通。
     */
    @Test
    fun `离线样例页与真实页解析结果一致`() {
        fun key(item: TimetableStore.CourseItem) =
            "${item.day}-${item.start}-${item.span}-${item.name}-${item.place}-${item.weeks}"

        val real = TimetableParser.parse(fixture()).map(::key).toSet()
        val sample = TimetableParser.parse(sampleFixture()).map(::key).toSet()
        assertEquals("样例页与真实页的解析结果不一致", real, sample)
        assertTrue("样例页至少要解析出 5 门课，实际 ${sample.size}", sample.size >= 5)
    }

    @Test
    fun `样例页诊断报告是 ok 的`() {
        val report = TimetableParser.inspect(sampleFixture())
        assertTrue("样例页应该能导入，报告：$report", report.ok)
        assertEquals(1, report.tableCount)
        assertEquals(9, report.cols)
        assertEquals(1, report.headerRow)
    }

    /**
     * 把「真实课表解析后的结果」落成 JSON，给 `tools/preview_timetable.py` 画效果图用。
     * 这样预览图里画的不是 Python 复刻的解析逻辑，而是 App 真正会拿到的那份数据。
     */
    @Test
    fun `导出解析结果快照`() {
        val courses = TimetableParser.parse(fixture())
        val json = courses.joinToString(",", "[", "]") { c ->
            """{"day":${c.day},"start":${c.start},"span":${c.span},""" +
                """"name":${q(c.name)},"place":${q(c.place)},"weeks":${q(c.weeks)}}"""
        }
        val dir = java.io.File("build")
        dir.mkdirs()
        val out = java.io.File(dir, "timetable-parsed.json")
        out.writeText(json, Charsets.UTF_8)
        println("parsed snapshot -> ${out.absolutePath} (${courses.size} courses)")
        assertTrue(courses.isNotEmpty())
        assertTrue(out.length() > 0)
    }

    // ---------------------------------------------------------------- 隐藏课表回归

    /**
     * 用户截图里的现场：前面一张 12 列 × 3 行的空壳布局表、后面才是 `display:none` 的课表。
     * 抓取脚本要跳过空壳表，并靠 DOM 取文本把藏起来的课表读出来。
     */
    @Test
    fun `空壳表被跳过而不是被选中`() {
        val grid = requireNotNull(TimetableParser.decodeForTest(hiddenFixture())) { "网格解析失败" }
        assertEquals(2, grid.tableCount)
        assertEquals("选中了第 1 张空壳表", 1, grid.pickedTable)
        assertEquals(9, grid.cols)
        assertEquals(14, grid.rows)

        val shell = grid.tables.first { it.index == 0 }
        assertEquals(12, shell.cols)
        assertEquals(3, shell.rows)
        assertEquals(0, shell.filled)

        val real = grid.tables.first { it.index == 1 }
        assertTrue("被隐藏的课表应该读到字，实际 ${real.filled}", real.filled > 20)
    }

    @Test
    fun `隐藏容器里的课表也能解析出课程`() {
        val courses = TimetableParser.parse(hiddenFixture())
        assertEquals("课程条数不对：$courses", 4, courses.size)

        // 夹具页面里这门课在「星期五 1-2 节」（见 hidden_timetable.html 的 r2 注释）
        val mobile = requireNotNull(courses.firstOrNull { it.name == "移动互联网技术" }) { "缺移动互联网技术：$courses" }
        assertEquals(5, mobile.day)
        assertEquals(1, mobile.start)
        assertEquals(2, mobile.span)
        assertEquals("1-16周", mobile.weeks)
        assertTrue("地点不对：${mobile.place}", mobile.place.contains("第一实验楼机房C104"))

        val mcu = requireNotNull(courses.firstOrNull { it.name == "单片机与嵌入式系统" }) { "缺单片机：$courses" }
        assertEquals(4, mcu.day)
        assertEquals(5, mcu.start)
        assertEquals(2, mcu.span)
        assertEquals("1-6周,8-10周", mcu.weeks)

        val iot = requireNotNull(courses.firstOrNull { it.name == "物联网架构与技术" }) { "缺物联网架构：$courses" }
        assertEquals(3, iot.day)
        assertEquals(9, iot.start)

        val policy = requireNotNull(courses.firstOrNull { it.name.contains("习近平新时代") }) { "缺习概：$courses" }
        assertEquals(3, policy.day)
        assertEquals(3, policy.start)
    }

    @Test
    fun `诊断信息列出每张表的规模`() {
        val text = TimetableParser.describe(hiddenFixture())
        assertTrue("诊断缺少各表规模：$text", text.contains("各表规模"))
        assertTrue("诊断里应标注被选中的那张：$text", text.contains("← 选中"))
        assertTrue("应该能看到 12 列 × 3 行的空壳：$text", text.contains("12列×3行"))
    }

    // ---------------------------------------------------------------- 纵排版回归

    @Test
    fun `纵排版的课表也能解析`() {
        val courses = TimetableParser.parse(verticalFixture())
        assertTrue("纵排版应该解析出课程，实际 ${courses.size} 条", courses.size >= 15)

        val mcu = requireNotNull(courses.firstOrNull { it.day == 1 && it.start == 5 }) { "缺周一 5-6 节：$courses" }
        assertEquals("单片机与嵌入式系统", mcu.name)
        assertEquals(2, mcu.span)
        assertTrue("地点不对：${mcu.place}", mcu.place.contains("仿真实验室-108"))
        assertEquals("1-15周(单)", mcu.weeks)

        // 星期四 9-10 节是两门不同的课（不同周次）
        assertEquals(2, courses.count { it.day == 4 && it.start == 9 })
        // 星期三只有 3-4 / 5-6 / 7-8 三门，没有晚课
        assertEquals(3, courses.count { it.day == 3 })
        assertEquals(0, courses.count { it.day == 3 && it.start >= 9 })
    }

    /**
     * 横排周课表和纵排列表是同一份课表的两种排版，解析出来必须一致 ——
     * 页面渲染哪种都能导入，用户不用管自己看到的是哪个视图。
     */
    @Test
    fun `横排与纵排解析结果一致`() {
        fun key(c: TimetableStore.CourseItem) = "${c.day}-${c.start}-${c.span}-${c.name}-${c.weeks}"
        val horizontal = TimetableParser.parse(fixture()).map(::key).toSet()
        val vertical = TimetableParser.parse(verticalFixture()).map(::key).toSet()
        assertEquals("两种排版的解析结果不一致", horizontal, vertical)
    }

    /** 只有纵排版页面时的整条链路：空壳表被跳过 → 选中纵排版 → 解析出 3 门课 */
    @Test
    fun `只有纵排版时也能导入`() {
        val grid = requireNotNull(TimetableParser.decodeForTest(verticalSmallFixture())) { "网格解析失败" }
        assertEquals("该选中纵排版那张（第 2 张）", 1, grid.pickedTable)

        val courses = TimetableParser.parse(verticalSmallFixture())
        assertEquals("课程条数不对：$courses", 3, courses.size)

        val mcu = requireNotNull(courses.firstOrNull { it.name == "单片机与嵌入式系统" }) { "缺单片机：$courses" }
        assertEquals(1, mcu.day)
        assertEquals(5, mcu.start)
        assertEquals(2, mcu.span)
        assertEquals("1-15周(单)", mcu.weeks)
        assertEquals("第二实验楼 仿真实验室-108", mcu.place)

        val policy = requireNotNull(courses.firstOrNull { it.name.contains("习近平新时代") }) { "缺习概：$courses" }
        assertEquals(2, policy.day)
        assertEquals(3, policy.start)
        assertEquals(2, policy.span)
    }

    // ---------------------------------------------------------------- 正方 URP「每星期一个 tbody」

    /** JS 侧识别出 urp_tbody 结构，产出的结构化行能被正确解码进 Grid */
    @Test
    fun `urp tbody 结构能被解码`() {
        val grid = requireNotNull(TimetableParser.decodeForTest(urpTbodyFixture())) { "网格解析失败" }
        assertEquals(7, grid.urpRows.size)
        assertEquals(8, grid.jsVersion)
        assertEquals("第一个是周一 5-6 单片机", 1, grid.urpRows[0].day)
        assertEquals(5, grid.urpRows[0].start)
        assertEquals(6, grid.urpRows[0].end)
    }

    /** 正方 URP「每星期一个 tbody」课表能解析出全部课程（含 rowspan 延续的课） */
    @Test
    fun `urp tbody 课表能解析出课程`() {
        val courses = TimetableParser.parse(urpTbodyFixture())
        assertEquals("课程条数不对：$courses", 7, courses.size)

        // 周一 5-6 单片机：地点「第二实验楼 仿真实验室-108」，周次 1-15周(单)
        val mcu = requireNotNull(courses.firstOrNull { it.day == 1 && it.start == 5 }) { "缺周一 5-6 单片机：$courses" }
        assertEquals("单片机与嵌入式系统", mcu.name)
        assertEquals(2, mcu.span)
        assertEquals("1-15周(单)", mcu.weeks)
        assertTrue("地点不对：${mcu.place}", mcu.place.contains("仿真实验室-108"))
        assertFalse("课程名不该带【调】：${mcu.name}", mcu.name.contains("调"))

        // 周一 7-8 微机：同一节次、不同周次拆成两门
        val micro = courses.filter { it.day == 1 && it.start == 7 }
        assertEquals("周一 7-8 微机应拆成 1-9 和 10-12 两门：$micro", 2, micro.size)
        assertTrue(micro.any { it.weeks.contains("1-9") })
        assertTrue(micro.any { it.weeks.contains("10-12") })

        // 周二 3-4 习概
        val policy = requireNotNull(courses.firstOrNull { it.day == 2 && it.start == 3 }) { "缺周二习概：$courses" }
        assertTrue(policy.name.contains("习近平新时代"))
        assertTrue("地点不对：${policy.place}", policy.place.contains("思源楼339"))

        // 周三三门
        assertEquals(3, courses.count { it.day == 3 })
        val english = requireNotNull(courses.firstOrNull { it.day == 3 && it.start == 3 }) { "缺周三英语：$courses" }
        assertTrue(english.name.contains("大学英语"))
        assertTrue("地点不对：${english.place}", english.place.contains("文科楼A203"))
    }

    // ---------------------------------------------------------------- iframe / frame 回归

    /**
     * 课表在同源 iframe 里（`iframe_wrapper.html` → `hidden_timetable.html`）。
     * 外层主文档只有一句「正在加载教务系统…」，抓取脚本必须递归进子文档；
     * 不递归的话 App 里看到的就是「12 张表、每张有字 0」。
     */
    private fun iframeFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("iframe_grid.json")
        requireNotNull(stream) {
            "缺少测试夹具 iframe_grid.json（python tools/probe_extract.py " +
                "app/src/test/resources/iframe_wrapper.html --local --dump " +
                "app/src/test/resources/iframe_grid.json）"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun `课表在同源 iframe 里也能解析`() {
        val grid = requireNotNull(TimetableParser.decodeForTest(iframeFixture())) { "网格解析失败" }
        assertEquals("应该扫到外层主文档 + 一个 iframe", 2, grid.docs)
        assertEquals("该选中 iframe 里的真课表（第 2 张）", 1, grid.pickedTable)
        assertEquals("夹具是 v7 抓取脚本产出的", 7, grid.jsVersion)
        // 主文档正文只有 13 字，真课表那 254 字在子文档里 —— 这两项一错就说明没进 iframe
        assertEquals(13, grid.pageText)
        assertEquals(listOf(13, 254), grid.docText)

        val courses = TimetableParser.parse(iframeFixture())
        assertEquals("iframe 里那张课表只有 4 门课，实际 ${courses.size} 条：$courses", 4, courses.size)

        // 课表直接在主文档（hidden_timetable.html）时解析出的课程，必须完全一致
        fun key(c: TimetableStore.CourseItem) = "${c.day}-${c.start}-${c.span}-${c.name}-${c.weeks}"
        assertEquals(
            "iframe 套壳与直接打开解析结果不一致",
            TimetableParser.parse(hiddenFixture()).map(::key).toSet(),
            courses.map(::key).toSet(),
        )
    }

    /** 诊断信息要能看出「进了几个文档、每个文档多少字」——查「有字 0」时第一条要看的字段 */
    @Test
    fun `诊断信息能看出扫了几层文档`() {
        val text = TimetableParser.describe(iframeFixture())
        assertTrue("诊断缺少文档层数：$text", text.contains("扫描文档 2 个"))
        assertTrue("诊断缺少各文档字数：$text", text.contains("各文档字数 13/254"))
        assertTrue("诊断缺少脚本版本：$text", text.contains("抓取脚本 v7"))
    }

    // ---------------------------------------------------------------- 文本不在文本节点里

    /**
     * `pseudo_timetable.html` 的抓取结果：表结构完全正确，但每个格子的 `textContent` 都是空，
     * 字一半在 `<input value>` 里（可编辑课表）、一半是 `::before / ::after` 画出来的。
     * 这正是「12 张表、有字 0」的第二种成因 —— 页面看得见，DOM 里没有。
     */
    private fun pseudoFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("pseudo_grid.json")
        requireNotNull(stream) {
            "缺少测试夹具 pseudo_grid.json（python tools/probe_extract.py " +
                "app/src/test/resources/pseudo_timetable.html --dump " +
                "app/src/test/resources/pseudo_grid.json）"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun `格子里的字在表单值和伪元素里也能解析`() {
        val grid = requireNotNull(TimetableParser.decodeForTest(pseudoFixture())) { "网格解析失败" }
        assertEquals("该选中唯一那张课表", 0, grid.pickedTable)
        assertEquals(9, grid.cols)
        assertEquals(14, grid.rows)
        // 只有 86 个字的原文，却解出 7 门课 —— 说明表单值 / 伪元素兜底真的生效了
        assertEquals(86, grid.pageText)

        val courses = TimetableParser.parse(pseudoFixture())
        assertEquals("课程条数不对：$courses", 7, courses.size)

        val mobile = requireNotNull(courses.firstOrNull { it.name == "移动互联网技术" }) { "缺移动互联网技术：$courses" }
        assertEquals(1, mobile.day)
        assertEquals(1, mobile.start)
        assertEquals(2, mobile.span)
        assertEquals("1-16周", mobile.weeks)
        assertTrue("地点不对：${mobile.place}", mobile.place.contains("第一实验楼机房C104"))

        // 伪元素画的四门「大学英语」：周一 7-8、周二 3-4、周三 1-2、周六 9-10
        val english = courses.filter { it.name == "大学英语" }
        assertEquals("大学英语条数不对：$courses", 4, english.size)
        assertEquals(
            setOf("1-7", "2-3", "3-1", "6-9"),
            english.map { "${it.day}-${it.start}" }.toSet(),
        )
        assertTrue("伪元素的周次没取到：$english", english.all { it.weeks == "1-16周" })

        val mcu = requireNotNull(courses.firstOrNull { it.name == "单片机与嵌入式系统" }) { "缺单片机：$courses" }
        assertEquals(4, mcu.day)
        assertEquals(5, mcu.start)

        val policy = requireNotNull(courses.firstOrNull { it.name.contains("习近平新时代") }) { "缺习概：$courses" }
        assertEquals(5, policy.day)
        assertEquals(7, policy.start)
        assertTrue("地点不对：${policy.place}", policy.place.contains("文科楼A203"))
    }

    // ---------------------------------------------------------------- 坐标重建（字不在 td 里）

    /**
     * `geom_timetable.html` 的抓取结果：表格 `<td>` 全空，课程文字全在**绝对定位的覆盖层 div** 里
     * （正方那种「表格只画线、文字浮在上面」的排版）。
     * 逐格取文本一个字都读不到，只能靠 `geomGrid()` 用坐标把文字归到行列。
     */
    private fun geomFixture(): String {
        val stream = javaClass.classLoader!!.getResourceAsStream("geom_grid.json")
        requireNotNull(stream) {
            "缺少测试夹具 geom_grid.json（python tools/probe_extract.py " +
                "app/src/test/resources/geom_timetable.html --dump " +
                "app/src/test/resources/geom_grid.json）"
        }
        return stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    @Test
    fun `文字在覆盖层里也能按坐标重建出网格`() {
        val grid = requireNotNull(TimetableParser.decodeForTest(geomFixture())) { "网格解析失败" }
        assertEquals("该选中唯一的周课表", 0, grid.pickedTable)
        assertEquals(9, grid.cols)
        assertEquals(14, grid.rows)
        val info = grid.tables.first { it.index == 0 }
        assertEquals("这张表应该走坐标重建", "geom", info.via)
        assertTrue("坐标重建后应该有字，实际 ${info.filled}", info.filled >= 30)

        // 覆盖层里一个字都不在 td 里，所以逐格路径必然是 0
        assertEquals(0, info.withTd)

        val courses = TimetableParser.parse(geomFixture())
        assertEquals("课程条数不对：$courses", 7, courses.size)

        val mobile = requireNotNull(courses.firstOrNull { it.name == "移动互联网技术" }) { "缺移动互联网技术：$courses" }
        assertEquals(1, mobile.day)
        assertEquals(1, mobile.start)
        assertEquals(2, mobile.span)
        assertEquals("1-16周", mobile.weeks)
        assertTrue("地点不对：${mobile.place}", mobile.place.contains("第一实验楼机房C104"))

        val mcu = requireNotNull(courses.firstOrNull { it.name == "单片机与嵌入式系统" }) { "缺单片机：$courses" }
        assertEquals(4, mcu.day)
        assertEquals(5, mcu.start)
        assertEquals("1-15周(单)", mcu.weeks)

        val policy = requireNotNull(courses.firstOrNull { it.name.contains("习近平新时代") }) { "缺习概：$courses" }
        assertEquals(5, policy.day)
        assertEquals(7, policy.start)
        assertTrue("地点不对：${policy.place}", policy.place.contains("文科楼A203"))

        // 三门「大学英语」都要在：周一 7-8 / 周二 3-4 / 周六 9-10
        assertEquals(3, courses.count { it.name == "大学英语" })
        assertEquals(
            setOf("1-7", "2-3", "6-9"),
            courses.filter { it.name == "大学英语" }.map { "${it.day}-${it.start}" }.toSet(),
        )
    }

    private fun q(s: String) = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
}
