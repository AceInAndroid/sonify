package com.sonify.player

import android.view.KeyEvent
import com.sonify.player.ui.components.DialogVolumeHostRegistry
import com.sonify.player.ui.components.VolumeKeyAction
import com.sonify.player.ui.components.VolumeKeyDispatchLogic
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GlobalVolumeControlTest {

    @After
    fun tearDown() {
        DialogVolumeHostRegistry.clearForTest()
    }

    @Test
    fun resolveAction_interceptsVolumeKeysWhenUsbExclusiveConnected() {
        assertEquals(
            VolumeKeyAction.STEP_UP,
            VolumeKeyDispatchLogic.resolveAction(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_DOWN,
                isUsbConnected = true,
                isUsbExclusiveEnabled = true,
            ),
        )
        assertEquals(
            VolumeKeyAction.STEP_DOWN,
            VolumeKeyDispatchLogic.resolveAction(
                keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
                action = KeyEvent.ACTION_DOWN,
                isUsbConnected = true,
                isUsbExclusiveEnabled = true,
            ),
        )
        assertEquals(
            VolumeKeyAction.TOGGLE_MUTE,
            VolumeKeyDispatchLogic.resolveAction(
                keyCode = KeyEvent.KEYCODE_VOLUME_MUTE,
                action = KeyEvent.ACTION_DOWN,
                isUsbConnected = true,
                isUsbExclusiveEnabled = true,
            ),
        )
        // ACTION_UP 必须继续消费，防止松手事件漏触发系统音量条
        assertEquals(
            VolumeKeyAction.CONSUME_NOOP,
            VolumeKeyDispatchLogic.resolveAction(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_UP,
                isUsbConnected = true,
                isUsbExclusiveEnabled = true,
            ),
        )
    }

    @Test
    fun resolveAction_passesThroughWhenUsbDisconnectedOrNonExclusiveOrOtherKey() {
        assertEquals(
            VolumeKeyAction.PASS_THROUGH,
            VolumeKeyDispatchLogic.resolveAction(
                keyCode = KeyEvent.KEYCODE_VOLUME_UP,
                action = KeyEvent.ACTION_DOWN,
                isUsbConnected = false,
                isUsbExclusiveEnabled = true,
            ),
        )
        assertEquals(
            VolumeKeyAction.PASS_THROUGH,
            VolumeKeyDispatchLogic.resolveAction(
                keyCode = KeyEvent.KEYCODE_VOLUME_DOWN,
                action = KeyEvent.ACTION_DOWN,
                isUsbConnected = true,
                isUsbExclusiveEnabled = false,
            ),
        )
        assertEquals(
            VolumeKeyAction.PASS_THROUGH,
            VolumeKeyDispatchLogic.resolveAction(
                keyCode = KeyEvent.KEYCODE_BACK,
                action = KeyEvent.ACTION_DOWN,
                isUsbConnected = true,
                isUsbExclusiveEnabled = true,
            ),
        )
    }

    @Test
    fun computeHudRemainingMs_preventsStaleFlashAndPreservesActiveWindow() {
        assertEquals(0L, VolumeKeyDispatchLogic.computeHudRemainingMs(hudTick = 0L, nowMs = 5000L))
        assertEquals(0L, VolumeKeyDispatchLogic.computeHudRemainingMs(hudTick = 1000L, nowMs = 3200L))
        assertEquals(0L, VolumeKeyDispatchLogic.computeHudRemainingMs(hudTick = 1000L, nowMs = 9000L))
        assertEquals(1500L, VolumeKeyDispatchLogic.computeHudRemainingMs(hudTick = 1000L, nowMs = 1700L))
        assertEquals(2200L, VolumeKeyDispatchLogic.computeHudRemainingMs(hudTick = 1000L, nowMs = 950L))
    }

    @Test
    fun dialogVolumeHostRegistry_tracksSingleAndNestedDialogStack() {
        assertFalse(DialogVolumeHostRegistry.hasActiveDialog)

        val sheetToken = DialogVolumeHostRegistry.register()
        assertTrue(DialogVolumeHostRegistry.hasActiveDialog)
        assertTrue(DialogVolumeHostRegistry.isTopDialog(sheetToken))

        val dialogToken = DialogVolumeHostRegistry.register()
        assertTrue(DialogVolumeHostRegistry.hasActiveDialog)
        assertFalse(DialogVolumeHostRegistry.isTopDialog(sheetToken))
        assertTrue(DialogVolumeHostRegistry.isTopDialog(dialogToken))

        DialogVolumeHostRegistry.unregister(dialogToken)
        assertTrue(DialogVolumeHostRegistry.hasActiveDialog)
        assertTrue(DialogVolumeHostRegistry.isTopDialog(sheetToken))

        DialogVolumeHostRegistry.unregister(sheetToken)
        assertFalse(DialogVolumeHostRegistry.hasActiveDialog)
    }
}
