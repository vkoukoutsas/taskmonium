package com.vkoukoutsas.taskmonium.core.model

/**
 * A user-defined group of apps ("Social", "Work", "Learning"...). Each app belongs to at most one category.
 * Seeded on first run from [SystemAppCategory] suggestions (CAT-02); fully editable by the user.
 */
data class Category(
    val id: Long,
    val name: String,
    /** ARGB color used for chips and chart segments. */
    val colorArgb: Long,
    /** Key of a Material icon (resolved in core:ui), null = default icon. */
    val iconKey: String? = null,
    val sortOrder: Int = 0,
)

/** Usage of a whole category on one day (CAT-04). */
data class CategoryUsage(
    val category: Category?, // null = "Uncategorized"
    val foregroundMillis: Long,
    val apps: List<AppUsage>,
)
