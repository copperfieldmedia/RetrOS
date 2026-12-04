package org.retros.console.emulation.runtime

import android.app.ActivityOptions
import android.content.Intent
import android.hardware.display.DisplayManager
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.MainActivity
import org.retros.console.theme.ConsoleTheme
import org.retros.console.theme.ThemeSpec
import java.io.File

/** Uses a private cartridge and local server replies. Never reads credentials or submits an award online. */
@RunWith(AndroidJUnit4::class)
class AchievementEventDeviceTest {
    @get:Rule val compose=createEmptyComposeRule()

    @Test fun realCoreUnlockReachesTheGameCapsule() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val temp=File(context.cacheDir,"achievement-fixture-"+java.util.UUID.randomUUID()).apply {mkdirs()}
        val notices=AchievementNotices()
        val handle=NativeCore.create("libretros_sameboy.so",temp.path,temp.path)
        var submitted=false
        try {
            val cartridge=ByteArray(32768).apply {this[0x100]=0x18;this[0x101]=0xfe.toByte();this[0x147]=3;this[0x149]=2}
            NativeCore.load(handle,File(temp,"fixture.gb").path,cartridge)
            val ram=NativeCore.saveMemory(handle,0)
            ram.fill(0);NativeCore.loadMemory(handle,0,ram)
            assertTrue(NativeCore.achievementStart(handle,4,"a".repeat(32),"Fixture","local",false))
            fun pump() {
                while (true) {
                    val e=NativeCore.achievementPoll(handle) ?: return
                    if(e[0]=="http") {
                        val json=when(e[3].substringBefore('&')) {
                            "r=login2" -> """{"Success":true,"User":"Fixture","Token":"fixture","Score":0}"""
                            "r=achievementsets" -> """{"Success":true,"GameId":1,"ConsoleId":4,"Title":"Test circuit","ImageIconUrl":"fixture","Sets":[{"AchievementSetId":1,"GameId":1,"Title":"Test circuit","Type":"core","ImageIconUrl":"fixture","Achievements":[{"ID":3,"Title":"Photo finish 🏁","Description":"Win the race by half a second.","Flags":3,"Points":5,"MemAddr":"0xH00a000=1","Author":"Fixture","BadgeName":"00001","Created":1,"Modified":1}],"Leaderboards":[]}]}"""
                            "r=startsession" -> """{"Success":true,"Unlocks":[],"HardcoreUnlocks":[]}"""
                            "r=awardachievement" -> {submitted=e[3].contains("&h=0");"""{"Success":true,"AchievementID":3,"Score":0,"SoftcoreScore":5,"AchievementsRemaining":0}"""}
                            "r=ping" -> """{"Success":true}"""
                            else -> error("Unexpected fixture request")
                        }
                        NativeCore.achievementAnswer(handle,e[1].toInt(),200,json.toByteArray())
                    } else AchievementNotice.from(e)?.let(notices::offer)
                }
            }
            val pcm=ShortArray(32768)
            pump();repeat(3){NativeCore.frame(handle,pcm);pump()}
            val connected=AchievementNotice.Connected(1,"Test circuit",0,1)
            assertEquals(connected,notices.head.value)
            ram[0]=1;NativeCore.loadMemory(handle,0,ram)
            repeat(3){NativeCore.frame(handle,pcm);pump()}
            assertTrue("rcheevos requested the softcore award from the fixture",submitted)
            notices.dismiss(connected)
        } finally { NativeCore.close(handle);temp.deleteRecursively() }
        val unlock=notices.head.value as AchievementNotice.Unlock
        assertEquals("00001",unlock.badge)
        assertEquals("https://media.retroachievements.org/Badge/00001.png",unlock.imageUrl)
        val intent=Intent(context,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val display=context.getSystemService(DisplayManager::class.java).getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION).firstOrNull()
        val options=ActivityOptions.makeBasic().apply {if(display!=null)launchDisplayId=display.displayId}
        ActivityScenario.launch<MainActivity>(intent,options.toBundle()).use { scenario ->
            scenario.onActivity { activity -> activity.setContent {ConsoleTheme(ThemeSpec(reducedMotion=true)) {
                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.TopCenter){AchievementCapsule(notices)}
            }}}
            compose.onNodeWithText("Photo finish 🏁",useUnmergedTree=true).assertIsDisplayed()
            compose.onNodeWithText("Achievement unlocked · 5 pts",useUnmergedTree=true).assertIsDisplayed()
            compose.onNodeWithText("Win the race by half a second.",useUnmergedTree=true).assertIsDisplayed()
            compose.onAllNodes(hasClickAction()).assertCountEquals(0)
        }
    }
}
