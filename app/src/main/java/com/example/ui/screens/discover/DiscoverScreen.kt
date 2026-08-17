package com.example.ui.screens.discover

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Input
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Device
import com.example.data.model.IncomingPairRequest
import com.example.data.model.IncomingTransferOffer
import com.example.data.model.NetworkInfo
import com.example.ui.components.DeviceListItem
import com.example.ui.components.DirectIpDialog
import com.example.ui.components.NetworkStatusBar
import com.example.ui.components.PairRequestDialog
import com.example.ui.components.QrCodeDialog
import com.example.ui.components.RadarView
import com.example.ui.components.TransferOfferDialog
import com.example.ui.theme.PrimaryBlue

@Composable
fun DiscoverScreen(
    networkInfo: NetworkInfo,
    myDeviceName: String,
    myDeviceId: String,
    devices: List<Device>,
    selectedDevice: Device?,
    isSubnetScanning: Boolean,
    subnetProgress: Pair<Int, Int>,
    incomingPairRequest: IncomingPairRequest?,
    incomingTransferOffer: IncomingTransferOffer?,
    onSelectDevice: (Device) -> Unit,
    onPairDevice: (Device) -> Unit,
    onDirectIpConnect: (String) -> Unit,
    onScanSubnet: () -> Unit,
    onRespondPair: (requestId: String, accept: Boolean, trust: Boolean) -> Unit,
    onRespondTransfer: (offerId: String, accept: Boolean) -> Unit,
    onOpenHotspotGuide: () -> Unit,
    onNavigateToSend: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showDirectIpDialog by remember { mutableStateOf(false) }
    var showQrDialog by remember { mutableStateOf(false) }

    if (showDirectIpDialog) {
        DirectIpDialog(
            onDismiss = { showDirectIpDialog = false },
            onConnect = { ip ->
                showDirectIpDialog = false
                onDirectIpConnect(ip)
            }
        )
    }

    if (showQrDialog) {
        QrCodeDialog(
            deviceName = myDeviceName,
            deviceIp = networkInfo.localIp,
            deviceId = myDeviceId,
            onDismiss = { showQrDialog = false }
        )
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Top Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "LocalShare",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Fast Offline Wi-Fi & Hotspot Sharing",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row {
                    IconButton(
                        onClick = onOpenHotspotGuide,
                        modifier = Modifier.testTag("hotspot_guide_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.HelpOutline,
                            contentDescription = "Hotspot Guide",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Network Status Bar
        item {
            NetworkStatusBar(
                networkInfo = networkInfo,
                onManualConnectClick = { showDirectIpDialog = true },
                onQrClick = { showQrDialog = true }
            )
        }

        // Radar Scan Hero Card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(
                    containerColor = if (androidx.compose.foundation.isSystemInDarkTheme()) com.example.ui.theme.SpatialDarkGlass else com.example.ui.theme.SpatialLightGlass
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    RadarView(
                        modifier = Modifier.size(140.dp),
                        isSearching = true
                    )

                    Spacer(modifier = Modifier.height(14.dp))
                    Text(
                        text = if (devices.isEmpty()) "Searching for nearby devices…" else "${devices.size} device(s) nearby",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Auto-discovering devices on ${networkInfo.networkName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showDirectIpDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("direct_ip_btn"),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(imageVector = Icons.Filled.Input, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Direct IP", fontSize = 13.sp)
                        }

                        Button(
                            onClick = onScanSubnet,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("scan_subnet_btn"),
                            shape = RoundedCornerShape(12.dp),
                            enabled = !isSubnetScanning,
                            colors = ButtonDefaults.buttonColors(containerColor = PrimaryBlue)
                        ) {
                            Icon(imageVector = Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (isSubnetScanning) "Scanning…" else "Scan Subnet", fontSize = 13.sp)
                        }
                    }

                    if (isSubnetScanning) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { subnetProgress.first.toFloat() / subnetProgress.second.coerceAtLeast(1).toFloat() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Text(
                            text = "Scanning IP addresses (${subnetProgress.first}/${subnetProgress.second})…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // Section Title: Discovered Devices
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Nearby Devices",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                if (selectedDevice != null) {
                    Text(
                        text = "Selected: ${selectedDevice.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = PrimaryBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (devices.isEmpty()) {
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
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Filled.WifiTethering,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "No other devices detected yet",
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Open LocalShare on the second phone and make sure both are connected to the same Wi-Fi or Hotspot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedButton(
                            onClick = onOpenHotspotGuide,
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("How to Setup Hotspot")
                        }
                    }
                }
            }
        } else {
            items(devices, key = { it.id }) { dev ->
                DeviceListItem(
                    device = dev,
                    isSelected = selectedDevice?.id == dev.id,
                    onSelect = {
                        onSelectDevice(dev)
                        onNavigateToSend()
                    },
                    onPairClick = { onPairDevice(dev) }
                )
            }
        }
    }
}
