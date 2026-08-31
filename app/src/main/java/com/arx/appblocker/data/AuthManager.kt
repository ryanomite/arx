package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit

/**
 * Backward-compatible facade over [UnlockManager].
 * Kept so older callers (accessibility service, blocked-data stores) can query
 * whether the app is unlocked without knowing about the multi-obstacle flow.
 */
object AuthManager {

    private const val PREFS_NAME = "arx_auth"
    private const val KEY_HASH = "pw_hash"

    /** Migrates from old salted SHA-256 format to unsalted MD5. */
    fun migrateIfNeeded(context: Context) {
        val p = prefs(context)
        val oldHash = p.getString(KEY_HASH, null)
        if (oldHash != null && !UnlockManager.hasPassword1(context)) {
            // Promote old single-password hash into obstacle 1.
            UnlockManager.setStoredHash1(context, oldHash)
        }
        p.edit { remove(KEY_HASH) }
    }

    fun hasPassword(context: Context): Boolean =
        UnlockManager.hasBothPasswords(context)

    /** The app is unlocked only when all obstacles have been cleared and it granted access. */
    fun isUnlocked(context: Context): Boolean =
        UnlockManager.isUnlocked(context)

    /** Legacy concept replaced by the multi-obstacle flow; always false. */
    @Suppress("UNUSED_PARAMETER")
    fun isUnlockPending(context: Context): Boolean = false

    fun lock(context: Context) = UnlockManager.lock(context)

    /** Expose hashes for export. */
    fun getStoredHash(context: Context): String? =
        UnlockManager.getStoredHash1(context)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
