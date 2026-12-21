package com.bitchat.android.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import android.content.Context
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.bitchat.android.ui.theme.BitchatFontFamily
import java.io.File
import java.io.FileOutputStream
import java.util.Properties

data class DaemonConfig(
    val host: String = "xmr-node.cakewallet.com",
    val port: String = "18081",
    val username: String = "",
    val password: String = "",
    val ssl: Boolean = false,
    val autoSync: Boolean = true,
    val networkType: String = "0"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaemonConfigDialog(
    isVisible: Boolean,
    initialConfig: DaemonConfig = DaemonConfig(),
    onDismiss: () -> Unit,
    onSave: (DaemonConfig) -> Unit,
    isLoading: Boolean = false
) {
    if (!isVisible) return

    var host by remember(initialConfig) { mutableStateOf(initialConfig.host) }
    var port by remember(initialConfig) { mutableStateOf(initialConfig.port) }
    var username by remember(initialConfig) { mutableStateOf(initialConfig.username) }
    var password by remember(initialConfig) { mutableStateOf(initialConfig.password) }
    var ssl by remember(initialConfig) { mutableStateOf(initialConfig.ssl) }
    var autoSync by remember(initialConfig) { mutableStateOf(initialConfig.autoSync) }
    var networkType by remember(initialConfig) {
        mutableStateOf(normalizeDaemonNetworkType(initialConfig.networkType))
    }
    var showPassword by remember(initialConfig) { mutableStateOf(false) }
    var showAuthentication by remember(initialConfig) {
        mutableStateOf(initialConfig.username.isNotBlank() || initialConfig.password.isNotBlank())
    }
    val portNumber = port.toIntOrNull()
    val isPortValid = portNumber != null && portNumber in 1..65535
    val isValidConfig = host.isNotBlank() && isPortValid
    val scrollState = rememberScrollState()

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
                            text = "Monero daemon",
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
                                contentDescription = "Close daemon settings",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it.trim() },
                            label = { Text("Host") },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            enabled = !isLoading
                        )
                        OutlinedTextField(
                            value = port,
                            onValueChange = { value ->
                                if (value.all(Char::isDigit)) port = value
                            },
                            label = { Text("Port") },
                            modifier = Modifier.width(96.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            enabled = !isLoading,
                            isError = port.isNotBlank() && !isPortValid,
                            supportingText = {
                                if (port.isNotBlank() && !isPortValid) {
                                    Text("Use 1–65535")
                                }
                            }
                        )
                    }

                    var networkMenuOpen by remember { mutableStateOf(false) }
                    ExposedDropdownMenuBox(
                        expanded = networkMenuOpen,
                        onExpandedChange = { if (!isLoading) networkMenuOpen = it }
                    ) {
                        OutlinedTextField(
                            value = daemonNetworkLabel(networkType),
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Network") },
                            trailingIcon = {
                                ExposedDropdownMenuDefaults.TrailingIcon(expanded = networkMenuOpen)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .menuAnchor(
                                    type = ExposedDropdownMenuAnchorType.PrimaryNotEditable,
                                    enabled = !isLoading
                                ),
                            enabled = !isLoading
                        )

                        ExposedDropdownMenu(
                            expanded = networkMenuOpen,
                            onDismissRequest = { networkMenuOpen = false }
                        ) {
                            listOf("mainnet", "testnet", "stagenet").forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(daemonNetworkLabel(option)) },
                                    onClick = {
                                        networkType = option
                                        networkMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    DaemonSwitchRow(
                        title = "Use SSL/TLS",
                        checked = ssl,
                        enabled = !isLoading,
                        onCheckedChange = { ssl = it }
                    )
                    DaemonSwitchRow(
                        title = "Automatic sync",
                        checked = autoSync,
                        enabled = !isLoading,
                        onCheckedChange = { autoSync = it }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !isLoading) {
                                showAuthentication = !showAuthentication
                            }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Authentication (optional)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = BitchatFontFamily,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showAuthentication) {
                                Icons.Default.KeyboardArrowUp
                            } else {
                                Icons.Default.KeyboardArrowDown
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (showAuthentication) {
                        OutlinedTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = { Text("Username") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            enabled = !isLoading
                        )
                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            visualTransformation = if (showPassword) {
                                VisualTransformation.None
                            } else {
                                PasswordVisualTransformation()
                            },
                            trailingIcon = {
                                IconButton(
                                    onClick = { showPassword = !showPassword },
                                    enabled = !isLoading
                                ) {
                                    Icon(
                                        imageVector = if (showPassword) {
                                            Icons.Default.VisibilityOff
                                        } else {
                                            Icons.Default.Visibility
                                        },
                                        contentDescription = if (showPassword) {
                                            "Hide password"
                                        } else {
                                            "Show password"
                                        }
                                    )
                                }
                            },
                            enabled = !isLoading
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
                        Button(
                            onClick = {
                                onSave(
                                    DaemonConfig(
                                        host = host.trim(),
                                        port = port,
                                        username = username,
                                        password = password,
                                        ssl = ssl,
                                        autoSync = autoSync,
                                        networkType = networkType
                                    )
                                )
                            },
                            enabled = isValidConfig && !isLoading
                        ) {
                            if (isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(if (isLoading) "Saving…" else "Save")
                        }
                    }
                }
            }
        }
    }
}

internal fun normalizeDaemonNetworkType(value: String): String = when (value.trim().lowercase()) {
    "1", "testnet" -> "testnet"
    "2", "stagenet" -> "stagenet"
    else -> "mainnet"
}

private fun daemonNetworkLabel(value: String): String = when (normalizeDaemonNetworkType(value)) {
    "testnet" -> "Testnet"
    "stagenet" -> "Stagenet"
    else -> "Mainnet"
}

@Composable
private fun DaemonSwitchRow(
    title: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyMedium,
            fontFamily = BitchatFontFamily,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled
        )
    }
}

/**
 * Utility function to save daemon configuration to properties file
 * Call this from your ViewModel or WalletSuite
 */
fun saveDaemonConfig(context: Context, config: DaemonConfig): Boolean {
    return try {
        val properties = Properties().apply {
            setProperty("daemon.address", config.host)
            setProperty("daemon.port", config.port)
            setProperty("daemon.ssl", config.ssl.toString())
            setProperty("daemon.autosync", config.autoSync.toString())
            val netInt = when (config.networkType.lowercase()) {
                "testnet" -> "1"
                "stagenet" -> "2"
                else -> "0"
            }
            setProperty("network.type", netInt)
        }

        // Save to external storage first (user accessible)
        val externalFile = File(context.getExternalFilesDir(null), "wallet.properties")
        FileOutputStream(externalFile).use { output ->
            properties.store(output, "Daemon configuration - Updated ${java.util.Date()}")
        }

        // Also save to internal storage as backup
        val internalFile = File(context.filesDir, "wallet.properties")
        FileOutputStream(internalFile).use { output ->
            properties.store(output, "Daemon configuration - Updated ${java.util.Date()}")
        }

        // Save credentials in EncryptedSharedPreferences
        if (config.username.isNotEmpty() || config.password.isNotEmpty()) {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val encryptedPrefs = EncryptedSharedPreferences.create(
                context,
                "daemon_credentials",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            encryptedPrefs.edit()
                .putString("daemon.username", config.username)
                .putString("daemon.password", config.password)
                .apply()
        }

        Log.i("DaemonConfig", "Saved daemon config to: ${externalFile.absolutePath}")
        true
    } catch (e: Exception) {
        Log.e("DaemonConfig", "Failed to save daemon config", e)
        false
    }
}

/**
 * Utility function to load existing daemon configuration
 */
fun loadDaemonConfig(context: Context): DaemonConfig {
    return try {
        val properties = Properties()
        
        // Try external file first
        val externalFile = File(context.getExternalFilesDir(null), "wallet.properties")
        if (externalFile.exists()) {
            externalFile.inputStream().use { properties.load(it) }
        } else {
            // Try internal file
            val internalFile = File(context.filesDir, "wallet.properties")
            if (internalFile.exists()) {
                internalFile.inputStream().use { properties.load(it) }
            }
        }

        // Load credentials from EncryptedSharedPreferences
        var username = ""
        var password = ""
        try {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            val encryptedPrefs = EncryptedSharedPreferences.create(
                context,
                "daemon_credentials",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
            username = encryptedPrefs.getString("daemon.username", "") ?: ""
            password = encryptedPrefs.getString("daemon.password", "") ?: ""
        } catch (e: Exception) {
            Log.w("DaemonConfig", "Could not load encrypted credentials, using empty", e)
        }

        val netProp = properties.getProperty("network.type", "0")
        val netStr = when (netProp) {
            "1" -> "testnet"
            "2" -> "stagenet"
            else -> "mainnet"
        }

        DaemonConfig(
            host = properties.getProperty("daemon.address", "xmr-node.cakewallet.com"),
            port = properties.getProperty("daemon.port", "18081"),
            username = username,
            password = password,
            ssl = properties.getProperty("daemon.ssl", "false").toBoolean(),
            autoSync = properties.getProperty("daemon.autosync", "true").toBoolean(),
            networkType = netStr
        )
    } catch (e: Exception) {
        Log.w("DaemonConfig", "Failed to load daemon config, using defaults", e)
        DaemonConfig() // Return defaults
    }
}
