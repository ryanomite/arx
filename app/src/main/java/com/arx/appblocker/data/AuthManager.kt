package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest

object AuthManager {

    private const val PREFS_NAME      = "arx_auth"
    private const val KEY_HASH        = "pw_hash"
    private const val KEY_SALT        = "pw_salt"
    private const val KEY_WAIT_START  = "unlock_wait_start"
    private const val KEY_ACTIVE_START = "unlock_active_start"

    /** Wait 20 minutes after password entry, then unlock for 10 minutes. */
    const val UNLOCK_WAIT_DURATION_MS = 20 * 60 * 1000L
    const val UNLOCK_ACTIVE_DURATION_MS = 10 * 60 * 1000L

    // In-memory only: survives while app process is alive, resets on app/phone restart.
    private var unlockWaitStartMs: Long? = null
    private var unlockActiveStartMs: Long? = null

    /**
     * Minimum total elapsed time (ms) to accept a password entry.
     * 4 000 ms for a 20-char password ≈ 200 ms/char — easy for human typing,
     * but impossible for an instant paste.
     */
    const val MIN_TYPING_MS = 4_000L

    /** Migrates from old salted SHA-256 format to unsalted MD5. */
    fun migrateIfNeeded(context: Context) {
        val p = prefs(context)
        if (p.contains(KEY_SALT)) {
            p.edit {
                remove(KEY_SALT)
                remove(KEY_HASH)
            }
        }
    }

    fun hasPassword(context: Context): Boolean =
        prefs(context).contains(KEY_HASH)

    fun setPassword(context: Context, raw: String) {
        prefs(context).edit { putString(KEY_HASH, md5(raw)) }
    }

    /** Returns true if [raw] matches the stored password. */
    fun checkPassword(context: Context, raw: String): Boolean {
        val stored = prefs(context).getString(KEY_HASH, null) ?: return false
        return md5(raw) == stored
    }

    /** Expose stored hash for export. */
    fun getStoredHash(context: Context): String? =
        prefs(context).getString(KEY_HASH, null)

    /** Overwrite stored hash from import (only call while unlocked). */
    fun setStoredHash(context: Context, hash: String) {
        prefs(context).edit { putString(KEY_HASH, hash) }
    }

    fun clearPassword(context: Context) {
        prefs(context).edit { remove(KEY_HASH) }
    }

    /** Starts the wait period before unlocking. */
    fun beginUnlockWait(context: Context) {
        val now = System.currentTimeMillis()
        unlockWaitStartMs = now
        unlockActiveStartMs = null
        prefs(context).edit {
            putLong(KEY_WAIT_START, now)
            remove(KEY_ACTIVE_START)
        }
    }

    fun isUnlocked(context: Context): Boolean {
        promoteOrExpireUnlockState(context)
        return unlockActiveStartMs != null
    }

    fun isUnlockPending(context: Context): Boolean {
        promoteOrExpireUnlockState(context)
        return unlockWaitStartMs != null
    }

    /** Milliseconds remaining until temporary unlock begins (0 when none pending). */
    fun remainingWaitMs(context: Context): Long {
        promoteOrExpireUnlockState(context)
        val start = unlockWaitStartMs ?: return 0L
        val elapsed = System.currentTimeMillis() - start
        return maxOf(0L, UNLOCK_WAIT_DURATION_MS - elapsed)
    }

    /** Milliseconds remaining until auto-relock (0 when currently locked or waiting). */
    fun remainingUnlockMs(context: Context): Long {
        promoteOrExpireUnlockState(context)
        val start = unlockActiveStartMs ?: return 0L
        val elapsed = System.currentTimeMillis() - start
        return maxOf(0L, UNLOCK_ACTIVE_DURATION_MS - elapsed)
    }

    @Suppress("UNUSED_PARAMETER")
    fun lock(context: Context) {
        unlockWaitStartMs = null
        unlockActiveStartMs = null
        prefs(context).edit {
            remove(KEY_WAIT_START)
            remove(KEY_ACTIVE_START)
        }
    }

    // ── internals ──────────────────────────────────────────────────────────────

    private fun md5(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun promoteOrExpireUnlockState(context: Context) {
        val now = System.currentTimeMillis()

        // Load from prefs if in-memory values are null (e.g. different process).
        if (unlockWaitStartMs == null && unlockActiveStartMs == null) {
            val p = prefs(context)
            val diskWait = p.getLong(KEY_WAIT_START, 0L)
            val diskActive = p.getLong(KEY_ACTIVE_START, 0L)
            if (diskWait > 0L) unlockWaitStartMs = diskWait
            else if (diskActive > 0L) unlockActiveStartMs = diskActive
        }

        val waitStart = unlockWaitStartMs
        if (waitStart != null && now - waitStart >= UNLOCK_WAIT_DURATION_MS) {
            unlockWaitStartMs = null
            unlockActiveStartMs = now
            prefs(context).edit {
                remove(KEY_WAIT_START)
                putLong(KEY_ACTIVE_START, now)
            }
        }

        val activeStart = unlockActiveStartMs
        if (activeStart != null && now - activeStart >= UNLOCK_ACTIVE_DURATION_MS) {
            unlockActiveStartMs = null
            prefs(context).edit { remove(KEY_ACTIVE_START) }
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
