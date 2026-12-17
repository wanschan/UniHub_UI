package com.example.applicationoneapp.ui.widget

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.example.applicationoneapp.common.Ui.dpF

/**
 * 屏幕四周的彩色跑马灯（ColorOS 16 召唤 AI 的「流光边框」效果）。
 *
 * 做法：沿屏幕整圈画圆角矩形描边，着色用 SweepGradient（一圈彩虹），
 * 每帧旋转 shader 的局部矩阵 → 颜色就绕着屏幕边缘跑起来。
 * 光晕用多层不同宽度、不同透明度的描边叠加模拟（硬件加速可靠，不需要 BlurMaskFilter 软件层）。
 *
 * 入场 [startReveal] 从四周向内显现：描边框从屏幕外缘略大一圈收缩到贴边，
 * 同时逐层亮起，视觉上是「从周围浮出」而不是「从上往下刷下来」。
 * 只负责画，不消费触摸。
 */
class AuroraEdgeView(context: Context) : View(context) {

    private val ringColors = intArrayOf(
        0xFFFF4D6D.toInt(), // 粉红
        0xFFFF9A3C.toInt(), // 橙
        0xFFFFE45E.toInt(), // 黄
        0xFF5BE49B.toInt(), // 绿
        0xFF3AD6FF.toInt(), // 青
        0xFF4D7CFF.toInt(), // 蓝
        0xFFB06BFF.toInt(), // 紫
        0xFFFF4D6D.toInt(), // 回到粉红，首尾同色循环无缝
    )
    private val ringPositions = floatArrayOf(0f, 1f / 7f, 2f / 7f, 3f / 7f, 4f / 7f, 5f / 7f, 6f / 7f, 1f)

    /** 从外到内：宽而淡的光晕 → 窄而亮的芯线 */
    private val layerSpecs = arrayOf(
        32f to 0.09f,
        22f to 0.15f,
        14f to 0.26f,
        8f to 0.42f,
        4f to 0.68f,
        2.2f to 1.0f,
    )

    private val paints: List<Paint>
    /** 每一层的基础 alpha（0..255），入场时按 reveal 比例点亮 */
    private val baseAlphas: IntArray
    private val rect = RectF()
    private val drawRect = RectF()
    private val matrix = Matrix()
    private var shader: SweepGradient? = null
    private var angle = 0f

    private var inset = 0f
    private var cornerRadius = 0f

    /** 入场显现进度 0（屏幕外、全暗）→ 1（贴边、全亮） */
    private var reveal = 0f
    private var revealAnim: ValueAnimator? = null

    private val spin = ValueAnimator.ofFloat(0f, 360f).apply {
        duration = 5600L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            angle = it.animatedValue as Float
            invalidate()
        }
    }

    init {
        setWillNotDraw(false)
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO

        baseAlphas = IntArray(layerSpecs.size)
        paints = layerSpecs.mapIndexed { index, (widthDp, alpha) ->
            val a = (255f * alpha).toInt().coerceIn(0, 255)
            baseAlphas[index] = a
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = dpF(context, widthDp)
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                this.alpha = a
            }
        }
        inset = dpF(context, 1.5f)
        cornerRadius = dpF(context, 28f)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rect.set(inset, inset, (w - inset).coerceAtLeast(inset), (h - inset).coerceAtLeast(inset))
        val cx = w / 2f
        val cy = h / 2f
        val s = SweepGradient(cx, cy, ringColors, ringPositions)
        shader = s
        paints.forEach { it.shader = s }
        applyRotation()
    }

    private fun applyRotation() {
        val s = shader ?: return
        matrix.setRotate(angle, width / 2f, height / 2f)
        s.setLocalMatrix(matrix)
    }

    /**
     * 从四周向屏幕内显现：描边框从略大一圈（大半在屏幕外）收缩到贴边，
     * 同时逐层点亮。重复调用会从头开始，便于「新对话」后重播。
     */
    fun startReveal(duration: Long = 920L) {
        revealAnim?.cancel()
        reveal = 0f
        revealAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = DecelerateInterpolator(1.5f)
            addUpdateListener {
                reveal = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (width <= 0 || height <= 0 || shader == null || reveal <= 0f) return
        applyRotation()

        // 描边框从屏幕外缘收缩进来：reveal=0 时比屏幕大 7%，reveal=1 时贴边
        val grow = (1f - reveal) * 0.07f
        val cx = width / 2f
        val cy = height / 2f
        val hw = rect.width() / 2f * (1f + grow)
        val hh = rect.height() / 2f * (1f + grow)
        drawRect.set(cx - hw, cy - hh, cx + hw, cy + hh)

        // 逐层点亮：外圈光晕先于内芯一点点出现，浮出感更明显
        for (i in paints.indices) {
            val layerReveal = (reveal - i * 0.03f).coerceIn(0f, 1f)
            val p = paints[i]
            p.alpha = (baseAlphas[i] * layerReveal).toInt().coerceIn(0, 255)
            if (p.alpha > 0) {
                canvas.drawRoundRect(drawRect, cornerRadius, cornerRadius, p)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (!spin.isStarted) spin.start()
    }

    override fun onDetachedFromWindow() {
        revealAnim?.cancel()
        spin.cancel()
        super.onDetachedFromWindow()
    }
}
