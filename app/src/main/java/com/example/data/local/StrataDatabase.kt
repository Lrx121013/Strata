package com.example.data.local

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import com.example.data.cloud.CloudBindingConfig
import com.example.data.cloud.CloudInstanceState
import com.example.data.cloud.CloudProvider
import com.example.data.model.AuthType
import com.example.data.model.InstanceStatus
import com.example.data.model.InstanceSummary
import com.example.data.model.PanelProfile
import com.example.data.model.PanelVersion
import com.example.data.model.RemoteNode
import com.example.data.model.TlsTrustMode
import com.example.data.model.UserRole
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "panel_profiles")
data class PanelMetadataEntity(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val authType: String,
    val legacyQueryAuthMode: Boolean,
    val tlsMode: String,
    val customCaPem: String?,
    val certPinSha256: String?,
    val detectedPanelVersion: String,
    val detectedVersionLabel: String,
    val username: String,
    val userUuid: String,
    val userRole: String,
    val lastLatencyMs: Long?,
    val lastCheckedAt: Long?,
    val isReachable: Boolean,
    val lastErrorSummary: String?
) {
    fun toModel(): PanelProfile = PanelProfile(
        id = id,
        name = name,
        baseUrl = baseUrl,
        authType = runCatching { AuthType.valueOf(authType) }.getOrDefault(AuthType.API_KEY),
        legacyQueryAuthMode = legacyQueryAuthMode,
        tlsMode = runCatching { TlsTrustMode.valueOf(tlsMode) }.getOrDefault(TlsTrustMode.SYSTEM),
        customCaPem = customCaPem,
        certPinSha256 = certPinSha256,
        detectedPanelVersion = runCatching { PanelVersion.valueOf(detectedPanelVersion) }.getOrDefault(PanelVersion.UNKNOWN),
        detectedVersionLabel = detectedVersionLabel,
        username = username,
        userUuid = userUuid,
        userRole = runCatching { UserRole.valueOf(userRole) }.getOrDefault(UserRole.GUEST),
        lastLatencyMs = lastLatencyMs,
        lastCheckedAt = lastCheckedAt,
        isReachable = isReachable,
        lastErrorSummary = lastErrorSummary
    )

    companion object {
        fun fromModel(p: PanelProfile): PanelMetadataEntity = PanelMetadataEntity(
            id = p.id,
            name = p.name,
            baseUrl = p.baseUrl,
            authType = p.authType.name,
            legacyQueryAuthMode = p.legacyQueryAuthMode,
            tlsMode = p.tlsMode.name,
            customCaPem = p.customCaPem,
            certPinSha256 = p.certPinSha256,
            detectedPanelVersion = p.detectedPanelVersion.name,
            detectedVersionLabel = p.detectedVersionLabel,
            username = p.username,
            userUuid = p.userUuid,
            userRole = p.userRole.name,
            lastLatencyMs = p.lastLatencyMs,
            lastCheckedAt = p.lastCheckedAt,
            isReachable = p.isReachable,
            lastErrorSummary = p.lastErrorSummary
        )
    }
}

@Entity(tableName = "command_history")
data class CommandHistoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val panelId: String,
    val daemonId: String,
    val instanceUuid: String,
    val command: String,
    val executedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "instance_tags", primaryKeys = ["panelId", "daemonId", "instanceUuid"])
data class InstanceTagEntity(
    val panelId: String,
    val daemonId: String,
    val instanceUuid: String,
    val tag: String
)

@Entity(tableName = "cached_nodes", primaryKeys = ["panelId", "uuid"])
data class CachedNodeEntity(
    val panelId: String,
    val uuid: String,
    val ip: String,
    val port: Int,
    val remarks: String,
    val available: Boolean,
    val version: String,
    val cpuUsagePercent: Float,
    val memUsagePercent: Float,
    val runningInstances: Int,
    val totalInstances: Int,
    val updatedAt: Long
) {
    fun toModel(): RemoteNode = RemoteNode(
        uuid = uuid,
        ip = ip,
        port = port,
        remarks = remarks,
        available = available,
        version = version,
        cpuUsagePercent = cpuUsagePercent,
        memUsagePercent = memUsagePercent,
        runningInstances = runningInstances,
        totalInstances = totalInstances
    )
}

@Entity(tableName = "cached_instances", primaryKeys = ["panelId", "daemonId", "instanceUuid"])
data class CachedInstanceEntity(
    val panelId: String,
    val daemonId: String,
    val instanceUuid: String,
    val daemonName: String,
    val nickname: String,
    val statusCode: Int,
    val type: String,
    val ports: String,
    val lastDatetime: String,
    val updatedAt: Long
) {
    fun toModel(): InstanceSummary = InstanceSummary(
        instanceUuid = instanceUuid,
        daemonId = daemonId,
        daemonName = daemonName,
        nickname = nickname,
        status = InstanceStatus.fromCode(statusCode),
        type = type,
        ports = ports,
        lastDatetime = lastDatetime
    )
}

@Entity(tableName = "local_reminders")
data class LocalReminderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val hour: Int,
    val minute: Int,
    val enabled: Boolean,
    val panelId: String? = null
)

@Entity(tableName = "widget_bindings")
data class WidgetBindingEntity(
    @PrimaryKey val appWidgetId: Int,
    val widgetType: String, // INSTANCE_CONTROL, MULTI_INSTANCE, QUICK_COMMAND, SCHEDULE_TRIGGER
    val panelId: String,
    val daemonId: String,
    val instanceUuid: String,
    val instanceName: String,
    val extraCommandOrSchedule: String = "",
    val secondaryInstanceUuids: String = "",
    val cachedStatusText: String = "",
    val lastUpdatedLabel: String = ""
)

@Entity(tableName = "cloud_bindings")
data class CloudBindingEntity(
    @PrimaryKey val panelId: String,
    val provider: String,
    val region: String,
    val instanceId: String,
    val hasEip: Boolean,
    val cloudflareZoneId: String,
    val cloudflareRecordName: String,
    val lastPublicIp: String,
    val cloudState: String,
    val lastUpdatedAt: Long,
    val boundMcsInstanceUuid: String
) {
    fun toModel(): CloudBindingConfig = CloudBindingConfig(
        panelId = panelId,
        provider = runCatching { CloudProvider.valueOf(provider) }.getOrDefault(CloudProvider.ALIYUN),
        region = region,
        instanceId = instanceId,
        hasEip = hasEip,
        cloudflareZoneId = cloudflareZoneId,
        cloudflareRecordName = cloudflareRecordName,
        lastPublicIp = lastPublicIp,
        cloudState = runCatching { CloudInstanceState.valueOf(cloudState) }.getOrDefault(CloudInstanceState.UNKNOWN),
        lastUpdatedAt = lastUpdatedAt,
        boundMcsInstanceUuid = boundMcsInstanceUuid
    )

    companion object {
        fun fromModel(c: CloudBindingConfig): CloudBindingEntity = CloudBindingEntity(
            panelId = c.panelId,
            provider = c.provider.name,
            region = c.region,
            instanceId = c.instanceId,
            hasEip = c.hasEip,
            cloudflareZoneId = c.cloudflareZoneId,
            cloudflareRecordName = c.cloudflareRecordName,
            lastPublicIp = c.lastPublicIp,
            cloudState = c.cloudState.name,
            lastUpdatedAt = c.lastUpdatedAt,
            boundMcsInstanceUuid = c.boundMcsInstanceUuid
        )
    }
}

@Dao
interface PanelDao {
    @Query("SELECT * FROM panel_profiles ORDER BY name ASC")
    fun observeAll(): Flow<List<PanelMetadataEntity>>

    @Query("SELECT * FROM panel_profiles ORDER BY name ASC")
    suspend fun getAllOnce(): List<PanelMetadataEntity>

    @Query("SELECT * FROM panel_profiles WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): PanelMetadataEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: PanelMetadataEntity)

    @Query("DELETE FROM panel_profiles WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface CommandHistoryDao {
    @Query("SELECT * FROM command_history WHERE panelId = :panelId AND daemonId = :daemonId AND instanceUuid = :uuid ORDER BY executedAt DESC LIMIT 50")
    fun observeHistory(panelId: String, daemonId: String, uuid: String): Flow<List<CommandHistoryEntity>>

    @Insert
    suspend fun insert(entry: CommandHistoryEntity)

    @Query("DELETE FROM command_history WHERE panelId = :panelId AND daemonId = :daemonId AND instanceUuid = :uuid")
    suspend fun clearForInstance(panelId: String, daemonId: String, uuid: String)
}

@Dao
interface InstanceTagDao {
    @Query("SELECT * FROM instance_tags WHERE panelId = :panelId")
    fun observeTags(panelId: String): Flow<List<InstanceTagEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: InstanceTagEntity)

    @Query("DELETE FROM instance_tags WHERE panelId = :panelId AND daemonId = :daemonId AND instanceUuid = :instanceUuid")
    suspend fun removeTag(panelId: String, daemonId: String, instanceUuid: String)
}

@Dao
interface OfflineCacheDao {
    @Query("SELECT * FROM cached_nodes WHERE panelId = :panelId")
    fun observeNodes(panelId: String): Flow<List<CachedNodeEntity>>

    @Query("SELECT * FROM cached_nodes WHERE panelId = :panelId")
    suspend fun getNodesOnce(panelId: String): List<CachedNodeEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertNodes(nodes: List<CachedNodeEntity>)

    @Query("DELETE FROM cached_nodes WHERE panelId = :panelId")
    suspend fun clearNodes(panelId: String)

    @Query("SELECT * FROM cached_instances WHERE panelId = :panelId")
    fun observeInstances(panelId: String): Flow<List<CachedInstanceEntity>>

    @Query("SELECT * FROM cached_instances WHERE panelId = :panelId")
    suspend fun getInstancesOnce(panelId: String): List<CachedInstanceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertInstances(instances: List<CachedInstanceEntity>)

    @Query("DELETE FROM cached_instances WHERE panelId = :panelId")
    suspend fun clearInstances(panelId: String)
}

@Dao
interface LocalReminderDao {
    @Query("SELECT * FROM local_reminders ORDER BY hour ASC, minute ASC")
    fun observeAll(): Flow<List<LocalReminderEntity>>

    @Query("SELECT * FROM local_reminders WHERE enabled = 1")
    suspend fun getEnabledOnce(): List<LocalReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(reminder: LocalReminderEntity): Long

    @Query("DELETE FROM local_reminders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WidgetBindingDao {
    @Query("SELECT * FROM widget_bindings WHERE appWidgetId = :id LIMIT 1")
    suspend fun getById(id: Int): WidgetBindingEntity?

    @Query("SELECT * FROM widget_bindings")
    suspend fun getAllOnce(): List<WidgetBindingEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(binding: WidgetBindingEntity)

    @Query("DELETE FROM widget_bindings WHERE appWidgetId = :id")
    suspend fun deleteById(id: Int)
}

@Dao
interface CloudBindingDao {
    @Query("SELECT * FROM cloud_bindings")
    fun observeAll(): Flow<List<CloudBindingEntity>>

    @Query("SELECT * FROM cloud_bindings WHERE panelId = :panelId LIMIT 1")
    fun observeByPanel(panelId: String): Flow<CloudBindingEntity?>

    @Query("SELECT * FROM cloud_bindings WHERE panelId = :panelId LIMIT 1")
    suspend fun getByPanel(panelId: String): CloudBindingEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: CloudBindingEntity)

    @Query("DELETE FROM cloud_bindings WHERE panelId = :panelId")
    suspend fun deleteByPanel(panelId: String)
}

@Database(
    entities = [
        PanelMetadataEntity::class,
        CommandHistoryEntity::class,
        InstanceTagEntity::class,
        CachedNodeEntity::class,
        CachedInstanceEntity::class,
        LocalReminderEntity::class,
        WidgetBindingEntity::class,
        CloudBindingEntity::class
    ],
    version = 2,
    exportSchema = false
)
abstract class StrataDatabase : RoomDatabase() {
    abstract fun panelDao(): PanelDao
    abstract fun commandHistoryDao(): CommandHistoryDao
    abstract fun instanceTagDao(): InstanceTagDao
    abstract fun offlineCacheDao(): OfflineCacheDao
    abstract fun localReminderDao(): LocalReminderDao
    abstract fun widgetBindingDao(): WidgetBindingDao
    abstract fun cloudBindingDao(): CloudBindingDao

    companion object {
        @Volatile
        private var INSTANCE: StrataDatabase? = null

        fun getInstance(context: Context): StrataDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    StrataDatabase::class.java,
                    "strata_local.db"
                ).fallbackToDestructiveMigration(dropAllTables = true).build().also { INSTANCE = it }
            }
        }
    }
}
