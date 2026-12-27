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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.data.local.AppPreferencesState
import com.example.data.local.SecurePreferences
import com.example.data.local.ShyamPrintDatabase
import com.example.data.model.DailySummary
import com.example.data.model.OrderStatus
import com.example.data.model.PrintOrderEntity
import com.example.data.model.ShopEntity
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.repository.ShyamPrintRepository
import com.example.ui.auth.authStateFlow
import com.example.ui.auth.signOutFromFirebase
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
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.launch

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
    initialOrderId: String?
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val currentUser by Firebase.auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

    var openCustomerPortal by rememberSaveable { mutableStateOf(initialDeepLinkShopId != null) }
    val snackbarHostState = remember { SnackbarHostState() }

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
            val signedInUser = currentUser
            when {
                signedInUser == null && openCustomerPortal -> {
                    UnauthenticatedCustomerPortal(
                        initialShopId = initialDeepLinkShopId ?: "SP-SHOP-001",
                        snackbarHostState = snackbarHostState,
                        onBack = { openCustomerPortal = false }
                    )
                }

                signedInUser == null -> {
                    AuthScreen(
                        onGoogleAuthSuccess = {
                            // authStateFlow() automatically transitions into the owner shell
                        },
                        onOpenCustomerPortal = {
                            openCustomerPortal = true
                        }
                    )
                }

                else -> {
                    key(signedInUser.uid) {
                        val vm: ShyamPrintViewModel = viewModel(
                            key = signedInUser.uid,
                            factory = viewModelFactory {
                                initializer {
                                    val db = ShyamPrintDatabase.getInstance(appContext)
                                    val prefs = SecurePreferences(appContext)
                                    val firestore = FirebaseFirestore.getInstance(
                                        appContext.getString(R.string.firestore_database_id)
                                    )
                                    val syncRepo = FirestoreSyncRepository(db = firestore)
                                    val repo = ShyamPrintRepository(
                                        context = appContext,
                                        db = db,
                                        preferences = prefs,
                                        firestoreSync = syncRepo
                                    )
                                    ShyamPrintViewModel(
                                        appContext = appContext,
                                        repository = repo,
                                        ownerUid = signedInUser.uid,
                                        ownerDisplayName = signedInUser.displayName.orEmpty(),
                                        ownerEmail = signedInUser.email.orEmpty()
                                    )
                                }
                            }
                        )
                        AuthenticatedOwnerShell(
                            currentUser = signedInUser,
                            vm = vm,
                            initialDeepLinkShopId = initialDeepLinkShopId,
                            initialOrderId = initialOrderId,
                            openCustomerPortal = openCustomerPortal,
                            onSetCustomerPortalOpen = { openCustomerPortal = it },
                            snackbarHostState = snackbarHostState
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun UnauthenticatedCustomerPortal(
    initialShopId: String,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val guestRepo = remember(appContext) {
        val db = ShyamPrintDatabase.getInstance(appContext)
        val prefs = SecurePreferences(appContext)
        val firestore = FirebaseFirestore.getInstance(
            appContext.getString(R.string.firestore_database_id)
        )
        ShyamPrintRepository(
            context = appContext,
            db = db,
            preferences = prefs,
            firestoreSync = FirestoreSyncRepository(db = firestore)
        )
    }

    val prefs by guestRepo.preferencesFlow.collectAsStateWithLifecycle(initialValue = AppPreferencesState())
    val shops by guestRepo.shopsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
    var isBusy by remember { mutableStateOf(false) }
    var submittedOrder by remember { mutableStateOf<PrintOrderEntity?>(null) }

    LaunchedEffect(Unit) {
        guestRepo.ensureDefaultShopExists()
    }

    val targetShopId = initialShopId.ifBlank { prefs.activeShopId }
    val matchedShop = shops.firstOrNull { it.shopId == targetShopId }

    CustomerOrderScreen(
        shopId = targetShopId,
        shopName = matchedShop?.name ?: prefs.shopName,
        pricing = prefs.pricing,
        isBusy = isBusy,
        submittedOrder = submittedOrder,
        onSubmitOrder = { submission ->
            scope.launch {
                isBusy = true
                guestRepo.submitCustomerOrder(submission)
                    .onSuccess { order ->
                        submittedOrder = order
                        snackbarHostState.showSnackbar(
                            "Order ${order.orderId} submitted for owner approval."
                        )
                    }
                    .onFailure { err ->
                        snackbarHostState.showSnackbar(
                            err.message ?: "Failed to submit order."
                        )
                    }
                isBusy = false
            }
        },
        onNewOrder = { submittedOrder = null },
        onBack = {
            submittedOrder = null
            onBack()
        }
    )
}

@Composable
private fun AuthenticatedOwnerShell(
    currentUser: FirebaseUser,
    vm: ShyamPrintViewModel,
    initialDeepLinkShopId: String?,
    initialOrderId: String?,
    openCustomerPortal: Boolean,
    onSetCustomerPortalOpen: (Boolean) -> Unit,
    snackbarHostState: SnackbarHostState
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val prefs by vm.prefsState.collectAsStateWithLifecycle()
    val filteredOrders by vm.filteredOrders.collectAsStateWithLifecycle()
    val allOrders by vm.allOrders.collectAsStateWithLifecycle()
    val summary by vm.dailySummary.collectAsStateWithLifecycle()
    val shops by vm.shops.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val activeFilter by vm.dashboardFilter.collectAsStateWithLifecycle()
    val isBusy by vm.isBusy.collectAsStateWithLifecycle()
    val isSyncing by vm.isSyncing.collectAsStateWithLifecycle()
    val isCloudSynced by vm.isCloudSynced.collectAsStateWithLifecycle()
    val cloudSyncError by vm.cloudSyncError.collectAsStateWithLifecycle()
    val submittedOrder by vm.lastSubmittedOrder.collectAsStateWithLifecycle()
    val connectionStatus by vm.connectionStatus.collectAsStateWithLifecycle()

    var currentTab by rememberSaveable { mutableStateOf(OwnerTab.ORDERS) }
    var portalShopId by rememberSaveable { mutableStateOf(initialDeepLinkShopId ?: prefs.activeShopId) }
    var selectedOrderId by rememberSaveable { mutableStateOf(initialOrderId) }

    LaunchedEffect(vm) {
        vm.messages.collect { msg ->
            snackbarHostState.showSnackbar(msg.text)
        }
    }

    LaunchedEffect(prefs.activeShopId) {
        if (initialDeepLinkShopId == null && !openCustomerPortal) {
            portalShopId = prefs.activeShopId
        }
    }

    val performSignOut: () -> Unit = {
        selectedOrderId = null
        currentTab = OwnerTab.ORDERS
        onSetCustomerPortalOpen(false)
        vm.resetLocalSessionState()
        signOutFromFirebase(
            credentialManager = credentialManager,
            scope = scope
        )
    }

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
                    onSetCustomerPortalOpen(false)
                }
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
                                currentUser = currentUser,
                                prefs = prefs,
                                filteredOrders = filteredOrders,
                                allOrders = allOrders,
                                summary = summary,
                                shops = shops,
                                searchQuery = searchQuery,
                                activeFilter = activeFilter,
                                isSyncing = isSyncing,
                                isCloudSynced = isCloudSynced,
                                cloudSyncError = cloudSyncError,
                                connectionStatus = connectionStatus,
                                vm = vm,
                                onOrderClick = { selectedOrderId = it },
                                onOpenCustomerOrder = {
                                    portalShopId = prefs.activeShopId
                                    onSetCustomerPortalOpen(true)
                                },
                                onSignOut = performSignOut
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
                                currentUser = currentUser,
                                prefs = prefs,
                                filteredOrders = filteredOrders,
                                allOrders = allOrders,
                                summary = summary,
                                shops = shops,
                                searchQuery = searchQuery,
                                activeFilter = activeFilter,
                                isSyncing = isSyncing,
                                isCloudSynced = isCloudSynced,
                                cloudSyncError = cloudSyncError,
                                connectionStatus = connectionStatus,
                                vm = vm,
                                onOrderClick = { selectedOrderId = it },
                                onOpenCustomerOrder = {
                                    portalShopId = prefs.activeShopId
                                    onSetCustomerPortalOpen(true)
                                },
                                onSignOut = performSignOut
                            )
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
    currentUser: FirebaseUser,
    prefs: AppPreferencesState,
    filteredOrders: List<PrintOrderEntity>,
    allOrders: List<PrintOrderEntity>,
    summary: DailySummary,
    shops: List<ShopEntity>,
    searchQuery: String,
    activeFilter: OrderStatus?,
    isSyncing: Boolean,
    isCloudSynced: Boolean,
    cloudSyncError: String?,
    connectionStatus: String?,
    vm: ShyamPrintViewModel,
    onOrderClick: (String) -> Unit,
    onOpenCustomerOrder: () -> Unit,
    onSignOut: () -> Unit
) {
    val resolvedOwnerName = currentUser.displayName?.takeIf { it.isNotBlank() }
        ?: prefs.ownerName.ifBlank { "Owner" }
    val resolvedOwnerEmail = currentUser.email.orEmpty().ifBlank { prefs.ownerEmail }

    when (currentTab) {
        OwnerTab.ORDERS -> OwnerDashboardScreen(
            shopName = prefs.shopName,
            ownerName = resolvedOwnerName,
            isServerConnected = isCloudSynced || (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank()),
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
            ownerDisplayName = resolvedOwnerName,
            ownerEmail = resolvedOwnerEmail,
            isCloudSynced = isCloudSynced,
            cloudSyncError = cloudSyncError,
            connectionStatus = connectionStatus,
            isSyncing = isSyncing,
            onSaveUrls = vm::saveUrls,
            onTestConnection = vm::testConnection,
            onSyncNow = vm::refreshOrders,
            onToggleAutoRefresh = vm::setAutoRefresh,
            onSavePricing = vm::savePricing,
            onSignOut = onSignOut
        )
    }
}
