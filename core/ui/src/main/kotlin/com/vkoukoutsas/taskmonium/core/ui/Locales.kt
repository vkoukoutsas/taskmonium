package com.vkoukoutsas.taskmonium.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Locale

/**
 * The user's current locale, read in a way Compose observes, so text recomposes when the phone language changes.
 * Use this instead of `Locale.getDefault()` in composables (lint: NonObservableLocale).
 */
@Composable
@ReadOnlyComposable
fun currentLocale(): Locale = LocalConfiguration.current.locales[0]
