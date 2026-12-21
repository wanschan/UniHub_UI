package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.example.applicationoneapp.R
import com.example.applicationoneapp.auth.AuthStore
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.data.CirclesApi
import com.example.applicationoneapp.data.LibraryStore
import com.example.applicationoneapp.data.PlaceStore
import com.example.applicationoneapp.data.ProfileApi
import com.example.applicationoneapp.ui.widget.AvatarEditor
import com.example.applicationoneapp.ui.widget.AvatarView
import com.example.applicationoneapp.ui.widget.placeChip
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 发帖人主页：头像 + 用户名 + TA 发表的全部动态。
 * 从圈子流 / 动态详情的作者行进入；本人可从这里换头像。
 */
class UserProfileActivity : BasePageActivity() {

    companion object {
        const val EXTRA_OWNER_ID = "owner_id"
        const val EXTRA_AUTHOR_NAME = "author_name"
        const val EXTRA_AVATAR_URL = "avatar_url"
    }

    private lateinit var ownerId: String
    private var name: String = "同学"
    private var avatarUrl: String = ""
    private val isMe: Boolean get() = ownerId == (AuthStore.email(this).ifBlank { "anonymous" })

    private lateinit var avatarView: AvatarView
    private lateinit var nameView: TextView
    private lateinit var countView: TextView
    private lateinit var postsBox: LinearLayout

    private val executor = Executors.newSingleThreadExecutor()
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private val pickAvatar = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        toast("正在上传头像…")
        try {
            val b64 = AvatarEditor.encode(this, uri)
            AvatarEditor.uploadAndSave(
                context = this,
                base64 = b64,
                ownerId = ownerId,
                displayName = name,
                onDone = { url ->
                    avatarUrl = url
                    avatarView.bind(ownerId, name, url, 24f)
                    toast("头像已更新")
                },
                onError = { toast("上传失败：$it") },
            )
        } catch (e: Exception) {
            toast("读取失败：${e.message}")
        }
    }

    /**
     * 必须早于 super.onCreate：BasePageActivity 在 buildHeader() 里就会调 pageSubtitle() /
     * headerActionLabel()，两者都读 isMe → ownerId。若在 buildContent() 里才赋值，
     * 这里会抛 UninitializedPropertyAccessException 直接闪退。
     */
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        ownerId = intent.getStringExtra(EXTRA_OWNER_ID).orEmpty()
        name = intent.getStringExtra(EXTRA_AUTHOR_NAME)?.takeIf { it.isNotBlank() } ?: "同学"
        avatarUrl = intent.getStringExtra(EXTRA_AVATAR_URL).orEmpty()
        super.onCreate(savedInstanceState)
    }

    override fun pageTitle(): String = "个人主页"

    override fun pageSubtitle(): String = if (isMe) "我的圈子动态" else "TA 的圈子动态"

    override fun headerActionLabel(): String? = if (isMe) "换头像" else null

    override fun onHeaderAction() = showAvatarMenu()

    override fun buildContent(container: LinearLayout) {
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(sdpI(18f), sdpI(16f), sdpI(18f), sdpI(16f))
            background = if (dark) {
                Ui.rounded(this@UserProfileActivity, Ui.color(this@UserProfileActivity, R.color.card), 18f)
            } else {
                Ui.rounded(this@UserProfileActivity, android.graphics.Color.WHITE, 18f)
            }
        }
        container.addView(head, LinearLayout.LayoutParams(MP, WC))

        avatarView = AvatarView(this).apply { bind(ownerId, name, avatarUrl, 24f) }
        head.addView(avatarView, LinearLayout.LayoutParams(sdpI(68f), sdpI(68f)))
        avatarView.setOnClickListener { if (isMe) showAvatarMenu() }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(14f), 0, 0, 0)
        }
        head.addView(col, LinearLayout.LayoutParams(0, WC, 1f))

        nameView = TextView(this).apply {
            text = name
            textSize = 21f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            setTextColor(Pal.ink(this@UserProfileActivity))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        col.addView(nameView, LinearLayout.LayoutParams(MP, WC))

        countView = TextView(this).apply {
            text = "正在加载动态…"
            mono(11f)
            setTextColor(Pal.ink3(this@UserProfileActivity))
            setPadding(0, sdpI(6f), 0, 0)
        }
        col.addView(countView, LinearLayout.LayoutParams(MP, WC))

        if (isMe) {
            col.addView(TextView(this).apply {
                text = "这是我"
                textSize = 10.5f
                setTextColor(Ui.color(this@UserProfileActivity, R.color.tint_blue_fg))
                background = Ui.rounded(this@UserProfileActivity, Ui.color(this@UserProfileActivity, R.color.tint_blue_bg), 999f)
                setPadding(sdpI(8f), sdpI(3f), sdpI(8f), sdpI(3f))
            }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(6f) })
        }

        postsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(
            postsBox,
            LinearLayout.LayoutParams(MP, WC).apply { topMargin = sdpI(22f) },
        )
    }

    /** 从详情页返回后重新拉一次，点赞 / 删除状态跟着更新 */
    override fun onResume() {
        super.onResume()
        if (::postsBox.isInitialized) load()
    }

    private fun showAvatarMenu() {
        com.google.android.material.dialog.MaterialAlertDialogBuilder(this)
            .setTitle("设置头像")
            .setItems(arrayOf("从相册选择", "恢复默认头像")) { _, which ->
                when (which) {
                    0 -> pickAvatar.launch("image/*")
                    1 -> AvatarEditor.clear(
                        context = this,
                        ownerId = ownerId,
                        displayName = name,
                        onDone = {
                            avatarUrl = ""
                            avatarView.bind(ownerId, name, "", 24f)
                            toast("已恢复默认头像")
                        },
                        onError = { toast("恢复失败：$it") },
                    )
                }
            }
            .show()
    }

    private fun load() {
        executor.execute {
            val profile = runCatching { ProfileApi.get(ownerId) }.getOrNull()
            val posts = runCatching { CirclesApi.listPostsByOwner(ownerId) }.getOrElse { emptyList() }
            main.post {
                if (profile != null) {
                    if (profile.displayName.isNotBlank()) {
                        name = profile.displayName
                        nameView.text = name
                        updateSubtitle("${name} 的圈子动态")
                    }
                    avatarUrl = profile.avatarUrl
                    avatarView.bind(ownerId, name, avatarUrl, 24f)
                }
                render(posts)
            }
        }
    }

    private fun render(posts: List<CirclesApi.RemotePost>) {
        postsBox.removeAllViews()
        countView.text = "共 ${posts.size} 条动态"
        if (posts.isEmpty()) {
            postsBox.addView(TextView(this).apply {
                text = "还没有发表过动态"
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(Pal.ink3(this@UserProfileActivity))
                setPadding(0, sdpI(40f), 0, sdpI(40f))
            }, LinearLayout.LayoutParams(MP, WC))
            return
        }
        posts.forEach { p ->
            postsBox.addView(postCard(p), LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = sdpI(10f) })
        }
    }

    @SuppressLint("ViewConstructor")
    private fun postCard(p: CirclesApi.RemotePost): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(15f), sdpI(14f), sdpI(15f), sdpI(14f))
            background = Ui.rounded(this@UserProfileActivity, Pal.card(this@UserProfileActivity), 18f)
            isClickable = true
            setOnClickListener { openDetail(p) }
            pressFeedback(0.98f)
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        card.addView(top, LinearLayout.LayoutParams(MP, WC).apply { bottomMargin = sdpI(9f) })
        top.addView(AvatarView(this).apply { bind(p.ownerId, name, p.authorAvatar, 12f) },
            LinearLayout.LayoutParams(sdpI(30f), sdpI(30f)))
        top.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(9f), 0, 0, 0)
            addView(TextView(this@UserProfileActivity).apply {
                text = name
                textSize = 13.5f
                typeface = Typeface.create("sans-serif", Typeface.BOLD)
                setTextColor(Pal.ink(this@UserProfileActivity))
            })
            addView(TextView(this@UserProfileActivity).apply {
                text = friendlyTime(p.createdAt)
                mono(10f)
                setTextColor(Pal.ink3(this@UserProfileActivity))
                setPadding(0, sdpI(2f), 0, 0)
            })
        }, LinearLayout.LayoutParams(0, WC, 1f))

        val linked = LibraryStore.splitLink(p.content)
        val placed = PlaceStore.splitPlace(linked.body)
        card.addView(TextView(this).apply {
            text = placed.body
            textSize = 14.5f
            setTextColor(Pal.ink2(this@UserProfileActivity))
            setLineSpacing(0f, 1.55f)
        }, LinearLayout.LayoutParams(MP, WC))

        if (placed.place.isNotEmpty()) {
            card.addView(placeChip(this, placed.place), LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(9f) })
        }

        if (p.images.isNotEmpty()) {
            val img = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = Ui.rounded(this@UserProfileActivity, Ui.color(this@UserProfileActivity, R.color.seg_track), 12f)
                clipToOutline = true
            }
            card.addView(img, LinearLayout.LayoutParams(MP, sdpI(140f)).apply { topMargin = sdpI(10f) })
            loadImage(p.images[0], img)
        }

        card.addView(TextView(this).apply {
            text = p.circle
            textSize = 10.5f
            setPadding(sdpI(9f), sdpI(4f), sdpI(9f), sdpI(4f))
            setTextColor(Ui.color(this@UserProfileActivity, R.color.tint_blue_fg))
            background = Ui.rounded(this@UserProfileActivity, Ui.color(this@UserProfileActivity, R.color.tint_blue_bg), 999f)
        }, LinearLayout.LayoutParams(WC, WC).apply { topMargin = sdpI(11f) })

        return card
    }

    private fun loadImage(url: String, target: ImageView) {
        executor.execute {
            val bmp = try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 10_000
                conn.readTimeout = 15_000
                conn.instanceFollowRedirects = true
                val b = BitmapFactory.decodeStream(conn.inputStream)
                conn.disconnect()
                b
            } catch (e: Exception) {
                null
            }
            if (bmp != null) target.post { target.setImageBitmap(bmp) }
        }
    }

    private fun openDetail(p: CirclesApi.RemotePost) {
        val json = JSONObject().apply {
            put("id", p.id)
            put("circle", p.circle)
            put("authorName", p.authorName)
            put("ownerId", p.ownerId)
            put("content", p.content)
            put("images", JSONArray(p.images))
            put("likeCount", p.likeCount)
            put("commentCount", p.commentCount)
            put("likedByMe", p.likedByMe)
            put("createdAt", p.createdAt)
            put("authorAvatar", p.authorAvatar)
        }
        startActivity(Intent(this, PostDetailActivity::class.java).apply {
            putExtra(PostDetailActivity.EXTRA_POST, json.toString())
        })
        overridePendingTransition(R.anim.route_in, R.anim.route_out)
    }

    private fun friendlyTime(iso: String): String {
        if (iso.isBlank()) return ""
        return try {
            val t = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US)
                .parse(iso.substringBefore('.').replace("Z", "")) ?: return ""
            val diff = System.currentTimeMillis() - t.time
            when {
                diff < 60_000 -> "刚刚"
                diff < 3_600_000 -> "${diff / 60_000} 分钟前"
                diff < 86_400_000 -> "${diff / 3_600_000} 小时前"
                else -> SimpleDateFormat("M月d日", Locale.CHINA).format(t)
            }
        } catch (e: Exception) {
            ""
        }
    }
}

private const val MP = -1
private const val WC = -2
