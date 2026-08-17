package com.example.ui.screens.transfers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TransferItem
import com.example.data.model.TransferStatus
import com.example.ui.components.TransferCard
import com.example.ui.theme.PrimaryBlue

@Composable
fun TransfersScreen(
    liveTransfers: List<TransferItem>,
    onCancelTransfer: (transferId: String) -> Unit,
    onOpenFile: (TransferItem) -> Unit,
    onShareItem: (TransferItem) -> Unit,
    onNavigateToSend: (targetDeviceId: String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeTransfers = liveTransfers.filter {
        it.status == TransferStatus.TRANSFERRING ||
        it.status == TransferStatus.CONNECTING ||
        it.status == TransferStatus.VERIFYING
    }

    val completedTransfers = liveTransfers.filter {
        it.status == TransferStatus.COMPLETED ||
        it.status == TransferStatus.FAILED ||
        it.status == TransferStatus.CANCELLED
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp),
            contentPadding = PaddingValues(top = 16.dp, bottom = 100.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Live Transfers",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "Wi-Fi & Hotspot high-speed transmission queue",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Button(
                        onClick = { onNavigateToSend(null) },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue),
                        modifier = Modifier.testTag("send_another_file_header_btn")
                    ) {
                        Icon(imageVector = Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Send More", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            if (liveTransfers.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (androidx.compose.foundation.isSystemInDarkTheme()) com.example.ui.theme.SpatialDarkGlass else com.example.ui.theme.SpatialLightGlass
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Filled.SyncAlt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "No Active Transfers",
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Files or text sent and received will appear here with live speed and verification progress.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { onNavigateToSend(null) },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(imageVector = Icons.Filled.Send, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Send New File")
                            }
                        }
                    }
                }
            } else {
                if (activeTransfers.isNotEmpty()) {
                    item {
                        Text(
                            text = "In Progress (${activeTransfers.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = PrimaryBlue
                        )
                    }

                    items(activeTransfers, key = { it.transferId }) { item ->
                        TransferCard(
                            item = item,
                            onCancel = { onCancelTransfer(item.transferId) },
                            onOpen = { onOpenFile(item) },
                            onShare = { onShareItem(item) },
                            onDelete = {},
                            modifier = Modifier.testTag("transfer_item_${item.transferId}")
                        )
                    }
                }

                if (completedTransfers.isNotEmpty()) {
                    item {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Recently Finished (${completedTransfers.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    items(completedTransfers, key = { it.transferId }) { item ->
                        TransferCard(
                            item = item,
                            onCancel = { onCancelTransfer(item.transferId) },
                            onOpen = { onOpenFile(item) },
                            onShare = { onShareItem(item) },
                            onDelete = {},
                            onSendMore = { onNavigateToSend(item.targetDeviceId.ifEmpty { null }) },
                            modifier = Modifier.testTag("completed_item_${item.transferId}")
                        )
                    }
                }
            }
        }
    }
}
