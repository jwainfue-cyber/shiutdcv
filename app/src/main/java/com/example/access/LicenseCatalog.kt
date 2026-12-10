package com.example.access

import com.google.firebase.auth.FirebaseUser

data class PresetLicenseKey(
    val code: String,
    val durationDays: Int
)

object LicenseCatalog {
    const val ADMIN_EMAIL = "mda800039@gmail.com"

    val keys1Day: List<PresetLicenseKey> = listOf(
        "MB1D-A7K2-9X4M",
        "MB1D-B3N8-5Q2R",
        "MB1D-C9P4-7W6T",
        "MB1D-D5V1-3Y8L",
        "MB1D-E2H6-8Z4J",
        "MB1D-F4M9-2C7N",
        "MB1D-G8R3-6K5P",
        "MB1D-H1T7-4B9W",
        "MB1D-J6W5-9D3V",
        "MB1D-K9Z2-1F8X"
    ).map { PresetLicenseKey(code = it, durationDays = 1) }

    val keys7Days: List<PresetLicenseKey> = listOf(
        "MB7D-L4Q8-2M9C",
        "MB7D-M7R3-6P5N",
        "MB7D-N2T9-8V4K",
        "MB7D-P5W1-3X7H",
        "MB7D-Q8Y6-9B2J",
        "MB7D-R3Z4-5D8L",
        "MB7D-S6B7-1F3M",
        "MB7D-T9C2-4G6P",
        "MB7D-V1D5-7H9R",
        "MB7D-W4F8-2J3T"
    ).map { PresetLicenseKey(code = it, durationDays = 7) }

    val keys1Month: List<PresetLicenseKey> = listOf(
        "MB1M-X7G3-5K9V",
        "MB1M-Y2H6-8L4W",
        "MB1M-Z5J9-3M7X",
        "MB1M-A8K1-6N2Y",
        "MB1M-B3L4-9P5Z",
        "MB1M-C6M7-2Q8A",
        "MB1M-D9N2-4R1B",
        "MB1M-E1P5-7S6C",
        "MB1M-F4Q8-1T3D",
        "MB1M-G7R1-9V4E"
    ).map { PresetLicenseKey(code = it, durationDays = 30) }

    val allPresetKeys: List<PresetLicenseKey> = keys1Day + keys7Days + keys1Month

    private val durationByCode: Map<String, Int> = allPresetKeys.associate { it.code to it.durationDays }

    fun normalizeKey(raw: String): String = raw.trim().replace(Regex("\\s+"), "").uppercase()

    fun findPresetDuration(raw: String): Int? = durationByCode[normalizeKey(raw)]

    fun resolvedEmail(user: FirebaseUser?): String {
        if (user == null) return ""
        val direct = user.email?.trim().orEmpty()
        if (direct.length >= 3) return direct
        return user.providerData
            .firstOrNull { !it.email.isNullOrBlank() }
            ?.email
            ?.trim()
            .orEmpty()
    }

    fun isAdminUser(user: FirebaseUser?): Boolean {
        if (user == null) return false
        val email = resolvedEmail(user).lowercase()
        if (email != ADMIN_EMAIL) return false
        val hasGoogleProvider = user.providerData.any { it.providerId == "google.com" }
        return user.isEmailVerified || hasGoogleProvider
    }

    fun isAdminEmail(email: String?): Boolean {
        return email?.trim()?.lowercase() == ADMIN_EMAIL
    }

    fun durationLabel(days: Int): String = when (days) {
        1 -> "1 Day"
        7 -> "7 Days"
        30 -> "1 Month (30d)"
        else -> "$days Days"
    }
}
