package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.AppPreferencesState
import com.example.data.local.SecurePreferences
import com.example.data.local.ShyamPrintDatabase
import com.example.data.model.AuditEventEntity
import com.example.data.model.ColorMode
import com.example.data.model.DuplexMode
import com.example.data.model.OrderStatus
import com.example.data.model.OwnerSession
import com.example.data.model.PageRangeParser
import com.example.data.model.PageSelectionMode
import com.example.data.model.PaperSize
import com.example.data.model.PriceCalculator
import com.example.data.model.PricingConfig
import com.example.data.model.PrintOrderEntity
import com.example.data.model.PrintOrientation
import com.example.data.model.ShopEntity
import com.example.data.remote.AuthRequest
import com.example.data.remote.CreateShopRequest
import com.example.data.remote.FirestoreOrder
import com.example.data.remote.FirestoreShop
import com.example.data.remote.FirestoreSyncRepository
import com.example.data.remote.OrderDto
import com.example.data.remote.RejectRequest
import com.example.data.remote.ShyamPrintApiService
import com.example.data.remote.StatusUpdateRequest
import com.example.util.DocumentStorageHelper
import com.example.util.OrderNotificationHelper
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class CustomerOrderSubmission(
    val shopId: String,
    val customerName: String,
    val customerPhone: String,
    val documentUri: Uri,
    val copies: Int,
    val quantity: Int,
    val pageSelectionMode: PageSelectionMode,
    val customPageRange: String,
    val colorMode: ColorMode,
    val paperSize: PaperSize,
    val duplexMode: DuplexMode,
    val orientation: PrintOrientation,
    val specialInstructions: String
)

class ShyamPrintRepository(
    private val context: Context,
    private val db: ShyamPrintDatabase,
    val preferences: SecurePreferences,
    val firestoreSync: FirestoreSyncRepository = FirestoreSyncRepository(context)
) {
    private val shopDao = db.shopDao()
    private val orderDao = db.printOrderDao()
    private val auditDao = db.auditEventDao()

    fun isOwnerAuthenticated(): Boolean = Firebase.auth.currentUser != null

    private fun resolveOwnerActorName(prefs: AppPreferencesState): String {
        val user = Firebase.auth.currentUser
        return user?.displayName?.takeIf { it.isNotBlank() }
            ?: user?.email?.takeIf { it.isNotBlank() }
            ?: prefs.ownerName.ifBlank { prefs.ownerEmail.ifBlank { "Owner" } }
    }

    private suspend inline fun <T> runCancellableCatching(block: suspend () -> T): Result<T> {
        return try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun syncOwnerProfile(displayName: String, email: String): Result<Unit> {
        if (!isOwnerAuthenticated()) return Result.success(Unit)
        val prefs = preferences.getSnapshot()
        return firestoreSync.ensureOwnerProfile(
            displayName = displayName,
            email = email,
            shopName = prefs.shopName
        )
    }

    suspend fun cacheFirestoreShops(cloudShops: List<FirestoreShop>) {
        if (cloudShops.isEmpty()) return
        val entities = with(firestoreSync) {
            cloudShops.filter { it.shopId.isNotBlank() }.map { it.toEntity() }
        }
        if (entities.isNotEmpty()) {
            shopDao.upsertShops(entities)
        }
    }

    suspend fun cacheFirestoreOrders(cloudOrders: List<FirestoreOrder>) {
        if (cloudOrders.isEmpty()) return
        val pendingTotal = cloudOrders.count { it.status == OrderStatus.PENDING_APPROVAL.apiValue }
        cloudOrders.filter { it.orderId.isNotBlank() }.forEach { remote ->
            val existing = orderDao.getOrderById(remote.orderId)
            val entity = with(firestoreSync) {
                remote.toEntity(existingLocalPath = existing?.localFilePath.orEmpty())
            }
            if (existing == null && entity.statusEnum == OrderStatus.PENDING_APPROVAL) {
                OrderNotificationHelper.notifyNewPendingOrder(
                    context = context,
                    orderId = entity.orderId,
                    customerName = entity.customerName,
                    documentName = entity.documentName,
                    pendingCount = pendingTotal
                )
            }
            orderDao.upsertOrder(entity)
        }
    }

    suspend fun syncDefaultShopAndUnsyncedOrders() {
        if (!isOwnerAuthenticated()) return
        ensureDefaultShopExists()
        val localShops = shopDao.observeShops().first()
        localShops.forEach { shop ->
            firestoreSync.upsertShop(shop)
        }
        val unsynced = orderDao.observeAllOrders().first()
            .filter { !it.syncedWithServer && it.statusEnum == OrderStatus.PENDING_APPROVAL }
        unsynced.forEach { order ->
            val result = firestoreSync.createPendingOrder(order)
            if (result.isSuccess) {
                orderDao.upsertOrder(order.copy(syncedWithServer = true))
                firestoreSync.recordAuditEvent(
                    orderId = order.orderId,
                    action = "ORDER_SYNCED_TO_CLOUD",
                    actor = "Owner",
                    details = "Synced local pending order to Cloud Firestore."
                )
            }
        }
    }

    val preferencesFlow: Flow<AppPreferencesState> = preferences.stateFlow
    val allOrdersFlow: Flow<List<PrintOrderEntity>> = orderDao.observeAllOrders()
    val pendingOrdersFlow: Flow<List<PrintOrderEntity>> = orderDao.observePendingOrders()
    val pendingCountFlow: Flow<Int> = orderDao.observePendingCount()
    val shopsFlow: Flow<List<ShopEntity>> = shopDao.observeShops()

    fun observeOrder(orderId: String): Flow<PrintOrderEntity?> = orderDao.observeOrderById(orderId)
    fun observeAuditEvents(orderId: String): Flow<List<AuditEventEntity>> =
        auditDao.observeEventsForOrder(orderId)

    suspend fun ensureDefaultShopExists() {
        if (shopDao.countShops() == 0) {
            shopDao.upsertShop(
                ShopEntity(
                    shopId = "SP-SHOP-001",
                    name = "ShyamPrint Main Studio",
                    address = "Ground Floor, Market Complex",
                    phone = ""
                )
            )
        }
    }

    suspend fun testBackendConnection(baseUrl: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val cleaned = baseUrl.trim().trimEnd('/')
            require(cleaned.startsWith("http://") || cleaned.startsWith("https://")) {
                "URL must start with https:// or http://"
            }
            val api = ShyamPrintApiService.create(cleaned)
            val response = api.healthCheck()
            if (!response.isSuccessful) {
                throw IllegalStateException("Server responded with HTTP ${response.code()}")
            }
            val body = response.body()
            "${body?.service ?: "ShyamPrint API"} is online (${body?.status ?: "ok"})"
        }
    }

    suspend fun registerOwner(
        name: String,
        email: String,
        shopName: String,
        password: String,
        backendUrl: String
    ): Result<OwnerSession> = runCatching {
        require(name.trim().length >= 2) { "Enter the owner's full name." }
        require(email.contains("@") && email.contains(".")) { "Enter a valid email address." }
        require(password.length >= 6) { "Password must be at least 6 characters." }

        val cleanShopName = shopName.trim().ifBlank { "ShyamPrint Main Studio" }
        val cleanedUrl = backendUrl.trim().trimEnd('/')
        ensureDefaultShopExists()

        if (cleanedUrl.isNotBlank()) {
            val api = ShyamPrintApiService.create(cleanedUrl)
            val resp = api.registerOwner(
                AuthRequest(
                    email = email.trim().lowercase(),
                    password = password,
                    name = name.trim(),
                    shopName = cleanShopName
                )
            )
            if (!resp.isSuccessful || resp.body() == null) {
                val errBody = resp.errorBody()?.string().orEmpty().take(120)
                throw IllegalStateException("Backend registration failed (HTTP ${resp.code()}): $errBody")
            }
            val auth = resp.body()!!
            preferences.saveServerSession(
                ownerName = auth.owner.name,
                ownerEmail = auth.owner.email,
                shopName = auth.shop?.name ?: cleanShopName,
                token = auth.token,
                backendUrl = cleanedUrl
            )
            auth.shop?.let {
                shopDao.upsertShop(ShopEntity(it.shopId, it.name, it.address, it.phone))
                preferences.updateActiveShop(it.shopId, it.name)
            }
            syncFromBackend()
            OwnerSession(
                ownerName = auth.owner.name,
                ownerEmail = auth.owner.email,
                shopName = auth.shop?.name ?: cleanShopName,
                authToken = auth.token,
                isServerAuthenticated = true
            )
        } else {
            val session = preferences.registerLocalOwner(name, email, cleanShopName, password)
            shopDao.upsertShop(ShopEntity("SP-SHOP-001", cleanShopName))
            preferences.updateActiveShop("SP-SHOP-001", cleanShopName)
            session
        }
    }

    suspend fun loginOwner(
        email: String,
        password: String,
        backendUrl: String
    ): Result<OwnerSession> = runCatching {
        require(email.contains("@")) { "Enter a valid email address." }
        require(password.isNotBlank()) { "Enter your owner password." }

        val cleanedUrl = backendUrl.trim().trimEnd('/')
        if (cleanedUrl.isNotBlank()) {
            val api = ShyamPrintApiService.create(cleanedUrl)
            val resp = api.loginOwner(
                AuthRequest(email = email.trim().lowercase(), password = password)
            )
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalArgumentException("Invalid owner credentials or server error (HTTP ${resp.code()}).")
            }
            val auth = resp.body()!!
            val shopName = auth.shop?.name ?: preferences.getSnapshot().shopName
            preferences.saveServerSession(
                ownerName = auth.owner.name,
                ownerEmail = auth.owner.email,
                shopName = shopName,
                token = auth.token,
                backendUrl = cleanedUrl
            )
            auth.shop?.let {
                shopDao.upsertShop(ShopEntity(it.shopId, it.name, it.address, it.phone))
                preferences.updateActiveShop(it.shopId, it.name)
            }
            syncFromBackend()
            OwnerSession(
                ownerName = auth.owner.name,
                ownerEmail = auth.owner.email,
                shopName = shopName,
                authToken = auth.token,
                isServerAuthenticated = true
            )
        } else {
            preferences.verifyLocalOwnerLogin(email, password).getOrThrow()
        }
    }

    suspend fun signOut() {
        preferences.signOut()
    }

    suspend fun createShop(name: String, address: String, phone: String): Result<ShopEntity> =
        runCancellableCatching {
            require(name.trim().length >= 2) { "Shop name is required." }
            val prefs = preferences.getSnapshot()
            require(isOwnerAuthenticated()) { "Only Google-authenticated owners can add shops." }

            val shop = if (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank() && prefs.authToken.isNotBlank()) {
                val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
                val resp = api.createShop(
                    bearer = "Bearer ${prefs.authToken}",
                    request = CreateShopRequest(name.trim(), address.trim(), phone.trim())
                )
                if (!resp.isSuccessful || resp.body() == null) {
                    throw IllegalStateException("Could not create shop on server (HTTP ${resp.code()}).")
                }
                val dto = resp.body()!!
                ShopEntity(dto.shopId, dto.name, dto.address, dto.phone)
            } else {
                val nextId = "SP-SHOP-${UUID.randomUUID().toString().take(6).uppercase()}"
                ShopEntity(
                    shopId = nextId,
                    name = name.trim(),
                    address = address.trim(),
                    phone = phone.trim()
                )
            }

            if (isOwnerAuthenticated()) {
                firestoreSync.upsertShop(shop).getOrThrow()
            }
            shopDao.upsertShop(shop)
            preferences.updateActiveShop(shop.shopId, shop.name)
            shop
        }

    suspend fun submitCustomerOrder(submission: CustomerOrderSubmission): Result<PrintOrderEntity> =
        runCancellableCatching {
            require(submission.customerName.trim().length >= 2) { "Please enter your full name." }
            val cleanPhone = submission.customerPhone.filter { it.isDigit() || it == '+' }
            require(cleanPhone.length >= 7) { "Please enter a valid mobile number." }

            ensureDefaultShopExists()
            val prefs = preferences.getSnapshot()
            val orderId = generateOrderId()

            val savedDoc = DocumentStorageHelper.importAndValidateDocument(
                context = context,
                sourceUri = submission.documentUri,
                orderId = orderId
            ).getOrThrow()

            if (submission.pageSelectionMode == PageSelectionMode.CUSTOM &&
                !PageRangeParser.isValidCustomRange(submission.customPageRange, savedDoc.pageCount)
            ) {
                File(savedDoc.localPath).delete()
                throw IllegalArgumentException("Enter a valid page range within 1–${savedDoc.pageCount} (e.g., 1-3, 5).")
            }

            val selectedPages = PageRangeParser.resolvePages(
                totalPages = savedDoc.pageCount,
                mode = submission.pageSelectionMode,
                customRange = submission.customPageRange
            ).size

            val estimated = PriceCalculator.calculate(
                selectedPages = selectedPages,
                copies = submission.copies,
                quantity = submission.quantity,
                colorMode = submission.colorMode,
                paperSize = submission.paperSize,
                duplexMode = submission.duplexMode,
                pricing = prefs.pricing
            )

            var synced = false
            var finalOrderId = orderId
            var serverEstimated = estimated

            if (prefs.backendBaseUrl.isNotBlank()) {
                val uploadFile = File(savedDoc.localPath)
                val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
                val filePart = MultipartBody.Part.createFormData(
                    "file",
                    savedDoc.fileName,
                    uploadFile.asRequestBody(savedDoc.mimeType.toMediaType())
                )
                val textType = "text/plain".toMediaType()
                val resp = api.submitCustomerOrder(
                    file = filePart,
                    shopId = submission.shopId.toRequestBody(textType),
                    customerName = submission.customerName.trim().toRequestBody(textType),
                    customerPhone = cleanPhone.toRequestBody(textType),
                    copies = submission.copies.toString().toRequestBody(textType),
                    quantity = submission.quantity.toString().toRequestBody(textType),
                    pageSelectionMode = submission.pageSelectionMode.apiValue.toRequestBody(textType),
                    customPageRange = submission.customPageRange.trim().toRequestBody(textType),
                    colorMode = submission.colorMode.apiValue.toRequestBody(textType),
                    paperSize = submission.paperSize.apiValue.toRequestBody(textType),
                    duplexMode = submission.duplexMode.apiValue.toRequestBody(textType),
                    orientation = submission.orientation.apiValue.toRequestBody(textType),
                    specialInstructions = submission.specialInstructions.trim().toRequestBody(textType)
                )
                if (!resp.isSuccessful || resp.body() == null) {
                    throw IllegalStateException("Backend rejected order (HTTP ${resp.code()}).")
                }
                val dto = resp.body()!!
                finalOrderId = dto.orderId
                serverEstimated = dto.estimatedAmount
                synced = true
            }

            // Customers ALWAYS start at PENDING_APPROVAL — never APPROVED, never PRINTABLE!
            val entity = PrintOrderEntity(
                orderId = finalOrderId,
                shopId = submission.shopId,
                customerName = submission.customerName.trim(),
                customerPhone = cleanPhone,
                documentName = savedDoc.fileName,
                mimeType = savedDoc.mimeType,
                fileSizeBytes = savedDoc.sizeBytes,
                fileSha256 = savedDoc.sha256Hex,
                localFilePath = savedDoc.localPath,
                totalDocumentPages = savedDoc.pageCount,
                copies = submission.copies.coerceIn(1, 50),
                quantity = submission.quantity.coerceIn(1, 50),
                pageSelectionMode = submission.pageSelectionMode.apiValue,
                customPageRange = submission.customPageRange.trim(),
                colorMode = submission.colorMode.apiValue,
                paperSize = submission.paperSize.apiValue,
                duplexMode = submission.duplexMode.apiValue,
                orientation = submission.orientation.apiValue,
                specialInstructions = submission.specialInstructions.trim(),
                estimatedAmount = serverEstimated,
                status = OrderStatus.PENDING_APPROVAL.apiValue,
                approvedBy = "",
                approvedAt = null,
                syncedWithServer = synced
            )

            var finalEntity = entity
            if (isOwnerAuthenticated()) {
                val cloudResult = firestoreSync.createPendingOrder(entity)
                if (cloudResult.isSuccess) {
                    finalEntity = entity.copy(syncedWithServer = true)
                    firestoreSync.recordAuditEvent(
                        orderId = finalEntity.orderId,
                        action = "ORDER_SUBMITTED",
                        actor = "Customer: ${finalEntity.customerName}",
                        details = "Uploaded ${finalEntity.documentName} (${finalEntity.totalDocumentPages} pg). Locked in PENDING_APPROVAL."
                    )
                }
            }

            orderDao.upsertOrder(finalEntity)
            auditDao.insertEvent(
                AuditEventEntity(
                    orderId = finalEntity.orderId,
                    action = "ORDER_SUBMITTED",
                    actor = "Customer: ${finalEntity.customerName}",
                    details = "Uploaded ${finalEntity.documentName} (${finalEntity.totalDocumentPages} pg). Locked in PENDING_APPROVAL."
                )
            )

            val pendingCount = orderDao.getPendingCount()
            OrderNotificationHelper.notifyNewPendingOrder(
                context = context,
                orderId = finalEntity.orderId,
                customerName = finalEntity.customerName,
                documentName = finalEntity.documentName,
                pendingCount = pendingCount
            )
            finalEntity
        }

    suspend fun approveOrder(orderId: String): Result<PrintOrderEntity> = runCancellableCatching {
        val prefs = preferences.getSnapshot()
        require(isOwnerAuthenticated()) { "Only authenticated owners can approve orders." }

        val current = orderDao.getOrderById(orderId)
            ?: throw IllegalArgumentException("Order $orderId not found.")
        require(current.statusEnum == OrderStatus.PENDING_APPROVAL) {
            "Only PENDING APPROVAL orders can be approved."
        }

        val actorName = resolveOwnerActorName(prefs)
        val now = System.currentTimeMillis()
        val updated = if (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank() && prefs.authToken.isNotBlank()) {
            val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
            val resp = api.approveOrder("Bearer ${prefs.authToken}", orderId)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("Server denied approval (HTTP ${resp.code()}).")
            }
            resp.body()!!.toEntity(existingLocalPath = current.localFilePath)
        } else {
            current.copy(
                status = OrderStatus.APPROVED.apiValue,
                approvedBy = actorName,
                approvedAt = now,
                updatedAt = now,
                syncedWithServer = true
            )
        }

        if (!current.syncedWithServer) {
            firestoreSync.createPendingOrder(current).getOrThrow()
        }
        firestoreSync.approveOrder(orderId, actorName).getOrThrow()
        firestoreSync.recordAuditEvent(
            orderId = orderId,
            action = "ORDER_APPROVED",
            actor = "Owner: $actorName",
            details = "Approved for printing. Document unlocked for Android Print Framework."
        )

        orderDao.upsertOrder(updated)
        auditDao.insertEvent(
            AuditEventEntity(
                orderId = orderId,
                action = "ORDER_APPROVED",
                actor = "Owner: $actorName",
                details = "Approved for printing. Document unlocked for Android Print Framework."
            )
        )
        updated
    }

    suspend fun rejectOrder(orderId: String, reason: String): Result<PrintOrderEntity> = runCancellableCatching {
        val prefs = preferences.getSnapshot()
        require(isOwnerAuthenticated()) { "Only authenticated owners can reject orders." }

        val current = orderDao.getOrderById(orderId)
            ?: throw IllegalArgumentException("Order $orderId not found.")
        require(current.statusEnum == OrderStatus.PENDING_APPROVAL) {
            "Only PENDING APPROVAL orders can be rejected."
        }

        val actorName = resolveOwnerActorName(prefs)
        val cleanReason = reason.trim().ifBlank { "Rejected by shop owner." }
        val now = System.currentTimeMillis()
        val updated = if (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank() && prefs.authToken.isNotBlank()) {
            val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
            val resp = api.rejectOrder("Bearer ${prefs.authToken}", orderId, RejectRequest(cleanReason))
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("Server denied rejection (HTTP ${resp.code()}).")
            }
            resp.body()!!.toEntity(existingLocalPath = current.localFilePath)
        } else {
            current.copy(
                status = OrderStatus.REJECTED.apiValue,
                rejectionReason = cleanReason,
                approvedBy = "",
                approvedAt = null,
                updatedAt = now,
                syncedWithServer = true
            )
        }

        if (!current.syncedWithServer) {
            firestoreSync.createPendingOrder(current).getOrThrow()
        }
        firestoreSync.rejectOrder(orderId, cleanReason).getOrThrow()
        firestoreSync.recordAuditEvent(
            orderId = orderId,
            action = "ORDER_REJECTED",
            actor = "Owner: $actorName",
            details = "Reason: $cleanReason. Printing permanently blocked."
        )

        orderDao.upsertOrder(updated)
        auditDao.insertEvent(
            AuditEventEntity(
                orderId = orderId,
                action = "ORDER_REJECTED",
                actor = "Owner: $actorName",
                details = "Reason: $cleanReason. Printing permanently blocked."
            )
        )
        updated
    }

    suspend fun verifyPrintPermission(orderId: String): Result<PrintOrderEntity> = runCancellableCatching {
        val prefs = preferences.getSnapshot()
        require(isOwnerAuthenticated()) { "Owner authentication required before printing." }
        val order = orderDao.getOrderById(orderId)
            ?: throw IllegalArgumentException("Order $orderId not found.")
        require(order.isPrintable) {
            "Printing blocked: Order $orderId status is ${order.statusEnum.label}."
        }

        if (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank() && prefs.authToken.isNotBlank()) {
            val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
            val payloadResp = api.getPrintPayload("Bearer ${prefs.authToken}", orderId)
            if (!payloadResp.isSuccessful || payloadResp.body()?.printable != true) {
                throw SecurityException("Backend denied print authorization for $orderId (HTTP ${payloadResp.code()}).")
            }
        }
        order
    }

    suspend fun markOrderPrinting(orderId: String): Result<PrintOrderEntity> = runCancellableCatching {
        val order = verifyPrintPermission(orderId).getOrThrow()
        val prefs = preferences.getSnapshot()
        val actorName = resolveOwnerActorName(prefs)
        val now = System.currentTimeMillis()
        val updated = if (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank() && prefs.authToken.isNotBlank()) {
            val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
            val resp = api.updateOrderStatus(
                "Bearer ${prefs.authToken}",
                orderId,
                StatusUpdateRequest(OrderStatus.PRINTING.apiValue)
            )
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("Could not update order status to Printing.")
            }
            resp.body()!!.toEntity(existingLocalPath = order.localFilePath)
        } else {
            order.copy(
                status = OrderStatus.PRINTING.apiValue,
                printedAt = now,
                updatedAt = now,
                syncedWithServer = true
            )
        }

        if (order.statusEnum == OrderStatus.APPROVED) {
            firestoreSync.markPrinting(orderId).getOrThrow()
        }
        firestoreSync.recordAuditEvent(
            orderId = orderId,
            action = "PRINT_SENT_TO_SPOOLER",
            actor = "Owner: $actorName",
            details = "Opened Android Print Framework dialog for approved document."
        )

        orderDao.upsertOrder(updated)
        auditDao.insertEvent(
            AuditEventEntity(
                orderId = orderId,
                action = "PRINT_SENT_TO_SPOOLER",
                actor = "Owner: $actorName",
                details = "Opened Android Print Framework dialog for approved document."
            )
        )
        updated
    }

    suspend fun markOrderCompleted(orderId: String): Result<PrintOrderEntity> = runCancellableCatching {
        val prefs = preferences.getSnapshot()
        require(isOwnerAuthenticated()) { "Only authenticated owners can complete orders." }
        val order = orderDao.getOrderById(orderId)
            ?: throw IllegalArgumentException("Order $orderId not found.")
        require(order.statusEnum == OrderStatus.APPROVED || order.statusEnum == OrderStatus.PRINTING) {
            "Only approved or printing orders can be marked Completed."
        }
        val actorName = resolveOwnerActorName(prefs)
        val now = System.currentTimeMillis()
        val updated = if (prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank() && prefs.authToken.isNotBlank()) {
            val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
            val resp = api.updateOrderStatus(
                "Bearer ${prefs.authToken}",
                orderId,
                StatusUpdateRequest(OrderStatus.COMPLETED.apiValue)
            )
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("Could not mark order Completed on server.")
            }
            resp.body()!!.toEntity(existingLocalPath = order.localFilePath)
        } else {
            order.copy(
                status = OrderStatus.COMPLETED.apiValue,
                completedAt = now,
                updatedAt = now,
                syncedWithServer = true
            )
        }

        firestoreSync.markCompleted(orderId).getOrThrow()
        firestoreSync.recordAuditEvent(
            orderId = orderId,
            action = "ORDER_COMPLETED",
            actor = "Owner: $actorName",
            details = "Order marked Completed and ready for customer pickup."
        )

        orderDao.upsertOrder(updated)
        auditDao.insertEvent(
            AuditEventEntity(
                orderId = orderId,
                action = "ORDER_COMPLETED",
                actor = "Owner: $actorName",
                details = "Order marked Completed and ready for customer pickup."
            )
        )
        updated
    }

    suspend fun syncFromBackend(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val prefs = preferences.getSnapshot()
            if (!prefs.isServerAuthenticated || prefs.backendBaseUrl.isBlank() || prefs.authToken.isBlank()) {
                return@runCatching 0
            }
            val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
            val bearer = "Bearer ${prefs.authToken}"
            val shopsResp = api.listShops(bearer)
            if (shopsResp.isSuccessful) {
                shopsResp.body()?.let { list ->
                    shopDao.upsertShops(list.map { ShopEntity(it.shopId, it.name, it.address, it.phone) })
                }
            }
            val ordersResp = api.listOrders(bearer)
            if (!ordersResp.isSuccessful || ordersResp.body() == null) {
                throw IllegalStateException("Failed to fetch orders (HTTP ${ordersResp.code()}).")
            }
            var newPendingAlerts = 0
            val incoming = ordersResp.body()!!.orders
            incoming.forEach { dto ->
                val existing = orderDao.getOrderById(dto.orderId)
                if (existing == null && dto.status == OrderStatus.PENDING_APPROVAL.apiValue) {
                    newPendingAlerts++
                    OrderNotificationHelper.notifyNewPendingOrder(
                        context = context,
                        orderId = dto.orderId,
                        customerName = dto.customerName,
                        documentName = dto.documentName,
                        pendingCount = ordersResp.body()!!.pendingCount
                    )
                }
                orderDao.upsertOrder(dto.toEntity(existingLocalPath = existing?.localFilePath.orEmpty()))
            }
            newPendingAlerts
        }
    }

    suspend fun ensureDocumentDownloaded(orderId: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val order = orderDao.getOrderById(orderId)
                ?: throw IllegalArgumentException("Order $orderId not found.")
            val localFile = File(order.localFilePath)
            if (order.localFilePath.isNotBlank() && localFile.exists()) {
                return@runCatching localFile
            }
            val prefs = preferences.getSnapshot()
            require(prefs.isServerAuthenticated && prefs.backendBaseUrl.isNotBlank() && prefs.authToken.isNotBlank()) {
                "Local document file is missing and no backend server is connected."
            }
            val api = ShyamPrintApiService.create(prefs.backendBaseUrl)
            val resp = api.downloadDocument("Bearer ${prefs.authToken}", orderId)
            if (!resp.isSuccessful || resp.body() == null) {
                throw IllegalStateException("Server denied document download (HTTP ${resp.code()}).")
            }
            val bytes = resp.body()!!.bytes()
            val saved = DocumentStorageHelper.saveStreamToVault(
                context = context,
                orderId = orderId,
                fileName = order.documentName,
                bytes = bytes
            )
            orderDao.upsertOrder(order.copy(localFilePath = saved.absolutePath))
            saved
        }
    }

    suspend fun updatePricing(pricing: PricingConfig) {
        preferences.updatePricing(pricing)
    }

    private fun generateOrderId(): String {
        val stamp = SimpleDateFormat("yyMMdd", Locale.US).format(Date())
        val suffix = UUID.randomUUID().toString().replace("-", "").take(5).uppercase()
        return "SP-$stamp-$suffix"
    }

    private fun OrderDto.toEntity(existingLocalPath: String): PrintOrderEntity {
        return PrintOrderEntity(
            orderId = orderId,
            shopId = shopId,
            customerName = customerName,
            customerPhone = customerPhone,
            documentName = documentName,
            mimeType = mimeType,
            fileSizeBytes = fileSizeBytes,
            fileSha256 = fileSha256,
            localFilePath = existingLocalPath,
            totalDocumentPages = totalDocumentPages,
            copies = copies,
            quantity = quantity,
            pageSelectionMode = pageSelectionMode,
            customPageRange = customPageRange,
            colorMode = colorMode,
            paperSize = paperSize,
            duplexMode = duplexMode,
            orientation = orientation,
            specialInstructions = specialInstructions,
            estimatedAmount = estimatedAmount,
            status = status,
            rejectionReason = rejectionReason,
            approvedBy = approvedBy,
            approvedAt = approvedAt,
            printedAt = printedAt,
            completedAt = completedAt,
            createdAt = createdAt,
            updatedAt = updatedAt,
            syncedWithServer = true
        )
    }
}
