package com.example.worker

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.local.AppPreferencesState
import java.util.Calendar

object NotificationHelper {
    const val CHANNEL_CRASH = "strata_alerts_crash"
    const val CHANNEL_WARNING = "strata_alerts_warning"
    const val CHANNEL_INFO = "strata_alerts_info"
    const val CHANNEL_FOREGROUND = "strata_service_polling"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val channels = listOf(
            NotificationChannel(
                CHANNEL_CRASH,
                context.getString(R.string.channel_crash_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = context.getString(R.string.channel_crash_desc) },
            NotificationChannel(
                CHANNEL_WARNING,
                context.getString(R.string.channel_warning_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = context.getString(R.string.channel_warning_desc) },
            NotificationChannel(
                CHANNEL_INFO,
                context.getString(R.string.channel_info_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply { description = context.getString(R.string.channel_info_desc) },
            NotificationChannel(
                CHANNEL_FOREGROUND,
                context.getString(R.string.channel_foreground_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply { description = context.getString(R.string.channel_foreground_desc) }
        )
        nm.createNotificationChannels(channels)
    }

    fun isWithinDnd(prefs: AppPreferencesState): Boolean {
        if (!prefs.dndEnabled) return false
        val cal = Calendar.getInstance()
        val nowMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        val start = prefs.dndStartMinuteOfDay
        val end = prefs.dndEndMinuteOfDay
        return if (start <= end) {
            nowMin in start until end
        } else {
            nowMin >= start || nowMin < end
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun postInstanceNotification(
        context: Context,
        prefs: AppPreferencesState,
        channelId: String,
        notificationId: Int,
        title: String,
        body: String,
        panelId: String,
        daemonId: String,
        instanceUuid: String
    ) {
        if (!hasNotificationPermission(context) || isWithinDnd(prefs)) return
        ensureChannels(context)

        val deepLinkUri = Uri.parse("strata://instance/$panelId/$daemonId/$instanceUuid")
        val intent = Intent(Intent.ACTION_VIEW, deepLinkUri, context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notif)
        }
    }

    fun postReminderNotification(
        context: Context,
        prefs: AppPreferencesState,
        notificationId: Int,
        title: String,
        body: String
    ) {
        if (!hasNotificationPermission(context) || isWithinDnd(prefs)) return
        ensureChannels(context)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, CHANNEL_INFO)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(notificationId, notif)
        }
    }
}
