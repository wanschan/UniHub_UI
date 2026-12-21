package com.example.applicationoneapp.ui.widget

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.data.ProfileApi
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/** 头像选图 → 压缩 → 上传 Supabase → 写 profiles → 本地缓存，一条龙。 */
object AvatarEditor {

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    /** 读相册选中的图，等比缩到最长边 512px 后转 JPEG base64。 */
    fun encode(context: Context, uri: Uri, maxSide: Int = 512): String {
        val src = BitmapFactory.decodeStream(context.contentResolver.openInputStream(uri))
            ?: throw RuntimeException("无法读取图片")
        val scale = minOf(1f, maxSide.toFloat() / maxOf(src.width, src.height))
        val bmp = if (scale >= 1f) {
            src
        } else {
            Bitmap.createScaledBitmap(
                src,
                maxOf(1, (src.width * scale).toInt()),
                maxOf(1, (src.height * scale).toInt()),
                true,
            )
        }
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
        if (bmp !== src) bmp.recycle()
        src.recycle()
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    /** 上传并保存；回调切回主线程。 */
    fun uploadAndSave(
        context: Context,
        base64: String,
        ownerId: String,
        displayName: String,
        onDone: (String) -> Unit,
        onError: (String) -> Unit,
    ) {
        executor.execute {
            try {
                val url = ProfileApi.uploadAvatar(base64, "image/jpeg", ownerId)
                ProfileApi.save(ownerId, displayName, url)
                AuthStore.setAvatarUrl(context.applicationContext, url)
                main.post { onDone(url) }
            } catch (e: Exception) {
                main.post { onError(e.message ?: "上传失败") }
            }
        }
    }

    /** 恢复默认头像：服务端 avatar_url 置空，本地缓存同步清空。 */
    fun clear(
        context: Context,
        ownerId: String,
        displayName: String,
        onDone: () -> Unit,
        onError: (String) -> Unit,
    ) {
        executor.execute {
            try {
                ProfileApi.save(ownerId, displayName, "")
                AuthStore.setAvatarUrl(context.applicationContext, "")
                main.post { onDone() }
            } catch (e: Exception) {
                main.post { onError(e.message ?: "恢复失败") }
            }
        }
    }
}
