package com.example.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.StrataApp
import com.example.data.model.InstanceStatus
import com.example.data.repository.McsmResult
import com.example.widget.WidgetSyncHelper
import kotlinx.coroutines.flow.first
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Periodic (minimum ~15m WorkManager interval) and manual-sync polling worker.
 * Checks panel/node/instance state deltas against cached snapshots, emits crash/lifecycle/node/disk alerts
 * respecting NotificationChannels & DND, and updates desktop Glance widgets with "Updated HH:mm".
 */
class PanelMonitorWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? StrataApp ?: return Result.success()
        val container = app.container
        val prefs = container.prefsStore.state.first()
        val panels = container.panelRepository.getPanelsOnce()
        val timeStamp = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

        panels.forEach { panel ->
            val oldNodes = container.instanceRepository.getCachedNodes(panel.id).associateBy { it.uuid }
            val (oldInstancesList, _) = container.instanceRepository.getCachedInstances(panel.id)
            val oldInstances = oldInstancesList.associateBy { "${it.daemonId}:${it.instanceUuid}" }

            val overviewRes = container.panelRepository.fetchOverview(panel)
            if (overviewRes is McsmResult.Success) {
                val nodes = overviewRes.data.nodes

                // Node offline alert (B2.5)
                if (prefs.notifyNodeOffline) {
                    nodes.forEach { node ->
                        val prev = oldNodes[node.uuid]
                        if (prev != null && prev.available && !node.available) {
                            NotificationHelper.postInstanceNotification(
                                context = applicationContext,
                                prefs = prefs,
                                channelId = NotificationHelper.CHANNEL_WARNING,
                                notificationId = ("node_${panel.id}_${node.uuid}").hashCode(),
                                title = "Node Offline · ${panel.name}",
                                body = "${node.remarks.ifBlank { node.ip }} became unreachable during periodic check.",
                                panelId = panel.id,
                                daemonId = node.uuid,
                                instanceUuid = ""
                            )
                        }
                    }
                }

                // Instance crash / lifecycle & disk checks
                val instRes = container.instanceRepository.fetchInstancesAcrossNodes(panel, nodes)
                if (instRes is McsmResult.Success) {
                    instRes.data.forEach { inst ->
                        val key = "${inst.daemonId}:${inst.instanceUuid}"
                        val prev = oldInstances[key]
                        if (prev != null && prev.status != inst.status) {
                            if (prefs.notifyCrash && prev.status == InstanceStatus.RUNNING && inst.status == InstanceStatus.STOPPED) {
                                NotificationHelper.postInstanceNotification(
                                    context = applicationContext,
                                    prefs = prefs,
                                    channelId = NotificationHelper.CHANNEL_CRASH,
                                    notificationId = ("crash_$key").hashCode(),
                                    title = "Instance Stopped Unexpectedly",
                                    body = "${inst.nickname} (${panel.name}) changed from Running to Stopped.",
                                    panelId = panel.id,
                                    daemonId = inst.daemonId,
                                    instanceUuid = inst.instanceUuid
                                )
                            } else if (prefs.notifyLifecycle) {
                                NotificationHelper.postInstanceNotification(
                                    context = applicationContext,
                                    prefs = prefs,
                                    channelId = NotificationHelper.CHANNEL_INFO,
                                    notificationId = ("life_$key").hashCode(),
                                    title = "${inst.nickname} · ${inst.status.name}",
                                    body = "Periodic check detected status: ${inst.status.name}.",
                                    panelId = panel.id,
                                    daemonId = inst.daemonId,
                                    instanceUuid = inst.instanceUuid
                                )
                            }
                        }
                    }

                    // Disk low threshold check on first running/available instance per node (B2.4)
                    if (prefs.notifyDiskLow) {
                        nodes.filter { it.available }.forEach { node ->
                            val sampleInst = instRes.data.firstOrNull { it.daemonId == node.uuid } ?: return@forEach
                            val fsRes = container.fileRepository.getFileStatus(panel, node.uuid, sampleInst.instanceUuid)
                            if (fsRes is McsmResult.Success && fsRes.data.diskTotalBytes > 0L) {
                                val freePct = fsRes.data.diskFreePercent
                                if (freePct < prefs.diskLowThresholdPercent) {
                                    NotificationHelper.postInstanceNotification(
                                        context = applicationContext,
                                        prefs = prefs,
                                        channelId = NotificationHelper.CHANNEL_WARNING,
                                        notificationId = ("disk_${panel.id}_${node.uuid}").hashCode(),
                                        title = "Low Disk Space · ${node.remarks.ifBlank { node.ip }}",
                                        body = "Remaining disk space is ${"%.1f".format(freePct)}% (< ${prefs.diskLowThresholdPercent}%).",
                                        panelId = panel.id,
                                        daemonId = node.uuid,
                                        instanceUuid = sampleInst.instanceUuid
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Check local scheduled reminders (B6.5)
        checkLocalReminders(app, prefs)

        // Refresh desktop Glance widgets with latest cached status + "HH:mm"
        WidgetSyncHelper.refreshAllWidgets(applicationContext, timeStamp)
        return Result.success()
    }

    private suspend fun checkLocalReminders(app: StrataApp, prefs: com.example.data.local.AppPreferencesState) {
        val now = java.util.Calendar.getInstance()
        val nowHour = now.get(java.util.Calendar.HOUR_OF_DAY)
        val nowMin = now.get(java.util.Calendar.MINUTE)
        val reminders = app.container.database.localReminderDao().getEnabledOnce()
        reminders.forEach { rem ->
            val diffMin = kotlin.math.abs((nowHour * 60 + nowMin) - (rem.hour * 60 + rem.minute))
            if (diffMin <= 15) {
                NotificationHelper.postReminderNotification(
                    context = applicationContext,
                    prefs = prefs,
                    notificationId = ("rem_${rem.id}").hashCode(),
                    title = rem.title,
                    body = "Scheduled server inspection reminder (${"%02d:%02d".format(rem.hour, rem.minute)})."
                )
            }
        }
    }

    companion object {
        const val UNIQUE_PERIODIC_WORK = "strata_periodic_panel_monitor"
        const val UNIQUE_IMMEDIATE_WORK = "strata_immediate_widget_sync"

        fun triggerImmediateSync(context: Context) {
            val req = OneTimeWorkRequestBuilder<PanelMonitorWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE_IMMEDIATE_WORK,
                ExistingWorkPolicy.REPLACE,
                req
            )
        }
    }
}
