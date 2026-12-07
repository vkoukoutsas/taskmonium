package com.vkoukoutsas.taskmonium.core.common.message

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import javax.inject.Inject
import javax.inject.Singleton

/** What a message's button does; the app shell carries it out. */
enum class AppMessageAction { OPEN_USAGE_ACCESS, }

/** [text] and [actionLabel] are string resource ids (I18N-01): the app shell words them in the current language. */
data class AppMessage(val text: Int, val actionLabel: Int? = null, val action: AppMessageAction? = null)

/**
 * UI-03: messages for the app-wide snackbar, from anywhere (a worker result, a lost permission). Each message is shown
 * once, by whichever screen is visible; messages posted while no one listens wait (a few at most).
 */
@Singleton
class AppMessages @Inject constructor() {
    private val channel = Channel<AppMessage>(CAPACITY)

    val messages: Flow<AppMessage> = channel.receiveAsFlow()

    fun post(message: AppMessage) {
        channel.trySend(message)
    }

    private companion object {
        const val CAPACITY = 4
    }
}
