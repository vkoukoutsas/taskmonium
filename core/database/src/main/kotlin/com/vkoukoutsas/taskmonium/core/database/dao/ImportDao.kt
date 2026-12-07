package com.vkoukoutsas.taskmonium.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupMemberEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.DayBoundsRow
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import com.vkoukoutsas.taskmonium.core.database.model.ImportOutcome
import com.vkoukoutsas.taskmonium.core.database.model.SessionKeyRow

/** Room returns -1 for a row an IGNORE insert skipped. */
private const val NOT_INSERTED = -1L
private const val CATEGORY = "CATEGORY"

/**
 * DATA-08 / DATA-16: reads what an import plan needs and writes a prepared [ImportBatch] in one transaction, so an
 * import is applied completely or not at all. Every insert ignores what is already there (sessions by device, package
 * and start; categories, goals and entries by uid), which makes importing the same file twice add nothing.
 */
@Suppress("TooManyFunctions") // one statement per table the import touches
@Dao
interface ImportDao {

    @Transaction
    @Suppress("CyclomaticComplexMethod") // one insert per table, in dependency order
    suspend fun apply(batch: ImportBatch): ImportOutcome {
        batch.devices.forEach { upsertDevice(it) }
        val startRanges = ArrayList<LongRange>()
        var removed = 0
        batch.replaceWindows.forEach { window ->
            val bounds = sessionDayBounds(window.deviceId, window.fromMs, window.toMs)
            val count = deleteDeviceSessions(window.deviceId, window.fromMs, window.toMs)
            removed += count
            val firstDay = bounds.firstDay
            val lastDay = bounds.lastDay
            if (count > 0 && firstDay != null && lastDay != null) {
                startRanges += firstDay..(lastDay + 1)
            }
        }
        val sessionsAdded = insertSessions(batch.sessions).count { it != NOT_INSERTED }
        if (batch.sessions.isNotEmpty()) {
            startRanges += batch.sessions.minOf { it.dayEpoch }..(batch.sessions.maxOf { it.dayEpoch } + 1)
        }
        mergeDayRanges(startRanges).forEach { markStarts(it.first, it.last) }
        val categoriesAdded = insertCategories(batch.categories).count { it != NOT_INSERTED }
        val appsAdded = batch.newApps.count { (app, uid) ->
            insertApp(app.copy(categoryId = uid?.let { categoryIdOf(it) })) != NOT_INSERTED
        }
        batch.appCategories.forEach { (packageName, uid) -> setCategoryIfUnset(packageName, uid) }
        batch.appHidden.forEach { (packageName, hidden) -> setHiddenIfUnset(packageName, hidden) }
        val rulesAdded = batch.rules.count { (rule, uid) ->
            val categoryId = uid?.let { categoryIdOf(it) }
            // A category goal whose category could not be matched becomes a disabled draft, as CAT-07 leaves it.
            val resolved = if (rule.targetType == CATEGORY && categoryId == null) {
                rule.copy(targetCategoryId = null, enabled = false)
            } else {
                rule.copy(targetCategoryId = categoryId)
            }
            insertRule(resolved) != NOT_INSERTED
        }
        // CMB-06: after the goals, so both ends of a link exist; a combined goal missing a part stays a draft.
        batch.ruleParts.forEach { insertRulePartIfBothExist(it.combinedUid, it.partUid, it.position) }
        val entriesAdded = insertGoalEntries(batch.goalEntries).count { it != NOT_INSERTED }
        applyAchievementData(batch)
        insertRetainedTotals(batch.retainedTotals)
        insertFitness(batch)
        return ImportOutcome(sessionsAdded, removed, categoriesAdded, appsAdded, rulesAdded, entriesAdded)
    }

    /**
     * ACH-06: results, achievements and groups. What this phone has wins: a result for the same window, an achievement
     * already earned (same key) and a known group with its members stay as they are.
     */
    suspend fun applyAchievementData(batch: ImportBatch) {
        insertRuleResults(batch.ruleResults)
        batch.achievements.forEach { (achievement, categoryUid) ->
            val resolved = when {
                categoryUid == null -> achievement
                else -> categoryIdOf(categoryUid)?.let { achievement.copy(scopeRef = it.toString()) }
            }
            resolved?.let { insertAchievement(it) }
        }
        batch.goalGroups.forEach { (group, ruleUids) ->
            if (insertGroup(group) != NOT_INSERTED) ruleUids.forEach { insertGroupMemberIfGoalExists(group.uid, it) }
        }
    }

    // --- Reads for the plan --------------------------------------------------------------------------------------

    /** Stored sessions of another phone, to tell new rows from ones already imported. */
    @Query("SELECT package_name, start_ms FROM usage_sessions WHERE device_id = :deviceId")
    suspend fun sessionKeysOf(deviceId: String): List<SessionKeyRow>

    @Query("SELECT uid FROM usage_rules")
    suspend fun ruleUids(): List<String>

    @Query("SELECT uid FROM goal_entries")
    suspend fun goalEntryUids(): List<String>

    // --- Writes ----------------------------------------------------------------------------------------------------

    @Upsert
    suspend fun upsertDevice(device: DeviceEntity)

    @Query(
        "SELECT MIN(day_epoch) AS firstDay, MAX(day_epoch) AS lastDay FROM usage_sessions " +
            "WHERE device_id = :deviceId AND start_ms >= :fromMs AND start_ms < :toMs",
    )
    suspend fun sessionDayBounds(deviceId: String, fromMs: Long, toMs: Long): DayBoundsRow

    @Query("DELETE FROM usage_sessions WHERE device_id = :deviceId AND start_ms >= :fromMs AND start_ms < :toMs")
    suspend fun deleteDeviceSessions(deviceId: String, fromMs: Long, toMs: Long): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSessions(sessions: List<UsageSessionEntity>): List<Long>

    /** Same as [UsageSessionDao.markStarts]. */
    @Query(
        "UPDATE usage_sessions SET is_start = CASE WHEN " + CONTINUES_A_PIECE + " THEN 0 ELSE 1 END " +
            "WHERE day_epoch BETWEEN :fromDay AND :toDay",
    )
    suspend fun markStarts(fromDay: Long, toDay: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertCategories(categories: List<CategoryEntity>): List<Long>

    @Query("SELECT id FROM categories WHERE uid = :uid")
    suspend fun categoryIdOf(uid: String): Long?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertApp(app: AppEntity): Long

    @Query(
        """
        UPDATE apps SET category_id = (SELECT id FROM categories WHERE uid = :categoryUid)
        WHERE package_name = :packageName AND category_id IS NULL
        """,
    )
    suspend fun setCategoryIfUnset(packageName: String, categoryUid: String)

    @Query("UPDATE apps SET user_excluded = :hidden WHERE package_name = :packageName AND user_excluded IS NULL")
    suspend fun setHiddenIfUnset(packageName: String, hidden: Boolean)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRule(rule: UsageRuleEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGoalEntries(entries: List<GoalEntryEntity>): List<Long>

    /** A foreign key error is not ignored by OR IGNORE, so the link is written only when both goals exist. */
    @Query(
        """
        INSERT OR IGNORE INTO rule_parts (combined_uid, part_uid, position)
        SELECT :combinedUid, :partUid, :position
        WHERE EXISTS (SELECT 1 FROM usage_rules WHERE uid = :combinedUid)
          AND EXISTS (SELECT 1 FROM usage_rules WHERE uid = :partUid)
        """,
    )
    suspend fun insertRulePartIfBothExist(combinedUid: String, partUid: String, position: Int)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRuleResults(results: List<RuleResultEntity>): List<Long>

    /** FIT-16: values only of sessions stored after the insert, so the foreign key always holds. */
    suspend fun insertFitness(batch: ImportBatch) {
        insertFitnessHours(batch.fitnessHours)
        insertActivitySessions(batch.activitySessions)
        val ids = batch.activitySessions.map { it.hcId }.toSet()
        insertActivityValues(batch.activityValues.filter { it.sessionId in ids })
        insertHiddenActivities(batch.hiddenActivities)
        // HCD-16: children only of parents stored after the insert, so the foreign keys always hold.
        insertHealthRecords(batch.healthRecords)
        val records = batch.healthRecords.map { it.hcId }.toSet()
        insertHealthValues(batch.healthValues.filter { it.recordId in records })
        insertSleepSessions(batch.sleepSessions)
        val sleep = batch.sleepSessions.map { it.hcId }.toSet()
        insertSleepStages(batch.sleepStages.filter { it.sessionId in sleep })
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHealthRecords(rows: List<HealthRecordEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHealthValues(rows: List<HealthRecordValueEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSleepSessions(rows: List<SleepSessionEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSleepStages(rows: List<SleepStageEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFitnessHours(rows: List<FitnessHourEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActivitySessions(rows: List<ActivitySessionEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertActivityValues(rows: List<ActivitySessionValueEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHiddenActivities(rows: List<HiddenActivitySessionEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRetainedTotals(totals: List<RetainedDailyTotalEntity>): List<Long>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAchievement(achievement: AchievementEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroup(group: GoalGroupEntity): Long

    @Query(
        """
        INSERT OR IGNORE INTO goal_group_members (group_uid, rule_uid)
        SELECT :groupUid, :ruleUid WHERE EXISTS (SELECT 1 FROM usage_rules WHERE uid = :ruleUid)
        """,
    )
    suspend fun insertGroupMemberIfGoalExists(groupUid: String, ruleUid: String)

    // --- Consistent export snapshots (REV-08) ----------------------------------------------------------------------

    @Transaction
    suspend fun readExportMetadata(): ExportMetadataSnapshot = ExportMetadataSnapshot(
        apps = exportApps(),
        categories = exportCategories(),
        rules = exportRules(),
        ruleParts = exportRuleParts(),
        goalEntries = exportGoalEntries(),
        dayBounds = exportDayBounds(),
        earliestSessionStart = exportEarliestSessionStart(),
        devices = exportDevices(),
        ruleResults = exportRuleResults(),
        achievements = exportAchievements(),
        goalGroups = exportGoalGroups(),
        goalGroupMembers = exportGoalGroupMembers(),
        trackingPolicies = exportTrackingPolicies(),
        retainedTotals = exportRetainedTotals(),
    )

    @Transaction
    suspend fun readFitnessSnapshot(): FitnessSnapshot = FitnessSnapshot(
        hours = exportFitnessHours(),
        sessions = exportActivitySessions(),
        values = exportActivitySessionValues(),
        hidden = exportHiddenActivities(),
    )

    @Transaction
    suspend fun readHealthSnapshot(): HealthSnapshot = HealthSnapshot(
        records = exportHealthRecords(),
        values = exportHealthValues(),
        sleep = exportSleepSessions(),
        stages = exportSleepStages(),
    )

    @Query("SELECT * FROM usage_sessions WHERE day_epoch BETWEEN :fromDay AND :toDay ORDER BY start_ms, package_name")
    suspend fun exportSessionsOfDays(fromDay: Long, toDay: Long): List<UsageSessionEntity>

    @Query("SELECT * FROM apps ORDER BY package_name")
    suspend fun exportApps(): List<AppEntity>

    @Query("SELECT * FROM categories ORDER BY sort_order, name COLLATE NOCASE")
    suspend fun exportCategories(): List<CategoryEntity>

    @Query("SELECT * FROM usage_rules ORDER BY id")
    suspend fun exportRules(): List<UsageRuleEntity>

    @Query("SELECT * FROM rule_parts ORDER BY combined_uid, position")
    suspend fun exportRuleParts(): List<RulePartEntity>

    @Query("SELECT * FROM goal_entries ORDER BY day, logged_at, id")
    suspend fun exportGoalEntries(): List<GoalEntryEntity>

    @Query("SELECT MIN(day_epoch) AS firstDay, MAX(day_epoch) AS lastDay FROM usage_sessions")
    suspend fun exportDayBounds(): DayBoundsRow

    @Query(
        "SELECT MIN(start_ms) FROM usage_sessions WHERE device_id IS NULL AND day_epoch <= " +
            "(SELECT MIN(day_epoch) FROM usage_sessions WHERE device_id IS NULL) + 2",
    )
    suspend fun exportEarliestSessionStart(): Long?

    @Query("SELECT * FROM devices ORDER BY id")
    suspend fun exportDevices(): List<DeviceEntity>

    @Query("SELECT * FROM rule_results ORDER BY rule_uid, unit, window_start_day")
    suspend fun exportRuleResults(): List<RuleResultEntity>

    @Query("SELECT * FROM achievements")
    suspend fun exportAchievements(): List<AchievementEntity>

    @Query("SELECT * FROM goal_groups")
    suspend fun exportGoalGroups(): List<GoalGroupEntity>

    @Query("SELECT * FROM goal_group_members")
    suspend fun exportGoalGroupMembers(): List<GoalGroupMemberEntity>

    @Query("SELECT * FROM tracking_policies")
    suspend fun exportTrackingPolicies(): List<TrackingPolicyEntity>

    @Query("SELECT * FROM retained_daily_totals ORDER BY day_epoch, package_name")
    suspend fun exportRetainedTotals(): List<RetainedDailyTotalEntity>

    @Query("SELECT * FROM fitness_hourly")
    suspend fun exportFitnessHours(): List<FitnessHourEntity>

    @Query("SELECT * FROM activity_sessions")
    suspend fun exportActivitySessions(): List<ActivitySessionEntity>

    @Query("SELECT * FROM activity_session_values")
    suspend fun exportActivitySessionValues(): List<ActivitySessionValueEntity>

    @Query("SELECT * FROM hidden_activity_sessions")
    suspend fun exportHiddenActivities(): List<HiddenActivitySessionEntity>

    @Query("SELECT * FROM health_records")
    suspend fun exportHealthRecords(): List<HealthRecordEntity>

    @Query("SELECT * FROM health_record_values")
    suspend fun exportHealthValues(): List<HealthRecordValueEntity>

    @Query("SELECT * FROM sleep_sessions")
    suspend fun exportSleepSessions(): List<SleepSessionEntity>

    @Query("SELECT * FROM sleep_stages")
    suspend fun exportSleepStages(): List<SleepStageEntity>
}

@Suppress("LongParameterList") // one field per exported metadata table read atomically
data class ExportMetadataSnapshot(
    val apps: List<AppEntity>,
    val categories: List<CategoryEntity>,
    val rules: List<UsageRuleEntity>,
    val ruleParts: List<RulePartEntity>,
    val goalEntries: List<GoalEntryEntity>,
    val dayBounds: DayBoundsRow,
    val earliestSessionStart: Long?,
    val devices: List<DeviceEntity>,
    val ruleResults: List<RuleResultEntity>,
    val achievements: List<AchievementEntity>,
    val goalGroups: List<GoalGroupEntity>,
    val goalGroupMembers: List<GoalGroupMemberEntity>,
    val trackingPolicies: List<TrackingPolicyEntity>,
    val retainedTotals: List<RetainedDailyTotalEntity>,
)

data class FitnessSnapshot(
    val hours: List<FitnessHourEntity>,
    val sessions: List<ActivitySessionEntity>,
    val values: List<ActivitySessionValueEntity>,
    val hidden: List<HiddenActivitySessionEntity>,
)

data class HealthSnapshot(
    val records: List<HealthRecordEntity>,
    val values: List<HealthRecordValueEntity>,
    val sleep: List<SleepSessionEntity>,
    val stages: List<SleepStageEntity>,
)

private fun mergeDayRanges(ranges: List<LongRange>): List<LongRange> {
    if (ranges.isEmpty()) return emptyList()
    val sorted = ranges.sortedBy { it.first }
    val merged = ArrayList<LongRange>(sorted.size)
    var current = sorted.first()
    for (i in 1 until sorted.size) {
        val next = sorted[i]
        if (next.first <= current.last + 1) {
            current = current.first..maxOf(current.last, next.last)
        } else {
            merged += current
            current = next
        }
    }
    merged += current
    return merged
}
