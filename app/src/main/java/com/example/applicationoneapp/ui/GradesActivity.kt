package com.example.applicationoneapp.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatTextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.GradeStore
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import java.util.Locale

/**
 * 成绩单：绩点总览 + 按学年学期筛选的明细。
 *
 * 数据来自 [GradeStore]（内置浏览器从教务系统导入），没有写死示例。
 * 空态引导去导入；导入返回后通过 [onResume] 与 Activity Result 双保险刷新。
 */
class GradesActivity : BasePageActivity() {

    private data class Term(val key: String, val label: String)

    private var allGrades: List<GradeStore.GradeItem> = emptyList()
    private var terms: List<Term> = emptyList()
    private var selected: String = ALL

    private lateinit var listBox: LinearLayout
    private lateinit var termBox: LinearLayout
    private lateinit var summaryValue: TextView
    private lateinit var creditValue: TextView
    private lateinit var countValue: TextView
    private lateinit var sourceText: TextView
    private val pills = mutableListOf<Pair<AppCompatTextView, String>>()

    /** 导入浏览器返回后刷新；用 launcher 而非 onResume 是为了拿到确定信号 */
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { reload() }

    override fun pageTitle() = "成绩单"

    override fun pageSubtitle(): String {
        val at = GradeStore.updatedAt(this)
        return if (at <= 0L) "从教务系统导入 · 本地保存" else GradeStore.summary(this)
    }

    override fun buildContent(container: LinearLayout) {
        container.addView(buildSummary(), LinearLayout.LayoutParams(MP, WC))
        container.addView(buildImportBar(), LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("学期", top = 20f))
        termBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(termBox, LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("明细", top = 18f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(listBox, LinearLayout.LayoutParams(MP, WC))

        reload()
    }

    override fun onResume() {
        super.onResume()
        if (::listBox.isInitialized) reload()
    }

    private fun reload() {
        allGrades = GradeStore.load(this)
        if (allGrades.isEmpty()) {
            terms = emptyList()
            selected = ALL
        } else {
            terms = buildTerms(allGrades)
            val stillThere = terms.any { it.key == selected }
            if (!stillThere) selected = terms.firstOrNull()?.key ?: ALL
        }
        sourceText.text = if (allGrades.isEmpty()) "尚未导入" else GradeStore.summary(this)
        buildTermPills()
        applySelection()
    }

    /** 学年+学期去重，最近在前；再补一个「全部」 */
    private fun buildTerms(data: List<GradeStore.GradeItem>): List<Term> {
        val pairs = data.asSequence()
            .map { it.year.trim() to it.term.trim() }
            .filter { it.first.isNotEmpty() || it.second.isNotEmpty() }
            .distinct()
            .sortedWith(compareByDescending<Pair<String, String>> { it.first }.thenByDescending { it.second })
            .toList()
        val built = pairs.map { (year, term) ->
            val label = when {
                year.isBlank() -> termLabel(term)
                term.isBlank() -> year
                else -> "$year · ${termLabel(term)}"
            }
            Term("$year|$term", label)
        }
        return built + Term(ALL, "全部")
    }

    private fun termLabel(term: String): String = when (term) {
        "1" -> "第一学期"
        "2" -> "第二学期"
        "3" -> "第三学期"
        else -> if (term.isBlank()) "未知学期" else "第 $term 学期"
    }

    // ------------------------------------------------------------ 总览卡

    private fun buildSummary(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(18f), sdpI(20f), sdpI(18f))
            background = Ui.rounded(this@GradesActivity, 0xFF15171C.toInt(), 20f)
        }

        card.addView(TextView(this).apply {
            text = "WEIGHTED GPA"
            mono(10f, 0x99FFFFFF.toInt())
            letterSpacing = 0.14f
        })

        summaryValue = TextView(this).apply {
            text = "—"
            textSize = 44f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
            setPadding(0, sdpI(8f), 0, 0)
        }
        card.addView(summaryValue)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, sdpI(16f), 0, 0)
        }
        card.addView(row, LinearLayout.LayoutParams(MP, WC))

        val statColor = 0x99FFFFFF.toInt()
        val valueColor = 0xFFFFFFFF.toInt()

        statCell("已修学分", statColor, valueColor).let {
            creditValue = it.second
            row.addView(it.first, LinearLayout.LayoutParams(0, WC, 1f))
        }
        statCell("课程门数", statColor, valueColor).let {
            countValue = it.second
            row.addView(it.first, LinearLayout.LayoutParams(0, WC, 1f))
        }
        return card
    }

    private fun statCell(
        label: String, labelColor: Int, valueColor: Int
    ): Pair<LinearLayout, TextView> {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(this).apply {
            text = label
            mono(10.5f, labelColor)
            letterSpacing = 0.1f
        })
        val value = TextView(this).apply {
            text = "—"
            textSize = 19f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(valueColor)
            setPadding(0, sdpI(5f), 0, 0)
        }
        box.addView(value)
        return box to value
    }

    // ------------------------------------------------------------ 导入条

    private fun buildImportBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(2f), sdpI(14f), sdpI(2f), sdpI(2f))
        }

        sourceText = TextView(this).apply {
            text = "尚未导入"
            mono(11f, Pal.ink3(this@GradesActivity))
        }
        bar.addView(sourceText, LinearLayout.LayoutParams(0, WC, 1f))

        bar.addView(TextView(this).apply {
            text = "从教务系统导入"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@GradesActivity))
            background = Ui.rounded(this@GradesActivity, Pal.ink(this@GradesActivity), 10f)
            setPadding(sdpI(14f), sdpI(9f), sdpI(14f), sdpI(9f))
            isClickable = true
            pressFeedback(0.95f)
            setOnClickListener { openImport() }
        }, LinearLayout.LayoutParams(WC, WC))
        return bar
    }

    private fun openImport() {
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra(BrowserActivity.EXTRA_MODE, BrowserActivity.MODE_GRADE)
        }
        importLauncher.launch(intent)
    }

    // ------------------------------------------------------------ 学期切换

    private fun buildTermPills() {
        termBox.removeAllViews()
        pills.clear()
        if (terms.isEmpty()) {
            termBox.addView(TextView(this).apply {
                text = "导入后这里可以按学年学期查看"
                mono(12f, Pal.ink4(this@GradesActivity))
                setPadding(0, sdpI(8f), 0, sdpI(2f))
            })
            return
        }
        val seg = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(this@GradesActivity, Ui.color(this@GradesActivity, R.color.seg_track), 13f)
            setPadding(sdpI(4f), sdpI(4f), sdpI(4f), sdpI(4f))
        }
        // 超过 3 个学期时换行，避免挤成一团
        val chunks = terms.chunked(3)
        chunks.forEach { chunk ->
            val line = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            chunk.forEach { t ->
                val pill = AppCompatTextView(this).apply {
                    text = t.label
                    textSize = 12.5f
                    gravity = Gravity.CENTER
                    setPadding(sdpI(6f), sdpI(8f), sdpI(6f), sdpI(8f))
                    isClickable = true
                    pressFeedback(0.96f)
                    setOnClickListener { select(t.key) }
                }
                line.addView(pill, LinearLayout.LayoutParams(0, WC, 1f))
                pills.add(pill to t.key)
            }
            seg.addView(line, LinearLayout.LayoutParams(MP, WC))
        }
        termBox.addView(seg, LinearLayout.LayoutParams(MP, WC))
    }

    private fun select(key: String) {
        selected = key
        applySelection()
    }

    private fun applySelection() {
        pills.forEach { (pill, key) ->
            val on = key == selected
            pill.setTextColor(if (on) Pal.onInk(this) else Pal.ink2(this))
            pill.typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
            pill.background = if (on) Ui.rounded(this, Pal.ink(this), 10f) else null
        }
        val data = visible()
        updateSummary(data)
        fillList(data)
    }

    private fun visible(): List<GradeStore.GradeItem> {
        if (selected == ALL) return allGrades
        val (year, term) = selected.split("|", limit = 2).let {
            it[0] to it.getOrNull(1).orEmpty()
        }
        return allGrades.filter { it.year.trim() == year && it.term.trim() == term }
    }

    /** 优先用教务系统给的绩点（point），没有才用分数换算 */
    private fun pointOf(g: GradeStore.GradeItem): Double =
        if (g.point >= 0) g.point else gpaOf(g.scoreNumber)

    private fun updateSummary(data: List<GradeStore.GradeItem>) {
        if (data.isEmpty()) {
            summaryValue.text = "—"
            creditValue.text = "—"
            countValue.text = "—"
            return
        }
        var points = 0.0
        var credits = 0.0
        data.forEach {
            val c = if (it.credit > 0) it.credit else 0.0
            points += pointOf(it) * c
            credits += c
        }
        val gpa = if (credits > 0) points / credits else data.map { pointOf(it) }.average()
        summaryValue.text = String.format(Locale.US, "%.2f", gpa)
        creditValue.text = String.format(Locale.US, "%.1f", credits)
        countValue.text = data.size.toString()
    }

    /** 教务系统没给绩点时的 4.0 制兜底换算 */
    private fun gpaOf(score: Double): Double = when {
        score >= 90 -> 4.0
        score >= 85 -> 3.7
        score >= 82 -> 3.3
        score >= 78 -> 3.0
        score >= 75 -> 2.7
        score >= 72 -> 2.3
        score >= 68 -> 2.0
        score >= 64 -> 1.5
        score >= 60 -> 1.0
        else -> 0.0
    }

    private fun fillList(data: List<GradeStore.GradeItem>) {
        listBox.removeAllViews()
        if (data.isEmpty()) {
            listBox.addView(buildEmptyState(), LinearLayout.LayoutParams(MP, WC))
            return
        }

        val box = card().apply { setPadding(sdpI(16f), sdpI(4f), sdpI(16f), sdpI(4f)) }
        data.forEachIndexed { index, grade ->
            if (index > 0) box.addView(hairline())
            box.addView(gradeRow(grade), LinearLayout.LayoutParams(MP, WC))
        }
        listBox.addView(box, LinearLayout.LayoutParams(MP, WC))
    }

    private fun buildEmptyState(): View {
        val box = card().apply {
            setPadding(sdpI(20f), sdpI(26f), sdpI(20f), sdpI(26f))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        box.addView(TextView(this).apply {
            text = "还没有成绩"
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@GradesActivity))
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = "登录教务系统，打开成绩查询页点查询，\n再回到这里点「导入」。数据只存在本机。"
            textSize = 12.5f
            setTextColor(Pal.ink3(this@GradesActivity))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.5f)
            setPadding(0, sdpI(10f), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = "去教务系统导入"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@GradesActivity))
            background = Ui.rounded(this@GradesActivity, Pal.accent(this@GradesActivity), 12f)
            setPadding(sdpI(20f), sdpI(11f), sdpI(20f), sdpI(11f))
            isClickable = true
            pressFeedback(0.97f)
            setOnClickListener { openImport() }
        }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(18f) })
        return box
    }

    private fun gradeRow(grade: GradeStore.GradeItem): View {
        val scoreColor = when {
            grade.isFail -> 0xFFD64545.toInt()
            grade.scoreNumber >= 90 -> Pal.accent(this)
            else -> Pal.ink(this)
        }
        val point = pointOf(grade)
        val detail = buildString {
            if (grade.nature.isNotBlank()) append(grade.nature)
            if (grade.credit > 0) {
                if (isNotEmpty()) append(" · ")
                append(String.format(Locale.US, "%.1f", grade.credit)).append(" 学分")
            }
            if (grade.examType.isNotBlank() && grade.examType != "正常考试") {
                if (isNotEmpty()) append(" · ")
                append(grade.examType)
            }
            if (grade.remark.isNotBlank()) {
                if (isNotEmpty()) append(" · ")
                append(grade.remark)
            }
        }

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(13f), 0, sdpI(13f))
            isClickable = true
            setOnClickListener {
                val extra = listOfNotNull(
                    grade.code.takeIf { it.isNotBlank() }?.let { "代码 $it" },
                    grade.teacher.takeIf { it.isNotBlank() }?.let { "教师 $it" },
                ).joinToString(" · ")
                toast(if (extra.isBlank()) grade.name else "${grade.name} · $extra")
            }
            pressFeedback(0.985f)

            addView(LinearLayout(this@GradesActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@GradesActivity).apply {
                    text = grade.name
                    textSize = 14.5f
                    setTextColor(Pal.ink(this@GradesActivity))
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                })
                if (detail.isNotBlank()) {
                    addView(TextView(this@GradesActivity).apply {
                        text = detail
                        mono(10.5f, Pal.ink3(this@GradesActivity))
                        setPadding(0, sdpI(4f), 0, 0)
                    })
                }
            }, LinearLayout.LayoutParams(0, WC, 1f))

            addView(TextView(this@GradesActivity).apply {
                text = grade.score
                mono(19f, scoreColor, bold = true)
                gravity = Gravity.CENTER_VERTICAL
            })

            addView(TextView(this@GradesActivity).apply {
                text = String.format(Locale.US, "%.1f", point)
                mono(10.5f, Pal.ink4(this@GradesActivity))
                gravity = Gravity.END
                setPadding(sdpI(10f), 0, 0, 0)
            }, LinearLayout.LayoutParams(sdpI(34f), WC))
        }
    }
}

private const val MP = -1
private const val WC = -2
private const val ALL = "__all__"
