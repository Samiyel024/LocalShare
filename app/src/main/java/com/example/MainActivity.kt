package com.example

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import com.example.ui.theme.*
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.data.model.TransferStatus
import com.example.ui.MainViewModel
import com.example.ui.components.HotspotGuideDialog
import com.example.ui.components.OutgoingPairDialog
import com.example.ui.components.PairRequestDialog
import com.example.ui.components.TransferOfferDialog
import com.example.ui.navigation.Screen
import com.example.ui.screens.discover.DiscoverScreen
import com.example.ui.screens.history.HistoryScreen
import com.example.ui.screens.send.SendScreen
import com.example.ui.screens.settings.SettingsScreen
import com.example.ui.screens.transfers.TransfersScreen
import com.example.ui.theme.LocalShareTheme
import com.example.ui.theme.PrimaryBlue

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    private val requestPermissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val grantedCount = permissions.values.count { it }
        if (grantedCount > 0) {
            // Trigger refresh/rescan once permissions are granted
            viewModel.rescanDevices()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        requestRequiredPermissions()
        handleIncomingShareIntent(intent)

        setContent {
            LocalShareTheme {
                MainAppScreen(
                    viewModel = viewModel,
                    onRequestPermissions = { requestRequiredPermissions() }
                )
            }
        }
    }

    private fun requestRequiredPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        // Location permissions (Required for Wi-Fi Direct and local network discovery on Android 6.0+)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }

        // Storage permissions
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_IMAGES)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_MEDIA_AUDIO)
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q && ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            }
        }

        // Android 13+ (API 33+) Nearby Wi-Fi Devices Permission (Wi-Fi Direct / Local peer discovery without location)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            requestPermissionsLauncher.launch(permissionsToRequest.toTypedArray())
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val uri = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (!text.isNullOrBlank()) {
                    val isLink = text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)
                    viewModel.sendText(text, isLink)
                } else if (uri != null) {
                    viewModel.sendFile(uri)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)
                if (!uris.isNullOrEmpty()) {
                    viewModel.sendMultipleFiles(uris)
                }
            }
        }
    }
}

@Composable
fun MainAppScreen(
    viewModel: MainViewModel,
    onRequestPermissions: () -> Unit = {}
) {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: Screen.DISCOVER.route

    val snackbarHostState = remember { SnackbarHostState() }

    // State from ViewModel
    val networkInfo by viewModel.networkInfo.collectAsState()
    val myDeviceId by viewModel.myDeviceId.collectAsState()
    val myDeviceName by viewModel.myDeviceName.collectAsState()
    val myAvatarIndex by viewModel.myAvatarIndex.collectAsState()
    val autoAcceptTrusted by viewModel.autoAcceptTrusted.collectAsState()
    val appLanguage by viewModel.appLanguage.collectAsState()

    val devices by viewModel.activeDiscoveredDevices.collectAsState()
    val selectedDevice by viewModel.selectedDevice.collectAsState()
    val incomingPairRequest by viewModel.incomingPairRequest.collectAsState()
    val outgoingPairRequest by viewModel.outgoingPairRequest.collectAsState()
    val incomingTransferOffer by viewModel.incomingTransferOffer.collectAsState()
    val isSubnetScanning by viewModel.isSubnetScanning.collectAsState()
    val subnetProgress by viewModel.subnetScanProgress.collectAsState()

    val liveTransfers by viewModel.liveTransfers.collectAsState()
    val transfersHistory by viewModel.transfersHistory.collectAsState()
    val trustedDevices by viewModel.trustedDevices.collectAsState()

    val userMessage by viewModel.userMessage.collectAsState()
    var showHotspotGuide by remember { mutableStateOf(false) }

    // Toast / Snackbar on user messages
    LaunchedEffect(userMessage) {
        userMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearUserMessage()
        }
    }

    // Active transfers badge count
    val activeTransferCount = liveTransfers.count {
        it.status == TransferStatus.TRANSFERRING ||
        it.status == TransferStatus.CONNECTING ||
        it.status == TransferStatus.VERIFYING
    }

    val screens = listOf(
        Screen.DISCOVER,
        Screen.SEND,
        Screen.TRANSFERS,
        Screen.HISTORY,
        Screen.SETTINGS
    )

    val isDark = isSystemInDarkTheme()
    val gradientBrush = Brush.verticalGradient(
        colors = if (isDark) listOf(SpatialDarkBgStart, SpatialDarkBgEnd)
        else listOf(SpatialLightBgStart, SpatialLightBgEnd)
    )
    val glassBg = if (isDark) SpatialDarkGlass else SpatialLightGlass
    val glassBorder = if (isDark) SpatialDarkBorder else SpatialLightBorder

    Box(modifier = Modifier.fillMaxSize().background(gradientBrush)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 24.dp, vertical = 24.dp)
                        .clip(RoundedCornerShape(32.dp))
                        .background(glassBg)
                        .border(1.dp, glassBorder, RoundedCornerShape(32.dp))
                ) {
                    NavigationBar(
                        containerColor = Color.Transparent,
                        tonalElevation = 0.dp,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    ) {
                screens.forEach { screen ->
                    val isSelected = currentRoute == screen.route
                    NavigationBarItem(
                        selected = isSelected,
                        onClick = {
                            navController.navigate(screen.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            if (screen == Screen.TRANSFERS) {
                                BadgedBox(
                                    badge = {
                                        if (activeTransferCount > 0) {
                                            Badge(
                                                containerColor = PrimaryBlue,
                                                contentColor = Color.White
                                            ) {
                                                Text("$activeTransferCount")
                                            }
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (isSelected) screen.selectedIcon else screen.unselectedIcon,
                                        contentDescription = screen.title
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = if (isSelected) screen.selectedIcon else screen.unselectedIcon,
                                    contentDescription = screen.title
                                )
                            }
                        },
                        label = { Text(screen.title) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = PrimaryBlue,
                            selectedTextColor = PrimaryBlue,
                            indicatorColor = PrimaryBlue.copy(alpha = 0.12f)
                        ),
                        modifier = Modifier.testTag("nav_${screen.route}")
                    )
                }
            }
            } // Close Box around NavigationBar
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.DISCOVER.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            // 1. DISCOVER SCREEN
            composable(Screen.DISCOVER.route) {
                DiscoverScreen(
                    networkInfo = networkInfo,
                    myDeviceName = myDeviceName,
                    myDeviceId = myDeviceId,
                    devices = devices,
                    selectedDevice = selectedDevice,
                    isSubnetScanning = isSubnetScanning,
                    subnetProgress = subnetProgress,
                    incomingPairRequest = incomingPairRequest,
                    incomingTransferOffer = incomingTransferOffer,
                    onSelectDevice = { dev ->
                        viewModel.selectDevice(dev)
                    },
                    onPairDevice = { dev ->
                        viewModel.sendPairRequest(dev)
                    },
                    onDirectIpConnect = { ip ->
                        viewModel.connectDirectIp(ip)
                    },
                    onScanSubnet = {
                        viewModel.scanSubnet()
                    },
                    onRespondPair = { reqId, accept, trust ->
                        viewModel.respondToPairRequest(reqId, accept, trust)
                    },
                    onRespondTransfer = { offerId, accept ->
                        viewModel.respondToTransferOffer(offerId, accept)
                    },
                    onOpenHotspotGuide = {
                        showHotspotGuide = true
                    },
                    onNavigateToSend = {
                        navController.navigate(Screen.SEND.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            // 2. SEND SCREEN
            composable(Screen.SEND.route) {
                SendScreen(
                    devices = devices,
                    selectedDevice = selectedDevice,
                    onSelectDevice = { dev -> viewModel.selectDevice(dev) },
                    onSendText = { text, isLink ->
                        viewModel.sendText(text, isLink)
                        navController.navigate(Screen.TRANSFERS.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onSendFile = { uri ->
                        viewModel.sendFile(uri)
                        navController.navigate(Screen.TRANSFERS.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onSendMultipleFiles = { uris ->
                        viewModel.sendMultipleFiles(uris)
                        navController.navigate(Screen.TRANSFERS.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    onNavigateToDiscover = {
                        navController.navigate(Screen.DISCOVER.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            // 3. TRANSFERS SCREEN
            composable(Screen.TRANSFERS.route) {
                TransfersScreen(
                    liveTransfers = liveTransfers,
                    onCancelTransfer = { transferId -> viewModel.cancelTransfer(transferId) },
                    onOpenFile = { item -> viewModel.openReceivedFile(item) },
                    onShareItem = { item -> viewModel.shareItem(item) },
                    onNavigateToSend = { targetDeviceId ->
                        if (targetDeviceId != null) {
                            val targetDev = devices.find { it.id == targetDeviceId }
                            if (targetDev != null) {
                                viewModel.selectDevice(targetDev)
                            }
                        }
                        navController.navigate(Screen.SEND.route) {
                            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }

            // 4. HISTORY SCREEN
            composable(Screen.HISTORY.route) {
                HistoryScreen(
                    historyItems = transfersHistory,
                    onClearHistory = { viewModel.clearHistory() },
                    onDeleteHistoryItem = { id -> viewModel.deleteHistoryItem(id) },
                    onOpenFile = { item -> viewModel.openReceivedFile(item) },
                    onShareItem = { item -> viewModel.shareItem(item) }
                )
            }

            // 5. SETTINGS SCREEN
            composable(Screen.SETTINGS.route) {
                SettingsScreen(
                    deviceName = myDeviceName,
                    avatarIndex = myAvatarIndex,
                    autoAcceptTrusted = autoAcceptTrusted,
                    appLanguage = appLanguage,
                    trustedDevices = trustedDevices,
                    onUpdateDeviceName = { newName -> viewModel.updateDeviceName(newName) },
                    onUpdateAvatar = { newIndex -> viewModel.updateAvatar(newIndex) },
                    onSetAutoAccept = { auto -> viewModel.setAutoAccept(auto) },
                    onSetTrustedDevice = { id, trusted -> viewModel.setTrustedDevice(id, trusted) },
                    onSetLanguage = { lang -> viewModel.setLanguage(lang) },
                    onOpenHotspotGuide = { showHotspotGuide = true },
                    onRequestPermissions = onRequestPermissions
                )
            }
        }
    }
    } // Close outer Box

    if (showHotspotGuide) {
        HotspotGuideDialog(onDismiss = { showHotspotGuide = false })
    }

    // Global Incoming Pair Request Dialog (shows on any screen)
    incomingPairRequest?.let { req ->
        PairRequestDialog(
            request = req,
            onAccept = { trust ->
                viewModel.respondToPairRequest(req.requestId, true, trust)
            },
            onReject = {
                viewModel.respondToPairRequest(req.requestId, false, false)
            }
        )
    }

    // Global Outgoing Pairing in progress Dialog (with PIN and Cancel button)
    outgoingPairRequest?.let { req ->
        OutgoingPairDialog(
            request = req,
            onCancel = {
                viewModel.cancelOutgoingPair()
            }
        )
    }

    // Global Incoming Transfer Offer Dialog (shows on any screen)
    incomingTransferOffer?.let { offer ->
        TransferOfferDialog(
            offer = offer,
            onAccept = {
                viewModel.respondToTransferOffer(offer.offerId, true)
                navController.navigate(Screen.TRANSFERS.route) {
                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                    launchSingleTop = true
                    restoreState = true
                }
            },
            onReject = {
                viewModel.respondToTransferOffer(offer.offerId, false)
            }
        )
    }
}
