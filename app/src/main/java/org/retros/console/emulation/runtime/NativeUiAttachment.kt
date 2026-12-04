package org.retros.console.emulation.runtime

/** A retained session can outlive an Activity; late callbacks must not represent its replacement. */
internal class NativeUiAttachment {
    private var generation=0L
    fun attach()=++generation
    fun owns(token: Long)=token==generation
}
