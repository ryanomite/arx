package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit

/**
 * Append-only store for blocked Settings screens (and any other per-screen blocks).
 *
 * Each entry is stored as "packageName§titleKeyword". At runtime the Accessibility
 * Service checks whether the foreground package matches AND the window title contains
 * the keyword (case-insensitive).
 *
 * Example entry: "com.android.settings§VPN"
 */
object BlockedScreens {
    private const val PREFS_NAME = "blocked_screens"
    private const val KEY_LIST  = "list"
    private const val ROW_SEP   = "|"        // separates rows
    private const val FIELD_SEP = "\u00A7"   // § separates pkg from keyword within a row

    data class ScreenRule(val packageName: String, val titleKeyword: String) {
        override fun toString() = "$packageName$FIELD_SEP$titleKeyword"
    }

    fun getAll(context: Context): List<ScreenRule> {
        val raw = prefs(context).getString(KEY_LIST, "") ?: ""
        if (raw.isBlank()) return emptyList()
        return raw.split(ROW_SEP)
            .filter { it.contains(FIELD_SEP) }
            .map {
                val parts = it.split(FIELD_SEP, limit = 2)
                ScreenRule(parts[0], parts[1])
            }
    }

    /** Adds a rule. No-op if an identical rule already exists. */
    fun add(context: Context, packageName: String, titleKeyword: String) {
        val current = getAll(context).toMutableList()
        val rule = ScreenRule(packageName.trim(), titleKeyword.trim())
        if (current.none { it == rule }) {
            current.add(rule)
            prefs(context).edit {
                putString(KEY_LIST, current.joinToString(ROW_SEP) { it.toString() })
            }
        }
    }

    /** Removes a rule. Only call this while [AuthManager.isUnlocked] is true. */
    fun remove(context: Context, rule: ScreenRule) {
        val current = getAll(context).toMutableList()
        if (current.remove(rule)) {
            prefs(context).edit {
                putString(KEY_LIST, current.joinToString(ROW_SEP) { it.toString() })
            }
        }
    }

    /** Replaces all entries (for import). */
    fun replaceAll(context: Context, rules: List<ScreenRule>) {
        prefs(context).edit {
            putString(KEY_LIST, rules.joinToString(ROW_SEP) { it.toString() })
        }
    }

    /**
     * Returns true if any stored rule matches both the given package name and
     * either the window title or the class name (case-insensitive keyword contains check).
     */
    fun matches(context: Context, packageName: String, windowTitle: String, className: String = ""): Boolean {
        return getAll(context).any { rule ->
            rule.packageName == packageName &&
                (windowTitle.contains(rule.titleKeyword, ignoreCase = true) ||
                    className.contains(rule.titleKeyword, ignoreCase = true))
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
