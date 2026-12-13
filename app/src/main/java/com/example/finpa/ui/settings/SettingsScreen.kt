package com.example.finpa.ui.settings

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.example.finpa.data.ai.OnDeviceAiStatus
import com.example.finpa.data.local.CreditCardEntity
import com.example.finpa.data.local.MerchantRuleEntity
import com.example.finpa.data.security.UserPasswordProfile
import com.example.finpa.domain.model.BankIssuer
import com.example.finpa.domain.model.FinanceFormatter
import com.example.finpa.ui.SettingsUiState
import com.example.finpa.ui.components.CardPasswordManageDialog
import com.example.finpa.ui.components.CloudSyncPassphraseDialog
import com.example.finpa.ui.components.FinpaPreviewData
import com.example.finpa.ui.components.RegisterEditCardDialog
import com.example.finpa.ui.theme.CreditGreen
import com.example.finpa.ui.theme.FinpaTheme
import java.time.LocalDate

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    isSyncing: Boolean,
    onConnectGmail: (fullRescan: Boolean) -> Unit,
    onRequestSmsPermission: () -> Unit,
    onSyncSms: (fullRescan: Boolean) -> Unit,
    onRegisterOrUpdateCard: (Long?, BankIssuer, String, String, String?) -> Unit,
    onDeleteCard: (CreditCardEntity) -> Unit,
    onResetUnregisteredStatements: () -> Unit,
    onReparseAllStatements: () -> Unit,
    onSetSyncStartDate: (isoDate: String, pruneOlder: Boolean) -> Unit,
    onToggleOnlyRegisteredCards: (Boolean) -> Unit,
    onToggleOnDeviceAi: (Boolean) -> Unit,
    onDownloadOnDeviceAi: () -> Unit,
    onReclassifyAllSmsWithAi: () -> Unit,
    onSaveCardPassword: (CreditCardEntity, String) -> Unit,
    onDeleteCardPassword: (CreditCardEntity) -> Unit,
    onSaveUserProfile: (UserPasswordProfile) -> Unit,
    onToggleAutoSync: (Boolean) -> Unit,
    onToggleCloudSync: (Boolean) -> Unit,
    onSyncCloudNow: () -> Unit,
    onSaveCloudPassphrase: (String?) -> Unit,
    onExportBackupFile: () -> Unit,
    onImportBackupFile: () -> Unit,
    onAddCategory: (String, Long) -> Unit,
    onDeleteRule: (MerchantRuleEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    var passwordDialogCard by remember { mutableStateOf<CreditCardEntity?>(null) }
    var showAddCardDialog by remember { mutableStateOf(false) }
    var editingCard by remember { mutableStateOf<CreditCardEntity?>(null) }
    var showCloudPassphraseDialog by remember { mutableStateOf(false) }

    var fullName by remember { mutableStateOf(state.userProfile.fullName) }
    var dob by remember { mutableStateOf(state.userProfile.dobDdMmYyyy) }
    var mobileLast4 by remember { mutableStateOf(state.userProfile.mobileLast4) }
    var pan by remember { mutableStateOf(state.userProfile.panNumber) }
    var newCategoryName by remember { mutableStateOf("") }

    var customStartDate by remember { mutableStateOf(state.syncSettings.syncStartDateIso) }
    var pruneOlderOnSave by remember { mutableStateOf(false) }

    LaunchedEffect(state.userProfile) {
        fullName = state.userProfile.fullName
        dob = state.userProfile.dobDdMmYyyy
        mobileLast4 = state.userProfile.mobileLast4
        pan = state.userProfile.panNumber
    }

    LaunchedEffect(state.syncSettings.syncStartDateIso) {
        customStartDate = state.syncSettings.syncStartDateIso
    }

    passwordDialogCard?.let { card ->
        CardPasswordManageDialog(
            card = card,
            hasSavedPassword = state.savedVaultKeys.contains(card.vaultKey()),
            onSave = { pwd ->
                onSaveCardPassword(card, pwd)
                passwordDialogCard = null
            },
            onDelete = {
                onDeleteCardPassword(card)
                passwordDialogCard = null
            },
            onDismiss = { passwordDialogCard = null }
        )
    }

    if (showAddCardDialog || editingCard != null) {
        RegisterEditCardDialog(
            existingCard = editingCard,
            onSave = { id, issuer, name, last4, pwd ->
                onRegisterOrUpdateCard(id, issuer, name, last4, pwd)
                showAddCardDialog = false
                editingCard = null
            },
            onDelete = editingCard?.let { card ->
                {
                    onDeleteCard(card)
                    editingCard = null
                }
            },
            onDismiss = {
                showAddCardDialog = false
                editingCard = null
            }
        )
    }

    if (showCloudPassphraseDialog) {
        CloudSyncPassphraseDialog(
            isUnlockMode = false,
            hasExistingPassphrase = state.hasCloudSyncPassphrase,
            onSubmit = { passphrase ->
                onSaveCloudPassphrase(passphrase)
                showCloudPassphraseDialog = false
            },
            onRemovePassphrase = {
                onSaveCloudPassphrase(null)
                showCloudPassphraseDialog = false
            },
            onDismiss = { showCloudPassphraseDialog = false }
        )
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. My Credit Cards Registry (Whitelist + Edit / Delete / Clean Reset)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CreditCard, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("My Credit Cards", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton(
                            onClick = { showAddCardDialog = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Add Card")
                        }
                    }

                    Text(
                        text = "Register your real cards (Bank + Last 4 digits) so Finpa matches statements accurately across all Indian issuers.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Only import my registered cards", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "When ON (and at least 1 card is registered), Gmail sync skips unrecognized PDFs.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.syncSettings.onlyRegisteredCards,
                            onCheckedChange = onToggleOnlyRegisteredCards
                        )
                    }

                    if (state.cards.isEmpty()) {
                        Text(
                            text = "No credit cards yet. Tap Add Card or connect Gmail for automatic discovery.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        state.cards.forEachIndexed { index, card ->
                            val hasPwd = state.savedVaultKeys.contains(card.vaultKey()) ||
                                state.savedVaultKeys.contains("card_id_${card.id}")
                            if (index > 0) HorizontalDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(card.cardName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        if (card.isUserRegistered) {
                                            Surface(
                                                shape = RoundedCornerShape(6.dp),
                                                color = CreditGreen.copy(alpha = 0.16f)
                                            ) {
                                                Text(
                                                    text = "Verified",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = CreditGreen,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                                )
                                            }
                                        }
                                    }
                                    Text(
                                        text = buildString {
                                            append(card.bankName)
                                            if (card.last4Digits.length == 4) append(" • Ending ${card.last4Digits}")
                                            else append(" • No card number")
                                            append(if (hasPwd) " • Password saved" else "")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { passwordDialogCard = card }) {
                                    Icon(Icons.Filled.Key, contentDescription = "Manage password", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { editingCard = card }) {
                                    Icon(Icons.Filled.Edit, contentDescription = "Edit card", modifier = Modifier.size(18.dp))
                                }
                                IconButton(onClick = { onDeleteCard(card) }) {
                                    Icon(
                                        Icons.Filled.Delete,
                                        contentDescription = "Delete card",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onReparseAllStatements,
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Re-parse PDFs", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onResetUnregisteredStatements,
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reset Imports", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 2. Privacy-First Cloud Sync & Backup (Google Drive appDataFolder + Offline SAF)
        item {
            val isEncrypted = state.hasCloudSyncPassphrase || state.syncSettings.cloudSyncEncrypted
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.CloudSync, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Cloud Sync & Backup", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isEncrypted) CreditGreen.copy(alpha = 0.16f)
                            else MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = if (isEncrypted) "AES-256 Encrypted" else "Zero-PII JSON",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (isEncrypted) CreditGreen else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }

                    Text(
                        text = "Syncs across your phone and Android Studio emulator via your free, private Google Drive app folder. Saves only expense dates, amounts, categories, paid status & sanitized merchant names — never PDF passwords, DOB, PAN, card last-4 digits, raw SMS, or PDFs.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Auto-sync to Google Drive", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (state.syncSettings.lastCloudSyncMillis > 0L) {
                                    "Last synced: ${FinanceFormatter.formatDate(state.syncSettings.lastCloudSyncMillis)} • Skips already-read bills after reset"
                                } else {
                                    "Restore instantly after app reset without re-reading past emails"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = state.syncSettings.cloudSyncEnabled,
                            onCheckedChange = onToggleCloudSync
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onSyncCloudNow,
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Sync / Restore Drive", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = { showCloudPassphraseDialog = true },
                            enabled = !isSyncing
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (state.hasCloudSyncPassphrase) "Passphrase" else "Encrypt", maxLines = 1)
                        }
                    }

                    HorizontalDivider()

                    Text(
                        text = "Offline Backup / AOSP Emulator Transfer (No Google Play needed)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onExportBackupFile,
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Export File", maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = onImportBackupFile,
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Import File", maxLines = 1)
                        }
                    }
                }
            }
        }

        // 3. Sync Start Date Window
        item {
            val today = LocalDate.now()
            val thisMonthIso = today.withDayOfMonth(1).toString()
            val threeMonthsAgoIso = today.minusMonths(3).withDayOfMonth(1).toString()
            val sixMonthsAgoIso = today.minusMonths(6).withDayOfMonth(1).toString()
            val isValidIso = runCatching { LocalDate.parse(customStartDate.trim()) }.isSuccess

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.CalendarMonth, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Sync Start Date", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Currently syncing statements & SMS from ${FinanceFormatter.formatIsoDateDisplay(state.syncSettings.syncStartDateIso)} onwards.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = customStartDate == thisMonthIso,
                            onClick = { customStartDate = thisMonthIso },
                            label = { Text("This Month") }
                        )
                        FilterChip(
                            selected = customStartDate == threeMonthsAgoIso,
                            onClick = { customStartDate = threeMonthsAgoIso },
                            label = { Text("3 Months") }
                        )
                        FilterChip(
                            selected = customStartDate == sixMonthsAgoIso,
                            onClick = { customStartDate = sixMonthsAgoIso },
                            label = { Text("6 Months") }
                        )
                    }
                    OutlinedTextField(
                        value = customStartDate,
                        onValueChange = { customStartDate = it.take(10) },
                        label = { Text("Start Date (YYYY-MM-DD)") },
                        placeholder = { Text("e.g., 2026-12-01") },
                        singleLine = true,
                        isError = customStartDate.isNotBlank() && !isValidIso,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = pruneOlderOnSave,
                            onCheckedChange = { pruneOlderOnSave = it }
                        )
                        Text(
                            text = "Also delete previously imported data older than this date",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Button(
                        enabled = isValidIso && (customStartDate != state.syncSettings.syncStartDateIso || pruneOlderOnSave),
                        onClick = {
                            onSetSyncStartDate(customStartDate.trim(), pruneOlderOnSave)
                            pruneOlderOnSave = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Apply Sync Start Date")
                    }
                }
            }
        }

        // 3. On-Device Gemini Nano AI Assistant (Privacy-First)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("On-Device Gemini Nano Assist", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Status: ${state.aiStatus.displayLabel}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (state.aiStatus == OnDeviceAiStatus.AVAILABLE) CreditGreen else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "Runs 100% offline on your phone (never sent to cloud). Strictly redacts names, DOB, amounts, card/account digits, and dates — classifies all financial SMSs (CC spend vs Loan EMI vs Bill Payment vs Bank/UPI, card match & category) with instant template caching, plus PDF email gating and password formulas.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Enable On-Device AI Assist", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Switch(
                            checked = state.syncSettings.useOnDeviceAiAssist,
                            onCheckedChange = onToggleOnDeviceAi
                        )
                    }
                    state.aiDownloadProgress?.let { msg ->
                        Text(text = msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    if (state.aiStatus == OnDeviceAiStatus.DOWNLOADABLE) {
                        FilledTonalButton(
                            onClick = onDownloadOnDeviceAi,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Download Gemini Nano Model On-Device")
                        }
                    } else if (state.aiStatus == OnDeviceAiStatus.AVAILABLE && state.syncSettings.useOnDeviceAiAssist) {
                        FilledTonalButton(
                            onClick = onReclassifyAllSmsWithAi,
                            enabled = !isSyncing,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Re-classify All SMS with Gemini Nano")
                        }
                    }
                }
            }
        }

        // 4. Gmail Credit Card Bill Sync
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Email, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Gmail Credit Card Statements", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = state.syncSettings.connectedGmailEmail?.let {
                            "Connected: $it • Fetching bills from ${FinanceFormatter.formatIsoDateDisplay(state.syncSettings.syncStartDateIso)} onwards."
                        } ?: "Not connected yet. Connect Gmail (read-only) to auto-fetch PDF statements from all Indian banks from ${FinanceFormatter.formatIsoDateDisplay(state.syncSettings.syncStartDateIso)} onwards.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (state.syncSettings.lastGmailSyncMillis > 0L) {
                        Text(
                            text = "Last synced: ${FinanceFormatter.formatDate(state.syncSettings.lastGmailSyncMillis)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { onConnectGmail(false) },
                            enabled = !isSyncing,
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(if (state.syncSettings.connectedGmailEmail != null) "Sync Gmail" else "Connect Gmail")
                        }
                        if (state.syncSettings.connectedGmailEmail != null) {
                            OutlinedButton(
                                onClick = { onConnectGmail(true) },
                                enabled = !isSyncing
                            ) {
                                Text("Full Rescan")
                            }
                        }
                    }
                }
            }
        }

        // 5. SMS Permissions & Sync
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Sms, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("SMS Messages (Unbilled CC & Bank/UPI)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = if (state.hasSmsPermission) {
                            "SMS access granted. Tracks live unbilled card spends (reconciled when PDFs arrive), Bank/UPI spends, and auto-marks CC bills paid."
                        } else {
                            "Optional: grant READ_SMS to track live unbilled card alerts, Bank/UPI transactions, and auto-mark paid bills on-device."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (!state.hasSmsPermission) {
                            Button(onClick = onRequestSmsPermission) {
                                Text("Grant SMS Permission")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { onSyncSms(false) },
                                enabled = !isSyncing,
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Sync New SMS")
                            }
                            OutlinedButton(
                                onClick = { onSyncSms(true) },
                                enabled = !isSyncing
                            ) {
                                Text("Full Rescan")
                            }
                        }
                    }
                }
            }
        }

        // 6. Auto Background Sync
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Automatic Background Sync", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Periodically checks new SMS & Gmail statements every 12 hours.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = state.syncSettings.autoBackgroundSync,
                        onCheckedChange = onToggleAutoSync
                    )
                }
            }
        }

        // 7. Auto-Unlock Profile (Encrypted Locally, Zero Hardcoded Defaults)
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Auto-Unlock Profile (Local Only)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Text(
                        text = "Encrypted with Android Keystore. Used locally in Kotlin to assemble PDF passwords from bank formulas (never shared with AI or cloud).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = fullName,
                        onValueChange = { fullName = it },
                        label = { Text("Name on Credit Cards") },
                        placeholder = { Text("e.g., FIRSTNAME LASTNAME") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = dob,
                        onValueChange = { dob = it.filter { ch -> ch.isDigit() }.take(8) },
                        label = { Text("Date of Birth (DDMMYYYY)") },
                        placeholder = { Text("e.g., 14081992") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = mobileLast4,
                            onValueChange = { mobileLast4 = it.filter { ch -> ch.isDigit() }.take(4) },
                            label = { Text("Mobile Last 4") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = pan,
                            onValueChange = { pan = it.uppercase().take(10) },
                            label = { Text("PAN (Optional)") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Button(
                        onClick = {
                            onSaveUserProfile(
                                UserPasswordProfile(
                                    fullName = fullName,
                                    dobDdMmYyyy = dob,
                                    mobileLast4 = mobileLast4,
                                    panNumber = pan
                                )
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save Encrypted Profile & Retry Locked Bills")
                    }
                }
            }
        }

        // 8. Add Custom Category & Learned Merchant Rules
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Custom Categories & Merchant Rules", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newCategoryName,
                            onValueChange = { newCategoryName = it },
                            label = { Text("New Category Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        FilledTonalButton(
                            enabled = newCategoryName.isNotBlank(),
                            onClick = {
                                onAddCategory(newCategoryName.trim(), 0xFF26A69A)
                                newCategoryName = ""
                            }
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("Add")
                        }
                    }

                    if (state.merchantRules.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Learned Merchant Rules (${state.merchantRules.size})",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        val catMap = state.categories.associateBy { it.id }
                        state.merchantRules.forEach { rule ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(rule.merchantPattern, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            text = "→ ${catMap[rule.categoryId]?.name ?: "Category"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = { onDeleteRule(rule) }) {
                                        Icon(Icons.Filled.Delete, contentDescription = "Delete rule", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Preview(name = "Settings - Light", showBackground = true)
@Preview(name = "Settings - Dark", uiMode = Configuration.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun SettingsScreenPreview() {
    FinpaTheme {
        Surface(color = MaterialTheme.colorScheme.background) {
            SettingsScreen(
                state = FinpaPreviewData.sampleSettingsState,
                isSyncing = false,
                onConnectGmail = {},
                onRequestSmsPermission = {},
                onSyncSms = {},
                onRegisterOrUpdateCard = { _, _, _, _, _ -> },
                onDeleteCard = {},
                onResetUnregisteredStatements = {},
                onReparseAllStatements = {},
                onSetSyncStartDate = { _, _ -> },
                onToggleOnlyRegisteredCards = {},
                onToggleOnDeviceAi = {},
                onDownloadOnDeviceAi = {},
                onReclassifyAllSmsWithAi = {},
                onSaveCardPassword = { _, _ -> },
                onDeleteCardPassword = {},
                onSaveUserProfile = {},
                onToggleAutoSync = {},
                onToggleCloudSync = {},
                onSyncCloudNow = {},
                onSaveCloudPassphrase = {},
                onExportBackupFile = {},
                onImportBackupFile = {},
                onAddCategory = { _, _ -> },
                onDeleteRule = {}
            )
        }
    }
}
