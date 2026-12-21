package com.bitchat.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bitchat.android.monero.utils.MoneroMnemonic
import com.bitchat.android.ui.theme.BitchatFontFamily

@Composable
fun RestoreWalletDialog(
    isVisible: Boolean,
    defaultBirthdayHeight: Long = 0L,
    onDismiss: () -> Unit,
    onRestore: (seed: String, birthdayBlock: Long) -> Unit,
    isLoading: Boolean = false
) {
    if (!isVisible) return

    var seedText by remember { mutableStateOf("") }
    var birthdayHeightText by remember(defaultBirthdayHeight) {
        mutableStateOf(if (defaultBirthdayHeight > 0) defaultBirthdayHeight.toString() else "0")
    }
    var confirmDelete by remember { mutableStateOf(false) }

    val validationResult = remember(seedText) {
        if (seedText.isBlank()) null else MoneroMnemonic.validateAndPrepareSeed(seedText)
    }
    val isValidSeed = validationResult?.isValid == true
    val birthdayHeight = birthdayHeightText.toLongOrNull()
    val isValidHeight = birthdayHeight != null && birthdayHeight >= 0L
    val canSubmit = isValidSeed && isValidHeight && confirmDelete && !isLoading
    val scrollState = rememberScrollState()
    val fieldTextColor = MaterialTheme.colorScheme.onSurface
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = fieldTextColor,
        unfocusedTextColor = fieldTextColor,
        errorTextColor = fieldTextColor,
        disabledTextColor = fieldTextColor.copy(alpha = 0.38f)
    )

    Dialog(
        onDismissRequest = { if (!isLoading) onDismiss() },
        properties = DialogProperties(
            dismissOnBackPress = !isLoading,
            dismissOnClickOutside = !isLoading,
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 480.dp)
                    .heightIn(max = 640.dp),
                shape = AboutCardShape,
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surface
                ),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(scrollState)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Restore wallet",
                            style = MaterialTheme.typography.titleLarge,
                            fontFamily = BitchatFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismiss,
                            enabled = !isLoading,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close restore wallet",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    OutlinedTextField(
                        value = seedText,
                        onValueChange = { seedText = it },
                        label = { Text("Seed phrase") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = fieldTextColor
                        ),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 112.dp, max = 180.dp),
                        minLines = 4,
                        maxLines = 8,
                        enabled = !isLoading,
                        isError = seedText.isNotBlank() && !isValidSeed,
                        supportingText = {
                            if (seedText.isNotBlank() && !isValidSeed && validationResult != null) {
                                Text(validationResult.errorMessage)
                            }
                        }
                    )

                    OutlinedTextField(
                        value = birthdayHeightText,
                        onValueChange = { value ->
                            birthdayHeightText = value.filter(Char::isDigit)
                        },
                        label = { Text("Restore height") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = fieldTextColor
                        ),
                        colors = fieldColors,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number
                        ),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isLoading,
                        isError = birthdayHeightText.isNotBlank() && !isValidHeight
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = confirmDelete,
                                enabled = !isLoading,
                                role = Role.Checkbox,
                                onValueChange = { confirmDelete = it }
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = confirmDelete,
                            onCheckedChange = null,
                            enabled = !isLoading
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Replace current wallet",
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = BitchatFontFamily
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            enabled = !isLoading
                        ) {
                            Text("Cancel")
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                onRestore(seedText.trim(), birthdayHeight ?: 0L)
                            },
                            enabled = canSubmit
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(if (isLoading) "Restoring…" else "Restore")
                        }
                    }
                }
            }
        }
    }
}
