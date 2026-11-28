package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.StrataApp
import com.example.data.local.WidgetBindingEntity
import com.example.data.model.InstanceSummary
import com.example.data.model.PanelProfile
import com.example.data.repository.McsmResult
import com.example.ui.theme.StrataTheme
import com.example.worker.PanelMonitorWorker
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WidgetConfigActivity : AppCompatActivity() {

    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setResult(RESULT_CANCELED)

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val app = application as StrataApp
        val container = app.container
        val widgetInfo = AppWidgetManager.getInstance(this).getAppWidgetInfo(appWidgetId)
        val providerClass = widgetInfo?.provider?.className.orEmpty()
        val widgetType = when {
            providerClass.contains("MultiInstance") -> "MULTI_INSTANCE"
            providerClass.contains("QuickCommand") -> "QUICK_COMMAND"
            providerClass.contains("ScheduleTrigger") -> "SCHEDULE_TRIGGER"
            else -> "INSTANCE_CONTROL"
        }

        setContent {
            val prefs by container.prefsStore.state.collectAsStateWithLifecycle(
                initialValue = com.example.data.local.AppPreferencesState()
            )
            StrataTheme(themeMode = prefs.themeMode, paletteStyle = prefs.paletteStyle) {
                WidgetConfigScreen(
                    container = container,
                    widgetType = widgetType,
                    onSave = { panel, instance, extra ->
                        val scope = kotlinx.coroutines.MainScope()
                        scope.launch {
                            val ts = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
                            val entity = WidgetBindingEntity(
                                appWidgetId = appWidgetId,
                                widgetType = widgetType,
                                panelId = panel.id,
                                daemonId = instance.daemonId,
                                instanceUuid = instance.instanceUuid,
                                instanceName = instance.nickname,
                                extraCommandOrSchedule = extra,
                                cachedStatusText = instance.status.name,
                                lastUpdatedLabel = ts
                            )
                            container.database.widgetBindingDao().upsert(entity)
                            val glanceId = GlanceAppWidgetManager(this@WidgetConfigActivity).getGlanceIdBy(appWidgetId)
                            when (widgetType) {
                                "MULTI_INSTANCE" -> MultiInstanceWidget().update(this@WidgetConfigActivity, glanceId)
                                "QUICK_COMMAND" -> QuickCommandWidget().update(this@WidgetConfigActivity, glanceId)
                                "SCHEDULE_TRIGGER" -> ScheduleTriggerWidget().update(this@WidgetConfigActivity, glanceId)
                                else -> InstanceControlWidget().update(this@WidgetConfigActivity, glanceId)
                            }
                            PanelMonitorWorker.triggerImmediateSync(this@WidgetConfigActivity)
                            val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                            setResult(RESULT_OK, resultValue)
                            finish()
                        }
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WidgetConfigScreen(
    container: com.example.AppContainer,
    widgetType: String,
    onSave: (PanelProfile, InstanceSummary, String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val panels by container.panelRepository.panelsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var selectedPanel by remember { mutableStateOf<PanelProfile?>(null) }
    var instances by remember { mutableStateOf<List<InstanceSummary>>(emptyList()) }
    var selectedInstance by remember { mutableStateOf<InstanceSummary?>(null) }
    var extraInput by remember { mutableStateOf(if (widgetType == "QUICK_COMMAND") "save-all" else "") }

    LaunchedEffect(panels) {
        if (selectedPanel == null && panels.isNotEmpty()) {
            selectedPanel = panels.first()
        }
    }

    LaunchedEffect(selectedPanel?.id) {
        val panel = selectedPanel ?: return@LaunchedEffect
        val (cached, _) = container.instanceRepository.getCachedInstances(panel.id)
        instances = cached
        if (selectedInstance == null && cached.isNotEmpty()) {
            selectedInstance = cached.first()
        }
        scope.launch {
            val ov = container.panelRepository.fetchOverview(panel)
            if (ov is McsmResult.Success) {
                val live = container.instanceRepository.fetchInstancesAcrossNodes(panel, ov.data.nodes)
                if (live is McsmResult.Success) {
                    instances = live.data
                    if (selectedInstance == null && live.data.isNotEmpty()) {
                        selectedInstance = live.data.first()
                    }
                }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Configure Strata Widget") })
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (panels.isEmpty()) {
                Text(
                    "No MCSManager panels saved yet. Open Strata and connect a panel first.",
                    style = MaterialTheme.typography.bodyLarge
                )
            } else {
                Text("1. Select Panel", style = MaterialTheme.typography.titleMedium)
                panels.forEach { panel ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                selectedPanel = panel
                                selectedInstance = null
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = selectedPanel?.id == panel.id,
                            onClick = {
                                selectedPanel = panel
                                selectedInstance = null
                            }
                        )
                        Text("${panel.name} (${panel.baseUrl})", style = MaterialTheme.typography.bodyMedium)
                    }
                }

                Text("2. Select Instance", style = MaterialTheme.typography.titleMedium)
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(instances, key = { "${it.daemonId}:${it.instanceUuid}" }) { inst ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clickable { selectedInstance = inst }
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = selectedInstance?.instanceUuid == inst.instanceUuid &&
                                        selectedInstance?.daemonId == inst.daemonId,
                                    onClick = { selectedInstance = inst }
                                )
                                Column {
                                    Text(inst.nickname, style = MaterialTheme.typography.titleSmall)
                                    Text("${inst.daemonName} · ${inst.status.name}", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }

                if (widgetType == "QUICK_COMMAND" || widgetType == "SCHEDULE_TRIGGER") {
                    OutlinedTextField(
                        value = extraInput,
                        onValueChange = { extraInput = it },
                        label = {
                            Text(if (widgetType == "QUICK_COMMAND") "Preset Command" else "Schedule Task Name")
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        val p = selectedPanel ?: return@Button
                        val i = selectedInstance ?: return@Button
                        onSave(p, i, extraInput.trim())
                    },
                    enabled = selectedPanel != null && selectedInstance != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("widget_save_button")
                ) {
                    Text("Save Widget")
                }
            }
        }
    }
}
