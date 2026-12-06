package com.example.applicationoneapp.data

/**
 * 教务系统课表解析。
 *
 * 浏览器里注入的脚本只做一件最保守的事：把页面里**每一张表**按 rowspan / colspan 展开成
 * 网格，连同每个单元格的原始文本一起交回来（见 [com.example.applicationoneapp.ui.BrowserActivity]
 * 的 EXTRACT_JS）。找表、认列、剥周次、猜地点这些容易出错的活全在这里做，改规则不用重装 JS。
 *
 * 这里刻意不依赖 `org.json`：一是抓到的结构很简单（`{rows, cols, cells:[{r,c,rs,cs,t}]}`），
 * 二是 Android 的 `org.json` 在 JVM 单测里只是个会抛 `Stub!` 的空壳。自己写几十行解析，
 * [parse] 才能端到端跑单测——真实课表样本见 `src/test/resources/zf_kb_grid.json`。
 */
object TimetableParser {

    /** 支持到 12 节（正方类系统：上午 4 + 下午 4 + 晚上 4） */
    const val MAX_PERIOD = 12

    private val WEEKDAYS = listOf("一", "二", "三", "四", "五", "六", "日")

    private val WEEKDAY_ALIAS = mapOf(
        "1" to 1, "2" to 2, "3" to 3, "4" to 4, "5" to 5, "6" to 6, "7" to 7,
        "mon" to 1, "tue" to 2, "wed" to 3, "thu" to 4, "fri" to 5, "sat" to 6, "sun" to 7,
    )

    /** 形如 `1-16周`、`1,3,5周`、`(1-8周)`、`单周` */
    private val WEEK_PATTERN =
        Regex("""[（(]?\s*\d+(?:\s*[-~,，]\s*\d+)*\s*周(?:\([单双]\)|（[单双]）|单|双)?\s*[)）]?""")

    /** 正方式行首：`(9-10节)1-8周`，第二组是周次 */
    private val SLOT_WEEK_LINE = Regex("""^[（(]\s*\d{1,2}\s*[-~]\s*\d{1,2}\s*节\s*[)）]\s*(.+)$""")

    /** 节次格：`1`、`1-2`、`第 3 节` */
    private val SLOT_NUMBER = Regex("""^第?\s*(\d{1,2})\s*[-~]?\s*(\d{0,2})\s*节?$""")

    /** 纵排版里的节次格：`5-6`、`9-10`（两个数必须有） */
    private val SLOT_RANGE = Regex("""^第?\s*(\d{1,2})\s*[-~]\s*(\d{1,2})\s*节?$""")

    /** 纵排版课程格里的 `周数：1-16周(单)` */
    private val V_WEEKS = Regex("""周数\s*[:：]\s*(\S+)""")

    /** 纵排版课程格里的 `上课地点：思源楼-210 教师 ：张三` */
    private val V_PLACE = Regex("""上课地点\s*[:：]\s*(.+?)(?:\s*教师|$)""")

    /** 地点常见特征 */
    private val PLACE_HINT = Regex("""(楼|室|馆|场|机房|实验|校区|中心|基地|阶|教\d|\d+-\d+)""")

    /**
     * 紧贴地点特征词前面的建筑名前缀：`第一实验楼`、`教三楼`、`三号教学楼`。
     * 切「课程名 / 地点」时要把这段一起划进地点，否则课程名尾巴上会挂个「第一」。
     */
    private val PLACE_PREFIX = Regex("""(第[一二三四五六七八九十百零0-9]{1,3}|教[一二三四五六七八九十0-9]{1,2}|[一二三四五六七八九十]{1,2}号)$""")

    /** 教师行：`杨沫(主讲)`、`张三 老师` */
    private val TEACHER_HINT = Regex("""(主讲|老师|教师|助教|教授)""")

    /**
     * 整格糊成一行时的断点：`(1-2节)` 前、`周数：` 前、`上课地点：` 前、`校区` 前（含「本部 」这种）、
     * `姓名(主讲)` 前。用于把 textContent 兜底拿到的单行文本拆回结构化几行。
     */
    private val INLINE_SPLIT = Regex(
        """(?=[（(]\s*\d{1,2}\s*[-~]\s*\d{1,2}\s*节\s*[)）])""" +
            """|(?=周数\s*[:：])|(?=上课地点\s*[:：])|(?=校区\s*[:：])|(?=教师\s*[:：])""" +
            """|(?=(?:本部|东校区|西校区|南校区|北校区|新校区|老校区)[\s\u00a0])""" +
            """|(?=[\u4e00-\u9fa5]{2,4}\s*[（(]\s*(?:主讲|老师|教师|助教)\s*[)）])"""
    )

    /** 课程名尾部的标记符号（★理论 ☆实验 〇其他 ■实践 ◆上机） */
    private val NAME_MARKS = Regex("""[★☆〇■◆◇●○\s]+$""")

    data class Grid(
        val cells: List<Cell>,
        val rows: Int,
        val cols: Int,
        val tableCount: Int = 0,
        val pickedTable: Int = -1,
        val tables: List<TableInfo> = emptyList(),
        val docs: Int = 0,
        val pageText: Int = -1,
        val docText: List<Int> = emptyList(),
        val jsVersion: Int = 0,
        /** 「原文多却取不到字」那张表的 HTML 原文（诊断用，看真实 DOM 结构） */
        val domHtml: String = "",
        /** 正方 URP「每个星期一个 tbody」结构提取出的结构化行（day/start/end/text） */
        val urpRows: List<UrpRow> = emptyList(),
        /** urp 提取器识别到几个 xq tbody */
        val urpSeen: Int = 0,
        /** urp 提取器每个 tbody 抽到几门课的调试串（如 "xq_1=3 xq_2=1"） */
        val urpDbg: String = "",
    )

    /** 正方 URP tbody 提取器产出的一行：星期几 / 起始节 / 结束节 / 课程原文 */
    data class UrpRow(
        val day: Int,
        val start: Int,
        val end: Int,
        val text: String,
    )

    /** 页面上每一张表的规模，抓不到课时用来看「到底是哪张表有内容」 */
    data class TableInfo(
        val index: Int,
        val rows: Int,
        val cols: Int,
        val filled: Int,
        val dayRow: Int = 0,
        /** textContent 里的非空白字数：有原文却没取到字 → 是我们取文本的方式不对 */
        val raw: Int = 0,
        val head: String = "",
        /** 表里 `<td>` 的个数（只在有字取不到时才统计） */
        val tds: Int = 0,
        /** 其中 `textContent` 非空的个数：为 0 说明字根本不在 td 里 */
        val withTd: Int = 0,
        /** `innerHTML` 长度：不为 0 说明字在字符串里，是取法的问题 */
        val html: Int = 0,
        /** 从 innerHTML 去标签捞到的第一段字，能看出它是课名还是脚本文本 */
        val sample: String = "",
        /** 这张表是怎么取到字的：`dom` 逐格读 / `geom` 按坐标重建 */
        val via: String = "dom",
    )

    data class Cell(
        val row: Int,
        val col: Int,
        val rowSpan: Int,
        val colSpan: Int,
        val text: String,
    )

    // ------------------------------------------------------------ 入口

    /**
     * @param raw 浏览器 evaluateJavascript 回来的值（可能被包了一层引号）
     * @return 解析出的课程；识别不到时返回空列表
     */
    fun parse(raw: String): List<TimetableStore.CourseItem> {
        val json = unwrap(raw) ?: return emptyList()
        val grid = decodeGrid(json) ?: return emptyList()
        return fromGrid(grid)
    }

    /** 去掉 evaluateJavascript 结果外层的字符串引号与转义 */
    fun unwrap(raw: String): String? {
        val text = raw.trim()
        if (text.isEmpty() || text == "null") return null
        val root = runCatching { MiniJson(text).root }.getOrNull() ?: return null
        return when (root) {
            // evaluateJavascript 会把字符串结果再 JSON 编码一层，所以先解一层字符串
            is String -> root
            is Map<*, *> -> text
            else -> null
        }
    }

    /** 失败时给用户看的一行人话：几张表、选中哪张、多大、抽几个格子 */
    fun describe(raw: String): String {
        val json = unwrap(raw) ?: return "页面没有返回任何数据（可能是空白页，或还没加载完）"
        val grid = decodeGrid(json) ?: return "返回的数据不是课表网格"
        val filled = grid.cells.count { it.text.isNotBlank() }
        val head = buildString {
            append("表格 ${grid.tableCount} 张")
            if (grid.pickedTable >= 0) append("，选中第 ${grid.pickedTable + 1} 张")
            else append("，一张都没选中")
            append("，${grid.cols} 列 × ${grid.rows} 行")
            append("，有内容单元格 $filled 个")
            if (grid.docs > 1) append("，扫描文档 ${grid.docs} 个")
            if (grid.pageText >= 0) append("，整页文字 ${grid.pageText}")
            if (grid.docText.isNotEmpty()) append("，各文档字数 ${grid.docText.joinToString("/")}")
            if (grid.jsVersion > 0) append("，抓取脚本 v${grid.jsVersion}")
            if (grid.urpRows.isNotEmpty()) append("，URP纵排 ${grid.urpRows.size} 行（每星期一个tbody）")
            if (grid.urpSeen > 0) {
                append("，URP识别 ${grid.urpSeen} 个星期tbody")
                if (grid.urpDbg.isNotBlank()) append(" [${grid.urpDbg}]")
            }
        }
        // 每张表多大、几个格子有字：一眼能看出「有内容的那张是不是被漏掉了」
        val tableLines = if (grid.tables.isEmpty()) {
            ""
        } else {
            buildString {
                append("\n\n各表规模（有字 = 取到的文字格子数，原文 = DOM 里的字数，")
                append("星期行 = 同一行里最多几个「星期X」）：")
                grid.tables.forEach { t ->
                    append("\n  #${t.index + 1}  ${t.cols}列×${t.rows}行  有字${t.filled}  原文${t.raw}  星期行${t.dayRow}")
                    // 一个字都没取到时才有的自证：td 几个、几个 td 自己也没字、innerHTML 多长、捞到的第一段字
                    if (t.tds > 0 || t.html > 0) {
                        append("\n       td${t.tds}个（textContent有字${t.withTd}个）  innerHTML${t.html}")
                        if (t.sample.isNotBlank()) append("  样本「${t.sample.take(30)}」")
                        if (t.via == "html") append("  ← 字符串重建")
                        if (t.via == "geom") append("  ← 坐标重建")
                    }
                    if (t.index == grid.pickedTable) append("  ← 选中")
                    if (t.head.isNotBlank()) append("  | ${t.head.replace('\n', ' ').take(30)}")
                }
            }
        }
        val sample = grid.cells.asSequence()
            .filter { it.text.isNotBlank() }
            .take(6)
            .joinToString("\n") { "r${it.row}c${it.col}: ${it.text.replace('\n', '｜').take(48)}" }
        val sampleText = if (sample.isEmpty()) "" else "\n\n前几个单元格：\n$sample"
        val domText = if (grid.domHtml.isEmpty()) "" else "\n\n真实DOM原文（前2000字）：\n${grid.domHtml.take(2000)}"
        return head + tableLines + sampleText + domText
    }

    /**
     * 导入失败时用来判断「到底卡在哪一步」：有没有表、有没有表头、表格是不是空的。
     * 界面上据此给不同的提示，而不是统一丢一句「没识别到」。
     */
    data class Report(
        val courses: Int,
        val tableCount: Int,
        val cols: Int,
        val rows: Int,
        val filled: Int,
        val headerRow: Int,
        val courseCells: Int,
        val detail: String,
        /** 抓取脚本最终选中的是第几张表（-1 = 一张都没选中） */
        val pickedTable: Int = -1,
        /** 页面上「有字的格子最多」的那张表有几个字——用来区分「页面全空」和「有料但认不出」 */
        val maxFilled: Int = 0,
    ) {
        val ok: Boolean get() = courses > 0
    }

    fun inspect(raw: String): Report {
        val json = unwrap(raw)
        val grid = json?.let { decodeGrid(it) }
        val courses = if (grid == null) emptyList() else fromGrid(grid)
        val headerRow = grid?.let { headerRowOf(it) } ?: -1
        val dayCols = if (grid == null || headerRow < 0) {
            emptySet()
        } else {
            grid.cells.filter { it.row == headerRow }
                .filter { dayOf(it.text) != null }
                .map { it.col }
                .toSet()
        }
        val courseCells = if (grid == null) {
            0
        } else {
            grid.cells.count { it.row > headerRow && it.col in dayCols && parseCellCourses(it.text).isNotEmpty() }
        }
        return Report(
            courses = courses.size,
            tableCount = grid?.tableCount ?: 0,
            cols = grid?.cols ?: 0,
            rows = grid?.rows ?: 0,
            filled = grid?.cells?.count { it.text.isNotBlank() } ?: 0,
            headerRow = headerRow,
            courseCells = courseCells,
            detail = describe(raw),
            pickedTable = grid?.pickedTable ?: -1,
            maxFilled = grid?.tables?.maxOfOrNull { it.filled } ?: 0,
        )
    }

    private fun headerRowOf(grid: Grid): Int {
        val byRow = grid.cells.filter { it.rowSpan == 1 && it.colSpan == 1 }.groupBy { it.row }
        return byRow.entries
            .maxByOrNull { (_, cells) -> cells.count { dayOf(it.text) != null } }
            ?.takeIf { (_, cells) -> cells.count { dayOf(it.text) != null } >= 5 }
            ?.key ?: -1
    }

    /** 单测入口：把抓取结果解成 [Grid]（生产代码走 [parse] / [inspect]） */
    internal fun decodeForTest(raw: String): Grid? = unwrap(raw)?.let { decodeGrid(it) }

    private fun decodeGrid(json: String): Grid? = runCatching {

        val root = MiniJson(json).root as? Map<*, *> ?: return null
        val rawCells = root["cells"] as? List<*> ?: return null
        val cells = ArrayList<Cell>(rawCells.size)
        rawCells.forEach { item ->
            val o = item as? Map<*, *> ?: return@forEach
            val text = (o["t"] as? String)?.trim().orEmpty()
            if (text.isEmpty()) return@forEach
            cells.add(
                Cell(
                    row = intOf(o["r"]),
                    col = intOf(o["c"]),
                    rowSpan = intOf(o["rs"], 1).coerceAtLeast(1),
                    colSpan = intOf(o["cs"], 1).coerceAtLeast(1),
                    text = text,
                )
            )
        }
        val diag = root["diag"] as? Map<*, *>
        val tables = (diag?.get("list") as? List<*>)?.mapNotNull { item ->
            val o = item as? Map<*, *> ?: return@mapNotNull null
            TableInfo(
                index = intOf(o["i"]),
                rows = intOf(o["rows"]),
                cols = intOf(o["cols"]),
                filled = intOf(o["filled"]),
                dayRow = intOf(o["day"]),
                raw = intOf(o["raw"]),
                head = (o["head"] as? String).orEmpty(),
                tds = intOf(o["tds"]),
                withTd = intOf(o["withTd"]),
                html = intOf(o["html"]),
                sample = (o["sample"] as? String).orEmpty(),
                via = (o["via"] as? String).orEmpty().ifEmpty { "dom" },
            )
        } ?: emptyList()
        Grid(
            cells = cells,
            rows = intOf(root["rows"]),
            cols = intOf(root["cols"]),
            tableCount = intOf(diag?.get("tables")),
            pickedTable = intOf(diag?.get("picked"), -1),
            tables = tables,
            docs = intOf(diag?.get("docs")),
            pageText = intOf(diag?.get("pageText"), -1),
            docText = (diag?.get("docText") as? List<*>)?.map { intOf(it, -1) } ?: emptyList(),
            jsVersion = intOf(diag?.get("ver")),
            domHtml = (diag?.get("domHtml") as? String).orEmpty(),
            urpRows = (root["urpRows"] as? List<*>)?.mapNotNull { item ->
                val o = item as? Map<*, *> ?: return@mapNotNull null
                UrpRow(
                    day = intOf(o["d"]),
                    start = intOf(o["s"]),
                    end = intOf(o["e"]),
                    text = (o["t"] as? String).orEmpty(),
                )
            } ?: emptyList(),
            urpSeen = intOf(diag?.get("urpSeen")),
            urpDbg = (diag?.get("urpDbg") as? String).orEmpty(),
        )
    }.getOrNull()

    private fun intOf(v: Any?, fallback: Int = 0): Int = when (v) {
        is Double -> v.toInt()
        is Int -> v
        else -> fallback
    }

    // ------------------------------------------------------------ 核心

    fun fromGrid(grid: Grid): List<TimetableStore.CourseItem> {
        // 正方 URP「每个星期一个 tbody」的纵排结构：JS 已抽成结构化行，直接解析
        if (grid.urpRows.isNotEmpty()) return fromUrpRows(grid.urpRows)
        if (grid.cells.isEmpty()) return emptyList()

        // 1) 找表头行：含 5 个以上「星期X」的那一行
        val byRow = grid.cells.filter { it.rowSpan == 1 && it.colSpan == 1 }.groupBy { it.row }
        val header = byRow.entries
            .maxByOrNull { (_, cells) -> cells.count { dayOf(it.text) != null } }
            ?.takeIf { (_, cells) -> cells.count { dayOf(it.text) != null } >= 5 }

        // 没有「星期一行」的表头 → 试纵排版（星期占一列，每行一节课），正方打印视图就是这种
        if (header == null) return fromVerticalList(grid)

        val headerRow = header.key
        val dayCols = HashMap<Int, Int>()
        grid.cells.filter { it.row == headerRow }.forEach { cell ->
            dayOf(cell.text)?.let { dayCols[cell.col] = it }
        }

        val dayOfCol: (Int) -> Int? = { col -> dayCols[col] }

        val bodyStart = headerRow + 1

        // 3) 节次列：星期列左边、内容是纯数字的那一列。用它算 start 比数行号稳：
        //    有的系统一行里就写着「1-2」，有的把整段 rowspan 掉。
        val slots = slotMap(grid, dayCols.keys.minOrNull(), bodyStart)

        val out = ArrayList<TimetableStore.CourseItem>()
        grid.cells.forEach { cell ->
            if (cell.row <= headerRow) return@forEach
            val day = dayOfCol(cell.col) ?: return@forEach

            val slot = slots[cell.row]
            val start = slot?.first ?: (cell.row - bodyStart + 1)
            if (start !in 1..MAX_PERIOD) return@forEach
            val span = maxOf(cell.rowSpan, slot?.second ?: 1).coerceIn(1, MAX_PERIOD - start + 1)

            parseCellCourses(cell.text).forEach { (name, place, weeks) ->
                out.add(
                    TimetableStore.CourseItem(
                        day = day,
                        start = start,
                        span = span,
                        name = name,
                        place = place,
                        weeks = weeks,
                    )
                )
            }
        }

        return out
            .distinctBy { "${it.day}-${it.start}-${it.name}-${it.weeks}" }
            .sortedWith(compareBy({ it.day }, { it.start }, { it.name }))
    }

    /** 行号 → (起始节次, 持续节数)，来自「节次」列 */
    private fun slotMap(grid: Grid, firstDayCol: Int?, bodyStart: Int): Map<Int, Pair<Int, Int>> {
        val limit = firstDayCol ?: 2
        val hits = grid.cells
            .filter { it.col < limit && it.row >= bodyStart && SLOT_NUMBER.matches(it.text) }
            .groupBy { it.col }
        val column = hits.maxByOrNull { it.value.size }?.value ?: return emptyMap()
        val map = HashMap<Int, Pair<Int, Int>>()
        column.forEach { cell ->
            val m = SLOT_NUMBER.matchEntire(cell.text) ?: return@forEach
            val a = m.groupValues[1].toIntOrNull() ?: return@forEach
            val b = m.groupValues[2].toIntOrNull() ?: 0
            val span = if (b > a) b - a + 1 else 1
            for (r in cell.row until cell.row + cell.rowSpan) map[r] = a to span
        }
        return map
    }

    /**
     * 纵排版课表：`星期 | 节次 | 课表信息` 三列，星期用 rowspan 盖住自己那几门课。
     *
     * 正方除了 7 列周课表，还有一份这种「列表 / 打印视图」，两处内容一模一样。
     * 周课表没渲染出来（空壳、被隐藏、在跨域 iframe 里）时，它往往是页面上唯一有料的那张，
     * 所以周课表认不出来就落到这里。
     */
    fun fromVerticalList(grid: Grid): List<TimetableStore.CourseItem> {
        if (grid.cells.isEmpty()) return emptyList()

        // 星期列：一列里出现 ≥5 个不同的星期
        val dayCol = grid.cells.groupBy { it.col }
            .mapValues { (_, cells) -> cells.count { dayOf(it.text) != null } }
            .filterValues { it >= 5 }
            .maxByOrNull { it.value }
            ?.key ?: return emptyList()

        val others = grid.cells.filter { it.col != dayCol }
        val slotCells = others.filter { SLOT_RANGE.matches(it.text) }
        val slotCol = slotCells.groupBy { it.col }.maxByOrNull { it.value.size }?.value.orEmpty()
        val courseCells = others.filter { it.text.contains("上课地点") || it.text.contains("周数") }
        if (slotCol.isEmpty() || courseCells.isEmpty()) return emptyList()

        // 行 → (起始节次, 节数)
        val slotOf = HashMap<Int, Pair<Int, Int>>()
        slotCol.forEach { cell ->
            val m = SLOT_RANGE.matchEntire(cell.text) ?: return@forEach
            val a = m.groupValues[1].toIntOrNull() ?: return@forEach
            val b = m.groupValues[2].toIntOrNull() ?: return@forEach
            if (a !in 1..MAX_PERIOD) return@forEach
            val span = if (b > a) b - a + 1 else 1
            for (r in cell.row until cell.row + cell.rowSpan) slotOf[r] = a to span
        }

        val dayCells = grid.cells.filter { it.col == dayCol }.sortedBy { it.row }
        val out = ArrayList<TimetableStore.CourseItem>()
        dayCells.forEachIndexed { i, dayCell ->
            val day = dayOf(dayCell.text) ?: return@forEachIndexed
            // 这一天覆盖到哪一行：下一个星期单元格的上一行（末尾就用自身的 rowspan）
            val endRow = dayCells.getOrNull(i + 1)?.row?.minus(1)
                ?: (dayCell.row + dayCell.rowSpan - 1)
            courseCells.filter { it.row in dayCell.row..endRow }.forEach { cell ->
                val slot = slotOf[cell.row] ?: return@forEach
                val parsed = parseVerticalCell(cell.text) ?: return@forEach
                out.add(
                    TimetableStore.CourseItem(
                        day = day,
                        start = slot.first,
                        span = slot.second.coerceIn(1, MAX_PERIOD - slot.first + 1),
                        name = parsed.first,
                        place = parsed.second,
                        weeks = parsed.third,
                    )
                )
            }
        }
        return out
            .distinctBy { "${it.day}-${it.start}-${it.name}-${it.weeks}" }
            .sortedWith(compareBy({ it.day }, { it.start }, { it.name }))
    }

    /**
     * 正方 URP「每个星期一个 tbody」结构的课程行。
     *
     * 每行已经由 JS 抽成 `day / start / end / text`，text 是 `.timetable_con` 全文，
     * 形如：
     *   `【调】单片机与嵌入式系统★` + `周数：1-15周(单) 校区:本部 上课地点：第二实验楼 仿真实验室-108 教师 ：张康宁(主讲)`
     *
     * 这里复用 [parseVerticalCell] 把 text 拆成 (课程名, 地点, 周次)，再补上星期与节次。
     */
    private fun fromUrpRows(rows: List<UrpRow>): List<TimetableStore.CourseItem> {
        val out = ArrayList<TimetableStore.CourseItem>()
        rows.forEach { row ->
            val span = (row.end - row.start + 1).coerceIn(1, MAX_PERIOD - row.start + 1)
            val parsed = parseVerticalCell(row.text) ?: return@forEach
            out.add(
                TimetableStore.CourseItem(
                    day = row.day,
                    start = row.start,
                    span = span,
                    name = parsed.first,
                    place = parsed.second,
                    weeks = parsed.third,
                )
            )
        }
        return out
            .distinctBy { "${it.day}-${it.start}-${it.name}-${it.weeks}" }
            .sortedWith(compareBy({ it.day }, { it.start }, { it.name }))
    }

    /**
     * 纵排版的课程格：`课程名` + `周数：1-16周 校区:本部 上课地点：思源楼-210-智慧教室 教师 ：张三(主讲)`
     */
    fun parseVerticalCell(raw: String): Triple<String, String, String>? {
        val lines = normalize(raw)
        if (lines.isEmpty()) return null
        val name = cleanName(lines.first())
        if (name.length < 2) return null

        val joined = lines.joinToString(" ")
        val weeks = V_WEEKS.find(joined)?.groupValues?.get(1)?.trim().orEmpty()
        val place = V_PLACE.find(joined)?.groupValues?.get(1)?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { tidy(it) }
            ?: lines.drop(1)
                .firstOrNull {
                    PLACE_HINT.containsMatchIn(it) &&
                        !TEACHER_HINT.containsMatchIn(it) &&
                        !it.contains("周数") && !it.contains("上课地点")
                }
                ?.let { tidy(it) }
                .orEmpty()
        return Triple(name, place, weeks)
    }

    /** 表头单元格 → 星期几。兼容 星期X / 周X / 礼拜X / 单字 / 数字 / 带括号与"上午下午"后缀 */
    private fun dayOf(text: String): Int? {
        val t = text.replace(Regex("""[\s\u00A0]"""), "")
            .replace(Regex("""[（）()【】\[\]：:·.、]"""), "")
            .replace("上午", "").replace("下午", "").replace("中午", "").replace("晚上", "")
            .replace(Regex("""第?[一二三四五六七八九十\d]+节"""), "")
        val bare = t.replace("星期", "").replace("礼拜", "").replace("周", "")
        if (bare.isEmpty() || bare.length > 1) return null
        if (bare == "天") return 7
        WEEKDAYS.forEachIndexed { i, w -> if (bare == w) return i + 1 }
        return WEEKDAY_ALIAS[bare.lowercase()]
    }

    /**
     * 一个单元格里可能有**多门课**：正方把同学期的两门课塞进同一格，用重复的
     * 「课程名 / (x-y节)周次 / 地点 / 教师」段落分隔，所以返回列表而不是单条。
     */
    fun parseCellCourses(raw: String): List<Triple<String, String, String>> {
        val lines = normalize(raw)
        if (lines.isEmpty()) return emptyList()

        // 1) 有 `(x-y节)周次` 行 → 按它切块，每块前一行就是课程名
        val slotIdx = lines.indices.filter { SLOT_WEEK_LINE.matches(lines[it]) }
        if (slotIdx.isNotEmpty()) {
            val out = ArrayList<Triple<String, String, String>>()
            slotIdx.forEachIndexed { i, k ->
                val titleIdx = k - 1
                if (titleIdx < 0) return@forEachIndexed
                val name = cleanName(lines[titleIdx])
                if (name.length < 2) return@forEachIndexed
                val end = if (i + 1 < slotIdx.size) slotIdx[i + 1] - 2 else lines.lastIndex
                val weeks = SLOT_WEEK_LINE.matchEntire(lines[k])?.groupValues?.get(1)?.trim().orEmpty()
                val place = (k + 1..end)
                    .map { lines[it] }
                    .firstOrNull { PLACE_HINT.containsMatchIn(it) && !TEACHER_HINT.containsMatchIn(it) }
                    ?.let { tidy(it) }
                    .orEmpty()
                out.add(Triple(name, place, weeks))
            }
            if (out.isNotEmpty()) return out
        }

        // 2) 没有那种行 → 整格当一门课
        val single = parseCellText(lines.joinToString("\n")) ?: return emptyList()
        return listOf(single)
    }

    /**
     * 单元格文本 → (课程名, 地点, 周次)
     *
     * 常见三种排法：`课程名 / 教师 / 地点 / 周次`、`课程名@地点`、`课程名 地点`
     */
    fun parseCellText(raw: String): Triple<String, String, String>? {
        val text = raw.replace('\u00A0', ' ').replace("\r", "\n").trim()
        if (text.isEmpty() || isNoise(text)) return null

        val weeks = WEEK_PATTERN.find(text)?.value?.trim().orEmpty()
        val withoutWeeks = WEEK_PATTERN.replace(text, " ")

        // `课程@地点` 这种紧凑写法
        if (withoutWeeks.contains('@')) {
            val parts = withoutWeeks.split('@').map { it.trim() }.filter { it.isNotEmpty() }
            if (parts.isNotEmpty()) {
                val name = cleanName(parts[0])
                val place = parts.drop(1).firstOrNull { PLACE_HINT.containsMatchIn(it) }
                    ?: parts.getOrNull(1).orEmpty()
                return Triple(name, tidy(place), weeks)
            }
        }

        val lines = normalize(withoutWeeks)
        if (lines.isEmpty()) return null

        // 全挤在一行（没有 <br>、也没有块级子元素）时，按「地点特征词」切一刀：
        // 「高等数学张三教3楼201」→ 课程名「高等数学张三」+ 地点「教3楼201」
        //
        // 切点要往前挪过建筑名前缀：`移动互联网技术 第一实验楼机房C104` 里特征词
        // `实验` 前面还挂着「第一」，直接按 `实验` 切会把「第一」丢进课程名。
        if (lines.size == 1) {
            val one = lines.first()
            // 先按空格切一刀：`课程名 地点` 是最常见的糊行形态。地点名里常带
            // 「文科 / 综合 / 实训」这类识别不出特征词的前缀，只按特征词切会把前缀留在课程名上
            val sp = one.indexOf(' ')
            if (sp > 1) {
                val head = one.substring(0, sp).trim()
                val tail = one.substring(sp + 1).trim()
                if (head.length >= 2 && PLACE_HINT.containsMatchIn(tail)) {
                    return Triple(cleanName(head), tidy(tail), weeks)
                }
            }
            val hit = PLACE_HINT.findAll(one).firstOrNull { it.range.first > 1 }
            if (hit != null) {
                var cut = hit.range.first
                PLACE_PREFIX.find(one.substring(0, cut))?.let { m ->
                    if (m.range.first > 1) cut = m.range.first
                }
                val head = one.substring(0, cut).trim()
                val tail = one.substring(cut).trim()
                if (head.length >= 2) return Triple(cleanName(head), tidy(tail), weeks)
            }
        }

        val name = cleanName(lines.first())
        if (name.length < 2) return null

        val place = lines.drop(1).firstOrNull {
            PLACE_HINT.containsMatchIn(it) && !TEACHER_HINT.containsMatchIn(it)
        }
            // 挑不出地点时退而求其次：第二个较长的片段（教师名一般 2-3 字）
            ?: lines.drop(1).firstOrNull { it.length >= 5 && !TEACHER_HINT.containsMatchIn(it) }
            ?: ""
        return Triple(name, tidy(place), weeks)
    }

    // ------------------------------------------------------------ 小工具

    /** 拆行、去空、去纯节次/时间的噪声行；一行糊在一起的再按已知标记拆开 */
    private fun normalize(raw: String): List<String> {
        val text = raw.replace('\u00A0', ' ').replace('\r', '\n')
        return text
            .split('\n', '；', ';', '|')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "-" && it != "/" && !isNoise(it) }
            .flatMap { expandInline(it) }
    }

    /**
     * 一格糊成一行时按标记拆开，例如
     * `移动互联网技术〇(1-2节)1-16周本部 第一实验楼机房C104杨沫(主讲)`
     * → `移动互联网技术〇` / `(1-2节)1-16周` / `本部 第一实验楼机房C104` / `杨沫(主讲)`
     */
    private fun expandInline(line: String): List<String> {
        if (line.length < 10) return listOf(line)
        val marked = line.contains('节') || line.contains("周数") ||
            line.contains("上课地点") || line.contains("校区")
        if (!marked) return listOf(line)
        val parts = line.split(INLINE_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
        return if (parts.size > 1) parts else listOf(line)
    }

    /** 纯时间、纯节次、「上午」这种格子不是课 */
    private fun isNoise(s: String): Boolean {
        if (Regex("""^\d{1,2}[:：]\d{2}([-~]\d{1,2}[:：]\d{2})?$""").matches(s)) return true
        if (SLOT_NUMBER.matches(s)) return true
        if (Regex("""^(上午|下午|晚上|中午|早自习|晚自习)$""").matches(s)) return true
        return false
    }

    /** 去掉开头的【调】和尾部的 ★☆〇 之类标记 */
    private fun cleanName(s: String): String =
        s.replace(Regex("""^[【\[]\s*调\s*[】\]]"""), "")
            .replace(NAME_MARKS, "")
            .trim()

    private fun tidy(s: String): String = s.replace(Regex("""\s{2,}"""), " ").trim()

    // ------------------------------------------------------------ 迷你 JSON

    /**
     * 只认这条链路用得到的类型：对象 / 数组 / 字符串 / 数字 / true / false / null。
     * 数字统一收成 Double，取用时再转 Int。
     */
    private class MiniJson(private val src: String) {

        private var pos = 0

        val root: Any? = run {
            skipWs()
            val v = readValue()
            skipWs()
            require(pos == src.length) { "trailing chars at $pos" }
            v
        }

        private fun readValue(): Any? {
            skipWs()
            if (pos >= src.length) error("unexpected end")
            return when (val c = src[pos]) {
                '{' -> readObject()
                '[' -> readArray()
                '"' -> readString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                else -> if (c == '-' || c.isDigit()) readNumber() else error("bad char $c at $pos")
            }
        }

        private fun readObject(): Map<String, Any?> {
            pos++
            val map = LinkedHashMap<String, Any?>()
            skipWs()
            if (peek() == '}') { pos++; return map }
            while (true) {
                skipWs()
                val key = readString()
                skipWs()
                if (peek() != ':') error("expected : at $pos")
                pos++
                map[key] = readValue()
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> error("expected , or } at $pos")
                }
            }
        }

        private fun readArray(): List<Any?> {
            pos++
            val list = ArrayList<Any?>()
            skipWs()
            if (peek() == ']') { pos++; return list }
            while (true) {
                list.add(readValue())
                skipWs()
                when (peek()) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> error("expected , or ] at $pos")
                }
            }
        }

        private fun readString(): String {
            if (peek() != '"') error("expected quote at $pos")
            pos++
            val sb = StringBuilder()
            while (true) {
                if (pos >= src.length) error("unterminated string")
                when (val c = src[pos++]) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> error("bad escape at $pos")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun readNumber(): Double {
            val start = pos
            if (peek() == '-') pos++
            while (pos < src.length) {
                val c = src[pos]
                if (c.isDigit() || c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') pos++ else break
            }
            return src.substring(start, pos).toDouble()
        }

        private fun expect(word: String) {
            if (!src.startsWith(word, pos)) error("expected $word at $pos")
            pos += word.length
        }

        private fun peek(): Char = if (pos < src.length) src[pos] else '\u0000'

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }
    }
}
