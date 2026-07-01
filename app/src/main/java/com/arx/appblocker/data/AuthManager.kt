package com.arx.appblocker.data

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest
import java.security.SecureRandom

object AuthManager {

    private const val PREFS_NAME      = "arx_auth"
    private const val KEY_HASH        = "pw_hash"
    private const val KEY_SALT        = "pw_salt"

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

    /** Starts the wait period before unlocking. */
    fun beginUnlockWait() {
        unlockWaitStartMs = System.currentTimeMillis()
        unlockActiveStartMs = null
    }

    fun isUnlocked(context: Context): Boolean {
        promoteOrExpireUnlockState()
        return unlockActiveStartMs != null
    }

    fun isUnlockPending(context: Context): Boolean {
        promoteOrExpireUnlockState()
        return unlockWaitStartMs != null
    }

    /** Milliseconds remaining until temporary unlock begins (0 when none pending). */
    fun remainingWaitMs(context: Context): Long {
        promoteOrExpireUnlockState()
        val start = unlockWaitStartMs ?: return 0L
        val elapsed = System.currentTimeMillis() - start
        return maxOf(0L, UNLOCK_WAIT_DURATION_MS - elapsed)
    }

    /** Milliseconds remaining until auto-relock (0 when currently locked or waiting). */
    fun remainingUnlockMs(context: Context): Long {
        promoteOrExpireUnlockState()
        val start = unlockActiveStartMs ?: return 0L
        val elapsed = System.currentTimeMillis() - start
        return maxOf(0L, UNLOCK_ACTIVE_DURATION_MS - elapsed)
    }

    fun lock(context: Context) {
        unlockWaitStartMs = null
        unlockActiveStartMs = null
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

    private fun promoteOrExpireUnlockState() {
        val now = System.currentTimeMillis()

        val waitStart = unlockWaitStartMs
        if (waitStart != null && now - waitStart >= UNLOCK_WAIT_DURATION_MS) {
            unlockWaitStartMs = null
            unlockActiveStartMs = now
        }

        val activeStart = unlockActiveStartMs
        if (activeStart != null && now - activeStart >= UNLOCK_ACTIVE_DURATION_MS) {
            unlockActiveStartMs = null
        }
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
}
