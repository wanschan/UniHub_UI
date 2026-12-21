package com.example.applicationoneapp.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Outline
import android.graphics.Typeface
import android.util.LruCache
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Ui
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * 圆形头像：有自定义头像就显示网络图，没有就退回「首字 + 稳定配色」占位。
 * 图片带进程内 LruCache，同一次动态流里同一作者只下载一次。
 */
class AvatarView(context: Context) : FrameLayout(context) {

    private val letter = TextView(context)
    private val image = ImageView(context)
    private var loadToken = 0

    private val palette = listOf(
        R.color.tint_blue_bg to R.color.tint_blue_fg,
        R.color.tint_rose_bg to R.color.tint_rose_fg,
        R.color.tint_clay_bg to R.color.tint_clay_fg,
        R.color.tint_sand_bg to R.color.tint_sand_fg,
        R.color.tint_purple_bg to R.color.tint_purple_fg,
        R.color.tint_sage_bg to R.color.tint_sage_fg,
    )

    init {
        letter.gravity = Gravity.CENTER
        letter.typeface = Typeface.create("sans-serif", Typeface.BOLD)
        letter.textSize = 15f
        addView(letter, LayoutParams(-1, -1))

        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.clipToOutline = true
        image.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, minOf(view.width, view.height) / 2f)
            }
        }
        addView(image, LayoutParams(-1, -1))
        image.visibility = GONE
    }

    /** 绑定头像；[url] 为空或加载失败时显示首字占位。[textSizeSp] 只影响占位字。 */
    fun bind(ownerId: String, name: String, url: String, textSizeSp: Float = 15f) {
        val pair = palette[(ownerId.hashCode() and Int.MAX_VALUE) % palette.size]
        letter.text = name.trim().take(1).uppercase().ifBlank { "?" }
        letter.textSize = textSizeSp
        letter.setTextColor(Ui.color(context, pair.second))
        letter.background = Ui.oval(Ui.color(context, pair.first))

        val token = ++loadToken
        val cached = if (url.isBlank()) null else cache.get(url)
        if (cached != null) {
            image.setImageBitmap(cached)
            image.visibility = VISIBLE
            letter.visibility = GONE
            return
        }
        image.setImageBitmap(null)
        image.visibility = GONE
        letter.visibility = VISIBLE
        if (url.isBlank()) return

        executor.execute {
            val bmp = runCatching {
                cache.get(url) ?: download(url).also { if (it != null) cache.put(url, it) }
            }.getOrNull()
            post {
                if (token != loadToken) return@post
                if (bmp != null) {
                    image.setImageBitmap(bmp)
                    image.visibility = VISIBLE
                    letter.visibility = GONE
                }
            }
        }
    }

    companion object {
        private val cache = object : LruCache<String, Bitmap>(16 * 1024 * 1024) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
        }
        private val executor = Executors.newFixedThreadPool(2)

        private fun download(url: String): Bitmap? {
            val conn = URL(url).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.instanceFollowRedirects = true
            return try {
                BitmapFactory.decodeStream(conn.inputStream)
            } catch (e: Exception) {
                null
            } finally {
                conn.disconnect()
            }
        }
    }
}
