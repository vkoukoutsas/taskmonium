package com.vkoukoutsas.taskmonium.core.data.export

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.AchievementEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.ActivitySessionValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalEntryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupEntity
import com.vkoukoutsas.taskmonium.core.database.entity.GoalGroupMemberEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordEntity
import com.vkoukoutsas.taskmonium.core.database.entity.HealthRecordValueEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RetainedDailyTotalEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RulePartEntity
import com.vkoukoutsas.taskmonium.core.database.entity.RuleResultEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepSessionEntity
import com.vkoukoutsas.taskmonium.core.database.entity.SleepStageEntity
import com.vkoukoutsas.taskmonium.core.database.entity.TrackingPolicyEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageRuleEntity
import com.vkoukoutsas.taskmonium.core.database.entity.UsageSessionEntity
import com.vkoukoutsas.taskmonium.core.database.model.DayBoundsRow
import com.vkoukoutsas.taskmonium.core.model.ExportSummary
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.portability.AppInfo
import com.vkoukoutsas.taskmonium.core.portability.ArchiveReader
import com.vkoukoutsas.taskmonium.core.portability.ExportArchive
import com.vkoukoutsas.taskmonium.core.portability.ExportedAchievement
import com.vkoukoutsas.taskmonium.core.portability.ExportedApp
import com.vkoukoutsas.taskmonium.core.portability.ExportedRule
import com.vkoukoutsas.taskmonium.core.portability.FitnessTables
import com.vkoukoutsas.taskmonium.core.portability.HealthTables
import com.vkoukoutsas.taskmonium.core.portability.RulePeriod
import com.vkoukoutsas.taskmonium.core.portability.RuleTarget
import com.vkoukoutsas.taskmonium.core.portability.SourceDevice
import com.vkoukoutsas.taskmonium.core.portability.UntrackedDayRow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneOffset

/** DATA-01: stored rows become a valid v1 archive that reads back with the same meaning. */
class ArchiveExporterTest {
    private val source = FakeSource()
    private val exporter = ArchiveExporter(source)

    private val origin = ExportOrigin(
        device = SourceDevice(DEVICE, "Pixel 8 Pro", "Pixel 8 Pro", 37, "Europe/Athens"),
        app = AppInfo("com.vkoukoutsas.taskmonium", "0.2.0", 8),
        exportedAtMs = ms(2026, 12, 7, 12),
        lastIngestedAtMs = ms(2026, 12, 7, 11),
    )

    private suspend fun exportAndRead(progress: MutableList<Pair<Int, Int>> = mutableListOf()): ExportArchive {
        val out = ByteArrayOutputStream()
        val summary = exporter.export(out, origin) { done, total -> progress += done to total }
        val archive = ArchiveReader().read(ByteArrayInputStream(out.toByteArray()))
        assertThat(summary.sessionCount).isEqualTo(archive.sessions.size)
        return archive
    }

    @Test
    fun `sessions are written per month with this device, and the manifest covers them`() = runTest {
        source.sessions += session("insta", ms(2026, 10, 31, 23), ms(2026, 10, 31, 23, 30), LocalDate.of(2026, 10, 31))
        source.sessions += session("insta", ms(2026, 12, 1, 9), ms(2026, 12, 1, 9, 10), LocalDate.of(2026, 12, 1))
        source.sessions += session("docs", ms(2026, 12, 2, 9), ms(2026, 12, 2, 9, 5), LocalDate.of(2026, 12, 2))
        val progress = mutableListOf<Pair<Int, Int>>()

        val archive = exportAndRead(progress)

        assertThat(archive.manifest.files.keys)
            .containsAtLeast("sessions/2026-10.csv", "sessions/2026-12.csv")
        assertThat(archive.manifest.files.keys).doesNotContain("sessions/2026-11.csv") // no empty months
        assertThat(archive.sessions.map { it.packageName }).containsExactly("insta", "insta", "docs").inOrder()
        assertThat(archive.sessions.map { it.deviceId }.toSet()).containsExactly(DEVICE)
        assertThat(archive.manifest.range?.firstDay).isEqualTo("2026-10-31")
        assertThat(archive.manifest.range?.lastDay).isEqualTo("2026-12-02")
        assertThat(archive.manifest.devices.single().id).isEqualTo(DEVICE)
        val coverage = archive.manifest.coverage.single()
        assertThat(coverage.from).isEqualTo("2026-10-31T23:00:00Z")
        assertThat(coverage.to).isEqualTo("2026-12-07T11:00:00Z")
        assertThat(progress.last()).isEqualTo(4 to 4) // metadata + Oct, Nov, Dec
    }

    @Test
    fun `categories, apps and rules refer to each other by uid`() = runTest {
        source.categories += CategoryEntity(id = 7, name = "Social", colorArgb = 0xFF1E88E5, uid = "cat-social")
        source.apps += AppEntity("insta", "Instagram", "SOCIAL", true, false, userExcluded = null, 7, 0)
        source.apps += AppEntity("launcher", "Launcher", "UNDEFINED", true, true, userExcluded = null, null, 0)
        source.apps += AppEntity("game", "Game", "GAME", false, false, userExcluded = true, null, 0)
        source.rules += UsageRuleEntity(
            id = 1,
            uid = "r-cat",
            targetType = "CATEGORY",
            targetCategoryId = 7,
            type = "LIMIT",
            minutesPerDay = 60,
            activeDaysMask = 0b0011111,
        )
        source.rules += UsageRuleEntity(
            id = 2,
            uid = "r-water",
            targetType = "CUSTOM",
            targetLabel = "Water",
            type = "MIN_GOAL",
            minutesPerDay = 8,
            periodType = "CUSTOM",
            periodStart = LocalDate.of(2026, 12, 1).toEpochDay(),
            periodEnd = LocalDate.of(2026, 12, 31).toEpochDay(),
            customKind = "AMOUNT",
            customUnit = "glasses",
            icon = "💧",
            reminderMinute = 600,
            archivedAt = ms(2026, 12, 5, 8),
        )
        source.entries += GoalEntryEntity(1, "e1", "r-water", LocalDate.of(2026, 12, 2).toEpochDay(), 5, 2, "a, \"b\"")

        val archive = exportAndRead()

        assertThat(archive.categories.single().colorArgb).isEqualTo("#FF1E88E5")
        val apps = archive.apps.associateBy { it.packageName }
        assertThat(apps.getValue("insta").categoryUid).isEqualTo("cat-social")
        assertThat(apps.getValue("launcher").hidden).isTrue()
        assertThat(apps.getValue("launcher").hiddenByUser).isNull()
        assertThat(apps.getValue("game").hidden).isTrue()
        assertThat(apps.getValue("game").hiddenByUser).isTrue()
        val rules = archive.rules.associateBy { it.uid }
        val limit = rules.getValue("r-cat")
        assertThat(limit.target.categoryUid).isEqualTo("cat-social")
        assertThat(limit.metric).isEqualTo("SCREEN_TIME")
        assertThat(limit.activeDays).containsExactly("MON", "TUE", "WED", "THU", "FRI").inOrder()
        val water = rules.getValue("r-water")
        assertThat(water.metric).isEqualTo("CUSTOM")
        assertThat(water.custom?.unit).isEqualTo("glasses")
        assertThat(water.period.startDay).isEqualTo("2026-12-01")
        assertThat(water.period.endDay).isEqualTo("2026-12-31")
        assertThat(water.archivedAt).isEqualTo("2026-12-05T08:00:00Z")
        assertThat(archive.goalEntries.single().note).isEqualTo("a, \"b\"")
    }

    @Test
    fun `a combined goal is written with its parts in order, a part-only goal is marked`() = runTest {
        source.rules += UsageRuleEntity(
            id = 1,
            uid = "steps",
            targetType = "FITNESS",
            type = "MIN_GOAL",
            minutesPerDay = 5000,
            metric = "STEPS",
        )
        source.rules += UsageRuleEntity(
            id = 2,
            uid = "ride",
            targetType = "FITNESS",
            type = "MIN_GOAL",
            minutesPerDay = 1,
            metric = "ACTIVITY_SESSIONS",
            targetActivity = "CYCLING",
            partOnly = true,
        )
        source.rules += UsageRuleEntity(
            id = 3,
            uid = "either",
            targetType = "COMBINED",
            type = "MIN_GOAL",
            minutesPerDay = 100,
            metric = "COMBINED",
        )
        source.parts += RulePartEntity("either", "ride", 1)
        source.parts += RulePartEntity("either", "steps", 0)

        val rules = exportAndRead().rules.associateBy { it.uid }

        assertThat(rules.getValue("either").parts).containsExactly("steps", "ride").inOrder()
        assertThat(rules.getValue("either").target.type).isEqualTo("COMBINED")
        assertThat(rules.getValue("ride").partOnly).isTrue()
        assertThat(rules.getValue("steps").parts).isEmpty()
        assertThat(rules.getValue("steps").partOnly).isFalse()
    }

    @Test
    fun `an empty database still makes a valid archive without range or coverage`() = runTest {
        val archive = exportAndRead()
        assertThat(archive.sessions).isEmpty()
        assertThat(archive.manifest.range).isNull()
        assertThat(archive.manifest.coverage).isEmpty()
    }

    @Test
    fun `a start stored twice is written once, so the archive stays valid`() = runTest {
        val day = LocalDate.of(2026, 12, 1)
        source.sessions += session("insta", ms(2026, 12, 1, 9), ms(2026, 12, 1, 9, 5), day)
        source.sessions += session("insta", ms(2026, 12, 1, 9), ms(2026, 12, 1, 9, 10), day)
        val archive = exportAndRead()
        assertThat(archive.sessions.single().endMs).isEqualTo(ms(2026, 12, 1, 9, 10))
    }

    @Test
    fun `imported phones keep their id, earlier installs of this phone are aliases, coverage is this phone's`() =
        runTest {
            val day = LocalDate.of(2026, 12, 1)
            source.devices += DeviceEntity("old-install", "Pixel 8 Pro", thisPhone = true)
            source.devices += DeviceEntity("tablet", "Pixel Tablet", lastExportMs = 1)
            source.sessions +=
                session("insta", ms(2026, 12, 1, 8), ms(2026, 12, 1, 8, 5), day).copy(deviceId = "tablet")
            source.sessions += session("insta", ms(2026, 12, 1, 8), ms(2026, 12, 1, 8, 7), day)
            source.sessions += session("insta", ms(2026, 12, 1, 9), ms(2026, 12, 1, 9, 5), day)

            val archive = exportAndRead()

            assertThat(archive.sessions.map { it.deviceId }).containsExactly(DEVICE, "tablet", DEVICE).inOrder()
            assertThat(archive.manifest.devices.map { Triple(it.id, it.label, it.aliasOf) }).containsExactly(
                Triple(DEVICE, "Pixel 8 Pro", null),
                Triple("old-install", "Pixel 8 Pro", DEVICE),
                Triple("tablet", "Pixel Tablet", null),
            ).inOrder()
            assertThat(archive.manifest.coverage.single().deviceId).isEqualTo(DEVICE)
            assertThat(archive.manifest.coverage.single().from).isEqualTo("2026-12-01T08:00:00Z")
        }

    @Test
    fun `results, achievements and groups round-trip, a category achievement by uid`() = runTest {
        source.categories += CategoryEntity(id = 7, name = "Social", colorArgb = 0xFF1E88E5, uid = "cat-social")
        source.rules +=
            UsageRuleEntity(
                id = 1,
                uid = "walk",
                targetType = "FITNESS",
                type = "MIN_GOAL",
                minutesPerDay = 1,
                metric = "STEPS",
            )
        val day = LocalDate.of(2026, 12, 1).toEpochDay()
        source.results += RuleResultEntity("walk", "PERIOD", day, day, "MET", 9000, 8000, null, "{}", "FINAL", 5)
        source.results += RuleResultEntity("gone", "PERIOD", day, day, "OVER", 9, 8, null, "{}", "BACKFILL", 5)
        source.achievements += achievement("a1", "STREAK", "RULE", ruleUid = "walk")
        source.achievements += achievement("a2", "PERFECT_DAYS", "CATEGORY", scopeRef = "7")
        source.achievements += achievement("a3", "PERFECT_DAYS", "CATEGORY", scopeRef = "99") // category deleted
        source.achievements += achievement("a4", "PERFECT_DAYS", "GROUP", scopeRef = "g1")
        source.groups += GoalGroupEntity("g1", "Morning", null, ms(2026, 11, 29, 8))
        source.members += GoalGroupMemberEntity("g1", "walk")

        val archive = exportAndRead()

        assertThat(archive.ruleResults.map { it.ruleUid to it.status }).containsExactly(
            "gone" to "OVER",
            "walk" to "MET",
        )
        val byUid = archive.achievements.associateBy { it.uid }
        assertThat(byUid.getValue("a1").ruleUid).isEqualTo("walk")
        assertThat(byUid.getValue("a1").scopeRef).isNull()
        assertThat(byUid.getValue("a2").scopeRef).isEqualTo("cat-social")
        assertThat(byUid.getValue("a3").scopeRef).isNull()
        assertThat(archive.goalGroups.single().ruleUids).containsExactly("walk")

        // Imported into a phone that has the category under another uid (matched by name) and no goals.
        val here = CategoryEntity(id = 3, name = "social", colorArgb = 0, uid = "mine")
        val local =
            LocalState("other", emptyList(), null, listOf(here), emptyList(), emptySet(), emptySet(), emptyMap(), 0)
        val batch = ImportPlanner(archive, local, ImportSource.OTHER_PHONE).plan().batch

        assertThat(batch.ruleResults.map { it.ruleUid }).containsExactly("gone", "walk")
        assertThat(batch.ruleResults.single { it.ruleUid == "walk" }.windowStartDay).isEqualTo(day)
        assertThat(batch.achievements.map { it.achievement.uid }).containsExactly("a1", "a2", "a4")
        assertThat(batch.achievements.all { it.achievement.celebrated }).isTrue()
        assertThat(batch.achievements.single { it.achievement.uid == "a2" }.categoryUid).isEqualTo("mine")
        assertThat(batch.achievements.single { it.achievement.uid == "a4" }.achievement.scopeRef).isEqualTo("g1")
        assertThat(batch.goalGroups.single().ruleUids).containsExactly("walk")
        assertThat(batch.goalGroups.single().group.createdAtMs).isEqualTo(ms(2026, 11, 29, 8))
    }

    @Test
    fun `DNT-09 exports only permitted detail and totals, import drops what local policies protect`() = runTest {
        val day = LocalDate.of(2026, 12, 1)
        val cutoff = ms(2026, 12, 1, 12)
        source.policies += TrackingPolicyEntity("game", "DAILY_TOTALS", ms(2026, 11, 30, 9), 0)
        source.policies += TrackingPolicyEntity("chat", "EXCLUDE", ms(2026, 11, 30, 9), 0)
        source.policies += TrackingPolicyEntity("web", "TRACKED", cutoff, 0)
        source.totals += RetainedDailyTotalEntity("game", day.toEpochDay(), 3_600_000)
        source.totals += RetainedDailyTotalEntity("chat", day.toEpochDay(), 60_000) // must never leave the phone
        source.sessions += UsageSessionEntity(
            packageName = "web",
            startMillis = cutoff - 60_000,
            endMillis = cutoff - 1,
            dayEpoch = day.toEpochDay(),
        )
        source.sessions += UsageSessionEntity(
            packageName = "web",
            startMillis = cutoff,
            endMillis = cutoff + 60_000,
            dayEpoch = day.toEpochDay(),
        )
        source.sessions += UsageSessionEntity(
            packageName = "game",
            startMillis = cutoff,
            endMillis = cutoff + 60_000,
            dayEpoch = day.toEpochDay(),
        )

        val archive = exportAndRead()

        assertThat(archive.sessions.map { it.packageName to it.startMs }).containsExactly("web" to cutoff)
        assertThat(archive.untracked.map { it.packageName to it.mode }).containsExactly(
            "chat" to "EXCLUDE",
            "game" to "DAILY_TOTALS",
            "web" to "TRACKED",
        ).inOrder()
        assertThat(archive.untrackedDaily.map { it.packageName to it.foregroundMs })
            .containsExactly("game" to 3_600_000L)

        // An older archive with full detail, imported where "web" was stopped (kept totals) afterwards.
        val older = archive.copy(
            apps = listOf(ExportedApp("web", "Web", null, false, null, "UNDEFINED", true, "2026-11-01")),
            untrackedDaily = archive.untrackedDaily + UntrackedDayRow(DEVICE, "chat", day, 1),
        )
        val local = LocalPolicies(
            listOf(
                TrackingPolicyEntity("web", "DAILY_TOTALS", cutoff, 0),
                TrackingPolicyEntity("chat", "EXCLUDE", cutoff, 0),
            ),
        ).apply(older)
        assertThat(local.sessions).isEmpty()
        assertThat(local.apps).isEmpty()
        assertThat(local.untrackedDaily.map { it.packageName }).containsExactly("game")
    }

    @Test
    fun `REV-08 manifest range is computed after LocalPolicies drops protected sessions`() = runTest {
        val oct31 = LocalDate.of(2026, 10, 31)
        val nov15 = LocalDate.of(2026, 11, 15)
        val dec02 = LocalDate.of(2026, 12, 2)
        val cutoff = ms(2026, 12, 3, 0)
        source.policies += TrackingPolicyEntity("game", "DAILY_TOTALS", ms(2026, 10, 1, 0), 0)
        source.policies += TrackingPolicyEntity("web", "TRACKED", cutoff, 0)
        source.sessions += session("game", ms(2026, 10, 31, 10), ms(2026, 10, 31, 11), oct31)
        source.sessions += session("insta", ms(2026, 11, 15, 10), ms(2026, 11, 15, 11), nov15)
        source.sessions += session("web", ms(2026, 12, 2, 10), ms(2026, 12, 2, 11), dec02)

        val partialOut = ByteArrayOutputStream()
        val partialSummary: ExportSummary = exporter.export(partialOut, origin)
        val partialArchive = ArchiveReader().read(ByteArrayInputStream(partialOut.toByteArray()))

        assertThat(partialArchive.manifest.range?.firstDay).isEqualTo("2026-11-15")
        assertThat(partialArchive.manifest.range?.lastDay).isEqualTo("2026-11-15")
        assertThat(partialSummary.firstDay).isEqualTo(nov15)
        assertThat(partialSummary.lastDay).isEqualTo(nov15)
        assertThat(partialSummary.sessionCount).isEqualTo(1)

        // When every stored session is filtered out by LocalPolicies, range must be null.
        source.sessions.clear()
        source.sessions += session("game", ms(2026, 10, 31, 10), ms(2026, 10, 31, 11), oct31)
        val emptyOut = ByteArrayOutputStream()
        val emptySummary = exporter.export(emptyOut, origin)
        val emptyArchive = ArchiveReader().read(ByteArrayInputStream(emptyOut.toByteArray()))

        assertThat(emptyArchive.manifest.range).isNull()
        assertThat(emptySummary.firstDay).isNull()
        assertThat(emptySummary.lastDay).isNull()
        assertThat(emptySummary.sessionCount).isEqualTo(0)
    }

    @Test
    @Suppress("LongMethod") // one scenario
    fun `REV-08 LocalPolicies apply pauses combined goals referencing dropped DNT app rules`() = runTest {
        val archive = exportAndRead().copy(
            rules = listOf(
                ExportedRule(
                    uid = "r-game",
                    target = RuleTarget("APP", packageName = "game"),
                    type = "LIMIT",
                    metric = "SCREEN_TIME",
                    amount = 30,
                    period = RulePeriod("DAY"),
                    activeDays = listOf("MON"),
                    enabled = true,
                ),
                ExportedRule(
                    uid = "r-insta",
                    target = RuleTarget("APP", packageName = "insta"),
                    type = "LIMIT",
                    metric = "SCREEN_TIME",
                    amount = 30,
                    period = RulePeriod("DAY"),
                    activeDays = listOf("MON"),
                    enabled = true,
                ),
                ExportedRule(
                    uid = "r-steps",
                    target = RuleTarget("FITNESS"),
                    type = "MIN_GOAL",
                    metric = "STEPS",
                    amount = 5000,
                    period = RulePeriod("DAY"),
                    activeDays = listOf("MON"),
                    enabled = true,
                ),
                ExportedRule(
                    uid = "r-affected",
                    target = RuleTarget("COMBINED"),
                    type = "MIN_GOAL",
                    metric = "COMBINED",
                    amount = 100,
                    period = RulePeriod("DAY"),
                    activeDays = listOf("MON"),
                    enabled = true,
                    parts = listOf("r-game", "r-insta"),
                ),
                ExportedRule(
                    uid = "r-untouched",
                    target = RuleTarget("COMBINED"),
                    type = "MIN_GOAL",
                    metric = "COMBINED",
                    amount = 100,
                    period = RulePeriod("DAY"),
                    activeDays = listOf("MON"),
                    enabled = true,
                    parts = listOf("r-insta", "r-steps"),
                ),
            ),
        )

        val filtered = LocalPolicies(listOf(TrackingPolicyEntity("game", "DAILY_TOTALS", 100L, 0L))).apply(archive)
        val byUid = filtered.rules.associateBy { it.uid }

        assertThat(byUid).doesNotContainKey("r-game")
        assertThat(byUid.getValue("r-affected").parts).containsExactly("r-insta")
        assertThat(byUid.getValue("r-affected").enabled).isFalse()
        assertThat(byUid.getValue("r-untouched").parts).containsExactly("r-insta", "r-steps").inOrder()
        assertThat(byUid.getValue("r-untouched").enabled).isTrue()
    }

    @Test
    @Suppress("LongMethod") // one scenario
    fun `REV-15 LocalPolicies apply strips achievements referencing excluded or reduced apps`() = runTest {
        val archive = exportAndRead().copy(
            rules = listOf(
                ExportedRule(
                    uid = "r-chat",
                    target = RuleTarget("APP", packageName = "chat"),
                    type = "LIMIT",
                    metric = "SCREEN_TIME",
                    amount = 30,
                    period = RulePeriod("DAY"),
                    activeDays = listOf("MON"),
                    enabled = true,
                ),
                ExportedRule(
                    uid = "r-insta",
                    target = RuleTarget("APP", packageName = "insta"),
                    type = "LIMIT",
                    metric = "SCREEN_TIME",
                    amount = 30,
                    period = RulePeriod("DAY"),
                    activeDays = listOf("MON"),
                    enabled = true,
                ),
            ),
            achievements = listOf(
                ExportedAchievement(
                    uid = "a-chat",
                    kind = "STREAK",
                    scope = "RULE",
                    threshold = 3,
                    earnedDay = "2026-12-01",
                    earnedAt = "2026-12-02T09:00:00Z",
                    source = "FINAL",
                    ruleUid = "r-chat",
                    ruleName = "Secret Chat",
                ),
                ExportedAchievement(
                    uid = "a-insta",
                    kind = "STREAK",
                    scope = "RULE",
                    threshold = 3,
                    earnedDay = "2026-12-01",
                    earnedAt = "2026-12-02T09:00:00Z",
                    source = "FINAL",
                    ruleUid = "r-insta",
                    ruleName = "Instagram",
                ),
                ExportedAchievement(
                    uid = "a-total",
                    kind = "PERFECT_DAYS",
                    scope = "TOTAL",
                    threshold = 3,
                    earnedDay = "2026-12-01",
                    earnedAt = "2026-12-02T09:00:00Z",
                    source = "FINAL",
                    ruleUid = null,
                    ruleName = null,
                ),
            ),
        )

        val filtered = LocalPolicies(listOf(TrackingPolicyEntity("chat", "EXCLUDE", 100L, 0L))).apply(archive)

        assertThat(filtered.achievements.map { it.uid }).containsExactly("a-insta", "a-total").inOrder()
    }

    @Test
    fun `REV-15 soft-deleted Health Connect rows are excluded from exported archives`() = runTest {
        source.fitnessTables = fitnessTables(
            hours = emptyList(),
            sessions = listOf(
                ActivitySessionEntity("keep-walk", 100, 200, 0, 79, "walking", "Walk", "fit", 1, 100, 1, 1),
                ActivitySessionEntity(
                    "del-walk", 300, 400, 0, 79, "walking", "Secret", "fit", 1, 100, 1, 1, deletedInHcMs = 500L,
                ),
            ),
            values = listOf(
                ActivitySessionValueEntity("keep-walk", "steps", 100.0),
                ActivitySessionValueEntity("del-walk", "steps", 999.0),
            ),
            hidden = emptyList(),
        )
        source.healthTables = healthTables(
            records = listOf(
                HealthRecordEntity(
                    "keep-bp", "blood_pressure", 10, 10, 0, 0, "cuff", null, null, null, null, null, 1, 1,
                ),
                HealthRecordEntity(
                    "del-bp", "blood_pressure", 20, 20, 0, 0, "cuff", null, null, null, null, null, 1, 1,
                    deletedInHcMs = 500L,
                ),
            ),
            values = listOf(
                HealthRecordValueEntity("keep-bp", "systolic", 120.0),
                HealthRecordValueEntity("del-bp", "systolic", 180.0),
            ),
            sleep = listOf(
                SleepSessionEntity("keep-sleep", 0, 10, 0, 0, null, null, "ring", null, null, 1, 1),
                SleepSessionEntity(
                    "del-sleep", 20, 30, 0, 0, null, null, "ring", null, null, 1, 1, deletedInHcMs = 500L,
                ),
            ),
            stages = listOf(
                SleepStageEntity("keep-sleep", 0, 10, 4),
                SleepStageEntity("del-sleep", 20, 30, 4),
            ),
        )

        val archive = exportAndRead()

        assertThat(archive.fitness.sessions.map { it.hcId }).containsExactly("keep-walk")
        assertThat(archive.fitness.values.map { it.hcId }).containsExactly("keep-walk")
        assertThat(archive.health.records.map { it.hcId }).containsExactly("keep-bp")
        assertThat(archive.health.values.map { it.hcId }).containsExactly("keep-bp")
        assertThat(archive.health.sleep.map { it.hcId }).containsExactly("keep-sleep")
        assertThat(archive.health.stages.map { it.hcId }).containsExactly("keep-sleep")
    }

    private class FakeSource : ExportSource {
        val policies = mutableListOf<TrackingPolicyEntity>()
        val totals = mutableListOf<RetainedDailyTotalEntity>()
        val results = mutableListOf<RuleResultEntity>()
        val achievements = mutableListOf<AchievementEntity>()
        val groups = mutableListOf<GoalGroupEntity>()
        val members = mutableListOf<GoalGroupMemberEntity>()
        val apps = mutableListOf<AppEntity>()
        val categories = mutableListOf<CategoryEntity>()
        val rules = mutableListOf<UsageRuleEntity>()
        val parts = mutableListOf<RulePartEntity>()
        val entries = mutableListOf<GoalEntryEntity>()
        val sessions = mutableListOf<UsageSessionEntity>()
        val devices = mutableListOf<DeviceEntity>()
        var fitnessTables = FitnessTables()
        var healthTables = HealthTables()

        override suspend fun apps() = apps
        override suspend fun categories() = categories
        override suspend fun rules() = rules
        override suspend fun ruleParts() = parts
        override suspend fun goalEntries() = entries
        override suspend fun dayBounds() =
            DayBoundsRow(sessions.minOfOrNull { it.dayEpoch }, sessions.maxOfOrNull { it.dayEpoch })
        override suspend fun sessionsOfDays(fromDay: Long, toDay: Long) =
            sessions.filter { it.dayEpoch in fromDay..toDay }.sortedBy { it.startMillis }
        override suspend fun earliestSessionStart() =
            sessions.filter { it.deviceId == null }.minOfOrNull { it.startMillis }
        override suspend fun devices() = devices
        override suspend fun ruleResults() = results
        override suspend fun achievements() = achievements
        override suspend fun goalGroups() = groups
        override suspend fun goalGroupMembers() = members
        override suspend fun trackingPolicies() = policies
        override suspend fun retainedTotals() = totals
        override suspend fun fitness() = fitnessTables
        override suspend fun health() = healthTables
    }

    private companion object {
        const val DEVICE = "6f1c2a8e-4b1d-4c5e-9a57-3f0e2b9d1c44"

        fun ms(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
            LocalDate.of(y, m, d).atTime(h, min).toInstant(ZoneOffset.UTC).toEpochMilli()

        fun achievement(uid: String, kind: String, scope: String, ruleUid: String = "", scopeRef: String = "") =
            AchievementEntity(
                uid = uid,
                kind = kind,
                ruleUid = ruleUid,
                ruleName = null,
                scope = scope,
                scopeRef = scopeRef,
                scopeName = "x",
                threshold = 3,
                earnedDay = LocalDate.of(2026, 12, 1).toEpochDay(),
                earnedAtMs = ms(2026, 12, 2, 9),
                source = "FINAL",
                celebrated = false,
            )

        fun session(pkg: String, start: Long, end: Long, day: LocalDate) =
            UsageSessionEntity(packageName = pkg, startMillis = start, endMillis = end, dayEpoch = day.toEpochDay())
    }
}
