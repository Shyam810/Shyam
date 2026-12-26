package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.screens.AuthScreen
import com.example.ui.screens.CustomerOrderScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.OrderDetailScreen
import com.example.ui.screens.OwnerDashboardScreen
import com.example.ui.screens.QrCodeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.ShyamPrintTheme
import com.example.ui.theme.StatusPendingFg
import com.example.ui.viewmodel.ShyamPrintViewModel

private enum class OwnerTab(
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val tag: String
) {
    ORDERS(R.string.nav_dashboard, Icons.Rounded.ReceiptLong, Icons.Outlined.ReceiptLong, "nav_orders"),
    HISTORY(R.string.nav_history, Icons.Rounded.History, Icons.Outlined.History, "nav_history"),
    QR(R.string.nav_qr, Icons.Rounded.QrCode2, Icons.Outlined.QrCode2, "nav_qr"),
    SETTINGS(R.string.nav_settings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val deepLinkShopId = extractDeepLinkShopId(intent)
        val notificationOrderId = intent?.getStringExtra("extra_order_id")

        setContent {
            ShyamPrintTheme {
                ShyamPrintRoot(
                    initialDeepLinkShopId = deepLinkShopId,
                    initialOrderId = notificationOrderId
                )
            }
        }
    }

    private fun extractDeepLinkShopId(intent: Intent?): String? {
        val data = intent?.data ?: return null
        return if (data.scheme == "shyamprint" && data.host == "order") {
            data.getQueryParameter("shop")?.takeIf { it.isNotBlank() } ?: "SP-SHOP-001"
        } else {
            null
        }
    }
}

@Composable
private fun ShyamPrintRoot(
    initialDeepLinkShopId: String?,
    initialOrderId: String?,
    vm: ShyamPrintViewModel = viewModel()
) {
    val context = LocalContext.current
    val prefs by vm.prefsState.collectAsStateWithLifecycle()
    val filteredOrders by vm.filteredOrders.collectAsStateWithLifecycle()
    val allOrders by vm.allOrders.collectAsStateWithLifecycle()
    val summary by vm.dailySummary.collectAsStateWithLifecycle()
    val shops by vm.shops.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val activeFilter by vm.dashboardFilter.collectAsStateWithLifecycle()
    val isBusy by vm.isBusy.collectAsStateWithLifecycle()
    val isSyncing by vm.isSyncing.collectAsStateWithLifecycle()
    val authError by vm.authError.collectAsStateWithLifecycle()
    val submittedOrder by vm.lastSubmittedOrder.collectAsStateWithLifecycle()
    val connectionStatus by vm.connectionStatus.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(OwnerTab.ORDERS) }
    var openCustomerPortal by rememberSaveable { mutableStateOf(initialDeepLinkShopId != null) }
    var portalShopId by rememberSaveable { mutableStateOf(initialDeepLinkShopId ?: prefs.activeShopId) }
    var selectedOrderId by rememberSaveable { mutableStateOf(initialOrderId) }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        vm.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg.text)
        }
    }

    LaunchedEffect(prefs.activeShopId) {
        if (initialDeepLinkShopId == null && !openCustomerPortal) {
            portalShopId = prefs.activeShopId
        }
    }

    Scaffold(
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface
                )
            }
        },
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                openCustomerPortal -> {
                    val matchedShop = shops.firstOrNull { it.shopId == portalShopId }
                    CustomerOrderScreen(
                        shopId = portalShopId,
                        shopName = matchedShop?.name ?: prefs.shopName,
                        pricing = prefs.pricing,
                        isBusy = isBusy,
                        submittedOrder = submittedOrder,
                        onSubmitOrder = vm::submitCustomerOrder,
                        onNewOrder = vm::clearLastSubmittedOrder,
                        onBack = {
                            vm.clearLastSubmittedOrder()
                            openCustomerPortal = false
                        }
                    )
                }

                !prefs.isLoggedIn -> {
                    AuthScreen(
                        hasOwnerAccount = prefs.hasOwnerAccount,
                        defaultBackendUrl = prefs.backendBaseUrl,
                        isBusy = isBusy,
                        errorMessage = authError,
                        onRegister = vm::registerOwner,
                        onLogin = vm::loginOwner,
                        onOpenCustomerPortal = {
                            portalShopId = prefs.activeShopId
                            openCustomerPortal = true
                        },
                        onClearError = vm::clearAuthError
                    )
                }

                selectedOrderId != null -> {
                    val targetId = selectedOrderId!!
                    val order by remember(targetId) { vm.observeOrder(targetId) }
                        .collectAsStateWithLifecycle(initialValue = null)
                    val events by remember(targetId) { vm.observeAuditEvents(targetId) }
                        .collectAsStateWithLifecycle(initialValue = emptyList())

                    OrderDetailScreen(
                        order = order,
                        auditEvents = events,
                        isBusy = isBusy,
                        onApprove = vm::approveOrder,
                        onReject = vm::rejectOrder,
                        onPrint = { ord -> vm.printApprovedOrder(context, ord) },
                        onMarkCompleted = vm::markCompleted,
                        onDownloadToUri = vm::downloadDocumentToDestination,
                        onBack = { selectedOrderId = null }
                    )
                }

                else -> {
                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val useRail = maxWidth >= 600.dp
                        if (useRail) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .windowInsetsPadding(WindowInsets.navigationBars)
                            ) {
                                NavigationRail(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ) {
                                    OwnerTab.entries.forEach { tab ->
                                        NavigationRailItem(
                                            selected = currentTab == tab,
                                            onClick = { currentTab = tab },
                                            icon = {
                                                NavTabIcon(
                                                    tab = tab,
                                                    selected = currentTab == tab,
                                                    pendingCount = summary.pendingCount
                                                )
                                            },
                                            label = { Text(stringResource(tab.labelRes)) },
                                            modifier = Modifier.testTag(tab.tag)
                                        )
                                    }
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    OwnerTabContent(
                                        currentTab = currentTab,
                                        prefs = prefs,
                                        filteredOrders = filteredOrders,
                                        allOrders = allOrders,
                                        summary = summary,
                                        shops = shops,
                                        searchQuery = searchQuery,
                                        activeFilter = activeFilter,
                                        isSyncing = isSyncing,
                                        connectionStatus = connectionStatus,
                                        vm = vm,
                                        onOrderClick = { selectedOrderId = it },
                                        onOpenCustomerOrder = {
                                            portalShopId = prefs.activeShopId
                                            openCustomerPortal = true
                                        }
                                    )
                                }
                            }
                        } else {
                            Scaffold(
                                bottomBar = {
                                    NavigationBar(
                                        containerColor = MaterialTheme.colorScheme.surface,
                                        windowInsets = WindowInsets.navigationBars
                                    ) {
                                        OwnerTab.entries.forEach { tab ->
                                            NavigationBarItem(
                                                selected = currentTab == tab,
                                                onClick = { currentTab = tab },
                                                icon = {
                                                    NavTabIcon(
                                                        tab = tab,
                                                        selected = currentTab == tab,
                                                        pendingCount = summary.pendingCount
                                                    )
                                                },
                                                label = { Text(stringResource(tab.labelRes)) },
                                                modifier = Modifier.testTag(tab.tag)
                                            )
                                        }
                                    }
                                }
                            ) { tabPadding ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(tabPadding)
                                ) {
                                    OwnerTabContent(
                                        currentTab = currentTab,
                                        prefs = prefs,
                                        filteredOrders = filteredOrders,
                                        allOrders = allOrders,
                                        summary = summary,
                                        shops = shops,
                                        searchQuery = searchQuery,
                                        activeFilter = activeFilter,
                                        isSyncing = isSyncing,
                                        connectionStatus = connectionStatus,
                                        vm = vm,
                                        onOrderClick = { selectedOrderId = it },
                                        onOpenCustomerOrder = {
                                            portalShopId = prefs.activeShopId
                                            openCustomerPortal = true
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NavTabIcon(tab: OwnerTab, selected: Boolean, pendingCount: Int) {
    val icon = if (selected) tab.selectedIcon else tab.unselectedIcon
    if (tab == OwnerTab.ORDERS && pendingCount > 0) {
        BadgedBox(
            badge = {
                Badge(containerColor = StatusPendingFg) {
                    Text("$pendingCount")
                }
            }
        ) {
            Icon(icon, contentDescription = stringResource(tab.labelRes))
        }
    } else {
        Icon(icon, contentDescription = stringResource(tab.labelRes))
    }
}

@Composable
private fun OwnerTabContent(
    currentTab: OwnerTab,
    prefs: com.example.data.local.AppPreferencesState,
    filteredOrders: List<com.example.data.model.PrintOrderEntity>,
    allOrders: List<com.example.data.model.PrintOrderEntity>,
    summary: com.example.data.model.DailySummary,
    shops: List<com.example.data.model.ShopEntity>,
    searchQuery: String,
    activeFilter: com.example.data.model.OrderStatus?,
    isSyncing: Boolean,
    connectionStatus: String?,
    vm: ShyamPrintViewModel,
    onOrderClick: (String) -> Unit,
    onOpenCustomerOrder: () -> Unit
) {
    when (currentTab) {
        OwnerTab.ORDERS -> OwnerDashboardScreen(
            shopName = prefs.shopName,
            ownerName = prefs.ownerName.ifBlank { "Owner" },
            isServerConnected = prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank(),
            orders = filteredOrders,
            summary = summary,
            searchQuery = searchQuery,
            activeFilter = activeFilter,
            isSyncing = isSyncing,
            onSearchChange = vm::updateSearchQuery,
            onSelectFilter = vm::selectDashboardFilter,
            onOrderClick = onOrderClick,
            onRefresh = vm::refreshOrders,
            onOpenCustomerOrder = onOpenCustomerOrder
        )

        OwnerTab.HISTORY -> HistoryScreen(
            orders = allOrders,
            summary = summary,
            onOrderClick = onOrderClick
        )

        OwnerTab.QR -> QrCodeScreen(
            shops = shops,
            activeShopId = prefs.activeShopId,
            activeShopName = prefs.shopName,
            customerWebBaseUrl = prefs.customerWebUrl,
            onSelectShop = vm::selectActiveShop,
            onCreateShop = vm::createShop,
            onSaveQrPoster = vm::saveQrPoster,
            onOpenCustomerPortal = onOpenCustomerOrder
        )

        OwnerTab.SETTINGS -> SettingsScreen(
            prefs = prefs,
            connectionStatus = connectionStatus,
            isSyncing = isSyncing,
            onSaveUrls = vm::saveUrls,
            onTestConnection = vm::testConnection,
            onSyncNow = vm::refreshOrders,
            onToggleAutoRefresh = vm::setAutoRefresh,
            onSavePricing = vm::savePricing,
            onSignOut = vm::signOut
        )
    }
}
