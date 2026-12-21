package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.NestedScrollView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.CirclesApi
import com.example.applicationoneapp.data.LibraryStore
import com.example.applicationoneapp.data.PlaceStore
import com.example.applicationoneapp.ui.widget.placeChip
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * 发布动态页：从底部抽出，支持选圈子、写文字、传图（最多 9 张）。
 * 发布成功后带结果返回圈子页，由圈子页刷新。
 */
@SuppressLint("ViewConstructor")
class ComposePostActivity : AppCompatActivity() {

    companion object {
        const val RESULT_PUBLISHED = 1001
        private const val FOOD_CIRCLE = "美食探店"
        private const val STUDY_CIRCLE = "学习互助"
    }

    private val dark get() = ThemePrefs.isDark(this)

    private val circles = listOf(
        "学习互助", "二手书市", "美食探店", "电竞开黑",
    )

    // 已选图片的 URI（用于预览），上传时转 base64
    private val pickedUris = mutableListOf<Uri>()
    private lateinit var input: EditText
    private lateinit var thumbGrid: LinearLayout
    private lateinit var addTile: LinearLayout
    private lateinit var publishBtn: TextView
    private lateinit var linkBox: LinearLayout
    private lateinit var linkSection: TextView
    private lateinit var placeBox: LinearLayout
    private lateinit var placeSection: TextView
    // 关联的资料库资料（空串表示不挂）
    private var linkId = ""
    private var linkTitle = ""
    // 地点（仅美食探店圈子显示；空串表示不挂）
    private var place = ""
    private var pickerDlg: BottomSheetDialog? = null
    private var placeDlg: BottomSheetDialog? = null
    private var chosen = "学习互助"
    private var submitting = false

    private val executor = Executors.newSingleThreadExecutor()

    private val pickImages = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents(),
    ) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        val remaining = 9 - pickedUris.size
        val toAdd = uris.take(remaining)
        pickedUris.addAll(toAdd)
        renderThumbs()
        if (uris.size > remaining) toast("最多 9 张，已忽略多余图片")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemePrefs.apply(this)
        super.onCreate(savedInstanceState)
        // 底部抽出动画由 MainActivity 在 startActivity 后调用 overridePendingTransition 控制

        val root = FrameLayout(this).apply { setBackgroundColor(Pal.bg(this@ComposePostActivity)) }
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(column, FrameLayout.LayoutParams(MP, MP))

        column.addView(buildHeader(), LinearLayout.LayoutParams(MP, WC))

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        column.addView(scroll, LinearLayout.LayoutParams(MP, 0, 1f))

        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(8f), sdpI(20f), sdpI(16f))
        }
        scroll.addView(body, LinearLayout.LayoutParams(MP, WC))

        buildBody(body)

        column.addView(buildFooter(), LinearLayout.LayoutParams(MP, WC))

        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val sys = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, sys.top, 0, sys.bottom)
            insets
        }
        val controller = androidx.core.view.WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
    }

    private fun buildHeader(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(18f), sdpI(8f), sdpI(18f), sdpI(10f))
        }
        bar.addView(TextView(this).apply {
            text = "✕"
            textSize = 16f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink(this@ComposePostActivity))
            background = Ui.rounded(
                this@ComposePostActivity, Color.TRANSPARENT, 999f,
                1.5f, Pal.line(this@ComposePostActivity), withStroke = true,
            )
            isClickable = true
            contentDescription = "关闭"
            setOnClickListener { finish() }
            pressFeedback(0.92f)
        }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))
        bar.addView(TextView(this).apply {
            text = "发布动态"
            textSize = 19f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@ComposePostActivity))
            setPadding(sdpI(14f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WC, 1f))
        return bar
    }

    private fun buildBody(body: LinearLayout) {
        // 圈子选择
        body.addView(section("选择圈子"), LinearLayout.LayoutParams(MP, WC))
        val chips = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val chipViews = mutableListOf<TextView>()
        circles.forEach { c ->
            val chip = TextView(this).apply {
                text = c
                textSize = 12.5f
                gravity = Gravity.CENTER
                setPadding(sdpI(13f), sdpI(7f), sdpI(13f), sdpI(7f))
                isClickable = true
                setOnClickListener {
                    chosen = c
                    chipViews.forEach { cv ->
                        val on = cv.text == chosen
                        cv.background = if (on) Ui.rounded(this@ComposePostActivity, Pal.ink(this@ComposePostActivity), 999f)
                        else Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 999f)
                        cv.setTextColor(if (on) Pal.onInk(this@ComposePostActivity) else Pal.ink2(this@ComposePostActivity))
                    }
                    // 地点只在「美食探店」下可选；切走时清掉，避免脏数据带进别的圈子
                    if (chosen != FOOD_CIRCLE && place.isNotEmpty()) {
                        place = ""
                    }
                    // 关联资料只在「学习互助」下可选；切走时清掉
                    if (chosen != STUDY_CIRCLE && linkId.isNotEmpty()) {
                        linkId = ""
                        linkTitle = ""
                    }
                    updatePlaceSection()
                    updateLinkSection()
                }
                pressFeedback(0.94f)
            }
            chipViews.add(chip)
            chips.addView(chip, LinearLayout.LayoutParams(WC, WC).apply {
                rightMargin = sdpI(8f)
            })
        }
        // 默认选中第一个
        chipViews.firstOrNull()?.callOnClick()
        body.addView(chips, LinearLayout.LayoutParams(MP, WC))

        // 文字输入
        body.addView(section("正文", top = 22f), LinearLayout.LayoutParams(MP, WC))
        input = EditText(this).apply {
            hint = "分享你在校园里的新鲜事…"
            textSize = 15f
            minLines = 6
            gravity = Gravity.TOP
            setTextColor(Pal.ink(this@ComposePostActivity))
            setHintTextColor(Ui.color(this@ComposePostActivity, R.color.ink_4))
            background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 14f)
            setPadding(sdpI(14f), sdpI(14f), sdpI(14f), sdpI(14f))
        }
        body.addView(input, LinearLayout.LayoutParams(MP, WC))

        // 地点（选填）：仅「美食探店」圈子显示，仿话题标签
        placeSection = section("地点（选填）", top = 22f)
        body.addView(placeSection, LinearLayout.LayoutParams(MP, WC))
        placeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(placeBox, LinearLayout.LayoutParams(MP, WC))
        renderPlaceBox()
        updatePlaceSection()

        // 关联资料（选填）：仅「学习互助」圈子显示，从资料库挑一份挂在动态上
        linkSection = section("关联资料（选填）", top = 22f)
        body.addView(linkSection, LinearLayout.LayoutParams(MP, WC))
        linkBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(linkBox, LinearLayout.LayoutParams(MP, WC))
        renderLinkBox()
        updateLinkSection()

        // 图片
        body.addView(section("图片（最多 9 张）", top = 22f), LinearLayout.LayoutParams(MP, WC))
        thumbGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(thumbGrid, LinearLayout.LayoutParams(MP, WC))
        renderThumbs()
    }

    // ------------------------------------------------------------ 地点（仅美食探店）

    private fun updatePlaceSection() {
        // buildBody 里默认选中第一个圈子用的是 callOnClick()，那时地点区块还没 build，
        // placeSection/placeBox 尚未赋值；直接跳过，等地点区块建好后再调一次即可。
        if (!::placeSection.isInitialized || !::placeBox.isInitialized) return
        val show = chosen == FOOD_CIRCLE
        placeSection.visibility = if (show) View.VISIBLE else View.GONE
        placeBox.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun renderPlaceBox() {
        placeBox.removeAllViews()
        if (place.isNotEmpty()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(sdpI(12f), sdpI(10f), sdpI(12f), sdpI(10f))
                background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 12f)
            }
            row.addView(placeChip(this, place), LinearLayout.LayoutParams(0, WC, 1f))
            row.addView(smallAction("更换") { openPlacePicker() })
            row.addView(smallAction("清除") {
                place = ""
                renderPlaceBox()
            })
            placeBox.addView(row, LinearLayout.LayoutParams(MP, WC))
        } else {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(sdpI(12f), sdpI(10f), sdpI(12f), sdpI(10f))
                background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 12f)
            }
            row.addView(TextView(this).apply {
                text = "标个地点，让大家知道你去哪吃"
                textSize = 12f
                setTextColor(Pal.ink3(this@ComposePostActivity))
            }, LinearLayout.LayoutParams(0, WC, 1f))
            row.addView(TextView(this).apply {
                text = "添加地点"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Pal.ink(this@ComposePostActivity))
                background = Ui.rounded(
                    this@ComposePostActivity, Color.TRANSPARENT, 999f,
                    1.4f, Pal.ink(this@ComposePostActivity), withStroke = true,
                )
                setPadding(sdpI(14f), sdpI(8f), sdpI(14f), sdpI(8f))
                isClickable = true
                setOnClickListener { openPlacePicker() }
                pressFeedback(0.95f)
            }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(10f) })
            placeBox.addView(row, LinearLayout.LayoutParams(MP, WC))
        }
    }

    /** 地点选择弹层：常用地点一点即选，也能自己输入 */
    private fun openPlacePicker() {
        placeDlg?.dismiss()
        val dlg = BottomSheetDialog(this, R.style.SheetDialog)
        placeDlg = dlg
        dlg.setOnDismissListener { if (placeDlg === dlg) placeDlg = null }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(16f), sdpI(20f), sdpI(24f))
        }
        box.addView(TextView(this).apply {
            text = "添加地点"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@ComposePostActivity))
        }, LinearLayout.LayoutParams(MP, WC))

        val input = EditText(this).apply {
            hint = "输入店名 / 地点，如「一食堂」"
            setText(place)
            setSelection(text.length)
            textSize = 15f
            maxLines = 1
            filters = arrayOf(android.text.InputFilter.LengthFilter(30))
            setTextColor(Pal.ink(this@ComposePostActivity))
            setHintTextColor(Ui.color(this@ComposePostActivity, R.color.ink_4))
            background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 12f)
            setPadding(sdpI(14f), sdpI(12f), sdpI(14f), sdpI(12f))
        }
        box.addView(input, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(14f) })

        box.addView(TextView(this).apply {
            text = "常用地点"
            mono(10.5f)
            setTextColor(Pal.ink3(this@ComposePostActivity))
            setPadding(0, sdpI(16f), 0, sdpI(8f))
        }, LinearLayout.LayoutParams(MP, WC))

        val wraps = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        PlaceStore.SUGGESTIONS.chunked(3).forEach { rowItems ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { sug ->
                row.addView(TextView(this).apply {
                    text = sug
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setPadding(sdpI(12f), sdpI(7f), sdpI(12f), sdpI(7f))
                    setTextColor(Pal.ink2(this@ComposePostActivity))
                    background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 999f)
                    isClickable = true
                    setOnClickListener { input.setText(sug); input.setSelection(input.text.length) }
                    pressFeedback(0.94f)
                }, LinearLayout.LayoutParams(0, WC, 1f).apply { rightMargin = sdpI(6f) })
            }
            wraps.addView(row, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = sdpI(6f) })
        }
        box.addView(wraps, LinearLayout.LayoutParams(MP, WC))

        box.addView(TextView(this).apply {
            text = "确定"
            textSize = 14.5f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.onInk(this@ComposePostActivity))
            background = Ui.rounded(this@ComposePostActivity, Pal.ink(this@ComposePostActivity), 999f)
            setPadding(0, sdpI(13f), 0, sdpI(13f))
            isClickable = true
            setOnClickListener {
                place = input.text.toString().trim()
                renderPlaceBox()
                dlg.dismiss()
            }
            pressFeedback(0.96f)
        }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(20f) })

        val scroll = NestedScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(box)
        }
        dlg.setContentView(scroll)
        dlg.show()
    }

    // ------------------------------------------------------------ 关联资料（仅学习互助）

    private fun updateLinkSection() {
        // 同 updatePlaceSection：默认 callOnClick 时关联资料区块还没 build，跳过即可
        if (!::linkSection.isInitialized || !::linkBox.isInitialized) return
        val show = chosen == STUDY_CIRCLE
        linkSection.visibility = if (show) View.VISIBLE else View.GONE
        linkBox.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun renderLinkBox() {
        linkBox.removeAllViews()
        if (linkId.isNotEmpty()) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(sdpI(12f), sdpI(12f), sdpI(12f), sdpI(12f))
                background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 12f)
            }
            row.addView(TextView(this).apply {
                text = "资料"
                textSize = 10f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Pal.onInk(this@ComposePostActivity))
                background = Ui.rounded(this@ComposePostActivity, Pal.ink(this@ComposePostActivity), 10f)
            }, LinearLayout.LayoutParams(sdpI(38f), sdpI(38f)))

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(sdpI(10f), 0, 0, 0)
            }
            col.addView(TextView(this).apply {
                text = "《$linkTitle》"
                textSize = 14f
                setTextColor(Pal.ink(this@ComposePostActivity))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            col.addView(TextView(this).apply {
                text = "发布后点这条动态里的资料卡片，可直接跳去资料库查看"
                textSize = 10.5f
                setTextColor(Pal.ink3(this@ComposePostActivity))
                setPadding(0, sdpI(3f), 0, 0)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(col, LinearLayout.LayoutParams(0, WC, 1f))

            row.addView(smallAction("更换") { openLibraryPicker() })
            row.addView(smallAction("清除") {
                linkId = ""
                linkTitle = ""
                renderLinkBox()
            })
            linkBox.addView(row, LinearLayout.LayoutParams(MP, WC))
        } else {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(sdpI(12f), sdpI(10f), sdpI(12f), sdpI(10f))
                background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 12f)
            }
            row.addView(TextView(this).apply {
                text = "可从资料库挑一份资料挂在这条动态上"
                textSize = 12f
                setTextColor(Pal.ink3(this@ComposePostActivity))
            }, LinearLayout.LayoutParams(0, WC, 1f))
            row.addView(TextView(this).apply {
                text = "选资料"
                textSize = 13f
                gravity = Gravity.CENTER
                setTextColor(Pal.ink(this@ComposePostActivity))
                background = Ui.rounded(
                    this@ComposePostActivity, Color.TRANSPARENT, 999f,
                    1.4f, Pal.ink(this@ComposePostActivity), withStroke = true,
                )
                setPadding(sdpI(14f), sdpI(8f), sdpI(14f), sdpI(8f))
                isClickable = true
                setOnClickListener { openLibraryPicker() }
                pressFeedback(0.95f)
            }, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = sdpI(10f) })
            linkBox.addView(row, LinearLayout.LayoutParams(MP, WC))
        }
    }

    private fun smallAction(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Pal.ink2(this@ComposePostActivity))
            setPadding(sdpI(8f), sdpI(6f), sdpI(8f), sdpI(6f))
            isClickable = true
            setOnClickListener { onClick() }
            pressFeedback(0.94f)
        }

    /** 资料选择弹层：先展示本地缓存，后台同步一次服务端；列表有变化且弹层还开着就重建 */
    private fun openLibraryPicker() {
        pickerDlg?.dismiss()
        val snapshot = LibraryStore.list(this)
        val dlg = buildPickerDialog(snapshot)
        pickerDlg = dlg
        dlg.setOnDismissListener { if (pickerDlg === dlg) pickerDlg = null }
        dlg.show()
        executor.execute {
            val fresh = try {
                LibraryStore.refresh(this)
            } catch (_: Exception) {
                return@execute
            }
            val changed = fresh.filter { !it.sample } != snapshot.filter { !it.sample }
            if (!changed) return@execute
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                if (pickerDlg === dlg && dlg.isShowing) {
                    dlg.dismiss()
                    openLibraryPicker()
                }
            }
        }
    }

    private fun buildPickerDialog(items: List<LibraryStore.LibraryItem>): BottomSheetDialog {
        val dlg = BottomSheetDialog(this, R.style.SheetDialog)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(16f), sdpI(20f), sdpI(24f))
        }

        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        head.addView(TextView(this).apply {
            text = "从资料库选资料"
            textSize = 17f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.ink(this@ComposePostActivity))
        }, LinearLayout.LayoutParams(0, WC, 1f))
        head.addView(TextView(this).apply {
            text = "关闭"
            textSize = 13f
            setTextColor(Pal.ink2(this@ComposePostActivity))
            setPadding(sdpI(10f), sdpI(6f), sdpI(4f), sdpI(6f))
            isClickable = true
            setOnClickListener { dlg.dismiss() }
        })
        box.addView(head, LinearLayout.LayoutParams(MP, WC))
        box.addView(TextView(this).apply {
            text = "选中后，发布动态会附上这份资料的入口，读者点击卡片即可查看资料详情"
            textSize = 12f
            setTextColor(Pal.ink3(this@ComposePostActivity))
            setLineSpacing(0f, 1.45f)
            setPadding(0, sdpI(6f), 0, sdpI(8f))
        }, LinearLayout.LayoutParams(MP, WC))

        items.forEach { lib ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(sdpI(4f), sdpI(10f), sdpI(4f), sdpI(10f))
                isClickable = true
                setOnClickListener {
                    linkId = lib.id
                    linkTitle = lib.title
                    renderLinkBox()
                    dlg.dismiss()
                }
                pressFeedback(0.97f)
            }
            row.addView(TextView(this).apply {
                text = LibraryStore.extOf(lib.fileName)
                textSize = 10f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Pal.ink(this@ComposePostActivity))
                background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 10f)
            }, LinearLayout.LayoutParams(sdpI(36f), sdpI(36f)))

            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(sdpI(10f), 0, 0, 0)
            }
            col.addView(TextView(this).apply {
                text = lib.title
                textSize = 14f
                setTextColor(Pal.ink(this@ComposePostActivity))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            col.addView(TextView(this).apply {
                text = lib.category + " · " + lib.uploader + (if (lib.sample) " · 示例" else "")
                textSize = 10.5f
                setTextColor(Pal.ink3(this@ComposePostActivity))
                setPadding(0, sdpI(3f), 0, 0)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(col, LinearLayout.LayoutParams(0, WC, 1f))

            if (linkId == lib.id) {
                row.addView(TextView(this).apply {
                    text = "已选"
                    textSize = 11f
                    setTextColor(Pal.onInk(this@ComposePostActivity))
                    setPadding(sdpI(8f), sdpI(3f), sdpI(8f), sdpI(3f))
                    background = Ui.rounded(this@ComposePostActivity, Pal.ink(this@ComposePostActivity), 999f)
                })
            }
            box.addView(row, LinearLayout.LayoutParams(MP, WC))
        }

        val scroll = NestedScrollView(this).apply {
            isFillViewport = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(box)
        }
        dlg.setContentView(scroll)
        return dlg
    }

    private fun buildFooter(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(20f), sdpI(10f), sdpI(20f), sdpI(10f))
        }
        publishBtn = TextView(this).apply {
            text = "发布"
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(Pal.onInk(this@ComposePostActivity))
            background = Ui.rounded(this@ComposePostActivity, Pal.ink(this@ComposePostActivity), 999f)
            setPadding(0, sdpI(13f), 0, sdpI(13f))
            isClickable = true
            setOnClickListener { submit() }
            pressFeedback(0.96f)
        }
        bar.addView(publishBtn, LinearLayout.LayoutParams(MP, WC))
        return bar
    }

    private fun section(text: String, top: Float = 0f): TextView = TextView(this).apply {
        this.text = text
        mono(10.5f)
        letterSpacing = 0.12f
        setTextColor(Pal.ink3(this@ComposePostActivity))
        setPadding(0, sdpI(top), 0, sdpI(9f))
    }

    private fun renderThumbs() {
        thumbGrid.removeAllViews()
        val cols = 3
        val tile = sdpI(100f)
        val gap = sdpI(8f)

        pickedUris.chunked(cols).forEach { rowUris ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowUris.forEach { uri ->
                val box = FrameLayout(this)
                val img = ImageView(this).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageURI(uri)
                }
                box.addView(img, FrameLayout.LayoutParams(tile, tile))
                // 删除角标
                val idx = pickedUris.indexOf(uri)
                box.addView(TextView(this).apply {
                    text = "✕"
                    textSize = 12f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = Ui.oval(Color.argb(160, 0, 0, 0))
                    isClickable = true
                    setOnClickListener {
                        pickedUris.removeAt(pickedUris.indexOf(uri))
                        renderThumbs()
                    }
                }, FrameLayout.LayoutParams(sdpI(24f), sdpI(24f)).apply {
                    gravity = Gravity.TOP or Gravity.END
                    setMargins(0, sdpI(4f), sdpI(4f), 0)
                })
                row.addView(box, LinearLayout.LayoutParams(tile, tile).apply {
                    rightMargin = gap
                })
            }
            // 未满一行且还有空位，补「添加」块
            if (rowUris.size < cols && pickedUris.size < 9) {
                row.addView(makeAddTile(), LinearLayout.LayoutParams(tile, tile))
            }
            thumbGrid.addView(row, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = gap })
        }
        // 完全没有图片，只显示一个「添加」块
        if (pickedUris.isEmpty()) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(makeAddTile(), LinearLayout.LayoutParams(tile, tile))
            thumbGrid.addView(row, LinearLayout.LayoutParams(MP, WC))
        }
    }

    private fun makeAddTile(): View {
        val box = FrameLayout(this).apply {
            background = Ui.rounded(this@ComposePostActivity, Ui.color(this@ComposePostActivity, R.color.seg_track), 12f)
            isClickable = true
            setOnClickListener { pickImages.launch("image/*") }
            pressFeedback(0.94f)
        }
        box.addView(TextView(this).apply {
            text = "＋"
            textSize = 28f
            gravity = Gravity.CENTER
            setTextColor(Pal.ink3(this@ComposePostActivity))
        }, FrameLayout.LayoutParams(MP, MP).apply { gravity = Gravity.CENTER })
        return box
    }

    private fun submit() {
        if (submitting) return
        val text = input.text.toString().trim()
        if (text.isEmpty()) {
            toast("写点什么再发布")
            return
        }
        if (!AuthStore.isLoggedIn(this)) {
            toast("请先登录")
            return
        }
        submitting = true
        publishBtn.text = "发布中…"
        publishBtn.isClickable = false

        executor.execute {
            try {
                // 上传图片
                val urls = ArrayList<String>(pickedUris.size)
                pickedUris.forEach { uri ->
                    val (base64, mime) = uriToBase64(uri)
                    val url = CirclesApi.uploadImage(base64, mime, "pic")
                    urls.add(url)
                }
                val ownerId = AuthStore.email(this).ifBlank { "anonymous" }
                val name = AuthStore.displayName(this).ifBlank { AuthStore.email(this).substringBefore('@') }
                // 正文 → 地点标记 → 资料标记（PlaceStore 负责把地点插到资料标记之前）
                val withLink = LibraryStore.attachLink(text, linkId, linkTitle)
                val content = if (chosen == FOOD_CIRCLE) PlaceStore.attachPlace(withLink, place) else withLink
                CirclesApi.publish(chosen, content, name, ownerId, urls)
                runOnUiThread {
                    submitting = false
                    setResult(RESULT_PUBLISHED)
                    toast("已发布到「$chosen」")
                    finish()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    submitting = false
                    publishBtn.text = "发布"
                    publishBtn.isClickable = true
                    toast("发布失败：${e.message}")
                }
            }
        }
    }

    private fun uriToBase64(uri: Uri): Pair<String, String> {
        val stream = contentResolver.openInputStream(uri)
            ?: throw RuntimeException("无法读取图片")
        val bmp = BitmapFactory.decodeStream(stream)
        stream.close()
        if (bmp == null) throw RuntimeException("图片解码失败")
        // 压缩到合理尺寸，避免 base64 过大
        val maxW = 1600
        val scaled = if (bmp.width > maxW) {
            val h = (bmp.height.toFloat() * maxW / bmp.width).toInt()
            Bitmap.createScaledBitmap(bmp, maxW, h, true)
        } else bmp
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 82, out)
        val mime = contentResolver.getType(uri) ?: "image/jpeg"
        return Pair(android.util.Base64.encodeToString(out.toByteArray(), android.util.Base64.NO_WRAP), mime)
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}

private const val MP = -1
private const val WC = -2
