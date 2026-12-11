package org.gachichio.pixelims

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.gachichio.pixelims.core.ApplyEvent
import org.gachichio.pixelims.core.SafetyNet
import org.gachichio.pixelims.privileged.ShizukuGate

/** One SIM's place in the build sheet's M4 state machine. */
enum class SimStatus { STOCK, APPLYING, ACTIVE, CHECKED, ROLLED_BACK, OWED, WAITING }

data class Sim(val info: SimInfo, val status: SimStatus)

enum class StepState { WAITING, RUNNING, PASSED, FAILED, SKIPPED }

/** The live check run the Applying screen draws. */
data class RunState(
    val subId: Int,
    val startedAt: Long,
    val write: StepState = StepState.RUNNING,
    val register: StepState = StepState.WAITING,
    val ussd: StepState = StepState.WAITING,
    val finished: SafetyNet.Verdict? = null,
    val note: String? = null
)

/** Why Apply cannot run right now (mock-up v4 "Blocked" card, F5-8). Null when nothing blocks. */
enum class Blocked { SHIZUKU_MISSING, SHIZUKU_STOPPED, SHIZUKU_PERMISSION, CERT_MISMATCH, PHONE_PERMISSION, CALL_PERMISSION, ROUTE_CLOSED, IN_CALL, CLEAR_OWED }

/**
 * Process-wide state, observed by Compose and updated by the UI, the Verify service and the jobs.
 * Writes are posted to the main thread, so Compose always reads a consistent snapshot.
 */
object Model {
    private val main = Handler(Looper.getMainLooper())

    var sims by mutableStateOf(emptyList<Sim>())
        private set
    var shizuku by mutableStateOf(ShizukuGate.Status.NOT_INSTALLED)
        private set
    var run by mutableStateOf<RunState?>(null)
        private set
    var events by mutableStateOf(emptyList<ApplyEvent>())
        private set
    var routeClosed by mutableStateOf(false)
        private set
    var inCall by mutableStateOf(false)
        private set

    fun onMain(block: () -> Unit) = if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block).let { }

    /** Re-reads SIMs, Shizuku and stored state. Cheap: no shell call. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        val owed = Store.owed()
        val running = run?.takeIf { it.finished == null }?.subId
        val undone = Store.pendingUndone()
        val list =
            Phone.sims(app).map { info ->
                val stored = Store.stored(info.subId)?.takeIf { info.matches(it) }
                val status =
                    when {
                        info.subId in owed -> SimStatus.OWED
                        info.subId == running -> SimStatus.APPLYING
                        undone?.subId == info.subId -> SimStatus.ROLLED_BACK
                        stored != null && Phone.overridesLive(app, stored) -> if (Store.isChecked(info.subId)) SimStatus.CHECKED else SimStatus.ACTIVE
                        stored != null -> SimStatus.WAITING
                        else -> SimStatus.STOCK
                    }
                Sim(info, status)
            }
        val gate = ShizukuGate.status(app)
        val call = Phone.inCall(app)
        val ev = Store.events()
        onMain {
            sims = list
            shizuku = gate
            inCall = call
            events = ev
        }
    }

    fun blocked(context: Context): Blocked? {
        val app = context.applicationContext
        return when {
            sims.any { it.status == SimStatus.OWED } -> Blocked.CLEAR_OWED
            !Phone.canReadPhone(app) -> Blocked.PHONE_PERMISSION
            shizuku == ShizukuGate.Status.NOT_INSTALLED -> Blocked.SHIZUKU_MISSING
            shizuku == ShizukuGate.Status.NOT_RUNNING -> Blocked.SHIZUKU_STOPPED
            shizuku == ShizukuGate.Status.NO_PERMISSION -> Blocked.SHIZUKU_PERMISSION
            shizuku == ShizukuGate.Status.CERT_MISMATCH -> Blocked.CERT_MISMATCH
            routeClosed -> Blocked.ROUTE_CLOSED
            inCall -> Blocked.IN_CALL
            else -> null
        }
    }

    fun startRun(subId: Int) = onMain { run = RunState(subId, SystemClock.elapsedRealtime()) }

    fun updateRun(change: (RunState) -> RunState) = onMain { run = run?.let(change) }

    fun clearRun() = onMain { run = null }

    fun markRouteClosed(closed: Boolean) = onMain { routeClosed = closed }
}
