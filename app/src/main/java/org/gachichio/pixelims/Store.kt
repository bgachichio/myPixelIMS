package org.gachichio.pixelims

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import org.gachichio.pixelims.core.ApplyEvent
import org.gachichio.pixelims.core.Decisions
import org.gachichio.pixelims.core.Outcome
import org.gachichio.pixelims.core.ReapplyGuard
import org.gachichio.pixelims.core.StoredApply

/**
 * Everything the app keeps, all inside its own sandbox (build sheet M5): one record per SIM to
 * re-apply, the clear-owed markers, the last 50 outcomes, the re-apply guard and the settings.
 * No identifier, number or USSD reply is ever written. Backup is off (manifest).
 */
object Store {
    private lateinit var prefs: SharedPreferences
    private lateinit var dir: File

    fun init(context: Context) {
        prefs = context.getSharedPreferences("pims", Context.MODE_PRIVATE)
        dir = File(context.filesDir, "stored").apply { mkdirs() }
    }

    // ---- Stored sets ------------------------------------------------------------------------

    private fun file(subId: Int) = File(dir, "sim-$subId")

    fun stored(subId: Int): StoredApply? = file(subId).takeIf { it.exists() }?.let(::read)

    /** Only the finished records: a half-written `.tmp` left by a crash is never read as a second set. */
    fun allStored(): List<StoredApply> = dir.listFiles { f -> STORED_NAME.matches(f.name) }.orEmpty().mapNotNull(::read)

    /** A record that cannot be read is logged, never dropped in silence. */
    private fun read(f: File): StoredApply? = try {
        StoredApply.decode(f.readText()).also { if (it == null) Log.e(TAG, "unreadable record ${f.name}") }
    } catch (e: IOException) {
        Log.e(TAG, "could not read ${f.name}", e)
        null
    }

    /** False when the record could not be saved: the caller must not leave the change live. */
    fun saveStored(s: StoredApply): Boolean {
        // The same set again (a re-apply after a restart) keeps Brian's call and SMS check; a new one asks again.
        val same = stored(s.subId)?.let { it.request == s.request && it.matches(s.subId, s.carrierId, s.mccMnc) } == true
        val text = s.encode()
        // A record that would not read back (an empty MCC-MNC) would show as Stock while live: refuse it.
        if (StoredApply.decode(text) == null) {
            Log.e(TAG, "subId ${s.subId}: the record would not read back")
            return false
        }
        if (same) return writeAtomically(file(s.subId), text)
        // The old set's flags go before the new set lands, so a kill in between never hands them on;
        // a write that fails leaves the old set, so its flags come back.
        val checked = isChecked(s.subId)
        val verified = prefs.getBoolean(KEY_VERIFIED + s.subId, false)
        prefs.edit().remove(KEY_CHECKED + s.subId).remove(KEY_VERIFIED + s.subId).commit()
        if (writeAtomically(file(s.subId), text)) return true
        prefs.edit().putBoolean(KEY_CHECKED + s.subId, checked).putBoolean(KEY_VERIFIED + s.subId, verified).commit()
        return false
    }

    /**
     * Write beside, flush to disk, then rename over: a reader sees the old file or the new one,
     * never half of one, even after a power cut. A failed save is logged and returns false.
     */
    private fun writeAtomically(target: File, text: String): Boolean {
        val tmp = File(target.parentFile, target.name + ".tmp")
        return try {
            FileOutputStream(tmp).use {
                it.write(text.toByteArray())
                it.fd.sync()
            }
            if (!tmp.renameTo(target)) throw IOException("rename failed")
            true
        } catch (e: IOException) {
            tmp.delete()
            Log.e(TAG, "could not save ${target.name}", e)
            false
        }
    }

    /** Always deleted before a clear, so a rollback can never trigger its own re-apply (S4-7). */
    fun deleteStored(subId: Int) {
        file(subId).delete()
        prefs.edit().remove(KEY_CHECKED + subId).remove(KEY_REAPPLY_FAILS + subId).remove(KEY_VERIFIED + subId).apply()
    }

    // ---- Brian's own call and SMS check (Active -> Checked) ----------------------------------

    fun isChecked(subId: Int) = prefs.getBoolean(KEY_CHECKED + subId, false)

    fun setChecked(subId: Int) = prefs.edit().putBoolean(KEY_CHECKED + subId, true).apply()

    // ---- Verified: the stored set passed its checks at least once ----------------------------

    // A set saved before this flag existed counts as passed if Brian confirmed its call check.
    fun isVerified(subId: Int) = prefs.getBoolean(KEY_VERIFIED + subId, false) || isChecked(subId)

    fun setVerified(subId: Int) = prefs.edit().putBoolean(KEY_VERIFIED + subId, true).apply()

    // ---- Clear owed (F5-5): a clear that could not run yet; never feeds a re-apply -------------

    fun owed(): Set<Int> = prefs.getStringSet(KEY_OWED, emptySet()).orEmpty().mapNotNull { it.toIntOrNull() }.toSet()

    fun markOwed(subId: Int) = prefs.edit().putStringSet(KEY_OWED, (owed() + subId).map { it.toString() }.toSet()).commit()

    fun clearOwed(subId: Int) = prefs.edit().putStringSet(KEY_OWED, (owed() - subId).map { it.toString() }.toSet()).commit()

    /**
     * At process start, after the recoveries: a real restart cleared every in-memory override, so every
     * owed clear is paid, and the restarted clock makes the own-write mark meaningless.
     */
    fun settleRestart(context: Context) {
        val boot = bootCount(context)
        val last = prefs.getInt(KEY_BOOT, 0)
        if (boot <= 0 || boot == last) return
        val edit = prefs.edit().putInt(KEY_BOOT, boot)
        if (Decisions.restarted(last, boot)) edit.remove(KEY_OWED).remove(KEY_IN_FLIGHT).remove(KEY_OWN_WRITE)
        edit.commit()
    }

    // ---- In flight: a write whose verdict has not landed yet ---------------------------------

    /** Marked before the broker writes, cleared once the verdict is handled (committed, so it survives a kill). */
    fun markInFlight(subId: Int) = prefs.edit().putInt(KEY_IN_FLIGHT, subId).commit()

    fun clearInFlight() = prefs.edit().remove(KEY_IN_FLIGHT).commit()

    /**
     * At process start: a record that no longer reads (a cut preset after an update, a damaged file)
     * would show its SIM as Stock while its values may be live. Its SIM is owed a clear instead.
     */
    fun recoverUnreadable() {
        dir.listFiles { f -> STORED_NAME.matches(f.name) }.orEmpty().forEach { f ->
            if (read(f) != null) return@forEach
            val sub = f.name.removePrefix("sim-").toIntOrNull() ?: return@forEach
            Log.w(TAG, "subId $sub: unreadable record; its SIM is owed a clear")
            markOwed(sub)
            deleteStored(sub)
        }
    }

    /**
     * At process start: a run that never reached its verdict (the app died mid-check) left a write
     * nobody checked. It becomes an owed clear, so the next chance clears it and a stored set is
     * re-applied with its checks.
     */
    fun recoverInFlight() {
        val sub = prefs.getInt(KEY_IN_FLIGHT, -1)
        if (sub < 0) return
        Log.w(TAG, "subId $sub: a check never finished; its write is owed a clear")
        markOwed(sub)
        // A set that never passed is not re-applied after the clear: only a verified one comes back.
        if (!isVerified(sub)) deleteStored(sub)
        clearInFlight()
    }

    /** The helper's last problem in its own words, with the time, for Health's report. */
    var lastHelperProblem: String?
        get() = prefs.getString(KEY_HELPER_PROBLEM, null)
        set(v) {
            prefs.edit().putString(
                KEY_HELPER_PROBLEM,
                v?.let { "${java.text.DateFormat.getDateTimeInstance().format(java.util.Date())}: ${ApplyEvent.clean(it)}" }
            ).apply()
        }

    // ---- Own-write quiet window: ignore our own CARRIER_CONFIG_CHANGED for 30 s ---------------

    fun markOwnWrite() = prefs.edit().putLong(KEY_OWN_WRITE, SystemClock.elapsedRealtime()).apply()

    fun sinceOwnWriteMs(): Long {
        val since = SystemClock.elapsedRealtime() - prefs.getLong(KEY_OWN_WRITE, -1_000_000L)
        // The clock restarts at boot: a mark from an earlier boot reads negative and means long ago.
        return if (since < 0) Long.MAX_VALUE else since
    }

    // ---- Re-apply guard: 3 per boot ----------------------------------------------------------

    fun bootCount(context: Context): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)

    fun guard(subId: Int): ReapplyGuard.State? {
        val raw = prefs.getString(KEY_GUARD + subId, null)?.split(",") ?: return null
        if (raw.size != 3) return null
        return ReapplyGuard.State(raw[0].toIntOrNull() ?: return null, raw[1].toIntOrNull() ?: return null, raw[2].toLongOrNull() ?: return null)
    }

    fun saveGuard(subId: Int, s: ReapplyGuard.State) = prefs.edit().putString(KEY_GUARD + subId, "${s.bootCount},${s.attempts},${s.lastAttemptAt}").apply()

    // ---- Daily check failures ----------------------------------------------------------------

    fun dailyFailures(subId: Int) = prefs.getInt(KEY_DAILY + subId, 0)

    fun setDailyFailures(subId: Int, n: Int, atMs: Long = 0L) = prefs.edit().putInt(KEY_DAILY + subId, n).putLong(KEY_DAILY_AT + subId, atMs).apply()

    fun dailyFailedAt(subId: Int) = prefs.getLong(KEY_DAILY_AT + subId, 0L)

    /** Automatic re-applies of a kept set that failed in a row, across restarts (Decisions.keepStored). */
    fun reapplyFailures(subId: Int) = prefs.getInt(KEY_REAPPLY_FAILS + subId, 0)

    fun setReapplyFailures(subId: Int, n: Int) = prefs.edit().putInt(KEY_REAPPLY_FAILS + subId, n).apply()

    // ---- History: last 50 outcomes ------------------------------------------------------------

    fun events(): List<ApplyEvent> = File(dir.parentFile, "events").takeIf { it.exists() }?.readLines()?.mapNotNull(ApplyEvent::decode).orEmpty()

    @Synchronized
    fun addEvent(e: ApplyEvent) {
        writeAtomically(File(dir.parentFile, "events"), (events() + e).takeLast(ApplyEvent.KEEP).joinToString("\n") { it.encode() })
    }

    /** The last rollback Brian has not dismissed yet, for the Undone screen. */
    fun pendingUndone(): ApplyEvent? = Outcome.pendingRollback(events(), prefs.getLong(KEY_UNDONE_SEEN, 0))

    /** Dismisses that very rollback (by its time stamp), so a clock set back cannot keep it showing. */
    fun dismissUndone() {
        val shown = pendingUndone() ?: return
        prefs.edit().putLong(KEY_UNDONE_SEEN, shown.atMs).apply()
    }

    // ---- Settings ----------------------------------------------------------------------------

    var reapply: Boolean
        get() = prefs.getBoolean(KEY_REAPPLY, true)
        set(v) = prefs.edit().putBoolean(KEY_REAPPLY, v).apply()

    /** 0 system, 1 light, 2 dark. */
    var theme: Int
        get() = prefs.getInt(KEY_THEME, 0)
        set(v) = prefs.edit().putInt(KEY_THEME, v).apply()

    /** 0.9375, 1, 1.125, 1.25 (designer §12.2). */
    var fontScale: Float
        get() = prefs.getFloat(KEY_FONT, 1f)
        set(v) = prefs.edit().putFloat(KEY_FONT, v).apply()

    var setupDone: Boolean
        get() = prefs.getBoolean(KEY_SETUP, false)
        set(v) = prefs.edit().putBoolean(KEY_SETUP, v).apply()

    private const val TAG = "pims.Store"
    private val STORED_NAME = Regex("sim-\\d+")

    private const val KEY_CHECKED = "checked."
    private const val KEY_VERIFIED = "verified."
    private const val KEY_DAILY_AT = "daily_at."
    private const val KEY_OWED = "owed"
    private const val KEY_IN_FLIGHT = "in_flight"
    private const val KEY_HELPER_PROBLEM = "helper_problem"
    private const val KEY_OWN_WRITE = "own_write"
    private const val KEY_BOOT = "boot"
    private const val KEY_GUARD = "guard."
    private const val KEY_DAILY = "daily."
    private const val KEY_REAPPLY_FAILS = "reapply_fails."
    private const val KEY_UNDONE_SEEN = "undone_seen"
    private const val KEY_REAPPLY = "reapply"
    private const val KEY_THEME = "theme"
    private const val KEY_FONT = "font"
    private const val KEY_SETUP = "setup"
}
