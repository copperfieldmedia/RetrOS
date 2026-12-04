package org.retros.console.emulation.runtime

import android.app.Application
import android.os.Binder
import android.os.IBinder
import android.os.RemoteException
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.display.NativeDisplayLease
import org.retros.console.display.NativeDisplayObservation
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class)
class NativeObservationLinkTest {
    private val first="11111111-1111-1111-1111-111111111111"
    private val second="22222222-2222-2222-2222-222222222222"
    private class Lifetime: IBinder by Binder() {
        var alive=true
        var failLink=false
        var dieWhileLinking=false
        val recipients=mutableListOf<IBinder.DeathRecipient>()
        override fun isBinderAlive()=alive
        override fun linkToDeath(recipient: IBinder.DeathRecipient,flags: Int) {
            if(!alive || failLink)throw RemoteException("Fixture dead Binder")
            recipients+=recipient
            if(dieWhileLinking)alive=false
        }
        override fun unlinkToDeath(recipient: IBinder.DeathRecipient,flags: Int)=recipients.remove(recipient)
        fun die(){alive=false;recipients.toList().forEach {it.binderDied()}}
    }

    @Test fun deadOrUnlinkableBinderCannotReachVisibilityAdoptionAndInvalidatesCandidate() {
        for(lifetime in listOf(Lifetime().apply {alive=false},Lifetime().apply {failLink=true},Lifetime().apply {dieWhileLinking=true})) {
            val lease=NativeDisplayLease();lease.begin(first,0,1);lease.expire(10000)
            val invalidated=mutableListOf<Pair<String,Boolean>>()
            val link=NativeObservationLink({it()},{token,failed->invalidated+=token to failed;lease.end(token)})
            var called=false
            assertFalse(link.observe(first,lifetime){called=true;true})
            assertFalse(called);assertEquals(listOf(first to true),invalidated)
            assertTrue(lifetime.recipients.isEmpty())
            assertEquals(NativeDisplayObservation.REJECTED,lease.observe(first,1,3,true,22000,22000,1))
        }
    }

    @Test fun liveDeathLinkExistsBeforeColdLateAdoptionAndDeathRevokesTimedOutCandidate() {
        val lease=NativeDisplayLease();lease.begin(first,0,1);lease.expire(10000)
        val lifetime=Lifetime()
        val pending=ArrayDeque<()->Unit>()
        val link=NativeObservationLink({pending.addLast(it)},{token,_->lease.end(token)})
        assertTrue(link.observe(first,lifetime) {
            assertEquals(1,lifetime.recipients.size)
            lease.observe(first,1,3,true,22000,22000,1)==NativeDisplayObservation.RECOVERED
        })
        assertEquals(3,lease.currentDisplay())
        lease.expire(26000)
        lifetime.die()
        while(pending.isNotEmpty())pending.removeFirst().invoke()
        assertEquals(NativeDisplayObservation.REJECTED,lease.observe(first,1,3,true,30000,30000,2))
        assertTrue(lifetime.recipients.isEmpty())
    }

    @Test fun rejectedReplacementKeepsOldDeathMonitoringAndSupersededDeathCannotEndNewOwner() {
        val firstLifetime=Lifetime();val secondLifetime=Lifetime()
        val pending=ArrayDeque<()->Unit>()
        val ended=mutableListOf<Pair<String,Boolean>>()
        val link=NativeObservationLink({pending.addLast(it)},{token,failed->ended+=token to failed})
        assertTrue(link.observe(first,firstLifetime){true})
        assertFalse(link.observe(second,secondLifetime){false})
        assertEquals(1,firstLifetime.recipients.size);assertTrue(secondLifetime.recipients.isEmpty())
        // Queue old death before a valid replacement; its delayed callback must not revoke it.
        firstLifetime.die()
        assertTrue(link.observe(second,secondLifetime){true})
        while(pending.isNotEmpty())pending.removeFirst().invoke()
        assertTrue(ended.isEmpty());assertEquals(1,secondLifetime.recipients.size)
        secondLifetime.die()
        while(pending.isNotEmpty())pending.removeFirst().invoke()
        assertEquals(listOf(second to true),ended)
    }

    @Test fun explicitEndUnlinksLifetimeAndRevokesEvenAnAlreadyExpiredCandidate() {
        val lease=NativeDisplayLease();lease.begin(first,0,1)
        val lifetime=Lifetime()
        val ended=mutableListOf<Pair<String,Boolean>>()
        val link=NativeObservationLink({it()},{token,failed->ended+=token to failed;lease.end(token)})
        assertTrue(link.observe(first,lifetime){lease.report(first,3,true,1000,1000,1)})
        lease.expire(5000)
        link.end(first)
        assertTrue(lifetime.recipients.isEmpty())
        assertEquals(listOf(first to false),ended)
        assertEquals(NativeDisplayObservation.REJECTED,lease.observe(first,1,3,true,30000,30000,2))
    }
    @Test fun registeredIdentityOrdersEvenInvisiblePendingReportsBeforeAnyAdoption() {
        val identity=NativeLaunchSessions.Identity("sameboy","game",2)
        assertFalse(identity.claimObservation(-1))
        assertTrue(identity.claimObservation(10)) // An invisible pending report is still newer evidence.
        assertFalse(identity.claimObservation(9))
        assertFalse(identity.claimObservation(10))
        assertTrue(identity.claimObservation(11))
    }
    @Test fun focusCommitOwnershipRejectsDeadReplacedAndEndedLifetimes() {
        val pending=ArrayDeque<()->Unit>()
        val link=NativeObservationLink({pending.addLast(it)},{_,_->})
        val original=Lifetime();val replacement=Lifetime()
        assertTrue(link.observe(first,original){true})
        assertTrue(link.owns(first,original))
        assertFalse(link.owns(second,original))
        original.die()
        // Binder liveness revokes commit authority before the queued death callback runs.
        assertFalse(link.owns(first,original))
        assertTrue(link.observe(first,replacement){true})
        assertFalse(link.owns(first,original));assertTrue(link.owns(first,replacement))
        while(pending.isNotEmpty())pending.removeFirst().invoke()
        assertTrue(link.owns(first,replacement))
        link.end(first)
        assertFalse(link.owns(first,replacement))
    }
}
