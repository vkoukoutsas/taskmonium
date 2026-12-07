package com.vkoukoutsas.taskmonium.core.database

import androidx.room.Database
import androidx.room.RoomDatabase
import com.vkoukoutsas.taskmonium.core.database.dao.AchievementDao
import com.vkoukoutsas.taskmonium.core.database.dao.AppDao
import com.vkoukoutsas.taskmonium.core.database.dao.CategoryDao
import com.vkoukoutsas.taskmonium.core.database.dao.DeviceDao
import com.vkoukoutsas.taskmonium.core.database.dao.FitnessDao
import com.vkoukoutsas.taskmonium.core.database.dao.GoalEntryDao
import com.vkoukoutsas.taskmonium.core.database.dao.GoalGroupDao
import com.vkoukoutsas.taskmonium.core.database.dao.HealthRecordDao
import com.vkoukoutsas.taskmonium.core.database.dao.ImportDao
import com.vkoukoutsas.taskmonium.core.database.dao.PrivacyDao
import com.vkoukoutsas.taskmonium.core.database.dao.RetentionDao
import com.vkoukoutsas.taskmonium.core.database.dao.RuleResultDao
import com.vkoukoutsas.taskmonium.core.database.dao.UnlockEventDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageRuleDao
import com.vkoukoutsas.taskmonium.core.database.dao.UsageSessionDao
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseLapEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseRoutePointEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ExerciseSegmentEntity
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
import com.vkoukoutsas.taskmonium.core.database.entity.UnlockEventEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.safety.DatabaseFiles

/**
 * Schema version history:
 *   1 - usage_sessions, apps, categories, usage_rules (categories/rules tables used from M2/M3)
 *   2 - usage_rules: typed targets (target_package, target_category_id FK -> categories SET NULL), uid, target_label
 *       (GOAL-11 / CAT-07). Manual migration: [MIGRATION_1_2].
 *   3 - usage_rules: period_type (DAY | WEEK | MONTH | CUSTOM), period_start, period_end. [MIGRATION_2_3].
 *   4 - fitness from Health Connect (FIT-03): fitness_hourly, activity_sessions, activity_session_values; usage_rules
 *       metric (default SCREEN_TIME) and target_activity. Additive: [MIGRATION_3_4].
 *   5 - custom goals (CUS-02): goal_entries; usage_rules custom_kind, custom_unit, custom_step, icon,
 *       reminder_minute, archived_at. Additive: [MIGRATION_4_5].
 *   6 - usage_sessions is_start: whether a session is a new "open", stored instead of a sub-query per row
 *       (ARCH-03 C). Added column, values computed once: [MIGRATION_5_6].
 *   7 - every other Health Connect type (HCD-01): health_records + health_record_values, sleep_sessions + sleep_stages,
 *       exercise_segments, exercise_laps, exercise_route_points; activity_sessions end_zone_offset_s, notes,
 *       device_type, has_route, planned_session_id, deleted_in_hc_ms. Additive: [MIGRATION_6_7].
 *   8 - categories uid: a stable UUID per category for export and import (DATA-06). Added column, values filled once,
 *       unique index: [MIGRATION_7_8].
 *   9 - usage_sessions device_id (NULL = this phone) with a unique (device_id, package_name, start_ms) index, and the
 *       devices table of imported phones (DATA-08, DATA-09a). Additive: [MIGRATION_8_9].
 *  10 - combined goals (CMB-01): rule_parts (combined_uid, part_uid, position; FKs to usage_rules.uid, cascade) and
 *       usage_rules part_only. Additive: [MIGRATION_9_10].
 *  11 - stored goal results (GOAL-10): rule_results; usage_rules repeat_unit, repeat_count (CMB-07) and created_at_ms.
 *  12 - achievements (ACH-01) and goal groups (ACH-07): achievements, goal_groups, goal_group_members.
 *       Additive: [MIGRATION_10_11].
 *  13 - do-not-track (DNT-01): tracking_policies and retained_daily_totals. Additive: [MIGRATION_12_13].
 *  14 - unlocks (TRK-06): unlock_events (at_ms). Additive: [MIGRATION_13_14].
 *  15 - hidden activity sessions (FIT-19): hidden_activity_sessions (hc_id, hidden_at_ms). Additive: [MIGRATION_14_15].
 * Next changes -> bump DatabaseFiles.CURRENT_VERSION + migration + MigrationTest (INFRA-14). Register manual
 * migrations in DatabaseModule.
 */
@Database(
    entities = [
        UsageSessionEntity::class,
        AppEntity::class,
        CategoryEntity::class,
        UsageRuleEntity::class,
        FitnessHourEntity::class,
        ActivitySessionEntity::class,
        ActivitySessionValueEntity::class,
        GoalEntryEntity::class,
        HealthRecordEntity::class,
        HealthRecordValueEntity::class,
        SleepSessionEntity::class,
        SleepStageEntity::class,
        ExerciseSegmentEntity::class,
        ExerciseLapEntity::class,
        ExerciseRoutePointEntity::class,
        DeviceEntity::class,
        RulePartEntity::class,
        RuleResultEntity::class,
        AchievementEntity::class,
        GoalGroupEntity::class,
        GoalGroupMemberEntity::class,
        TrackingPolicyEntity::class,
        RetainedDailyTotalEntity::class,
        UnlockEventEntity::class,
        HiddenActivitySessionEntity::class,
    ],
    version = DatabaseFiles.CURRENT_VERSION,
    exportSchema = true,
    autoMigrations = [],
)
@Suppress("TooManyFunctions") // one DAO accessor per table group
abstract class TaskmoniumDatabase : RoomDatabase() {
    abstract fun usageSessionDao(): UsageSessionDao
    abstract fun appDao(): AppDao
    abstract fun categoryDao(): CategoryDao
    abstract fun usageRuleDao(): UsageRuleDao
    abstract fun fitnessDao(): FitnessDao
    abstract fun goalEntryDao(): GoalEntryDao
    abstract fun healthRecordDao(): HealthRecordDao
    abstract fun deviceDao(): DeviceDao
    abstract fun importDao(): ImportDao
    abstract fun ruleResultDao(): RuleResultDao
    abstract fun achievementDao(): AchievementDao
    abstract fun goalGroupDao(): GoalGroupDao
    abstract fun privacyDao(): PrivacyDao
    abstract fun unlockEventDao(): UnlockEventDao
    abstract fun retentionDao(): RetentionDao
}
