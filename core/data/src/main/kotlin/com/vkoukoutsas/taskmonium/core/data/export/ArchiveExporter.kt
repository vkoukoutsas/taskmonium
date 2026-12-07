package com.vkoukoutsas.taskmonium.core.data.export

import com.vkoukoutsas.taskmonium.core.database.dao.AchievementDao
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.dao.GoalEntryDao
import com.vkoukoutsas.taskmonium.core.database.dao.GoalGroupDao
import com.vkoukoutsas.taskmonium.core.database.dao.HealthRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.dao.RuleResultDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupMemberEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.DayBoundsRow
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import com.vkoukoutsas.taskmonium.core.portability.AppInfo
import com.vkoukoutsas.taskmonium.core.portability.ArchiveWriter
import com.vkoukoutsas.taskmonium.core.portability.Coverage
import com.vkoukoutsas.taskmonium.core.portability.CustomGoal
import com.vkoukoutsas.taskmonium.core.portability.DayRange
import com.vkoukoutsas.taskmonium.core.portability.DeviceEntry
import com.vkoukoutsas.taskmonium.core.portability.ExportedAchievement
import com.vkoukoutsas.taskmonium.core.portability.ExportedApp
import com.vkoukoutsas.taskmonium.core.portability.ExportedCategory
import com.vkoukoutsas.taskmonium.core.portability.ExportedGoalGroup
import com.vkoukoutsas.taskmonium.core.portability.ExportedRule
import com.vkoukoutsas.taskmonium.core.portability.ExportedTrackingPolicy
import com.vkoukoutsas.taskmonium.core.portability.FitnessTables
import com.vkoukoutsas.taskmonium.core.portability.GoalEntryRow
import com.vkoukoutsas.taskmonium.core.portability.HealthTables
import com.vkoukoutsas.taskmonium.core.portability.Manifest
import com.vkoukoutsas.taskmonium.core.portability.RulePeriod
import com.vkoukoutsas.taskmonium.core.portability.RuleResultRow
import com.vkoukoutsas.taskmonium.core.portability.RuleTarget
import com.vkoukoutsas.taskmonium.core.portability.SessionRow
import com.vkoukoutsas.taskmonium.core.portability.SourceDevice
import com.vkoukoutsas.taskmonium.core.portability.UntrackedDayRow
import com.vkoukoutsas.taskmonium.core.portability.formatArgbColor
import java.io.OutputStream
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/** The stored rows an export reads; an interface so the mapping is tested on the JVM without Room. */
@Suppress("TooManyFunctions") // one read per table the export holds
internal interface ExportSource {
    suspend fun apps(): List<AppEntity>
    suspend fun categories(): List<CategoryEntity>
    suspend fun rules(): List<UsageRuleEntity>
    suspend fun ruleParts(): List<RulePartEntity>
    suspend fun goalEntries(): List<GoalEntryEntity>
    suspend fun dayBounds(): DayBoundsRow
    suspend fun sessionsOfDays(fromDay: Long, toDay: Long): List<UsageSessionEntity>
    suspend fun earliestSessionStart(): Long?
    suspend fun devices(): List<DeviceEntity>
    suspend fun ruleResults(): List<RuleResultEntity> = emptyList()
    suspend fun achievements(): List<AchievementEntity> = emptyList()
    suspend fun goalGroups(): List<GoalGroupEntity> = emptyList()
    suspend fun goalGroupMembers(): List<GoalGroupMemberEntity> = emptyList()
    suspend fun trackingPolicies(): List<TrackingPolicyEntity> = emptyList()
    suspend fun retainedTotals(): List<RetainedDailyTotalEntity> = emptyList()

    /** FIT-16. */
    suspend fun fitness(): FitnessTables = FitnessTables()

    /** HCD-16. */
    suspend fun health(): HealthTables = HealthTables()
}

@Suppress("TooManyFunctions") // one read per table the export holds
internal class RoomExportSource @Inject constructor(
    private val appDao: AppDao,
    private val categoryDao: CategoryDao,
    private val ruleDao: UsageRuleDao,
    private val goalEntryDao: GoalEntryDao,
    private val sessionDao: UsageSessionDao,
    private val deviceDao: DeviceDao,
    private val resultDao: RuleResultDao,
    private val achievementDao: AchievementDao,
    private val groupDao: GoalGroupDao,
    private val privacyDao: PrivacyDao,
    private val fitnessDao: FitnessDao,
    private val healthDao: HealthRecordDao,
) : ExportSource {
    override suspend fun apps() = appDao.all()
    override suspend fun categories() = categoryDao.all()
    override suspend fun rules() = ruleDao.all()
    override suspend fun ruleParts() = ruleDao.allParts()
    override suspend fun goalEntries() = goalEntryDao.all()
    override suspend fun dayBounds() = sessionDao.dayBounds()
    override suspend fun sessionsOfDays(fromDay: Long, toDay: Long) = sessionDao.sessionsOfDays(fromDay, toDay)
    override suspend fun earliestSessionStart() = sessionDao.earliestSessionStart()
    override suspend fun devices() = deviceDao.all()
    override suspend fun ruleResults() = resultDao.all()
    override suspend fun achievements() = achievementDao.all()
    override suspend fun goalGroups() = groupDao.allGroups()
    override suspend fun goalGroupMembers() = groupDao.allMembers()
    override suspend fun trackingPolicies() = privacyDao.policies()
    override suspend fun retainedTotals() = privacyDao.allTotals()
    override suspend fun fitness() = fitnessTables(
        fitnessDao.allHours(),
        fitnessDao.allSessions(),
        fitnessDao.allSessionValues(),
        fitnessDao.allHidden(),
    )
    override suspend fun health() =
        healthTables(healthDao.allRecords(), healthDao.allValues(), healthDao.allSleep(), healthDao.allStages())
}

/** Who wrote the export: this phone and app. */
internal data class ExportOrigin(
    val device: SourceDevice,
    val app: AppInfo,
    val exportedAtMs: Long,
    /** End of the last completed ingestion; with the first session it bounds this phone's coverage. */
    val lastIngestedAtMs: Long?,
)

/**
 * DATA-01 / DATA-05: maps the stored rows to format v1 and streams them through [ArchiveWriter]: metadata first, then
 * one month of sessions at a time (bounded memory however long the history), the manifest last.
 *
 * v1 holds screen time, apps, categories, goals and limits, the custom-goal log, goal results, achievements and goal
 * groups (ACH-06), fitness data (FIT-16) and health records and sleep (HCD-16). The sensitive database never is (H4).
 */
internal class ArchiveExporter @Inject constructor(private val source: ExportSource) {

    /**
     * Writes the archive to [out] (left open) and returns what it holds; [ExportSummary.bytes] is the caller's to fill.
     * [onProgress] gets (done, total) steps: one per month of sessions plus the metadata.
     */
    suspend fun export(
        out: OutputStream,
        origin: ExportOrigin,
        onProgress: (Int, Int) -> Unit = { _, _ -> },
    ): ExportSummary {
        val deviceId = origin.device.id
        val categories = source.categories()
        val uidOf = categories.associate { it.id to it.uid }
        val bounds = source.dayBounds()
        val months = months(bounds)
        val total = months.size + 1
        val policyRows = source.trackingPolicies()
        val policies = LocalPolicies(policyRows)
        val writer = ArchiveWriter(out)
        writer.writeApps(source.apps().map { it.toExported(uidOf) })
        writer.writeCategories(categories.map { it.toExported() })
        val parts = source.ruleParts().groupBy({ it.combinedUid }) { it }
            .mapValues { (_, rows) -> rows.sortedBy { it.position }.map { it.partUid } }
        writer.writeRules(source.rules().map { it.toExported(uidOf, parts[it.uid].orEmpty()) })
        onProgress(1, total)
        months.forEachIndexed { i, month ->
            val rows = source.sessionsOfDays(month.atDay(1).toEpochDay(), month.atEndOfMonth().toEpochDay())
                .filter { it.endMillis > it.startMillis } // an empty piece is no session
                // The identity key is (device, package, start): keep the longest if a start was ever stored twice.
                .sortedByDescending { it.endMillis }
                .distinctBy { Triple(it.deviceId, it.packageName, it.startMillis) }
                .map { it.toRow(deviceId) }
                .filter(policies::allowsSession) // DNT-09: nothing a local cutoff protects, whatever is stored
            if (rows.isNotEmpty()) writer.writeSessions(month, rows)
            onProgress(i + 2, total)
        }
        writer.writeGoalEntries(source.goalEntries().map { it.toRow() })
        writer.writeRuleResults(source.ruleResults().map { it.toRow() })
        writer.writeAchievements(source.achievements().map { it.toExported(uidOf) })
        val members = source.goalGroupMembers().groupBy({ it.groupUid }) { it.ruleUid }
        writer.writeGoalGroups(source.goalGroups().map { it.toExported(members[it.uid].orEmpty()) })
        // DNT-09: written only when the user stopped tracking an app, so other archives stay as they were.
        if (policyRows.isNotEmpty()) writer.writeUntracked(policyRows.map { it.toExported() })
        val totals = policies.totals(source.retainedTotals())
        if (totals.isNotEmpty()) writer.writeUntrackedDaily(totals.map { it.toRow(deviceId) })
        writer.writeFitness(source.fitness()) // FIT-16: only the files that have rows
        writer.writeHealth(source.health()) // HCD-16: likewise; never the sensitive database (H4)
        val first = bounds.firstDay?.let(LocalDate::ofEpochDay)
        val last = bounds.lastDay?.let(LocalDate::ofEpochDay)
        writer.finish(
            Manifest(
                exportedAt = Instant.ofEpochMilli(origin.exportedAtMs).toString(),
                app = origin.app,
                sourceDevice = origin.device,
                devices = devices(origin),
                range = if (first != null && last != null) DayRange(first.toString(), last.toString()) else null,
                coverage = coverage(deviceId, origin.lastIngestedAtMs),
            ),
        )
        return ExportSummary(bytes = 0, sessionCount = writer.sessionRows, firstDay = first, lastDay = last)
    }

    private fun months(bounds: DayBoundsRow): List<YearMonth> {
        val first = bounds.firstDay
        val last = bounds.lastDay
        if (first == null || last == null) return emptyList()
        val end = YearMonth.from(LocalDate.ofEpochDay(last))
        return generateSequence(YearMonth.from(LocalDate.ofEpochDay(first))) { it.plusMonths(1) }
            .takeWhile { !it.isAfter(end) }
            .toList()
    }

    /**
     * This phone, then every imported phone. Earlier installs of this phone (DATA-09a) are aliases: their sessions are
     * stored as this phone's and exported under its id.
     */
    private suspend fun devices(origin: ExportOrigin): List<DeviceEntry> {
        val id = origin.device.id
        return listOf(DeviceEntry(id, origin.device.label)) + source.devices().filter { it.id != id }.map {
            DeviceEntry(it.id, it.label, aliasOf = if (it.thisPhone) id else null)
        }
    }

    /** From the first session this phone stored to the last completed ingestion: every session this phone recorded. */
    private suspend fun coverage(deviceId: String, lastIngestedAtMs: Long?): List<Coverage> {
        val from = source.earliestSessionStart()
        val to = lastIngestedAtMs
        if (from == null || to == null || to <= from) return emptyList()
        return listOf(Coverage(deviceId, Instant.ofEpochMilli(from).toString(), Instant.ofEpochMilli(to).toString()))
    }
}

internal fun AppEntity.toExported(uidOf: Map<Long, String>) = ExportedApp(
    packageName = packageName,
    label = label,
    categoryUid = categoryId?.let(uidOf::get),
    hidden = userExcluded ?: excludedByDefault,
    hiddenByUser = userExcluded,
    systemCategory = systemCategory,
    installed = isInstalled,
    firstSeen = Instant.ofEpochMilli(firstSeenMillis).toString(),
)

internal fun CategoryEntity.toExported() = ExportedCategory(
    uid = uid,
    name = name,
    colorArgb = formatArgbColor(colorArgb),
    iconKey = iconKey,
    sortOrder = sortOrder,
)

internal fun UsageRuleEntity.toExported(uidOf: Map<Long, String>, parts: List<String> = emptyList()) = ExportedRule(
    uid = uid,
    target = RuleTarget(
        type = targetType,
        packageName = targetPackage,
        categoryUid = targetCategoryId?.let(uidOf::get),
        label = targetLabel,
        activity = targetActivity,
    ),
    type = type,
    // A custom goal's amount is in its own unit; the stored metric column keeps its default there.
    metric = if (targetType == CUSTOM) CUSTOM else metric,
    amount = minutesPerDay,
    period = RulePeriod(
        type = periodType,
        startDay = periodStart?.let { LocalDate.ofEpochDay(it).toString() },
        endDay = periodEnd?.let { LocalDate.ofEpochDay(it).toString() },
    ),
    activeDays = DayOfWeek.entries.filter { activeDaysMask and (1 shl it.ordinal) != 0 }.map { it.short() },
    enabled = enabled,
    custom = customKind?.let { CustomGoal(it, customUnit, customStep) },
    icon = icon,
    reminderMinute = reminderMinute,
    archivedAt = archivedAt?.let { Instant.ofEpochMilli(it).toString() },
    parts = parts,
    partOnly = partOnly,
    repeatUnit = repeatUnit,
    repeatCount = repeatCount,
)

internal fun TrackingPolicyEntity.toExported() =
    ExportedTrackingPolicy(packageName, mode, Instant.ofEpochMilli(effectiveMs).toString())

/** Kept totals carry no device; they are this phone's (A-DNT-11). */
internal fun RetainedDailyTotalEntity.toRow(thisDeviceId: String) =
    UntrackedDayRow(thisDeviceId, packageName, LocalDate.ofEpochDay(dayEpoch), foregroundMs)

/** [thisDeviceId] for a session this phone recorded (`device_id` NULL); another phone's keeps its id. */
internal fun UsageSessionEntity.toRow(thisDeviceId: String) =
    SessionRow(this.deviceId ?: thisDeviceId, packageName, startMillis, endMillis, LocalDate.ofEpochDay(dayEpoch))

internal fun GoalEntryEntity.toRow() = GoalEntryRow(uid, ruleUid, LocalDate.ofEpochDay(day), loggedAtMs, amount, note)

internal fun RuleResultEntity.toRow() = RuleResultRow(
    ruleUid = ruleUid,
    unit = unit,
    firstDay = LocalDate.ofEpochDay(windowStartDay),
    lastDay = LocalDate.ofEpochDay(windowEndDay),
    status = status,
    amount = amount,
    target = target,
    metByPartUid = metByPartUid,
    source = source,
    computedAtMs = computedAtMs,
    definition = definition,
)

/** A CATEGORY achievement names its category by uid; one of a deleted category keeps no reference (A-EXP-2). */
internal fun AchievementEntity.toExported(uidOf: Map<Long, String>) = ExportedAchievement(
    uid = uid,
    kind = kind,
    scope = scope,
    threshold = threshold,
    earnedDay = LocalDate.ofEpochDay(earnedDay).toString(),
    earnedAt = Instant.ofEpochMilli(earnedAtMs).toString(),
    source = source,
    ruleUid = ruleUid.ifEmpty { null },
    ruleName = ruleName,
    scopeRef = if (scope == CATEGORY) scopeRef.toLongOrNull()?.let(uidOf::get) else scopeRef.ifEmpty { null },
    scopeName = scopeName,
)

internal fun GoalGroupEntity.toExported(ruleUids: List<String>) = ExportedGoalGroup(
    uid = uid,
    name = name,
    icon = icon,
    createdAt = Instant.ofEpochMilli(createdAtMs).toString(),
    ruleUids = ruleUids.sorted(),
)

/** MON, TUE, ... (EXPORT_FORMAT §5). */
private fun DayOfWeek.short(): String = name.substring(0, DAY_LETTERS)

private const val CUSTOM = "CUSTOM"
internal const val CATEGORY = "CATEGORY"
private const val DAY_LETTERS = 3
