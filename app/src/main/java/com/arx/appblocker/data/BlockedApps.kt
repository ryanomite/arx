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

    /**
     * Supports exact package names and simple wildcards in stored rules:
     * * = any sequence, ? = any single character.
     */
    fun contains(context: Context, packageName: String): Boolean =
        getAll(context).any { rule -> matchesRule(rule, packageName) }

    private fun matchesRule(rule: String, packageName: String): Boolean {
        val trimmed = rule.trim()
        if (trimmed.isEmpty()) return false

        // Full regex pattern if wrapped in forward slashes: /pattern/
        if (trimmed.startsWith("/") && trimmed.endsWith("/") && trimmed.length >= 2) {
            val pattern = trimmed.substring(1, trimmed.length - 1)
            return try {
                Regex(pattern).matches(packageName)
            } catch (_: Exception) {
                false
            }
        }

        // Fast path for exact package names.
        if (!trimmed.contains('*') && !trimmed.contains('?')) {
            return trimmed == packageName
        }

        val regex = trimmed
            .split("*")
            .joinToString(".*") { starChunk ->
                starChunk
                    .split("?")
                    .joinToString(".") { Regex.escape(it) }
            }

        return Regex("^$regex$").matches(packageName)
    }

    /** Replaces all entries (for import). */
    fun replaceAll(context: Context, packages: Set<String>) {
        prefs(context).edit { putString(KEY_LIST, packages.joinToString(SEPARATOR)) }
    }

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
