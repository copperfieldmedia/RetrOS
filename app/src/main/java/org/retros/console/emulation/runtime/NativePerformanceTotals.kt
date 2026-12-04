package org.retros.console.emulation.runtime

/** Owner-thread measurements; pauses and loading are excluded from gameplay duration. */
internal class NativePerformanceTotals(private val now: () -> Long = System::nanoTime) {
    private var started: Long? = null
    private var elapsed = 0L
    private var minimum = Double.POSITIVE_INFINITY
    private var maximum = 0.0
    private var lastUnderruns = 0
    var frames = 0L; private set
    var underruns = 0L; private set
    fun active(value: Boolean) {
        if (value && started == null) started = now()
        if (!value) started?.let { elapsed += (now() - it).coerceAtLeast(0); started = null }
    }
    fun frame(count: Long=1) { require(count>=0);frames+=count }
    fun sample(fps: Double) { if (fps.isFinite() && fps in 0.0..1000.0) { minimum = minOf(minimum, fps); maximum = maxOf(maximum, fps) } }
    fun audio(count: Int) { underruns += (count - lastUnderruns).coerceAtLeast(0); lastUnderruns = count.coerceAtLeast(0) }
    fun audioReplaced() { lastUnderruns = 0 }
    fun report(host: Int, core: String, version: String, abi: String, model: String, status: NativeDiagnosticStatus): NativeDiagnosticReport {
        val duration = elapsed + (started?.let { (now() - it).coerceAtLeast(0) } ?: 0)
        val average = if (duration > 0) (frames * 1_000_000_000.0 / duration).coerceAtMost(1000.0) else 0.0
        return NativeDiagnosticReport(host, core, version, abi, model, duration / 1_000_000, frames,
            minOf(minimum, average), maxOf(maximum, average), average, underruns, status)
    }
}
