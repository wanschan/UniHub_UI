package com.example.applicationoneapp.ui

import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/** 学习资料：按课程分类的资料清单，点开走内置浏览器 */
class MaterialsActivity : BasePageActivity() {

    private data class Material(
        val title: String,
        val course: String,
        val type: String,
        val size: String,
        val downloads: Int,
    )

    private val categories = listOf("全部", "计组", "网安", "Web", "英语", "高数")

    private val materials = listOf(
        Material("计算机组成原理 期末复习提纲（2026 秋）", "计组", "PDF", "3.2 MB", 1284),
        Material("计组 实验四：单周期 CPU 验收要点", "计组", "PDF", "860 KB", 642),
        Material("计组 历年真题 2019–2025 合集", "计组", "ZIP", "18.6 MB", 2210),
        Material("网络安全 渗透测试实验指导书", "网安", "PDF", "5.4 MB", 908),
        Material("网安 期中复习 · 密码学部分思维导图", "网安", "PNG", "1.1 MB", 377),
        Material("Web 程序设计 课程设计模板（含登录示例）", "Web", "ZIP", "2.7 MB", 1520),
        Material("Web 前端常用组件速查表", "Web", "PDF", "740 KB", 486),
        Material("综合英语 IV 单元词汇与作文模板", "英语", "DOCX", "1.9 MB", 1024),
        Material("四六级高频词 1200（带例句）", "英语", "PDF", "2.2 MB", 3105),
        Material("概率论与数理统计 公式手册", "高数", "PDF", "1.4 MB", 1663),
        Material("线性代数 期末冲刺 30 题", "高数", "PDF", "980 KB", 780),
    )

    private lateinit var listBox: LinearLayout
    private lateinit var countLabel: TextView
    private val pills = mutableListOf<Pair<AppCompatTextView, String>>()

    override fun pageTitle() = "学习资料"

    override fun pageSubtitle() = "计算机科学与技术 · 同学共享"

    override fun buildContent(container: LinearLayout) {
        container.addView(buildCategoryRow(), LinearLayout.LayoutParams(MP, WC))

        countLabel = TextView(this).apply {
            text = ""
            mono(10.5f, Pal.ink3(this@MaterialsActivity))
            setPadding(0, sdpI(14f), 0, sdpI(10f))
        }
        container.addView(countLabel)

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(listBox, LinearLayout.LayoutParams(MP, WC))

        container.addView(buildFooter(), LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(18f) })

        select("全部")
    }

    private fun buildCategoryRow(): android.widget.HorizontalScrollView {
        val scroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = android.widget.HorizontalScrollView.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scroll.addView(row, LinearLayout.LayoutParams(WC, WC))

        categories.forEach { label ->
            val pill = AppCompatTextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(sdpI(15f), sdpI(8f), sdpI(15f), sdpI(8f))
                isClickable = true
                pressFeedback(0.96f)
                setOnClickListener { select(label) }
            }
            row.addView(pill, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = sdpI(8f) })
            pills.add(pill to label)
        }
        return scroll
    }

    private fun select(category: String) {
        pills.forEach { (pill, label) ->
            val on = label == category
            pill.setTextColor(if (on) Pal.onInk(this) else Pal.ink2(this))
            pill.typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
            pill.background = if (on) {
                Ui.rounded(this, Pal.ink(this), 999f)
            } else {
                Ui.rounded(this, androidx.core.content.ContextCompat.getColor(this, R.color.seg_track), 999f)
            }
        }

        val data = if (category == "全部") materials else materials.filter { it.course == category }
        countLabel.text = "共 ${data.size} 份资料 · 按热度排序"

        listBox.removeAllViews()
        data.forEach { item ->
            listBox.addView(materialCard(item), LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = sdpI(10f) })
        }
    }

    private fun materialCard(item: Material): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(14f), sdpI(14f), sdpI(14f), sdpI(14f))
            background = if (dark) {
                Ui.rounded(this@MaterialsActivity, Ui.color(this@MaterialsActivity, R.color.card), 16f, 1f, Ui.color(this@MaterialsActivity, R.color.hairline_2))
            } else {
                Ui.rounded(this@MaterialsActivity, android.graphics.Color.WHITE, 16f)
            }
            elevation = if (dark) 0f else Ui.dpF(this@MaterialsActivity, 2f)
            isClickable = true
            setOnClickListener {
                toast("${item.title} · ${item.size}，已加入下载队列")
            }
            pressFeedback(0.98f)

            addView(typeBadge(item.type), LinearLayout.LayoutParams(sdpI(44f), sdpI(44f)))

            addView(LinearLayout(this@MaterialsActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(sdpI(12f), 0, 0, 0)
                addView(TextView(this@MaterialsActivity).apply {
                    text = item.title
                    textSize = 14f
                    setTextColor(Pal.ink(this@MaterialsActivity))
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setLineSpacing(0f, 1.35f)
                })
                addView(TextView(this@MaterialsActivity).apply {
                    text = "${item.course} · ${item.type} · ${item.size} · ${item.downloads} 次下载"
                    mono(10f, Pal.ink3(this@MaterialsActivity))
                    setPadding(0, sdpI(6f), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, WC, 1f))
        }

    private fun typeBadge(type: String): LinearLayout {
        val (bg, fg) = when (type) {
            "PDF" -> R.color.tint_clay_bg to R.color.tint_clay_fg
            "ZIP" -> R.color.tint_sand_bg to R.color.tint_sand_fg
            "DOCX" -> R.color.tint_blue_bg to R.color.tint_blue_fg
            "PNG" -> R.color.tint_sage_bg to R.color.tint_sage_fg
            else -> R.color.tint_purple_bg to R.color.tint_purple_fg
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = Ui.rounded(this@MaterialsActivity, Ui.color(this@MaterialsActivity, bg), 11f)
            addView(TextView(this@MaterialsActivity).apply {
                text = type
                mono(9.5f, Ui.color(this@MaterialsActivity, fg), bold = true)
                gravity = Gravity.CENTER
            })
        }
    }

    private fun buildFooter(): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(16f), sdpI(14f), sdpI(16f), sdpI(14f))
            background = Ui.rounded(this@MaterialsActivity, if (dark) Ui.color(this@MaterialsActivity, R.color.card) else Ui.color(this@MaterialsActivity, R.color.card), 16f)
            isClickable = true
            setOnClickListener {
                startActivity(Intent(this@MaterialsActivity, BrowserActivity::class.java))
                overridePendingTransition(R.anim.route_in, R.anim.route_out)
            }
            pressFeedback(0.98f)

            addView(LinearLayout(this@MaterialsActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@MaterialsActivity).apply {
                    text = "上传 / 找更多资料"
                    textSize = 14f
                    setTextColor(Pal.ink(this@MaterialsActivity))
                })
                addView(TextView(this@MaterialsActivity).apply {
                    text = "在浏览器里打开校园网盘或课程站点"
                    mono(10.5f, Pal.ink3(this@MaterialsActivity))
                    setPadding(0, sdpI(4f), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, WC, 1f))

            addView(TextView(this@MaterialsActivity).apply {
                text = "打开浏览器 →"
                textSize = 13f
                setTextColor(Pal.ink(this@MaterialsActivity))
            })
        }
}

private const val MP = -1
private const val WC = -2
