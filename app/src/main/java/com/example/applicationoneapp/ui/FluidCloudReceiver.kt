package com.example.applicationoneapp.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import com.example.applicationoneapp.data.FluidCloud

/** 通知栏卡片的按钮 / 定时刷新广播处理器 */
class FluidCloudReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            FluidCloudNotifier.ACTION_TICK -> FluidCloudNotifier.refreshIfOn(context)

            FluidCloudNotifier.ACTION_DND -> {
                if (!FluidCloud.dndGranted(context)) {
                    Toast.makeText(context, "请先为 UniHub 开启「免打扰」访问权限", Toast.LENGTH_LONG).show()
                    runCatching {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                            context.startActivity(
                                Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        }
                    }
                    return
                }
                val turnOn = !FluidCloud.dndOn(context)
                FluidCloud.setDnd(context, turnOn)
                    .onSuccess {
                        Toast.makeText(
                            context,
                            if (turnOn) "已开启免打扰" else "已关闭免打扰",
                            Toast.LENGTH_SHORT,
                        ).show()
                        FluidCloudNotifier.refreshIfOn(context)
                    }
                    .onFailure {
                        Toast.makeText(context, "切换失败：${it.message ?: "未知错误"}", Toast.LENGTH_SHORT).show()
                    }
            }
        }
    }
}
