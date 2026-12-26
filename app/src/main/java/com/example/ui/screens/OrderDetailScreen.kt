package com.example.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.TaskAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.AuditEventEntity
import com.example.data.model.OrderStatus
import com.example.data.model.PrintOrderEntity
import com.example.ui.components.ApprovalWorkflowStepper
import com.example.ui.components.DocumentPreviewCard
import com.example.ui.components.OrderStatusBadge
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.StatusApprovedFg
import com.example.ui.theme.StatusCompletedFg
import com.example.ui.theme.StatusPendingBg
import com.example.ui.theme.StatusPendingFg
import com.example.ui.theme.StatusRejectedBg
import com.example.ui.theme.StatusRejectedFg
import com.example.util.DocumentStorageHelper
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun OrderDetailScreen(
    order: PrintOrderEntity?,
    auditEvents: List<AuditEventEntity>,
    isBusy: Boolean,
    onApprove: (String) -> Unit,
    onReject: (String, String) -> Unit,
    onPrint: (PrintOrderEntity) -> Unit,
    onMarkCompleted: (String) -> Unit,
    onDownloadToUri: (String, Uri) -> Unit,
    onBack: () -> Unit
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    var showRejectDialog by remember { mutableStateOf(false) }
    var rejectReason by remember { mutableStateOf("") }

    val saveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(order?.mimeType ?: "application/octet-stream")
    ) { destUri ->
        if (destUri != null && order != null) {
            onDownloadToUri(order.orderId, destUri)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("detail_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = order?.orderId ?: "Order Details",
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = order?.documentName ?: "Loading order...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                order?.let { OrderStatusBadge(status = it.statusEnum) }
            }

            if (order == null) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Order not found.", style = MaterialTheme.typography.bodyLarge)
                }
            } else {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Workflow Stepper
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ApprovalWorkflowStepper(status = order.statusEnum)
                            if (order.statusEnum == OrderStatus.PENDING_APPROVAL) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = StatusPendingBg
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = null,
                                            tint = StatusPendingFg,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Printing locked until you inspect and tap Approve Order.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StatusPendingFg
                                        )
                                    }
                                }
                            } else if (order.statusEnum == OrderStatus.REJECTED) {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = StatusRejectedBg
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Cancel,
                                            contentDescription = null,
                                            tint = StatusRejectedFg,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "Rejected: ${order.rejectionReason.ifBlank { "No reason provided." }} Printing permanently blocked.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = StatusRejectedFg
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Customer Info Card
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text("Customer", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(order.customerName, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = order.customerPhone,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${order.customerPhone}"))
                                        runCatching { context.startActivity(intent) }
                                    },
                                    modifier = Modifier.testTag("call_customer_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Phone,
                                        contentDescription = "Call customer",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Estimated Amount", style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = "₹${"%.2f".format(order.estimatedAmount)}",
                                    style = MaterialTheme.typography.titleLarge.copy(fontFamily = JetBrainsMonoFamily),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            if (order.approvedBy.isNotBlank()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VerifiedUser,
                                        contentDescription = null,
                                        tint = StatusApprovedFg,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Approved by ${order.approvedBy}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = StatusApprovedFg
                                    )
                                }
                            }
                        }
                    }

                    // Live Document Preview
                    DocumentPreviewCard(
                        localFilePath = order.localFilePath,
                        mimeType = order.mimeType,
                        documentName = order.documentName,
                        totalPages = order.totalDocumentPages
                    )

                    // Print Configuration Details
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Selected Print Options", style = MaterialTheme.typography.titleSmall)
                            DetailRow("Document Size", DocumentStorageHelper.formatBytes(order.fileSizeBytes))
                            DetailRow("Total Pages", "${order.totalDocumentPages}")
                            DetailRow(
                                "Page Selection",
                                if (order.customPageRange.isNotBlank()) "${order.pageSelectionEnum.label}: ${order.customPageRange}" else order.pageSelectionEnum.label
                            )
                            DetailRow("Copies × Quantity", "${order.copies} × ${order.quantity} (${order.totalImpressions} impressions)")
                            DetailRow("Colour Mode", order.colorModeEnum.label)
                            DetailRow("Paper Size", order.paperSizeEnum.label)
                            DetailRow("Sides", order.duplexModeEnum.label)
                            DetailRow("Orientation", order.orientationEnum.label)
                            DetailRow("SHA-256 Digest", order.fileSha256.take(18) + "…", mono = true)
                            if (order.specialInstructions.isNotBlank()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text("Special Instructions", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                Text(order.specialInstructions, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    // Owner Action Controls
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("Owner Controls", style = MaterialTheme.typography.titleSmall)

                            if (order.statusEnum == OrderStatus.PENDING_APPROVAL) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { showRejectDialog = true },
                                        enabled = !isBusy,
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusRejectedFg),
                                        border = BorderStroke(1.dp, StatusRejectedFg.copy(alpha = 0.6f)),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .testTag("reject_order_button")
                                    ) {
                                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Reject")
                                    }
                                    Button(
                                        onClick = { onApprove(order.orderId) },
                                        enabled = !isBusy,
                                        colors = ButtonDefaults.buttonColors(containerColor = StatusApprovedFg),
                                        shape = RoundedCornerShape(14.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(50.dp)
                                            .testTag("approve_order_button")
                                    ) {
                                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.size(6.dp))
                                        Text("Approve")
                                    }
                                }
                            }

                            // Print button strictly gated!
                            Button(
                                onClick = { onPrint(order) },
                                enabled = order.isPrintable && !isBusy,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(52.dp)
                                    .testTag("print_approved_button")
                            ) {
                                Icon(
                                    imageVector = if (order.isPrintable) Icons.Rounded.Print else Icons.Rounded.Lock,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.size(8.dp))
                                Text(
                                    text = if (order.isPrintable) {
                                        "Print Approved Document"
                                    } else {
                                        "Print Locked (Approval Required)"
                                    }
                                )
                            }

                            if (order.statusEnum == OrderStatus.APPROVED || order.statusEnum == OrderStatus.PRINTING) {
                                Button(
                                    onClick = { onMarkCompleted(order.orderId) },
                                    enabled = !isBusy,
                                    colors = ButtonDefaults.buttonColors(containerColor = StatusCompletedFg),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("mark_completed_button")
                                ) {
                                    Icon(Icons.Rounded.TaskAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.size(6.dp))
                                    Text("Mark Order Completed")
                                }
                            }

                            OutlinedButton(
                                onClick = { saveLauncher.launch(order.documentName) },
                                enabled = !isBusy,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("download_document_button")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.size(6.dp))
                                Text("Download Document")
                            }

                            Text(
                                text = stringResource(R.string.print_service_note),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Audit Trail
                    if (auditEvents.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text("Approval Audit Log", style = MaterialTheme.typography.titleSmall)
                                }
                                auditEvents.forEach { event ->
                                    val stamp = remember(event.timestamp) {
                                        SimpleDateFormat("dd MMM, hh:mm:ss a", Locale.getDefault())
                                            .format(Date(event.timestamp))
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                        verticalAlignment = Alignment.Top
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .padding(top = 5.dp)
                                                .size(8.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = event.action.replace("_", " "),
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(event.details, style = MaterialTheme.typography.bodySmall)
                                            Text(
                                                text = "${event.actor} • $stamp",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(18.dp))
                }
            }
        }
    }

    if (showRejectDialog && order != null) {
        AlertDialog(
            onDismissRequest = { showRejectDialog = false },
            title = { Text("Reject Order ${order.orderId}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Rejected orders are permanently blocked from printing.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = rejectReason,
                        onValueChange = { rejectReason = it },
                        label = { Text("Reason (optional)") },
                        placeholder = { Text("e.g., Unreadable file or wrong size") },
                        singleLine = false,
                        maxLines = 3,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("reject_reason_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRejectDialog = false
                        onReject(order.orderId, rejectReason)
                        rejectReason = ""
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = StatusRejectedFg),
                    modifier = Modifier.testTag("confirm_reject_button")
                ) {
                    Text("Reject Order", color = Color.White)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRejectDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DetailRow(label: String, value: String, mono: Boolean = false) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f)
        )
        Text(
            text = value,
            style = if (mono) {
                MaterialTheme.typography.labelSmall
            } else {
                MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
            },
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.55f)
        )
    }
}
