package com.example.data.repository

import com.example.data.adapter.McsmCapability
import com.example.data.model.PanelProfile
import com.example.data.model.ScheduleTaskItem
import org.json.JSONArray
import org.json.JSONObject

class ScheduleRepository(
    private val executor: McsmApiExecutor
) {
    suspend fun listSchedules(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String
    ): McsmResult<List<ScheduleTaskItem>> {
        val query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid)
        return when (val res = executor.getJson(profile, McsmCapability.SCHEDULE_MANAGE, query = query)) {
            is McsmResult.Success -> {
                val arr = res.data.optJSONArray("data") ?: JSONArray()
                val items = buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        add(
                            ScheduleTaskItem(
                                name = obj.optString("name"),
                                count = obj.optInt("count", 0),
                                time = obj.optString("time"),
                                action = obj.optString("action"),
                                payload = obj.optString("payload"),
                                type = obj.optInt("type", 1)
                            )
                        )
                    }
                }
                McsmResult.Success(items)
            }
            is McsmResult.Failure -> res
        }
    }

    suspend fun createSchedule(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        task: ScheduleTaskItem
    ): McsmResult<Unit> {
        val query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid)
        val body = JSONObject().apply {
            put("name", task.name.trim())
            put("count", task.count)
            put("time", task.time.trim())
            put("action", task.action)
            put("payload", task.payload)
            put("type", task.type)
        }
        return when (val res = executor.postJson(profile, McsmCapability.SCHEDULE_MANAGE, query = query, body = body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun updateSchedule(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        task: ScheduleTaskItem
    ): McsmResult<Unit> {
        val query = mapOf("daemonId" to daemonId, "uuid" to instanceUuid)
        val body = JSONObject().apply {
            put("name", task.name.trim())
            put("count", task.count)
            put("time", task.time.trim())
            put("action", task.action)
            put("payload", task.payload)
            put("type", task.type)
        }
        return when (val res = executor.putJson(profile, McsmCapability.SCHEDULE_MANAGE, query = query, body = body)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun deleteSchedule(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        taskName: String
    ): McsmResult<Unit> {
        val query = mapOf(
            "daemonId" to daemonId,
            "uuid" to instanceUuid,
            "task_name" to taskName
        )
        return when (val res = executor.deleteJson(profile, McsmCapability.SCHEDULE_MANAGE, query = query)) {
            is McsmResult.Success -> McsmResult.Success(Unit)
            is McsmResult.Failure -> res
        }
    }

    suspend fun triggerScheduleNow(
        profile: PanelProfile,
        daemonId: String,
        instanceUuid: String,
        task: ScheduleTaskItem
    ): McsmResult<Unit> {
        // Attempt dedicated trigger endpoint first; fall back cleanly to executing task action directly
        val query = mapOf(
            "daemonId" to daemonId,
            "uuid" to instanceUuid,
            "task_name" to task.name
        )
        val triggerRes = executor.postJson(profile, McsmCapability.SCHEDULE_TRIGGER, query = query, retryCount = 0)
        if (triggerRes is McsmResult.Success) return McsmResult.Success(Unit)

        return when (task.action.lowercase()) {
            "start", "open" -> executor.getJson(profile, McsmCapability.INSTANCE_OPEN, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), retryCount = 0)
            "stop" -> executor.getJson(profile, McsmCapability.INSTANCE_STOP, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), retryCount = 0)
            "restart" -> executor.getJson(profile, McsmCapability.INSTANCE_RESTART, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), retryCount = 0)
            "kill" -> executor.getJson(profile, McsmCapability.INSTANCE_KILL, mapOf("daemonId" to daemonId, "uuid" to instanceUuid), retryCount = 0)
            else -> executor.getJson(
                profile,
                McsmCapability.TERMINAL_COMMAND,
                mapOf("daemonId" to daemonId, "uuid" to instanceUuid, "command" to task.payload),
                retryCount = 0
            )
        }.let { res ->
            when (res) {
                is McsmResult.Success -> McsmResult.Success(Unit)
                is McsmResult.Failure -> res
            }
        }
    }
}
