package com.example.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddBusiness
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.DailySummary
import com.example.data.model.OrderStatus
import com.example.data.model.PrintOrderEntity
import com.example.data.model.ShopEntity
import com.example.ui.components.OrderListCard
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LavenderPrimary
import com.example.ui.theme.StatusApprovedFg
import com.example.ui.theme.StatusCompletedFg
import com.example.ui.theme.StatusPendingFg
import com.example.ui.theme.StatusRejectedFg
import com.example.util.QrCodeGenerator

@Composable
fun HistoryScreen(
    orders: List<PrintOrderEntity>,
    summary: DailySummary,
    onOrderClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) } // 0=All, 1=Completed, 2=Rejected
    var query by remember { mutableStateOf("") }

    val visibleOrders = remember(orders, selectedTab, query) {
        val q = query.trim().lowercase()
        orders.filter { order ->
            val matchTab = when (selectedTab) {
                1 -> order.statusEnum == OrderStatus.COMPLETED
                2 -> order.statusEnum == OrderStatus.REJECTED
                else -> true
            }
            val matchQ = q.isEmpty() ||
                order.orderId.lowercase().contains(q) ||
                order.customerName.lowercase().contains(q) ||
                order.customerPhone.lowercase().contains(q) ||
                order.documentName.lowercase().contains(q)
            matchTab && matchQ
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Text(
                    text = "Order History & Summary",
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }

            // Native Canvas Daily Order Breakdown Chart
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Today's Queue Breakdown", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "${summary.totalPagesToday} pages",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        val barItems = listOf(
                            Triple("Pending", summary.pendingCount, StatusPendingFg),
                            Triple("Approved", summary.approvedCount + summary.printingCount, LavenderPrimary),
                            Triple("Done", summary.completedToday, StatusCompletedFg),
                            Triple("Rejected", summary.rejectedToday, StatusRejectedFg)
                        )
                        val maxCount = (barItems.maxOfOrNull { it.second } ?: 1).coerceAtLeast(1)
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(110.dp)
                        ) {
                            val slotWidth = size.width / barItems.size
                            val barW = (slotWidth * 0.48f).coerceAtMost(56.dp.toPx())
                            barItems.forEachIndexed { idx, (_, count, color) ->
                                val barH = ((count.toFloat() / maxCount) * (size.height - 16f))
                                    .coerceAtLeast(if (count > 0) 14f else 6f)
                                val x = idx * slotWidth + (slotWidth - barW) / 2f
                                drawRoundRect(
                                    color = color.copy(alpha = 0.14f),
                                    topLeft = Offset(x, 0f),
                                    size = Size(barW, size.height - 8f),
                                    cornerRadius = CornerRadius(14f, 14f)
                                )
                                drawRoundRect(
                                    color = color,
                                    topLeft = Offset(x, size.height - 8f - barH),
                                    size = Size(barW, barH),
                                    cornerRadius = CornerRadius(14f, 14f)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceAround
                        ) {
                            barItems.forEach { (label, count, color) ->
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(
                                        text = "$count",
                                        style = MaterialTheme.typography.titleSmall.copy(fontFamily = JetBrainsMonoFamily),
                                        color = color
                                    )
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "B&W: ${summary.bwOrdersToday}  •  Colour: ${summary.colorOrdersToday}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "Revenue: ₹${"%.2f".format(summary.revenueToday)}",
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                                color = StatusApprovedFg
                            )
                        }
                    }
                }
            }

            item {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("All (${orders.size})", "Completed", "Rejected").forEachIndexed { idx, label ->
                        SegmentedButton(
                            selected = selectedTab == idx,
                            onClick = { selectedTab = idx },
                            shape = SegmentedButtonDefaults.itemShape(idx, 3),
                            modifier = Modifier.testTag("history_tab_$idx")
                        ) {
                            Text(label, maxLines = 1)
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Filter history by name, phone, or ID") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("history_search_input")
                )
            }

            if (visibleOrders.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = "No orders match this history view yet.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp)
                        )
                    }
                }
            } else {
                items(visibleOrders, key = { it.orderId }) { order ->
                    OrderListCard(order = order, onClick = { onOrderClick(order.orderId) })
                }
            }
            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}

@Composable
fun QrCodeScreen(
    shops: List<ShopEntity>,
    activeShopId: String,
    activeShopName: String,
    customerWebBaseUrl: String,
    onSelectShop: (ShopEntity) -> Unit,
    onCreateShop: (name: String, address: String, phone: String) -> Unit,
    onSaveQrPoster: (destinationUri: Uri, shopName: String, shopId: String, orderUrl: String) -> Unit,
    onOpenCustomerPortal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val orderUrl = remember(customerWebBaseUrl, activeShopId) {
        QrCodeGenerator.buildCustomerOrderUrl(customerWebBaseUrl, activeShopId)
    }
    var qrBitmap by remember(orderUrl) { mutableStateOf<Bitmap?>(null) }
    var showAddShopDialog by remember { mutableStateOf(false) }
    var newShopName by remember { mutableStateOf("") }
    var newShopAddress by remember { mutableStateOf("") }
    var newShopPhone by remember { mutableStateOf("") }

    LaunchedEffect(orderUrl) {
        qrBitmap = QrCodeGenerator.generateQrBitmap(orderUrl, sizePx = 720)
    }

    val savePosterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { destUri ->
        if (destUri != null) {
            onSaveQrPoster(destUri, activeShopName, activeShopId, orderUrl)
        }
    }

    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Shop QR Code",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Customers scan this to open your upload portal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = { showAddShopDialog = true },
                    modifier = Modifier.testTag("add_shop_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AddBusiness,
                        contentDescription = stringResource(R.string.cd_add_shop),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Multi-shop selector
            if (shops.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(shops, key = { it.shopId }) { shop ->
                        FilterChip(
                            selected = shop.shopId == activeShopId,
                            onClick = { onSelectShop(shop) },
                            leadingIcon = {
                                Icon(Icons.Rounded.Storefront, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(shop.name) },
                            modifier = Modifier.testTag("shop_chip_${shop.shopId}")
                        )
                    }
                }
            }

            // QR Poster Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode2,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = activeShopName,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(240.dp)
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (qrBitmap != null) {
                                Image(
                                    bitmap = qrBitmap!!.asImageBitmap(),
                                    contentDescription = stringResource(R.string.cd_qr_code),
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                CircularProgressIndicator()
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "Shop ID: $activeShopId",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }

                    Text(
                        text = orderUrl,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                savePosterLauncher.launch("ShyamPrint_QR_${activeShopId}.png")
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("download_qr_button")
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Download PNG")
                        }
                        OutlinedButton(
                            onClick = {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, "Print at $activeShopName (ShyamPrint)")
                                    putExtra(
                                        Intent.EXTRA_TEXT,
                                        "Upload your document for printing at $activeShopName:\n$orderUrl\n(Shop ID: $activeShopId)"
                                    )
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share Shop QR Link"))
                            },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("share_qr_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Share Link")
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenCustomerPortal,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("qr_test_customer_portal_button")
                    ) {
                        Icon(Icons.Rounded.OpenInBrowser, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Open In-App Customer Order Form")
                    }
                }
            }
        }
    }

    if (showAddShopDialog) {
        AlertDialog(
            onDismissRequest = { showAddShopDialog = false },
            title = { Text("Add New Shop Branch") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = newShopName,
                        onValueChange = { newShopName = it },
                        label = { Text("Shop Name") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("new_shop_name_input")
                    )
                    OutlinedTextField(
                        value = newShopAddress,
                        onValueChange = { newShopAddress = it },
                        label = { Text("Address (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = newShopPhone,
                        onValueChange = { newShopPhone = it },
                        label = { Text("Contact Phone (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newShopName.trim().length >= 2) {
                            onCreateShop(newShopName, newShopAddress, newShopPhone)
                            newShopName = ""
                            newShopAddress = ""
                            newShopPhone = ""
                            showAddShopDialog = false
                        }
                    },
                    modifier = Modifier.testTag("confirm_add_shop_button")
                ) {
                    Text("Create Shop")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddShopDialog = false }) { Text("Cancel") }
            }
        )
    }
}
