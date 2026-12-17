package dev.yzewe.rynet.ui

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.UserManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun AndroidControlScreen(onBack: () -> Unit, onVpnDiagnostics: () -> Unit) {
    val context = LocalContext.current
    val policy = remember(context) {
        context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
    }
    var refreshId by remember { mutableIntStateOf(0) }
    val activeAdmins = remember(context, refreshId) {
        runCatching { policy.activeAdmins.orEmpty().map { it.flattenToShortString() } }
            .getOrDefault(emptyList())
    }
    val isRynetDeviceOwner = remember(context, refreshId) {
        runCatching { policy.isDeviceOwnerApp(context.packageName) }.getOrDefault(false)
    }
    val isRynetProfileOwner = remember(context, refreshId) {
        runCatching { policy.isProfileOwnerApp(context.packageName) }.getOrDefault(false)
    }

    val userManager = remember(context) {
        context.getSystemService(Context.USER_SERVICE) as UserManager
    }
    val installRestriction = remember(context, refreshId) {
        runCatching { userManager.hasUserRestriction("no_install_unknown_sources") }.getOrDefault(false)
    }
    val globalInstallRestriction = remember(context, refreshId) {
        runCatching { userManager.hasUserRestriction("no_install_unknown_sources_globally") }.getOrDefault(false)
    }
    val developerOptionsEnabled = remember(context, refreshId) {
        runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        }.getOrDefault(false)
    }
    val oemUnlockEnabled = remember(context, refreshId) {
        runCatching {
            Settings.Global.getInt(context.contentResolver, Settings.Global.OEM_UNLOCK_ENABLED, 0) == 1
        }.getOrNull()
    }
    val rynetCanRequestInstalls = remember(context, refreshId) {
        runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
    }
    var rootCheckId by remember { mutableIntStateOf(0) }
    var rootResult by remember { mutableStateOf("Not checked") }

    LaunchedEffect(rootCheckId) {
        if (rootCheckId == 0) return@LaunchedEffect
        rootResult = "Checking… approve or deny the request in your root manager if prompted"
        rootResult = withContext(Dispatchers.IO) {
            runCatching {
                val process = ProcessBuilder("su", "-c", "id")
                    .redirectErrorStream(true)
                    .start()
                if (!process.waitFor(15, TimeUnit.SECONDS)) {
                    process.destroyForcibly()
                    "Root check timed out after 15 seconds. If a root prompt appeared, approve or deny it and try again."
                } else {
                    val output = process.inputStream.bufferedReader().use { it.readText().trim() }
                    val exitCode = process.exitValue()
                    if (exitCode == 0 && output.contains("uid=0")) {
                        "Root access confirmed: $output"
                    } else {
                        "Root not granted (exit $exitCode): " + output.ifBlank { "No output" }
                    }
                }
            }.getOrElse { error ->
                "Root check unavailable: ${error.message ?: error.javaClass.simpleName}"
            }
        }
    }

    PageScaffold("Android Control", onBack) {
        item {
            Column {
                Text(
                    "Device information",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                )
                Group(
                    listOf(
                        Item(Glyph.Palette, MaterialShapes.Cookie9Sided, "Android", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})", onClick = null),
                        Item(Glyph.Palette, MaterialShapes.Cookie9Sided, "Device", "${Build.MANUFACTURER} ${Build.MODEL}", onClick = null)
                    )
                )

                Text(
                    "Root diagnostics",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                )
                Group(
                    listOf(
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Check root access",
                            "Runs a read-only 'id' command through su. A root manager may ask for approval.",
                            action = true
                        ) {
                            rootCheckId++
                        },
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Result",
                            rootResult,
                            onClick = null
                        )
                    )
                )

                Text(
                    "Device management",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                )
                Group(
                    listOf(
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Refresh device status",
                            "Re-read active administrators and ownership after returning from Android Settings.",
                            action = true
                        ) {
                            refreshId++
                        },
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Active device administrators",
                            if (activeAdmins.isEmpty()) "No active administrators reported to this app"
                            else activeAdmins.joinToString("\n"),
                            onClick = null
                        ),
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Manage device administrators",
                            "Open Android's system page. Select an administrator and deactivate it there if Android allows it.",
                            action = true
                        ) {
                            val adminSettings = Intent("android.settings.DEVICE_ADMIN_SETTINGS")
                            runCatching {
                                context.startActivity(adminSettings)
                            }.onFailure {
                                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                                    .onFailure {
                                        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                                    }
                            }
                        },
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "ryNet Device Owner",
                            if (isRynetDeviceOwner) "Yes" else "No",
                            onClick = null
                        ),
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "ryNet Profile Owner",
                            if (isRynetProfileOwner) "Yes" else "No",
                            onClick = null
                        )
                    )
                )

                Text(
                    "Developer options and APK installation",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                )
                Group(
                    listOf(
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Developer options",
                            if (developerOptionsEnabled) "Enabled" else "Disabled",
                            onClick = null
                        ),
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "OEM unlocking",
                            when (oemUnlockEnabled) {
                                true -> "Enabled in Android settings"
                                false -> "Disabled in Android settings"
                                null -> "Status unavailable on this device"
                            },
                            onClick = null
                        ),
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Open developer settings",
                            "Open Android Developer Options. OEM unlocking remains subject to device and administrator policy.",
                            action = true
                        ) {
                            runCatching {
                                context.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                            }.onFailure {
                                runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                            }
                        },
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Unknown-source install policy",
                            when {
                                globalInstallRestriction -> "Blocked globally by device policy"
                                installRestriction -> "Blocked by device/user policy"
                                rynetCanRequestInstalls -> "No reported policy block; ryNet is allowed to request installs"
                                else -> "No policy block reported; this app does not currently have install permission"
                            },
                            onClick = null
                        )
                    )
                )

                Text(
                    "Family Link and other supervision",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                )
                Group(
                    listOf(
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Supervision status",
                            "Android does not expose a reliable public API for a normal app to determine whether Family Link supervision is active. An administrator entry alone does not identify Family Link.",
                            onClick = null
                        ),
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Open supervision settings",
                            "Open Android's supervision page when supported, otherwise open security settings",
                            action = true
                        ) {
                            val supervisionIntent = if (Build.VERSION.SDK_INT >= 37) {
                                Intent("android.settings.SUPERVISION_SETTINGS")
                            } else {
                                Intent(Settings.ACTION_SECURITY_SETTINGS)
                            }
                            runCatching {
                                context.startActivity(supervisionIntent)
                            }.onFailure {
                                runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                                    .onFailure {
                                        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                                    }
                            }
                        },
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "Official Family Link guide",
                            "Google's instructions for parents, including the approved supervision process",
                            action = true
                        ) {
                            runCatching {
                                context.startActivity(
                                    Intent(
                                        Intent.ACTION_VIEW,
                                        Uri.parse("https://support.google.com/families/answer/9055704")
                                    )
                                )
                            }
                        }
                    )
                )

                Group(
                    listOf(
                        Item(
                            Glyph.Palette,
                            MaterialShapes.Cookie9Sided,
                            "VPN diagnostics",
                            "Open the existing ryNet diagnostics screen",
                            action = true,
                            onClick = onVpnDiagnostics
                        )
                    )
                )

                Text(
                    "This screen reports Android settings and restrictions. It cannot override administrator policy, force OEM unlocking, remove Family Link, or change account-level supervision. Use the device owner's approved settings flow for managed restrictions.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp, bottom = 24.dp)
                )
            }
        }
    }
}
