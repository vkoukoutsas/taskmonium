package com.vkoukoutsas.taskmonium.core.portability

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** A small export with every kind of content, also kept as the golden sample in docs/schemas/v1/sample/. */
object Samples {
    const val PHONE = "6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44"
    const val OLD_PHONE = "0b7d9e12-5a3c-4f80-8d61-2c9e7a4b5f10"
    val NOTE = q("after the run, 'cold'") + "\nsecond line"
    private const val DOCS = "com.google.android.apps.docs"
    private const val SOCIAL = "c3a1d2e4-0000-4000-8000-000000000001"
    private const val WORK = "c3a1d2e4-0000-4000-8000-000000000002"
    private const val INSTAGRAM_LIMIT = "a1f0c9e2-0000-4000-8000-000000000001"
    private const val WATER = "a1f0c9e2-0000-4000-8000-000000000002"

    val categories = listOf(
        ExportedCategory(SOCIAL, "Social", "#FF00696B", "forum", 0),
        ExportedCategory(WORK, "Work, \"focus\"", "#FF3F51B5", null, 1),
    )

    val apps = listOf(
        ExportedApp("com.instagram.android", "Instagram", SOCIAL, false, null, "SOCIAL", true, "2025-03-02T08:11:00Z"),
        ExportedApp(DOCS, "Docs", WORK, false, null, "PRODUCTIVITY", true, "2025-03-02T08:12:00Z"),
        ExportedApp("com.android.launcher3", "Launcher", null, true, null, "UNDEFINED", true, "2025-03-02T08:00:00Z"),
        ExportedApp("org.example.old", "Old game", null, true, true, "GAME", false, "2025-04-10T19:30:00Z"),
    )

    val rules = listOf(
        ExportedRule(
            uid = INSTAGRAM_LIMIT,
            target = RuleTarget("APP", packageName = "com.instagram.android", label = "Instagram"),
            type = "LIMIT",
            metric = "SCREEN_TIME",
            amount = 30,
            period = RulePeriod("DAY"),
            activeDays = listOf("MON", "TUE", "WED", "THU", "FRI"),
            enabled = true,
        ),
        ExportedRule(
            uid = "a1f0c9e2-0000-4000-8000-000000000003",
            target = RuleTarget("CATEGORY", categoryUid = WORK, label = "Work"),
            type = "MIN_GOAL",
            metric = "SCREEN_TIME",
            amount = 600,
            period = RulePeriod("CUSTOM", "2026-11-01", "2026-11-30"),
            activeDays = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"),
            enabled = false,
            archivedAt = "2026-12-01T10:00:00Z",
        ),
        ExportedRule(
            uid = "a1f0c9e2-0000-4000-8000-000000000004",
            target = RuleTarget("FITNESS", activity = "CYCLING"),
            type = "MIN_GOAL",
            metric = "ACTIVITY_MINUTES",
            amount = 120,
            period = RulePeriod("WEEK"),
            activeDays = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"),
            enabled = true,
            reminderMinute = 1_080,
        ),
        ExportedRule(
            uid = WATER,
            target = RuleTarget("CUSTOM", label = "Water"),
            type = "MIN_GOAL",
            metric = "CUSTOM",
            amount = 8,
            period = RulePeriod("DAY"),
            activeDays = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN"),
            enabled = true,
            custom = CustomGoal("AMOUNT", "glasses", 1),
            icon = "💧", // droplet emoji
        ),
    )

    val sessions = listOf(
        SessionRow(OLD_PHONE, "com.instagram.android", 1_730_456_400_000, 1_730_457_000_000, LocalDate.of(2024, 11, 1)),
        SessionRow(PHONE, "com.instagram.android", 1_764_500_400_000, 1_764_501_120_000, LocalDate.of(2026, 11, 30)),
        SessionRow(PHONE, DOCS, 1_764_501_125_000, 1_764_501_300_000, LocalDate.of(2026, 11, 30)),
        SessionRow(PHONE, "com.android.launcher3", 1_764_543_600_000, 1_764_543_660_000, LocalDate.of(2026, 12, 1)),
    )

    val goalEntries = listOf(
        GoalEntryRow("e0000000-0000-4000-8000-000000000001", WATER, LocalDate.of(2026, 11, 30), 1_764_500_000_000, 2),
        GoalEntryRow(
            "e0000000-0000-4000-8000-000000000002",
            WATER,
            LocalDate.of(2026, 12, 1),
            1_764_580_000_000,
            1,
            NOTE,
        ),
    )

    /** GOAL-10: one stored day of the water goal, and one of a goal deleted since (results outlive it). */
    val ruleResults = listOf(
        RuleResultRow(
            ruleUid = WATER,
            unit = "PERIOD",
            firstDay = LocalDate.of(2026, 11, 30),
            lastDay = LocalDate.of(2026, 11, 30),
            status = "MET",
            amount = 2,
            target = 2,
            metByPartUid = null,
            source = "BACKFILL",
            computedAtMs = 1_764_580_000_000,
            definition = q("{'type':'MIN_GOAL','metric':'CUSTOM_COUNT','amount':2,'period':'DAY'}"),
        ),
        RuleResultRow(
            ruleUid = "deleted-goal",
            unit = "PERIOD",
            firstDay = LocalDate.of(2026, 11, 24),
            lastDay = LocalDate.of(2026, 11, 30),
            status = "OVER",
            amount = 9_000_000,
            target = 7_200_000,
            metByPartUid = null,
            source = "FINAL",
            computedAtMs = 1_764_580_000_000,
            definition = "{}",
        ),
    )

    /** ACH-06. */
    val achievements = listOf(
        ExportedAchievement(
            uid = "ach-1",
            kind = "COMPLETIONS",
            scope = "RULE",
            threshold = 1,
            earnedDay = "2026-11-30",
            earnedAt = "2026-12-01T09:00:00Z",
            source = "BACKFILL",
            ruleUid = WATER,
            ruleName = "Water",
        ),
        ExportedAchievement(
            uid = "ach-2",
            kind = "PERFECT_DAYS",
            scope = "GROUP",
            threshold = 1,
            earnedDay = "2026-11-30",
            earnedAt = "2026-12-01T09:00:00Z",
            source = "BACKFILL",
            scopeRef = "g-1",
            scopeName = "Morning",
        ),
    )

    /** ACH-07. */
    val goalGroups =
        listOf(ExportedGoalGroup("g-1", "Morning", createdAt = "2026-11-29T08:00:00Z", ruleUids = listOf(WATER)))

    val manifest = Manifest(
        exportedAt = "2026-12-01T21:15:03Z",
        app = AppInfo("com.vkoukoutsas.taskmonium", "0.2.0", 8),
        sourceDevice = SourceDevice(PHONE, "Pixel 9", "Pixel 9", 37, "Europe/Berlin"),
        devices = listOf(DeviceEntry(PHONE, "Pixel 9"), DeviceEntry(OLD_PHONE, "Old phone", aliasOf = PHONE)),
        range = DayRange("2024-11-01", "2026-12-01"),
        coverage = listOf(Coverage(PHONE, "2026-11-30T11:00:00Z", "2026-12-01T21:10:00Z")),
    )

    /** The archive the app would write for this data. */
    fun archive(): ByteArray {
        val out = ByteArrayOutputStream()
        ArchiveWriter(out).use { writer ->
            writer.writeApps(apps)
            writer.writeCategories(categories)
            writer.writeRules(rules)
            sessions.groupBy { YearMonth.from(it.day) }.toSortedMap().forEach { (month, rows) ->
                writer.writeSessions(month, rows)
            }
            writer.writeGoalEntries(goalEntries)
            writer.writeRuleResults(ruleResults)
            writer.writeAchievements(achievements)
            writer.writeGoalGroups(goalGroups)
            writer.finish(manifest)
        }
        return out.toByteArray()
    }

    fun expected(): ExportArchive = ExportArchive(
        manifest = manifest,
        apps = apps,
        categories = categories,
        rules = rules,
        sessions = sessions.sortedBy { it.startMs },
        goalEntries = goalEntries,
        ruleResults = ruleResults.sortedWith(compareBy({ it.ruleUid }, { it.unit }, { it.firstDay })),
        achievements = achievements,
        goalGroups = goalGroups,
    )

    fun unzip(bytes: ByteArray): LinkedHashMap<String, ByteArray> {
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        return entries
    }

    fun zip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    /** Recomputes the manifest's hash and size for each of [names] after a test edited them. */
    fun rehash(entries: MutableMap<String, ByteArray>, vararg names: String) {
        val manifest = ExportFormat.json.decodeFromString(
            Manifest.serializer(),
            entries.getValue(ExportFormat.MANIFEST).decodeToString(),
        )
        val files = LinkedHashMap(manifest.files)
        names.forEach { name ->
            val bytes = entries.getValue(name)
            val hash = MessageDigest.getInstance("SHA-256").digest(bytes).toHex()
            val rows = if (name.endsWith(".csv")) Csv.parse(bytes.decodeToString()).size - 1 else null
            files[name] = files.getValue(name).copy(sha256 = hash, bytes = bytes.size.toLong(), rows = rows)
        }
        entries[ExportFormat.MANIFEST] =
            ExportFormat.json.encodeToString(Manifest.serializer(), manifest.copy(files = files)).toByteArray()
    }
}

/** Test JSON written with single quotes, for readability. */
internal fun q(text: String): String = text.replace('\'', '"')
