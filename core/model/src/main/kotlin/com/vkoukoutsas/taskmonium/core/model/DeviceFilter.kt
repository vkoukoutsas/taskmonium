package com.vkoukoutsas.taskmonium.core.model

/**
 * DATA-10: whose screen time the usage views show. Imported phones keep their export device id on every session;
 * this phone's sessions have none. Goals and limits always count this phone only.
 */
sealed interface DeviceFilter {
    /** Sessions recorded by this installation (and earlier installations of this phone). The default. */
    data object ThisPhone : DeviceFilter

    /** This phone plus every imported phone, added up. */
    data object AllDevices : DeviceFilter

    /** One imported phone, by its export device id. */
    data class Device(val id: String) : DeviceFilter

    /** Whether this phone's own extras (kept "Other" totals, unlocks) belong in the view. */
    val includesThisPhone: Boolean get() = this !is Device

    fun encode(): String = when (this) {
        ThisPhone -> THIS_PHONE
        AllDevices -> ALL
        is Device -> DEVICE_PREFIX + id
    }

    companion object {
        private const val THIS_PHONE = "this"
        private const val ALL = "all"
        private const val DEVICE_PREFIX = "device:"

        /**
         * The filter to apply: a saved device that is no longer imported, or no imported phone at all, means this
         * phone.
         */
        fun effective(saved: DeviceFilter, others: List<DeviceInfo>): DeviceFilter = when {
            others.isEmpty() -> ThisPhone
            saved is Device && others.none { it.id == saved.id } -> ThisPhone
            else -> saved
        }

        /** Unknown or empty text reads as [ThisPhone]. */
        fun decode(text: String?): DeviceFilter = when {
            text == ALL -> AllDevices

            text != null && text.startsWith(DEVICE_PREFIX) && text.length > DEVICE_PREFIX.length ->
                Device(text.removePrefix(DEVICE_PREFIX))

            else -> ThisPhone
        }
    }
}

/** DATA-10: an imported phone the filter can pick. */
data class DeviceInfo(val id: String, val label: String)
