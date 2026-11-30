// Cross-cutting utilities with no domain meaning: coroutine dispatchers, app scope, injectable time source.
plugins {
    alias(libs.plugins.taskmonium.android.library)
    alias(libs.plugins.taskmonium.hilt)
}

android {
    namespace = "com.vkoukoutsas.taskmonium.core.common"
}

dependencies {
    api(libs.kotlinx.coroutines.android)
}
