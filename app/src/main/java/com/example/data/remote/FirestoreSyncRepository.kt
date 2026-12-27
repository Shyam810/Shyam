package com.example.data.remote

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.example.data.model.AuditEventEntity
import com.example.data.model.OrderStatus
import com.example.data.model.PrintOrderEntity
import com.example.data.model.ShopEntity
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

@Keep
@IgnoreExtraProperties
data class FirestoreShop(
    val userId: String = "",
    val shopId: String = "",
    val name: String = "",
    val address: String = "",
    val phone: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreOrder(
    val userId: String = "",
    val orderId: String = "",
    val shopId: String = "",
    val customerName: String = "",
    val customerPhone: String = "",
    val documentName: String = "",
    val mimeType: String = "application/pdf",
    val fileSizeBytes: Long = 0L,
    val fileSha256: String = "",
    val totalDocumentPages: Long = 1L,
    val copies: Long = 1L,
    val quantity: Long = 1L,
    val pageSelectionMode: String = "ALL",
    val customPageRange: String = "",
    val colorMode: String = "BW",
    val paperSize: String = "A4",
    val duplexMode: String = "SINGLE",
    val orientation: String = "PORTRAIT",
    val specialInstructions: String = "",
    val estimatedAmount: Double = 0.0,
    val status: String = "PENDING_APPROVAL",
    val rejectionReason: String = "",
    val approvedBy: String = "",
    @ServerTimestamp val approvedAt: Timestamp? = null,
    @ServerTimestamp val printedAt: Timestamp? = null,
    @ServerTimestamp val completedAt: Timestamp? = null,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FirestoreAuditEvent(
    val userId: String = "",
    val orderId: String = "",
    val action: String = "",
    val actor: String = "",
    val details: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)

class FirestoreSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("Owner must sign in with Google before syncing with Cloud Firestore.")
        }
        return uid
    }

    private fun userDoc(uid: String) = db.collection("users").document(uid)

    suspend fun ensureOwnerProfile(displayName: String, email: String, shopName: String): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid)
            docPath = ref.path
            val snap = ref.get().await()
            val safeName = displayName.trim().ifBlank { "ShyamPrint Owner" }.take(100)
            val safeEmail = email.trim().ifBlank { "owner@shyamprint.app" }.take(160)
            val safeShop = shopName.trim().ifBlank { "ShyamPrint Main Studio" }.take(120)

            if (!snap.exists()) {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "email" to safeEmail,
                        "shopName" to safeShop,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.update(
                    mapOf(
                        "displayName" to safeName,
                        "email" to safeEmail,
                        "shopName" to safeShop,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    fun observeOrders(userId: String): Flow<List<FirestoreOrder>> = flow {
        require(userId.isNotBlank()) { "Authenticated owner UID required." }
        val path = "users/$userId/orders"
        emitAll(
            userDoc(userId).collection("orders")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FirestoreOrder::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: (error as? Exception)
                    if (rootError != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(rootError, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeShops(userId: String): Flow<List<FirestoreShop>> = flow {
        require(userId.isNotBlank()) { "Authenticated owner UID required." }
        val path = "users/$userId/shops"
        emitAll(
            userDoc(userId).collection("shops")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FirestoreShop::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: (error as? Exception)
                    if (rootError != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(rootError, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun upsertShop(shop: ShopEntity): Result<Unit> {
        var docPath = "users/unauthenticated/shops/${shop.shopId}"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("shops").document(shop.shopId)
            docPath = ref.path
            val existing = ref.get().await()
            if (!existing.exists()) {
                ref.set(
                    mapOf(
                        "userId" to uid,
                        "shopId" to shop.shopId,
                        "name" to shop.name.trim().take(120),
                        "address" to shop.address.trim().take(240),
                        "phone" to shop.phone.trim().take(30),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                ref.update(
                    mapOf(
                        "name" to shop.name.trim().take(120),
                        "address" to shop.address.trim().take(240),
                        "phone" to shop.phone.trim().take(30),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createPendingOrder(order: PrintOrderEntity): Result<Unit> {
        var docPath = "users/unauthenticated/orders/${order.orderId}"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("orders").document(order.orderId)
            docPath = ref.path
            // Exact 25-key schema matching firestore.rules; always forces PENDING_APPROVAL!
            val payload = mapOf(
                "userId" to uid,
                "orderId" to order.orderId,
                "shopId" to order.shopId,
                "customerName" to order.customerName.trim().take(100),
                "customerPhone" to order.customerPhone.trim().take(30),
                "documentName" to order.documentName.trim().take(140),
                "mimeType" to order.mimeType,
                "fileSizeBytes" to order.fileSizeBytes.coerceIn(1L, 26_214_400L),
                "fileSha256" to order.fileSha256.take(128),
                "totalDocumentPages" to order.totalDocumentPages.coerceIn(1, 5000).toLong(),
                "copies" to order.copies.coerceIn(1, 50).toLong(),
                "quantity" to order.quantity.coerceIn(1, 50).toLong(),
                "pageSelectionMode" to order.pageSelectionMode,
                "customPageRange" to order.customPageRange.trim().take(120),
                "colorMode" to order.colorMode,
                "paperSize" to order.paperSize,
                "duplexMode" to order.duplexMode,
                "orientation" to order.orientation,
                "specialInstructions" to order.specialInstructions.trim().take(500),
                "estimatedAmount" to order.estimatedAmount.coerceIn(0.0, 1_000_000.0),
                "status" to OrderStatus.PENDING_APPROVAL.apiValue,
                "rejectionReason" to "",
                "approvedBy" to "",
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            ref.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun approveOrder(orderId: String, ownerName: String): Result<Unit> {
        var docPath = "users/unauthenticated/orders/$orderId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("orders").document(orderId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "status" to OrderStatus.APPROVED.apiValue,
                    "approvedBy" to ownerName.trim().ifBlank { "Owner" }.take(120),
                    "approvedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun rejectOrder(orderId: String, reason: String): Result<Unit> {
        var docPath = "users/unauthenticated/orders/$orderId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("orders").document(orderId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "status" to OrderStatus.REJECTED.apiValue,
                    "rejectionReason" to reason.trim().ifBlank { "Rejected by owner." }.take(300),
                    "approvedBy" to "",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markPrinting(orderId: String): Result<Unit> {
        var docPath = "users/unauthenticated/orders/$orderId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("orders").document(orderId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "status" to OrderStatus.PRINTING.apiValue,
                    "printedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun markCompleted(orderId: String): Result<Unit> {
        var docPath = "users/unauthenticated/orders/$orderId"
        return try {
            val uid = requireUserId()
            val ref = userDoc(uid).collection("orders").document(orderId)
            docPath = ref.path
            ref.update(
                mapOf(
                    "status" to OrderStatus.COMPLETED.apiValue,
                    "completedAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordAuditEvent(orderId: String, action: String, actor: String, details: String): Result<Unit> {
        var docPath = "users/unauthenticated/audit_events"
        return try {
            val uid = requireUserId()
            val eventId = "EVT-${UUID.randomUUID().toString().replace("-", "").take(16)}"
            val ref = userDoc(uid).collection("audit_events").document(eventId)
            docPath = ref.path
            ref.set(
                mapOf(
                    "userId" to uid,
                    "orderId" to orderId,
                    "action" to action.trim().take(80),
                    "actor" to actor.trim().take(120),
                    "details" to details.trim().take(500),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    fun FirestoreOrder.toEntity(existingLocalPath: String): PrintOrderEntity {
        val now = System.currentTimeMillis()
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
            totalDocumentPages = totalDocumentPages.toInt().coerceAtLeast(1),
            copies = copies.toInt().coerceIn(1, 50),
            quantity = quantity.toInt().coerceIn(1, 50),
            pageSelectionMode = pageSelectionMode,
            customPageRange = customPageRange,
            colorMode = colorMode,
            paperSize = paperSize,
            duplexMode = duplexMode,
            orientation = orientation,
            specialInstructions = specialInstructions,
            estimatedAmount = estimatedAmount,
            status = OrderStatus.fromApi(status).apiValue,
            rejectionReason = rejectionReason,
            approvedBy = approvedBy,
            approvedAt = approvedAt?.toDate()?.time,
            printedAt = printedAt?.toDate()?.time,
            completedAt = completedAt?.toDate()?.time,
            createdAt = createdAt?.toDate()?.time ?: now,
            updatedAt = updatedAt?.toDate()?.time ?: now,
            syncedWithServer = true
        )
    }

    fun FirestoreShop.toEntity(): ShopEntity {
        return ShopEntity(
            shopId = shopId,
            name = name,
            address = address,
            phone = phone,
            createdAt = createdAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }

    @Suppress("unused")
    fun FirestoreAuditEvent.toEntity(): AuditEventEntity {
        return AuditEventEntity(
            orderId = orderId,
            action = action,
            actor = actor,
            details = details,
            timestamp = createdAt?.toDate()?.time ?: System.currentTimeMillis()
        )
    }
}
