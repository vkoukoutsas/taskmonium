package com.vkoukoutsas.taskmonium.feature.categories

import androidx.lifecycle.SavedStateHandle
import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.model.Category
import com.vkoukoutsas.taskmonium.core.model.DefaultCategories
import com.vkoukoutsas.taskmonium.core.model.DeviceFilter
import com.vkoukoutsas.taskmonium.core.model.DeviceInfo
import com.vkoukoutsas.taskmonium.core.model.PeriodKind
import com.vkoukoutsas.taskmonium.core.model.TrackedApp
import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import com.vkoukoutsas.taskmonium.core.model.UsageSession
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CategoriesViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 11, 30)
    private val usage = TestUsageRepository()
    private val categories = TestCategoryRepository()
    private val userData = TestUserDataRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = at(today, 15)
        override fun zone(): ZoneId = this@CategoriesViewModelTest.zone
    }

    private val social = Category(1, "Social", 0xFF1E88E5, sortOrder = 0)
    private val learning = Category(2, "German learning", 0xFF43A047, sortOrder = 1)

    private fun viewModel(handle: SavedStateHandle = SavedStateHandle()) = CategoriesViewModel(
        handle,
        usage,
        categories,
        userData,
        ObserveClockUseCase(usage, time),
        time,
        RefreshCoordinator(usage, TestFitnessRepository(), time),
    )

    private fun at(day: LocalDate, hour: Int, minute: Int = 0) =
        day.atTime(hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun session(pkg: String, day: LocalDate, hour: Int, minutes: Int) =
        UsageSession(pkg, at(day, hour), at(day, hour, minutes), day)

    @Test
    fun `first open seeds the default categories once and lists them`() = runTest {
        val vm = viewModel()
        vm.uiState.test {
            var state = awaitItem()
            while (state !is CategoriesUiState.Success || state.categories.isEmpty()) state = awaitItem()
            assertThat(
                state.categories.map {
                    it.name
                },
            ).containsExactlyElementsIn(DefaultCategories.all.map { it.name })
            assertThat(state.totalMillis).isEqualTo(0)
            cancelAndIgnoreRemainingEvents()
        }
        viewModel() // a second screen instance doesn't seed again
        assertThat(categories.seeded).isTrue()
        assertThat(categories.current()).hasSize(DefaultCategories.all.size)
        assertThat(categories.seedCalls).isEqualTo(2) // asked twice, seeded once
    }

    @Test
    fun `groups today's usage by category, unused categories shown, hidden apps left out`() = runTest {
        categories.setCategories(listOf(social, learning))
        usage.setApps(
            listOf(
                TrackedApp("insta", "Instagram", categoryId = 1),
                TrackedApp("browser", "Browser"),
                TrackedApp("secret", "Secret", categoryId = 1, isExcluded = true),
            ),
        )
        usage.setSessions(
            listOf(
                session("insta", today, 9, 30),
                session("browser", today, 10, 20),
                session("secret", today, 11, 45),
                session("insta", today.minusDays(1), 9, 50), // another day
            ),
        )
        viewModel().uiState.test {
            val state = awaitItem() as CategoriesUiState.Success
            assertThat(state.period).isEqualTo(UsagePeriod.Day(today))
            assertThat(
                state.groups.map {
                    it.category?.name
                },
            ).containsExactly("Social", "German learning", null).inOrder()
            assertThat(state.groups.map { it.foregroundMillis }).containsExactly(30 * MIN, 0L, 20 * MIN).inOrder()
            assertThat(state.totalMillis).isEqualTo(50 * MIN)
        }
    }

    @Test
    fun `a week shows the week's totals and remembers the selection`() = runTest {
        categories.setCategories(listOf(social))
        usage.setApps(listOf(TrackedApp("insta", "Instagram", categoryId = 1)))
        usage.setFirstDay(today.minusDays(20))
        usage.setSessions(listOf(session("insta", today, 9, 30), session("insta", today.minusDays(1), 9, 50)))
        val handle = SavedStateHandle()
        val vm = viewModel(handle)
        vm.uiState.test {
            awaitItem()
            vm.onEvent(CategoriesEvent.SelectKind(PeriodKind.WEEK))
            val week = awaitItem() as CategoriesUiState.Success
            assertThat(week.period).isEqualTo(UsagePeriod.Week.containing(today))
            assertThat(week.groups.first().foregroundMillis).isEqualTo(30 * MIN) // Monday 30 Nov starts the week

            vm.onEvent(CategoriesEvent.Previous)
            val previous = awaitItem() as CategoriesUiState.Success
            assertThat(previous.groups.first().foregroundMillis).isEqualTo(50 * MIN)
        }
        viewModel(handle).uiState.test {
            val restored = awaitItem() as CategoriesUiState.Success
            assertThat(restored.period).isEqualTo(UsagePeriod.Week.containing(today.minusDays(7)))
        }
    }

    @Test
    fun `creating a category adds it to the list`() = runTest {
        categories.setCategories(listOf(social))
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(CategoriesEvent.Create("German learning", 0xFF43A047))
            val state = awaitItem() as CategoriesUiState.Success
            assertThat(state.categories.map { it.name }).containsExactly("Social", "German learning").inOrder()
        }
    }

    @Test
    fun `without usage access the screen says so, like the Apps view, and recovers once granted`() = runTest {
        usage.usageAccess = false
        val vm = viewModel()
        vm.uiState.test {
            assertThat(awaitItem()).isEqualTo(CategoriesUiState.NoUsageAccess)

            usage.usageAccess = true
            vm.onEvent(CategoriesEvent.Resumed)
            var state = awaitItem()
            while (state !is CategoriesUiState.Success) state = awaitItem()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(usage.refreshCount).isEqualTo(1)
    }

    @Test
    fun `refresh runs once even when pulled twice and does not run without access`() = runTest {
        val gate = CompletableDeferred<Unit>()
        usage.refreshGate = gate
        val vm = viewModel()
        vm.uiState.test {
            awaitItem()
            vm.onEvent(CategoriesEvent.Refresh)
            vm.onEvent(CategoriesEvent.Refresh)
            assertThat((awaitItem() as CategoriesUiState.Success).isRefreshing).isTrue()
            gate.complete(Unit)
            assertThat((awaitItem() as CategoriesUiState.Success).isRefreshing).isFalse()
            cancelAndIgnoreRemainingEvents()
        }
        assertThat(usage.refreshCount).isEqualTo(1)

        usage.usageAccess = false
        viewModel().onEvent(CategoriesEvent.Refresh)
        assertThat(usage.refreshCount).isEqualTo(1)
    }

    @Test
    fun `the device filter shows an imported phone, is saved, and chips appear only with another phone`() = runTest {
        categories.setCategories(listOf(social))
        usage.setApps(listOf(TrackedApp("insta", "Instagram", categoryId = 1)))
        usage.setSessions(listOf(session("insta", today, 9, 30)))
        val vm = viewModel()
        vm.uiState.test {
            val alone = awaitItem() as CategoriesUiState.Success
            assertThat(alone.devices.isShown).isFalse()
            assertThat(alone.devices.filter).isEqualTo(DeviceFilter.ThisPhone)

            usage.deviceSessions.value = mapOf("pixel9" to listOf(session("insta", today, 9, 45)))
            usage.otherDevices.value = listOf(DeviceInfo("pixel9", "Pixel 9"))
            var shown = awaitItem() as CategoriesUiState.Success
            while (!shown.devices.isShown) shown = awaitItem() as CategoriesUiState.Success
            assertThat(shown.groups.first().foregroundMillis).isEqualTo(30 * MIN) // this phone only, as before

            vm.onEvent(CategoriesEvent.SelectDevices(DeviceFilter.Device("pixel9")))
            val pixel = DeviceFilter.Device("pixel9")
            var other = awaitItem() as CategoriesUiState.Success
            while (other.devices.filter != pixel) other = awaitItem() as CategoriesUiState.Success
            assertThat(other.groups.first().foregroundMillis).isEqualTo(45 * MIN)
            cancelAndIgnoreRemainingEvents()
        }
        // The choice is shared with the Apps view and the next visit.
        assertThat(userData.userPreferences.first().deviceFilter).isEqualTo(DeviceFilter.Device("pixel9"))
    }

    private companion object {
        const val MIN = 60_000L
    }
}
