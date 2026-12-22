package com.example.applicationoneapp.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 通知栏卡片的每分钟刷新广播处理器 */
class FluidCloudReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == FluidCloudNotifier.ACTION_TICK) {
            FluidCloudNotifier.refreshIfOn(context)
        }
    }
}
