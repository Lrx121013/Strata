package com.example.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.example.R

object ShortcutHelper {
    private const val MAX_DYNAMIC = 3

    fun recordRecentInstance(
        context: Context,
        panelId: String,
        daemonId: String,
        instanceUuid: String,
        instanceName: String
    ) {
        val shortcutId = "inst_${panelId}_${instanceUuid.take(12)}"
        val existing = ShortcutManagerCompat.getDynamicShortcuts(context)
            .filter { it.id != shortcutId }
            .take(MAX_DYNAMIC - 1)

        val intent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("strata://instance/$panelId/$daemonId/$instanceUuid"),
            context,
            MainActivity::class.java
        )

        val newShortcut = ShortcutInfoCompat.Builder(context, shortcutId)
            .setShortLabel(instanceName.take(16))
            .setLongLabel(instanceName)
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(intent)
            .build()

        runCatching {
            ShortcutManagerCompat.setDynamicShortcuts(context, listOf(newShortcut) + existing)
        }
    }
}
