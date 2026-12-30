package com.sonify.player.ui.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sonify.player.R
import com.sonify.player.backup.RemoteBackupEntry
import com.sonify.player.backup.WebDavConfig
import com.sonify.player.backup.WebDavPreset
import com.sonify.player.backup.WebDavUiState
import com.sonify.player.ui.theme.LocalHiFiColors
import com.sonify.player.ui.theme.sonifyBottomSheetWindowInsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebDavBackupSheet(
    config: WebDavConfig,
    uiState: WebDavUiState,
    onTestConnection: (WebDavConfig, String?) -> Unit,
    onBackupNow: (WebDavConfig, String?, String?) -> Unit,
    onRefreshSnapshots: (WebDavConfig, String?) -> Unit,
    onRestoreSnapshot: (RemoteBackupEntry, String?) -> Unit,
    onDeleteSnapshot: (RemoteBackupEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalHiFiColors.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var serverUrl by remember(config.serverUrl) { mutableStateOf(config.serverUrl) }
    var username by remember(config.username) { mutableStateOf(config.username) }
    var passwordInput by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var remoteDir by remember(config.remoteDir) { mutableStateOf(config.remoteDir) }
    var allowSelfSigned by remember(config.allowSelfSignedTls) { mutableStateOf(config.allowSelfSignedTls) }
    var includePlaylists by remember(config.includePlaylistsAndFavorites) { mutableStateOf(config.includePlaylistsAndFavorites) }
    var includeSubsonic by remember(config.includeSubsonicServers) { mutableStateOf(config.includeSubsonicServers) }
    var autoDaily by remember(config.autoBackupWifiDaily) { mutableStateOf(config.autoBackupWifiDaily) }
    var backupPassphrase by remember { mutableStateOf("") }
    var showPassphrase by remember { mutableStateOf(false) }

    var pendingRestore by remember { mutableStateOf<RemoteBackupEntry?>(null) }
    var restorePassphrase by remember { mutableStateOf("") }
    var pendingDelete by remember { mutableStateOf<RemoteBackupEntry?>(null) }

    fun currentDraft(): WebDavConfig = config.copy(
        serverUrl = serverUrl.trim(),
        username = username.trim(),
        remoteDir = remoteDir.trim().ifBlank { "SonifyBackup" },
        allowSelfSignedTls = allowSelfSigned,
        includePlaylistsAndFavorites = includePlaylists,
        includeSubsonicServers = includeSubsonic,
        autoBackupWifiDaily = autoDaily,
    )

    fun passwordOverride(): String? =
        if (passwordInput.isNotEmpty()) passwordInput else null

    LaunchedEffect(config.isConfigured) {
        if (config.isConfigured) {
            onRefreshSnapshots(config, null)
        }
    }

    val textFieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = colors.accent,
        unfocusedBorderColor = colors.hairline,
        focusedLabelColor = colors.accent,
        unfocusedLabelColor = colors.textMuted,
        focusedTextColor = colors.textPrimary,
        unfocusedTextColor = colors.textPrimary,
        cursorColor = colors.accent,
        focusedContainerColor = colors.surface2,
        unfocusedContainerColor = colors.surface2,
    )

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
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 标题区
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudSync,
                    contentDescription = null,
                    tint = colors.exclusiveGreen,
                    modifier = Modifier.size(24.dp),
                )
                Column {
                    Text(
                        text = stringResource(R.string.webdav_sheet_title),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                    )
                    Text(
                        text = stringResource(R.string.webdav_sheet_subtitle),
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                    )
                }
            }

            // 快捷预设芯片
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WebDavPreset.entries.forEach { preset ->
                    val isMatched = serverUrl.startsWith(preset.defaultUrl.take(20), ignoreCase = true)
                    val presetBg by animateColorAsState(
                        targetValue = if (isMatched) colors.accent.copy(alpha = 0.16f) else colors.surface2,
                        animationSpec = tween(180, easing = SonifyMotion.DecelEasing),
                        label = "webdav_preset_bg",
                    )
                    val presetBorder by animateColorAsState(
                        targetValue = if (isMatched) colors.accent else colors.hairline,
                        animationSpec = tween(180, easing = SonifyMotion.DecelEasing),
                        label = "webdav_preset_border",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .pressScale(0.95f)
                            .clip(RoundedCornerShape(999.dp))
                            .background(presetBg)
                            .border(
                                1.dp,
                                presetBorder,
                                RoundedCornerShape(999.dp),
                            )
                            .clickable {
                                serverUrl = preset.defaultUrl
                                if (remoteDir.isBlank()) remoteDir = preset.defaultDir
                            }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = stringResource(preset.labelRes),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isMatched) colors.accent else colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // 服务器配置输入表单
            OutlinedTextField(
                value = serverUrl,
                onValueChange = { serverUrl = it },
                label = { Text(stringResource(R.string.webdav_url_label), fontSize = 12.sp) },
                placeholder = { Text("https://dav.jianguoyun.com/dav/", fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = textFieldColors,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringResource(R.string.webdav_username_label), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                    colors = textFieldColors,
                    shape = RoundedCornerShape(12.dp),
                )
                OutlinedTextField(
                    value = remoteDir,
                    onValueChange = { remoteDir = it },
                    label = { Text(stringResource(R.string.webdav_dir_label), fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(0.9f),
                    colors = textFieldColors,
                    shape = RoundedCornerShape(12.dp),
                )
            }

            OutlinedTextField(
                value = passwordInput,
                onValueChange = { passwordInput = it },
                label = { Text(stringResource(R.string.webdav_password_label), fontSize = 12.sp) },
                placeholder = {
                    Text(
                        text = stringResource(
                            if (config.encryptedPassword.isNotBlank()) R.string.webdav_password_saved_hint
                            else R.string.webdav_password_hint
                        ),
                        fontSize = 12.sp,
                    )
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = textFieldColors,
                shape = RoundedCornerShape(12.dp),
                visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showPassword = !showPassword }) {
                        Icon(
                            imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = colors.textMuted,
                        )
                    }
                },
            )

            // 选项开关卡
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface2)
                    .border(1.dp, colors.hairline, RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WebDavCompactToggle(
                    title = stringResource(R.string.webdav_opt_playlists_title),
                    subtitle = stringResource(R.string.webdav_opt_playlists_sub),
                    checked = includePlaylists,
                    onCheckedChange = { includePlaylists = it },
                )
                HorizontalDivider(thickness = 1.dp, color = colors.hairline)
                WebDavCompactToggle(
                    title = stringResource(R.string.webdav_opt_subsonic_title),
                    subtitle = stringResource(R.string.webdav_opt_subsonic_sub),
                    checked = includeSubsonic,
                    onCheckedChange = { includeSubsonic = it },
                )
                HorizontalDivider(thickness = 1.dp, color = colors.hairline)
                WebDavCompactToggle(
                    title = stringResource(R.string.webdav_opt_auto_daily_title),
                    subtitle = stringResource(R.string.webdav_opt_auto_daily_sub),
                    checked = autoDaily,
                    onCheckedChange = { autoDaily = it },
                )
                HorizontalDivider(thickness = 1.dp, color = colors.hairline)
                WebDavCompactToggle(
                    title = stringResource(R.string.webdav_opt_self_signed_title),
                    subtitle = stringResource(R.string.webdav_opt_self_signed_sub),
                    checked = allowSelfSigned,
                    onCheckedChange = { allowSelfSigned = it },
                )
            }

            // 可选端到端加密口令
            OutlinedTextField(
                value = backupPassphrase,
                onValueChange = { backupPassphrase = it },
                label = { Text(stringResource(R.string.webdav_passphrase_label), fontSize = 12.sp) },
                placeholder = { Text(stringResource(R.string.webdav_passphrase_hint), fontSize = 12.sp) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                colors = textFieldColors,
                shape = RoundedCornerShape(12.dp),
                visualTransformation = if (showPassphrase) VisualTransformation.None else PasswordVisualTransformation(),
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = if (backupPassphrase.isNotBlank()) colors.exclusiveGreen else colors.textMuted,
                        modifier = Modifier.size(18.dp),
                    )
                },
                trailingIcon = {
                    IconButton(onClick = { showPassphrase = !showPassphrase }) {
                        Icon(
                            imageVector = if (showPassphrase) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = null,
                            tint = colors.textMuted,
                        )
                    }
                },
            )

            // 状态反馈条
            uiState.statusMessage?.let { msg ->
                val bannerColor = if (uiState.isError) Color(0xFFEF5350) else colors.exclusiveGreen
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(bannerColor.copy(alpha = 0.14f))
                        .border(1.dp, bannerColor.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CloudDone,
                        contentDescription = null,
                        tint = bannerColor,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = msg,
                        fontSize = 12.sp,
                        color = bannerColor,
                        lineHeight = 16.sp,
                    )
                }
            }

            // 操作按钮行：测试连接 + 立即备份
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onTestConnection(currentDraft(), passwordOverride()) },
                    enabled = !uiState.isBusy && !uiState.isTesting,
                    modifier = Modifier.weight(0.9f),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.textPrimary),
                ) {
                    if (uiState.isTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = colors.accent,
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = stringResource(R.string.webdav_btn_test),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Button(
                    onClick = {
                        onBackupNow(
                            currentDraft(),
                            passwordOverride(),
                            backupPassphrase.trim().takeIf { it.isNotEmpty() },
                        )
                    },
                    enabled = !uiState.isBusy && !uiState.isTesting,
                    modifier = Modifier.weight(1.1f),
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.exclusiveGreen,
                        contentColor = Color.Black,
                    ),
                ) {
                    if (uiState.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = Color.Black,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.webdav_btn_backup_now),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Spacer(Modifier.height(4.dp))

            // 云端历史快照区
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.webdav_snapshots_title, uiState.snapshots.size),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textSecondary,
                )
                TextButton(
                    onClick = { onRefreshSnapshots(currentDraft(), passwordOverride()) },
                    enabled = !uiState.isLoadingList && !uiState.isBusy,
                ) {
                    if (uiState.isLoadingList) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = colors.accent,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.webdav_btn_refresh),
                        fontSize = 12.sp,
                        color = colors.accent,
                    )
                }
            }

            if (uiState.snapshots.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.surface2)
                        .border(1.dp, colors.hairline, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.webdav_snapshots_empty),
                        fontSize = 12.sp,
                        color = colors.textMuted,
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    uiState.snapshots.forEach { entry ->
                        SnapshotRow(
                            entry = entry,
                            enabled = !uiState.isBusy,
                            onRestoreClick = {
                                restorePassphrase = backupPassphrase
                                pendingRestore = entry
                            },
                            onDeleteClick = { pendingDelete = entry },
                        )
                    }
                }
            }
        }
        }
    }

    // 恢复二次确认对话框（加密快照附带口令输入框）
    pendingRestore?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            containerColor = colors.surface1,
            title = {
                BindDialogVolumeControl()
                Text(
                    text = stringResource(R.string.webdav_restore_confirm_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.webdav_restore_confirm_msg, target.fileName),
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                    )
                    if (target.isEncrypted) {
                        OutlinedTextField(
                            value = restorePassphrase,
                            onValueChange = { restorePassphrase = it },
                            label = { Text(stringResource(R.string.webdav_restore_passphrase_label), fontSize = 12.sp) },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            colors = textFieldColors,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosen = target
                        val pass = restorePassphrase.trim().takeIf { it.isNotEmpty() }
                        pendingRestore = null
                        onRestoreSnapshot(chosen, pass)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.exclusiveGreen,
                        contentColor = Color.Black,
                    ),
                ) {
                    Text(stringResource(R.string.webdav_btn_restore), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) {
                    Text(stringResource(R.string.common_cancel), color = colors.textSecondary)
                }
            },
        )
    }

    // 删除云端快照确认对话框
    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = colors.surface1,
            title = {
                BindDialogVolumeControl()
                Text(
                    text = stringResource(R.string.webdav_delete_confirm_title),
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.webdav_delete_confirm_msg, target.fileName),
                    fontSize = 13.sp,
                    color = colors.textSecondary,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val chosen = target
                        pendingDelete = null
                        onDeleteSnapshot(chosen)
                    },
                ) {
                    Text(stringResource(R.string.common_delete), color = Color(0xFFEF5350), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.common_cancel), color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun WebDavCompactToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = LocalHiFiColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
            Text(subtitle, fontSize = 11.sp, color = colors.textMuted, lineHeight = 14.sp)
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.Black,
                checkedTrackColor = colors.accent,
                uncheckedThumbColor = colors.textSecondary,
                uncheckedTrackColor = colors.surface1,
            ),
        )
    }
}

@Composable
private fun SnapshotRow(
    entry: RemoteBackupEntry,
    enabled: Boolean,
    onRestoreClick: () -> Unit,
    onDeleteClick: () -> Unit,
) {
    val colors = LocalHiFiColors.current
    val timeLabel = remember(entry.lastModifiedMs) {
        if (entry.lastModifiedMs > 0L) {
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(entry.lastModifiedMs))
        } else {
            "--"
        }
    }
    val sizeLabel = remember(entry.sizeBytes) {
        when {
            entry.sizeBytes >= 1024 * 1024 -> String.format(Locale.US, "%.1f MB", entry.sizeBytes / (1024.0 * 1024.0))
            entry.sizeBytes >= 1024 -> String.format(Locale.US, "%.1f KB", entry.sizeBytes / 1024.0)
            entry.sizeBytes > 0 -> "${entry.sizeBytes} B"
            else -> "--"
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surface2)
            .border(1.dp, colors.hairline, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (entry.isEncrypted) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = colors.accent,
                        modifier = Modifier.size(13.dp),
                    )
                }
                Text(
                    text = entry.deviceHint.ifBlank { entry.fileName },
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "$timeLabel · $sizeLabel",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.textMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        IconButton(onClick = onRestoreClick, enabled = enabled) {
            Icon(
                imageVector = Icons.Rounded.CloudDownload,
                contentDescription = stringResource(R.string.webdav_btn_restore),
                tint = colors.exclusiveGreen,
            )
        }
        IconButton(onClick = onDeleteClick, enabled = enabled) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = stringResource(R.string.common_delete),
                tint = colors.textMuted,
            )
        }
    }
}
