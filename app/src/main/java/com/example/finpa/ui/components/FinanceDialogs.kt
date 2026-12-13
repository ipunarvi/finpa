package com.example.finpa.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import com.example.finpa.domain.model.FinanceFormatter
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.finpa.data.local.CategoryEntity
import com.example.finpa.data.local.CreditCardEntity
import com.example.finpa.data.local.StatementWithCard
import com.example.finpa.data.local.TransactionWithDetails
import com.example.finpa.domain.model.TransactionSource
import com.example.finpa.domain.model.TransactionTrack

@Composable
fun PdfPasswordPromptDialog(
    statement: StatementWithCard,
    errorMessage: String?,
    onSubmit: (Long, String) -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember(statement.statementId) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
        title = { Text("Unlock ${statement.cardName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (statement.emailSubject.isNotBlank()) {
                    Text(
                        text = statement.emailSubject,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (statement.passwordHintSnippet.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Password hint from email",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = statement.passwordHintSnippet,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("PDF Password") },
                    singleLine = true,
                    isError = !errorMessage.isNullOrBlank(),
                    supportingText = errorMessage?.let { msg -> { Text(msg) } },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (visible) "Hide password" else "Show password"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    text = "Saved encrypted with Android Keystore and automatically reused for future monthly bills from this card.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(onClick = { onSubmit(statement.statementId, password) }) {
                Text("Unlock & Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Later")
            }
        }
    )
}

@Composable
fun RecategorizeTransactionDialog(
    transaction: TransactionWithDetails,
    categories: List<CategoryEntity>,
    onConfirm: (categoryId: Long, applyToAllFromMerchant: Boolean, newTrack: TransactionTrack?) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedCategoryId by remember(transaction.id) { mutableLongStateOf(transaction.categoryId) }
    var applyToMerchant by remember(transaction.id) { mutableStateOf(true) }
    var selectedTrack by remember(transaction.id) { mutableStateOf(transaction.track) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Transaction") },
        text = {
            Column {
                Text(
                    text = "${transaction.merchantNormalized} • ${FinanceFormatter.formatInr(transaction.amountPaise)}",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                if (transaction.source == TransactionSource.SMS) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        FilterChip(
                            selected = selectedTrack == TransactionTrack.CREDIT_CARD,
                            onClick = { selectedTrack = TransactionTrack.CREDIT_CARD },
                            label = { Text("Credit Card") },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = selectedTrack == TransactionTrack.BANK_UPI,
                            onClick = { selectedTrack = TransactionTrack.BANK_UPI },
                            label = { Text("Bank & UPI") },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                ) {
                    items(categories, key = { it.id }) { cat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedCategoryId = cat.id }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedCategoryId == cat.id,
                                onClick = { selectedCategoryId = cat.id }
                            )
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(cat.colorHex).copy(alpha = 0.2f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = categoryVector(cat.iconName),
                                    contentDescription = null,
                                    tint = Color(cat.colorHex),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(text = cat.name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { applyToMerchant = !applyToMerchant },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = applyToMerchant,
                        onCheckedChange = { applyToMerchant = it }
                    )
                    Text(
                        text = "Always apply to \"${transaction.merchantNormalized}\" (past & future)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trackOverride = if (transaction.source == TransactionSource.SMS && selectedTrack != transaction.track) {
                        selectedTrack
                    } else null
                    onConfirm(selectedCategoryId, applyToMerchant, trackOverride)
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun CardPasswordManageDialog(
    card: CreditCardEntity,
    hasSavedPassword: Boolean,
    onSave: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var password by remember(card.id) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("PDF Password: ${card.cardName}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (hasSavedPassword) {
                        "A password is already stored encrypted for this card. Enter a new password below to replace it."
                    } else {
                        "Pre-save the PDF password for ${card.cardName} so monthly statements unlock automatically."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("PDF Password") },
                    singleLine = true,
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = password.isNotBlank(),
                onClick = { onSave(password.trim()) }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            Row {
                if (hasSavedPassword) {
                    TextButton(onClick = onDelete) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
fun RegisterEditCardDialog(
    existingCard: CreditCardEntity?,
    onSave: (
        existingId: Long?,
        issuer: com.example.finpa.domain.model.BankIssuer,
        cardName: String,
        last4Digits: String,
        optionalPassword: String?
    ) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit
) {
    val primaryIssuers = com.example.finpa.domain.model.BankIssuer.entries

    var selectedIssuer by remember(existingCard?.id) {
        mutableStateOf(existingCard?.issuer ?: com.example.finpa.domain.model.BankIssuer.HDFC)
    }
    var cardName by remember(existingCard?.id) {
        mutableStateOf(existingCard?.cardName?.substringBefore("••")?.trim().orEmpty())
    }
    var last4 by remember(existingCard?.id) {
        mutableStateOf(existingCard?.last4Digits.orEmpty())
    }
    var password by remember(existingCard?.id) { mutableStateOf("") }
    var pwdVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existingCard == null) "Register Credit Card" else "Edit Credit Card") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Select Bank / Issuer",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 150.dp)
                ) {
                    items(primaryIssuers, key = { it.name }) { issuer ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedIssuer = issuer }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedIssuer == issuer,
                                onClick = { selectedIssuer = issuer }
                            )
                            Text(issuer.displayName, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                OutlinedTextField(
                    value = cardName,
                    onValueChange = { cardName = it },
                    label = { Text("Card Name (e.g., Regalia Gold, Scapia)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = last4,
                    onValueChange = { last4 = it.filter { ch -> ch.isDigit() }.take(4) },
                    label = { Text("Last 4 Digits of Card") },
                    placeholder = { Text("e.g., 4321") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("PDF Password (Optional)") },
                    singleLine = true,
                    visualTransformation = if (pwdVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { pwdVisible = !pwdVisible }) {
                            Icon(
                                imageVector = if (pwdVisible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = null
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = last4.length == 4 || cardName.isNotBlank(),
                onClick = {
                    onSave(
                        existingCard?.id,
                        selectedIssuer,
                        cardName,
                        last4,
                        password.takeIf { it.isNotBlank() }
                    )
                }
            ) {
                Text("Save Card")
            }
        },
        dismissButton = {
            Row {
                if (existingCard != null && onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}

@Composable
fun EditStatementDueDialog(
    statement: StatementWithCard,
    onSave: (totalDuePaise: Long, minimumDuePaise: Long) -> Unit,
    onDismiss: () -> Unit
) {
    var totalDueText by remember(statement.statementId) {
        mutableStateOf(
            if (statement.totalDuePaise % 100L == 0L) (statement.totalDuePaise / 100L).toString()
            else String.format(java.util.Locale.US, "%.2f", statement.totalDuePaise / 100.0)
        )
    }
    var minDueText by remember(statement.statementId) {
        mutableStateOf(
            if (statement.minimumDuePaise % 100L == 0L) (statement.minimumDuePaise / 100L).toString()
            else String.format(java.util.Locale.US, "%.2f", statement.minimumDuePaise / 100.0)
        )
    }

    val parsedTotal = FinanceFormatter.parseAmountToPaise(totalDueText)
    val parsedMin = FinanceFormatter.parseAmountToPaise(minDueText) ?: 0L

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Bill Due") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "${statement.cardName} (${FinanceFormatter.formatMonthDisplay(statement.statementMonth)})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = totalDueText,
                    onValueChange = { totalDueText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                    label = { Text("Total Amount Due (₹)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = minDueText,
                    onValueChange = { minDueText = it.filter { ch -> ch.isDigit() || ch == '.' || ch == ',' } },
                    label = { Text("Minimum Amount Due (₹)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                enabled = parsedTotal != null && parsedTotal >= 0L,
                onClick = {
                    if (parsedTotal != null) {
                        onSave(parsedTotal, parsedMin.coerceAtLeast(0L))
                    }
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
fun CloudSyncPassphraseDialog(
    isUnlockMode: Boolean,
    hasExistingPassphrase: Boolean = false,
    errorMessage: String? = null,
    onSubmit: (String) -> Unit,
    onRemovePassphrase: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    var passphrase by remember(isUnlockMode, hasExistingPassphrase) { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Lock, contentDescription = null) },
        title = {
            Text(
                text = when {
                    isUnlockMode -> "Unlock Encrypted Backup"
                    hasExistingPassphrase -> "Change Sync Passphrase"
                    else -> "Add Sync Encryption Passphrase"
                }
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isUnlockMode) {
                        "This backup is protected with AES-256-GCM encryption. Enter your sync passphrase to decrypt and restore your expenses."
                    } else {
                        "Optional extra protection: encrypts your sanitized Google Drive and exported backup files with AES-256-GCM before upload. Stored locally in Android Keystore and never uploaded."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(if (isUnlockMode) "Backup Passphrase" else "New Sync Passphrase") },
                    singleLine = true,
                    isError = !errorMessage.isNullOrBlank(),
                    supportingText = errorMessage?.let { msg -> { Text(msg) } },
                    visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (visible) "Hide passphrase" else "Show passphrase"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (!isUnlockMode) {
                    Text(
                        text = "Important: If you forget this passphrase, encrypted cloud backups cannot be decrypted (you would need to re-sync from Gmail).",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = passphrase.trim().length >= 4,
                onClick = { onSubmit(passphrase.trim()) }
            ) {
                Text(if (isUnlockMode) "Decrypt & Restore" else "Save Passphrase")
            }
        },
        dismissButton = {
            Row {
                if (!isUnlockMode && hasExistingPassphrase && onRemovePassphrase != null) {
                    TextButton(onClick = onRemovePassphrase) {
                        Text("Remove", color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text("Cancel")
                }
            }
        }
    )
}



