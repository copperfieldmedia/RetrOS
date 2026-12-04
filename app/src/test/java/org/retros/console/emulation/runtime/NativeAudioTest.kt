package org.retros.console.emulation.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class NativeAudioTest {
    @Test fun streamBuffersContainCompleteStereoFramesAtConsoleSampleRates() {
        assertEquals(11292, NativeAudio.bufferBytes(44100,64,4096))
        assertEquals(8604, NativeAudio.bufferBytes(33600,64,4096))
        assertEquals(4096, NativeAudio.bufferBytes(32000,32,4095))
        assertEquals(12288, NativeAudio.bufferBytes(48000,64,4096))
    }
}
