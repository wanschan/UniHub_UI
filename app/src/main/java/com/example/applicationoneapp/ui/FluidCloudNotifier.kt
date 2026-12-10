package com.example.applicationoneapp.ui

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.SystemClock
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.applicationoneapp.R
import com.example.applicationoneapp.data.FluidCloud

/**
 * 把课程表流体云推到系统下拉通知栏。
 *
 * 这是标准 Android 能做到的最接近「系统流体云」的形态：
 * 一条 ongoing 通知 + 自定义 RemoteViews 卡片，能下拉展开、点开回页面、
 * 点通知里的按钮切 DND，倒计时靠 AlarmManager 每分钟重发通知刷新。
 * 它进的是通知栏，不是厂商 SystemUI 那颗真·灵动岛胶囊（那个要白名单 SDK）。
 */
object FluidCloudNotifier {

    const val CHANNEL_ID = "fluid_cloud"
    const val NOTIFICATION_ID = 20261210
    const val ACTION_DND = "com.example.applicationoneapp.fluidcloud.DND"
    const val ACTION_TICK = "com.example.applicationoneapp.fluidcloud.TICK"

    private const val SP = "fluid_cloud_notify"
    private const val KEY_ON = "on"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(SP, Context.MODE_PRIVATE)
    fun isOn(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_ON, false)
    private fun setOn(ctx: Context, on: Boolean) {
        sp(ctx).edit().putBoolean(KEY_ON, on).apply()
    }

    fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                ctx, android.Manifest.permission.POST_NOTIFICATIONS
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED

    fun createChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "课程表流体云", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "下一节课的时间地点与上课倒计时"
                setSound(null, null)
                enableVibration(false)
            }
        )
    }

    /** 推送（或刷新）通知栏卡片 */
    @SuppressLint("MissingPermission")
    fun push(ctx: Context) {
        if (!canPost(ctx)) return
        createChannel(ctx)
        val s = FluidCloud.snapshot(ctx)

        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_fluid)
            .setContentTitle("课程表流体云")
            .setContentText("${s.course} · ${s.countdown}")
            .setContentIntent(openIntent(ctx))
            .setCustomContentView(buildViews(ctx, s))
            .setCustomBigContentView(buildViews(ctx, s))
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, notification) }
        setOn(ctx, true)
        scheduleTick(ctx)
    }

    fun cancel(ctx: Context) {
        NotificationManagerCompat.from(ctx).cancel(NOTIFICATION_ID)
        setOn(ctx, false)
        cancelTick(ctx)
    }

    /** 闹钟/回到页面时调：只在本插件确实推过通知的前提下刷新 */
    fun refreshIfOn(ctx: Context) {
        if (isOn(ctx)) push(ctx)
    }

    private fun buildViews(ctx: Context, s: FluidCloud.Snapshot): RemoteViews =
        RemoteViews(ctx.packageName, R.layout.notification_fluid_cloud).apply {
            setTextViewText(R.id.fc_time, s.time)
            setTextViewText(R.id.fc_place, s.place)
            setTextViewText(R.id.fc_course, s.course)
            setTextViewText(R.id.fc_countdown, s.countdown)
            setTextViewText(R.id.fc_dnd, if (s.dndOn) "关闭免打扰" else "开启免打扰")
            setTextColor(
                R.id.fc_dnd,
                if (s.dndOn) Color.WHITE else Color.parseColor("#FFE8663A")
            )
            setOnClickPendingIntent(R.id.fc_dnd, dndIntent(ctx))
        }

    private fun flags(): Int =
        PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0

    private fun openIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 10,
        Intent(ctx, DevTestActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        flags(),
    )

    private fun dndIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 11, Intent(ACTION_DND).setPackage(ctx.packageName), flags(),
    )

    private fun tickIntent(ctx: Context): PendingIntent = PendingIntent.getBroadcast(
        ctx, 12, Intent(ACTION_TICK).setPackage(ctx.packageName), flags(),
    )

    private fun scheduleTick(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.setInexactRepeating(
            AlarmManager.ELAPSED_REALTIME,
            SystemClock.elapsedRealtime() + 60_000L,
            60_000L,
            tickIntent(ctx),
        )
    }

    private fun cancelTick(ctx: Context) {
        ctx.getSystemService(AlarmManager::class.java).cancel(tickIntent(ctx))
    }
}
