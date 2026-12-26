package org.novrin.kids.policy

/** What the phone reports about the apps LOCK and BEDTIME must leave running. */
interface PackageSource {
    val self: String

    /** The default phone app, which also places emergency calls. */
    fun defaultDialer(): String?

    fun defaultSms(): String?

    /** Preinstalled apps that handle AlarmClock.ACTION_SET_ALARM or AlarmClock.ACTION_SHOW_ALARMS. */
    fun alarmApps(): Set<String>

    /** Preinstalled apps that open ContactsContract.Contacts.CONTENT_URI. */
    fun contactsApps(): Set<String>
}

/** Builds the set of packages LOCK and BEDTIME never suspend: this app, calls, SMS, the alarm clock and contacts. */
object ExemptPackages {
    /**
     * Clock, contacts and system apps on the family's phones (Infinix XOS, Xiaomi HyperOS) that the intent
     * lookups may miss. TODO(verify on device): confirm each name on the Infinix Note 8 and Redmi 13C.
     */
    val OEM_ALLOWLIST: Set<String> = setOf(
        "com.android.deskclock",
        "com.google.android.deskclock",
        "com.android.contacts",
        "com.transsion.deskclock",
    )

    /**
     * Play services and the Google services framework deliver the push that wakes the sync (DEVICE_SYNC.md). LOCK
     * never suspends them, even where they show a launcher icon; the schedule, app controls and data firewall already
     * leave them alone ([org.novrin.kids.data.DataCandidates.SYSTEM_ESSENTIALS]).
     */
    val PUSH_DELIVERY: Set<String> = setOf("com.google.android.gms", "com.google.android.gsf")

    fun build(source: PackageSource): Set<String> =
        setOfNotNull(source.self, source.defaultDialer(), source.defaultSms()) +
            source.alarmApps() +
            source.contactsApps() +
            OEM_ALLOWLIST
}
