package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * UX-31: the rule editor closes with a short confirmation ("Limit saved", "Goal archived") that the screen it returns
 * to shows as a snackbar. The app's navigation puts it in the previous back stack entry's [SavedStateHandle] under
 * [EDITOR_MESSAGE_KEY]; the screen passes that handle here.
 */
const val EDITOR_MESSAGE_KEY = "editor_message"

@Composable
fun EditorMessageEffect(handle: SavedStateHandle?, snackbar: SnackbarHostState) {
    if (handle == null) return
    LaunchedEffect(handle, snackbar) {
        handle.getStateFlow<String?>(EDITOR_MESSAGE_KEY, null).filterNotNull().collect { message ->
            // Consumed at once, so it is not shown again after rotation or when coming back to the screen.
            handle[EDITOR_MESSAGE_KEY] = null
            launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(message)
            }
        }
    }
}
