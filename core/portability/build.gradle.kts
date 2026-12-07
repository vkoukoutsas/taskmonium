// DATA-05: the open export format v1 (docs/EXPORT_FORMAT.md): a streaming archive writer and a bounded reader.
// Pure Kotlin, no Android and no database: core:data maps Room rows to these types. A desktop or web reader could
// reuse this module as is.
plugins {
    alias(libs.plugins.taskmonium.jvm.library)
    alias(libs.plugins.kotlin.serialization)
}

dependencies {
    api(libs.kotlinx.serialization.json)
}
