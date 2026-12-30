package com.dsh.steamguard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AppTopBar(store: GuardStore, onOpenAccounts: () -> Unit) {
    val account = store.currentAccount
    val hasAccounts = store.accounts.isNotEmpty()
    val haptic = rememberLightHaptic()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SgColors.Background)
            .statusBarsPadding()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "STEAM GUARD",
                style = MaterialTheme.typography.labelLarge,
                color = SgColors.Primary,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(
                account?.accountName ?: "令牌验证器",
                style = MaterialTheme.typography.titleLarge,
                color = SgColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (hasAccounts) {
            Spacer(Modifier.width(12.dp))
            AccountAvatar(
                account = account,
                size = 50.dp,
                status = account?.let { accountUiStatus(store.accountStatusLabel(it)) },
                onClick = { haptic(); onOpenAccounts() }
            )
        }
    }
}

@Composable
fun AppBottomBar(selected: String, confirmationCount: Int = 0, onSelect: (String) -> Unit) {
    val haptic = rememberLightHaptic()
    val tabs = remember {
        listOf(
            BottomTab("inventory", "库存", Icons.Rounded.Inventory2),
            BottomTab("onsale", "在售", Icons.Rounded.Sell),
            BottomTab("confirmations", "确认", Icons.Rounded.CheckCircle),
            BottomTab("account", "账号", Icons.Rounded.Person)
        )
    }
    Surface(color = SgColors.Surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .height(56.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            tabs.forEach { tab ->
                val active = selected == tab.id
                val interaction = remember(tab.id) { MutableInteractionSource() }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(
                            interactionSource = interaction,
                            indication = null,
                            role = Role.Tab,
                            onClick = { haptic(); onSelect(tab.id) }
                        )
                        .padding(vertical = 4.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    BadgedBox(
                        badge = {
                            if (tab.id == "confirmations" && confirmationCount > 0) {
                                Badge(
                                    modifier = Modifier.offset(x = (-3).dp, y = 2.dp),
                                    containerColor = Color(0xFFD32F2F),
                                    contentColor = Color.White
                                ) {
                                    Text(if (confirmationCount > 99) "99+" else confirmationCount.toString())
                                }
                            }
                        }
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 34.dp, height = 24.dp)
                                .clip(RoundedCornerShape(50))
                                .background(
                                    if (active) SgColors.Primary.copy(alpha = 0.12f) else Color.Transparent
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = tab.label,
                                tint = if (active) SgColors.Primary else SgColors.TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) SgColors.Primary else SgColors.TextSecondary,
                        maxLines = 1,
                        lineHeight = 12.sp
                    )
                }
            }
        }
    }
}

private data class BottomTab(val id: String, val label: String, val icon: ImageVector)
