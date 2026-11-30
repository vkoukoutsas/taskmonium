package com.vkoukoutsas.taskmonium.core.model

/**
 * An app we have seen in the usage data. Metadata is cached in the DB so history stays readable
 * (label, category) even after the app is uninstalled.
 */
data class TrackedApp(
    val packageName: String,
    val label: String,
    /** User-assigned category (CAT epic); null = uncategorized. */
    val categoryId: Long? = null,
    /** Hidden from totals and lists (launchers, System UI, or user choice). */
    val isExcluded: Boolean = false,
    /** Category the developer declared in the manifest (`android:appCategory`); used to suggest a category. */
    val systemCategory: SystemAppCategory = SystemAppCategory.UNDEFINED,
    /** False when the app is no longer installed (label/icon come from the cache). */
    val isInstalled: Boolean = true,
)

/** Mirrors android.content.pm.ApplicationInfo.CATEGORY_* (kept platform-free here). */
enum class SystemAppCategory {
    GAME,
    AUDIO,
    VIDEO,
    IMAGE,
    SOCIAL,
    NEWS,
    MAPS,
    PRODUCTIVITY,
    ACCESSIBILITY,
    UNDEFINED,
}
