package com.vkoukoutsas.taskmonium.core.common.app

import android.content.Context
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject

/** The installed version name ("1.2.0-dev"). An interface so ViewModels stay unit-testable without Android (SET-02). */
fun interface AppVersionProvider {
    fun versionName(): String
}

internal class PackageManagerAppVersionProvider @Inject constructor(@ApplicationContext private val context: Context) :
    AppVersionProvider {
    override fun versionName(): String =
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
}

@Module
@InstallIn(SingletonComponent::class)
internal abstract class AppVersionModule {
    @Binds abstract fun bindsAppVersionProvider(impl: PackageManagerAppVersionProvider): AppVersionProvider
}
