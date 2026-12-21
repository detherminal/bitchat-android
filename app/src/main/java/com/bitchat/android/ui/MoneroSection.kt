package com.bitchat.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitchat.android.R
import com.bitchat.android.ui.theme.BitchatFontFamily

@Composable
internal fun MoneroSection(
    viewModel: ChatViewModel,
    onHistoryClick: () -> Unit,
    onSettingsClick: () -> Unit,
    onShowRestoreWalletDialog: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        SheetIconSectionHeader(
            iconRes = R.drawable.ic_monero,
            title = stringResource(R.string.monero)
        )
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AboutHorizontalPadding)
                .padding(top = 10.dp),
            color = MaterialTheme.colorScheme.surface,
            shape = AboutCardShape
        ) {
            Column {
                MoneroActionRow(
                    icon = Icons.Default.Settings,
                    text = stringResource(R.string.wallet_settings),
                    onClick = onSettingsClick
                )
                SheetCardDivider()
                MoneroActionRow(
                    icon = Icons.Default.History,
                    text = stringResource(R.string.transaction_history),
                    onClick = onHistoryClick
                )
                if (viewModel.isWalletReady) {
                    SheetCardDivider()
                    WalletDetailsSection(
                        viewModel = viewModel,
                        onShowRestoreWalletDialog = onShowRestoreWalletDialog
                    )
                }
            }
        }
    }
}

@Composable
private fun MoneroActionRow(
    icon: ImageVector,
    text: String,
    onClick: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = SheetRowHorizontal, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = colorScheme.onSurfaceVariant
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = BitchatFontFamily,
            color = colorScheme.onSurface
        )
    }
}

@Composable
private fun WalletDetailsSection(
    viewModel: ChatViewModel,
    onShowRestoreWalletDialog: () -> Unit
) {
    val colorScheme = MaterialTheme.colorScheme
    var isExpanded by rememberSaveable { mutableStateOf(false) }
    var showSeed by rememberSaveable { mutableStateOf(false) }
    val rescanActive = viewModel.isRescanInProgress
    val rescanQueued = viewModel.isRescanQueued
    val walletAddress by viewModel.myWalletAddress.collectAsStateWithLifecycle()

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 56.dp)
                .padding(start = SheetRowHorizontal, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = stringResource(R.string.wallet_details),
                style = MaterialTheme.typography.bodyMedium,
                fontFamily = BitchatFontFamily,
                color = colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                enabled = !rescanActive,
                onClick = viewModel::rescanFromBirthdayBlock,
                modifier = Modifier.size(40.dp)
            ) {
                if (rescanActive) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp,
                        color = colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Scan wallet from Birthday Block",
                        modifier = Modifier.size(18.dp),
                        tint = colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(
                onClick = onShowRestoreWalletDialog,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SwapHoriz,
                    contentDescription = "Change wallet or restore",
                    modifier = Modifier.size(18.dp),
                    tint = colorScheme.onSurfaceVariant
                )
            }
            WalletDetailsToggleButton(
                isExpanded = isExpanded,
                onToggle = { isExpanded = !isExpanded },
                expandContentDescription = stringResource(R.string.expand_wallet_details),
                collapseContentDescription = stringResource(R.string.collapse_wallet_details)
            )
        }

        if (rescanActive) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (rescanQueued) Icons.Default.Schedule else Icons.Default.Sync,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (rescanQueued) {
                        "Wallet is syncing; scan will start automatically"
                    } else {
                        "Scanning wallet from Birthday Block…"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant
                )
            }
        }

        if (isExpanded) {
            Column(
                modifier = Modifier.padding(
                    start = SheetRowHorizontal + SheetRowLeadingSlot + SheetRowLeadingGutter,
                    end = SheetRowHorizontal,
                    bottom = 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                WalletDetailValue(label = "Address", value = walletAddress.orEmpty())
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Seed phrase",
                            style = MaterialTheme.typography.labelSmall,
                            color = colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = {
                                if (!showSeed) viewModel.fetchSeed()
                                showSeed = !showSeed
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = if (showSeed) {
                                    Icons.Default.VisibilityOff
                                } else {
                                    Icons.Default.Visibility
                                },
                                contentDescription = "Toggle seed phrase visibility",
                                modifier = Modifier.size(18.dp),
                                tint = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        text = if (showSeed) {
                            viewModel.walletSeed
                        } else {
                            "••••••••••••••••••••••••••••••••"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurface
                    )
                }
                WalletDetailValue(
                    label = "Sync height / network",
                    value = "${viewModel.walletHeight} / ${viewModel.daemonHeight}"
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Balance",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Total: ${viewModel.totalBalance} XMR",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurface
                    )
                    Text(
                        text = "Unlocked: ${viewModel.currentBalance} XMR",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
internal fun WalletDetailsToggleButton(
    isExpanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    expandContentDescription: String = "Expand wallet details",
    collapseContentDescription: String = "Collapse wallet details"
) {
    IconButton(
        onClick = onToggle,
        modifier = modifier.size(48.dp)
    ) {
        Icon(
            imageVector = if (isExpanded) {
                Icons.Default.KeyboardArrowUp
            } else {
                Icons.Default.KeyboardArrowDown
            },
            contentDescription = if (isExpanded) {
                collapseContentDescription
            } else {
                expandContentDescription
            },
            modifier = Modifier.size(22.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun WalletDetailValue(label: String, value: String) {
    val colorScheme = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = colorScheme.onSurface
        )
    }
}
