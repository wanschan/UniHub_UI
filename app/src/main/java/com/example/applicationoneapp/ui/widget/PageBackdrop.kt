package com.example.applicationoneapp.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.drawable.Drawable
import com.example.applicationoneapp.common.ThemePrefs
import com.example.applicationoneapp.common.Ui.dpF

/**
 * 主界面底纹：冷灰渐变 + 细斜线 + 两处柔光。
 *
 * 只给 MainActivity 的根容器用一次，四个 Tab 的纸面保持透明，
 * 这样切页平移动画时底纹是连贯的一整块，不会在 head/sheet 交界处断层。
 */
class PageBackdrop(context: Context) : Drawable() {

    private val dark = ThemePrefs.isDark(context)
    private val base = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dpF(context, 0.7f).coerceAtLeast(0.6f)
    }
    private val gap = dpF(context, 30f)

    override fun draw(canvas: Canvas) {
        val w = bounds.width().toFloat()
        val h = bounds.height().toFloat()
        if (w <= 0f || h <= 0f) return

        // 1) 底：从左上到右下的三段冷灰渐变
        base.shader = LinearGradient(
            0f, 0f, w * 0.35f, h,
            if (dark) intArrayOf(0xFF171A21.toInt(), 0xFF12151B.toInt(), 0xFF090B0F.toInt())
            else intArrayOf(0xFFF8F9FB.toInt(), 0xFFEFF1F5.toInt(), 0xFFE2E5EB.toInt()),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(bounds, base)

        // 2) 斜向细线：左下 → 右上，整屏铺满，很淡，只用来破掉纯色的平
        line.color = if (dark) 0x12FFFFFF.toInt() else 0x164A5568.toInt()
        var x = -h
        while (x < w + h) {
            canvas.drawLine(x, h, x + h, 0f, line)
            x += gap
        }

        // 3) 柔光：右上角偏白、左下角偏灰，给平面一点呼吸感
        glow.shader = RadialGradient(
            w * 0.92f, h * 0.04f, maxOf(w, h) * 0.72f,
            if (dark) intArrayOf(0x12FFFFFF, 0x00FFFFFF)
            else intArrayOf(0x50FFFFFF, 0x00FFFFFF),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(bounds, glow)

        glow.shader = RadialGradient(
            w * 0.05f, h * 0.98f, maxOf(w, h) * 0.60f,
            if (dark) intArrayOf(0x0A000000, 0x00000000)
            else intArrayOf(0x140A1F2E.toInt(), 0x00000000),
            floatArrayOf(0f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(bounds, glow)

        glow.shader = null
        base.shader = null
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(colorFilter: ColorFilter?) {}

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}
