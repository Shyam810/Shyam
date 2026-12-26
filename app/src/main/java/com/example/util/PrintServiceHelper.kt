package com.example.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import com.example.data.model.ColorMode
import com.example.data.model.DuplexMode
import com.example.data.model.PageRangeParser
import com.example.data.model.PaperSize
import com.example.data.model.PrintOrderEntity
import com.example.data.model.PrintOrientation
import java.io.File
import java.io.FileOutputStream

/**
 * Integrates strictly with the native Android Print Framework (PrintManager).
 * Supports Epson, Canon, HP, Brother, and Mopria print services via Android spooler.
 *
 * SECURITY INVARIANT: Never prints unless the owner is authenticated AND the order
 * status is APPROVED or PRINTING with valid approval metadata.
 */
object PrintServiceHelper {

    fun startApprovedOrderPrint(
        context: Context,
        order: PrintOrderEntity,
        isOwnerAuthenticated: Boolean,
        onPrintStarted: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (!isOwnerAuthenticated) {
            onError("Only authenticated owners can print documents.")
            return
        }
        if (!order.isPrintable) {
            onError("Order ${order.orderId} must be APPROVED by an owner before printing.")
            return
        }
        val file = File(order.localFilePath)
        if (!file.exists()) {
            onError("Document file is missing. Tap Download Document first.")
            return
        }

        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (printManager == null) {
            onError("Android Print Service is unavailable on this device.")
            return
        }

        val mediaSize = resolveMediaSize(order.paperSizeEnum, order.orientationEnum)
        val colorMode = if (order.colorModeEnum == ColorMode.COLOUR) {
            PrintAttributes.COLOR_MODE_COLOR
        } else {
            PrintAttributes.COLOR_MODE_MONOCHROME
        }
        val duplexMode = if (order.duplexModeEnum == DuplexMode.DOUBLE_SIDED) {
            PrintAttributes.DUPLEX_MODE_LONG_EDGE
        } else {
            PrintAttributes.DUPLEX_MODE_NONE
        }

        val attributes = PrintAttributes.Builder()
            .setMediaSize(mediaSize)
            .setColorMode(colorMode)
            .setDuplexMode(duplexMode)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()

        val selectedPages = PageRangeParser.resolvePages(
            totalPages = order.totalDocumentPages.coerceAtLeast(1),
            mode = order.pageSelectionEnum,
            customRange = order.customPageRange
        )

        val jobName = "ShyamPrint_${order.orderId}_${order.documentName}"
        val adapter = ShyamPrintDocumentAdapter(
            context = context,
            file = file,
            order = order,
            selectedOneBasedPages = selectedPages,
            onError = onError
        )

        try {
            printManager.print(jobName, adapter, attributes)
            onPrintStarted()
        } catch (e: Exception) {
            onError(e.message ?: "Unable to launch system print service.")
        }
    }

    private fun resolveMediaSize(
        paperSize: PaperSize,
        orientation: PrintOrientation
    ): PrintAttributes.MediaSize {
        val base = when (paperSize) {
            PaperSize.A4 -> PrintAttributes.MediaSize.ISO_A4
            PaperSize.A3 -> PrintAttributes.MediaSize.ISO_A3
            PaperSize.LETTER -> PrintAttributes.MediaSize.NA_LETTER
            PaperSize.LEGAL -> PrintAttributes.MediaSize.NA_LEGAL
        }
        return if (orientation == PrintOrientation.LANDSCAPE) base.asLandscape() else base.asPortrait()
    }
}

private class ShyamPrintDocumentAdapter(
    private val context: Context,
    private val file: File,
    private val order: PrintOrderEntity,
    private val selectedOneBasedPages: List<Int>,
    private val onError: (String) -> Unit
) : PrintDocumentAdapter() {

    private var activeAttributes: PrintAttributes? = null
    private var totalOutputPages: Int = 1

    override fun onLayout(
        oldAttributes: PrintAttributes?,
        newAttributes: PrintAttributes,
        cancellationSignal: CancellationSignal?,
        callback: LayoutResultCallback,
        extras: Bundle?
    ) {
        if (cancellationSignal?.isCanceled == true) {
            callback.onLayoutCancelled()
            return
        }
        activeAttributes = newAttributes
        val totalCopies = (order.copies * order.quantity).coerceIn(1, 20)
        val perCopyPages = if (order.mimeType == "application/pdf") {
            selectedOneBasedPages.size.coerceAtLeast(1)
        } else {
            1
        }
        totalOutputPages = (perCopyPages * totalCopies).coerceAtLeast(1)

        val info = PrintDocumentInfo.Builder("ShyamPrint_${order.orderId}_${order.documentName}")
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
            .setPageCount(totalOutputPages)
            .build()
        callback.onLayoutFinished(info, oldAttributes != newAttributes)
    }

    override fun onWrite(
        pages: Array<out PageRange>?,
        destination: ParcelFileDescriptor,
        cancellationSignal: CancellationSignal?,
        callback: WriteResultCallback
    ) {
        val attrs = activeAttributes ?: PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()

        var pdfDocument: PrintedPdfDocument? = null
        try {
            pdfDocument = PrintedPdfDocument(context, attrs)
            val isMonochrome = order.colorModeEnum == ColorMode.BLACK_AND_WHITE
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                if (isMonochrome) {
                    val cm = ColorMatrix().apply { setSaturation(0f) }
                    colorFilter = ColorMatrixColorFilter(cm)
                }
            }

            val totalCopies = (order.copies * order.quantity).coerceIn(1, 20)
            var outputPageIndex = 0

            if (order.mimeType == "application/pdf") {
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val docPageCount = renderer.pageCount.coerceAtLeast(1)
                        val validPages = selectedOneBasedPages
                            .map { (it - 1).coerceIn(0, docPageCount - 1) }
                            .ifEmpty { listOf(0) }

                        for (copy in 0 until totalCopies) {
                            for (pdfIdx in validPages) {
                                if (cancellationSignal?.isCanceled == true) {
                                    callback.onWriteCancelled()
                                    return
                                }
                                val page = pdfDocument.startPage(outputPageIndex++)
                                val canvas = page.canvas
                                canvas.drawColor(android.graphics.Color.WHITE)
                                renderer.openPage(pdfIdx).use { srcPage ->
                                    val renderW = (srcPage.width * 2).coerceIn(600, 1800)
                                    val renderH = (srcPage.height * 2).coerceIn(800, 2500)
                                    val bmp = Bitmap.createBitmap(renderW, renderH, Bitmap.Config.ARGB_8888)
                                    bmp.eraseColor(android.graphics.Color.WHITE)
                                    srcPage.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                                    val destRect = fitInside(
                                        srcW = bmp.width.toFloat(),
                                        srcH = bmp.height.toFloat(),
                                        dstW = canvas.width.toFloat(),
                                        dstH = canvas.height.toFloat()
                                    )
                                    canvas.drawBitmap(bmp, null, destRect, paint)
                                    bmp.recycle()
                                }
                                pdfDocument.finishPage(page)
                            }
                        }
                    }
                }
            } else {
                val bmp = BitmapFactory.decodeFile(file.absolutePath)
                    ?: throw IllegalStateException("Failed to decode image for printing.")
                for (copy in 0 until totalCopies) {
                    if (cancellationSignal?.isCanceled == true) {
                        bmp.recycle()
                        callback.onWriteCancelled()
                        return
                    }
                    val page = pdfDocument.startPage(outputPageIndex++)
                    val canvas = page.canvas
                    canvas.drawColor(android.graphics.Color.WHITE)
                    val destRect = fitInside(
                        srcW = bmp.width.toFloat(),
                        srcH = bmp.height.toFloat(),
                        dstW = canvas.width.toFloat(),
                        dstH = canvas.height.toFloat()
                    )
                    canvas.drawBitmap(bmp, null, destRect, paint)
                    pdfDocument.finishPage(page)
                }
                bmp.recycle()
            }

            FileOutputStream(destination.fileDescriptor).use { out ->
                pdfDocument.writeTo(out)
            }
            callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        } catch (e: Exception) {
            val msg = e.message ?: "Error preparing document for print."
            onError(msg)
            callback.onWriteFailed(msg)
        } finally {
            pdfDocument?.close()
        }
    }

    private fun fitInside(srcW: Float, srcH: Float, dstW: Float, dstH: Float): RectF {
        val margin = 16f
        val availW = (dstW - margin * 2f).coerceAtLeast(1f)
        val availH = (dstH - margin * 2f).coerceAtLeast(1f)
        val scale = minOf(availW / srcW.coerceAtLeast(1f), availH / srcH.coerceAtLeast(1f))
        val drawW = srcW * scale
        val drawH = srcH * scale
        val left = (dstW - drawW) / 2f
        val top = (dstH - drawH) / 2f
        return RectF(left, top, left + drawW, top + drawH)
    }
}
