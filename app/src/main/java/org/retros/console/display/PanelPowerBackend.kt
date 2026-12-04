package org.retros.console.display

import android.os.Parcel
import java.io.IOException

/** Privileged capabilities are optional. The stock APK never calls hidden power APIs. */
interface PanelPowerBackend: AutoCloseable {fun exchange(externalDisplay: Int?): PanelPowerResult}

internal object DisplayBridgeProtocol {
    const val DESCRIPTOR="org.retros.display.v1"
    const val ON=1
    const val OFF=2
}

/** The shell-only provider authenticates the Binder; the helper authenticates our UID per call. */
class AdbPanelPowerBackend: PanelPowerBackend {
    private var lastFailure: String?=null
    @Synchronized override fun exchange(externalDisplay: Int?): PanelPowerResult {
        val bridge=DisplayBridgeConnection.binder ?: return PanelPowerResult(false)
        val data=Parcel.obtain()
        val reply=Parcel.obtain()
        return try {
            if(externalDisplay!=null && externalDisplay<=0)throw IOException("Invalid external display")
            data.writeInterfaceToken(DisplayBridgeProtocol.DESCRIPTOR)
            if(externalDisplay!=null)data.writeInt(externalDisplay)
            val code=if(externalDisplay==null)DisplayBridgeProtocol.ON else DisplayBridgeProtocol.OFF
            if(!bridge.transact(code,data,reply,0))throw IOException("Display helper rejected transaction")
            // Fixed replies contain an exception header and one acknowledgement.
            // Reject incomplete, oversized or extended responses before reporting power state.
            if(reply.dataSize() !in 8..1024)throw IOException("Invalid display helper response")
            reply.readException()
            if(reply.dataAvail()!=4)throw IOException("Invalid display helper acknowledgement")
            if(reply.readInt()!=1)throw IOException("Display helper did not acknowledge the requested state")
            lastFailure=null
            PanelPowerResult(true,externalDisplay!=null)
        }catch(e: Exception) {
            val failure="${e.javaClass.simpleName}: ${e.message}"
            if(failure!=lastFailure){android.util.Log.w("RetrOSDisplayBridge",failure);lastFailure=failure}
            PanelPowerResult(false)
        }finally {data.recycle();reply.recycle()}
    }
    // The process-wide rendezvous owns the death recipient. Each exchange owns its parcels.
    override fun close()=Unit
}
