package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlin.math.ceil

enum class OrderStatus(val apiValue: String, val label: String) {
    PENDING_APPROVAL("PENDING_APPROVAL", "Pending Approval"),
    APPROVED("APPROVED", "Approved"),
    REJECTED("REJECTED", "Rejected"),
    PRINTING("PRINTING", "Printing"),
    COMPLETED("COMPLETED", "Completed");

    fun canPrint(): Boolean = this == APPROVED || this == PRINTING

    companion object {
        fun fromApi(value: String): OrderStatus =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: PENDING_APPROVAL
    }
}

enum class ColorMode(val apiValue: String, val label: String) {
    BLACK_AND_WHITE("BW", "Black & White"),
    COLOUR("COLOR", "Colour");

    companion object {
        fun fromApi(value: String): ColorMode =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: BLACK_AND_WHITE
    }
}

enum class PaperSize(
    val apiValue: String,
    val label: String,
    val widthMils: Int,
    val heightMils: Int,
    val priceMultiplier: Double
) {
    A4("A4", "A4 (210×297 mm)", 8270, 11690, 1.0),
    A3("A3", "A3 (297×420 mm)", 11690, 16540, 2.0),
    LETTER("LETTER", "Letter (8.5×11 in)", 8500, 11000, 1.0),
    LEGAL("LEGAL", "Legal (8.5×14 in)", 8500, 14000, 1.25);

    companion object {
        fun fromApi(value: String): PaperSize =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: A4
    }
}

enum class PageSelectionMode(val apiValue: String, val label: String) {
    ALL("ALL", "All Pages"),
    ODD("ODD", "Odd Pages"),
    EVEN("EVEN", "Even Pages"),
    CUSTOM("CUSTOM", "Page Range");

    companion object {
        fun fromApi(value: String): PageSelectionMode =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: ALL
    }
}

enum class PrintOrientation(val apiValue: String, val label: String) {
    PORTRAIT("PORTRAIT", "Portrait"),
    LANDSCAPE("LANDSCAPE", "Landscape");

    companion object {
        fun fromApi(value: String): PrintOrientation =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: PORTRAIT
    }
}

enum class DuplexMode(val apiValue: String, val label: String) {
    SINGLE_SIDED("SINGLE", "Single-Sided"),
    DOUBLE_SIDED("DOUBLE", "Double-Sided");

    companion object {
        fun fromApi(value: String): DuplexMode =
            entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) } ?: SINGLE_SIDED
    }
}

data class PricingConfig(
    val bwPerPage: Double = 2.0,
    val colorPerPage: Double = 10.0,
    val duplexDiscountPercent: Double = 10.0,
    val currencySymbol: String = "₹"
)

@Entity(tableName = "shops")
data class ShopEntity(
    @PrimaryKey val shopId: String,
    val name: String,
    val address: String = "",
    val phone: String = "",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "orders")
data class PrintOrderEntity(
    @PrimaryKey val orderId: String,
    val shopId: String,
    val customerName: String,
    val customerPhone: String,
    val documentName: String,
    val mimeType: String,
    val fileSizeBytes: Long,
    val fileSha256: String,
    val localFilePath: String,
    val totalDocumentPages: Int,
    val copies: Int,
    val quantity: Int,
    val pageSelectionMode: String,
    val customPageRange: String,
    val colorMode: String,
    val paperSize: String,
    val duplexMode: String,
    val orientation: String,
    val specialInstructions: String,
    val estimatedAmount: Double,
    val status: String,
    val rejectionReason: String = "",
    val approvedBy: String = "",
    val approvedAt: Long? = null,
    val printedAt: Long? = null,
    val completedAt: Long? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val syncedWithServer: Boolean = false
) {
    val statusEnum: OrderStatus get() = OrderStatus.fromApi(status)
    val colorModeEnum: ColorMode get() = ColorMode.fromApi(colorMode)
    val paperSizeEnum: PaperSize get() = PaperSize.fromApi(paperSize)
    val pageSelectionEnum: PageSelectionMode get() = PageSelectionMode.fromApi(pageSelectionMode)
    val orientationEnum: PrintOrientation get() = PrintOrientation.fromApi(orientation)
    val duplexModeEnum: DuplexMode get() = DuplexMode.fromApi(duplexMode)

    val selectedPagesCount: Int
        get() = PageRangeParser.resolvePages(
            totalPages = totalDocumentPages.coerceAtLeast(1),
            mode = pageSelectionEnum,
            customRange = customPageRange
        ).size.coerceAtLeast(1)

    val totalImpressions: Int
        get() = selectedPagesCount * copies.coerceAtLeast(1) * quantity.coerceAtLeast(1)

    val isPrintable: Boolean
        get() = statusEnum.canPrint() && approvedBy.isNotBlank() && approvedAt != null
}

@Entity(tableName = "audit_events")
data class AuditEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val orderId: String,
    val action: String,
    val actor: String,
    val details: String,
    val timestamp: Long = System.currentTimeMillis()
)

data class DailySummary(
    val totalOrdersToday: Int = 0,
    val pendingCount: Int = 0,
    val approvedCount: Int = 0,
    val printingCount: Int = 0,
    val completedToday: Int = 0,
    val rejectedToday: Int = 0,
    val bwOrdersToday: Int = 0,
    val colorOrdersToday: Int = 0,
    val totalPagesToday: Int = 0,
    val revenueToday: Double = 0.0
)

data class OwnerSession(
    val ownerName: String,
    val ownerEmail: String,
    val shopName: String,
    val authToken: String = "",
    val isServerAuthenticated: Boolean = false
)

object PageRangeParser {
    /**
     * Resolves 1-based page numbers based on total document pages and user selection.
     * Supports formats like "1-3, 5, 7-9".
     */
    fun resolvePages(
        totalPages: Int,
        mode: PageSelectionMode,
        customRange: String
    ): List<Int> {
        val safeTotal = totalPages.coerceAtLeast(1)
        return when (mode) {
            PageSelectionMode.ALL -> (1..safeTotal).toList()
            PageSelectionMode.ODD -> (1..safeTotal).filter { it % 2 == 1 }
            PageSelectionMode.EVEN -> (1..safeTotal).filter { it % 2 == 0 }.ifEmpty { listOf(1) }
            PageSelectionMode.CUSTOM -> {
                if (customRange.isBlank()) return (1..safeTotal).toList()
                val result = sortedSetOf<Int>()
                customRange.split(",").forEach { token ->
                    val trimmed = token.trim()
                    if (trimmed.contains("-")) {
                        val parts = trimmed.split("-").mapNotNull { it.trim().toIntOrNull() }
                        if (parts.size == 2) {
                            val start = parts[0].coerceIn(1, safeTotal)
                            val end = parts[1].coerceIn(1, safeTotal)
                            if (start <= end) {
                                for (p in start..end) result.add(p)
                            } else {
                                for (p in end..start) result.add(p)
                            }
                        }
                    } else {
                        val single = trimmed.toIntOrNull()
                        if (single != null && single in 1..safeTotal) {
                            result.add(single)
                        }
                    }
                }
                if (result.isEmpty()) (1..safeTotal).toList() else result.toList()
            }
        }
    }

    fun isValidCustomRange(customRange: String, totalPages: Int): Boolean {
        if (customRange.isBlank()) return false
        val safeTotal = totalPages.coerceAtLeast(1)
        val tokens = customRange.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return false
        return tokens.all { token ->
            if (token.contains("-")) {
                val parts = token.split("-")
                parts.size == 2 &&
                    parts[0].trim().toIntOrNull()?.let { it in 1..safeTotal } == true &&
                    parts[1].trim().toIntOrNull()?.let { it in 1..safeTotal } == true
            } else {
                token.toIntOrNull()?.let { it in 1..safeTotal } == true
            }
        }
    }
}

object PriceCalculator {
    fun calculate(
        selectedPages: Int,
        copies: Int,
        quantity: Int,
        colorMode: ColorMode,
        paperSize: PaperSize,
        duplexMode: DuplexMode,
        pricing: PricingConfig
    ): Double {
        val baseRate = if (colorMode == ColorMode.COLOUR) pricing.colorPerPage else pricing.bwPerPage
        val effectiveRate = baseRate * paperSize.priceMultiplier
        val impressions = selectedPages.coerceAtLeast(1) *
            copies.coerceAtLeast(1) *
            quantity.coerceAtLeast(1)
        val gross = impressions * effectiveRate
        val finalAmount = if (duplexMode == DuplexMode.DOUBLE_SIDED && selectedPages > 1) {
            gross * (1.0 - (pricing.duplexDiscountPercent / 100.0))
        } else {
            gross
        }
        return ceil(finalAmount * 100.0) / 100.0
    }
}
