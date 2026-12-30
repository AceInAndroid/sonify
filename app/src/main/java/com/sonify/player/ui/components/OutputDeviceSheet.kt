package com.sonify.player.ui.components

import android.hardware.usb.UsbDevice
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonify.player.R
import com.sonify.player.audio.ActiveOutputRoute
import com.sonify.player.audio.AudioQualityTier
import com.sonify.player.audio.AudioSourceQualityResolver
import com.sonify.player.audio.AudioSourceQualitySpec
import com.sonify.player.audio.LiveAudioSourceInfo
import com.sonify.player.data.AppSettings
import com.sonify.player.data.TrackEntity
import com.sonify.player.ui.components.BindDialogVolumeControl
import com.sonify.player.ui.theme.LocalHiFiColors
import com.sonify.player.ui.theme.sonifyBottomSheetWindowInsets
import com.sonify.player.usb.UsbConnectionState

/**
 * Spotify Connect 风格的音频输出设备与实时 HiFi 信号链路弹窗。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OutputDeviceSheet(
    currentTrack: TrackEntity?,
    liveAudioSource: LiveAudioSourceInfo? = null,
    settings: AppSettings,
    usbState: UsbConnectionState,
    activeRoute: ActiveOutputRoute,
    onSelectUsbDevice: (UsbDevice) -> Unit,
    onSwitchToSystem: () -> Unit,
    onSwitchToUsbExclusive: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalHiFiColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isUsbActive = activeRoute == ActiveOutputRoute.USB_EXCLUSIVE && usbState.isConnected
    val stats = usbState.stats
    val sourceSpec = remember(currentTrack, liveAudioSource) {
        currentTrack?.let { AudioSourceQualityResolver.resolve(it, liveAudioSource) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface1,
        contentColor = colors.textPrimary,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        contentWindowInsets = { sonifyBottomSheetWindowInsets() },
    ) {
        BindDialogVolumeControl()
        SonifySheetContainer {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Text(
                text = stringResource(R.string.player_output_sheet_title),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = stringResource(
                    if (isUsbActive) R.string.player_output_usb_locked else R.string.player_output_android_route
                ),
                fontSize = 12.sp,
                color = if (isUsbActive) colors.exclusiveGreen else colors.textSecondary,
            )

            Spacer(Modifier.height(16.dp))

            // 信号链路摘要卡
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surface2)
                    .border(1.dp, colors.hairline, RoundedCornerShape(14.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (sourceSpec != null) {
                    AudioSourceQualityBlock(spec = sourceSpec)
                } else {
                    SignalRow(
                        label = stringResource(R.string.player_output_source),
                        value = stringResource(R.string.player_output_idle),
                        valueColor = colors.textSecondary,
                    )
                }

                HorizontalDivider(thickness = 1.dp, color = colors.hairline)

                SignalRow(
                    label = stringResource(R.string.player_output_negotiated),
                    value = if (isUsbActive && stats.rate > 0) {
                        val rsTag = if (stats.resampled && stats.inputRate > 0) {
                            " · Sinc ${stats.inputRate}→${stats.rate}"
                        } else ""
                        "UAC${usbState.uacInfo?.uacVersion ?: 2} · ${stats.rate}Hz / ${stats.bits}bit (${stats.subslot}B)$rsTag"
                    } else if (usbState.isConnected && settings.usbExclusiveEnabled) {
                        stringResource(R.string.player_output_usb_ready, usbState.deviceDisplayName)
                    } else {
                        "Android AudioTrack"
                    },
                    valueColor = if (isUsbActive) colors.exclusiveGreen else colors.textSecondary,
                )
                if (isUsbActive) {
                    val fbStr = if (stats.fbRate > 0) {
                        val modeTag = stats.fbMode.takeIf { it.isNotBlank() && it != "none" && it != "wait" }
                        if (modeTag != null) "%.1f Hz (%s)".format(stats.fbRate, modeTag)
                        else "%.1f Hz".format(stats.fbRate)
                    } else {
                        stringResource(R.string.player_output_no_feedback)
                    }
                    SignalRow(
                        label = stringResource(R.string.player_output_clock_feedback),
                        value = stringResource(
                            R.string.player_output_clock_detail,
                            fbStr,
                            stats.bufferFillMs,
                            stats.underruns + stats.isoPacketErrors,
                            stats.ringUnderruns,
                        ),
                        valueColor = colors.textSecondary,
                    )
                }
            }

            Spacer(Modifier.height(18.dp))
            Text(
                text = stringResource(R.string.player_output_select),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.textSecondary,
            )
            Spacer(Modifier.height(10.dp))

            // USB DAC 列表
            usbState.devices.forEach { dev ->
                val isThisConnected = usbState.connectedDevice?.deviceName == dev.deviceName
                val isSelected = isThisConnected && settings.usbExclusiveEnabled
                DeviceOptionRow(
                    icon = Icons.Rounded.Usb,
                    title = dev.productName ?: dev.deviceName,
                    subtitle = if (isThisConnected) {
                        stringResource(
                            R.string.player_output_usb_sub,
                            usbState.uacInfo?.uacVersion ?: 2,
                            usbState.supportedRates.size,
                        )
                    } else {
                        stringResource(R.string.player_output_usb_vid_pid, dev.vendorId, dev.productId)
                    },
                    selected = isSelected,
                    highlightColor = colors.exclusiveGreen,
                    onClick = {
                        if (isThisConnected) onSwitchToUsbExclusive() else onSelectUsbDevice(dev)
                    },
                )
                Spacer(Modifier.height(8.dp))
            }

            // 本机扬声器 / 耳机回退选项
            DeviceOptionRow(
                icon = Icons.Rounded.Headphones,
                title = stringResource(R.string.player_output_local_title),
                subtitle = stringResource(R.string.player_output_local_sub),
                selected = !isUsbActive && (!settings.usbExclusiveEnabled || !usbState.isConnected),
                highlightColor = colors.accent,
                onClick = onSwitchToSystem,
            )
        }
        }
    }
}

@Composable
private fun AudioSourceQualityBlock(spec: AudioSourceQualitySpec) {
    val colors = LocalHiFiColors.current
    val unknown = stringResource(R.string.audio_spec_unknown)
    val compressionLabel = stringResource(spec.compressionType.labelRes)
    val codecAndCompression = "${spec.codecName} · $compressionLabel"
    val sampleRateValue = spec.formattedSampleRate().ifEmpty { unknown }
    val bitDepthValue = if (spec.isLossy) {
        stringResource(R.string.audio_bit_depth_lossy_na)
    } else {
        spec.formattedBitDepth().ifEmpty { unknown }
    }
    val bitrateValue = spec.formattedBitrate().ifEmpty { unknown }

    val tierColor = when (spec.qualityTier) {
        AudioQualityTier.HI_RES_LOSSLESS -> colors.accent
        AudioQualityTier.CD_LOSSLESS -> colors.exclusiveGreen
        AudioQualityTier.LOSSY, AudioQualityTier.UNKNOWN -> colors.textSecondary
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // 音频源标题行 + 音质等级徽章
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.player_output_source),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textMuted,
            )
            if (spec.qualityTier != AudioQualityTier.UNKNOWN) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(tierColor.copy(alpha = 0.14f))
                        .border(1.dp, tierColor.copy(alpha = 0.4f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = stringResource(spec.qualityTier.labelRes),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = tierColor,
                    )
                }
            }
        }

        // 2×2 音质详情工程卡
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AudioSpecTile(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.player_output_codec_compression),
                value = codecAndCompression,
                valueColor = colors.textPrimary,
                useMonospace = false,
            )
            AudioSpecTile(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.player_output_sample_rate),
                value = sampleRateValue,
                valueColor = if (spec.sampleRateHz > 48_000) colors.accent else colors.textPrimary,
                useMonospace = true,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AudioSpecTile(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.player_output_bit_depth),
                value = bitDepthValue,
                valueColor = when {
                    spec.isLossy -> colors.textSecondary
                    spec.bitDepth > 16 -> colors.accent
                    else -> colors.textPrimary
                },
                useMonospace = !spec.isLossy,
            )
            AudioSpecTile(
                modifier = Modifier.weight(1f),
                label = stringResource(R.string.player_output_bitrate),
                value = bitrateValue,
                valueColor = colors.textPrimary,
                useMonospace = true,
            )
        }
    }
}

@Composable
private fun AudioSpecTile(
    modifier: Modifier,
    label: String,
    value: String,
    valueColor: Color,
    useMonospace: Boolean,
) {
    val colors = LocalHiFiColors.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface1)
            .border(1.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            color = colors.textMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = valueColor,
            fontFamily = if (useMonospace) FontFamily.Monospace else FontFamily.Default,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SignalRow(label: String, value: String, valueColor: Color) {
    val colors = LocalHiFiColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(label, fontSize = 12.sp, color = colors.textMuted)
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            modifier = Modifier.weight(1f, fill = false),
            fontSize = 12.sp,
            color = valueColor,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DeviceOptionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    selected: Boolean,
    highlightColor: Color,
    onClick: () -> Unit,
) {
    val colors = LocalHiFiColors.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) highlightColor.copy(alpha = 0.12f) else colors.surface2,
        animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
        label = "dev_opt_bg",
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) highlightColor.copy(alpha = 0.55f) else colors.hairline,
        animationSpec = tween(200, easing = SonifyMotion.DecelEasing),
        label = "dev_opt_border",
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressScale(0.97f)
            .clip(RoundedCornerShape(12.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) highlightColor else colors.textSecondary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (selected) highlightColor else colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                fontSize = 11.sp,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (selected) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(highlightColor),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = stringResource(R.string.common_selected),
                    tint = Color.Black,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}
