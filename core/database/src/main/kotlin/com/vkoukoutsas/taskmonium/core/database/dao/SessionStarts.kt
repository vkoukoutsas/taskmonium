package com.vkoukoutsas.taskmonium.core.database.dao

/**
 * RANGE-12 "opens": a row of `usage_sessions` is a genuine start unless a piece of the same app ends exactly where it
 * starts (a midnight split or an ingestion cutoff). The day bound keeps the lookup on the (package_name, day_epoch)
 * index. Written against the unaliased table so it works in an `UPDATE`; used by [UsageSessionDao.markStarts], which
 * stores the answer in `is_start` (ARCH-03 C) instead of asking it per row in every range query (~0.9 s per year query
 * at 100k sessions, LargeHistoryMeasurementTest). Schema 9: a piece continues only a piece of the same phone
 * (`device_id`, NULL = this phone), so an imported phone never merges with this one.
 */
const val CONTINUES_A_PIECE =
    """EXISTS (SELECT 1 FROM usage_sessions p
               WHERE p.package_name = usage_sessions.package_name
                 AND p.day_epoch BETWEEN usage_sessions.day_epoch - 1 AND usage_sessions.day_epoch
                 AND p.end_ms = usage_sessions.start_ms
                 AND p.device_id IS usage_sessions.device_id)"""

/** The rule as schema 6 had it (no `device_id` column yet), frozen for MIGRATION_5_6. */
const val CONTINUES_A_PIECE_V6 =
    """EXISTS (SELECT 1 FROM usage_sessions p
               WHERE p.package_name = usage_sessions.package_name
                 AND p.day_epoch BETWEEN usage_sessions.day_epoch - 1 AND usage_sessions.day_epoch
                 AND p.end_ms = usage_sessions.start_ms)"""
