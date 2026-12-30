package com.sonify.player.ui.components

import android.view.KeyEvent
import android.view.View
import android.view.Window
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.sonify.player.HiFiApp
import com.sonify.player.i18n.findActivity
import com.sonify.player.ui.theme.LocalSystemBarsSpec
import com.sonify.player.ui.theme.SystemBarsController
import com.sonify.player.ui.theme.SystemBarsSpec
import com.sonify.player.usb.VolumeHudState
import kotlinx.coroutines.delay
import java.util.concurrent.atomic.AtomicLong

enum class VolumeKeyAction {
    STEP_UP,
    STEP_DOWN,
    TOGGLE_MUTE,
    CONSUME_NOOP,
    PASS_THROUGH,
}

/**
 * 纯 Kotlin 音量按键分发与 HUD 剩余显示时长计算（无 Android 运行时依赖，100% JVM 单元测试覆盖）。
 */
object VolumeKeyDispatchLogic {
    const val DEFAULT_HUD_DURATION_MS = 2200L

    fun isVolumeKey(keyCode: Int): Boolean =
        keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
            keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
            keyCode == KeyEvent.KEYCODE_VOLUME_MUTE

    fun resolveAction(
        keyCode: Int,
        action: Int,
        isUsbConnected: Boolean,
        isUsbExclusiveEnabled: Boolean,
    ): VolumeKeyAction {
        if (!isVolumeKey(keyCode) || !isUsbConnected || !isUsbExclusiveEnabled) {
            return VolumeKeyAction.PASS_THROUGH
        }
        if (action != KeyEvent.ACTION_DOWN) {
            return VolumeKeyAction.CONSUME_NOOP
        }
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> VolumeKeyAction.STEP_UP
            KeyEvent.KEYCODE_VOLUME_DOWN -> VolumeKeyAction.STEP_DOWN
            KeyEvent.KEYCODE_VOLUME_MUTE -> VolumeKeyAction.TOGGLE_MUTE
            else -> VolumeKeyAction.PASS_THROUGH
        }
    }

    fun computeHudRemainingMs(
        hudTick: Long,
        nowMs: Long,
        durationMs: Long = DEFAULT_HUD_DURATION_MS,
    ): Long {
        if (hudTick <= 0L) return 0L
        val elapsed = (nowMs - hudTick).coerceAtLeast(0L)
        return if (elapsed >= durationMs) 0L else (durationMs - elapsed)
    }
}

/**
 * 全局应用内物理音量按键统一处理器：
 * 只要 USB DAC 已连接且启用了 USB 独占模式，无论用户当前在哪个页面、弹窗或底部抽屉，
 * 物理音量 + / - / 静音键均由 UsbVolumeController 接管并弹出护耳 HUD，绝不漏给系统音量条。
 */
object AppVolumeKeyHandler {
    fun handleKeyEvent(app: HiFiApp, event: KeyEvent): Boolean {
        val action = VolumeKeyDispatchLogic.resolveAction(
            keyCode = event.keyCode,
            action = event.action,
            isUsbConnected = app.usbManager.isConnected,
            isUsbExclusiveEnabled = app.prefs.current.usbExclusiveEnabled,
        )
        when (action) {
            VolumeKeyAction.STEP_UP -> app.volumeController.stepUp(showHud = true)
            VolumeKeyAction.STEP_DOWN -> app.volumeController.stepDown(showHud = true)
            VolumeKeyAction.TOGGLE_MUTE -> {
                val currentlyUnmuted = app.volumeController.state.value.volumePercent > 0
                app.volumeController.setMuted(currentlyUnmuted, showHud = true)
            }
            VolumeKeyAction.CONSUME_NOOP -> Unit
            VolumeKeyAction.PASS_THROUGH -> return false
        }
        return true
    }
}

/**
 * 追踪当前前台可见的 Dialog/ModalBottomSheet 宿主栈：
 * - 当有任意子窗口存在时，主窗口底层的 VolumeHudOverlay 静默，避免与子窗口 Popup 重叠或被遮挡；
 * - 仅栈顶子窗口渲染 VolumeHudPopup，保证多层弹窗叠加时 HUD 始终唯一且置顶可见。
 */
object DialogVolumeHostRegistry {
    private val tokens = mutableStateListOf<Long>()
    private val nextToken = AtomicLong(1L)

    val hasActiveDialog: Boolean
        get() = tokens.isNotEmpty()

    fun isTopDialog(token: Long): Boolean = tokens.lastOrNull() == token

    fun register(): Long {
        val token = nextToken.getAndIncrement()
        tokens.add(token)
        return token
    }

    fun unregister(token: Long) {
        tokens.remove(token)
    }

    internal fun clearForTest() {
        tokens.clear()
        nextToken.set(1L)
    }
}

private class VolumeInterceptingWindowCallback(
    private val delegate: Window.Callback,
    private val onKeyEvent: (KeyEvent) -> Boolean,
    private val onWindowFocus: (Boolean) -> Unit = {},
) : Window.Callback by delegate {
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (onKeyEvent(event)) return true
        return delegate.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        delegate.onWindowFocusChanged(hasFocus)
        onWindowFocus(hasFocus)
    }
}

private fun View.findDialogWindow(): Window? =
    generateSequence(parent) { it.parent }
        .filterIsInstance<DialogWindowProvider>()
        .firstOrNull()
        ?.window

/**
 * 绑定至所有 AlertDialog / ModalBottomSheet 子窗口内容：
 * 1. 包装子窗口的 Window.Callback 拦截物理音量键，阻止独立 Dialog 窗口漏触发系统音量条；
 * 2. 若当前为栈顶弹窗，通过 Popup 在最顶层绘制护耳音量 HUD，不被遮罩或弹窗内容挡住。
 */
@Composable
fun BindDialogVolumeControl() {
    val context = LocalContext.current
    val app = remember(context) { HiFiApp.from(context) }
    val view = LocalView.current
    val barsSpec = LocalSystemBarsSpec.current
    val dialogBarsSpec = remember(barsSpec) { barsSpec.copy(keepScreenOn = false) }

    LaunchedEffect(view, dialogBarsSpec) {
        view.findDialogWindow()?.let { dialogWin ->
            SystemBarsController.enableEdgeToEdge(dialogWin)
            SystemBarsController.apply(dialogWin, dialogBarsSpec)
        }
    }

    DisposableEffect(view, dialogBarsSpec) {
        val window = view.findDialogWindow()
        val original = window?.callback
        val wrapper = if (window != null && original != null) {
            if (original is VolumeInterceptingWindowCallback) {
                original
            } else {
                VolumeInterceptingWindowCallback(
                    delegate = original,
                    onKeyEvent = { event -> AppVolumeKeyHandler.handleKeyEvent(app, event) },
                    onWindowFocus = { hasFocus ->
                        if (hasFocus) {
                            SystemBarsController.apply(window, dialogBarsSpec)
                        }
                    },
                ).also { window.callback = it }
            }
        } else {
            null
        }
        if (window != null) {
            SystemBarsController.enableEdgeToEdge(window)
            SystemBarsController.apply(window, dialogBarsSpec)
        }
        onDispose {
            if (window != null && wrapper != null && window.callback === wrapper) {
                window.callback = original
            }
            context.findActivity()?.window?.let { hostWindow ->
                SystemBarsController.apply(hostWindow, barsSpec)
            }
        }
    }

    val token = remember { DialogVolumeHostRegistry.register() }
    DisposableEffect(token) {
        onDispose { DialogVolumeHostRegistry.unregister(token) }
    }

    val volumeState by app.volumeController.state.collectAsState()
    if (DialogVolumeHostRegistry.isTopDialog(token)) {
        VolumeHudPopup(volumeState = volumeState)
    }
}

@Composable
fun VolumeHudPopup(volumeState: VolumeHudState) {
    var visible by remember { mutableStateOf(false) }

    LaunchedEffect(volumeState.hudTick) {
        val remaining = VolumeKeyDispatchLogic.computeHudRemainingMs(
            hudTick = volumeState.hudTick,
            nowMs = System.currentTimeMillis(),
        )
        if (remaining > 0L) {
            visible = true
            delay(remaining)
            visible = false
        } else {
            visible = false
        }
    }

    if (!visible) return

    val density = LocalDensity.current
    val topInsetPx = maxOf(
        WindowInsets.statusBars.getTop(density),
        WindowInsets.displayCutout.getTop(density),
    )
    val screenWidthDp = LocalConfiguration.current.screenWidthDp
    val positionProvider = remember(topInsetPx) {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val x = ((windowSize.width - popupContentSize.width) / 2).coerceAtLeast(0)
                return IntOffset(x, topInsetPx)
            }
        }
    }

    Popup(
        popupPositionProvider = positionProvider,
        properties = PopupProperties(
            focusable = false,
            clippingEnabled = false,
        ),
    ) {
        AnimatedVisibility(
            visible = visible,
            enter = slideInVertically(initialOffsetY = { -it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { -it }) + fadeOut(),
        ) {
            Box(modifier = Modifier.width(screenWidthDp.dp)) {
                VolumeHudCard(volumeState = volumeState)
            }
        }
    }
}
