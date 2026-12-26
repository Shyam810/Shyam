package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

object QrCodeGenerator {

    fun buildCustomerOrderUrl(webBaseUrl: String, shopId: String): String {
        val cleanBase = webBaseUrl.trim().trimEnd('/').ifBlank { "https://shyamprint.app" }
        val encodedShop = Uri.encode(shopId.trim())
        return "$cleanBase/?shop=$encodedShop"
    }

    suspend fun generateQrBitmap(
        content: String,
        sizePx: Int = 720,
        foregroundColor: Int = Color.parseColor("#231955"),
        backgroundColor: Int = Color.WHITE
    ): Bitmap = withContext(Dispatchers.Default) {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H,
            EncodeHintType.MARGIN to 2,
            EncodeHintType.CHARACTER_SET to "UTF-8"
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix.get(x, y)) foregroundColor else backgroundColor
            }
        }
        bitmap.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        bitmap
    }

    suspend fun generatePrintablePosterPng(
        shopName: String,
        shopId: String,
        orderUrl: String
    ): ByteArray = withContext(Dispatchers.Default) {
        val width = 1080
        val height = 1400
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Crisp lavender-white poster background
        canvas.drawColor(Color.parseColor("#F8F6FF"))

        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(RectF(72f, 80f, width - 72f, height - 80f), 56f, 56f, cardPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#DAD3F3")
            style = Paint.Style.STROKE
            strokeWidth = 4f
        }
        canvas.drawRoundRect(RectF(72f, 80f, width - 72f, height - 80f), 56f, 56f, borderPaint)

        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#655AE4") }
        canvas.drawRoundRect(RectF(72f, 80f, width - 72f, 230f), 56f, 56f, accentPaint)
        canvas.drawRect(RectF(72f, 160f, width - 72f, 230f), accentPaint)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 58f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("ShyamPrint", width / 2f, 175f, brandPaint)

        val shopPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1D1736")
            textSize = 48f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(shopName.take(28), width / 2f, 330f, shopPaint)

        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#5A537A")
            textSize = 32f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Scan to upload & send your print order", width / 2f, 390f, subPaint)

        val qrBitmap = generateQrBitmap(orderUrl, sizePx = 680)
        canvas.drawBitmap(qrBitmap, (width - 680) / 2f, 445f, null)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EDE9FE") }
        canvas.drawRoundRect(RectF(260f, 1155f, width - 260f, 1230f), 36f, 36f, badgePaint)

        val idPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#352873")
            textSize = 32f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Shop ID: $shopId", width / 2f, 1205f, idPaint)

        val notePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#837C9E")
            textSize = 24f
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText("Owner approval required before printing", width / 2f, 1280f, notePaint)

        val stream = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        bitmap.recycle()
        qrBitmap.recycle()
        stream.toByteArray()
    }

    suspend fun savePosterToUri(
        context: Context,
        destinationUri: Uri,
        shopName: String,
        shopId: String,
        orderUrl: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes = generatePrintablePosterPng(shopName, shopId, orderUrl)
            context.contentResolver.openOutputStream(destinationUri)?.use { out ->
                out.write(bytes)
            } ?: throw IllegalStateException("Could not save QR code image.")
        }
    }
}
