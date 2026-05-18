package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit

/**
 * Append-only store for blocked package names.
 * Packages can be added but never removed through any app API.
 */
object BlockedApps {
    private const val PREFS_NAME = "blocked_apps"
    private const val KEY_LIST = "list"
    private const val SEPARATOR = "|"

    fun getAll(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_LIST, "") ?: ""
        return if (raw.isBlank()) emptySet()
        else raw.split(SEPARATOR).filter { it.isNotBlank() }.toSet()
    }

    /** Adds a package. No-op if already present. */
    fun add(context: Context, packageName: String) {
        val current = getAll(context).toMutableSet()
        if (current.add(packageName.trim())) {
            prefs(context).edit { putString(KEY_LIST, current.joinToString(SEPARATOR)) }
        }
    }

    fun contains(context: Context, packageName: String): Boolean =
        getAll(context).contains(packageName)

    /** Removes a package. Only call this while [AuthManager.isUnlocked] is true. */
    fun remove(context: Context, packageName: String) {
        val current = getAll(context).toMutableSet()
        if (current.remove(packageName.trim())) {
            prefs(context).edit { putString(KEY_LIST, current.joinToString(SEPARATOR)) }
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
