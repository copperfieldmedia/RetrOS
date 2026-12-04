package org.retros.console.emulation.runtime

import android.os.Bundle
import android.os.Parcel
import android.os.ResultReceiver
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=android.app.Application::class)
class NativeResultReceiverTest {
    @Test fun frameworkClassLoaderCanUnparcelDisplayReplyWithoutAnApplicationClass() {
        val receiver=NativeResultReceiver.portable {_,_->}
        assertEquals(ResultReceiver::class.java,receiver.javaClass)
        val parcel=Parcel.obtain()
        try {
            parcel.writeBundle(Bundle().apply {putParcelable("result",receiver)})
            parcel.setDataPosition(0)
            @Suppress("DEPRECATION") val restored=parcel.readBundle(ResultReceiver::class.java.classLoader)!!.getParcelable<ResultReceiver>("result")!!
            assertEquals(ResultReceiver::class.java,restored.javaClass)
            // Robolectric's ShadowResultReceiver skips Binder dispatch. Delivery is checked on Android.
        }finally {parcel.recycle()}
    }
}
