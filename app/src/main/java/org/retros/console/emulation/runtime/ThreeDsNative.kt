package org.retros.console.emulation.runtime

internal object ThreeDsNative {
    init { System.loadLibrary("retros_jni") }
    external fun normalKey(x: ByteArray, y: ByteArray): ByteArray
    external fun markVerified(path: String): Boolean
}
