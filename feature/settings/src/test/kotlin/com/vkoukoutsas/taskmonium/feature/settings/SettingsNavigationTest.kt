package com.vkoukoutsas.taskmonium.feature.settings

import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import com.google.common.truth.Truth.assertThat
import com.vkoukoutsas.taskmonium.feature.settings.navigation.sharedSettingsViewModelOwner
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** REV-22: shared SettingsViewModel scoping across subpages and safe Settings intent launches. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SettingsNavigationTest {

    @Test
    fun `settings root and subpages resolve to the same shared ViewModelStoreOwner`() {
        val activityOwner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val settingsEntry = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
        val subpageEntry = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }

        val rootOwner = sharedSettingsViewModelOwner(settingsEntry, navController = null, activity = activityOwner)
        val pageOwner = sharedSettingsViewModelOwner(subpageEntry, navController = null, activity = activityOwner)

        assertThat(rootOwner).isSameInstanceAs(activityOwner)
        assertThat(pageOwner).isSameInstanceAs(activityOwner)
        assertThat(rootOwner).isSameInstanceAs(pageOwner)
    }

    @Test
    fun `falls back to back stack entry when activity owner is unavailable`() {
        val entryOwner = object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }

        assertThat(sharedSettingsViewModelOwner(entryOwner, navController = null, activity = null))
            .isSameInstanceAs(entryOwner)
    }

    @Test
    fun `openUsageAccessSettings tries package URI first and falls back safely`() {
        val app = RuntimeEnvironment.getApplication()
        val launched = mutableListOf<Intent>()
        val wrapper = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                launched += intent
                if (intent.data != null) throw ActivityNotFoundException("no direct handler")
            }
        }

        assertThat(wrapper.openUsageAccessSettings()).isTrue()
        assertThat(launched).hasSize(2)
        assertThat(launched[0].action).isEqualTo(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        assertThat(launched[0].data.toString()).isEqualTo("package:${app.packageName}")
        assertThat(launched[1].action).isEqualTo(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        assertThat(launched[1].data).isNull()
    }

    @Test
    fun `openUsageAccessSettings and startActivityOrNotify return false when no activity handles intent`() {
        val app = RuntimeEnvironment.getApplication()
        val wrapper = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent) {
                throw ActivityNotFoundException("missing settings")
            }
        }

        assertThat(wrapper.openUsageAccessSettings()).isFalse()
        assertThat(wrapper.startActivityOrNotify(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS))).isFalse()
    }
}
