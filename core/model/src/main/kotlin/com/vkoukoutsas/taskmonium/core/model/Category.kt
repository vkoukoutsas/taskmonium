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

/** Usage of a whole category in a day or period (CAT-01). */
data class CategoryUsage(
    val category: Category?, // null = "Uncategorized"
    val foregroundMillis: Long,
    val apps: List<AppUsage>,
)

/** Colors offered when creating or editing a category (CAT-05). Readable on light and dark surfaces. */
object CategoryColors {
    val palette: List<Long> = listOf(
        0xFF00897B, // teal
        0xFF1E88E5, // blue
        0xFF5E35B1, // deep purple
        0xFFD81B60, // pink
        0xFFE53935, // red
        0xFFF4511E, // deep orange
        0xFFFFB300, // amber
        0xFF7CB342, // light green
        0xFF43A047, // green
        0xFF6D4C41, // brown
        0xFF546E7A, // blue grey
        0xFF8E24AA, // purple
    )
}

/**
 * CAT-02: the categories created once on first use, and the declared system categories whose apps they take.
 * UNDEFINED and ACCESSIBILITY stay uncategorized.
 */
data class DefaultCategory(val name: String, val colorArgb: Long, val systemCategories: Set<SystemAppCategory>)

object DefaultCategories {
    val all: List<DefaultCategory> = listOf(
        DefaultCategory("Social", 0xFF1E88E5, setOf(SystemAppCategory.SOCIAL)),
        DefaultCategory("Entertainment", 0xFFD81B60, setOf(SystemAppCategory.VIDEO, SystemAppCategory.AUDIO)),
        DefaultCategory("Games", 0xFF5E35B1, setOf(SystemAppCategory.GAME)),
        DefaultCategory("Productivity", 0xFF00897B, setOf(SystemAppCategory.PRODUCTIVITY)),
        DefaultCategory("News", 0xFFF4511E, setOf(SystemAppCategory.NEWS)),
        DefaultCategory("Navigation", 0xFF7CB342, setOf(SystemAppCategory.MAPS)),
        DefaultCategory("Photos", 0xFFFFB300, setOf(SystemAppCategory.IMAGE)),
    )

    /**
     * CAT-02: for an uncategorized app seen after the seeding, the existing category its declared system category
     * would have been seeded into ("Social" for a social app), matched by name (ignoring case); null when the app has
     * a category, declares none, or the user renamed or deleted that category.
     */
    fun suggestionFor(app: TrackedApp, categories: List<Category>): Category? = all
        .takeIf { app.categoryId == null }
        ?.firstOrNull { app.systemCategory in it.systemCategories }
        ?.let { default -> categories.firstOrNull { it.name.equals(default.name, ignoreCase = true) } }
}
