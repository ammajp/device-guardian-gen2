package com.guardian.devicecontrol.receiver

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import com.guardian.devicecontrol.R
import com.guardian.devicecontrol.ui.AdminDashboardActivity
import java.util.Calendar

/**
 * DailyWellbeingReceiver sends an automated notification every day at 11:00 PM (23:00)
 * guiding the user on sleep hygiene, mental tranquility, digital detox, and personal perfection.
 */
class DailyWellbeingReceiver : BroadcastReceiver() {

    companion object {
        private const val TAG = "DailyWellbeingReceiver"
        private const val CHANNEL_ID = "guardian_wellbeing_channel"
        private const val NOTIFICATION_ID = 8801
        private const val REQUEST_CODE = 8802

        const val ACTION_SCHEDULE_WELLBEING = "com.guardian.devicecontrol.ACTION_SCHEDULE_WELLBEING"
        const val ACTION_FIRE_WELLBEING = "com.guardian.devicecontrol.ACTION_FIRE_WELLBEING"

        private val WELLBEING_MESSAGES = listOf(
            Pair(
                "🌟 11:00 PM Protocol: Sleep & Cognitive Restoration",
                "Power down all digital screens. Slow-wave delta sleep is the biological foundation of razor-sharp mental focus, emotional mastery, and physical recovery. Disconnect to recharge."
            ),
            Pair(
                "🎯 Daily Mastery & Reflection",
                "Perfection is built on consistency. Take 5 minutes to review today's wins and lessons. Quiet your mind, let go of digital feeds, and prepare for tomorrow's excellence."
            ),
            Pair(
                "🛡️ Digital Detox & Dopamine Reset",
                "Your mind deserves tranquility tonight. Late-night browsing scatters attention and depletes dopamine. Guard your sleep schedule as fiercely as your goals."
            ),
            Pair(
                "🧘 Nightly Mindfulness & Clarity",
                "Silence notifications. Breathe deeply, reflect on your higher purpose, and embrace peaceful rest. True peak performers win their mornings the night before."
            ),
            Pair(
                "🌌 Circadian Alignment & Deep Rest",
                "Allow your brain to detoxify and consolidate memory during restful slumber. Unplug from the world and wake up energized, focused, and unstoppable."
            )
        )

        /**
         * Schedules the daily 11:00 PM notification using Android AlarmManager.
         */
        fun scheduleDailyNotification(context: Context) {
            val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

            val intent = Intent(context, DailyWellbeingReceiver::class.java).apply {
                action = ACTION_FIRE_WELLBEING
            }

            val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }

            val pendingIntent = PendingIntent.getBroadcast(
                context,
                REQUEST_CODE,
                intent,
                flags
            )

            val calendar = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)

                // If 11:00 PM has already passed today, schedule for 11:00 PM tomorrow
                if (timeInMillis <= System.currentTimeMillis()) {
                    add(Calendar.DAY_OF_YEAR, 1)
                }
            }

            val targetTime = calendar.timeInMillis
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        targetTime,
                        pendingIntent
                    )
                } else {
                    alarmManager.setExact(
                        AlarmManager.RTC_WAKEUP,
                        targetTime,
                        pendingIntent
                    )
                }
                Log.i(TAG, "Wellbeing notification scheduled for: ${calendar.time}")
            } catch (e: Exception) {
                Log.e(TAG, "Error scheduling wellbeing alarm", e)
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "DailyWellbeingReceiver triggered with action: ${intent.action}")

        // 1. Post the 11:00 PM wellbeing notification
        postWellbeingNotification(context)

        // 2. Schedule the next day's 11:00 PM alarm
        scheduleDailyNotification(context)
    }

    private fun postWellbeingNotification(context: Context) {
        val notificationManager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        // Create notification channel if on Android O+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Daily Wellbeing & Life Mastery",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Nightly 11:00 PM notifications for digital detox, mindfulness, and restorative sleep."
                enableLights(true)
                lightColor = Color.parseColor("#38BDF8")
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(channel)
        }

        // Select a message index based on day of month
        val dayOfMonth = Calendar.getInstance().get(Calendar.DAY_OF_MONTH)
        val selectedMessage = WELLBEING_MESSAGES[dayOfMonth % WELLBEING_MESSAGES.size]

        val dashboardIntent = Intent(context, AdminDashboardActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }

        val pFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        val pendingIntent = PendingIntent.getActivity(context, 8803, dashboardIntent, pFlags)

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield_alert)
            .setContentTitle(selectedMessage.first)
            .setContentText(selectedMessage.second)
            .setStyle(NotificationCompat.BigTextStyle().bigText(selectedMessage.second))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setColor(Color.parseColor("#38BDF8"))
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        notificationManager.notify(NOTIFICATION_ID, notification)
        Log.i(TAG, "Nightly 11:00 PM wellbeing notification posted successfully.")
    }
}
