package com.vkoukoutsas.taskmonium.core.data.export

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.database.entity.AppEntity
import com.vkoukoutsas.taskmonium.core.database.entity.CategoryEntity
import com.vkoukoutsas.taskmonium.core.database.entity.DeviceEntity
import com.vkoukoutsas.taskmonium.core.model.ImportSource
import com.vkoukoutsas.taskmonium.core.portability.AppInfo
import com.vkoukoutsas.taskmonium.core.portability.Coverage
import com.vkoukoutsas.taskmonium.core.portability.CustomGoal
import com.vkoukoutsas.taskmonium.core.portability.DeviceEntry
import com.vkoukoutsas.taskmonium.core.portability.ExportArchive
import com.vkoukoutsas.taskmonium.core.portability.ExportedApp
import com.vkoukoutsas.taskmonium.core.portability.ExportedCategory
import com.vkoukoutsas.taskmonium.core.portability.ExportedRule
import com.vkoukoutsas.taskmonium.core.portability.GoalEntryRow
import com.vkoukoutsas.taskmonium.core.portability.Manifest
import com.vkoukoutsas.taskmonium.core.portability.RulePeriod
import com.vkoukoutsas.taskmonium.core.portability.RuleTarget
import com.vkoukoutsas.taskmonium.core.portability.SessionRow
import com.vkoukoutsas.taskmonium.core.portability.SourceDevice
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.util.Locale

/** DATA-08 / DATA-09a / DATA-16: what an export adds, keeps and replaces, decided before anything is written. */
class ImportPlannerTest {

    @Test
    fun `an unknown phone is asked about, and as this phone only history before the first stored session is added`() {
        val archive = archive(
            sessions = listOf(row(OLD, 100, 200), row(OLD, 900, 1_500), row(OLD, 2_000, 2_500)),
        )
        val local = local(earliestLocalStartMs = 1_000)

        val planner = ImportPlanner(archive, local, ImportSource.THIS_PHONE)
        val plan = planner.plan()

        assertThat(planner.knownSource()).isNull()
        assertThat(plan.batch.sessions.map { Triple(it.deviceId, it.startMillis, it.endMillis) })
            .containsExactly(Triple(null, 100L, 200L), Triple(null, 900L, 1_000L)) // clipped where this phone starts
        assertThat(plan.counts.sessionsAdded).isEqualTo(2)
        assertThat(plan.counts.sessionsSkipped).isEqualTo(1)
        assertThat(plan.batch.replaceWindows).isEmpty()
        assertThat(plan.batch.devices.single()).isEqualTo(DeviceEntity(OLD, "Pixel 8 Pro", true, null, NOW))

        // Imported once, the earliest stored session is the file's first: the same file again adds nothing.
        val again = ImportPlanner(archive, local(earliestLocalStartMs = 100), ImportSource.THIS_PHONE).plan()
        assertThat(again.counts.sessionsAdded).isEqualTo(0)
    }

    @Test
    fun `this phone's earlier install, its aliases and its current id are known as this phone`() {
        val archive = archive(
            devices = listOf(DeviceEntry(OLD, "Pixel 8 Pro"), DeviceEntry("older", "Pixel 8 Pro", aliasOf = OLD)),
            sessions = listOf(row(OLD, 100, 200), row("older", 100, 300), row("older", 400, 500)),
        )
        val known = local(devices = listOf(DeviceEntity("older", "Pixel 8 Pro", thisPhone = true)))

        val planner = ImportPlanner(archive, known, ImportSource.OTHER_PHONE)
        val plan = planner.plan()

        assertThat(planner.knownSource()).isEqualTo(ImportSource.THIS_PHONE)
        // One phone under two ids: one row per start, the longest.
        assertThat(plan.batch.sessions.map { it.startMillis to it.endMillis }).containsExactly(
            100L to 300L,
            400L to 500L,
        )
        assertThat(plan.batch.sessions.map { it.deviceId }.toSet()).containsExactly(null)

        val mine = archive(source = CURRENT, devices = listOf(DeviceEntry(CURRENT, "Pixel 8 Pro")))
        assertThat(ImportPlanner(mine, local(), ImportSource.OTHER_PHONE).knownSource())
            .isEqualTo(ImportSource.THIS_PHONE)
    }

    @Test
    fun `another phone's newer export replaces its window and adds the rest, an older one only adds`() {
        val archive = archive(
            sessions = listOf(row(OLD, 100, 200), row(OLD, 1_000, 1_100), row(OLD, 6_000, 6_100)),
            coverage = listOf(Coverage(OLD, instant(500), instant(5_000))),
        )
        val stored = setOf(SessionKey(PKG, 100), SessionKey(PKG, 2_000), SessionKey(PKG, 9_000))

        val newer = ImportPlanner(
            archive,
            local(devices = listOf(DeviceEntity(OLD, "Tablet", lastExportMs = 1)), storedKeys = mapOf(OLD to stored)),
            ImportSource.THIS_PHONE, // ignored: the phone is known
        ).plan()
        assertThat(newer.batch.sessions.map { it.deviceId }.toSet()).containsExactly(OLD)
        assertThat(newer.batch.replaceWindows.map { it.fromMs to it.toMs }).containsExactly(500L to 5_000L)
        assertThat(newer.counts.sessionsRemoved).isEqualTo(1) // 2000 is gone in the newer export; 9000 is outside
        assertThat(newer.counts.sessionsAdded).isEqualTo(2)
        assertThat(newer.counts.sessionsSkipped).isEqualTo(1)
        val device = newer.batch.devices.single()
        assertThat(device.label).isEqualTo("Tablet") // the name given here is kept
        assertThat(device.thisPhone).isFalse()
        assertThat(device.lastExportMs).isEqualTo(EXPORTED_AT)

        val older = ImportPlanner(
            archive,
            local(devices = listOf(DeviceEntity(OLD, "Tablet", lastExportMs = EXPORTED_AT + 1))),
            ImportSource.OTHER_PHONE,
        ).plan()
        assertThat(older.batch.replaceWindows).isEmpty()
        assertThat(older.batch.devices.single().lastExportMs).isEqualTo(EXPORTED_AT + 1)
    }

    @Test
    fun `categories match by uid then name, and this phone's choices for apps are kept`() {
        val archive = archive(
            categories = listOf(
                ExportedCategory("u-social", "Social", "#FF000001", sortOrder = 0),
                ExportedCategory("u-work", "work ", "#FF000002", sortOrder = 1),
                ExportedCategory("u-play", "Play", "#FF000003", "games", sortOrder = 2),
            ),
            apps = listOf(
                app("insta", "u-social", hiddenByUser = null),
                app("mail", "u-work", hiddenByUser = true),
                app("chess", "u-play", hiddenByUser = null, hidden = true),
            ),
        )
        val local = local(
            categories = listOf(
                CategoryEntity(id = 1, name = "Social", colorArgb = 9, uid = "u-social", sortOrder = 4),
                CategoryEntity(id = 2, name = "Work", colorArgb = 9, uid = "local-work", sortOrder = 5),
            ),
            apps = listOf(
                AppEntity("insta", "Instagram", "SOCIAL", true, false, userExcluded = false, categoryId = 2, 0),
                AppEntity("mail", "Mail", "PRODUCTIVITY", true, false, userExcluded = null, categoryId = null, 0),
            ),
        )

        val plan = ImportPlanner(archive, local, ImportSource.OTHER_PHONE).plan()

        val added = plan.batch.categories.single()
        assertThat(listOf(added.uid, added.name, added.iconKey)).containsExactly("u-play", "Play", "games").inOrder()
        assertThat(added.colorArgb).isEqualTo(0xFF000003)
        assertThat(added.sortOrder).isEqualTo(6) // after this phone's categories
        assertThat(plan.counts.categoriesKept).isEqualTo(2)
        assertThat(plan.batch.appCategories).containsExactly("mail" to "local-work") // insta keeps its category
        assertThat(plan.batch.appHidden).containsExactly("mail" to true) // insta keeps "shown"
        val chess = plan.batch.newApps.single()
        assertThat(chess.categoryUid).isEqualTo("u-play")
        assertThat(chess.app.excludedByDefault).isTrue()
        assertThat(chess.app.userExcluded).isNull()
        assertThat(chess.app.isInstalled).isFalse()
    }

    @Test
    fun `goals and log entries are added by uid and map back to what is stored`() {
        val water = ExportedRule(
            uid = "r-water",
            target = RuleTarget("CUSTOM", label = "Water"),
            type = "MIN_GOAL",
            metric = "CUSTOM",
            amount = 8,
            period = RulePeriod("CUSTOM", "2026-12-01", "2026-12-31"),
            activeDays = listOf("MON", "SUN"),
            enabled = true,
            custom = CustomGoal("AMOUNT", "glasses", 2),
            icon = "W",
            reminderMinute = 600,
            archivedAt = instant(5_000),
        )
        val limit = ExportedRule(
            uid = "r-limit",
            target = RuleTarget("CATEGORY", categoryUid = "u-social"),
            type = "LIMIT",
            metric = "SCREEN_TIME",
            amount = 60,
            period = RulePeriod("DAY"),
            activeDays = listOf("MON"),
            enabled = true,
        )
        val archive = archive(
            categories = listOf(ExportedCategory("u-social", "Social", "#FF000001")),
            rules = listOf(water, limit),
            entries = listOf(
                GoalEntryRow("e1", "r-water", LocalDate.of(2026, 12, 2), 1, 2),
                GoalEntryRow("e2", "r-water", LocalDate.of(2026, 12, 3), 2, 1, "note"),
            ),
        )

        val plan = ImportPlanner(
            archive,
            local(ruleUids = setOf("r-limit"), goalEntryUids = setOf("e1")),
            ImportSource.OTHER_PHONE,
        ).plan()

        val rule = plan.batch.rules.single().rule
        assertThat(rule.uid).isEqualTo("r-water")
        assertThat(rule.metric).isEqualTo("CUSTOM_COUNT")
        assertThat(rule.activeDaysMask).isEqualTo(0b1000001)
        assertThat(rule.periodStart).isEqualTo(LocalDate.of(2026, 12, 1).toEpochDay())
        assertThat(rule.customUnit).isEqualTo("glasses")
        assertThat(rule.customStep).isEqualTo(2)
        assertThat(rule.archivedAt).isEqualTo(5_000)
        assertThat(plan.counts.goalsSkipped).isEqualTo(1)
        assertThat(plan.batch.goalEntries.map { it.uid }).containsExactly("e2")
        assertThat(plan.counts.entriesSkipped).isEqualTo(1)
    }

    @Test
    fun `a new combined goal brings its links in order, a known one keeps the links it has here`() {
        fun goal(uid: String, type: String, parts: List<String> = emptyList(), partOnly: Boolean = false) =
            ExportedRule(
                uid = uid,
                target = RuleTarget(type),
                type = "MIN_GOAL",
                metric = if (type == "COMBINED") "COMBINED" else "STEPS",
                amount = if (type == "COMBINED") 100 else 5000,
                period = RulePeriod("DAY"),
                activeDays = listOf("MON"),
                enabled = true,
                parts = parts,
                partOnly = partOnly,
            )
        val archive = archive(
            rules = listOf(
                goal("steps", "FITNESS"),
                goal("ride", "FITNESS", partOnly = true),
                goal("either", "COMBINED", parts = listOf("steps", "ride")),
                goal("known", "COMBINED", parts = listOf("steps", "ride")),
            ),
        )

        val plan = ImportPlanner(archive, local(ruleUids = setOf("known")), ImportSource.OTHER_PHONE).plan()

        assertThat(plan.batch.ruleParts.map { Triple(it.combinedUid, it.partUid, it.position) })
            .containsExactly(Triple("either", "steps", 0), Triple("either", "ride", 1)).inOrder()
        assertThat(plan.batch.rules.single { it.rule.uid == "ride" }.rule.partOnly).isTrue()
    }

    @Test
    fun `REV-08 multi-hop aliasOf chains resolve to the root device and determine effectiveSource`() {
        val archive = archive(
            source = "hop-1",
            devices = listOf(
                DeviceEntry("hop-1", "Phone A", aliasOf = "hop-2"),
                DeviceEntry("hop-2", "Phone B", aliasOf = "root"),
                DeviceEntry("root", "Phone Root"),
            ),
            sessions = listOf(row("hop-1", 100, 200), row("hop-2", 100, 350), row("root", 400, 500)),
        )
        val localThisPhone = local(devices = listOf(DeviceEntity("root", "Pixel 8 Pro", thisPhone = true)))

        val thisPlanner = ImportPlanner(archive, localThisPhone, ImportSource.OTHER_PHONE)
        val thisPlan = thisPlanner.plan()

        assertThat(thisPlanner.knownSource()).isEqualTo(ImportSource.THIS_PHONE)
        assertThat(thisPlanner.effectiveSource).isEqualTo(ImportSource.THIS_PHONE)
        assertThat(thisPlan.batch.sessions.map { it.deviceId to (it.startMillis to it.endMillis) })
            .containsExactly(null to (100L to 350L), null to (400L to 500L))

        val localOtherPhone = local(devices = listOf(DeviceEntity("hop-2", "Work Phone", thisPhone = false)))
        val otherPlanner = ImportPlanner(archive, localOtherPhone, ImportSource.THIS_PHONE)
        val otherPlan = otherPlanner.plan()

        assertThat(otherPlanner.knownSource()).isEqualTo(ImportSource.OTHER_PHONE)
        assertThat(otherPlanner.effectiveSource).isEqualTo(ImportSource.OTHER_PHONE)
        assertThat(otherPlan.batch.sessions.map { it.deviceId }.toSet()).containsExactly("root")
        assertThat(otherPlan.batch.devices.all { it.lastExportMs == EXPORTED_AT }).isTrue()
    }

    @Test
    fun `REV-08 cyclic aliasOf chains terminate cleanly and collapse to one canonical device`() {
        val archive = archive(
            source = "tail",
            devices = listOf(
                DeviceEntry("tail", "Tail", aliasOf = "b"),
                DeviceEntry("b", "B", aliasOf = "a"),
                DeviceEntry("a", "A", aliasOf = "b"),
            ),
            sessions = listOf(row("tail", 100, 200), row("a", 100, 300), row("b", 400, 500)),
        )

        val planner = ImportPlanner(archive, local(), ImportSource.OTHER_PHONE)
        val plan = planner.plan()

        assertThat(planner.knownSource()).isNull()
        assertThat(planner.effectiveSource).isEqualTo(ImportSource.OTHER_PHONE)
        assertThat(plan.batch.sessions.map { Triple(it.deviceId, it.startMillis, it.endMillis) })
            .containsExactly(Triple("a", 100L, 300L), Triple("a", 400L, 500L))
    }

    @Test
    fun `REV-08 category name matching uses Locale ROOT even under Turkish locale`() {
        val previous = Locale.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr"))
        try {
            val archive = archive(
                categories = listOf(
                    ExportedCategory("exp-1", "instagram", "#FF000001", sortOrder = 0),
                    ExportedCategory("exp-2", "INFO", "#FF000002", sortOrder = 1),
                ),
            )
            val local = local(
                categories = listOf(
                    CategoryEntity(id = 1, name = "INSTAGRAM", colorArgb = 1, uid = "loc-1", sortOrder = 0),
                    CategoryEntity(id = 2, name = "info", colorArgb = 2, uid = "loc-2", sortOrder = 1),
                ),
            )

            val plan = ImportPlanner(archive, local, ImportSource.OTHER_PHONE).plan()

            assertThat(plan.batch.categories).isEmpty()
            assertThat(plan.counts.categoriesKept).isEqualTo(2)
        } finally {
            Locale.setDefault(previous)
        }
    }

    private fun archive(
        source: String = OLD,
        devices: List<DeviceEntry> = listOf(DeviceEntry(OLD, "Pixel 8 Pro")),
        sessions: List<SessionRow> = emptyList(),
        coverage: List<Coverage> = emptyList(),
        categories: List<ExportedCategory> = emptyList(),
        apps: List<ExportedApp> = emptyList(),
        rules: List<ExportedRule> = emptyList(),
        entries: List<GoalEntryRow> = emptyList(),
    ) = ExportArchive(
        manifest = Manifest(
            exportedAt = instant(EXPORTED_AT),
            app = AppInfo("com.vkoukoutsas.taskmonium", "0.2.0", 9),
            sourceDevice = SourceDevice(source, "Pixel 8 Pro", "Pixel 8 Pro", 37, "Europe/Athens"),
            devices = devices,
            coverage = coverage,
        ),
        apps = apps,
        categories = categories,
        rules = rules,
        sessions = sessions,
        goalEntries = entries,
    )

    @Suppress("LongParameterList")
    private fun local(
        earliestLocalStartMs: Long? = null,
        devices: List<DeviceEntity> = emptyList(),
        categories: List<CategoryEntity> = emptyList(),
        apps: List<AppEntity> = emptyList(),
        ruleUids: Set<String> = emptySet(),
        goalEntryUids: Set<String> = emptySet(),
        storedKeys: Map<String, Set<SessionKey>> = emptyMap(),
    ) = LocalState(CURRENT, devices, earliestLocalStartMs, categories, apps, ruleUids, goalEntryUids, storedKeys, NOW)

    private fun row(device: String, start: Long, end: Long) = SessionRow(device, PKG, start, end, LocalDate.EPOCH)

    private fun app(pkg: String, categoryUid: String?, hiddenByUser: Boolean?, hidden: Boolean = false) =
        ExportedApp(pkg, pkg, categoryUid, hidden, hiddenByUser, "UNDEFINED", true, instant(0))

    private companion object {
        const val CURRENT = "current-install"
        const val OLD = "old-install"
        const val PKG = "duo"
        const val NOW = 99_000L
        const val EXPORTED_AT = 50_000L

        fun instant(ms: Long) = Instant.ofEpochMilli(ms).toString()
    }
}
