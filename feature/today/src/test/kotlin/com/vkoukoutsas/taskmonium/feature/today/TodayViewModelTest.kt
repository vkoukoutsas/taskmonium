package com.vkoukoutsas.taskmonium.feature.today

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.ReceiveTurbine
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.data.ingest.IngestResult
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.GetFitnessSummaryUseCase
import com.vkoukoutsas.taskmonium.core.domain.GetPeriodUsageUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.PeriodSelection
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.DeviceInfo
import com.vkoukoutsas.taskmonium.core.model.FitnessHour
import com.vkoukoutsas.taskmonium.core.model.FitnessMetric
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.model.WeekStart
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.data.TestData
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.WeekFields
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class) // virtual time in the midnight test: testScheduler.currentTime
class TodayViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val today = TestData.today // Monday 30 Nov 2026
    private val zone = ZoneId.of("UTC")
    private val usage = TestUsageRepository()
    private val prefs = TestUserDataRepository()
    private val rules = TestUsageRuleRepository()
    private val categories = TestCategoryRepository()
    private val fitness = TestFitnessRepository()
    private val time = object : TimeSource {
        var now = today.atTime(15, 0).atZone(zone).toInstant().toEpochMilli()

        /** Set to `{ testScheduler.currentTime }` to let the wall clock run with virtual time (midnight tests). */
        var elapsed: () -> Long = { 0L }
        override fun nowMillis() = now + elapsed()
        override fun zone(): ZoneId = this@TodayViewModelTest.zone
    }

    /** The saved selection a test opens on; the screen itself always opens on Today (TODAY-06). */
    private var startHandle = SavedStateHandle()

    private fun startOn(kind: PeriodKind) {
        startHandle = SavedStateHandle(mapOf("period_selection" to PeriodSelection(kind).encode()))
    }

    private fun viewModel(handle: SavedStateHandle = startHandle) = TodayViewModel(
        handle,
        usage,
        prefs,
        GetPeriodUsageUseCase(usage, time, TestTrackingPolicyRepository()),
        EvaluateUsageRulesUseCase(usage, rules, TestUserDataRepository(), TestTrackingPolicyRepository()),
        ObserveClockUseCase(usage, time),
        time,
        categories,
        fitness,
        GetFitnessSummaryUseCase(fitness),
        RefreshCoordinator(usage, fitness, time),
    )

    private fun session(day: LocalDate, minutes: Int): UsageSession {
        val start = day.atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        return UsageSession("com.chat", start, start + minutes * 60_000L, day)
    }

    @Test
    fun `opens on today's day view by default`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        viewModel().uiState.test {
            val state = awaitItem() as TodayUiState.Success
            assertThat(state.period).isEqualTo(UsagePeriod.Day(today))
            assertThat(state.isCurrent).isTrue()
            assertThat(state.usage.stats.totalMillis).isEqualTo(30 * 60_000L)
            assertThat(state.usage.stats.isPartial).isTrue()
            assertThat(state.usage.buckets).hasSize(24)
            assertThat(state.canGoForward).isFalse()
        }
    }

    /** DATA-10: no chips until a phone is imported; the choice is saved and switches the numbers. */
    @Test
    fun `the device filter appears with an imported phone and switches the usage`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        prefs.setDeviceFilter(DeviceFilter.AllDevices)
        val vm = viewModel()
        vm.uiState.test {
            val alone = awaitItem() as TodayUiState.Success
            assertThat(alone.devices.isShown).isFalse()
            assertThat(alone.devices.filter).isEqualTo(DeviceFilter.ThisPhone) // nothing imported yet

            usage.deviceSessions.value = mapOf("tablet" to listOf(session(today, 20)))
            usage.otherDevices.value = listOf(DeviceInfo("tablet", "Tablet"))
            val all = expectMostRecentItem() as TodayUiState.Success
            assertThat(all.devices.isShown).isTrue()
            assertThat(all.devices.others.map { it.label }).containsExactly("Tablet") // labels: TodayTextsTest
            assertThat(all.usage.stats.totalMillis).isEqualTo(50 * 60_000L)

            vm.onEvent(TodayEvent.SelectDevices(DeviceFilter.Device("tablet")))
            val tablet = awaitItem() as TodayUiState.Success
            assertThat(prefs.userPreferences.value.deviceFilter).isEqualTo(DeviceFilter.Device("tablet"))
            assertThat(tablet.usage.stats.totalMillis).isEqualTo(20 * 60_000L)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `TODAY-06 the breakdown groups the period's apps by category`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        categories.setCategories(emptyList())
        viewModel().uiState.test {
            val state = awaitItem() as TodayUiState.Success
            assertThat(state.breakdown.map { it.category }).containsExactly(null)
            assertThat(state.breakdownMillis).isEqualTo(state.usage.stats.totalMillis)
        }
    }

    @Test
    fun `TODAY-06 hidden apps are in the donut under Other but not in the tracked total`() = runTest {
        val start = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        usage.setApps(listOf(TrackedApp("com.launcher", "Launcher", isExcluded = true)))
        usage.setSessions(
            listOf(session(today, 30), UsageSession("com.launcher", start, start + 10 * 60_000L, today)),
        )
        categories.setCategories(emptyList())
        viewModel().uiState.test {
            val state = awaitItem() as TodayUiState.Success
            assertThat(state.usage.stats.totalMillis).isEqualTo(30 * 60_000L)
            assertThat(state.breakdownMillis).isEqualTo(40 * 60_000L)
            assertThat(state.breakdown.single().apps.map { it.app.packageName })
                .containsExactly("com.chat", "com.launcher").inOrder()
            assertThat(state.otherHasHiddenApps).isTrue()
        }
    }

    // ---- GOAL-04 / GOAL-05 ----

    @Test
    fun `today shows the goals summary and limit badges, other periods don't`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        rules.saveRule(UsageRule(0, RuleTarget.App("com.chat"), RuleType.LIMIT, 25)) // 30 of 25: over
        rules.saveRule(UsageRule(0, RuleTarget.TotalScreenTime, RuleType.LIMIT, 120)) // respected
        rules.saveRule(UsageRule(0, RuleTarget.App("com.chat"), RuleType.MIN_GOAL, 10)) // reached
        val vm = viewModel()
        vm.uiState.test {
            val day = awaitItem() as TodayUiState.Success
            assertThat(day.showsRules).isTrue()
            assertThat(day.limitsRespected to day.limits.size).isEqualTo(1 to 2)
            assertThat(day.goalsReached to day.goals.size).isEqualTo(1 to 1)
            assertThat(day.limitBadge("com.chat")).isEqualTo(RuleStatus.EXCEEDED)
            assertThat(day.limitBadge("com.other")).isNull()

            vm.onEvent(TodayEvent.SelectKind(PeriodKind.WEEK))
            val week = awaitItem() as TodayUiState.Success
            assertThat(week.showsRules).isFalse()
            assertThat(week.limitBadge("com.chat")).isNull()
        }
    }

    @Test
    fun `without usage access shows NoUsageAccess`() = runTest {
        usage.usageAccess = false
        viewModel().uiState.test {
            assertThat(awaitItem()).isEqualTo(TodayUiState.NoUsageAccess)
        }
    }

    @Test
    fun `opens on Today even when another kind was picked before`() = runTest {
        prefs.setDefaultPeriodKind(PeriodKind.MONTH)
        viewModel().uiState.test {
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Day(today))
        }
    }

    @Test
    fun `selecting a kind switches the range and remembers it as the default`() = runTest {
        usage.setSessions(listOf(session(today.minusDays(2), 60), session(today, 30)))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(TodayEvent.SelectKind(PeriodKind.WEEK))
            val week = awaitItem() as TodayUiState.Success
            assertThat(week.period).isEqualTo(UsagePeriod.Week.containing(today))
            assertThat(week.usage.buckets).hasSize(7)
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(prefs.userPreferences.first().defaultPeriodKind).isEqualTo(PeriodKind.WEEK)
    }

    @Test
    fun `switching kind keeps the place of a past period`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 1, 1))
        val september = PeriodSelection(PeriodKind.MONTH, LocalDate.of(2026, 9, 1)).encode()
        val vm = viewModel(SavedStateHandle(mapOf("period_selection" to september)))
        vm.uiState.test {
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Month(YearMonth.of(2026, 9)))
            vm.onEvent(TodayEvent.SelectKind(PeriodKind.DAY))
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Day(LocalDate.of(2026, 9, 1)))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `previous navigates back but never before the first recorded day`() = runTest {
        usage.setFirstDay(today.minusDays(1))
        val vm = viewModel()
        vm.uiState.test {
            assertThat((awaitItem() as TodayUiState.Success).canGoBack).isTrue()
            vm.onEvent(TodayEvent.Previous)
            val yesterday = awaitItem() as TodayUiState.Success
            assertThat(yesterday.period).isEqualTo(UsagePeriod.Day(today.minusDays(1)))
            assertThat(yesterday.canGoBack).isFalse()
            assertThat(yesterday.canGoForward).isTrue()
            vm.onEvent(TodayEvent.Previous) // ignored at the bound
            expectNoEvents()
        }
    }

    @Test
    fun `week navigation stops at the current week and Now returns to it`() = runTest {
        startOn(PeriodKind.WEEK)
        usage.setFirstDay(LocalDate.of(2026, 11, 1))
        val vm = viewModel()
        vm.uiState.test {
            val current = awaitItem() as TodayUiState.Success
            assertThat(current.canGoForward).isFalse()
            vm.onEvent(TodayEvent.Next) // never into the future
            expectNoEvents()
            vm.onEvent(TodayEvent.Previous)
            val week48 = awaitItem() as TodayUiState.Success
            assertThat((week48.period as UsagePeriod.Week).weekNumber).isEqualTo(48)
            assertThat(week48.isCurrent).isFalse()
            vm.onEvent(TodayEvent.GoToNow)
            assertThat(awaitPeriod()).isEqualTo(current.period)
        }
    }

    @Test
    fun `picker ignores periods in the future or before tracking started`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 11, 1))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(TodayEvent.SelectPeriod(UsagePeriod.Month(YearMonth.of(2026, 12))))
            vm.onEvent(TodayEvent.SelectPeriod(UsagePeriod.Month(YearMonth.of(2026, 10))))
            expectNoEvents()
            vm.onEvent(TodayEvent.SelectPeriod(UsagePeriod.Day(LocalDate.of(2026, 11, 5))))
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Day(LocalDate.of(2026, 11, 5)))
        }
    }

    @Test
    fun `selection survives process death`() = runTest {
        val handle = SavedStateHandle()
        val first = viewModel(handle)
        first.uiState.test {
            awaitItem()
            first.onEvent(TodayEvent.SelectKind(PeriodKind.LAST_48H))
            awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        viewModel(handle).uiState.test {
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Rolling.Last48Hours)
        }
    }

    @Test
    fun `resume triggers ingestion`() = runTest {
        val vm = viewModel()
        vm.onEvent(TodayEvent.Resumed)
        assertThat(usage.refreshCount).isEqualTo(1)
    }

    // ---- TRK-13: refresh failures and permission changes ----

    @Test
    fun `a failed refresh keeps stored usage and shows the failure with the last good time`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        val lastGood = time.nowMillis() - 30 * 60_000L
        usage.setLastRefreshedAt(lastGood)
        usage.refreshResult = IngestResult.Failed(IllegalStateException("disk full"))
        val vm = viewModel()
        vm.uiState.test {
            assertThat(awaitSuccess().refreshStatus.needsAttention).isFalse()
            vm.onEvent(TodayEvent.Refresh)
            val failed = awaitSuccessUntil { !it.isRefreshing && it.refreshStatus.lastAttemptFailed }
            assertThat(failed.usage.stats.totalMillis).isEqualTo(30 * 60_000L)
            assertThat(failed.refreshStatus.lastSuccessAt).isEqualTo(lastGood)
            assertThat(failed.refreshStatus.needsAttention).isTrue()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `retry after a failure clears the failure`() = runTest {
        usage.setLastRefreshedAt(time.nowMillis() - 60_000L)
        usage.refreshResult = IngestResult.Failed(IllegalStateException("disk full"))
        val vm = viewModel()
        vm.uiState.test {
            awaitSuccess()
            vm.onEvent(TodayEvent.Refresh)
            awaitSuccessUntil { it.refreshStatus.lastAttemptFailed }
            usage.refreshResult = IngestResult.Success(3)
            usage.successfulRefreshAt = time.nowMillis()
            vm.onEvent(TodayEvent.Refresh)
            val ok = awaitSuccessUntil { !it.isRefreshing && !it.refreshStatus.lastAttemptFailed }
            assertThat(ok.refreshStatus.needsAttention).isFalse()
            assertThat(ok.refreshStatus.lastSuccessAt).isEqualTo(time.nowMillis())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `no successful refresh for a while is shown as stale`() = runTest {
        usage.setLastRefreshedAt(time.nowMillis() - TodayViewModel.STALE_AFTER_MILLIS - 1)
        viewModel().uiState.test {
            val state = awaitSuccess()
            assertThat(state.refreshStatus.isStale).isTrue()
            assertThat(state.refreshStatus.lastAttemptFailed).isFalse()
        }
    }

    @Test
    fun `access revoked during a refresh switches to NoUsageAccess`() = runTest {
        usage.refreshResult = IngestResult.NoUsageAccess // the run found access gone after the initial check
        val vm = viewModel()
        vm.uiState.test {
            awaitSuccess()
            vm.onEvent(TodayEvent.Resumed)
            assertThat(awaitItemUntil { it == TodayUiState.NoUsageAccess }).isEqualTo(TodayUiState.NoUsageAccess)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a refresh in flight is not started twice and shows progress`() = runTest {
        val gate = CompletableDeferred<Unit>()
        usage.refreshGate = gate
        val vm = viewModel()
        vm.uiState.test {
            awaitSuccess()
            vm.onEvent(TodayEvent.Resumed)
            vm.onEvent(TodayEvent.Refresh)
            assertThat(awaitSuccessUntil { it.isRefreshing }.isRefreshing).isTrue()
            assertThat(usage.refreshCount).isEqualTo(1)
            gate.complete(Unit)
            awaitSuccessUntil { !it.isRefreshing }
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ---- RANGE-13: the visible period follows the clock ----

    @Test
    fun `a rolling window advances on resume`() = runTest {
        startOn(PeriodKind.LAST_24H)
        val vm = viewModel()
        vm.uiState.test {
            val before = awaitSuccess()
            time.now += 2 * HOUR
            vm.onEvent(TodayEvent.Resumed)
            val after = awaitSuccessUntil { it.usage.range.toMillis != before.usage.range.toMillis }
            assertThat(after.usage.range.toMillis).isEqualTo(before.usage.range.toMillis + 2 * HOUR)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `a worker ingestion moves a rolling window while the screen stays visible`() = runTest {
        startOn(PeriodKind.LAST_24H)
        val vm = viewModel()
        vm.uiState.test {
            val before = awaitSuccess()
            time.now += HOUR
            usage.setLastRefreshedAt(time.now) // the hourly worker finished
            val after = awaitSuccessUntil { it.usage.range.toMillis != before.usage.range.toMillis }
            assertThat(after.usage.range.toMillis).isEqualTo(time.now)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `the current day rolls over at midnight but a chosen past day stays`() = runTest {
        usage.setFirstDay(today.minusDays(10))
        time.now = today.atTime(23, 50).atZone(zone).toInstant().toEpochMilli() - testScheduler.currentTime
        time.elapsed = { testScheduler.currentTime } // waiting below lets virtual time (and the clock) pass midnight
        val pastDay = PeriodSelection(PeriodKind.DAY, today.minusDays(3)).encode()
        val current = viewModel()
        val past = viewModel(SavedStateHandle(mapOf("period_selection" to pastDay)))
        current.uiState.test {
            assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Day(today))
            past.uiState.test {
                assertThat(awaitPeriod()).isEqualTo(UsagePeriod.Day(today.minusDays(3)))
                val pastAfter = awaitSuccessUntil { it.today == today.plusDays(1) }
                assertThat(pastAfter.period).isEqualTo(UsagePeriod.Day(today.minusDays(3)))
                cancelAndIgnoreRemainingEvents()
            }
            assertThat(awaitSuccessUntil { it.today == today.plusDays(1) }.period)
                .isEqualTo(UsagePeriod.Day(today.plusDays(1)))
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `week start preference changes week boundaries`() = runTest {
        startOn(PeriodKind.WEEK)
        prefs.setWeekStart(WeekStart.LOCALE)
        viewModel().uiState.test {
            val week = awaitPeriod() as UsagePeriod.Week
            assertThat(week.weekFields).isEqualTo(WeekFields.of(Locale.getDefault()))
        }
    }

    private companion object {
        const val HOUR = 60 * 60_000L
    }

    private suspend fun ReceiveTurbine<TodayUiState>.awaitPeriod(): UsagePeriod =
        (awaitItem() as TodayUiState.Success).period

    private suspend fun ReceiveTurbine<TodayUiState>.awaitSuccess(): TodayUiState.Success =
        awaitItemUntil { it is TodayUiState.Success } as TodayUiState.Success

    private suspend fun ReceiveTurbine<TodayUiState>.awaitSuccessUntil(
        predicate: (TodayUiState.Success) -> Boolean,
    ): TodayUiState.Success = awaitItemUntil { it is TodayUiState.Success && predicate(it) } as TodayUiState.Success

    /** Skips intermediate emissions (combine may emit once per changed input). */
    private suspend fun ReceiveTurbine<TodayUiState>.awaitItemUntil(
        predicate: (TodayUiState) -> Boolean,
    ): TodayUiState {
        while (true) {
            val item = awaitItem()
            if (predicate(item)) return item
        }
    }

    // ---- FIT-18 ----

    @Test
    fun `today's fitness shows next to screen time on the current day only`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        usage.setFirstDay(today.minusDays(1))
        val nine = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        fitness.setHours(listOf(FitnessHour(FitnessMetric.STEPS, nine, 4210.0)))
        val vm = viewModel()
        vm.uiState.test {
            val state = awaitSuccessUntil { it.fitness != null }
            assertThat(state.fitness).isEqualTo(FitnessToday(steps = 4210, activeMillis = 0))
            assertThat(state.showsFitness).isTrue()

            vm.onEvent(TodayEvent.Previous)
            val yesterday = awaitSuccessUntil { it.period == UsagePeriod.Day(today.minusDays(1)) }
            assertThat(yesterday.fitness).isNull()
            assertThat(yesterday.showsFitness).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `no fitness card when fitness is off or nothing is recorded today`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        viewModel().uiState.test {
            assertThat(awaitSuccess().fitness).isNull()
            val nine = today.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            fitness.setHours(listOf(FitnessHour(FitnessMetric.STEPS, nine, 100.0)))
            assertThat(awaitSuccessUntil { it.fitness != null }.fitness?.steps).isEqualTo(100)
            fitness.updateStatus { it.copy(enabled = false) }
            assertThat(awaitSuccessUntil { it.fitness == null }.fitness).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    // ---- REV-26: search, sort, and interactive chart ----

    @Test
    fun `search filters displayed apps case-insensitively without losing period totals`() = runTest {
        usage.setApps(
            listOf(
                TrackedApp("com.chat", "Chat"),
                TrackedApp("com.browser", "Browser"),
                TrackedApp("com.notes", "Notes"),
            ),
        )
        usage.setSessions(
            listOf(
                appSession("com.chat", today, 9, 60),
                appSession("com.browser", today, 10, 30),
                appSession("com.notes", today, 11, 10),
            ),
        )
        val vm = viewModel()
        vm.uiState.test {
            val initial = awaitSuccess()
            assertThat(initial.displayedApps.map { it.app.label }).containsExactly("Chat", "Browser", "Notes").inOrder()

            vm.onEvent(TodayEvent.SearchQueryChanged("br"))
            val filtered = awaitSuccessUntil { it.searchQuery == "br" }
            assertThat(filtered.displayedApps.map { it.app.label }).containsExactly("Browser")
            assertThat(filtered.usage.stats.totalMillis).isEqualTo(100 * 60_000L)

            vm.onEvent(TodayEvent.SearchQueryChanged("  NO "))
            val trimmed = awaitSuccessUntil { it.searchQuery == "  NO " }
            assertThat(trimmed.displayedApps.map { it.app.label }).containsExactly("Notes")

            vm.onEvent(TodayEvent.SearchQueryChanged("missing"))
            val empty = awaitSuccessUntil { it.searchQuery == "missing" }
            assertThat(empty.displayedApps).isEmpty()

            vm.onEvent(TodayEvent.SearchQueryChanged(""))
            val reset = awaitSuccessUntil { it.searchQuery.isEmpty() }
            assertThat(reset.displayedApps.map { it.app.label }).containsExactly("Chat", "Browser", "Notes").inOrder()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `sort order switches between time, opens, and name`() = runTest {
        usage.setApps(
            listOf(
                TrackedApp("com.video", "YouTube"),
                TrackedApp("com.browser", "Browser"),
                TrackedApp("com.alpha", "alpha"),
            ),
        )
        usage.setSessions(
            listOf(
                appSession("com.video", today, 9, 60),
                appSession("com.browser", today, 10, 6),
                appSession("com.browser", today, 10, 6, minuteOffset = 10),
                appSession("com.browser", today, 10, 6, minuteOffset = 20),
                appSession("com.browser", today, 10, 6, minuteOffset = 30),
                appSession("com.browser", today, 10, 6, minuteOffset = 40),
                appSession("com.alpha", today, 11, 3),
                appSession("com.alpha", today, 11, 3, minuteOffset = 10),
                appSession("com.alpha", today, 11, 4, minuteOffset = 20),
            ),
        )
        val vm = viewModel()
        vm.uiState.test {
            val byTime = awaitSuccess()
            assertThat(byTime.sortOrder).isEqualTo(AppSortOrder.TIME)
            assertThat(byTime.displayedApps.map { it.app.label })
                .containsExactly("YouTube", "Browser", "alpha").inOrder()

            vm.onEvent(TodayEvent.SelectSortOrder(AppSortOrder.OPENS))
            val byOpens = awaitSuccessUntil { it.sortOrder == AppSortOrder.OPENS }
            assertThat(byOpens.displayedApps.map { it.app.label })
                .containsExactly("Browser", "alpha", "YouTube").inOrder()

            vm.onEvent(TodayEvent.SelectSortOrder(AppSortOrder.NAME))
            val byName = awaitSuccessUntil { it.sortOrder == AppSortOrder.NAME }
            assertThat(byName.displayedApps.map { it.app.label })
                .containsExactly("alpha", "Browser", "YouTube").inOrder()

            vm.onEvent(TodayEvent.SelectSortOrder(AppSortOrder.TIME))
            val backToTime = awaitSuccessUntil { it.sortOrder == AppSortOrder.TIME }
            assertThat(backToTime.displayedApps.map { it.app.label })
                .containsExactly("YouTube", "Browser", "alpha").inOrder()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `tapping chart bars toggles selection and switching periods clears it`() = runTest {
        usage.setSessions(listOf(session(today, 30)))
        usage.setFirstDay(today.minusDays(1))
        val vm = viewModel()
        vm.uiState.test {
            val initial = awaitSuccess()
            assertThat(initial.selectedBucketIndex).isNull()
            assertThat(initial.selectedBucket).isNull()

            vm.onEvent(TodayEvent.SelectBucket(10))
            val selected = awaitSuccessUntil { it.selectedBucketIndex == 10 }
            assertThat(selected.selectedBucket).isEqualTo(selected.usage.buckets[10])
            assertThat(selected.canDrillSelectedBucket).isFalse()

            vm.onEvent(TodayEvent.SelectBucket(10))
            assertThat(awaitSuccessUntil { it.selectedBucketIndex == null }.selectedBucket).isNull()

            vm.onEvent(TodayEvent.SelectBucket(99))
            expectNoEvents()

            vm.onEvent(TodayEvent.SelectBucket(2))
            awaitSuccessUntil { it.selectedBucketIndex == 2 }
            vm.onEvent(TodayEvent.Previous)
            val previous = awaitSuccessUntil { it.period == UsagePeriod.Day(today.minusDays(1)) }
            assertThat(previous.selectedBucketIndex).isNull()
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `daily bars in week, month, and 7d drill into selectable days only`() = runTest {
        usage.setFirstDay(LocalDate.of(2026, 11, 1))
        startOn(PeriodKind.WEEK)
        val vm = viewModel()
        vm.uiState.test {
            awaitSuccess()
            // Current week starts Mon 2026-11-30 (= today), so index 1 (Tue 2026-12-01) is in the future.
            vm.onEvent(TodayEvent.SelectBucket(1))
            val futureBar = awaitSuccessUntil { it.selectedBucketIndex == 1 }
            assertThat(futureBar.canDrillSelectedBucket).isFalse()
            vm.onEvent(TodayEvent.DrillIntoBucket(1))
            expectNoEvents()

            // Go to previous week (2026-11-23 .. 2026-11-29) and drill into index 2 (2026-11-25).
            vm.onEvent(TodayEvent.Previous)
            val pastWeek = awaitSuccessUntil { it.period == UsagePeriod.Week(LocalDate.of(2026, 11, 23)) }
            assertThat(pastWeek.selectedBucketIndex).isNull()
            vm.onEvent(TodayEvent.SelectBucket(2))
            val selectedDay = awaitSuccessUntil { it.selectedBucketIndex == 2 }
            assertThat(selectedDay.canDrillSelectedBucket).isTrue()
            vm.onEvent(TodayEvent.DrillIntoBucket(2))
            val drilled = awaitSuccessUntil { it.period == UsagePeriod.Day(LocalDate.of(2026, 11, 25)) }
            assertThat(drilled.selectedBucketIndex).isNull()

            // Last 7 days: index 4 is today - 2 days.
            vm.onEvent(TodayEvent.SelectKind(PeriodKind.LAST_7_DAYS))
            awaitSuccessUntil { it.period == UsagePeriod.Last7Days }
            vm.onEvent(TodayEvent.SelectBucket(4))
            assertThat(awaitSuccessUntil { it.selectedBucketIndex == 4 }.canDrillSelectedBucket).isTrue()
            vm.onEvent(TodayEvent.DrillIntoBucket(4))
            assertThat(awaitSuccessUntil { it.period == UsagePeriod.Day(today.minusDays(2)) }.selectedBucketIndex)
                .isNull()

            // Month view: index 9 is 2026-11-10.
            vm.onEvent(TodayEvent.SelectKind(PeriodKind.MONTH))
            awaitSuccessUntil { it.period == UsagePeriod.Month(YearMonth.of(2026, 11)) }
            vm.onEvent(TodayEvent.SelectBucket(9))
            assertThat(awaitSuccessUntil { it.selectedBucketIndex == 9 }.canDrillSelectedBucket).isTrue()
            vm.onEvent(TodayEvent.DrillIntoBucket(9))
            val nov10 = awaitSuccessUntil { it.period == UsagePeriod.Day(LocalDate.of(2026, 11, 10)) }
            assertThat(nov10.selectedBucketIndex).isNull()

            // Year view (monthly buckets) does not drill into a single day.
            vm.onEvent(TodayEvent.SelectKind(PeriodKind.YEAR))
            awaitSuccessUntil { it.period == UsagePeriod.Year(2026) }
            vm.onEvent(TodayEvent.SelectBucket(10))
            assertThat(awaitSuccessUntil { it.selectedBucketIndex == 10 }.canDrillSelectedBucket).isFalse()
            vm.onEvent(TodayEvent.DrillIntoBucket(10))
            expectNoEvents()
            cancelAndIgnoreRemainingEvents()
        }
    }

    private fun appSession(
        packageName: String,
        day: LocalDate,
        hour: Int,
        minutes: Int,
        minuteOffset: Int = 0,
    ): UsageSession {
        val start = day.atTime(hour, minuteOffset).atZone(zone).toInstant().toEpochMilli()
        return UsageSession(packageName, start, start + minutes * 60_000L, day)
    }
}
