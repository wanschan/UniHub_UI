package com.example.applicationoneapp.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.HomeworkStore
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * 学习通作业：把作业清单抓到本机，只做「截止提醒」。
 *
 * 一条数据只有课程 / 标题 / 截止时间 / 状态 / 作业链接，不缓存题目也不上传答案；
 * 点卡片直接开 [BrowserActivity] 打开学习通那条作业的原页面，作答仍在那里完成。
 *
 * 入口有两个：
 *  1. 插件库获取「学习通作业」→ 首页工具卡 → [WebPluginActivity] 白名单调起本页；
 *  2. 首页总览「最近的作业」大字点进来。
 */
class HomeworkActivity : BasePageActivity() {

    private var items: List<HomeworkStore.Homework> = emptyList()

    private lateinit var todoValue: TextView
    private lateinit var doneValue: TextView
    private lateinit var lateValue: TextView
    private lateinit var sourceText: TextView
    private lateinit var listBox: LinearLayout

    private val ticker = object : Runnable {
        override fun run() {
            if (!isFinishing && ::listBox.isInitialized) {
                fillList()
                listBox.postDelayed(this, 30_000L)
            }
        }
    }

    /** 导入浏览器返回后刷新；用 launcher 而不是 onResume，是为了拿到确定的返回信号 */
    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { reload() }

    override fun pageTitle() = "学习通作业"

    override fun pageSubtitle() = "只做截止提醒 · 作答跳回学习通"

    override fun buildContent(container: LinearLayout) {
        container.addView(buildSummary(), LinearLayout.LayoutParams(MP, WC))
        container.addView(buildImportBar(), LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("作业清单", top = 22f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(listBox, LinearLayout.LayoutParams(MP, WC))

        container.addView(TextView(this).apply {
            text = "点一条作业会在本机浏览器里打开学习通原页面，答题、提交都在学习通完成；" +
                "这里只存课程名、标题、截止时间和链接，数据只在本机。"
            textSize = 11f
            setTextColor(Pal.ink4(this@HomeworkActivity))
            setLineSpacing(0f, 1.55f)
            setPadding(0, sdpI(18f), 0, 0)
        }, LinearLayout.LayoutParams(MP, WC))

        reload()
    }

    override fun onResume() {
        super.onResume()
        if (::listBox.isInitialized) reload()
    }

    override fun onStart() {
        super.onStart()
        if (::listBox.isInitialized) {
            listBox.removeCallbacks(ticker)
            listBox.postDelayed(ticker, 30_000L)
        }
    }

    override fun onStop() {
        if (::listBox.isInitialized) listBox.removeCallbacks(ticker)
        super.onStop()
    }

    private fun reload() {
        items = HomeworkStore.load(this)
        updateSummary()
        sourceText.text = HomeworkStore.importedText(this)
        fillList()
    }

    // ------------------------------------------------------------ 总览卡

    private fun buildSummary(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(18f), sdpI(20f), sdpI(18f))
            background = Ui.rounded(this@HomeworkActivity, 0xFF15171C.toInt(), 20f)
        }

        card.addView(TextView(this).apply {
            text = "HOMEWORK · 学习通"
            mono(10f, 0x99FFFFFF.toInt())
            letterSpacing = 0.14f
        })

        todoValue = TextView(this).apply {
            text = "—"
            textSize = 44f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
            setPadding(0, sdpI(6f), 0, 0)
        }
        card.addView(todoValue)

        card.addView(TextView(this).apply {
            text = "条待交作业"
            textSize = 11.5f
            setTextColor(0x99FFFFFF.toInt())
            setPadding(0, sdpI(4f), 0, 0)
        })

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, sdpI(16f), 0, 0)
        }
        card.addView(row, LinearLayout.LayoutParams(MP, WC))

        statCell("已交", 0x99FFFFFF.toInt()).let {
            doneValue = it.second
            row.addView(it.first, LinearLayout.LayoutParams(0, WC, 1f))
        }
        statCell("已截止未交", 0x99FFFFFF.toInt()).let {
            lateValue = it.second
            row.addView(it.first, LinearLayout.LayoutParams(0, WC, 1f))
        }
        statCell("本周到期", 0x99FFFFFF.toInt()).let {
            row.addView(it.first, LinearLayout.LayoutParams(0, WC, 1f))
            weekValue = it.second
        }
        return card
    }

    private lateinit var weekValue: TextView

    private fun statCell(label: String, labelColor: Int): Pair<LinearLayout, TextView> {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(TextView(this).apply {
            mono(10f, labelColor)
            text = label
            letterSpacing = 0.08f
        })
        val value = TextView(this).apply {
            text = "—"
            textSize = 18f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, sdpI(5f), 0, 0)
        }
        box.addView(value)
        return box to value
    }

    private fun updateSummary() {
        if (!::todoValue.isInitialized) return
        val now = System.currentTimeMillis()
        val todo = items.filter { !it.isDone && (it.dueAt == 0L || it.dueAt > now) }
        val done = items.filter { it.isDone }
        val late = items.filter { it.isOverdue(now) }
        val week = items.filter {
            !it.isDone && it.dueAt > now && it.dueAt - now <= 7L * 86_400_000L
        }
        todoValue.text = todo.size.toString()
        doneValue.text = done.size.toString()
        lateValue.text = late.size.toString()
        if (::weekValue.isInitialized) weekValue.text = week.size.toString()
    }

    // ------------------------------------------------------------ 导入条

    private fun buildImportBar(): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(2f), sdpI(14f), sdpI(2f), sdpI(2f))
        }

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        column.addView(bar, LinearLayout.LayoutParams(MP, WC))

        sourceText = TextView(this).apply {
            text = "尚未导入"
            mono(11f, Pal.ink3(this@HomeworkActivity))
        }
        bar.addView(sourceText, LinearLayout.LayoutParams(0, WC, 1f))

        bar.addView(TextView(this).apply {
            text = "从学习通导入"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@HomeworkActivity))
            background = Ui.rounded(this@HomeworkActivity, Pal.ink(this@HomeworkActivity), 10f)
            setPadding(sdpI(14f), sdpI(9f), sdpI(14f), sdpI(9f))
            isClickable = true
            pressFeedback(0.95f)
            setOnClickListener { openImport() }
        }, LinearLayout.LayoutParams(WC, WC))

        // 全部学科：自动遍历「我的课程」逐门进作业列表，合并进本机清单
        column.addView(TextView(this).apply {
            text = "导入全部学科作业 →"
            textSize = 12.5f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@HomeworkActivity))
            background = Ui.rounded(
                this@HomeworkActivity, Pal.card(this@HomeworkActivity), 10f,
                1f, Pal.line(this@HomeworkActivity), withStroke = true,
            )
            setPadding(sdpI(14f), sdpI(10f), sdpI(14f), sdpI(10f))
            isClickable = true
            pressFeedback(0.95f)
            setOnClickListener { openImportAll() }
        }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(10f) })
        return column
    }

    private fun openImportAll() {
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra(BrowserActivity.EXTRA_MODE, BrowserActivity.MODE_HOMEWORK_ALL)
            putExtra(BrowserActivity.EXTRA_TITLE, "导入全部学科作业")
            putExtra(BrowserActivity.EXTRA_SUBTITLE, "自动逐门读取作业列表 · 只存提醒")
        }
        importLauncher.launch(intent)
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    private fun openImport() {
        val intent = Intent(this, BrowserActivity::class.java).apply {
            putExtra(BrowserActivity.EXTRA_MODE, BrowserActivity.MODE_HOMEWORK)
            putExtra(BrowserActivity.EXTRA_URL, CHAOXING_COURSES)
            putExtra(BrowserActivity.EXTRA_TITLE, "导入学习通作业")
            putExtra(BrowserActivity.EXTRA_SUBTITLE, "登录学习通 → 打开作业列表 → 点导入")
        }
        importLauncher.launch(intent)
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    // ------------------------------------------------------------ 列表

    /** 未交且未过期的排前面（近的在上），已交 / 已过期沉到底部 */
    private fun ordered(): List<HomeworkStore.Homework> {
        val now = System.currentTimeMillis()
        return items.sortedWith(
            compareBy<HomeworkStore.Homework> { rank(it, now) }
                .thenBy { if (it.dueAt == 0L) Long.MAX_VALUE else it.dueAt }
        )
    }

    private fun rank(h: HomeworkStore.Homework, now: Long): Int = when {
        h.isDone -> 2
        h.isOverdue(now) -> 1
        else -> 0
    }

    private fun fillList() {
        if (!::listBox.isInitialized) return
        listBox.removeAllViews()
        updateSummary()

        val data = ordered()
        if (data.isEmpty()) {
            listBox.addView(buildEmptyState(), LinearLayout.LayoutParams(MP, WC))
            return
        }

        val now = System.currentTimeMillis()
        val box = card().apply { setPadding(sdpI(16f), sdpI(4f), sdpI(16f), sdpI(4f)) }
        data.forEachIndexed { index, h ->
            if (index > 0) box.addView(hairline())
            box.addView(homeworkRow(h, now), LinearLayout.LayoutParams(MP, WC))
        }
        listBox.addView(box, LinearLayout.LayoutParams(MP, WC))
    }

    private fun buildEmptyState(): View {
        val box = card().apply {
            setPadding(sdpI(20f), sdpI(26f), sdpI(20f), sdpI(26f))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        box.addView(TextView(this).apply {
            text = "还没有作业"
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@HomeworkActivity))
            gravity = Gravity.CENTER
        })
        box.addView(TextView(this).apply {
            text = "点右上「从学习通导入」，登录后在课程里打开作业列表，\n回到这页再点「导入」；已登录可直接点「导入全部学科作业」。\n只存提醒信息，答案不在本机。"
            textSize = 12.5f
            setTextColor(Pal.ink3(this@HomeworkActivity))
            gravity = Gravity.CENTER
            setLineSpacing(0f, 1.5f)
            setPadding(0, sdpI(10f), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = "去学习通导入"
            textSize = 13.5f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@HomeworkActivity))
            background = Ui.rounded(this@HomeworkActivity, Pal.accent(this@HomeworkActivity), 12f)
            setPadding(sdpI(20f), sdpI(11f), sdpI(20f), sdpI(11f))
            isClickable = true
            pressFeedback(0.97f)
            setOnClickListener { openImport() }
        }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(18f) })
        return box
    }

    private fun homeworkRow(h: HomeworkStore.Homework, now: Long): View {
        val overdue = h.isOverdue(now)
        val done = h.isDone
        val dueColor = when {
            done -> Pal.ink4(this)
            overdue -> 0xFFD64545.toInt()
            h.dueAt > 0L && h.dueAt - now <= 86_400_000L -> Pal.accent(this)
            else -> Pal.ink2(this)
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(13f), 0, sdpI(13f))
            isClickable = true
            pressFeedback(0.985f)
            setOnClickListener { openHomework(h) }
            setOnLongClickListener {
                showRowMenu(h)
                true
            }
        }

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        row.addView(column, LinearLayout.LayoutParams(0, WC, 1f))

        if (h.course.isNotBlank()) {
            column.addView(TextView(this).apply {
                text = h.course
                mono(10.5f, Pal.ink3(this@HomeworkActivity))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }
        column.addView(TextView(this).apply {
            text = h.displayName
            textSize = 14.5f
            setTextColor(if (done) Pal.ink3(this@HomeworkActivity) else Pal.ink(this@HomeworkActivity))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, if (h.course.isNotBlank()) sdpI(4f) else 0, 0, 0)
        })

        val meta = buildString {
            append(HomeworkStore.dueText(h.dueAt))
            if (!done && h.dueAt > 0L) {
                append(" · ")
                append(HomeworkStore.countdownText(h.dueAt, now))
            }
            if (h.url.isBlank()) {
                append(" · 未抓到链接")
            }
        }
        column.addView(TextView(this).apply {
            text = meta
            mono(10.5f, dueColor)
            setPadding(0, sdpI(5f), 0, 0)
            maxLines = 2
        })

        val badge = HomeworkStore.statusLabel(h.status)
        if (badge.isNotBlank()) {
            row.addView(TextView(this).apply {
                text = badge
                mono(10.5f, if (done) Pal.ink3(this@HomeworkActivity) else Pal.accent(this@HomeworkActivity))
                background = Ui.rounded(
                    this@HomeworkActivity,
                    if (done) Color.TRANSPARENT else 0x14E8663A,
                    7f,
                )
                setPadding(sdpI(7f), sdpI(4f), sdpI(7f), sdpI(4f))
            }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(8f) })
        }

        row.addView(TextView(this).apply {
            text = "→"
            mono(12f, Pal.ink4(this@HomeworkActivity))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(sdpI(22f), WC))
        return row
    }

    // ------------------------------------------------------------ 跳转 / 菜单

    /**
     * 打开学习通对应的作业页。用内置浏览器而不是系统浏览器：
     * 登录态在同一个 WebView Cookie 里，点开就是已登录的作答页。
     */
    private fun openHomework(h: HomeworkStore.Homework) {
        if (h.url.isBlank()) {
            toast("这条没抓到作业链接，长按可以打开学习通自己找")
            return
        }
        val intent = Intent(this, BrowserActivity::class.java).apply {
            // 只读浏览模式：这是去学习通看作业界面 / 作答，不是导入页，不显示底栏导入按钮
            putExtra(BrowserActivity.EXTRA_MODE, BrowserActivity.MODE_BROWSE)
            putExtra(BrowserActivity.EXTRA_URL, h.url)
            putExtra(BrowserActivity.EXTRA_TITLE, (h.course.ifBlank { h.displayName }).take(18))
            putExtra(BrowserActivity.EXTRA_SUBTITLE, "学习通作业界面 · 返回这页刷新")
        }
        startActivity(intent)
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    private fun showRowMenu(h: HomeworkStore.Homework) {
        val actions = arrayListOf<String>()
        if (h.url.isNotBlank()) {
            actions.add("复制作业链接")
            actions.add("用系统浏览器打开")
        }
        actions.add("打开学习通首页")
        actions.add("删除这条")

        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(h.displayName)
            .setItems(actions.toTypedArray()) { _, which ->
                when (actions[which]) {
                    "复制作业链接" -> {
                        val cm = getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                            as android.content.ClipboardManager
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("homework-url", h.url))
                        toast("已复制链接")
                    }
                    "用系统浏览器打开" -> runCatching {
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(h.url)))
                    }.onFailure { toast("没有可用的浏览器") }
                    "打开学习通首页" -> openHomework(h.copy(url = CHAOXING_HOME))
                    "删除这条" -> {
                        HomeworkStore.remove(this, h)
                        reload()
                        toast("已删除「${h.displayName}」")
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    override fun onDestroy() {
        if (::listBox.isInitialized) listBox.removeCallbacks(ticker)
        super.onDestroy()
    }
}

private const val MP = -1
private const val WC = -2

/** 学习通首页（未登录时是登录页） */
private const val CHAOXING_HOME = "https://i.chaoxing.com"

/** 我的课程：登录后进课程 → 作业列表，离作业最近的一步 */
private const val CHAOXING_COURSES = "https://mooc1.chaoxing.com/visit/interaction"
