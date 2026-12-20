package com.example.applicationoneapp.ui

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.FileProvider
import androidx.core.widget.NestedScrollView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.LIBRARY_CATEGORIES
import com.example.applicationoneapp.data.LibraryStore
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.File
import java.util.concurrent.Executors

/**
 * 资料库（内置插件，对应鸿蒙 pages/Library.ets）：
 * 12 个学科门类，内置示例资料 + 同学本机上传，PDF 走应用内 [PdfViewerActivity]。
 *
 * 路由参数 [EXTRA_OPEN_ID]：从圈子动态的关联资料卡片点进来时直接打开对应资料详情。
 */
class LibraryActivity : BasePageActivity() {

    companion object {
        const val EXTRA_OPEN_ID = "open_id"
    }

    private val tintBgRes = intArrayOf(
        R.color.tint_blue_bg, R.color.tint_purple_bg, R.color.tint_sand_bg,
        R.color.tint_clay_bg, R.color.tint_sage_bg, R.color.tint_rose_bg,
    )
    private val tintFgRes = intArrayOf(
        R.color.tint_blue_fg, R.color.tint_purple_fg, R.color.tint_sand_fg,
        R.color.tint_clay_fg, R.color.tint_sage_fg, R.color.tint_rose_fg,
    )

    private var category = "全部"
    private var items: List<LibraryStore.LibraryItem> = emptyList()
    private val pills = mutableListOf<Pair<AppCompatTextView, String>>()
    private lateinit var listBox: LinearLayout
    private lateinit var countLabel: TextView

    private val executor = Executors.newSingleThreadExecutor()
    private var activeDialog: BottomSheetDialog? = null

    // 上传弹层状态
    private var upCategory = LIBRARY_CATEGORIES[0]
    private var upUri: Uri? = null
    private var upName = ""
    private var upSize = 0L
    private var busy = false
    private var uploadTitleView: EditText? = null
    private var uploadDescView: EditText? = null
    private var uploadNameView: TextView? = null
    private var uploadSizeView: TextView? = null
    private var uploadBtn: TextView? = null

    private val pickFile = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        upUri = uri
        upName = LibraryStore.fileNameOf(this, uri)
        upSize = LibraryStore.sourceSize(this, uri)
        refreshUploadFileRow()
    }

    override fun pageTitle() = "资料库"

    override fun pageSubtitle(): String = subtitleText()

    override fun headerActionLabel(): String = "上传"

    override fun onHeaderAction() {
        showUploadSheet()
    }

    private fun subtitleText(): String = "十二大学科门类 · 共 ${LibraryStore.list(this).size} 份资料"

    private var remoteLoading = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 从圈子动态点「资料库关联资料」跳进来时带 openId，直接打开对应资料详情
        val openId = intent.getStringExtra(EXTRA_OPEN_ID)
        if (!openId.isNullOrBlank()) openById(openId)
    }

    /** 打开指定资料：先用本地缓存，找不到再拉一次服务端（别的设备上传的资料在缓存里没有） */
    private fun openById(id: String) {
        val cached = LibraryStore.find(this, id)
        if (cached != null) {
            openDetail(cached)
            return
        }
        executor.execute {
            val refreshed = try {
                LibraryStore.refresh(this)
            } catch (_: Exception) {
                LibraryStore.list(this)
            }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                items = refreshed
                updateSubtitle(subtitleText())
                refreshPills()
                renderList()
                val found = LibraryStore.find(this, id)
                if (found != null) openDetail(found) else toast("资料库里没有这份资料")
            }
        }
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        executor.shutdownNow()
        super.onDestroy()
    }

    // ------------------------------------------------------------ 页面内容

    override fun buildContent(container: LinearLayout) {
        container.addView(buildCategoryRow(), LinearLayout.LayoutParams(MP, WC))

        countLabel = TextView(this).apply {
            textSize = 10.5f
            setTextColor(Pal.ink3(this@LibraryActivity))
            setPadding(0, sdpI(14f), 0, sdpI(2f))
        }
        container.addView(countLabel, LinearLayout.LayoutParams(MP, WC))

        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(listBox, LinearLayout.LayoutParams(MP, WC))

        reload()
    }

    private fun buildCategoryRow(): View {
        val scroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        scroll.addView(row, LinearLayout.LayoutParams(WC, WC))

        (listOf("全部") + LIBRARY_CATEGORIES).forEach { label ->
            val pill = AppCompatTextView(this).apply {
                text = label
                textSize = 13f
                gravity = Gravity.CENTER
                setPadding(sdpI(15f), sdpI(8f), sdpI(15f), sdpI(8f))
                isClickable = true
                pressFeedback(0.96f)
                setOnClickListener { selectCategory(label) }
            }
            row.addView(pill, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = sdpI(8f) })
            pills.add(pill to label)
        }
        return scroll
    }

    private fun selectCategory(label: String) {
        category = label
        refreshPills()
        renderList()
    }

    private fun refreshPills() {
        pills.forEach { (pill, label) ->
            val on = label == category
            pill.setTextColor(if (on) Pal.onInk(this) else Pal.ink2(this))
            pill.typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
            pill.background = if (on) {
                Ui.rounded(this, Pal.ink(this), 999f)
            } else {
                Ui.rounded(this, Ui.color(this, R.color.seg_track), 999f)
            }
        }
    }

    private fun reload() {
        // 先渲染本地缓存（上次同步的结果 + 示例），再后台拉一次服务端并重绘
        items = LibraryStore.list(this)
        updateSubtitle(subtitleText())
        refreshPills()
        renderList()
        refreshRemote()
    }

    /** 后台同步服务端资料列表；失败静默，保留本地缓存 */
    private fun refreshRemote() {
        if (remoteLoading) return
        remoteLoading = true
        executor.execute {
            val fresh = try {
                LibraryStore.refresh(this)
            } catch (_: Exception) {
                runOnUiThread { remoteLoading = false }
                return@execute
            }
            runOnUiThread {
                remoteLoading = false
                if (isDestroyed) return@runOnUiThread
                items = fresh
                updateSubtitle(subtitleText())
                refreshPills()
                renderList()
            }
        }
    }

    private fun visible(): List<LibraryStore.LibraryItem> =
        if (category == "全部") items else items.filter { it.category == category }

    private fun renderList() {
        val data = visible()
        countLabel.text = if (category == "全部") {
            "共 ${data.size} 份资料 · 覆盖 12 个学科门类"
        } else {
            "「$category」· 共 ${data.size} 份资料"
        }

        listBox.removeAllViews()
        if (data.isEmpty()) {
            listBox.addView(buildEmptyCard(), LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(10f) })
            return
        }
        data.forEach { item ->
            listBox.addView(itemCard(item), LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = sdpI(10f) })
        }
    }

    private fun buildEmptyCard(): View {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(sdpI(16f), sdpI(36f), sdpI(16f), sdpI(36f))
            background = cardBackground()
        }
        box.addView(TextView(this).apply {
            text = "这个分类还没有资料"
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@LibraryActivity))
        })
        box.addView(TextView(this).apply {
            text = "点右上角「上传」，来做第一个分享资料的人"
            textSize = 12.5f
            setTextColor(Pal.ink3(this@LibraryActivity))
            setPadding(0, sdpI(6f), 0, 0)
        })
        box.addView(TextView(this).apply {
            text = "上传资料"
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Pal.onInk(this@LibraryActivity))
            background = Ui.rounded(this@LibraryActivity, Pal.ink(this@LibraryActivity), 999f)
            setPadding(sdpI(18f), sdpI(9f), sdpI(18f), sdpI(9f))
            isClickable = true
            setOnClickListener { showUploadSheet() }
            pressFeedback(0.95f)
        }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(16f) })
        return box
    }

    private fun cardBackground() = if (dark) {
        Ui.rounded(this, Ui.color(this, R.color.card), 16f, 1f, Ui.color(this, R.color.hairline_2))
    } else {
        Ui.rounded(this, Color.WHITE, 16f)
    }

    private fun fieldBackground() = Ui.rounded(this, Pal.card(this), 12f)

    private fun itemCard(item: LibraryStore.LibraryItem): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(14f), sdpI(14f), sdpI(14f), sdpI(14f))
            background = cardBackground()
            elevation = if (dark) 0f else Ui.dpF(this@LibraryActivity, 2f)
            isClickable = true
            setOnClickListener { openDetail(item) }
            pressFeedback(0.98f)
        }

        card.addView(extBadge(item.fileName, 46f, 12f, 11f))

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(12f), 0, 0, 0)
        }
        col.addView(TextView(this).apply {
            text = item.title
            textSize = 14.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@LibraryActivity))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(0f, 1.35f)
        })
        val metaRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val cTint = LibraryStore.categoryTint(item.category)
        metaRow.addView(TextView(this).apply {
            text = item.category
            textSize = 10f
            setTextColor(Ui.color(this@LibraryActivity, tintFgRes[cTint]))
            background = Ui.rounded(this@LibraryActivity, Ui.color(this@LibraryActivity, tintBgRes[cTint]), 6f)
            setPadding(sdpI(7f), sdpI(2f), sdpI(7f), sdpI(2f))
        })
        metaRow.addView(TextView(this).apply {
            text = "${item.uploader} · ${LibraryStore.timeText(item.createdAt)} · ${LibraryStore.sizeText(item.size)}"
            mono(10.5f, Pal.ink3(this@LibraryActivity))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(sdpI(8f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WC, 1f))
        col.addView(metaRow, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(8f) })

        card.addView(col, LinearLayout.LayoutParams(0, WC, 1f))
        return card
    }

    private fun extBadge(fileName: String, sizeDp: Float, radiusDp: Float, textSp: Float): TextView {
        val t = LibraryStore.extTint(fileName)
        return TextView(this).apply {
            text = LibraryStore.extOf(fileName)
            textSize = textSp
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            gravity = Gravity.CENTER
            setTextColor(Ui.color(this@LibraryActivity, tintFgRes[t]))
            background = Ui.rounded(this@LibraryActivity, Ui.color(this@LibraryActivity, tintBgRes[t]), radiusDp)
            layoutParams = LinearLayout.LayoutParams(sdpI(sizeDp), sdpI(sizeDp))
        }
    }

    // ------------------------------------------------------------ 底部弹层骨架

    private fun showSheet(build: (LinearLayout, BottomSheetDialog) -> Unit) {
        activeDialog?.dismiss()
        val dlg = BottomSheetDialog(this, R.style.SheetDialog)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(10f), sdpI(20f), sdpI(28f))
        }
        box.addView(View(this).apply {
            background = Ui.rounded(this@LibraryActivity, Ui.color(this@LibraryActivity, R.color.ink_4), 4f)
        }, LinearLayout.LayoutParams(sdpI(40f), sdpI(4f)).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            bottomMargin = sdpI(16f)
        })
        build(box, dlg)
        val scroll = NestedScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(box)
        }
        dlg.setContentView(scroll)
        dlg.setOnDismissListener {
            if (activeDialog === dlg) activeDialog = null
        }
        activeDialog = dlg
        dlg.show()
        dlg.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dlg.behavior.isDraggable = true
    }

    private fun fieldLabel(text: String, topDp: Float = 0f): TextView =
        TextView(this).apply {
            this.text = text
            mono(10.5f, Pal.ink3(this@LibraryActivity))
            letterSpacing = 0.12f
            setPadding(0, sdpI(topDp), 0, sdpI(9f))
        }

    private fun infoRow(label: String, value: String): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, sdpI(8f), 0, sdpI(8f))
            addView(TextView(this@LibraryActivity).apply {
                text = label
                textSize = 13f
                setTextColor(Pal.ink3(this@LibraryActivity))
            }, LinearLayout.LayoutParams(sdpI(72f), WC))
            addView(TextView(this@LibraryActivity).apply {
                text = value
                textSize = 13f
                setTextColor(Pal.ink(this@LibraryActivity))
                setLineSpacing(0f, 1.45f)
            }, LinearLayout.LayoutParams(0, WC, 1f))
        }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(Ui.color(this@LibraryActivity, R.color.line))
        layoutParams = LinearLayout.LayoutParams(MP, 1)
    }

    // ------------------------------------------------------------ 资料详情弹层

    private fun openDetail(item: LibraryStore.LibraryItem) {
        showSheet { box, dlg ->
            box.addView(TextView(this).apply {
                text = "资料详情"
                textSize = 19f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(this@LibraryActivity))
            }, LinearLayout.LayoutParams(MP, WC))

            val head = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            head.addView(extBadge(item.fileName, 52f, 14f, 12f))
            val headCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(sdpI(12f), 0, 0, 0)
            }
            headCol.addView(TextView(this).apply {
                text = item.title
                textSize = 17f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(this@LibraryActivity))
                setLineSpacing(0f, 1.35f)
            })
            headCol.addView(TextView(this).apply {
                text = item.fileName
                mono(10.5f, Pal.ink3(this@LibraryActivity))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, sdpI(5f), 0, 0)
            })
            head.addView(headCol, LinearLayout.LayoutParams(0, WC, 1f))
            box.addView(head, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(16f) })

            val infoCard = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(sdpI(14f), sdpI(4f), sdpI(14f), sdpI(4f))
                background = Ui.rounded(this@LibraryActivity, Pal.card(this@LibraryActivity), 14f)
            }
            infoCard.addView(infoRow("学科门类", item.category))
            infoCard.addView(divider())
            infoCard.addView(infoRow("上传者", item.uploader))
            infoCard.addView(divider())
            infoCard.addView(infoRow("上传时间", LibraryStore.timeText(item.createdAt)))
            infoCard.addView(divider())
            infoCard.addView(infoRow("文件大小", LibraryStore.sizeText(item.size)))
            if (item.desc.isNotEmpty()) {
                infoCard.addView(divider())
                infoCard.addView(infoRow("资料说明", item.desc))
            }
            if (item.sample) {
                infoCard.addView(divider())
                infoCard.addView(infoRow("资料类型", "内置示例资料（仅展示，不含真实文件）"))
            }
            box.addView(infoCard, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(16f) })

            if (!item.sample) {
                val isPdf = LibraryStore.extOf(item.fileName) == "PDF"
                box.addView(TextView(this).apply {
                    text = if (isPdf) "在应用内阅读 PDF" else "打开文件"
                    textSize = 15f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    setTextColor(Pal.onInk(this@LibraryActivity))
                    background = Ui.rounded(this@LibraryActivity, Pal.ink(this@LibraryActivity), 14f)
                    setPadding(0, sdpI(13f), 0, sdpI(13f))
                    isClickable = true
                    setOnClickListener {
                        dlg.dismiss()
                        openFile(item)
                    }
                    pressFeedback(0.97f)
                }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(18f) })
            }

            if (own(item)) {
                box.addView(TextView(this).apply {
                    text = "删除这份资料"
                    textSize = 14f
                    gravity = Gravity.CENTER
                    setTextColor(Ui.color(this@LibraryActivity, R.color.accent))
                    background = Ui.rounded(
                        this@LibraryActivity, Color.TRANSPARENT, 14f,
                        1.4f, Pal.line(this@LibraryActivity), withStroke = true,
                    )
                    setPadding(0, sdpI(13f), 0, sdpI(13f))
                    isClickable = true
                    setOnClickListener {
                        dlg.dismiss()
                        confirmDelete(item)
                    }
                    pressFeedback(0.97f)
                }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(10f) })
            }
        }
    }

    private fun own(item: LibraryStore.LibraryItem): Boolean {
        if (item.sample) return false
        return item.ownerId.isNotEmpty() && item.ownerId == AuthStore.email(this)
    }

    private fun confirmDelete(item: LibraryStore.LibraryItem) {
        android.app.AlertDialog.Builder(this)
            .setTitle("删除资料")
            .setMessage("删除「${item.title}」会同时删除服务端文件和本机保存的文件。")
            .setPositiveButton("删除") { _, _ -> doDelete(item) }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun doDelete(item: LibraryStore.LibraryItem) {
        val ownerId = AuthStore.email(this)
        if (ownerId.isBlank()) {
            toast("请先登录")
            return
        }
        toast("删除中…")
        executor.execute {
            try {
                val done = LibraryStore.remove(this, item.id, ownerId)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    if (done) {
                        reload()
                        toast("已删除")
                    } else {
                        toast("只能删除自己上传的资料")
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    toast("删除失败：${e.message ?: "网络错误"}")
                }
            }
        }
    }

    // ------------------------------------------------------------ 上传弹层

    private fun showUploadSheet() {
        upCategory = if (category == "全部") LIBRARY_CATEGORIES[0] else category
        upUri = null
        upName = ""
        upSize = 0L
        busy = false
        uploadTitleView = null
        uploadDescView = null
        uploadNameView = null
        uploadSizeView = null
        uploadBtn = null

        showSheet { box, dlg ->
            box.addView(TextView(this).apply {
                text = "上传资料"
                textSize = 19f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                setTextColor(Pal.ink(this@LibraryActivity))
            }, LinearLayout.LayoutParams(MP, WC))
            box.addView(TextView(this).apply {
                text = "选择学科门类并填写资料信息；上传到服务端后，所有同学都能在资料库看到这份资料"
                textSize = 13f
                setTextColor(Pal.ink3(this@LibraryActivity))
                setLineSpacing(0f, 1.45f)
                setPadding(0, sdpI(5f), 0, sdpI(16f))
            }, LinearLayout.LayoutParams(MP, WC))

            box.addView(fieldLabel("学科门类"), LinearLayout.LayoutParams(MP, WC))
            val chipViews = mutableListOf<Pair<AppCompatTextView, String>>()
            fun applyChips() {
                chipViews.forEach { (chip, c) ->
                    val on = c == upCategory
                    chip.setTextColor(if (on) Pal.onInk(this@LibraryActivity) else Pal.ink2(this@LibraryActivity))
                    chip.background = if (on) {
                        Ui.rounded(this@LibraryActivity, Pal.ink(this@LibraryActivity), 999f)
                    } else {
                        Ui.rounded(this@LibraryActivity, Ui.color(this@LibraryActivity, R.color.seg_track), 999f)
                    }
                }
            }
            LIBRARY_CATEGORIES.chunked(4).forEach { rowItems ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                rowItems.forEach { c ->
                    val chip = AppCompatTextView(this).apply {
                        text = c
                        textSize = 12.5f
                        gravity = Gravity.CENTER
                        setPadding(sdpI(13f), sdpI(7f), sdpI(13f), sdpI(7f))
                        isClickable = true
                        setOnClickListener {
                            upCategory = c
                            applyChips()
                        }
                        pressFeedback(0.95f)
                    }
                    chipViews.add(chip to c)
                    row.addView(chip, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = sdpI(8f) })
                }
                box.addView(row, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = sdpI(8f) })
            }
            applyChips()

            box.addView(fieldLabel("资料标题", 10f), LinearLayout.LayoutParams(MP, WC))
            val titleInput = EditText(this).apply {
                hint = "例如：高等数学 期末复习提纲"
                textSize = 15f
                setSingleLine(true)
                filters = arrayOf(InputFilter.LengthFilter(40))
                setTextColor(Pal.ink(this@LibraryActivity))
                setHintTextColor(Ui.color(this@LibraryActivity, R.color.ink_4))
                background = fieldBackground()
                setPadding(sdpI(12f), 0, sdpI(12f), 0)
            }
            uploadTitleView = titleInput
            box.addView(titleInput, LinearLayout.LayoutParams(MP, sdpI(44f)).apply { topMargin = sdpI(0f) })

            box.addView(fieldLabel("资料说明（选填）", 16f), LinearLayout.LayoutParams(MP, WC))
            val descInput = EditText(this).apply {
                hint = "版本、适用课程或使用说明…"
                textSize = 14f
                minLines = 3
                gravity = Gravity.TOP
                setTextColor(Pal.ink(this@LibraryActivity))
                setHintTextColor(Ui.color(this@LibraryActivity, R.color.ink_4))
                background = fieldBackground()
                setPadding(sdpI(12f), sdpI(10f), sdpI(12f), sdpI(10f))
            }
            uploadDescView = descInput
            box.addView(descInput, LinearLayout.LayoutParams(MP, sdpI(76f)))

            box.addView(fieldLabel("资料文件", 16f), LinearLayout.LayoutParams(MP, WC))
            val fileRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(sdpI(12f), sdpI(12f), sdpI(12f), sdpI(12f))
                background = fieldBackground()
            }
            val fileCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
            }
            val nameView = TextView(this).apply {
                text = "还没有选择文件"
                textSize = 14f
                setTextColor(Pal.ink3(this@LibraryActivity))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            uploadNameView = nameView
            fileCol.addView(nameView, LinearLayout.LayoutParams(MP, WC))
            val sizeView = TextView(this).apply {
                mono(10.5f, Pal.ink3(this@LibraryActivity))
                visibility = View.GONE
            }
            uploadSizeView = sizeView
            fileCol.addView(sizeView, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(4f) })
            fileRow.addView(fileCol, LinearLayout.LayoutParams(0, WC, 1f))

            val pickBtn = TextView(this).apply {
                text = "选择文件"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Pal.ink(this@LibraryActivity))
                background = Ui.rounded(
                    this@LibraryActivity, Color.TRANSPARENT, 999f,
                    1.4f, Pal.ink(this@LibraryActivity), withStroke = true,
                )
                setPadding(sdpI(14f), sdpI(8f), sdpI(14f), sdpI(8f))
                isClickable = true
                setOnClickListener { pickFile.launch(arrayOf("*/*")) }
                pressFeedback(0.95f)
            }
            fileRow.addView(pickBtn, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(10f) })
            box.addView(fileRow, LinearLayout.LayoutParams(MP, WC))

            val submit = TextView(this).apply {
                text = "上传到资料库"
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setTextColor(Pal.onInk(this@LibraryActivity))
                background = Ui.rounded(this@LibraryActivity, Pal.ink(this@LibraryActivity), 14f)
                setPadding(0, sdpI(13f), 0, sdpI(13f))
                isClickable = true
                setOnClickListener { submitUpload() }
                pressFeedback(0.97f)
            }
            uploadBtn = submit
            box.addView(submit, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(20f) })
        }
    }

    private fun refreshUploadFileRow() {
        uploadNameView?.apply {
            text = if (upName.isNotEmpty()) upName else "还没有选择文件"
            setTextColor(
                if (upName.isNotEmpty()) Pal.ink(this@LibraryActivity)
                else Pal.ink3(this@LibraryActivity),
            )
        }
        uploadSizeView?.apply {
            visibility = if (upSize > 0L) View.VISIBLE else View.GONE
            text = if (upSize > 0L) LibraryStore.sizeText(upSize) else ""
        }
        if (upName.isNotEmpty()) {
            val input = uploadTitleView
            if (input != null && input.text.isNullOrBlank()) {
                val dot = upName.lastIndexOf('.')
                val base = if (dot > 0) upName.substring(0, dot) else upName
                input.setText(base)
                input.setSelection(input.text.length)
            }
        }
    }

    private fun submitUpload() {
        if (busy) return
        if (!AuthStore.isLoggedIn(this) || AuthStore.email(this).isBlank()) {
            toast("请先登录后上传资料")
            return
        }
        val title = uploadTitleView?.text?.toString()?.trim().orEmpty()
        if (title.isEmpty()) {
            toast("请填写资料标题")
            return
        }
        val uri = upUri
        if (uri == null || upName.isEmpty()) {
            toast("请选择要上传的文件")
            return
        }
        val description = uploadDescView?.text?.toString()?.trim().orEmpty()
        busy = true
        uploadBtn?.text = "上传中…"
        val cat = upCategory
        val email = AuthStore.email(this)
        val uploader = AuthStore.displayName(this).trim().ifEmpty { "同学" }
        val ownerId = email
        val fileName = upName
        executor.execute {
            try {
                LibraryStore.addUpload(
                    this, cat, title, description, uri, fileName, uploader, ownerId,
                )
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    busy = false
                    activeDialog?.dismiss()
                    if (category != "全部" && category != cat) category = cat
                    reload()
                    toast("已上传到「$cat」")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    busy = false
                    uploadBtn?.text = "上传到资料库"
                    toast("上传失败：${e.message ?: "未知错误"}")
                }
            }
        }
    }

    // ------------------------------------------------------------ 打开文件

    private fun openFile(item: LibraryStore.LibraryItem) {
        if (item.sample) {
            toast("示例资料 · 上传真实文件后可打开")
            return
        }
        val local = LibraryStore.localFile(this, item)
        val isPdf = LibraryStore.extOf(item.fileName) == "PDF"
        if (local.exists() && local.length() > 0L) {
            // 本地已有缓存的 PDF 也必须走内置查看器，不能交给系统 ACTION_VIEW
            if (isPdf) launchPdf(item, local) else launchFile(item, local)
            return
        }
        if (item.fileUrl.isBlank()) {
            toast("这份资料只保存在上传者的本机，未上传到服务端")
            return
        }
        // PDF 交给内置查看器边下边看（它自己按 url 下载到本地路径）
        if (isPdf) {
            launchPdf(item, local)
            return
        }
        // 其他格式：先下载到本机沙箱再用系统应用打开
        toast("正在下载…")
        executor.execute {
            try {
                val file = LibraryStore.download(this, item)
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    launchFile(item, file)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    toast("下载失败：${e.message ?: "网络错误"}")
                }
            }
        }
    }

    private fun launchPdf(item: LibraryStore.LibraryItem, local: File) {
        startActivity(Intent(this, PdfViewerActivity::class.java).apply {
            putExtra(PdfViewerActivity.EXTRA_PATH, local.absolutePath)
            putExtra(PdfViewerActivity.EXTRA_URL, item.fileUrl)
            putExtra(PdfViewerActivity.EXTRA_TITLE, item.title)
            putExtra(PdfViewerActivity.EXTRA_FILE_NAME, item.fileName)
        })
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    private fun launchFile(item: LibraryStore.LibraryItem, file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
            val i = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, LibraryStore.mimeOf(item.fileName))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(i, "选择打开方式"))
        } catch (e: Exception) {
            toast("没有找到能打开此文件的应用")
        }
    }
}

// 布局常量
private const val MP = -1
private const val WC = -2
