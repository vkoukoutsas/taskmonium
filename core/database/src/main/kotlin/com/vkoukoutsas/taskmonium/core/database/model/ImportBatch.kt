package com.vkoukoutsas.taskmonium.core.database.model

import androidx.room.ColumnInfo
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.FitnessHourEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HiddenActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity

/** A stored session's identity within its device (with the device id: the unique index of schema 9). */
data class SessionKeyRow(
    @ColumnInfo(name = "package_name") val packageName: String,
    @ColumnInfo(name = "start_ms") val startMs: Long,
)

/** Sessions of [deviceId] starting in `[fromMs, toMs)`: replaced by a newer export's coverage window (§3.1). */
data class SessionWindow(val deviceId: String, val fromMs: Long, val toMs: Long)

/** An app new to this phone; its category is resolved by uid inside the transaction. */
data class ImportedApp(val app: AppEntity, val categoryUid: String?)

/** A goal new to this phone; [categoryUid] is resolved inside the transaction (categories are inserted first). */
data class ImportedRule(val rule: UsageRuleEntity, val categoryUid: String?)

/**
 * ACH-06: an achievement new to this phone. A CATEGORY achievement names its category by [categoryUid], resolved to
 * this phone's category id inside the transaction (A-EXP-2).
 */
data class ImportedAchievement(val achievement: AchievementEntity, val categoryUid: String? = null)

/** ACH-07: a group new to this phone and its goals; a member is written only when the goal exists after the import. */
data class ImportedGroup(val group: GoalGroupEntity, val ruleUids: List<String>)

/**
 * DATA-08: everything one import writes, prepared before the transaction so that [ImportDao.apply] only writes.
 * [appCategories] and [appHidden] are applied only where this phone has no value of its own (DATA-16).
 */
data class ImportBatch(
    val devices: List<DeviceEntity> = emptyList(),
    val replaceWindows: List<SessionWindow> = emptyList(),
    val sessions: List<UsageSessionEntity> = emptyList(),
    val categories: List<CategoryEntity> = emptyList(),
    val newApps: List<ImportedApp> = emptyList(),
    val appCategories: List<Pair<String, String>> = emptyList(),
    val appHidden: List<Pair<String, Boolean>> = emptyList(),
    val rules: List<ImportedRule> = emptyList(),
    val goalEntries: List<GoalEntryEntity> = emptyList(),
    /** CMB-06: the parts of new combined goals; a link is written only when both goals exist after the import. */
    val ruleParts: List<RulePartEntity> = emptyList(),
    /** GOAL-10: stored results; one this phone already has for the same window is kept. */
    val ruleResults: List<RuleResultEntity> = emptyList(),
    val achievements: List<ImportedAchievement> = emptyList(),
    val goalGroups: List<ImportedGroup> = emptyList(),
    /** DNT-09: kept daily totals ("Other"); a day this phone already has for the app is kept. */
    val retainedTotals: List<RetainedDailyTotalEntity> = emptyList(),
    /** FIT-16: fitness rows; an hour, session or value this phone already has is kept (its sync is newer). */
    val fitnessHours: List<FitnessHourEntity> = emptyList(),
    val activitySessions: List<ActivitySessionEntity> = emptyList(),
    val activityValues: List<ActivitySessionValueEntity> = emptyList(),
    val hiddenActivities: List<HiddenActivitySessionEntity> = emptyList(),
    /** HCD-16: health records and sleep; ones this phone already has are kept. */
    val healthRecords: List<HealthRecordEntity> = emptyList(),
    val healthValues: List<HealthRecordValueEntity> = emptyList(),
    val sleepSessions: List<SleepSessionEntity> = emptyList(),
    val sleepStages: List<SleepStageEntity> = emptyList(),
)

/** What [ImportDao.apply] actually wrote. */
data class ImportOutcome(
    val sessionsAdded: Int,
    val sessionsRemoved: Int,
    val categoriesAdded: Int,
    val appsAdded: Int,
    val rulesAdded: Int,
    val entriesAdded: Int,
)
