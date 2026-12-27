package com.example.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.AppPreferencesState
import com.example.data.model.AuditEventEntity
import com.example.data.model.DailySummary
import com.example.data.model.OrderStatus
import com.example.data.model.PricingConfig
import com.example.data.model.PrintOrderEntity
import com.example.data.model.ShopEntity
import com.example.data.repository.CustomerOrderSubmission
import com.example.data.repository.ShyamPrintRepository
import com.example.util.DocumentStorageHelper
import com.example.util.OrderNotificationHelper
import com.example.util.PrintServiceHelper
import com.example.util.QrCodeGenerator
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Calendar

data class OrderUiMessage(
    val text: String,
    val isError: Boolean = false
)

class ShyamPrintViewModel(
    private val appContext: Context,
    val repository: ShyamPrintRepository,
    val ownerUid: String,
    val ownerDisplayName: String,
    val ownerEmail: String
) : ViewModel() {

    private val preferences = repository.preferences

    val prefsState: StateFlow<AppPreferencesState> = repository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferencesState())

    val allOrders: StateFlow<List<PrintOrderEntity>> = repository.allOrdersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pendingCount: StateFlow<Int> = repository.pendingCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val shops: StateFlow<List<ShopEntity>> = repository.shopsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _dashboardFilter = MutableStateFlow<OrderStatus?>(null)
    val dashboardFilter: StateFlow<OrderStatus?> = _dashboardFilter.asStateFlow()

    private val _isBusy = MutableStateFlow(false)
    val isBusy: StateFlow<Boolean> = _isBusy.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    private val _isCloudSynced = MutableStateFlow(false)
    val isCloudSynced: StateFlow<Boolean> = _isCloudSynced.asStateFlow()

    private val _cloudSyncError = MutableStateFlow<String?>(null)
    val cloudSyncError: StateFlow<String?> = _cloudSyncError.asStateFlow()

    private val _lastSubmittedOrder = MutableStateFlow<PrintOrderEntity?>(null)
    val lastSubmittedOrder: StateFlow<PrintOrderEntity?> = _lastSubmittedOrder.asStateFlow()

    private val _messages = MutableSharedFlow<OrderUiMessage>()
    val messages: SharedFlow<OrderUiMessage> = _messages.asSharedFlow()

    private val _connectionStatus = MutableStateFlow<String?>(null)
    val connectionStatus: StateFlow<String?> = _connectionStatus.asStateFlow()

    val filteredOrders: StateFlow<List<PrintOrderEntity>> = combine(
        allOrders,
        _searchQuery,
        _dashboardFilter
    ) { orders, query, filter ->
        val q = query.trim().lowercase()
        orders.filter { order ->
            val matchesFilter = filter == null || order.statusEnum == filter
            val matchesQuery = q.isEmpty() ||
                order.orderId.lowercase().contains(q) ||
                order.customerName.lowercase().contains(q) ||
                order.customerPhone.lowercase().contains(q) ||
                order.documentName.lowercase().contains(q)
            matchesFilter && matchesQuery
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dailySummary: StateFlow<DailySummary> = allOrders.combine(pendingCount) { orders, pending ->
        val startOfDay = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val today = orders.filter { it.createdAt >= startOfDay }
        DailySummary(
            totalOrdersToday = today.size,
            pendingCount = pending,
            approvedCount = orders.count { it.statusEnum == OrderStatus.APPROVED },
            printingCount = orders.count { it.statusEnum == OrderStatus.PRINTING },
            completedToday = today.count { it.statusEnum == OrderStatus.COMPLETED },
            rejectedToday = today.count { it.statusEnum == OrderStatus.REJECTED },
            bwOrdersToday = today.count { it.colorMode == "BW" },
            colorOrdersToday = today.count { it.colorMode == "COLOR" },
            totalPagesToday = today.filter { it.statusEnum != OrderStatus.REJECTED }
                .sumOf { it.totalImpressions },
            revenueToday = today.filter {
                it.statusEnum == OrderStatus.COMPLETED ||
                    it.statusEnum == OrderStatus.APPROVED ||
                    it.statusEnum == OrderStatus.PRINTING
            }.sumOf { it.estimatedAmount }
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), DailySummary())

    private var autoRefreshJob: Job? = null

    init {
        OrderNotificationHelper.ensureChannel(appContext)
        viewModelScope.launch {
            repository.ensureDefaultShopExists()
            if (ownerUid.isNotBlank()) {
                repository.syncOwnerProfile(ownerDisplayName, ownerEmail)
                    .onFailure { err ->
                        _cloudSyncError.value = err.localizedMessage ?: "Unable to sync owner profile."
                    }
                repository.syncDefaultShopAndUnsyncedOrders()
            }
        }
        if (ownerUid.isNotBlank()) {
            startFirestoreListeners(ownerUid)
        }
        startAutoRefreshLoop()
    }

    private fun startFirestoreListeners(uid: String) {
        viewModelScope.launch {
            repository.firestoreSync.observeShops(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _isCloudSynced.value = false
                    _cloudSyncError.value = (firestoreError ?: error).localizedMessage
                        ?: "Shop cloud sync unavailable."
                }
                .collect { cloudShops ->
                    _isCloudSynced.value = true
                    _cloudSyncError.value = null
                    repository.cacheFirestoreShops(cloudShops)
                }
        }

        viewModelScope.launch {
            repository.firestoreSync.observeOrders(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    _isCloudSynced.value = false
                    _cloudSyncError.value = (firestoreError ?: error).localizedMessage
                        ?: "Order cloud sync unavailable."
                }
                .collect { cloudOrders ->
                    _isCloudSynced.value = true
                    _cloudSyncError.value = null
                    repository.cacheFirestoreOrders(cloudOrders)
                }
        }
    }

    private fun startAutoRefreshLoop() {
        autoRefreshJob?.cancel()
        autoRefreshJob = viewModelScope.launch {
            while (isActive) {
                delay(20_000L)
                val prefs = prefsState.value
                if (ownerUid.isNotBlank() && prefs.autoRefreshEnabled && prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank()) {
                    repository.syncFromBackend()
                }
            }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectDashboardFilter(status: OrderStatus?) {
        _dashboardFilter.value = status
    }

    fun clearCloudSyncError() {
        _cloudSyncError.value = null
    }

    fun clearLastSubmittedOrder() {
        _lastSubmittedOrder.value = null
    }

    fun observeOrder(orderId: String) = repository.observeOrder(orderId)

    fun observeAuditEvents(orderId: String): StateFlow<List<AuditEventEntity>> =
        repository.observeAuditEvents(orderId)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun resetLocalSessionState() {
        viewModelScope.launch {
            repository.signOut()
            _dashboardFilter.value = null
            _searchQuery.value = ""
            _isCloudSynced.value = false
            _cloudSyncError.value = null
        }
    }

    fun submitCustomerOrder(submission: CustomerOrderSubmission) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.submitCustomerOrder(submission)
                .onSuccess { order ->
                    _lastSubmittedOrder.value = order
                    emitMessage("Order ${order.orderId} submitted for owner approval.")
                }
                .onFailure {
                    emitMessage(it.message ?: "Failed to submit order.", isError = true)
                }
            _isBusy.value = false
        }
    }

    fun approveOrder(orderId: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.approveOrder(orderId)
                .onSuccess {
                    emitMessage("Order $orderId approved and unlocked for printing.")
                }
                .onFailure {
                    emitMessage(it.message ?: "Could not approve order.", isError = true)
                }
            _isBusy.value = false
        }
    }

    fun rejectOrder(orderId: String, reason: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.rejectOrder(orderId, reason)
                .onSuccess {
                    emitMessage("Order $orderId rejected. Printing blocked.")
                }
                .onFailure {
                    emitMessage(it.message ?: "Could not reject order.", isError = true)
                }
            _isBusy.value = false
        }
    }

    fun printApprovedOrder(activityContext: Context, order: PrintOrderEntity) {
        viewModelScope.launch {
            _isBusy.value = true
            val isAuthenticated = ownerUid.isNotBlank() && repository.isOwnerAuthenticated()
            repository.verifyPrintPermission(order.orderId)
                .onSuccess { verified ->
                    val fileResult = repository.ensureDocumentDownloaded(verified.orderId)
                    fileResult.onSuccess { file ->
                        val printableOrder = verified.copy(localFilePath = file.absolutePath)
                        PrintServiceHelper.startApprovedOrderPrint(
                            context = activityContext,
                            order = printableOrder,
                            isOwnerAuthenticated = isAuthenticated,
                            onPrintStarted = {
                                viewModelScope.launch {
                                    repository.markOrderPrinting(printableOrder.orderId)
                                    emitMessage("Android Print dialog opened for ${printableOrder.orderId}.")
                                }
                            },
                            onError = { msg ->
                                viewModelScope.launch { emitMessage(msg, isError = true) }
                            }
                        )
                    }.onFailure { err ->
                        emitMessage(err.message ?: "Unable to fetch document for printing.", isError = true)
                    }
                }
                .onFailure { err ->
                    emitMessage(err.message ?: "Printing blocked until owner approves.", isError = true)
                }
            _isBusy.value = false
        }
    }

    fun markCompleted(orderId: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.markOrderCompleted(orderId)
                .onSuccess {
                    emitMessage("Order $orderId marked Completed.")
                }
                .onFailure {
                    emitMessage(it.message ?: "Unable to mark order completed.", isError = true)
                }
            _isBusy.value = false
        }
    }

    fun downloadDocumentToDestination(orderId: String, destinationUri: Uri) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.ensureDocumentDownloaded(orderId)
                .onSuccess { file ->
                    DocumentStorageHelper.copyDocumentToUri(
                        context = appContext,
                        localFilePath = file.absolutePath,
                        destinationUri = destinationUri
                    ).onSuccess {
                        emitMessage("Document saved successfully.")
                    }.onFailure {
                        emitMessage(it.message ?: "Could not save document.", isError = true)
                    }
                }
                .onFailure {
                    emitMessage(it.message ?: "Could not download document.", isError = true)
                }
            _isBusy.value = false
        }
    }

    fun refreshOrders() {
        viewModelScope.launch {
            _isSyncing.value = true
            try {
                if (ownerUid.isNotBlank()) {
                    repository.syncDefaultShopAndUnsyncedOrders()
                }
                val prefs = prefsState.value
                if (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank()) {
                    repository.syncFromBackend()
                        .onSuccess { count ->
                            val text = if (count > 0) "$count new pending order(s) synced." else "Orders are up to date."
                            emitMessage(text)
                        }
                        .onFailure {
                            emitMessage(it.message ?: "Unable to sync with backend.", isError = true)
                        }
                } else {
                    emitMessage("Cloud Firestore queue refreshed.")
                }
            } finally {
                _isSyncing.value = false
            }
        }
    }

    fun createShop(name: String, address: String, phone: String) {
        viewModelScope.launch {
            _isBusy.value = true
            repository.createShop(name, address, phone)
                .onSuccess { emitMessage("Created shop: ${it.name}") }
                .onFailure { emitMessage(it.message ?: "Could not create shop.", isError = true) }
            _isBusy.value = false
        }
    }

    fun selectActiveShop(shop: ShopEntity) {
        viewModelScope.launch {
            preferences.updateActiveShop(shop.shopId, shop.name)
            emitMessage("Active shop: ${shop.name}")
        }
    }

    fun saveQrPoster(destinationUri: Uri, shopName: String, shopId: String, orderUrl: String) {
        viewModelScope.launch {
            _isBusy.value = true
            QrCodeGenerator.savePosterToUri(
                context = appContext,
                destinationUri = destinationUri,
                shopName = shopName,
                shopId = shopId,
                orderUrl = orderUrl
            ).onSuccess {
                emitMessage("Printable QR poster saved as PNG.")
            }.onFailure {
                emitMessage(it.message ?: "Could not save QR poster.", isError = true)
            }
            _isBusy.value = false
        }
    }

    fun saveUrls(backendUrl: String, customerWebUrl: String) {
        viewModelScope.launch {
            preferences.updateUrls(backendUrl, customerWebUrl)
            emitMessage("Server and website URLs updated.")
        }
    }

    fun testConnection(backendUrl: String) {
        viewModelScope.launch {
            _isSyncing.value = true
            _connectionStatus.value = null
            repository.testBackendConnection(backendUrl)
                .onSuccess {
                    _connectionStatus.value = it
                    emitMessage(it)
                }
                .onFailure {
                    val msg = it.message ?: "Connection failed."
                    _connectionStatus.value = "Error: $msg"
                    emitMessage(msg, isError = true)
                }
            _isSyncing.value = false
        }
    }

    fun setAutoRefresh(enabled: Boolean) {
        viewModelScope.launch {
            preferences.updateAutoRefresh(enabled)
        }
    }

    fun savePricing(pricing: PricingConfig) {
        viewModelScope.launch {
            repository.updatePricing(pricing)
            emitMessage("Print pricing updated.")
        }
    }

    private suspend fun emitMessage(text: String, isError: Boolean = false) {
        _messages.emit(OrderUiMessage(text, isError))
    }
}
