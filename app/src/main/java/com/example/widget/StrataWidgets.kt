package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.Button
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.compose.ui.graphics.Color
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.StrataApp
import com.example.data.adapter.McsmCapability
import com.example.data.local.WidgetBindingEntity
import com.example.data.model.InstanceStatus
import com.example.data.model.ScheduleTaskItem
import com.example.data.repository.McsmResult
import com.example.ui.components.InstanceUiStatus
import com.example.ui.components.mapInstanceStatus
import com.example.worker.PanelMonitorWorker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun statusColorProvider(uiStatus: InstanceUiStatus): ColorProvider = when (uiStatus) {
    InstanceUiStatus.RUNNING -> ColorProvider(Color(0xFF52C41A))
    InstanceUiStatus.BUSY -> ColorProvider(Color(0xFFF5222D))
    InstanceUiStatus.STOPPED -> ColorProvider(Color(0xFF8C8C8C))
}

private fun parseCachedUiStatus(text: String): InstanceUiStatus = when (text.uppercase()) {
    "RUNNING" -> InstanceUiStatus.RUNNING
    "STOPPING", "STARTING", "BUSY" -> InstanceUiStatus.BUSY
    else -> InstanceUiStatus.STOPPED
}

private val KEY_WIDGET_ID = ActionParameters.Key<Int>("widget_id")

object WidgetSyncHelper {
    suspend fun refreshAllWidgets(context: Context, timeLabel: String) {
        val app = context.applicationContext as? StrataApp ?: return
        val db = app.container.database
        val bindings = db.widgetBindingDao().getAllOnce()
        for (binding in bindings) {
            val (instances, _) = app.container.instanceRepository.getCachedInstances(binding.panelId)
            val matched = instances.firstOrNull {
                it.daemonId == binding.daemonId && it.instanceUuid == binding.instanceUuid
            }
            val statusStr = matched?.status?.name ?: binding.cachedStatusText.ifBlank { "UNKNOWN" }
            db.widgetBindingDao().upsert(
                binding.copy(
                    cachedStatusText = statusStr,
                    lastUpdatedLabel = timeLabel
                )
            )
        }
        runCatching { InstanceControlWidget().updateAll(context) }
        runCatching { MultiInstanceWidget().updateAll(context) }
        runCatching { QuickCommandWidget().updateAll(context) }
        runCatching { ScheduleTriggerWidget().updateAll(context) }
    }
}

class SyncNowActionCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        PanelMonitorWorker.triggerImmediateSync(context)
    }
}

class ToggleInstancePowerCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val widgetId = parameters[KEY_WIDGET_ID] ?: return
        val app = context.applicationContext as? StrataApp ?: return
        val binding = app.container.database.widgetBindingDao().getById(widgetId) ?: return
        val panel = app.container.panelRepository.getPanelById(binding.panelId) ?: return
        val isRunning = binding.cachedStatusText.equals(InstanceStatus.RUNNING.name, ignoreCase = true)
        val cap = if (isRunning) McsmCapability.INSTANCE_STOP else McsmCapability.INSTANCE_OPEN
        val res = app.container.instanceRepository.performPowerAction(
            panel,
            binding.daemonId,
            binding.instanceUuid,
            cap
        )
        val nextText = if (res is McsmResult.Success) {
            if (isRunning) InstanceStatus.STOPPING.name else InstanceStatus.STARTING.name
        } else {
            "ERR"
        }
        val ts = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        app.container.database.widgetBindingDao().upsert(
            binding.copy(cachedStatusText = nextText, lastUpdatedLabel = ts)
        )
        InstanceControlWidget().update(context, glanceId)
        PanelMonitorWorker.triggerImmediateSync(context)
    }
}

class SendPresetCommandCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val widgetId = parameters[KEY_WIDGET_ID] ?: return
        val app = context.applicationContext as? StrataApp ?: return
        val binding = app.container.database.widgetBindingDao().getById(widgetId) ?: return
        val panel = app.container.panelRepository.getPanelById(binding.panelId) ?: return
        val cmd = binding.extraCommandOrSchedule.ifBlank { "save-all" }
        app.container.terminalRepository.sendRestCommand(panel, binding.daemonId, binding.instanceUuid, cmd)
        val ts = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        app.container.database.widgetBindingDao().upsert(binding.copy(lastUpdatedLabel = ts))
        QuickCommandWidget().update(context, glanceId)
    }
}

class TriggerScheduleCallback : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val widgetId = parameters[KEY_WIDGET_ID] ?: return
        val app = context.applicationContext as? StrataApp ?: return
        val binding = app.container.database.widgetBindingDao().getById(widgetId) ?: return
        val panel = app.container.panelRepository.getPanelById(binding.panelId) ?: return
        val taskName = binding.extraCommandOrSchedule.ifBlank { return }
        val task = ScheduleTaskItem(name = taskName, count = 1, time = "", action = "command", payload = "", type = 1)
        app.container.scheduleRepository.triggerScheduleNow(panel, binding.daemonId, binding.instanceUuid, task)
        val ts = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
        app.container.database.widgetBindingDao().upsert(binding.copy(lastUpdatedLabel = ts))
        ScheduleTriggerWidget().update(context, glanceId)
    }
}

private fun openInstanceIntent(context: Context, binding: WidgetBindingEntity): Intent {
    val uri = Uri.parse("strata://instance/${binding.panelId}/${binding.daemonId}/${binding.instanceUuid}")
    return Intent(Intent.ACTION_VIEW, uri, context, MainActivity::class.java)
}

class InstanceControlWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val app = context.applicationContext as? StrataApp
        val binding = app?.container?.database?.widgetBindingDao()?.getById(appWidgetId)
        provideContent {
            GlanceTheme {
                WidgetCardShell(context, binding, appWidgetId) { b ->
                    Row(
                        modifier = GlanceModifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity(openInstanceIntent(context, b)))
                        ) {
                            Text(
                                text = b.instanceName,
                                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                            val uiStatus = parseCachedUiStatus(b.cachedStatusText)
                            Text(
                                text = "${uiStatus.name} · ${b.lastUpdatedLabel.ifBlank { "--:--" }}",
                                style = TextStyle(color = statusColorProvider(uiStatus), fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                maxLines = 1
                            )
                        }
                        Spacer(GlanceModifier.width(8.dp))
                        val isRunning = b.cachedStatusText.equals(InstanceStatus.RUNNING.name, ignoreCase = true)
                        Button(
                            text = if (isRunning) "Stop" else "Start",
                            onClick = actionRunCallback<ToggleInstancePowerCallback>(
                                actionParametersOf(KEY_WIDGET_ID to appWidgetId)
                            )
                        )
                    }
                }
            }
        }
    }
}

class MultiInstanceWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val app = context.applicationContext as? StrataApp
        val binding = app?.container?.database?.widgetBindingDao()?.getById(appWidgetId)
        val cachedList = if (binding != null && app != null) {
            app.container.instanceRepository.getCachedInstances(binding.panelId).first.take(3)
        } else {
            emptyList()
        }
        provideContent {
            GlanceTheme {
                WidgetCardShell(context, binding, appWidgetId) { b ->
                    Column(modifier = GlanceModifier.fillMaxSize()) {
                        Row(
                            modifier = GlanceModifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Strata · ${b.lastUpdatedLabel.ifBlank { "--:--" }}",
                                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 12.sp, fontWeight = FontWeight.Bold),
                                modifier = GlanceModifier.defaultWeight()
                            )
                            Button(
                                text = "Sync",
                                onClick = actionRunCallback<SyncNowActionCallback>()
                            )
                        }
                        Spacer(GlanceModifier.height(4.dp))
                        if (cachedList.isEmpty()) {
                            Text(
                                text = b.instanceName,
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
                            )
                        } else {
                            cachedList.forEach { inst ->
                                Row(
                                    modifier = GlanceModifier
                                        .fillMaxWidth()
                                        .padding(vertical = 2.dp)
                                        .clickable(actionStartActivity(openInstanceIntent(context, b.copy(daemonId = inst.daemonId, instanceUuid = inst.instanceUuid)))),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = inst.nickname,
                                        style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 12.sp),
                                        modifier = GlanceModifier.defaultWeight(),
                                        maxLines = 1
                                    )
                                    val uiStatus = mapInstanceStatus(inst.status)
                                    Text(
                                        text = uiStatus.name,
                                        style = TextStyle(color = statusColorProvider(uiStatus), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

class QuickCommandWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val app = context.applicationContext as? StrataApp
        val binding = app?.container?.database?.widgetBindingDao()?.getById(appWidgetId)
        provideContent {
            GlanceTheme {
                WidgetCardShell(context, binding, appWidgetId) { b ->
                    Row(
                        modifier = GlanceModifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = GlanceModifier.defaultWeight().clickable(actionStartActivity(openInstanceIntent(context, b)))
                        ) {
                            Text(
                                text = b.instanceName,
                                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                            Text(
                                text = "> ${b.extraCommandOrSchedule.ifBlank { "save-all" }}",
                                style = TextStyle(color = GlanceTheme.colors.primary, fontSize = 11.sp),
                                maxLines = 1
                            )
                        }
                        Spacer(GlanceModifier.width(8.dp))
                        Button(
                            text = "Send",
                            onClick = actionRunCallback<SendPresetCommandCallback>(
                                actionParametersOf(KEY_WIDGET_ID to appWidgetId)
                            )
                        )
                    }
                }
            }
        }
    }
}

class ScheduleTriggerWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        val app = context.applicationContext as? StrataApp
        val binding = app?.container?.database?.widgetBindingDao()?.getById(appWidgetId)
        provideContent {
            GlanceTheme {
                WidgetCardShell(context, binding, appWidgetId) { b ->
                    Row(
                        modifier = GlanceModifier.fillMaxSize(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = GlanceModifier.defaultWeight()) {
                            Text(
                                text = b.extraCommandOrSchedule.ifBlank { b.instanceName },
                                style = TextStyle(color = GlanceTheme.colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Bold),
                                maxLines = 1
                            )
                            Text(
                                text = "${b.instanceName} · ${b.lastUpdatedLabel.ifBlank { "--:--" }}",
                                style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 11.sp),
                                maxLines = 1
                            )
                        }
                        Spacer(GlanceModifier.width(8.dp))
                        Button(
                            text = "Run",
                            onClick = actionRunCallback<TriggerScheduleCallback>(
                                actionParametersOf(KEY_WIDGET_ID to appWidgetId)
                            )
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WidgetCardShell(
    context: Context,
    binding: WidgetBindingEntity?,
    appWidgetId: Int,
    content: @Composable (WidgetBindingEntity) -> Unit
) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(GlanceTheme.colors.surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (binding == null) {
            val cfgIntent = Intent(context, WidgetConfigActivity::class.java).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            }
            Row(
                modifier = GlanceModifier.fillMaxSize().clickable(actionStartActivity(cfgIntent)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Tap to configure Strata widget",
                    style = TextStyle(color = GlanceTheme.colors.onSurfaceVariant, fontSize = 12.sp)
                )
            }
        } else {
            content(binding)
        }
    }
}

class InstanceControlWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = InstanceControlWidget()
}

class MultiInstanceWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = MultiInstanceWidget()
}

class QuickCommandWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = QuickCommandWidget()
}

class ScheduleTriggerWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = ScheduleTriggerWidget()
}
