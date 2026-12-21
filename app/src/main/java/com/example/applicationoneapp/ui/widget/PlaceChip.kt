package com.example.applicationoneapp.ui.widget

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono

/** 动态里的地点标签（仿话题标签样式）：📍 + 地点名。onClick 为空时纯展示。 */
fun placeChip(context: Context, place: String, onClick: (() -> Unit)? = null): View {
    val chip = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(Ui.dpF(context, 10f).toInt(), Ui.dpF(context, 5f).toInt(), Ui.dpF(context, 10f).toInt(), Ui.dpF(context, 5f).toInt())
        background = Ui.rounded(context, Ui.color(context, R.color.tint_clay_bg), 999f)
        if (onClick != null) {
            isClickable = true
            setOnClickListener { onClick() }
            pressFeedback(0.94f)
        }
    }
    chip.addView(ImageView(context).apply {
        setImageResource(R.drawable.ic_tool_map)
        setColorFilter(Ui.color(context, R.color.tint_clay_fg), android.graphics.PorterDuff.Mode.SRC_IN)
    }, LinearLayout.LayoutParams(Ui.dpF(context, 13f).toInt(), Ui.dpF(context, 13f).toInt()))
    chip.addView(TextView(context).apply {
        text = place
        mono(11.5f, Ui.color(context, R.color.tint_clay_fg))
        setPadding(Ui.dpF(context, 5f).toInt(), 0, 0, 0)
        maxLines = 1
        ellipsize = android.text.TextUtils.TruncateAt.END
    })
    return chip
}
