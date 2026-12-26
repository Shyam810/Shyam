package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CurrencyRupee
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.DailySummary
import com.example.data.model.OrderStatus
import com.example.data.model.PrintOrderEntity
import com.example.ui.components.BrandMarkIcon
import com.example.ui.components.OrderListCard
import com.example.ui.components.SummaryMetricCard
import com.example.ui.theme.LavenderPrimary
import com.example.ui.theme.LavenderPrimaryDeep
import com.example.ui.theme.StatusApprovedBg
import com.example.ui.theme.StatusApprovedFg
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingFg
import com.example.ui.theme.StatusPrintingBg
import com.example.ui.theme.StatusPrintingFg

@Composable
fun OwnerDashboardScreen(
    shopName: String,
    ownerName: String,
    isServerConnected: Boolean,
    orders: List<PrintOrderEntity>,
    summary: DailySummary,
    searchQuery: String,
    activeFilter: OrderStatus?,
    isSyncing: Boolean,
    onSearchChange: (String) -> Unit,
    onSelectFilter: (OrderStatus?) -> Unit,
    onOrderClick: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpenCustomerOrder: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var notificationsGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsGranted = granted
    }

    val emptyPainter = if (LocalInspectionMode.current) painterResource(R.drawable.img_empty_queue) else null

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 840.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Premium Lavender Brand Header
            item {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Transparent
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(LavenderPrimary, LavenderPrimaryDeep)
                                )
                            )
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    BrandMarkIcon(modifier = Modifier.size(42.dp))
                                    Column {
                                        Text(
                                            text = shopName,
                                            style = MaterialTheme.typography.titleLarge,
                                            color = Color.White,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = if (isServerConnected) "Live Backend • $ownerName" else "Local Vault • $ownerName",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.White.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    BadgedBox(
                                        badge = {
                                            if (summary.pendingCount > 0) {
                                                Badge(containerColor = StatusPendingFg, contentColor = Color.White) {
                                                    Text("${summary.pendingCount}")
                                                }
                                            }
                                        }
                                    ) {
                                        IconButton(
                                            onClick = { onSelectFilter(OrderStatus.PENDING_APPROVAL) },
                                            modifier = Modifier.testTag("header_pending_bell")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.NotificationsActive,
                                                contentDescription = stringResource(R.string.cd_notifications),
                                                tint = Color.White
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = onRefresh,
                                        enabled = !isSyncing,
                                        modifier = Modifier.testTag("dashboard_refresh_button")
                                    ) {
                                        if (isSyncing) {
                                            CircularProgressIndicator(
                                                color = Color.White,
                                                strokeWidth = 2.dp,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = stringResource(R.string.cd_refresh),
                                                tint = Color.White
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (summary.pendingCount > 0) {
                                        "${summary.pendingCount} order(s) waiting for your approval"
                                    } else {
                                        "All orders reviewed • Ready for QR submissions"
                                    },
                                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                    color = Color.White.copy(alpha = 0.95f),
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    shape = RoundedCornerShape(50),
                                    color = Color.White.copy(alpha = 0.2f),
                                    onClick = onOpenCustomerOrder,
                                    modifier = Modifier.testTag("dashboard_new_customer_order_button")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.AddCircleOutline,
                                            contentDescription = null,
                                            tint = Color.White,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "New Order",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Optional notification permission banner on Android 13+
            if (!notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                item {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = StatusPendingBg,
                        border = BorderStroke(1.dp, StatusPendingFg.copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.NotificationsActive,
                                contentDescription = null,
                                tint = StatusPendingFg,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = "Enable alerts for new customer orders.",
                                style = MaterialTheme.typography.bodySmall,
                                color = StatusPendingFg,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 10.dp)
                            )
                            TextButton(
                                onClick = {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                },
                                modifier = Modifier.testTag("enable_notifications_button")
                            ) {
                                Text("Enable", color = StatusPendingFg, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Daily Summary KPIs (2x2 clean grid)
            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SummaryMetricCard(
                            title = "Pending Approval",
                            value = "${summary.pendingCount}",
                            icon = Icons.Rounded.HourglassTop,
                            tintColor = StatusPendingFg,
                            containerColor = StatusPendingBg,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricCard(
                            title = "Ready to Print",
                            value = "${summary.approvedCount + summary.printingCount}",
                            icon = Icons.Rounded.Print,
                            tintColor = StatusPrintingFg,
                            containerColor = StatusPrintingBg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SummaryMetricCard(
                            title = "Orders Today",
                            value = "${summary.totalOrdersToday}",
                            icon = Icons.Rounded.ReceiptLong,
                            tintColor = MaterialTheme.colorScheme.primary,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        SummaryMetricCard(
                            title = "Today Revenue",
                            value = "₹${"%.0f".format(summary.revenueToday)}",
                            icon = Icons.Rounded.CurrencyRupee,
                            tintColor = StatusApprovedFg,
                            containerColor = StatusApprovedBg,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Search bar
            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    placeholder = { Text("Search Order ID, name, phone, file...") },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = stringResource(R.string.cd_search))
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchChange("") },
                                modifier = Modifier.testTag("clear_search_button")
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.cd_clear_search))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("dashboard_search_input")
                )
            }

            // Filter Chips
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = activeFilter == null,
                            onClick = { onSelectFilter(null) },
                            label = { Text("All") },
                            modifier = Modifier.testTag("filter_ALL")
                        )
                    }
                    items(OrderStatus.entries) { status ->
                        FilterChip(
                            selected = activeFilter == status,
                            onClick = { onSelectFilter(status) },
                            label = {
                                Text(
                                    if (status == OrderStatus.PENDING_APPROVAL && summary.pendingCount > 0) {
                                        "Pending (${summary.pendingCount})"
                                    } else {
                                        status.label
                                    }
                                )
                            },
                            modifier = Modifier.testTag("filter_${status.apiValue}")
                        )
                    }
                }
            }

            if (orders.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            AsyncImage(
                                model = R.drawable.img_empty_queue,
                                contentDescription = stringResource(R.string.cd_empty_queue),
                                placeholder = emptyPainter,
                                error = emptyPainter,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxWidth(0.72f)
                                    .aspectRatio(4f / 3f)
                                    .clip(RoundedCornerShape(18.dp))
                            )
                            Text(
                                text = if (searchQuery.isNotBlank() || activeFilter != null) {
                                    "No matching orders"
                                } else {
                                    "Print queue is clear"
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Share your Shop QR code with customers or tap New Order above to submit a real PDF/JPG/PNG print order for approval.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(orders, key = { it.orderId }) { order ->
                    OrderListCard(
                        order = order,
                        onClick = { onOrderClick(order.orderId) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(12.dp)) }
        }
    }
}
