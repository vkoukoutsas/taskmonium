package com.vkoukoutsas.taskmonium.feature.goals

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.common.time.TimeSource
import com.vkoukoutsas.taskmonium.core.domain.EvaluateCustomGoalsUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateFitnessRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.EvaluateUsageRulesUseCase
import com.vkoukoutsas.taskmonium.core.domain.FinalizeRuleResultsUseCase
import com.vkoukoutsas.taskmonium.core.domain.LogCustomGoalUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveClockUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveGoalHistoryUseCase
import com.vkoukoutsas.taskmonium.core.domain.ObserveRuleProgressUseCase
import com.vkoukoutsas.taskmonium.core.domain.RefreshCoordinator
import com.vkoukoutsas.taskmonium.core.domain.RuleProgressItem
import com.vkoukoutsas.taskmonium.core.domain.RuleTargetInfo
import com.vkoukoutsas.taskmonium.core.model.Achievement
import com.vkoukoutsas.taskmonium.core.model.AchievementKind
import com.vkoukoutsas.taskmonium.core.model.AchievementScope
import com.vkoukoutsas.taskmonium.core.model.CustomKind
import com.vkoukoutsas.taskmonium.core.model.GoalGroup
import com.vkoukoutsas.taskmonium.core.model.ResultSource
import com.vkoukoutsas.taskmonium.core.model.RulePeriod
import com.vkoukoutsas.taskmonium.core.model.RuleProblem
import com.vkoukoutsas.taskmonium.core.model.RuleProgress
import com.vkoukoutsas.taskmonium.core.model.RuleStatus
import com.vkoukoutsas.taskmonium.core.model.RuleTarget
import com.vkoukoutsas.taskmonium.core.model.RuleType
import com.vkoukoutsas.taskmonium.core.model.TrackingDomain
import com.vkoukoutsas.taskmonium.core.model.UsageRule
import com.vkoukoutsas.taskmonium.core.testing.MainDispatcherRule
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAchievementRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestAppRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestCategoryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestFitnessRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalEntryRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestGoalGroupRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestRuleResultRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestTrackingPolicyRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUsageRuleRepository
import com.vkoukoutsas.taskmonium.core.testing.repository.TestUserDataRepository
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

/** CUS-05 … CUS-10: the Personal tab, quick log with undo, completed and archived goals, the custom editor. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersonalGoalsViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private val res get() = RuntimeEnvironment.getApplication().resources

    private val zone = ZoneId.of("Europe/Berlin")
    private val today = LocalDate.of(2026, 12, 2)
    private val usage = TestUsageRepository()
    private val rules = TestUsageRuleRepository()
    private val entries = TestGoalEntryRepository()
    private val userData = TestUserDataRepository()
    private val fitness = TestFitnessRepository()
    private val time = object : TimeSource {
        override fun nowMillis() = today.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        override fun zone(): ZoneId = this@PersonalGoalsViewModelTest.zone
    }
    private val log = LogCustomGoalUseCase(entries, rules, userData, time)

    private val achievements = TestAchievementRepository()
    private val groups = TestGoalGroupRepository()
    private val results = TestRuleResultRepository()

    private fun viewModel() = GoalsViewModel(
        usage,
        ObserveRuleProgressUseCase(
            EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, userData),
            EvaluateCustomGoalsUseCase(entries, rules, userData),
            TestAppRepository(),
            TestCategoryRepository(),
            TestRuleResultRepository(),
        ),
        ObserveClockUseCase(usage, time),
        fitness,
        rules,
        log,
        entries,
        userData,
        FinalizeRuleResultsUseCase(
            EvaluateUsageRulesUseCase(usage, rules, userData, TestTrackingPolicyRepository()),
            EvaluateFitnessRulesUseCase(fitness, rules, userData),
            EvaluateCustomGoalsUseCase(entries, rules, userData),
            usage,
            fitness,
            results,
            time,
        ),
        achievements,
        groups,
        ObserveGoalHistoryUseCase(results, userData),
        RefreshCoordinator(usage, fitness, time),
    )

    private suspend fun GoalsViewModel.success(check: (GoalsUiState.Success) -> Boolean = { true }) =
        uiState.first { it is GoalsUiState.Success && check(it) } as GoalsUiState.Success

    private val vitamin = UsageRule(0, RuleTarget.Custom(), RuleType.MIN_GOAL, 1, targetLabel = "Vitamin D")

    @Test
    fun `personal goals are always offered and measured, recurring and one-off alike`() = runTest {
        val daily = rules.saveRule(vitamin)
        val rent = rules.saveRule(vitamin.copy(targetLabel = "Pay rent", period = RulePeriod.Once(today, today)))
        val state = viewModel().success { it.items.size == 2 }
        assertThat(state.domains).contains(TrackingDomain.CUSTOM)
        assertThat(state.measured(TrackingDomain.CUSTOM)).isTrue()
        assertThat(state.hero?.rule?.id).isEqualTo(daily)
        assertThat(state.tiles.map { it.rule.id }).containsExactly(rent)
    }

    /** GOAL-17: leaving the tab remembers the hero's value; the next visit shows what was added since. */
    @Test
    fun `the hero shows what was added since the tab was last left`() = runTest {
        val water = vitamin.copy(amount = 8, target = RuleTarget.Custom(CustomKind.AMOUNT), targetLabel = "Water")
        val id = rules.saveRule(water)
        val vm = viewModel()
        vm.onEvent(GoalsEvent.Log(id, 2))
        assertThat(vm.success { it.hero?.progress?.used == 2L }.heroGain).isNull() // never left yet

        vm.onEvent(GoalsEvent.Left)
        vm.onEvent(GoalsEvent.Log(id, 3))
        val back = vm.success { it.hero?.progress?.used == 5L && it.lastSeenHero != null }
        assertThat(userData.lastSeenHero.value?.used).isEqualTo(2L)
        assertThat(back.heroGain).isEqualTo(3L)

        vm.onEvent(GoalsEvent.Left)
        assertThat(vm.success { it.lastSeenHero?.used == 5L }.heroGain).isNull() // nothing new since
    }

    @Test
    fun `a quick log ticks the goal and its message can undo it`() = runTest {
        val id = rules.saveRule(vitamin)
        val vm = viewModel()
        vm.success { it.items.isNotEmpty() }
        vm.onEvent(GoalsEvent.QuickLog(id))
        val message = vm.messages.first() as GoalsMessage.Logged
        assertThat(goalsMessageText(res, message)).isEqualTo("Done: Vitamin D")
        assertThat(vm.success { s -> s.items.single().progress.status == RuleStatus.REACHED }).isNotNull()

        vm.onEvent(GoalsEvent.Undo(message.result))
        assertThat(vm.success { s -> s.items.single().progress.used == 0L }).isNotNull()
    }

    @Test
    fun `a one-off goal done on an earlier day moves to Completed and can be done again`() = runTest {
        val start = today.minusDays(7)
        val id = rules.saveRule(vitamin.copy(period = RulePeriod.Once(start, start.plusDays(3))))
        log.log(id, 1, today.minusDays(2))
        val vm = viewModel()
        val state = vm.success { it.completed.isNotEmpty() }
        assertThat(state.items).isEmpty()
        assertThat(state.completed.single().rule.id).isEqualTo(id)

        vm.onEvent(GoalsEvent.DoAgain(id))
        val copy = rules.observeRules().first { it.size == 2 }.last()
        assertThat(copy.period).isEqualTo(RulePeriod.Once(today, today.plusDays(3)))
        assertThat(copy.uid).isNotEqualTo(rules.current().first().uid)

        // UX-31: Undo removes the copy again.
        val message = vm.messages.first()
        assertThat(goalsMessageText(res, message)).isEqualTo("Added Vitamin D again")
        vm.onEvent(message.undo!!)
        assertThat(rules.observeRules().first { it.size == 1 }.single().id).isEqualTo(id)
    }

    @Test
    fun `archived goals are listed apart and can be restored`() = runTest {
        val id = rules.saveRule(vitamin)
        rules.setArchived(id, 1L)
        val vm = viewModel()
        vm.onEvent(GoalsEvent.ShowArchived(true))
        val state = vm.success { it.showsArchived }
        assertThat(state.archived.map { it.id }).containsExactly(id)
        assertThat(state.items).isEmpty()

        vm.onEvent(GoalsEvent.Restore(id))
        assertThat(vm.success { it.items.isNotEmpty() && it.archived.isEmpty() }).isNotNull()

        // UX-31: Undo archives it again, at the old time.
        val message = vm.messages.first()
        assertThat(goalsMessageText(res, message)).isEqualTo("Restored Vitamin D")
        vm.onEvent(message.undo!!)
        assertThat(rules.observeRules().first { it.single().isArchived }.single().archivedAt).isEqualTo(1L)
    }

    @Test
    fun `the log sheet shows the entries of the goal's window, newest first`() = runTest {
        val id = rules.saveRule(
            vitamin.copy(type = RuleType.MIN_GOAL, amount = 8, target = RuleTarget.Custom(CustomKind.AMOUNT)),
        )
        val vm = viewModel()
        vm.success { it.items.isNotEmpty() }
        vm.onEvent(GoalsEvent.ShowLogSheet(id))
        vm.onEvent(GoalsEvent.Log(id, 2))
        vm.onEvent(GoalsEvent.Log(id, 3, daysAgo = 1)) // yesterday: another daily window
        assertThat(vm.success { it.logSheet?.progress?.used == 2L }.logSheet?.rule?.id).isEqualTo(id)
        assertThat(vm.logEntries.first { it.isNotEmpty() }.map { it.amount }).containsExactly(2)
    }

    @Test
    fun `a deleted entry can be put back with undo`() = runTest {
        val id = rules.saveRule(
            vitamin.copy(type = RuleType.MIN_GOAL, amount = 8, target = RuleTarget.Custom(CustomKind.AMOUNT)),
        )
        val entry = log.log(id, 3)!!
        val vm = viewModel()
        vm.success { s -> s.items.single().progress.used == 3L }

        vm.onEvent(GoalsEvent.DeleteEntry(entry.uid))
        vm.success { s -> s.items.single().progress.used == 0L }

        vm.onEvent(GoalsEvent.RestoreEntry(entry))
        vm.success { s -> s.items.single().progress.used == 3L }
        val restored = entries.current().single()
        assertThat(restored.day).isEqualTo(entry.day)
        assertThat(restored.loggedAtMillis).isEqualTo(entry.loggedAtMillis)
    }

    @Test
    fun `that the notification prompt was shown is remembered for the next start`() = runTest {
        assertThat(viewModel().notificationPermissionAsked.value).isFalse()
        viewModel().onEvent(GoalsEvent.NotificationPermissionAsked)
        assertThat(viewModel().notificationPermissionAsked.first { it }).isTrue()
    }

    @Test
    fun `reminder times follow the phone's 12 or 24 hour clock`() {
        assertThat(clockText(8 * 60, is24Hour = true, java.util.Locale.US)).isEqualTo("08:00")
        assertThat(clockText(18 * 60 + 30, is24Hour = false, java.util.Locale.US)).isEqualTo("6:30 PM")
    }

    @Test
    fun `an overdue goal is as urgent as a limit that is over`() {
        fun item(id: Long, status: RuleStatus) = RuleProgressItem(
            RuleProgress(vitamin.copy(id = id), 0, status),
            RuleTargetInfo("x"),
        )
        val ordered = tileOrder(listOf(item(1, RuleStatus.ON_TRACK), item(2, RuleStatus.OVERDUE)))
        assertThat(ordered.map { it.rule.id }).containsExactly(2L, 1L).inOrder()
    }

    @Test
    fun `snackbar texts name what happened`() {
        val water = vitamin.copy(target = RuleTarget.Custom(CustomKind.AMOUNT, unit = "glasses"), amount = 8)
        val entry = com.vkoukoutsas.taskmonium.core.model.GoalEntry("e", "u", today, 0, 2)
        assertThat(loggedText(res, water, com.vkoukoutsas.taskmonium.core.domain.QuickLogResult.Added(entry)))
            .isEqualTo("Logged 2 glasses")
        assertThat(loggedText(res, vitamin, com.vkoukoutsas.taskmonium.core.domain.QuickLogResult.Removed(entry)))
            .isEqualTo("Unchecked Vitamin D")
    }

    @Test
    @Config(qualifiers = "el")
    fun `snackbar and celebration texts use Greek resources in Greek locale`() {
        val water = vitamin.copy(target = RuleTarget.Custom(CustomKind.AMOUNT, unit = "ποτήρια"), amount = 8)
        val entry = com.vkoukoutsas.taskmonium.core.model.GoalEntry("e", "u", today, 0, 2)
        val added = com.vkoukoutsas.taskmonium.core.domain.QuickLogResult.Added(entry)
        val removed = com.vkoukoutsas.taskmonium.core.domain.QuickLogResult.Removed(entry)
        assertThat(loggedText(res, water, added)).isEqualTo("Καταχωρίστηκαν 2 ποτήρια")
        assertThat(loggedText(res, vitamin, removed)).isEqualTo("Αφαιρέθηκε η σήμανση: Vitamin D")
        assertThat(goalsMessageText(res, GoalsMessage.AddedAgain("Βιταμίνη", GoalsEvent.Resumed)))
            .isEqualTo("Προστέθηκε ξανά: Βιταμίνη")
        assertThat(goalsMessageText(res, GoalsMessage.Restored("Βιταμίνη", GoalsEvent.Resumed)))
            .isEqualTo("Επαναφέρθηκε: Βιταμίνη")
        val earned = Achievement(
            AchievementKind.COMPLETIONS,
            AchievementScope.RULE,
            5,
            today,
            ResultSource.FINAL,
            "u",
            "Περπάτημα",
        )
        assertThat(goalsMessageText(res, GoalsMessage.Earned(listOf(earned))))
            .isEqualTo("Νέο επίτευγμα: Περπάτημα: 5 φορές")
    }

    // ---- Editor ----

    private fun editor(
        ruleId: Long = 0,
        handle: SavedStateHandle = SavedStateHandle(
            mapOf("ruleId" to ruleId, "domain" to TrackingDomain.CUSTOM.name),
        ),
    ) = RuleEditorViewModel(
        handle,
        rules,
        TestAppRepository(),
        TestCategoryRepository(),
        entries,
        time,
        RuntimeEnvironment.getApplication(),
    )

    private suspend fun RuleEditorViewModel.editing() =
        uiState.first { it is RuleEditorUiState.Editing } as RuleEditorUiState.Editing

    /** REV-25: the system may kill the process while the user is in another app; the form is not lost. */
    @Test
    fun `an unsaved goal form comes back after the process was killed, and a saved goal does not`() = runTest {
        val handle = SavedStateHandle(mapOf("ruleId" to 0L, "domain" to TrackingDomain.CUSTOM.name))
        val first = editor(handle = handle)
        first.editing()
        first.onEvent(RuleEditorEvent.SetName("Water"))
        first.onEvent(RuleEditorEvent.SetCustomKind(CustomKind.AMOUNT))
        first.onEvent(RuleEditorEvent.SetUnit("glasses"))

        val restored = editor(handle = handle).editing()
        assertThat(restored.form.name).isEqualTo("Water")
        assertThat(restored.form.target).isEqualTo(RuleTarget.Custom(CustomKind.AMOUNT, "glasses"))
        assertThat(restored.isDirty).isTrue()

        // An existing goal: the restored form is compared with the saved goal, so Close still asks.
        val id = rules.saveRule(vitamin)
        val editHandle = SavedStateHandle(mapOf("ruleId" to id))
        val opened = editor(id, editHandle)
        assertThat(opened.editing().isDirty).isFalse()
        opened.onEvent(RuleEditorEvent.SetName("Vitamin D3"))
        val back = editor(id, editHandle).editing()
        assertThat(back.form.name).isEqualTo("Vitamin D3")
        assertThat(back.isDirty).isTrue()
        val undone = editor(id, editHandle)
        undone.editing()
        undone.onEvent(RuleEditorEvent.SetName("Vitamin D"))
        assertThat(editor(id, editHandle).editing().isDirty).isFalse()
    }

    /** REV-25: groups filter the Goals tab; a group that was deleted shows everything again. */
    @Test
    fun `a goal group filters the Goals tab and falls back to all when it is deleted`() = runTest {
        val walk = rules.saveRule(vitamin.copy(targetLabel = "Walk"))
        val read = rules.saveRule(vitamin.copy(targetLabel = "Read"))
        val readUid = rules.observeRule(read).first()!!.uid
        val groupUid = groups.save(GoalGroup("", "Evening", ruleUids = setOf(readUid)), nowMillis = 1)
        val vm = viewModel()
        assertThat(vm.success { it.items.size == 2 }.groups.map { it.name }).containsExactly("Evening")

        vm.onEvent(GoalsEvent.SelectGroup(groupUid))
        val filtered = vm.success { it.selectedGroup == groupUid }
        assertThat(filtered.items.map { it.rule.id }).containsExactly(read)
        assertThat(filtered.allItems.map { it.rule.id }).containsExactly(walk, read)

        vm.onEvent(GoalsEvent.SelectGroup(null))
        assertThat(vm.success { it.selectedGroup == null }.items).hasSize(2)

        vm.onEvent(GoalsEvent.SelectGroup(groupUid))
        vm.success { it.selectedGroup == groupUid }
        groups.delete(groupUid)
        val fallback = vm.success { it.groups.isEmpty() }
        assertThat(fallback.activeGroup).isNull()
        assertThat(fallback.items).hasSize(2)
    }

    @Test
    fun `a new personal goal needs a name and saves with its unit, step and reminder`() = runTest {
        val vm = editor()
        assertThat(vm.editing().domain).isEqualTo(TrackingDomain.CUSTOM)
        vm.onEvent(RuleEditorEvent.Save)
        assertThat(vm.editing().problems).contains(RuleProblem.NO_NAME)

        vm.onEvent(RuleEditorEvent.SetName("  Water "))
        vm.onEvent(RuleEditorEvent.SetCustomKind(CustomKind.AMOUNT))
        vm.onEvent(RuleEditorEvent.SetUnit("glasses"))
        vm.onEvent(RuleEditorEvent.SetStep(2))
        vm.onEvent(RuleEditorEvent.SetReminder(8 * 60))
        vm.onEvent(RuleEditorEvent.Save)
        vm.closed.first()

        val saved = rules.current().single()
        assertThat(saved.targetLabel).isEqualTo("Water")
        assertThat(saved.target).isEqualTo(RuleTarget.Custom(CustomKind.AMOUNT, "glasses", 2))
        assertThat(saved.amount).isEqualTo(DEFAULT_CUSTOM_AMOUNT)
        assertThat(saved.reminderMinute).isEqualTo(8 * 60)
    }

    @Test
    fun `stay under turns the reminder off, and there is no hard limit`() = runTest {
        val vm = editor()
        vm.onEvent(RuleEditorEvent.SetReminder(UsageRule.REMINDER_ANY_TIME))
        vm.onEvent(RuleEditorEvent.SetType(RuleType.LIMIT))
        assertThat(vm.editing().form.type).isEqualTo(RuleType.MIN_GOAL)
        vm.onEvent(RuleEditorEvent.SetType(RuleType.MAX_GOAL))
        assertThat(vm.editing().form.type).isEqualTo(RuleType.MAX_GOAL)
        assertThat(vm.editing().form.reminderMinute).isNull()
    }

    @Test
    fun `editing shows how many entries a delete removes, and archive keeps them`() = runTest {
        val id = rules.saveRule(vitamin)
        log.log(id, 1)
        log.log(id, 1, today.minusDays(1))
        val vm = editor(id)
        assertThat(vm.editing { it.entryCount == 2 }.form.name).isEqualTo("Vitamin D")
        vm.onEvent(RuleEditorEvent.Archive)
        vm.closed.first()
        assertThat(rules.current().single().archivedAt).isNotNull()
        assertThat(entries.current()).hasSize(2)
    }

    private suspend fun RuleEditorViewModel.editing(check: (RuleEditorUiState.Editing) -> Boolean) =
        uiState.first { it is RuleEditorUiState.Editing && check(it) } as RuleEditorUiState.Editing

    @Test
    fun `achievements not celebrated yet show one snackbar with See and are then celebrated (ACH-04)`() = runTest {
        val earned = listOf(
            Achievement(AchievementKind.COMPLETIONS, AchievementScope.RULE, 5, today, ResultSource.FINAL, "u", "Walk"),
        )
        achievements.addNew(earned, 0)
        val vm = viewModel()
        vm.success()

        vm.onEvent(GoalsEvent.Resumed)

        val message = vm.messages.first() as GoalsMessage.Earned
        assertThat(goalsMessageText(res, message)).isEqualTo("Achievement earned: Walk: 5 times")
        assertThat(message.undo).isNull()
        assertThat(achievements.uncelebrated()).isEmpty()
    }
}
