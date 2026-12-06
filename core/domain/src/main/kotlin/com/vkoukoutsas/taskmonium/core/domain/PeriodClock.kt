package com.vkoukoutsas.taskmonium.core.domain

import com.vkoukoutsas.taskmonium.core.model.UsagePeriod
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * ARCH-07: whether showing [period] at [b] needs new queries compared with [a]. A calendar period (day, week, month,
 * year, last 7 days) only depends on the date and zone; a rolling window ends at "now", so every new clock counts.
 */
fun sameForPeriod(period: UsagePeriod, a: ClockSnapshot, b: ClockSnapshot): Boolean =
    period !is UsagePeriod.Rolling && a.today == b.today && a.zone == b.zone

/**
 * ARCH-07: drops a (period, clock) pair that would re-run the same range queries: same period, and a clock that is the
 * same for it ([sameForPeriod]). For screens that use the clock only for the date: a resume, a refresh or an unrelated
 * preference change then re-subscribes nothing, and Room still re-emits changed tables on its own. Not for screens
 * that show something depending on "now" itself (staleness, the current hour).
 */
fun Flow<Pair<UsagePeriod, ClockSnapshot>>.distinctByDate(): Flow<Pair<UsagePeriod, ClockSnapshot>> =
    distinctUntilChanged { (oldPeriod, old), (newPeriod, new) ->
        oldPeriod == newPeriod && (old == new || sameForPeriod(newPeriod, old, new))
    }
