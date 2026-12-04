package org.retros.console.input

import android.app.Application
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.retros.console.ComposeActivityFixtureRule
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import org.robolectric.shadows.InputDeviceBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[35],application=Application::class,qualifiers="w1280dp-h720dp-land-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class ControllerPageScrollTest {
    @get:Rule(order=0) val fixture=ComposeActivityFixtureRule()
    @get:Rule(order=1) val compose=createAndroidComposeRule<ComponentActivity>()
    private fun device(alternate: Boolean=false,trigger: Boolean=false)=InputDeviceBuilder.newBuilder().setId(42).setName("Right-stick test")
        .setSources(InputDevice.SOURCE_JOYSTICK)
        .addMotionRange(if(alternate)MotionEvent.AXIS_RX else MotionEvent.AXIS_Z,InputDevice.SOURCE_JOYSTICK,-1f,1f,.1f,0f,0f)
        .addMotionRange(if(alternate)MotionEvent.AXIS_RY else MotionEvent.AXIS_RZ,InputDevice.SOURCE_JOYSTICK,if(trigger)0f else -1f,1f,.1f,0f,0f).build()
    private fun move(value: Float,device: InputDevice=device(),alternate: Boolean=false,horizontal:Float=0f,allowTabs:Boolean=false): Boolean {
        val properties=MotionEvent.PointerProperties().apply {id=0;toolType=MotionEvent.TOOL_TYPE_UNKNOWN}
        val coords=MotionEvent.PointerCoords().apply {setAxisValue(if(alternate)MotionEvent.AXIS_RY else MotionEvent.AXIS_RZ,value);setAxisValue(if(alternate)MotionEvent.AXIS_RX else MotionEvent.AXIS_Z,horizontal)}
        val event=MotionEvent.obtain(0,0,MotionEvent.ACTION_MOVE,1,arrayOf(properties),arrayOf(coords),0,0,1f,1f,42,0,InputDevice.SOURCE_JOYSTICK,0)
        return try{ControllerPageScroll.motion(event,device,if(allowTabs)ControllerBindings::stepTab else null)}finally{event.recycle()}
    }
    @Test fun horizontalStickChangesOneTabPerPressAndLetsDialogsOwnTheirInput(){
        val page=ControllerPageScroll.register(0)
        try{
            while(ControllerBindings.tabs.tryReceive().isSuccess){}
            move(0f,allowTabs=true)
            assertTrue(move(0f,horizontal=1f,allowTabs=true));assertEquals(1,ControllerBindings.tabs.tryReceive().getOrNull())
            assertTrue(move(0f,horizontal=1f,allowTabs=true));assertTrue(ControllerBindings.tabs.tryReceive().isFailure)
            move(0f,allowTabs=true);assertTrue(move(0f,horizontal=-1f,allowTabs=true));assertEquals(-1,ControllerBindings.tabs.tryReceive().getOrNull())
            move(0f,allowTabs=true);move(0f,horizontal=1f);assertTrue(ControllerBindings.tabs.tryReceive().isFailure)
        }finally{ControllerPageScroll.unregister(page)}
    }
    @Test fun remappedTabButtonsStepOnInitialPressAndConsumeReleaseAndRepeat() {
        val previous=ControllerBindings.config.value
        ControllerBindings.config.value=previous.copy(previous=100,next=99)
        val steps=mutableListOf<Int>()
        try {
            assertTrue(handleTabKey(KeyEvent(0,0,KeyEvent.ACTION_DOWN,99,0),steps::add))
            assertTrue(handleTabKey(KeyEvent(0,0,KeyEvent.ACTION_DOWN,99,2),steps::add))
            assertTrue(handleTabKey(KeyEvent(KeyEvent.ACTION_UP,99),steps::add))
            assertTrue(handleTabKey(KeyEvent(KeyEvent.ACTION_DOWN,100),steps::add))
            assertFalse(handleTabKey(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_RIGHT),steps::add))
            assertEquals(listOf(1,-1),steps)
        }finally{ControllerBindings.config.value=previous}
    }
    @Test fun bothStickConventionsRouteToTheModalAndReleaseStopsScrolling() {
        val page=ControllerPageScroll.register(0)
        var modal=0L
        try {
            assertTrue(move(.7f));assertEquals(page,ControllerPageScroll.drive.value.target)
            modal=ControllerPageScroll.register(100)
            assertTrue(move(-1f,device(true),true));assertEquals(modal,ControllerPageScroll.drive.value.target)
            assertTrue(ControllerPageScroll.drive.value.velocity<0)
            assertTrue(move(0f));assertEquals(0f,ControllerPageScroll.drive.value.velocity,0f)
            assertFalse(move(1f,device(trigger=true)))
            ControllerPageScroll.unregister(modal);modal=0
            assertTrue(move(1f));assertEquals(page,ControllerPageScroll.drive.value.target)
            ControllerPageScroll.reset();assertEquals(0f,ControllerPageScroll.drive.value.velocity,0f)
        }finally{ControllerPageScroll.unregister(page);if(modal!=0L)ControllerPageScroll.unregister(modal)}
    }
    @Test fun heldStickScrollsARealPageAndDoesNotKeepMovingAfterRelease() {
        val scroll=ScrollState(0)
        compose.setContent {ControllerScrollTarget(scroll);Column(Modifier.height(200.dp).verticalScroll(scroll)){Spacer(Modifier.height(2000.dp))}}
        compose.waitForIdle();compose.mainClock.autoAdvance=false
        compose.runOnIdle {assertTrue(move(1f))}
        compose.mainClock.advanceTimeBy(400);compose.waitForIdle()
        val moved=scroll.value;assertTrue("Held stick must scroll the page",moved>100)
        compose.runOnIdle {move(0f)}
        compose.mainClock.advanceTimeBy(300);compose.waitForIdle()
        assertEquals(moved,scroll.value)
        compose.runOnIdle {ControllerPageScroll.reset()}
    }
}
