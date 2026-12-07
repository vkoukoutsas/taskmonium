package com.vkoukoutsas.taskmonium.core.data.ingest

import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.ACTIVITY_PAUSED
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.ACTIVITY_RESUMED
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.ACTIVITY_STOPPED
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.DEVICE_SHUTDOWN
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.DEVICE_STARTUP
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.KEYGUARD_HIDDEN
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.KEYGUARD_SHOWN
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.SCREEN_INTERACTIVE
import com.vkoukoutsas.taskmonium.core.usagestats.RawEventType.SCREEN_NON_INTERACTIVE
import com.vkoukoutsas.taskmonium.core.usagestats.RawUsageEvent
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Every real-world event log that sessionizes wrongly should become a test here. */
class UsageSessionizerTest {

    private val zone = ZoneId.of("Europe/Athens")
    private val day = LocalDate.of(2026, 11, 30)
    private val windowStart = millis(day.atStartOfDay())
    private val windowEnd = millis(day.atTime(23, 0))

    @Test
    fun `resume then pause is one session`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat", "Main"),
            ev(10, 5, ACTIVITY_PAUSED, "chat", "Main"),
        )
        assertThat(sessions).hasSize(1)
        assertThat(sessions.single().packageName).isEqualTo("chat")
        assertThat(sessions.single().durationMillis).isEqualTo(5 * MIN)
        assertThat(sessions.single().day).isEqualTo(day)
    }

    @Test
    fun `switching activities inside one app stays one session`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat", "List"),
            ev(10, 2, ACTIVITY_PAUSED, "chat", "List"),
            ev(10, 2, ACTIVITY_RESUMED, "chat", "Conversation", plusMillis = 300),
            ev(10, 9, ACTIVITY_PAUSED, "chat", "Conversation"),
            ev(10, 9, ACTIVITY_STOPPED, "chat", "List", plusMillis = 500),
        )
        assertThat(sessions).hasSize(1)
        assertThat(sessions.single().durationMillis).isEqualTo(9 * MIN)
    }

    @Test
    fun `sessions further apart than the merge gap stay separate`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat"),
            ev(10, 1, ACTIVITY_PAUSED, "chat"),
            ev(10, 3, ACTIVITY_RESUMED, "chat"),
            ev(10, 4, ACTIVITY_PAUSED, "chat"),
        )
        assertThat(sessions.map { it.durationMillis }).containsExactly(MIN, MIN).inOrder()
    }

    @Test
    fun `screen off ends the session even if the app is still resumed`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "video"),
            ev(10, 30, SCREEN_NON_INTERACTIVE),
            ev(10, 30, ACTIVITY_PAUSED, "video", plusMillis = 200),
            ev(10, 31, ACTIVITY_STOPPED, "video"),
        )
        assertThat(sessions).hasSize(1)
        assertThat(sessions.single().durationMillis).isEqualTo(30 * MIN)
    }

    @Test
    fun `keyguard shown ends the session`() {
        val sessions = sessionize(
            ev(8, 0, ACTIVITY_RESUMED, "news"),
            ev(8, 10, KEYGUARD_SHOWN),
        )
        assertThat(sessions.single().durationMillis).isEqualTo(10 * MIN)
    }

    @Test
    fun `app already in foreground at window start starts at window start`() {
        val sessions = sessionize(ev(0, 20, ACTIVITY_PAUSED, "reader"))
        assertThat(sessions.single().startMillis).isEqualTo(windowStart)
        assertThat(sessions.single().durationMillis).isEqualTo(20 * MIN)
    }

    @Test
    fun `orphan pause after a screen-off ends at the screen-off`() {
        val sessions = sessionize(
            ev(0, 10, SCREEN_NON_INTERACTIVE),
            ev(0, 40, ACTIVITY_STOPPED, "reader"),
        )
        assertThat(sessions.single().durationMillis).isEqualTo(10 * MIN)
    }

    @Test
    fun `session still open at window end is closed there`() {
        val sessions = sessionize(ev(22, 50, ACTIVITY_RESUMED, "game"))
        assertThat(sessions.single().endMillis).isEqualTo(windowEnd)
        assertThat(sessions.single().durationMillis).isEqualTo(10 * MIN)
    }

    @Test
    fun `two apps used in sequence give two sessions`() {
        val sessions = sessionize(
            ev(9, 0, ACTIVITY_RESUMED, "a"),
            ev(9, 10, ACTIVITY_PAUSED, "a"),
            ev(9, 10, ACTIVITY_RESUMED, "b", plusMillis = 100),
            ev(9, 15, ACTIVITY_PAUSED, "b"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("a" to 10 * MIN, "b" to 5 * MIN - 100).inOrder()
    }

    @Test
    fun `session across midnight is split into two days`() {
        val start = millis(day.atTime(23, 40))
        val end = millis(day.plusDays(1).atTime(0, 15))
        val sessions = UsageSessionizer.sessionize(
            listOf(
                RawUsageEvent(start, ACTIVITY_RESUMED, "late"),
                RawUsageEvent(end, ACTIVITY_PAUSED, "late"),
            ),
            windowStart = windowStart,
            windowEnd = millis(day.plusDays(1).atTime(12, 0)),
            zone = zone,
        )
        assertThat(sessions.map { it.day to it.durationMillis })
            .containsExactly(day to 20 * MIN, day.plusDays(1) to 15 * MIN).inOrder()
    }

    @Test
    fun `events are processed in timestamp order`() {
        val sessions = sessionize(
            ev(10, 5, ACTIVITY_PAUSED, "chat"),
            ev(10, 0, ACTIVITY_RESUMED, "chat"),
        )
        assertThat(sessions.single().durationMillis).isEqualTo(5 * MIN)
    }

    @Test
    fun `no events gives no sessions`() {
        assertThat(sessionize()).isEmpty()
    }

    // ---- REV-07: screen/keyguard resume suppression and window bounds ----

    @Test
    fun `late resume after screen-off does not open a phantom session`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "video"),
            ev(10, 15, SCREEN_NON_INTERACTIVE),
            ev(10, 15, ACTIVITY_RESUMED, "launcher", plusMillis = 200),
        )
        assertThat(sessions).hasSize(1)
        assertThat(sessions.single().packageName).isEqualTo("video")
        assertThat(sessions.single().durationMillis).isEqualTo(15 * MIN)
    }

    @Test
    fun `suppressed resume followed by pause does not trigger a Rule-3 orphan session`() {
        val sessions = sessionize(
            ev(0, 10, SCREEN_NON_INTERACTIVE),
            ev(2, 0, ACTIVITY_RESUMED, "alarm"),
            ev(2, 1, ACTIVITY_PAUSED, "alarm"),
        )
        assertThat(sessions).isEmpty()
    }

    @Test
    fun `resume while keyguard is shown after screen-on is suppressed until keyguard hides`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat"),
            ev(10, 5, SCREEN_NON_INTERACTIVE),
            ev(10, 5, KEYGUARD_SHOWN),
            ev(10, 10, SCREEN_INTERACTIVE),
            ev(10, 10, ACTIVITY_RESUMED, "dialer", plusMillis = 100),
            ev(10, 12, ACTIVITY_PAUSED, "dialer"),
            ev(10, 13, SCREEN_NON_INTERACTIVE),
            ev(10, 20, SCREEN_INTERACTIVE),
            ev(10, 21, KEYGUARD_HIDDEN),
            ev(10, 22, ACTIVITY_RESUMED, "chat"),
            ev(10, 25, ACTIVITY_PAUSED, "chat"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("chat" to 5 * MIN, "chat" to 3 * MIN)
            .inOrder()
    }

    @Test
    fun `initial screen-off or locked state before first screen or keyguard event blocks overnight phantoms`() {
        val sessions = sessionize(
            ev(2, 0, ACTIVITY_RESUMED, "alarm"),
            ev(7, 0, SCREEN_INTERACTIVE),
            ev(7, 0, ACTIVITY_RESUMED, "lockui", plusMillis = 500),
            ev(7, 1, ACTIVITY_PAUSED, "lockui"),
            ev(7, 2, KEYGUARD_HIDDEN),
            ev(7, 3, ACTIVITY_RESUMED, "news"),
            ev(7, 10, ACTIVITY_PAUSED, "news"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("news" to 7 * MIN)
    }

    @Test
    fun `shutdown and startup keep prior sessions even when followed by screen-on and unlock`() {
        val sessions = sessionize(
            ev(8, 0, ACTIVITY_RESUMED, "chat"),
            ev(8, 10, ACTIVITY_PAUSED, "chat"),
            ev(8, 20, DEVICE_SHUTDOWN),
            ev(8, 25, DEVICE_STARTUP),
            ev(8, 26, SCREEN_INTERACTIVE),
            ev(8, 27, KEYGUARD_HIDDEN),
            ev(8, 28, ACTIVITY_RESUMED, "news"),
            ev(8, 35, ACTIVITY_PAUSED, "news"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("chat" to 10 * MIN, "news" to 7 * MIN)
            .inOrder()
    }

    @Test
    fun `pre-window screen-off event before windowStart does not drop Rule-3 orphan session`() {
        val sessions = sessionize(
            RawUsageEvent(windowStart - 5 * MIN, SCREEN_NON_INTERACTIVE),
            RawUsageEvent(windowStart + 15 * MIN, ACTIVITY_PAUSED, "reader", "Main"),
        )
        assertThat(sessions).hasSize(1)
        assertThat(sessions.single().packageName).isEqualTo("reader")
        assertThat(sessions.single().startMillis).isEqualTo(windowStart)
        assertThat(sessions.single().durationMillis).isEqualTo(15 * MIN)
    }

    @Test
    fun `post-window events after windowEnd are ignored`() {
        val sessions = sessionize(
            RawUsageEvent(windowEnd + 5 * MIN, ACTIVITY_PAUSED, "after", "Main"),
        )
        assertThat(sessions).isEmpty()
    }

    // ---- TRK-11: device-close merge boundaries, PiP, travel, stale resumes, switching, split screen ----

    @Test
    fun `TRK-11 quick lock and unlock within merge gap across keyguard does not merge sessions`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat"),
            ev(10, 5, KEYGUARD_SHOWN),
            ev(10, 5, KEYGUARD_HIDDEN, plusMillis = 800),
            ev(10, 5, ACTIVITY_RESUMED, "chat", plusMillis = 1_200),
            ev(10, 10, ACTIVITY_PAUSED, "chat"),
        )
        assertThat(sessions.map { it.durationMillis })
            .containsExactly(5 * MIN, 5 * MIN - 1_200L)
            .inOrder()
    }

    @Test
    fun `TRK-11 quick screen off and on within merge gap does not merge sessions`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat"),
            ev(10, 5, SCREEN_NON_INTERACTIVE),
            ev(10, 5, SCREEN_INTERACTIVE, plusMillis = 500),
            ev(10, 5, ACTIVITY_RESUMED, "chat", plusMillis = 1_000),
            ev(10, 10, ACTIVITY_PAUSED, "chat"),
        )
        assertThat(sessions.map { it.durationMillis })
            .containsExactly(5 * MIN, 5 * MIN - 1_000L)
            .inOrder()
    }

    @Test
    fun `TRK-11 pause shortly before device close and resume shortly after unlock does not merge`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat"),
            ev(10, 5, ACTIVITY_PAUSED, "chat"),
            ev(10, 5, SCREEN_NON_INTERACTIVE, plusMillis = 300),
            ev(10, 5, KEYGUARD_SHOWN, plusMillis = 400),
            ev(10, 5, SCREEN_INTERACTIVE, plusMillis = 900),
            ev(10, 5, KEYGUARD_HIDDEN, plusMillis = 1_100),
            ev(10, 5, ACTIVITY_RESUMED, "chat", plusMillis = 1_500),
            ev(10, 10, ACTIVITY_PAUSED, "chat"),
        )
        assertThat(sessions.map { it.durationMillis })
            .containsExactly(5 * MIN, 5 * MIN - 1_500L)
            .inOrder()
    }

    @Test
    fun `TRK-11 device shutdown and startup within merge gap does not merge sessions`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat"),
            ev(10, 5, ACTIVITY_PAUSED, "chat"),
            ev(10, 5, DEVICE_SHUTDOWN, plusMillis = 200),
            ev(10, 5, DEVICE_STARTUP, plusMillis = 800),
            ev(10, 5, ACTIVITY_RESUMED, "chat", plusMillis = 1_500),
            ev(10, 10, ACTIVITY_PAUSED, "chat"),
        )
        assertThat(sessions.map { it.durationMillis })
            .containsExactly(5 * MIN, 5 * MIN - 1_500L)
            .inOrder()
    }

    @Test
    fun `TRK-11 intra-app activity switch within merge gap after an unlock still merges`() {
        val sessions = sessionize(
            ev(9, 59, KEYGUARD_SHOWN),
            ev(9, 59, KEYGUARD_HIDDEN, plusMillis = 30_000),
            ev(10, 0, ACTIVITY_RESUMED, "chat", "List"),
            ev(10, 2, ACTIVITY_PAUSED, "chat", "List"),
            ev(10, 2, ACTIVITY_RESUMED, "chat", "Conversation", plusMillis = 1_500),
            ev(10, 5, ACTIVITY_PAUSED, "chat", "Conversation"),
        )
        assertThat(sessions).hasSize(1)
        assertThat(sessions.single().durationMillis).isEqualTo(5 * MIN)
    }

    @Test
    fun `TRK-11 intra-app activity switch respects exact merge gap boundary`() {
        val atBoundary = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat", "List"),
            ev(10, 2, ACTIVITY_PAUSED, "chat", "List"),
            ev(10, 2, ACTIVITY_RESUMED, "chat", "Detail", plusMillis = UsageSessionizer.MERGE_GAP_MILLIS),
            ev(10, 5, ACTIVITY_PAUSED, "chat", "Detail"),
        )
        assertThat(atBoundary.map { it.durationMillis }).containsExactly(5 * MIN)

        val pastBoundary = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat", "List"),
            ev(10, 2, ACTIVITY_PAUSED, "chat", "List"),
            ev(10, 2, ACTIVITY_RESUMED, "chat", "Detail", plusMillis = UsageSessionizer.MERGE_GAP_MILLIS + 1),
            ev(10, 5, ACTIVITY_PAUSED, "chat", "Detail"),
        )
        assertThat(pastBoundary.map { it.durationMillis })
            .containsExactly(2 * MIN, 3 * MIN - (UsageSessionizer.MERGE_GAP_MILLIS + 1))
            .inOrder()
    }

    @Test
    fun `TRK-11 picture-in-picture pauses the video activity so PiP time is not counted`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "video", "Player"),
            ev(10, 10, ACTIVITY_PAUSED, "video", "Player"),
            ev(10, 10, ACTIVITY_RESUMED, "chat", "Main", plusMillis = 500),
            ev(10, 25, ACTIVITY_PAUSED, "chat", "Main"),
            ev(10, 25, ACTIVITY_RESUMED, "video", "Player", plusMillis = 500),
            ev(10, 35, ACTIVITY_PAUSED, "video", "Player"),
            ev(10, 36, ACTIVITY_STOPPED, "video", "Player"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly(
                "video" to 10 * MIN,
                "chat" to 15 * MIN - 500L,
                "video" to 10 * MIN - 500L,
            )
            .inOrder()
    }

    @Test
    fun `TRK-11 timezone travel splits the same UTC interval at midnight of the viewing zone`() {
        val utc = ZoneId.of("UTC")
        val athens = ZoneId.of("Europe/Athens")
        val newYork = ZoneId.of("America/New_York")
        val spanStart = LocalDateTime.of(2026, 11, 30, 0, 0).atZone(utc).toInstant().toEpochMilli()
        val spanEnd = LocalDateTime.of(2026, 12, 1, 12, 0).atZone(utc).toInstant().toEpochMilli()

        val eastboundEvents = listOf(
            RawUsageEvent(
                LocalDateTime.of(2026, 11, 30, 21, 30).atZone(utc).toInstant().toEpochMilli(),
                ACTIVITY_RESUMED,
                "reader",
            ),
            RawUsageEvent(
                LocalDateTime.of(2026, 11, 30, 22, 30).atZone(utc).toInstant().toEpochMilli(),
                ACTIVITY_PAUSED,
                "reader",
            ),
        )
        assertThat(
            UsageSessionizer.sessionize(eastboundEvents, spanStart, spanEnd, utc)
                .map { it.day to it.durationMillis },
        ).containsExactly(day to 60 * MIN)
        assertThat(
            UsageSessionizer.sessionize(eastboundEvents, spanStart, spanEnd, athens)
                .map { it.day to it.durationMillis },
        ).containsExactly(day to 30 * MIN, day.plusDays(1) to 30 * MIN).inOrder()

        val westboundEvents = listOf(
            RawUsageEvent(
                LocalDateTime.of(2026, 12, 1, 4, 40).atZone(utc).toInstant().toEpochMilli(),
                ACTIVITY_RESUMED,
                "late",
            ),
            RawUsageEvent(
                LocalDateTime.of(2026, 12, 1, 5, 15).atZone(utc).toInstant().toEpochMilli(),
                ACTIVITY_PAUSED,
                "late",
            ),
        )
        assertThat(
            UsageSessionizer.sessionize(westboundEvents, spanStart, spanEnd, utc)
                .map { it.day to it.durationMillis },
        ).containsExactly(day.plusDays(1) to 35 * MIN)
        assertThat(
            UsageSessionizer.sessionize(westboundEvents, spanStart, spanEnd, newYork)
                .map { it.day to it.durationMillis },
        ).containsExactly(day to 20 * MIN, day.plusDays(1) to 15 * MIN).inOrder()
    }

    @Test
    fun `TRK-11 stale resume without matching pause closes at screen-off and ignores later orphan stop`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "news", "Article"),
            ev(10, 5, ACTIVITY_RESUMED, "chat", "Main"),
            ev(10, 8, ACTIVITY_PAUSED, "chat", "Main"),
            ev(10, 15, SCREEN_NON_INTERACTIVE),
            ev(10, 16, ACTIVITY_STOPPED, "news", "Article"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("news" to 15 * MIN, "chat" to 3 * MIN)
            .inOrder()
    }

    @Test
    fun `TRK-11 stale resume across activities closes at shutdown and startup boundaries`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat", "List"),
            ev(10, 2, ACTIVITY_RESUMED, "chat", "Thread"),
            ev(10, 5, ACTIVITY_PAUSED, "chat", "Thread"),
            ev(10, 12, DEVICE_SHUTDOWN),
            ev(14, 0, ACTIVITY_RESUMED, "maps", "Nav"),
            ev(14, 20, DEVICE_STARTUP),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("chat" to 12 * MIN, "maps" to 20 * MIN)
            .inOrder()
    }

    @Test
    fun `TRK-11 stale resume without pause or power event closes at windowEnd`() {
        val sessions = sessionize(
            ev(22, 45, ACTIVITY_RESUMED, "game", "Play"),
        )
        assertThat(sessions).hasSize(1)
        assertThat(sessions.single().packageName).isEqualTo("game")
        assertThat(sessions.single().endMillis).isEqualTo(windowEnd)
        assertThat(sessions.single().durationMillis).isEqualTo(15 * MIN)
    }

    @Test
    fun `TRK-11 rapid interleaved app switching keeps A separate when B exceeds merge gap`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "a"),
            ev(10, 1, ACTIVITY_PAUSED, "a"),
            ev(10, 1, ACTIVITY_RESUMED, "b", plusMillis = 200),
            ev(10, 1, ACTIVITY_PAUSED, "b", plusMillis = 5_000),
            ev(10, 1, ACTIVITY_RESUMED, "a", plusMillis = 5_200),
            ev(10, 2, ACTIVITY_PAUSED, "a"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly(
                "a" to MIN,
                "b" to 4_800L,
                "a" to MIN - 5_200L,
            )
            .inOrder()
    }

    @Test
    fun `TRK-11 very short app switch within merge gap merges A while keeping B counted`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "a"),
            ev(10, 1, ACTIVITY_PAUSED, "a"),
            ev(10, 1, ACTIVITY_RESUMED, "b", plusMillis = 200),
            ev(10, 1, ACTIVITY_PAUSED, "b", plusMillis = 1_000),
            ev(10, 1, ACTIVITY_RESUMED, "a", plusMillis = 1_400),
            ev(10, 2, ACTIVITY_PAUSED, "a"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly(
                "a" to 2 * MIN,
                "b" to 800L,
            )
            .inOrder()
    }

    @Test
    fun `TRK-11 split screen counts two concurrent resumed packages independently`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "video", "Player"),
            ev(10, 5, ACTIVITY_RESUMED, "notes", "Editor"),
            ev(10, 15, ACTIVITY_PAUSED, "notes", "Editor"),
            ev(10, 20, ACTIVITY_PAUSED, "video", "Player"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("video" to 20 * MIN, "notes" to 10 * MIN)
            .inOrder()
    }

    @Test
    fun `TRK-11 split screen closes all concurrent resumed packages on screen-off`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "video", "Player"),
            ev(10, 5, ACTIVITY_RESUMED, "notes", "Editor"),
            ev(10, 12, SCREEN_NON_INTERACTIVE),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("video" to 12 * MIN, "notes" to 7 * MIN)
            .inOrder()
    }

    @Test
    fun `TRK-11 two concurrent resumed activities of the same package count as one session`() {
        val sessions = sessionize(
            ev(10, 0, ACTIVITY_RESUMED, "chat", "List"),
            ev(10, 2, ACTIVITY_RESUMED, "chat", "Thread"),
            ev(10, 5, ACTIVITY_PAUSED, "chat", "List"),
            ev(10, 10, ACTIVITY_PAUSED, "chat", "Thread"),
        )
        assertThat(sessions.map { it.packageName to it.durationMillis })
            .containsExactly("chat" to 10 * MIN)
    }

    // ---- helpers ----

    private fun sessionize(vararg events: RawUsageEvent) =
        UsageSessionizer.sessionize(events.toList(), windowStart, windowEnd, zone)

    private fun ev(
        hour: Int,
        minute: Int,
        type: RawEventType,
        pkg: String = "",
        cls: String? = "Main",
        plusMillis: Long = 0,
    ) = RawUsageEvent(millis(day.atTime(hour, minute)) + plusMillis, type, pkg, if (pkg.isEmpty()) null else cls)

    private fun millis(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()

    private companion object {
        const val MIN = 60_000L
    }
}
