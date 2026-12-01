package com.guardian.devicecontrol.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log

/**
 * BootCompletedReceiver enforces anti-tamper policies immediately upon system restart.
 */
class BootCompletedReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "BootCompletedReceiver"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            Log.i(TAG, "Device boot completed. Re-enforcing anti-tamper guardian policies.")
            AdminReceiver.enforceAntiTamperPolicies(context)
            DailyWellbeingReceiver.scheduleDailyNotification(context)
        }
    }
}
