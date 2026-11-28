package com.sidekick.app.data

import android.content.Context
import android.content.SharedPreferences

/**
 * Manages the "Don't use in these apps" privacy blocklist.
 * Ships with sensible defaults for common banking apps and password managers.
 */
class BlockedAppsRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getBlockedPackages(): Set<String> {
        if (!prefs.contains(KEY_BLOCKED_PACKAGES)) {
            val defaults = DEFAULT_BLOCKED_PACKAGES.toSet()
            saveBlockedPackages(defaults)
            return defaults
        }
        return prefs.getStringSet(KEY_BLOCKED_PACKAGES, emptySet())?.toSet() ?: emptySet()
    }

    fun isBlocked(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return getBlockedPackages().contains(packageName)
    }

    fun addBlockedPackage(packageName: String) {
        val cleaned = packageName.trim()
        if (cleaned.isBlank()) return
        val updated = getBlockedPackages().toMutableSet()
        updated.add(cleaned)
        saveBlockedPackages(updated)
    }

    fun removeBlockedPackage(packageName: String) {
        val updated = getBlockedPackages().toMutableSet()
        updated.remove(packageName)
        saveBlockedPackages(updated)
    }

    fun resetToDefaults() {
        saveBlockedPackages(DEFAULT_BLOCKED_PACKAGES.toSet())
    }

    private fun saveBlockedPackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_BLOCKED_PACKAGES, packages).apply()
    }

    companion object {
        private const val PREFS_NAME = "sidekick_blocked_apps"
        private const val KEY_BLOCKED_PACKAGES = "blocked_packages"

        val DEFAULT_BLOCKED_PACKAGES: List<String> = listOf(
            // Password managers & authenticators
            "com.agilebits.onepassword",
            "com.onepassword.android",
            "com.x8bit.bitwarden",
            "com.lastpass.lpandroid",
            "com.dashlane",
            "com.kunzisoft.keepass.free",
            "keepass2android.keepass2android",
            "com.google.android.apps.authenticator2",
            "com.authy.authy",
            // Banking & wallets
            "com.google.android.apps.walletnfcrel",
            "com.paypal.android.p2pmobile",
            "com.venmo",
            "com.squareup.cash",
            "com.chase.sig.android",
            "com.infonow.bofa",
            "com.wf.wellsfargomobile",
            "com.citi.citimobile",
            "com.konylabs.capitalone",
            "com.revolut.revolut",
            "com.monzo.android",
            "com.robinhood.android",
            "com.coinbase.android"
        )
    }
}
