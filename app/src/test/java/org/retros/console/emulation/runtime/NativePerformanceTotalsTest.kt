package org.retros.console.emulation.runtime

import org.junit.Assert.*
import org.junit.Test

class NativePerformanceTotalsTest {
    @Test fun pausesAndReplacementTracksDoNotDistortMeasurements() {
        var clock=0L;val metrics=NativePerformanceTotals{clock}
        metrics.active(true);repeat(60){metrics.frame()};clock=1_000_000_000;metrics.sample(60.0);metrics.audio(2);metrics.active(false)
        clock=101_000_000_000;metrics.audio(2);metrics.audioReplaced();metrics.audio(3)
        metrics.active(true);repeat(60){metrics.frame()};clock=102_000_000_000;metrics.sample(60.0);metrics.active(false)
        val result=metrics.report(1,"sameboy","1.0.5","arm64-v8a","CPH2025",NativeDiagnosticStatus.COMPLETED)
        assertEquals(2000L,result.durationMs);assertEquals(120L,result.frames);assertEquals(60.0,result.fpsAverage,0.0);assertEquals(5L,result.audioUnderruns)
    }
    @Test fun emptyAndShortSessionsHaveFiniteOrderedStatistics() {
        var clock=0L;val metrics=NativePerformanceTotals{clock}
        val empty=metrics.report(1,"sameboy","1.0.5","arm64-v8a","CPH2025",NativeDiagnosticStatus.FAILED)
        assertEquals(0.0,empty.fpsMin,0.0);assertEquals(0.0,empty.fpsMax,0.0)
        metrics.active(true);metrics.active(true);metrics.frame();clock=20_000_000
        val short=metrics.report(1,"sameboy","1.0.5","arm64-v8a","CPH2025",NativeDiagnosticStatus.COMPLETED)
        assertEquals(50.0,short.fpsAverage,0.0);assertEquals(short.fpsAverage,short.fpsMin,0.0);assertEquals(short.fpsAverage,short.fpsMax,0.0)
    }
}
