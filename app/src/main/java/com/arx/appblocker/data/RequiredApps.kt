package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit

/**
 * Store for package names that must stay running.
 */
object RequiredApps {
    private const val PREFS_NAME = "required_apps"
    private const val KEY_LIST = "list"
    private const val SEPARATOR = "|"

    fun getAll(context: Context): Set<String> {
        val raw = prefs(context).getString(KEY_LIST, "") ?: ""
        return if (raw.isBlank()) emptySet()
        else raw.split(SEPARATOR).filter { it.isNotBlank() }.toSet()
    }

    fun add(context: Context, packageName: String) {
        val current = getAll(context).toMutableSet()
        if (current.add(packageName.trim())) {
            prefs(context).edit { putString(KEY_LIST, current.joinToString(SEPARATOR)) }
        }
    }

    fun remove(context: Context, packageName: String) {
        val current = getAll(context).toMutableSet()
        if (current.remove(packageName.trim())) {
            prefs(context).edit { putString(KEY_LIST, current.joinToString(SEPARATOR)) }
        }
    }

    /** Replaces all entries (for import). */
    fun replaceAll(context: Context, packages: Set<String>) {
        prefs(context).edit { putString(KEY_LIST, packages.joinToString(SEPARATOR)) }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}