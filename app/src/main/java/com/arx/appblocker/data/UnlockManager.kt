package com.arx.appblocker.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.security.MessageDigest
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime

object UnlockManager {

    private const val PREFS_NAME = "arx_unlock"
    private const val KEY_PW1_HASH = "pw1_hash"
    private const val KEY_PW2_HASH = "pw2_hash"
    private const val KEY_UNLOCKED = "unlocked"
    private const val KEY_WINDOWS = "schedule_windows"

    private const val NTP_SERVER = "pool.ntp.org"
    private const val NTP_PORT = 123
    private const val NTP_TIMEOUT_MS = 5_000
    private const val NTP_PORTION_INT = 0x100000000L

    const val MIN_PASSWORD_LENGTH = 20
    const val MIN_TYPING_MS = 4_000L

    val CENTRAL_ZONE: ZoneId = ZoneId.of("America/Chicago")

    private var pw1Cleared = false
    private var pw2Cleared = false

    // ── password management ────────────────────────────────────────────────

    fun hasBothPasswords(context: Context): Boolean =
        prefs(context).contains(KEY_PW1_HASH) && prefs(context).contains(KEY_PW2_HASH)

    /** The app is only lockable once both passwords AND a schedule window exist. */
    fun hasCompleteConfig(context: Context): Boolean =
        hasBothPasswords(context) && getScheduleWindows(context).isNotEmpty()

    fun hasPassword1(context: Context): Boolean =
        prefs(context).contains(KEY_PW1_HASH)

    fun hasPassword2(context: Context): Boolean =
        prefs(context).contains(KEY_PW2_HASH)

    fun setPassword1(context: Context, raw: String) {
        prefs(context).edit { putString(KEY_PW1_HASH, md5(raw)) }
    }

    fun setPassword2(context: Context, raw: String) {
        prefs(context).edit { putString(KEY_PW2_HASH, md5(raw)) }
    }

    fun clearPassword1(context: Context) {
        prefs(context).edit { remove(KEY_PW1_HASH) }
    }

    fun clearPassword2(context: Context) {
        prefs(context).edit { remove(KEY_PW2_HASH) }
    }

    fun getStoredHash1(context: Context): String? =
        prefs(context).getString(KEY_PW1_HASH, null)

    fun getStoredHash2(context: Context): String? =
        prefs(context).getString(KEY_PW2_HASH, null)

    fun setStoredHash1(context: Context, hash: String) {
        prefs(context).edit { putString(KEY_PW1_HASH, hash) }
    }

    fun setStoredHash2(context: Context, hash: String) {
        prefs(context).edit { putString(KEY_PW2_HASH, hash) }
    }

    fun checkPassword1(context: Context, raw: String): Boolean {
        val stored = prefs(context).getString(KEY_PW1_HASH, null) ?: return false
        return md5(raw) == stored
    }

    fun checkPassword2(context: Context, raw: String): Boolean {
        val stored = prefs(context).getString(KEY_PW2_HASH, null) ?: return false
        return md5(raw) == stored
    }

    // ── obstacle clearing (in-memory, resets on restart) ───────────────────

    fun clearObstacle1(context: Context, raw: String): Boolean {
        if (!checkPassword1(context, raw)) {
            resetObstacles()
            return false
        }
        pw1Cleared = true
        return true
    }

    fun clearObstacle2(context: Context, raw: String): Boolean {
        if (!checkPassword2(context, raw)) {
            resetObstacles()
            return false
        }
        pw2Cleared = true
        return true
    }

    private fun resetObstacles() {
        pw1Cleared = false
        pw2Cleared = false
    }

    fun isObstacle1Cleared(): Boolean = pw1Cleared
    fun isObstacle2Cleared(): Boolean = pw2Cleared

    // ── unlock / lock ──────────────────────────────────────────────────────

    fun attemptUnlock(context: Context): UnlockResult {
        if (!pw1Cleared || !pw2Cleared) {
            resetObstacles()
            return UnlockResult.ObstaclesNotCleared
        }

        val centralTime = fetchNtpCentralTime() ?: run {
            resetObstacles()
            return UnlockResult.NtpUnavailable
        }

        if (!isInScheduleWindow(context, centralTime)) {
            val windows = getScheduleWindows(context)
            val windowDesc = if (windows.isEmpty()) "no windows configured"
            else windows.joinToString(", ") { w ->
                val start = if (w.startHour == 12) "12pm" else
                    if (w.startHour == 0) "12am" else
                        if (w.startHour < 12) "${w.startHour}am" else "${w.startHour - 12}pm"
                val end = if (w.endHour == 12) "12pm" else
                    if (w.endHour == 0) "12am" else
                        if (w.endHour < 12) "${w.endHour}am" else "${w.endHour - 12}pm"
                "${w.day.name.lowercase().replaceFirstChar { it.uppercase() }} $start–$end"
            }
            resetObstacles()
            return UnlockResult.OutsideWindow(centralTime, windowDesc)
        }

        prefs(context).edit { putBoolean(KEY_UNLOCKED, true) }
        resetObstacles()
        return UnlockResult.Success
    }

    fun isUnlocked(context: Context): Boolean =
        !hasCompleteConfig(context) || prefs(context).getBoolean(KEY_UNLOCKED, false)

    fun lock(context: Context) {
        resetObstacles()
        prefs(context).edit { putBoolean(KEY_UNLOCKED, false) }
    }

    // ── schedule windows ───────────────────────────────────────────────────

    data class ScheduleWindow(val day: DayOfWeek, val startHour: Int, val endHour: Int)

    fun getScheduleWindows(context: Context): List<ScheduleWindow> {
        val raw = prefs(context).getString(KEY_WINDOWS, null) ?: return defaultWindows()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ScheduleWindow(
                    day = DayOfWeek.of(o.getInt("day")),
                    startHour = o.getInt("startHour"),
                    endHour = o.getInt("endHour")
                )
            }
        } catch (_: Exception) {
            defaultWindows()
        }
    }

    fun hasScheduleWindows(context: Context): Boolean =
        getScheduleWindows(context).isNotEmpty()

    fun addScheduleWindow(context: Context, day: DayOfWeek, startHour: Int, endHour: Int) {
        val windows = getScheduleWindows(context).toMutableList()
        windows.add(ScheduleWindow(day, startHour, endHour))
        saveWindows(context, windows)
    }

    fun removeScheduleWindow(context: Context, index: Int) {
        val windows = getScheduleWindows(context).toMutableList()
        if (index in windows.indices) {
            windows.removeAt(index)
            saveWindows(context, windows)
        }
    }

    private fun saveWindows(context: Context, windows: List<ScheduleWindow>) {
        val arr = JSONArray()
        windows.forEach { w ->
            arr.put(JSONObject().apply {
                put("day", w.day.value)
                put("startHour", w.startHour)
                put("endHour", w.endHour)
            })
        }
        prefs(context).edit { putString(KEY_WINDOWS, arr.toString()) }
    }

    private fun defaultWindows(): List<ScheduleWindow> = emptyList()

    private fun isInScheduleWindow(context: Context, now: ZonedDateTime): Boolean {
        val windows = getScheduleWindows(context)
        return windows.any { w ->
            now.dayOfWeek == w.day && now.hour >= w.startHour && now.hour < w.endHour
        }
    }

    // ── NTP ────────────────────────────────────────────────────────────────

    private fun fetchNtpCentralTime(): ZonedDateTime? {
        return try {
            val socket = DatagramSocket()
            socket.soTimeout = NTP_TIMEOUT_MS

            val address = InetAddress.getByName(NTP_SERVER)

            val buffer = ByteArray(48)
            buffer[0] = 0x1B.toByte()

            val request = DatagramPacket(buffer, buffer.size, address, NTP_PORT)
            socket.send(request)

            val responseBuffer = ByteArray(48)
            val response = DatagramPacket(responseBuffer, responseBuffer.size)
            socket.receive(response)
            socket.close()

            val seconds = ((responseBuffer[40].toInt() and 0xFF).toLong() shl 24) or
                    ((responseBuffer[41].toInt() and 0xFF).toLong() shl 16) or
                    ((responseBuffer[42].toInt() and 0xFF).toLong() shl 8) or
                    (responseBuffer[43].toInt() and 0xFF).toLong()

            val ntpEpochMs = (seconds - 2208988800L) * 1000L

            ZonedDateTime.ofInstant(java.time.Instant.ofEpochMilli(ntpEpochMs), CENTRAL_ZONE)
        } catch (_: Exception) {
            null
        }
    }

    // ── internals ──────────────────────────────────────────────────────────

    private fun md5(input: String): String {
        val md = MessageDigest.getInstance("MD5")
        return md.digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    sealed class UnlockResult {
        data object Success : UnlockResult()
        data object ObstaclesNotCleared : UnlockResult()
        data object NtpUnavailable : UnlockResult()
        data class OutsideWindow(val currentTime: ZonedDateTime, val windowDesc: String) : UnlockResult()
    }
}
