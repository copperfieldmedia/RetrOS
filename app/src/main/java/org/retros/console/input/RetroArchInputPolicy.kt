package org.retros.console.input

import android.os.Build

/** Keep firmware workarounds narrow; users can choose either method on other devices. */
object RetroArchInputPolicy {
    val methods=listOf("auto","native","service")
    fun nativeExit(method: String,manufacturer: String=Build.MANUFACTURER,model: String=Build.MODEL,sdk: Int=Build.VERSION.SDK_INT): Boolean =
        method=="native" || (method=="auto" && manufacturer.equals("OPPO",true) && model.equals("CPH2025",true) && sdk==33)
    fun retroArch(pkg: String?)=pkg in setOf("com.retroarch","com.retroarch.aarch64","com.retroarch.ra32")
    fun filterKeys(active: Boolean,enabled: Boolean,pkg: String?,nativeExit: Boolean)=
        active && enabled && !(retroArch(pkg) && nativeExit)
}
