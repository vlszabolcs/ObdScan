package dev.obdscan.obd

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class Sample(val t: Long, val v: Double)

/**
 * Round-robin polls the selected PIDs while at least one consumer (a screen or the trip
 * recorder) holds it. Keeps a rolling window per PID for the charts.
 */
class LivePoller(private val session: ObdSession, private val scope: CoroutineScope) {

    val selected = MutableStateFlow(Pids.defaultSelection)
    val windowMs = 60_000L

    private val _series = MutableStateFlow<Map<Int, List<Sample>>>(emptyMap())
    val series: StateFlow<Map<Int, List<Sample>>> = _series.asStateFlow()

    /** Every new reading, for the trip recorder. */
    private val _samples = MutableSharedFlow<Pair<Int, Sample>>(extraBufferCapacity = 512)
    val samples: SharedFlow<Pair<Int, Sample>> = _samples.asSharedFlow()

    private val _rate = MutableStateFlow(0.0)
    /** Readings per second – nice to show, ELM clones are often the bottleneck. */
    val rate: StateFlow<Double> = _rate.asStateFlow()

    private var users = 0
    private var job: Job? = null

    @Synchronized fun acquire() {
        users++
        if (job == null) job = scope.launch { loop() }
    }

    @Synchronized fun release() {
        users = (users - 1).coerceAtLeast(0)
        if (users == 0) { job?.cancel(); job = null }
    }

    fun toggle(pidId: Int) {
        selected.value = if (pidId in selected.value) selected.value - pidId else selected.value + pidId
    }

    private suspend fun loop() {
        var count = 0
        var windowStart = System.currentTimeMillis()
        while (currentCoroutineContext().isActive) {
            if (!session.isConnected) { delay(500); continue }
            val pids = selected.value.mapNotNull { Pids.byId[it] }
                .filter { session.supports(it) }
            if (pids.isEmpty()) { delay(300); continue }

            for (pid in pids) {
                val v: Double? = try {
                    session.readPid(pid)
                } catch (c: CancellationException) {
                    throw c
                } catch (e: Exception) {
                    null // ObdSession already flipped state to Failed on a dropped link
                }
                if (v == null) continue
                val s = Sample(System.currentTimeMillis(), v)
                append(pid.id, s)
                _samples.tryEmit(pid.id to s)
                count++
            }
            val now = System.currentTimeMillis()
            if (now - windowStart >= 2_000) {
                _rate.value = count * 1000.0 / (now - windowStart)
                count = 0; windowStart = now
            }
        }
    }

    private fun append(id: Int, s: Sample) {
        val cutoff = s.t - windowMs
        val map = _series.value.toMutableMap()
        map[id] = (map[id].orEmpty().dropWhile { it.t < cutoff }) + s
        _series.value = map
    }

    fun clear() { _series.value = emptyMap() }
}
