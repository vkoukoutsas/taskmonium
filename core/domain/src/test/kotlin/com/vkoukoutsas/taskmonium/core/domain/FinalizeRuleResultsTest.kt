package com.vkoukoutsas.taskmonium.core.domain

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.repository.FitnessRepository
import com.vkoukoutsas.taskmonium.core.data.repository.GoalEntryRepository
import com.vkoukoutsas.taskmonium.core.data.repository.UsageRepository
import com.vkoukoutsas.taskmonium.core.model.DateWindow
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.HealthPermissionState
import com.vkoukoutsas.taskmonium.core.model.RepeatUnit
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.ResultStatus
import com.vkoukoutsas.taskmonium.core.model.ResultUnit
import com.vkoukoutsas.taskmonium.core.model.RuleMetric
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleRepeat
import com.vkoukoutsas.taskmonium.core.model.RuleResult
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TimeRange
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** GOAL-10 / GOAL-18 / GOAL-19 / GOAL-20: results stored once a window is final, backfilled once, recalculated. */
class FinalizeRuleResultsTest {
    private var zone = ZoneId.of("Europe/Berlin")
    private var today = LocalDate.of(2026, 12, 7) // Monday
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@FinalizeRuleResultsTest.zone
    }
    private val rules = TestUsageRuleRepository()
    private val usage = TestUsageRepository()
    private val fitness = TestFitnessRepository()
    private val entries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val results = TestRuleResultRepository()
    private val finalize = finalizeWith(fitness)

    private fun finalizeWith(fitnessRepository: FitnessRepository) = FinalizeRuleResultsUseCase(
        EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
        EvaluateFitnessRulesUseCase(fitnessRepository, rules, userData),
        EvaluateCustomGoalsUseCase(entries, rules, userData),
        usage,
        fitnessRepository,
        results,
        time,
        goalEntries = entries,
    )

    private val vitamin = UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 1, targetLabel = "Vitamin D")
    private val dec1 = LocalDate.of(2026, 12, 1) // Tuesday

    private fun millis(day: LocalDate, hour: Int) = day.atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    private suspend fun statuses(uid: String) = results.all().filter { it.ruleUid == uid }
        .associate { it.window.first to it.status }

    @Test
    fun `the first run backfills every final day, later runs add only new final days`() = runTest {
        val id = rules.saveRule(vitamin)
        usage.setFirstDay(dec1)
        entries.log("uid-$id", LocalDate.of(2026, 12, 3), 1, 0)

        assertThat(finalize()).isEqualTo(5) // Dec 1..5: the 6th is final at the end of the 7th (C13)
        val stored = results.all()
        assertThat(stored.map { it.window.first }).containsExactlyElementsIn((1..5).map { dec1.withDayOfMonth(it) })
        assertThat(stored.map { it.source }.toSet()).containsExactly(ResultSource.BACKFILL)
        assertThat(statuses("uid-$id")[LocalDate.of(2026, 12, 3)]).isEqualTo(ResultStatus.MET)
        assertThat(statuses("uid-$id")[LocalDate.of(2026, 12, 4)]).isEqualTo(ResultStatus.NOT_MET)
        assertThat(stored.first().amount).isEqualTo(0) // a personal goal with nothing logged is a real zero
        assertThat(stored.first().target).isEqualTo(1)

        // Logging late for a final day changes nothing; the next day adds one new final day.
        entries.log("uid-$id", LocalDate.of(2026, 12, 4), 1, 0)
        today = today.plusDays(1)
        assertThat(finalize()).isEqualTo(1)
        assertThat(statuses("uid-$id")[LocalDate.of(2026, 12, 4)]).isEqualTo(ResultStatus.NOT_MET)
        val dec6 = results.all().single { it.window.first == LocalDate.of(2026, 12, 6) }
        assertThat(dec6.source).isEqualTo(ResultSource.FINAL)
        assertThat(finalize()).isEqualTo(0) // nothing new the same day
    }

    @Test
    fun `weekly windows end on the week's last day, other weekdays and paused goals are recorded as such`() = runTest {
        val weekly = rules.saveRule(vitamin.copy(period = RulePeriod.Weekly, amount = 3, targetLabel = "Gym"))
        val weekdays = rules.saveRule(vitamin.copy(activeDays = setOf(DayOfWeek.MONDAY), targetLabel = "Mon"))
        val paused = rules.saveRule(vitamin.copy(enabled = false, targetLabel = "Off"))
        usage.setFirstDay(LocalDate.of(2026, 11, 23)) // a Monday
        today = LocalDate.of(2026, 12, 10)

        finalize()

        // Weeks of Nov 23 and Nov 30 (ISO) ended on the 29th and the 6th; the week of Dec 7 isn't over.
        assertThat(statuses("uid-$weekly").keys).containsExactly(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30))
        val firstWeek = results.all().first { it.ruleUid == "uid-$weekly" }
        assertThat(firstWeek.window.last).isEqualTo(LocalDate.of(2026, 11, 29))
        assertThat(statuses("uid-$weekdays")[LocalDate.of(2026, 11, 30)]).isEqualTo(ResultStatus.NOT_MET)
        assertThat(statuses("uid-$weekdays")[LocalDate.of(2026, 12, 1)]).isEqualTo(ResultStatus.INACTIVE)
        assertThat(statuses("uid-$paused").values.toSet()).containsExactly(ResultStatus.PAUSED)
        assertThat(results.all().first { it.status == ResultStatus.PAUSED }.amount).isNull()
    }

    @Test
    fun `screen time waits until usage was copied past the window's end`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))
        usage.setFirstDay(dec1)
        usage.setLastRefreshedAt(millis(LocalDate.of(2026, 12, 3), 10)) // last copy on the 3rd

        finalize()

        assertThat(results.all().map { it.window.last }.max()).isEqualTo(LocalDate.of(2026, 12, 2))
        assertThat(results.finalThroughDay.first()).isEqualTo(LocalDate.of(2026, 12, 2))
    }

    @Test
    fun `limits are respected or over, measured from the sessions of the window`() = runTest {
        val id = rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))
        usage.setFirstDay(dec1)
        usage.setLastRefreshedAt(millis(today, 8))
        usage.setSessions(
            listOf(
                UsageSession("a", millis(dec1, 10), millis(dec1, 10) + 30 * 60_000, dec1),
                UsageSession("a", millis(dec1.plusDays(1), 10), millis(dec1.plusDays(1), 12), dec1.plusDays(1)),
            ),
        )

        finalize()

        assertThat(statuses("uid-$id")[dec1]).isEqualTo(ResultStatus.RESPECTED)
        assertThat(statuses("uid-$id")[dec1.plusDays(1)]).isEqualTo(ResultStatus.OVER)
        assertThat(results.all().first { it.window.first == dec1.plusDays(1) }.amount).isEqualTo(2 * 3_600_000L)
        assertThat(results.all().first().target).isEqualTo(3_600_000L)
    }

    @Test
    fun `daily runs skip goals made after the window ended, the backfill and a recalculation take them`() = runTest {
        results.setCursor(LocalDate.of(2026, 12, 3))
        usage.setFirstDay(dec1)
        val late = rules.saveRule(vitamin.copy(createdAt = millis(LocalDate.of(2026, 12, 5), 12)))

        finalize()
        assertThat(statuses("uid-$late").keys).containsExactly(LocalDate.of(2026, 12, 5)) // made during the 5th

        assertThat(finalize.recalculate()).isEqualTo(5)
        val all = results.all()
        assertThat(all.map { it.window.first }).hasSize(5)
        assertThat(all.map { it.source }.toSet()).containsExactly(ResultSource.RECALC) // the 5th was replaced too
        assertThat(finalize.progress.value).isNull()
    }

    @Test
    fun `archived goals and parts made inside a combined goal get no results`() = runTest {
        val archived = rules.saveRule(vitamin)
        rules.setArchived(archived, 1)
        rules.saveRule(vitamin.copy(partOnly = true, targetLabel = "Part"))
        usage.setFirstDay(dec1)

        finalize()

        assertThat(results.all()).isEmpty()
        assertThat(results.finalThroughDay.first()).isEqualTo(LocalDate.of(2026, 12, 5))
    }

    @Test
    fun `a combined goal records which part met it`() = runTest {
        val a = rules.saveRule(vitamin.copy(targetLabel = "A"))
        val b = rules.saveRule(vitamin.copy(targetLabel = "B"))
        val either = rules.saveRule(
            UsageRule(
                0,
                RuleTarget.Combined(listOf("uid-$a", "uid-$b")),
                RuleType.MIN_GOAL,
                UsageRule.COMBINED_AMOUNT,
            ),
        )
        usage.setFirstDay(LocalDate.of(2026, 12, 5))
        entries.log("uid-$b", LocalDate.of(2026, 12, 5), 1, 0)

        finalize()

        val result = results.all().single { it.ruleUid == "uid-$either" }
        assertThat(result.status).isEqualTo(ResultStatus.MET)
        assertThat(result.metByPartUid).isEqualTo("uid-$b")
        assertThat(result.definition).contains("""parts":["uid-$a","uid-$b"]""")
    }

    @Test
    fun `GOAL-18 the backfill over both DST changes stores one result per day, measured over the real day`() = runTest {
        // Berlin: clocks go forward on 2026-03-29 (a 23-hour day) and back on 2026-10-25 (a 25-hour day).
        val id = rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 150))
        val spring = LocalDate.of(2026, 3, 29)
        val autumn = LocalDate.of(2026, 10, 25)
        usage.setFirstDay(spring.minusDays(1))
        today = autumn.plusDays(3)
        usage.setLastRefreshedAt(millis(today, 8))
        val autumnStart = autumn.atStartOfDay(zone).toInstant().toEpochMilli()
        usage.setSessions(
            listOf(
                // 01:00 to 04:00 on the clock is two real hours on the spring day: kept under 2h 30m.
                UsageSession("a", millis(spring, 1), millis(spring, 4), spring),
                // 00:00 to 02:00 (second time) is three real hours on the autumn day: over.
                UsageSession("a", autumnStart, autumnStart + 3 * HOUR, autumn),
            ),
        )

        finalize()

        val stored = results.all().filter { it.ruleUid == "uid-$id" }
        val days = stored.map { it.window.first }
        assertThat(days).containsNoDuplicates()
        assertThat(days).hasSize((spring.minusDays(1).datesUntil(today.minusDays(1)).count()).toInt())
        assertThat(stored.single { it.window.first == spring }.amount).isEqualTo(2 * HOUR)
        assertThat(statuses("uid-$id")[spring]).isEqualTo(ResultStatus.RESPECTED)
        assertThat(stored.single { it.window.first == autumn }.amount).isEqualTo(3 * HOUR)
        assertThat(statuses("uid-$id")[autumn]).isEqualTo(ResultStatus.OVER)
    }

    @Test
    fun `GOAL-18 a time-zone change between runs neither skips nor repeats a day, and never rewrites one`() = runTest {
        val id = rules.saveRule(vitamin)
        usage.setFirstDay(dec1)
        finalize() // Berlin, Monday the 7th: Dec 1..5

        // Flown west to New York; two days later the run adds the 6th and 7th once each.
        zone = ZoneId.of("America/New_York")
        today = LocalDate.of(2026, 12, 9)
        assertThat(finalize()).isEqualTo(2)
        // Far east (UTC+14) the date jumps ahead a day: the 8th is final there.
        zone = ZoneId.of("Pacific/Kiritimati")
        today = LocalDate.of(2026, 12, 10)
        assertThat(finalize()).isEqualTo(1)
        // Back west (UTC-10) the date is earlier again: nothing new, nothing rewritten.
        zone = ZoneId.of("Pacific/Honolulu")
        today = LocalDate.of(2026, 12, 9)
        entries.log("uid-$id", LocalDate.of(2026, 12, 8), 1, 0)
        assertThat(finalize()).isEqualTo(0)

        val days = results.all().map { it.window.first }
        assertThat(days).containsExactlyElementsIn((1..8).map { dec1.withDayOfMonth(it) })
        assertThat(statuses("uid-$id")[LocalDate.of(2026, 12, 8)]).isEqualTo(ResultStatus.NOT_MET)
    }

    @Test
    fun `fitness waits for a first sync while Health Connect is connected`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5000))
        usage.setFirstDay(dec1)

        assertThat(finalize()).isEqualTo(0)
        assertThat(results.finalThroughDay.first()).isNull()

        fitness.updateStatus { it.copy(lastSyncAt = millis(today, 8)) }
        finalize()
        val stored = results.all()
        assertThat(stored).hasSize(5)
        assertThat(stored.map { it.status }.toSet()).containsExactly(ResultStatus.NO_DATA) // Health Connect had nothing
        assertThat(stored.first().amount).isNull()
    }

    @Test
    fun `REV-05 screen time is never final before usage was copied once`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))
        usage.setFirstDay(dec1) // e.g. restored history, nothing copied on this phone yet

        assertThat(finalize()).isEqualTo(0)
        assertThat(results.all()).isEmpty()
        assertThat(results.finalThroughDay.first()).isNull()
    }

    @Test
    fun `REV-05 a worker reads the Health Connect connection before trusting it`() = runTest {
        rules.saveRule(UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5000))
        usage.setFirstDay(dec1)
        // A fresh worker process: the connection isn't read yet and looks like "no permissions".
        fitness.updateStatus { it.copy(permissions = HealthPermissionState.NONE) }
        var refreshed = 0
        val worker = object : FitnessRepository by fitness {
            override suspend fun refreshConnection() {
                refreshed++
                fitness.setStatus(TestFitnessRepository.CONNECTED)
            }
        }

        assertThat(finalizeWith(worker).invoke()).isEqualTo(0) // connected but never synced: wait
        assertThat(refreshed).isEqualTo(1)
        assertThat(results.all()).isEmpty()
        assertThat(results.finalThroughDay.first()).isNull()
    }

    @Test
    fun `REV-05 a recalculation drops windows that no longer exist and keeps deleted goals' results`() = runTest {
        val id = rules.saveRule(vitamin.copy(period = RulePeriod.Weekly, targetLabel = "Gym"))
        usage.setFirstDay(LocalDate.of(2026, 11, 23)) // a Monday
        today = LocalDate.of(2026, 12, 10) // the 8th is the last final day
        // Weeks from Sunday (before the week start changed), one an older run made final further, a deleted goal's.
        results.put(stale("uid-$id", LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 28)))
        results.put(stale("uid-$id", LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 5)))
        results.put(stale("uid-$id", LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 9)))
        results.put(stale("uid-deleted", LocalDate.of(2026, 11, 22), LocalDate.of(2026, 11, 28)))

        finalize.recalculate()

        assertThat(statuses("uid-$id").keys).containsExactly(LocalDate.of(2026, 11, 23), LocalDate.of(2026, 11, 30))
        val sources = results.all().filter { it.ruleUid == "uid-$id" }.map { it.source }.toSet()
        assertThat(sources).containsExactly(ResultSource.RECALC)
        assertThat(statuses("uid-deleted").keys).containsExactly(LocalDate.of(2026, 11, 22))
        assertThat(results.recalculating.first()).isFalse()
    }

    @Test
    fun `REV-05 a recalculation stopped half-way is finished by the next run, still replacing`() = runTest {
        val id = rules.saveRule(vitamin)
        usage.setFirstDay(dec1)
        finalize() // Dec 1..5 with an amount of 1
        rules.saveRule(rules.current().single().copy(id = id, amount = 2))
        // The recalculation stored Dec 1 and 2, then the app was stopped.
        results.setRecalculating(true)
        results.setCursor(dec1.plusDays(1))

        assertThat(finalize()).isEqualTo(3)

        val resumed = results.all().filter { !it.window.first.isBefore(LocalDate.of(2026, 12, 3)) }
        assertThat(resumed).hasSize(3)
        assertThat(resumed.map { it.source }.toSet()).containsExactly(ResultSource.RECALC)
        assertThat(resumed.map { it.target }.toSet()).containsExactly(2L)
        assertThat(results.recalculating.first()).isFalse()

        // The day after, it is a normal daily run again.
        today = today.plusDays(1)
        finalize()
        val dec6 = results.all().single { it.window.first == LocalDate.of(2026, 12, 6) }
        assertThat(dec6.source).isEqualTo(ResultSource.FINAL)
    }

    @Test
    fun `REV-05 the backfill starts at the first personal-goal entry when there is no other data`() = runTest {
        val id = rules.saveRule(vitamin)
        entries.log("uid-$id", LocalDate.of(2026, 12, 2), 1, 0)

        assertThat(finalize()).isEqualTo(4) // Dec 2..5
        assertThat(statuses("uid-$id")[LocalDate.of(2026, 12, 2)]).isEqualTo(ResultStatus.MET)
        assertThat(statuses("uid-$id").keys).hasSize(4)
    }

    @Test
    fun `REV-05 a session ending exactly at midnight counts in full`() = runTest {
        val id = rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60))
        usage.setFirstDay(dec1)
        usage.setLastRefreshedAt(millis(today, 8))
        usage.setSessions(listOf(UsageSession("a", millis(dec1, 23), millis(dec1.plusDays(1), 0), dec1)))

        finalize()

        val result = results.all().single { it.ruleUid == "uid-$id" && it.window.first == dec1 }
        assertThat(result.amount).isEqualTo(3_600_000L) // 23:00 to 00:00:00.000, not a millisecond less
        assertThat(result.status).isEqualTo(ResultStatus.OVER) // exactly the limit
    }

    private fun stale(uid: String, first: LocalDate, last: LocalDate) = RuleResult(
        ruleUid = uid,
        unit = ResultUnit.PERIOD,
        window = DateWindow(first, last),
        status = ResultStatus.MET,
        amount = 1,
        target = 1,
        definition = "{}",
        source = ResultSource.BACKFILL,
        computedAtMs = 0,
    )

    @Test
    fun `windows end on their last day, a one-off goal on its due day only`() {
        val day = LocalDate.of(2026, 12, 31)
        assertThat(FinalizeRuleResultsUseCase.endingWindow(vitamin.copy(period = RulePeriod.Monthly), day))
            .isEqualTo(DateWindow(LocalDate.of(2026, 12, 1), day))
        assertThat(FinalizeRuleResultsUseCase.endingWindow(vitamin.copy(period = RulePeriod.Monthly), day.minusDays(1)))
            .isNull()
        val start = LocalDate.of(2026, 12, 20)
        val once = vitamin.copy(period = RulePeriod.Once(start, day))
        assertThat(FinalizeRuleResultsUseCase.endingWindow(once, day)).isEqualTo(DateWindow(start, day))
        assertThat(FinalizeRuleResultsUseCase.endingWindow(once, day.plusDays(1))).isNull() // overdue days add none
        val openEnded = vitamin.copy(period = RulePeriod.Once(start))
        assertThat(FinalizeRuleResultsUseCase.endingWindow(openEnded, day)).isNull()
    }

    @Test
    fun `status mapping and a definition that survives odd names`() {
        val limit = UsageRule(1, RuleTarget.App("x\"y"), RuleType.MAX_GOAL, 10, uid = "u")
        val window = DateWindow(dec1, dec1)
        fun status(rule: UsageRule, status: RuleStatus, hasData: Boolean = true) =
            FinalizeRuleResultsUseCase.statusOf(RuleProgress(rule, 0, status, window, hasData = hasData))

        assertThat(status(limit, RuleStatus.WARNING)).isEqualTo(ResultStatus.RESPECTED)
        assertThat(status(limit, RuleStatus.EXCEEDED)).isEqualTo(ResultStatus.OVER)
        assertThat(status(vitamin, RuleStatus.OVERDUE)).isEqualTo(ResultStatus.NOT_MET)
        assertThat(status(vitamin, RuleStatus.ON_TRACK, hasData = false)).isEqualTo(ResultStatus.NO_DATA)
        assertThat(status(vitamin, RuleStatus.NOT_ACTIVE_TODAY)).isEqualTo(ResultStatus.INACTIVE)

        val definition = FinalizeRuleResultsUseCase.definitionOf(limit, zone)
        assertThat(definition).isEqualTo(
            """{"type":"MAX_GOAL","metric":"SCREEN_TIME","amount":10,"period":"DAY",""" +
                """"days":["MONDAY","TUESDAY","WEDNESDAY","THURSDAY","FRIDAY","SATURDAY","SUNDAY"],""" +
                """"target":"app:x\"y","zone":"Europe/Berlin"}""",
        )
    }

    @Test
    fun `REV-18 backfill only evaluates rules ending on each day`() = runTest {
        val usageRanges = mutableListOf<TimeRange>()
        val fitnessRanges = mutableListOf<TimeRange>()
        val entryWindows = mutableListOf<DateWindow>()
        val countingUsage = object : UsageRepository by usage {
            override fun observeAppUsageInRange(range: TimeRange, includeExcluded: Boolean, devices: DeviceFilter) =
                usage.observeAppUsageInRange(range, includeExcluded, devices).also { usageRanges += range }
        }
        val countingFitness = object : FitnessRepository by fitness {
            override fun observeHours(metric: FitnessMetric, range: TimeRange) =
                fitness.observeHours(metric, range).also { fitnessRanges += range }
        }
        val countingEntries = object : GoalEntryRepository by entries {
            override fun observeTotals(window: DateWindow) =
                entries.observeTotals(window).also { entryWindows += window }
        }
        val countedFinalize = FinalizeRuleResultsUseCase(
            EvaluateUsageRulesUseCase(countingUsage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(countingFitness, rules, userData),
            EvaluateCustomGoalsUseCase(countingEntries, rules, userData),
            countingUsage,
            countingFitness,
            results,
            time,
            goalEntries = countingEntries,
        )

        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 60, period = RulePeriod.Yearly))
        rules.saveRule(
            UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5000, period = RulePeriod.Monthly),
        )
        rules.saveRule(vitamin.copy(period = RulePeriod.Weekly, targetLabel = "Weekly"))
        rules.saveRule(vitamin.copy(period = RulePeriod.Daily, targetLabel = "Daily"))
        val archived = rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 30))
        rules.setArchived(archived, 1L)
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 30, partOnly = true))

        usage.setFirstDay(dec1)
        usage.setLastRefreshedAt(millis(LocalDate.of(2026, 12, 12), 9))
        fitness.updateStatus { it.copy(lastSyncAt = millis(LocalDate.of(2026, 12, 12), 9)) }
        today = LocalDate.of(2026, 12, 12) // final through Dec 10

        assertThat(countedFinalize()).isEqualTo(10)
        // Yearly screen time and Monthly steps never end during Dec 1..10.
        assertThat(usageRanges).isEmpty()
        assertThat(fitnessRanges).isEmpty()
        // Daily custom runs on all 10 days; Weekly custom only on Dec 6 (Sunday).
        assertThat(entryWindows).hasSize(11)
        assertThat(entryWindows.count { it.first == it.last }).isEqualTo(10)
        assertThat(entryWindows.single { it.first != it.last }).isEqualTo(
            DateWindow(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6)),
        )
    }

    @Test
    fun `REV-18 backfill evaluates combined parts on the combined window without evaluating standalone parts`() =
        runTest {
            val usageRanges = mutableListOf<TimeRange>()
            val fitnessRanges = mutableListOf<TimeRange>()
            val countingUsage = object : UsageRepository by usage {
                override fun observeAppUsageInRange(
                    range: TimeRange,
                    includeExcluded: Boolean,
                    devices: DeviceFilter,
                ) = usage.observeAppUsageInRange(range, includeExcluded, devices).also { usageRanges += range }
            }
            val countingFitness = object : FitnessRepository by fitness {
                override fun observeHours(metric: FitnessMetric, range: TimeRange) =
                    fitness.observeHours(metric, range).also { fitnessRanges += range }
            }
            val countedFinalize = FinalizeRuleResultsUseCase(
                EvaluateUsageRulesUseCase(countingUsage, rules, userData, TestTrackingPolicyRepository()),
                EvaluateFitnessRulesUseCase(countingFitness, rules, userData),
                EvaluateCustomGoalsUseCase(entries, rules, userData),
                countingUsage,
                countingFitness,
                results,
                time,
                goalEntries = entries,
            )

            // Part 1 is a standalone Weekly screen-time rule (does not end Dec 1..5); Part 2 is partOnly fitness.
            val screenPart = rules.saveRule(
                UsageRule(0, RuleTarget.TotalScreenTime, RuleType.MIN_GOAL, 30, period = RulePeriod.Weekly),
            )
            val stepsPart = rules.saveRule(
                UsageRule(0, RuleTarget.Fitness(RuleMetric.STEPS), RuleType.MIN_GOAL, 5000, partOnly = true),
            )
            val combo = rules.saveRule(
                UsageRule(
                    0,
                    RuleTarget.Combined(listOf("uid-$screenPart", "uid-$stepsPart")),
                    RuleType.MIN_GOAL,
                    UsageRule.COMBINED_AMOUNT,
                ),
            )

            usage.setFirstDay(dec1)
            usage.setLastRefreshedAt(millis(today, 9))
            fitness.updateStatus { it.copy(lastSyncAt = millis(today, 9)) }
            usage.setSessions(listOf(UsageSession("a", millis(dec1, 10), millis(dec1, 11), dec1)))

            assertThat(countedFinalize()).isEqualTo(5)
            // Every usage and fitness query must be a single day for the daily combined goal, never the weekly part.
            assertThat(usageRanges).hasSize(5)
            assertThat(usageRanges.all { it.firstDay == it.lastDay }).isTrue()
            assertThat(fitnessRanges).hasSize(5)
            assertThat(fitnessRanges.all { it.firstDay == it.lastDay }).isTrue()

            val dec1Combo = results.all().single { it.ruleUid == "uid-$combo" && it.window.first == dec1 }
            assertThat(dec1Combo.status).isEqualTo(ResultStatus.MET)
            assertThat(dec1Combo.metByPartUid).isEqualTo("uid-$screenPart")
            assertThat(
                results.all().none { it.ruleUid == "uid-$screenPart" || it.ruleUid == "uid-$stepsPart" },
            ).isTrue()
        }

    @Test
    fun `REV-18 repeat period ending on a non-unit-end day skips evaluation`() = runTest {
        val fitnessRanges = mutableListOf<TimeRange>()
        val countingFitness = object : FitnessRepository by fitness {
            override fun observeHours(metric: FitnessMetric, range: TimeRange) =
                fitness.observeHours(metric, range).also { fitnessRanges += range }
        }
        val countedFinalize = FinalizeRuleResultsUseCase(
            EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(countingFitness, rules, userData),
            EvaluateCustomGoalsUseCase(entries, rules, userData),
            usage,
            countingFitness,
            results,
            time,
            goalEntries = entries,
        )

        val repeatMonthly = rules.saveRule(
            UsageRule(
                0,
                RuleTarget.Fitness(RuleMetric.STEPS),
                RuleType.MIN_GOAL,
                5000,
                period = RulePeriod.Monthly,
                repeat = RuleRepeat(RepeatUnit.WEEK, 2),
            ),
        )
        // Store 2 met ISO weeks ending in Dec 2026 (Dec 6 and Dec 13); cursor is Dec 30.
        val weekUnit = ResultUnit.WEEK
        results.put(
            stale("uid-$repeatMonthly", LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6)).copy(unit = weekUnit),
        )
        results.put(
            stale("uid-$repeatMonthly", LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 13)).copy(unit = weekUnit),
        )
        results.setCursor(LocalDate.of(2026, 12, 30))
        fitness.updateStatus { it.copy(lastSyncAt = millis(LocalDate.of(2027, 1, 2), 9)) }
        today = LocalDate.of(2027, 1, 2) // Dec 31 (Thursday) becomes final; Weekly unit does not end on Thursday.

        assertThat(countedFinalize()).isEqualTo(1)
        assertThat(fitnessRanges).isEmpty()
        val decPeriod = results.all().single {
            it.ruleUid == "uid-$repeatMonthly" && it.unit == ResultUnit.PERIOD
        }
        assertThat(decPeriod.window).isEqualTo(DateWindow(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)))
        assertThat(decPeriod.status).isEqualTo(ResultStatus.MET)
        assertThat(decPeriod.amount).isEqualTo(2L)
    }

    private companion object {
        const val HOUR = 3_600_000L
    }
}
