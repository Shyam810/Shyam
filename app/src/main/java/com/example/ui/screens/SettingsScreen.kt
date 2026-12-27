package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.AppPreferencesState
import com.example.data.model.PricingConfig
import com.example.ui.components.ApprovalRuleCallout
import com.example.ui.theme.StatusApprovedFg
import com.example.ui.theme.StatusRejectedFg

@Composable
fun SettingsScreen(
    prefs: AppPreferencesState,
    ownerDisplayName: String,
    ownerEmail: String,
    isCloudSynced: Boolean,
    cloudSyncError: String?,
    connectionStatus: String?,
    isSyncing: Boolean,
    onSaveUrls: (backendUrl: String, customerWebUrl: String) -> Unit,
    onTestConnection: (backendUrl: String) -> Unit,
    onSyncNow: () -> Unit,
    onToggleAutoRefresh: (Boolean) -> Unit,
    onSavePricing: (PricingConfig) -> Unit,
    onSignOut: () -> Unit,
    modifier: Modifier = Modifier
) {
    var backendUrl by remember(prefs.backendBaseUrl) { mutableStateOf(prefs.backendBaseUrl) }
    var webUrl by remember(prefs.customerWebUrl) { mutableStateOf(prefs.customerWebUrl) }
    var bwPrice by remember(prefs.pricing.bwPerPage) { mutableStateOf(prefs.pricing.bwPerPage.toString()) }
    var colorPrice by remember(prefs.pricing.colorPerPage) { mutableStateOf(prefs.pricing.colorPerPage.toString()) }
    var duplexDiscount by remember(prefs.pricing.duplexDiscountPercent) {
        mutableStateOf(prefs.pricing.duplexDiscountPercent.toString())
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
            Text(
                text = "Settings & Security",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground
            )

            // Owner Session Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Signed-in Owner (Google)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        ownerDisplayName.ifBlank { prefs.ownerName.ifBlank { "Shop Owner" } },
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        ownerEmail.ifBlank { prefs.ownerEmail },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDone,
                            contentDescription = null,
                            tint = if (isCloudSynced) StatusApprovedFg else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = when {
                                !cloudSyncError.isNullOrBlank() -> "Cloud Firestore sync issue: $cloudSyncError"
                                isCloudSynced -> "Connected to Cloud Firestore (Real-time sync active)"
                                else -> "Connecting to Cloud Firestore..."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = when {
                                !cloudSyncError.isNullOrBlank() -> StatusRejectedFg
                                isCloudSynced -> StatusApprovedFg
                                else -> MaterialTheme.colorScheme.primary
                            }
                        )
                    }
                    if (prefs.isServerAuthenticated) {
                        Text(
                            text = "Also linked to optional Node.js / PostgreSQL Backend",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    OutlinedButton(
                        onClick = onSignOut,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = StatusRejectedFg),
                        border = BorderStroke(1.dp, StatusRejectedFg.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("settings_sign_out_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(8.dp))
                        Text("Sign Out")
                    }
                }
            }

            // Backend & Customer Website URLs
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Optional Backend API & Website", style = MaterialTheme.typography.titleMedium)
                    }
                    OutlinedTextField(
                        value = backendUrl,
                        onValueChange = { backendUrl = it },
                        label = { Text("Node.js Backend API URL") },
                        placeholder = { Text("https://api.yourdomain.com") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_backend_url_input")
                    )
                    OutlinedTextField(
                        value = webUrl,
                        onValueChange = { webUrl = it },
                        label = { Text("Customer Website URL (for QR)") },
                        placeholder = { Text("https://shyamprint.app") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_web_url_input")
                    )
                    if (!connectionStatus.isNullOrBlank()) {
                        Text(
                            text = connectionStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (connectionStatus.startsWith("Error")) StatusRejectedFg else StatusApprovedFg
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onTestConnection(backendUrl) },
                            enabled = !isSyncing && backendUrl.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("test_connection_button")
                        ) {
                            Text("Test API")
                        }
                        Button(
                            onClick = { onSaveUrls(backendUrl, webUrl) },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_urls_button")
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.size(6.dp))
                            Text("Save URLs")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-refresh optional backend", style = MaterialTheme.typography.bodyMedium)
                            Text("Cloud Firestore syncs live; poll custom API every 20s", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(
                            checked = prefs.autoRefreshEnabled,
                            onCheckedChange = onToggleAutoRefresh,
                            modifier = Modifier.testTag("auto_refresh_switch")
                        )
                    }
                    OutlinedButton(
                        onClick = onSyncNow,
                        enabled = !isSyncing,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("sync_now_button")
                    ) {
                        Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Sync Orders Now")
                    }
                }
            }

            // Pricing Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Print Pricing (INR ₹)", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = bwPrice,
                            onValueChange = { bwPrice = it },
                            label = { Text("B&W / page") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pricing_bw_input")
                        )
                        OutlinedTextField(
                            value = colorPrice,
                            onValueChange = { colorPrice = it },
                            label = { Text("Colour / page") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("pricing_color_input")
                        )
                    }
                    OutlinedTextField(
                        value = duplexDiscount,
                        onValueChange = { duplexDiscount = it },
                        label = { Text("Double-sided discount (%)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("pricing_duplex_input")
                    )
                    Button(
                        onClick = {
                            onSavePricing(
                                PricingConfig(
                                    bwPerPage = bwPrice.toDoubleOrNull() ?: 2.0,
                                    colorPerPage = colorPrice.toDoubleOrNull() ?: 10.0,
                                    duplexDiscountPercent = duplexDiscount.toDoubleOrNull() ?: 10.0
                                )
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("save_pricing_button")
                    ) {
                        Text("Save Pricing Rules")
                    }
                }
            }

            // Printer Info Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Print, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Supported Printers", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        text = stringResource(R.string.print_service_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            ApprovalRuleCallout(text = stringResource(R.string.approval_rule_banner))
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
