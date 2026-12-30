package com.dsh.steamguard

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun AccountEntryActions(
    onImportFile: () -> Unit,
    onPaste: () -> Unit,
    onAddLogin: ((Boolean) -> Unit)? = null,
    guardAccount: Account? = null,
    onAddGuard: (() -> Unit)? = null,
    onMigrateGuard: (() -> Unit)? = null
) {
    val haptic = rememberLightHaptic()
    val shape = RoundedCornerShape(14.dp)
    val padding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)
    val border = BorderStroke(1.dp, SgColors.Outline)
    val outlineColors = ButtonDefaults.outlinedButtonColors(contentColor = SgColors.TextPrimary)
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (onAddLogin != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { haptic(); onAddLogin(false) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = padding,
                    shape = shape
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("账号密码登录")
                }
                OutlinedButton(
                    onClick = { haptic(); onAddLogin(true) },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = padding,
                    border = border,
                    shape = shape
                ) {
                    Icon(Icons.Rounded.QrCode, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("二维码登录")
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = { haptic(); onImportFile() },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = padding,
                border = border,
                colors = outlineColors,
                shape = shape
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("导入 maFile")
            }
            OutlinedButton(
                onClick = { haptic(); onPaste() },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                contentPadding = padding,
                border = border,
                colors = outlineColors,
                shape = shape
            ) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("粘贴 JSON")
            }
        }
        if (guardAccount != null && !guardAccount.hasGuard) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { haptic(); onAddGuard?.invoke() },
                    enabled = onAddGuard != null,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = padding,
                    shape = shape
                ) {
                    Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加验证器")
                }
                Button(
                    onClick = { haptic(); onMigrateGuard?.invoke() },
                    enabled = onMigrateGuard != null,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    contentPadding = padding,
                    shape = shape
                ) {
                    Icon(Icons.Rounded.SwapHoriz, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("迁移验证器")
                }
            }
        }
    }
}
