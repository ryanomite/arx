package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.SecureRandom

object AuthManager {

    private const val PREFS_NAME      = "arx_auth"
    private const val KEY_HASH        = "pw_hash"
    private const val KEY_SALT        = "pw_salt"
    private const val KEY_UNLOCK_UNTIL = "unlock_until"

    /** 5-minute unlock window. */
    const val UNLOCK_DURATION_MS = 5 * 60 * 1000L

    /**
     * Minimum total elapsed time (ms) to accept a password entry.
     * 4 000 ms for a 20-char password ≈ 200 ms/char — easy for human typing,
     * but impossible for an instant paste.
     */
    const val MIN_TYPING_MS = 4_000L

    fun hasPassword(context: Context): Boolean =
        prefs(context).contains(KEY_HASH)

    fun setPassword(context: Context, raw: String) {
        val salt = generateSalt()
        val hash = hash(raw, salt)
        prefs(context).edit {
            putString(KEY_SALT, salt)
            putString(KEY_HASH, hash)
        }
    }

    /** Returns true if [raw] matches the stored password. */
    fun checkPassword(context: Context, raw: String): Boolean {
        val salt   = prefs(context).getString(KEY_SALT, null) ?: return false
        val stored = prefs(context).getString(KEY_HASH, null) ?: return false
        return hash(raw, salt) == stored
    }

    /** Marks the app as unlocked for [UNLOCK_DURATION_MS] milliseconds. */
    fun unlock(context: Context) {
        prefs(context).edit {
            putLong(KEY_UNLOCK_UNTIL, System.currentTimeMillis() + UNLOCK_DURATION_MS)
        }
    }

    fun isUnlocked(context: Context): Boolean {
        val until = prefs(context).getLong(KEY_UNLOCK_UNTIL, 0L)
        return System.currentTimeMillis() < until
    }

    /** Milliseconds remaining in the current unlock window (0 if locked). */
    fun remainingMs(context: Context): Long {
        val until = prefs(context).getLong(KEY_UNLOCK_UNTIL, 0L)
        return maxOf(0L, until - System.currentTimeMillis())
    }

    fun lock(context: Context) {
        prefs(context).edit { remove(KEY_UNLOCK_UNTIL) }
    }

    // ── internals ──────────────────────────────────────────────────────────────

    private fun generateSalt(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun hash(raw: String, salt: String): String {
        val md    = MessageDigest.getInstance("SHA-256")
        val input = (salt + raw).toByteArray(Charsets.UTF_8)
        return md.digest(input).joinToString("") { "%02x".format(it) }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
