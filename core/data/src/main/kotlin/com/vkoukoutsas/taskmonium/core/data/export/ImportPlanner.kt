package com.vkoukoutsas.taskmonium.core.data.export

import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.ImportBatch
import com.vkoukoutsas.taskmonium.core.database.model.ImportedAchievement
import com.vkoukoutsas.taskmonium.core.database.model.ImportedApp
import com.vkoukoutsas.taskmonium.core.database.model.ImportedGroup
import com.vkoukoutsas.taskmonium.core.database.model.ImportedRule
import com.vkoukoutsas.taskmonium.core.database.model.SessionWindow
import com.vkoukoutsas.taskmonium.core.model.ImportCounts
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.portability.DeviceEntry
import com.vkoukoutsas.taskmonium.core.portability.ExportArchive
import com.vkoukoutsas.taskmonium.core.portability.ExportedAchievement
import com.vkoukoutsas.taskmonium.core.portability.ExportedRule
import com.vkoukoutsas.taskmonium.core.portability.RuleResultRow
import com.vkoukoutsas.taskmonium.core.portability.SessionRow
import com.vkoukoutsas.taskmonium.core.portability.parseArgbColor
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/** A stored session's identity within its phone. */
internal data class SessionKey(val packageName: String, val startMs: Long)

/** What this phone already holds, read just before planning. */
internal data class LocalState(
    /** This installation's export id. */
    val currentDeviceId: String,
    val devices: List<DeviceEntity>,
    /** Start of the earliest session this phone stored, null when none. */
    val earliestLocalStartMs: Long?,
    val categories: List<CategoryEntity>,
    val apps: List<AppEntity>,
    val ruleUids: Set<String>,
    val goalEntryUids: Set<String>,
    /** Stored sessions of each other phone named in the export. */
    val storedKeys: Map<String, Set<SessionKey>>,
    val nowMs: Long,
)

internal data class ImportPlan(val batch: ImportBatch, val counts: ImportCounts)

/**
 * DATA-08 / DATA-16 / DATA-09a: decides, without writing, what an export adds to this phone.
 *
 * Sessions belong to a phone. An id is resolved through `aliasOf` to the phone it stands for.
 *  - **This phone** (its current id, an earlier install marked as this phone, or the source when the user says so):
 *    only history from before the first session stored here is added, clipped to end there, as this phone's own
 *    (`device_id` NULL). Android's log and ingestion own everything after it.
 *  - **Another phone:** kept under its id. Inside the export's coverage windows its stored sessions are replaced, but
 *    only by an export newer than the last one imported for it; elsewhere rows are only added.
 * Categories match by uid, then by name; apps, goals and entries by package or uid. What this phone already has is
 * kept as it is: an import never overwrites a local choice. [source] is the user's answer to "whose export is this?",
 * used only when this phone does not know the file's phone yet.
 */
internal class ImportPlanner(
    private val archive: ExportArchive,
    private val local: LocalState,
    private val source: ImportSource,
) {
    private val manifest = archive.manifest
    private val exportedAtMs = Instant.parse(manifest.exportedAt).toEpochMilli()
    private val canonical = canonicalDeviceMap(manifest.devices)
    private val sourceId = canonicalOf(manifest.sourceDevice.id)
    private val thisPhoneIds = local.devices.filter { it.thisPhone }.map { it.id }.toSet() + local.currentDeviceId

    /** What this phone knows about the file's phone wins over the user's answer. */
    val effectiveSource: ImportSource = knownSource() ?: source

    fun plan(): ImportPlan {
        val byPhone = archive.sessions.groupBy { canonicalOf(it.deviceId) }
        val (mine, others) = byPhone.entries.partition { isThisPhone(it.key) }
        val sessions = SessionPart()
        sessions.addThisPhone(mine.flatMap { it.value })
        others.forEach { (id, rows) -> sessions.addOtherPhone(id, rows) }
        val categories = categories()
        val apps = apps(categories.uidMap)
        val rules = rules(categories.uidMap)
        val entries = goalEntries()
        val batch = ImportBatch(
            devices = devices(sessions.newerPhones),
            replaceWindows = sessions.windows,
            sessions = sessions.rows,
            categories = categories.added,
            newApps = apps.added,
            appCategories = apps.categories,
            appHidden = apps.hidden,
            rules = rules.first,
            goalEntries = entries.first,
            ruleParts = ruleParts(rules.first),
            ruleResults = archive.ruleResults.map { it.toEntity() },
            achievements = archive.achievements.mapNotNull { it.toImported(categories.uidMap) },
            goalGroups = archive.goalGroups.map { group ->
                val entity =
                    GoalGroupEntity(group.uid, group.name, group.icon, Instant.parse(group.createdAt).toEpochMilli())
                ImportedGroup(entity, group.ruleUids)
            },
        )
        val counts = ImportCounts(
            sessionsAdded = sessions.added,
            sessionsSkipped = sessions.skipped,
            sessionsRemoved = sessions.removed,
            categoriesAdded = categories.added.size,
            categoriesKept = categories.kept,
            appsAdded = apps.added.size,
            goalsAdded = rules.first.size,
            goalsSkipped = rules.second,
            entriesAdded = entries.first.size,
            entriesSkipped = entries.second,
        )
        return ImportPlan(batch, counts)
    }

    /** Whose export this is, when this phone already knows it; null when the user has to say. */
    fun knownSource(): ImportSource? {
        val ids = canonical.filterValues { it == sourceId }.keys + sourceId
        return when {
            ids.any { it in thisPhoneIds } -> ImportSource.THIS_PHONE
            local.devices.any { it.id in ids } -> ImportSource.OTHER_PHONE
            else -> null
        }
    }

    private fun canonicalOf(id: String) = canonical[id] ?: id

    private fun isThisPhone(id: String): Boolean = id in thisPhoneIds ||
        canonical.any { (alias, of) -> of == id && alias in thisPhoneIds } ||
        (id == sourceId && effectiveSource == ImportSource.THIS_PHONE)

    /** Every phone of the file except this installation, marked as this phone or not. */
    private fun devices(newerPhones: Set<String>): List<DeviceEntity> {
        val stored = local.devices.associateBy { it.id }
        return manifest.devices.filter { it.id != local.currentDeviceId }.map { entry ->
            val known = stored[entry.id]
            DeviceEntity(
                id = entry.id,
                label = known?.label ?: entry.label,
                thisPhone = known?.thisPhone ?: isThisPhone(canonicalOf(entry.id)),
                lastExportMs = if (entry.id in newerPhones) exportedAtMs else known?.lastExportMs,
                importedAtMs = local.nowMs,
            )
        }
    }

    private inner class SessionPart {
        val rows = ArrayList<UsageSessionEntity>()
        val windows = ArrayList<SessionWindow>()
        val newerPhones = HashSet<String>()
        var added = 0
        var skipped = 0
        var removed = 0

        fun addThisPhone(sessions: List<SessionRow>) {
            val before = local.earliestLocalStartMs ?: Long.MAX_VALUE
            val kept = longestPerStart(sessions).filter { it.startMs < before }
            kept.mapTo(rows) { it.toEntity(deviceId = null, endMs = minOf(it.endMs, before)) }
            added += kept.size
            skipped += sessions.size - kept.size
        }

        fun addOtherPhone(id: String, sessions: List<SessionRow>) {
            val stored = local.storedKeys[id].orEmpty()
            val unique = longestPerStart(sessions)
            val inFile = unique.mapTo(HashSet()) { SessionKey(it.packageName, it.startMs) }
            val aliasIds = canonical.filterValues { it == id }.keys + id
            val lastExport = local.devices.filter { it.id in aliasIds }.mapNotNull { it.lastExportMs }.maxOrNull()
            if (lastExport == null || exportedAtMs > lastExport) {
                newerPhones += aliasIds
                manifest.coverage.filter { canonicalOf(it.deviceId) == id }.forEach { coverage ->
                    val from = Instant.parse(coverage.from).toEpochMilli()
                    val to = Instant.parse(coverage.to).toEpochMilli()
                    windows += SessionWindow(id, from, to)
                    removed += stored.count { it.startMs in from until to && it !in inFile }
                }
            }
            unique.mapTo(rows) { it.toEntity(deviceId = id, endMs = it.endMs) }
            val new = inFile.count { it !in stored }
            added += new
            skipped += sessions.size - new
        }

        /** One row per (package, start) of a phone, the longest: aliases of one phone may repeat a session. */
        private fun longestPerStart(sessions: List<SessionRow>): List<SessionRow> =
            sessions.groupBy { SessionKey(it.packageName, it.startMs) }.values.map { same -> same.maxBy { it.endMs } }
    }

    private class CategoryPart(val added: List<CategoryEntity>, val kept: Int, val uidMap: Map<String, String>)

    private fun categories(): CategoryPart {
        val byUid = local.categories.associateBy { it.uid }
        val byName = local.categories.associateBy { it.name.trim().lowercase(Locale.ROOT) }
        var nextSort = (local.categories.maxOfOrNull { it.sortOrder } ?: -1) + 1
        val added = ArrayList<CategoryEntity>()
        val uidMap = HashMap<String, String>()
        archive.categories.sortedBy { it.sortOrder }.forEach { category ->
            val match = byUid[category.uid] ?: byName[category.name.trim().lowercase(Locale.ROOT)]
            uidMap[category.uid] = match?.uid ?: category.uid
            if (match == null) {
                added += CategoryEntity(
                    name = category.name,
                    colorArgb = parseArgbColor(category.colorArgb),
                    iconKey = category.iconKey,
                    sortOrder = nextSort++,
                    uid = category.uid,
                )
            }
        }
        return CategoryPart(added, archive.categories.size - added.size, uidMap)
    }

    private class AppPart(
        val added: List<ImportedApp>,
        val categories: List<Pair<String, String>>,
        val hidden: List<Pair<String, Boolean>>,
    )

    private fun apps(uidMap: Map<String, String>): AppPart {
        val stored = local.apps.associateBy { it.packageName }
        val added = ArrayList<ImportedApp>()
        val categories = ArrayList<Pair<String, String>>()
        val hidden = ArrayList<Pair<String, Boolean>>()
        archive.apps.forEach { app ->
            val categoryUid = app.categoryUid?.let(uidMap::get)
            val mine = stored[app.packageName]
            if (mine == null) {
                val entity = AppEntity(
                    packageName = app.packageName,
                    label = app.label,
                    systemCategory = app.systemCategory,
                    // Ingestion marks it installed when this phone uses it.
                    isInstalled = false,
                    excludedByDefault = if (app.hiddenByUser == null) app.hidden else false,
                    userExcluded = app.hiddenByUser,
                    firstSeenMillis = Instant.parse(app.firstSeen).toEpochMilli(),
                )
                added += ImportedApp(entity, categoryUid)
            } else {
                if (mine.categoryId == null && categoryUid != null) categories += app.packageName to categoryUid
                val choice = app.hiddenByUser
                if (mine.userExcluded == null && choice != null) hidden += app.packageName to choice
            }
        }
        return AppPart(added, categories, hidden)
    }

    /** New goals and how many this phone already has. */
    private fun rules(uidMap: Map<String, String>): Pair<List<ImportedRule>, Int> {
        val (known, new) = archive.rules.partition { it.uid in local.ruleUids }
        return new.map { ImportedRule(it.toEntity(), it.target.categoryUid?.let(uidMap::get)) } to known.size
    }

    /** CMB-06: the links of each new combined goal, in order; known combined goals keep the parts they have here. */
    private fun ruleParts(added: List<ImportedRule>): List<RulePartEntity> {
        val newUids = added.mapTo(HashSet()) { it.rule.uid }
        return archive.rules.filter { it.uid in newUids }.flatMap { rule ->
            rule.parts.mapIndexed { position, part -> RulePartEntity(rule.uid, part, position) }
        }
    }

    /** New log entries (of a goal this phone has or gets) and how many are skipped. */
    private fun goalEntries(): Pair<List<GoalEntryEntity>, Int> {
        val goals = local.ruleUids + archive.rules.map { it.uid }
        val new = archive.goalEntries.filter { it.uid !in local.goalEntryUids && it.ruleUid in goals }.map {
            GoalEntryEntity(
                uid = it.uid,
                ruleUid = it.ruleUid,
                day = it.day.toEpochDay(),
                loggedAtMs = it.loggedAtMs,
                amount = it.amount,
                note = it.note,
            )
        }
        return new to archive.goalEntries.size - new.size
    }
}

/** Resolves multi-hop `aliasOf` chains (e.g. A -> B -> C) to their root id, guarding cycles. */
internal fun canonicalDeviceMap(devices: List<DeviceEntry>): Map<String, String> {
    val rawAlias = devices.associate { it.id to it.aliasOf }
    return devices.associate { entry -> entry.id to resolveCanonical(entry.id, rawAlias) }
}

@Suppress("ReturnCount") // early exits per match rule
private fun resolveCanonical(id: String, rawAlias: Map<String, String?>): String {
    var cur = id
    val path = ArrayList<String>()
    val seen = HashMap<String, Int>()
    while (cur !in seen) {
        seen[cur] = path.size
        path += cur
        val next = rawAlias[cur] ?: return cur
        if (next == cur) return cur
        cur = next
    }
    val cycleStart = seen.getValue(cur)
    return path.subList(cycleStart, path.size).min()
}

private fun SessionRow.toEntity(deviceId: String?, endMs: Long) = UsageSessionEntity(
    packageName = packageName,
    startMillis = startMs,
    endMillis = endMs,
    dayEpoch = day.toEpochDay(),
    deviceId = deviceId,
)

private fun RuleResultRow.toEntity() = RuleResultEntity(
    ruleUid = ruleUid,
    unit = unit,
    windowStartDay = firstDay.toEpochDay(),
    windowEndDay = lastDay.toEpochDay(),
    status = status,
    amount = amount,
    target = target,
    metByPartUid = metByPartUid,
    definition = definition,
    source = source,
    computedAtMs = computedAtMs,
)

/**
 * ACH-06: imported achievements were celebrated on the phone that earned them (A-EXP-3). A CATEGORY one is matched to
 * this phone's category (by uid or name, as categories are); one without a category reference is skipped (A-EXP-2).
 */
private fun ExportedAchievement.toImported(uidMap: Map<String, String>): ImportedAchievement? {
    val categoryUid = if (scope == CATEGORY) scopeRef?.let(uidMap::get) ?: return null else null
    val entity = AchievementEntity(
        uid = uid,
        kind = kind,
        ruleUid = ruleUid.orEmpty(),
        ruleName = ruleName,
        scope = scope,
        scopeRef = if (categoryUid != null) "" else scopeRef.orEmpty(),
        scopeName = scopeName,
        threshold = threshold,
        earnedDay = LocalDate.parse(earnedDay).toEpochDay(),
        earnedAtMs = Instant.parse(earnedAt).toEpochMilli(),
        source = source,
        celebrated = true,
    )
    return ImportedAchievement(entity, categoryUid)
}

/** The reverse of `UsageRuleEntity.toExported`; the category is resolved in the import transaction. */
internal fun ExportedRule.toEntity() = UsageRuleEntity(
    uid = uid,
    targetType = target.type,
    targetPackage = target.packageName,
    targetLabel = target.label,
    type = type,
    minutesPerDay = amount,
    activeDaysMask = DayOfWeek.entries.filter { it.name.take(DAY_LETTERS) in activeDays }
        .fold(0) { mask, day -> mask or (1 shl day.ordinal) },
    enabled = enabled,
    periodType = period.type,
    periodStart = period.startDay?.let { LocalDate.parse(it).toEpochDay() },
    periodEnd = period.endDay?.let { LocalDate.parse(it).toEpochDay() },
    metric = if (metric == CUSTOM) CUSTOM_METRIC else metric,
    targetActivity = target.activity,
    customKind = custom?.kind,
    customUnit = custom?.unit,
    customStep = custom?.step ?: 1,
    icon = icon,
    reminderMinute = reminderMinute,
    archivedAt = archivedAt?.let { Instant.parse(it).toEpochMilli() },
    partOnly = partOnly,
    repeatUnit = repeatUnit,
    repeatCount = repeatCount,
)

private const val DAY_LETTERS = 3
private const val CUSTOM = "CUSTOM"

/** What a custom goal stores in `usage_rules.metric` (RuleTarget.Custom.metric). */
private const val CUSTOM_METRIC = "CUSTOM_COUNT"
