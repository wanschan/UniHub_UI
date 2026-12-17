package com.example.applicationoneapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 作业解析器单测：时间格式与「整块 JSON → 条目」两段。
 *
 * 时间解析是这套链路里最容易出错的一环（学习通各版本的时间写法不一样），
 * 所以固定一个 now 来断言，不依赖运行当天的日期。
 */
class HomeworkParserTest {

    /** 2026-12-14 17:00 本地时间，周一到周日都不影响断言 */
    private val now: Long = Calendar.getInstance().apply {
        clear()
        set(2026, 11, 14, 17, 0, 0)
    }.timeInMillis

    private fun ymdh(hour: Int, minute: Int, day: Int = 20, month: Int = 11): Long =
        Calendar.getInstance().apply {
            clear()
            set(2026, month, day, hour, minute, 0)
        }.timeInMillis

    @Test
    fun `完整日期时间`() {
        assertEquals(ymdh(23, 59), HomeworkParser.parseDue("截止时间：2026-12-20 23:59", now))
    }

    @Test
    fun `斜杠与中文日期`() {
        assertEquals(ymdh(23, 59), HomeworkParser.parseDue("2026/12/20", now))
        assertEquals(ymdh(9, 0), HomeworkParser.parseDue("2026年12月20日 09:00", now))    }

    @Test
    fun `无年份按最近将来补`() {
        assertEquals(ymdh(23, 59), HomeworkParser.parseDue("12-20 23:59", now))
    }

    @Test
    fun `剩余天数换时间戳`() {
        val due = HomeworkParser.parseDue("剩余2天3小时", now)
        assertEquals(now + 2 * 86_400_000L + 3 * 3_600_000L, due)
    }

    @Test
    fun `还有几小时`() {
        assertEquals(now + 5 * 3_600_000L, HomeworkParser.parseDue("还有5小时截止", now))
    }

    @Test
    fun `明天九点`() {
        val due = HomeworkParser.parseDue("明天 09:00", now)
        val cal = Calendar.getInstance().apply { timeInMillis = due }
        assertEquals(15, cal.get(Calendar.DAY_OF_MONTH))
        assertEquals(9, cal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `认不出给零`() {
        assertEquals(0L, HomeworkParser.parseDue("已截止", now))
        assertEquals(0L, HomeworkParser.parseDue("", now))
    }

    @Test
    fun `整页 JSON 解析`() {
        val raw = """
{"items":[
  {"title":"第三章 习题","course":"概率论与数理统计A","time":"2026-12-20 23:59","status":"未交","href":"https://mooc1.chaoxing.com/mooc-ans/work/doWork?id=1"},
  {"title":"第三章 习题","course":"概率论与数理统计A","time":"2026-12-20 23:59","status":"未交","href":"https://mooc1.chaoxing.com/mooc-ans/work/doWork?id=1"},
  {"title":"实验报告二","course":"大学物理","time":"剩余3天","status":"已完成","href":"https://mooc1.chaoxing.com/mooc-ans/work/doWork?id=2"}
],"diag":{"blocks":9,"items":3,"url":"https://mooc1.chaoxing.com/mooc-ans/work/list"},"pageText":"作业列表"}
        """.trimIndent()

        val report = HomeworkParser.inspect(raw, now)
        assertEquals(9, report.blocks)
        // 同标题同链接去重
        assertEquals(2, report.kept)

        val first = report.items.first { it.title == "第三章 习题" }
        assertEquals("第三章 习题", first.title)
        assertEquals("概率论与数理统计A", first.course)
        assertEquals(ymdh(23, 59), first.dueAt)
        assertEquals(HomeworkStore.STATUS_TODO, first.status)
        assertTrue(first.url.endsWith("id=1"))

        val done = report.items.first { it.title == "实验报告二" }
        assertEquals(HomeworkStore.STATUS_DONE, done.status)
        assertEquals(now + 3 * 86_400_000L, done.dueAt)
    }

    @Test
    fun `课程外壳页返回 frame 与作业入口`() {
        val raw = """
{"items":[],"error":"noitems","frames":[
  "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse?courseid=1&clazzid=2",
  "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/worklist?courseid=1&clazzid=2"
],"navWork":["https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/worklist?courseid=1&clazzid=2"],
"diag":{"ver":2,"blocks":12,"items":0,"docs":1,"frames":2,"pageLen":56,"url":"https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/stu"},
"pageText":"计算机网络原理 任务 章节 讨论 作业 考试"}
        """.trimIndent()

        val report = HomeworkParser.inspect(raw, now)
        assertEquals(12, report.blocks)
        assertEquals("noitems", report.error)
        assertTrue(report.items.isEmpty())
        assertEquals(2, report.frames.size)
        assertEquals(1, report.navWorkUrls.size)
        assertTrue(report.navWorkUrls.first().contains("worklist"))
        // 诊断正文要把 frame 与作业入口摊开，抓不到时能直接复制回来定位
        assertTrue(report.detail.contains("内嵌 frame（2 个）"))
        assertTrue(report.detail.contains("作业入口链接（1 个）"))
        assertTrue(report.detail.contains("worklist"))
    }

    @Test
    fun `课程卡片与状态文案不会被当成作业`() {
        val raw = """
{"items":[
  {"title":"课程已结束","course":"","time":"01-01 23:59","status":"","href":""},
  {"title":"作业","course":"计算机网络原理","time":"","status":"未交","href":""},
  {"title":"已截止","course":"","time":"","status":"未交","href":""},
  {"title":"课后作业第五章运输层","course":"","time":"","status":"已完成","href":"https://mooc2-ans.chaoxing.com/mooc-ans/work/doWork?workId=9001"}
],"diag":{"ver":3,"blocks":4,"items":0},"pageUrl":"https://mooc2-ans.chaoxing.com/mooc-ans/work/list"}
        """.trimIndent()

        val report = HomeworkParser.inspect(raw, now)
        assertEquals(1, report.kept)
        assertEquals("课后作业第五章运输层", report.items.first().title)
        assertTrue(report.items.first().url.endsWith("workId=9001"))
    }

    @Test
    fun `外壳页带上 workTab 与我的课程卡片数`() {
        val shell = """
{"items":[],"error":"noitems","diag":{"ver":3,"blocks":10,"items":0,"courseCards":0},
"pageUrl":"https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/stu?courseid=1&clazzid=2",
"workTab":1,"courseCards":0,"frames":[],"navWork":[]}
        """.trimIndent()
        val a = HomeworkParser.inspect(shell, now)
        assertTrue(a.hasWorkTab)
        assertEquals(0, a.courseCards)

        val courses = """
{"items":[],"error":"noitems","diag":{"ver":3,"blocks":0,"items":0,"courseCards":3},
"pageUrl":"https://mooc1.chaoxing.com/visit/interaction","workTab":0,"courseCards":3,"frames":[],"navWork":[]}
        """.trimIndent()
        val b = HomeworkParser.inspect(courses, now)
        assertEquals(3, b.courseCards)
        assertTrue(!b.hasWorkTab)
    }
}
