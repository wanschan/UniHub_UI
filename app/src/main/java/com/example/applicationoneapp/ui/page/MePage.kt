package com.example.applicationoneapp.ui.page

import android.annotation.SuppressLint
import androidx.core.graphics.toColorInt
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.MarginLayoutParams
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.ui.LoginActivity
import com.example.applicationoneapp.ui.widget.PageShell
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.common.Ui.dpF
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.R

/** 「我」：个人信息、功能菜单（设置 / 常见问题 / 更多 / 赞助）、会员卡 */
@SuppressLint("ViewConstructor")
class MePage(
    context: Context,
    private val onSettings: () -> Unit,
    private val onEditGroups: () -> Unit,
    private val onFaq: () -> Unit,
    private val onAbout: () -> Unit,
    private val onPrivacy: () -> Unit,
    private val onContact: () -> Unit,
    private val onSponsor: () -> Unit,
    private val onVip: () -> Unit,
) : PageShell(context) {

    private lateinit var settingsVal: TextView
    private lateinit var moreBlock: LinearLayout
    private lateinit var moreChev: TextView
    private lateinit var avatarView: TextView
    private lateinit var nameView: TextView

    init {
        buildHead()
        setBodyPadding(20f, bottom = 26f, top = 24f)
        buildBody()
    }

    private val dark get() = ThemePrefs.isDark(context)

    fun refreshSettings() {
        if (::settingsVal.isInitialized) {
            settingsVal.text = ThemePrefs.settingsSummary(context)
        }
    }

    /** 进入本页时，头部（头像 / Hello / 昵称 / 邮箱 / 齿轮）从上方降下 */
    fun playHeadEntrance() {
        val row = head.getChildAt(0) ?: return
        row.animate().cancel()
        row.translationY = -dpF(context, 36f)
        row.alpha = 0f
        row.animate()
            .translationY(0f)
            .alpha(1f)
            .setDuration(420)
            .setInterpolator(android.view.animation.PathInterpolator(0.22f, 0.9f, 0.3f, 1f))
            .start()
    }

    private fun buildHead() {
        val ctx = context

        avatarView = TextView(ctx).apply {
            text = AuthStore.initial(ctx)
            textSize = 23f
            gravity = Gravity.CENTER
            setTextColor(if (ThemePrefs.isDark(ctx)) Pal.ink(ctx) else Color.WHITE)
            background = Ui.rounded(ctx, if (ThemePrefs.isDark(ctx)) Ui.color(ctx, R.color.card_2) else "#2C2F34".toColorInt(), 12f)
        }

        nameView = TextView(ctx).apply {
            text = AuthStore.displayName(ctx).ifBlank { "同学" }
            textSize = 23f
            setTextColor(Pal.ink(ctx))
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setPadding(0, ctx.sdpI(3f), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

        val emailView = TextView(ctx).apply {
            text = AuthStore.email(ctx)
            mono(10.5f)
            setTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(0, ctx.sdpI(4f), 0, 0)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }

        addHead(object : LinearLayout(ctx) {
            init {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, ctx.sdpI(6f), 0, ctx.sdpI(4f))
                addView(avatarView, LinearLayout.LayoutParams(ctx.sdpI(54f), ctx.sdpI(54f)))
                addView(LinearLayout(ctx).apply {
                    orientation = VERTICAL
                    setPadding(ctx.sdpI(15f), 0, 0, 0)
                    addView(TextView(ctx).apply {
                        text = "Hello,"
                        mono(13f)
                        letterSpacing = 0.1f
                        setTextColor(Ui.color(ctx, R.color.ink_2))
                    })
                    addView(nameView, LinearLayout.LayoutParams(MP, WC))
                    addView(emailView, LinearLayout.LayoutParams(MP, WC))
                }, LinearLayout.LayoutParams(0, WC, 1f))
                // 右侧齿轮：点开设置
                addView(ImageView(ctx).apply {
                    setImageResource(R.drawable.ic_settings)
                    setColorFilter(Ui.color(ctx, R.color.ink_4), android.graphics.PorterDuff.Mode.SRC_IN)
                    setPadding(ctx.sdpI(8f), ctx.sdpI(8f), ctx.sdpI(4f), ctx.sdpI(8f))
                    isClickable = true
                    setOnClickListener { onSettings() }
                    pressFeedback(0.92f)
                }, LinearLayout.LayoutParams(ctx.sdpI(38f), ctx.sdpI(38f)))
                isClickable = true
                setOnClickListener { rename() }
                pressFeedback(0.985f)
            }
        })
    }

    /** 改用户名：空着保存即恢复默认（按邮箱前缀推导） */
    private fun rename() {
        val ctx = context
        val input = android.widget.EditText(ctx).apply {
            setText(AuthStore.displayName(ctx))
            setSelection(text.length)
            hint = "留空则用邮箱前缀"
            textSize = 16f
            maxLines = 1
            filters = arrayOf(android.text.InputFilter.LengthFilter(16))
            setTextColor(Pal.ink(ctx))
            setHintTextColor(Ui.color(ctx, R.color.ink_3))
            setPadding(ctx.sdpI(4f), ctx.sdpI(10f), ctx.sdpI(4f), ctx.sdpI(10f))
            background = Ui.rounded(ctx, Pal.card(ctx), 12f)
        }
        val wrap = FrameLayout(ctx).apply {
            setPadding(ctx.sdpI(20f), ctx.sdpI(6f), ctx.sdpI(20f), 0)
            addView(input, FrameLayout.LayoutParams(MP, WC))
        }

        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("修改用户名")
            .setMessage("最多 16 个字，随时可以再改。")
            .setView(wrap)
            .setNegativeButton("取消", null)
            .setPositiveButton("保存") { _, _ ->
                AuthStore.setName(ctx, input.text.toString())
                nameView.text = AuthStore.displayName(ctx).ifBlank { "同学" }
                avatarView.text = AuthStore.initial(ctx)
                input.clearFocus()
            }
            .show()
    }

    private fun buildBody() {
        val ctx = context
        val root = bodyContent

        // ---- 功能菜单
        val menu = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.sdpI(16f), 0, ctx.sdpI(16f), 0)
            background = Ui.rounded(ctx, Pal.card(ctx), 22f)
        }
        root.addView(menu, LinearLayout.LayoutParams(MP, WC))

        menu.addView(menuRow(R.drawable.ic_settings, "全局设置", null, "settings") { onSettings() })
        menu.addView(rowDivider())
        menu.addView(menuRow(R.drawable.ic_more_dots, "编辑组", null, null) { onEditGroups() })
        menu.addView(rowDivider())
        menu.addView(menuRow(R.drawable.ic_faq, "常见问题", null, null) { onFaq() })
        menu.addView(rowDivider())
        menu.addView(menuRow(R.drawable.ic_more_dots, "更多", null, "more") { toggleMore() })
        menu.addView(rowDivider())

        // 展开的子项
        moreBlock = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        menu.addView(moreBlock, LinearLayout.LayoutParams(MP, WC))
        moreBlock.addView(subRow("关于 UniHub") { onAbout() })
        moreBlock.addView(subDivider())
        moreBlock.addView(subRow("个人信息收集清单") { onPrivacy() })
        moreBlock.addView(subDivider())
        moreBlock.addView(subRow("联系我们") { onContact() })
        moreBlock.addView(subDivider())

        menu.addView(sponsorRow())
        menu.addView(rowDivider())
        menu.addView(logoutRow())
        refreshSettings()

        // ---- 会员卡
        root.addView(vipCard(), LinearLayout.LayoutParams(MP, ctx.sdpI(158f)).apply {
            topMargin = ctx.sdpI(34f)
        })
    }

    private fun rowDivider(): View = View(context).apply {
        setBackgroundColor(Ui.color(context, R.color.hairline_2))
        layoutParams = LinearLayout.LayoutParams(MP, 1)
    }

    private fun subDivider(): View = View(context).apply {
        setBackgroundColor(Ui.color(context, R.color.hairline))
        layoutParams = LinearLayout.LayoutParams(MP, 1)
    }

    private fun menuRow(iconRes: Int, label: String, value: String?, key: String?, onClick: () -> Unit): View {
        val ctx = context
        val row = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.sdpI(16f), 0, ctx.sdpI(16f))
            isClickable = true
            setOnClickListener { onClick() }
        }
        row.addView(ImageView(ctx).apply {
            setImageResource(iconRes)
            setColorFilter(Pal.ink2(ctx), android.graphics.PorterDuff.Mode.SRC_IN)
        }, LinearLayout.LayoutParams(ctx.sdpI(20f), ctx.sdpI(20f)))
        row.addView(TextView(ctx).apply {
            text = label
            textSize = 15.5f
            setTextColor(Pal.ink(ctx))
            setPadding(ctx.sdpI(11f), 0, ctx.sdpI(8f), 0)
        }, LinearLayout.LayoutParams(0, WC, 1f))
        val valView = TextView(ctx).apply {
            text = value ?: ""
            mono(10.5f)
            setTextColor(Ui.color(ctx, R.color.ink_3))
        }
        row.addView(valView, LinearLayout.LayoutParams(WC, WC))
        if (key == "settings") settingsVal = valView
        val chev = TextView(ctx).apply {
            text = "›"
            textSize = 17f
            setTextColor(Ui.color(ctx, R.color.ink_4))
            setPadding(ctx.sdpI(6f), 0, 0, 0)
        }
        row.addView(chev, LinearLayout.LayoutParams(WC, WC))
        if (key == "more") moreChev = chev
        return row
    }

    private fun subRow(label: String, onClick: () -> Unit): View {
        val ctx = context
        return LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.sdpI(31f), ctx.sdpI(13f), 0, ctx.sdpI(13f))
            isClickable = true
            setOnClickListener { onClick() }
            addView(TextView(ctx).apply {
                text = label
                textSize = 14.5f
                setTextColor(Pal.ink2(ctx))
            }, LinearLayout.LayoutParams(0, WC, 1f))
            addView(TextView(ctx).apply {
                text = "›"
                textSize = 17f
                setTextColor(Ui.color(ctx, R.color.ink_4))
            })
        }
    }

    private fun sponsorRow(): View {
        val ctx = context
        val row = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, ctx.sdpI(16f), 0, ctx.sdpI(16f))
            isClickable = true
            setOnClickListener { onSponsor() }
        }
        row.addView(TextView(ctx).apply {
            text = "♥"
            textSize = 17f
            setTextColor(Pal.accent(ctx))
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(ctx.sdpI(20f), ctx.sdpI(20f)))
        row.addView(TextView(ctx).apply {
            text = "赞助"
            textSize = 15.5f
            setTextColor(Pal.ink(ctx))
            setPadding(ctx.sdpI(11f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, WC, 1f))
        row.addView(TextView(ctx).apply {
            text = "›"
            textSize = 17f
            setTextColor(Ui.color(ctx, R.color.ink_4))
        })
        return row
    }

    private fun logoutRow(): View {
        val ctx = context
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(ctx.sdpI(31f), ctx.sdpI(16f), 0, ctx.sdpI(16f))
            isClickable = true
            setOnClickListener { confirmLogout() }
            addView(TextView(ctx).apply {
                text = "退出登录"
                textSize = 15.5f
                setTextColor(Pal.accent(ctx))
            }, LinearLayout.LayoutParams(0, WC, 1f))
        }
    }

    private fun confirmLogout() {
        val ctx = context
        com.google.android.material.dialog.MaterialAlertDialogBuilder(ctx)
            .setTitle("退出登录")
            .setMessage("退出后需要重新用邮箱验证码登录，本机已有的课表与设置不会删除。")
            .setNegativeButton("取消", null)
            .setPositiveButton("退出") { _, _ ->
                AuthStore.signOut(ctx)
                ctx.startActivity(Intent(ctx, LoginActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                })
                (ctx as? android.app.Activity)?.finish()
            }
            .show()
    }

    private fun toggleMore() {
        val open = moreBlock.visibility != View.VISIBLE
        moreBlock.visibility = if (open) View.VISIBLE else View.GONE
        moreChev.animate().rotation(if (open) 90f else 0f).setDuration(260).start()
        if (open) {
            moreBlock.alpha = 0f
            moreBlock.animate().alpha(1f).setDuration(220).start()
        }
    }

    private fun vipCard(): View {
        val ctx = context
        val radius = 22f

        // 一整片：图片直接当底色（近黑 + 金色等高线），圆角靠 RoundedBitmapDrawable 裁，
        // outline 手工给一份，否则 elevation 的阴影画不出来
        val card = FrameLayout(ctx).apply {
            background = RoundedBitmapDrawableFactory.create(
                ctx.resources,
                BitmapFactory.decodeResource(ctx.resources, R.drawable.vip_contour),
            ).apply {
                cornerRadius = dpF(ctx, radius)
                isFilterBitmap = true
            }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, dpF(ctx, radius))
                }
            }
            elevation = dpF(ctx, 10f)
        }

        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.BOTTOM
            setPadding(ctx.sdpI(20f), ctx.sdpI(20f), ctx.sdpI(20f), ctx.sdpI(18f))
        }
        card.addView(body, FrameLayout.LayoutParams(MP, MP))

        val foot = LinearLayout(ctx).apply {
            orientation = HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        body.addView(foot, LinearLayout.LayoutParams(MP, WC))
        foot.addView(TextView(ctx).apply {
            text = "订阅服务"
            textSize = 12.5f
            setTextColor(Ui.color(ctx, R.color.vip_text_2))
            setLineSpacing(0f, 1.45f)
            setShadowLayer(dpF(ctx, 5f), 0f, dpF(ctx, 1f), 0x59000000)
        }, LinearLayout.LayoutParams(0, WC, 1f))
        foot.addView(TextView(ctx).apply {
            text = "详细信息›"
            textSize = 12.5f
            setTextColor(Ui.color(ctx, R.color.vip_more))
            setShadowLayer(dpF(ctx, 5f), 0f, dpF(ctx, 1f), 0x59000000)
            isClickable = true
            setOnClickListener { onVip() }
        })

        // 价格文字最后加、盖在最上层，相对整张卡居中（不再被底部两行挤到偏上）
        card.addView(TextView(ctx).apply {
            text = "立即订阅 49CNY"
            textSize = 27f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Ui.color(ctx, R.color.vip_text))
            gravity = Gravity.CENTER
            // 图片上有细线穿过去，给标题一点压暗的底，保证白字压得住
            setShadowLayer(dpF(ctx, 6f), 0f, dpF(ctx, 1f), 0x66000000)
            // 自身不消费触摸，保证下方「详细信息›」仍可点
            isClickable = false
        }, FrameLayout.LayoutParams(MP, MP, Gravity.CENTER))
        return card
    }
}

// 布局常量（避免与 import 的同名符号冲突）
// -1 / -2 即 MATCH_PARENT / WRAP_CONTENT，写成字面量才能声明成 const
private const val MP = -1
private const val WC = -2
