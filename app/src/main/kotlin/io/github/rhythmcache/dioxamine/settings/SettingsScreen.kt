package io.github.rhythmcache.dioxamine.settings

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Article
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ScreenShare
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.dioxamine.BuildConfig
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.adb.AdbViewModel
import io.github.rhythmcache.dioxamine.core.AppLogger
import io.github.rhythmcache.dioxamine.core.AppTheme
import io.github.rhythmcache.dioxamine.core.DioxForegroundService
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.tab.PluginPermissionEntry
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionStore
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionTile
import io.github.rhythmcache.dioxamine.plugin.data.PluginRepository
import kotlinx.coroutines.Dispatchers

@Composable
fun SettingsScreen(
    vm: AdbViewModel,
    pluginRepo: PluginRepository? = null,
    permissionStore: PluginPermissionStore? = null,
) {
    val screenOwner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides screenOwner) {
        SettingsRoute(
            vm = vm,
            pluginRepo = pluginRepo,
            permissionStore = permissionStore,
        )
    }
}

@Composable
private fun SettingsRoute(
    vm: AdbViewModel,
    pluginRepo: PluginRepository?,
    permissionStore: PluginPermissionStore?,
) {
    val context = LocalContext.current
    val settingsVm: SettingsViewModel = viewModel()
    val settingsStore = remember(context) { SettingsPreferencesStore.getInstance(context.applicationContext) }
    val resolvedPermStore = remember(context, permissionStore) {
        permissionStore ?: PluginPermissionStore(context.applicationContext)
    }

    remember(settingsVm, settingsStore, pluginRepo, resolvedPermStore) {
        settingsVm.bind(
            appContext = context.applicationContext,
            store = settingsStore,
            pluginRepo = pluginRepo,
            permissionStore = resolvedPermStore,
        )
        true
    }

    val uiState by settingsVm.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)

    LaunchedEffect(settingsVm) {
        settingsVm.toastEvents.collect { event ->
            val (message, duration) = when (event) {
                is SettingsToast.KeyExported ->
                    context.getString(R.string.msg_key_exported) to Toast.LENGTH_SHORT
                is SettingsToast.LogsExported ->
                    context.getString(R.string.msg_logs_exported) to Toast.LENGTH_SHORT
                is SettingsToast.LogsCleared ->
                    context.getString(R.string.msg_logs_cleared) to Toast.LENGTH_SHORT
                is SettingsToast.ExportFailed ->
                    context.getString(R.string.msg_export_failed, event.message) to Toast.LENGTH_LONG
                is SettingsToast.UpdateChecking ->
                    context.getString(R.string.update_checking) to Toast.LENGTH_SHORT
                is SettingsToast.UpdateAlreadyLatest ->
                    context.getString(R.string.update_already_latest) to Toast.LENGTH_SHORT
                is SettingsToast.UpdateCheckFailed -> {
                    val errorMsg = event.message ?: "Unknown error"
                    context.getString(R.string.update_check_failed, errorMsg) to Toast.LENGTH_LONG
                }
                is SettingsToast.NotificationPermissionDenied ->
                    context.getString(R.string.settings_notif_perm_denied_warning) to Toast.LENGTH_LONG
                is SettingsToast.BatteryOptDenied ->
                    context.getString(R.string.settings_battery_opt_denied_warning) to Toast.LENGTH_LONG
            }
            Toast.makeText(context, message, duration).show()
        }
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            settingsVm.importCustomKey(uri) { bytes ->
                vm.loadCustomKey(bytes)
            }
        }
    }

    val exportKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        if (uri != null) {
            val pemText = vm.getPrivateKeyPem()
            val missingMsg = context.getString(R.string.err_no_adb_key_file)
            settingsVm.exportPrivateKey(uri, pemText, missingMsg)
        }
    }

    val exportLogsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            settingsVm.exportLogs(uri)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted ->
        if (isGranted) {
            AppLogger.i("SettingsScreen", "Notification permission granted")
        } else {
            AppLogger.w("SettingsScreen", "Notification permission denied")
            settingsVm.notifyToast(SettingsToast.NotificationPermissionDenied)
        }
    }

    val batteryOptLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && powerManager != null) {
            val isIgnoring = powerManager.isIgnoringBatteryOptimizations(context.packageName)
            AppLogger.i("SettingsScreen", "Battery optimization ignoring: $isIgnoring")
            if (!isIgnoring) {
                settingsVm.notifyToast(SettingsToast.BatteryOptDenied)
            }
        }
    }

    val onToggleKeepAlive: (Boolean) -> Unit = { enable ->
        if (enable) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
                if (powerManager != null && !powerManager.isIgnoringBatteryOptimizations(context.packageName)) {
                    runCatching {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        batteryOptLauncher.launch(intent)
                    }.onFailure { e ->
                        AppLogger.e("SettingsScreen", "Failed to launch battery optimization intent", e)
                    }
                }
            }
            settingsVm.setKeepAlive(true)
            DioxForegroundService.start(context)
        } else {
            settingsVm.setKeepAlive(false)
            DioxForegroundService.stop(context)
        }
    }

    val actions = remember(settingsVm, vm, context, filePickerLauncher, exportKeyLauncher, exportLogsLauncher) {
        SettingsActions(
            onSetThemeMode = settingsVm::setThemeMode,
            onSetUseMonet = settingsVm::setUseMonet,
            onSelectLanguageTag = { tag ->
                val newLocales = if (tag == null) {
                    LocaleListCompat.getEmptyLocaleList()
                } else {
                    LocaleListCompat.forLanguageTags(tag)
                }
                AppCompatDelegate.setApplicationLocales(newLocales)
            },
            onImportKeyClick = { filePickerLauncher.launch(arrayOf("*/*")) },
            onExportKeyClick = { exportKeyLauncher.launch("adbkey") },
            onShowRegenDialog = settingsVm::showRegenDialog,
            onConfirmRegenKey = {
                vm.regenerateKey()
                settingsVm.showRegenDialog(false)
            },
            onSetDetectLocalhost = { checked ->
                settingsVm.setDetectLocalhost(checked)
                if (checked) vm.triggerLocalAdbCheck()
            },
            onSetAutoConnectLocalhost = { checked ->
                settingsVm.setAutoConnectLocalhost(checked)
                if (checked) vm.triggerLocalAdbCheck()
            },
            onSetKeepAlive = onToggleKeepAlive,
            onSetAllowCustomValues = settingsVm::setAllowCustomValues,
            onSetAutoRecord = settingsVm::setAutoRecord,
            onSetLoggingEnabled = settingsVm::setLoggingEnabled,
            onExportLogsClick = {
                val filename = "dioxamine_logs_${System.currentTimeMillis()}.zip"
                exportLogsLauncher.launch(filename)
            },
            onShowClearLogsDialog = settingsVm::showClearLogsDialog,
            onConfirmClearLogs = settingsVm::clearLogs,
            onSetPluginWebViewDebug = settingsVm::setPluginWebViewDebug,
            onShowPluginPermissionsDialog = settingsVm::showPluginPermissionsDialog,
            onSetPluginPermissionPolicy = settingsVm::setPluginPermissionPolicy,
            onResetAllPluginPermissions = settingsVm::resetAllPluginPermissions,
            onCheckForUpdates = settingsVm::checkForUpdates,
            onDismissUpdateDialog = settingsVm::dismissUpdateDialog,
            onOpenUrl = { url ->
                if (url.isNotBlank()) {
                    runCatching {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        context.startActivity(intent)
                    }.onFailure { e ->
                        AppLogger.e("SettingsScreen", "Failed to open URL $url", e)
                    }
                }
            },
        )
    }

    val currentAppLocales = AppCompatDelegate.getApplicationLocales()
    val currentTag = if (currentAppLocales.isEmpty) null else currentAppLocales.toLanguageTags()
    val currentSelectedLanguage = supportedLanguages.find { it.languageTag == currentTag } ?: supportedLanguages.first()
    val isMonetSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    SettingsContent(
        state = uiState,
        actions = actions,
        keyFingerprint = vm.keyFingerprint,
        keyMessage = vm.keyMessage,
        currentTag = currentTag,
        currentSelectedLanguage = currentSelectedLanguage,
        isMonetSupported = isMonetSupported,
    )
}

@Composable
internal fun SettingsContent(
    state: SettingsUiState,
    actions: SettingsActions,
    keyFingerprint: String?,
    keyMessage: String?,
    currentTag: String?,
    currentSelectedLanguage: LanguageOption,
    isMonetSupported: Boolean,
) {
    val themeMode = state.prefs.themeMode
    val useMonet = state.prefs.useMonet
    val loggingEnabled = state.prefs.loggingEnabled
    val allowCustomValues = state.prefs.allowCustomValues
    val autoRecord = state.prefs.autoRecord
    val keepAlive = state.prefs.keepAlive
    val detectLocalhost = state.prefs.detectLocalhost
    val autoConnectLocalhost = state.prefs.autoConnectLocalhost
    val pluginWebViewDebug = state.prefs.pluginWebViewDebug

    var themeExpanded by remember { mutableStateOf(false) }
    var scrcpyExpanded by remember { mutableStateOf(false) }
    var languageExpanded by remember { mutableStateOf(false) }
    var keyExpanded by remember { mutableStateOf(false) }
    var logsExpanded by remember { mutableStateOf(false) }
    var pluginExpanded by remember { mutableStateOf(false) }
    var miscExpanded by remember { mutableStateOf(false) }
    var aboutExpanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text(stringResource(R.string.settings_title), style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))

        // -- Theme Settings Card (Expandable) ------------------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_theme_title),
            subtitle = stringResource(themeMode.labelRes),
            icon = Icons.Filled.Palette,
            expanded = themeExpanded,
            onToggle = { themeExpanded = !themeExpanded }
        ) {
                        // Monet / Dynamic Colors Option
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_theme_dynamic_title),
                                    fontWeight = FontWeight.Medium,
                                    color = if (isMonetSupported) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                )
                                Text(
                                    if (isMonetSupported) stringResource(R.string.settings_theme_dynamic_desc) else stringResource(R.string.settings_theme_dynamic_req),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isMonetSupported) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.38f)
                                )
                            }
                            Switch(
                                checked = useMonet && isMonetSupported,
                                enabled = isMonetSupported,
                                onCheckedChange = actions.onSetUseMonet
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.settings_theme_mode_header),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.height(4.dp))

                        // Theme Mode Options
                        AppTheme.entries.forEach { option ->
                            val isSelected = option == themeMode
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { actions.onSetThemeMode(option) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(option.labelRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                                if (isSelected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
        }

        Spacer(Modifier.height(16.dp))

        // -- Language Settings Card (Expandable) ---------------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_language_title),
            subtitle = stringResource(currentSelectedLanguage.nameRes),
            icon = Icons.Filled.Language,
            expanded = languageExpanded,
            onToggle = { languageExpanded = !languageExpanded }
        ) {
                        supportedLanguages.forEach { option ->
                            val isSelected = option.languageTag == currentTag
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { actions.onSelectLanguageTag(option.languageTag) }
                                    .padding(vertical = 10.dp, horizontal = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    stringResource(option.nameRes),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                                )
                                if (isSelected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { actions.onOpenUrl(BuildConfig.TRANSLATION_URL) }
                                .padding(vertical = 6.dp, horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                stringResource(R.string.settings_language_contribute),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    textDecoration = TextDecoration.Underline
                                ),
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
        }

        Spacer(Modifier.height(16.dp))

        // -- ADB Key Card (Expandable) ------------------------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_key_title),
            subtitle = stringResource(R.string.settings_adb_subtitle),
            icon = Icons.Filled.Refresh,
            expanded = keyExpanded,
            onToggle = { keyExpanded = !keyExpanded }
        ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_adb_detect_localhost_title),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.settings_adb_detect_localhost_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = detectLocalhost,
                                onCheckedChange = actions.onSetDetectLocalhost
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .alpha(if (detectLocalhost) 1f else 0.38f)
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_adb_autoconnect_localhost_title),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.settings_adb_autoconnect_localhost_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoConnectLocalhost,
                                enabled = detectLocalhost,
                                onCheckedChange = actions.onSetAutoConnectLocalhost
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        HorizontalDivider()
                        Spacer(Modifier.height(12.dp))

                        Text(
                            stringResource(R.string.settings_adb_auth_section),
                            fontWeight = FontWeight.Medium,
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            stringResource(R.string.settings_key_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))

                        if (keyFingerprint != null) {
                            Text(stringResource(R.string.settings_fingerprint_label), style = MaterialTheme.typography.labelMedium)
                            Text(
                                keyFingerprint,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                        } else {
                            Text(
                                stringResource(R.string.settings_no_key),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.height(12.dp))
                        }

                        OutlinedButton(
                            onClick = { actions.onShowRegenDialog(true) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_btn_regen_key))
                        }

                        Spacer(Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = actions.onImportKeyClick,
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.FileUpload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_btn_load_custom_key))
                        }

                        Spacer(Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = actions.onExportKeyClick,
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_btn_export_key))
                        }

                        if (keyMessage != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                keyMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
        }

        Spacer(Modifier.height(16.dp))

        // -- scrcpy Settings Card (Expandable) -----------------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_scrcpy_title),
            subtitle = stringResource(R.string.settings_scrcpy_subtitle),
            icon = Icons.AutoMirrored.Filled.ScreenShare,
            expanded = scrcpyExpanded,
            onToggle = { scrcpyExpanded = !scrcpyExpanded }
        ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_scrcpy_allow_custom_title),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.settings_scrcpy_allow_custom_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = allowCustomValues,
                                onCheckedChange = actions.onSetAllowCustomValues
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_scrcpy_auto_record_title),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.settings_scrcpy_auto_record_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoRecord,
                                onCheckedChange = actions.onSetAutoRecord
                            )
                        }
        }

        Spacer(Modifier.height(16.dp))

        // -- Logs Settings Card (Expandable) -------------------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_logs_title),
            subtitle = stringResource(R.string.settings_logs_subtitle),
            icon = Icons.AutoMirrored.Filled.Article,
            expanded = logsExpanded,
            onToggle = { logsExpanded = !logsExpanded }
        ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_enable_logging_title),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.settings_enable_logging_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = loggingEnabled,
                                onCheckedChange = actions.onSetLoggingEnabled
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = actions.onExportLogsClick,
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_btn_export_all_logs))
                        }

                        Spacer(Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = { actions.onShowClearLogsDialog(true) },
                            modifier = Modifier.fillMaxWidth(),
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Filled.Delete, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.settings_btn_clear_logs))
                        }
        }

        Spacer(Modifier.height(16.dp))

        // -- Plugin Settings Card (Expandable) -----------------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_plugins_title),
            subtitle = stringResource(R.string.settings_plugins_desc),
            icon = Icons.Filled.Extension,
            expanded = pluginExpanded,
            onToggle = { pluginExpanded = !pluginExpanded }
        ) {
                        // WebView Debugging Toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_plugins_webview_debug_title),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.settings_plugins_webview_debug_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = pluginWebViewDebug,
                                onCheckedChange = actions.onSetPluginWebViewDebug
                            )
                        }

                        Text(
                            stringResource(R.string.settings_plugins_take_effect_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.padding(top = 4.dp)
                        )

                        HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

                        // Plugin Permissions Manager Tile
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { actions.onShowPluginPermissionsDialog(true) }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f).padding(end = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Filled.Security,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        stringResource(R.string.settings_plugins_permissions_title),
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        stringResource(R.string.settings_plugins_permissions_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = { actions.onShowPluginPermissionsDialog(true) },
                                shape = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                modifier = Modifier.height(36.dp)
                            ) {
                                Text(stringResource(R.string.settings_plugins_btn_manage), style = MaterialTheme.typography.bodySmall)
                            }
                        }
        }

        Spacer(Modifier.height(16.dp))

        // -- Miscellaneous Settings Card (Expandable) ----------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_misc_title),
            subtitle = stringResource(R.string.settings_misc_desc),
            icon = Icons.Filled.Tune,
            expanded = miscExpanded,
            onToggle = { miscExpanded = !miscExpanded }
        ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 16.dp)) {
                                Text(
                                    stringResource(R.string.settings_keep_alive_title),
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    stringResource(R.string.settings_keep_alive_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = keepAlive,
                                onCheckedChange = actions.onSetKeepAlive
                            )
                        }
        }

        Spacer(Modifier.height(16.dp))

        // -- About Card (Expandable) --------------------------------
        ExpandableSettingsCard(
            title = stringResource(R.string.settings_about_title),
            subtitle = stringResource(R.string.settings_about_desc),
            icon = Icons.Filled.Info,
            expanded = aboutExpanded,
            onToggle = { aboutExpanded = !aboutExpanded },
            contentHorizontalAlignment = Alignment.CenterHorizontally
        ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "DI",
                                style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 3.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "\u232C",
                                fontSize = 25.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "XAMINE",
                                style = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 3.sp),
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = "© ${BuildConfig.COPYRIGHT_YEAR} ${BuildConfig.AUTHOR}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(Modifier.height(12.dp))

                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(onClick = { actions.onOpenUrl(BuildConfig.GITHUB_URL) }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_gh),
                                    contentDescription = stringResource(R.string.cd_github),
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(16.dp))
                            IconButton(onClick = { actions.onOpenUrl(BuildConfig.TELEGRAM_URL) }) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_tg),
                                    contentDescription = stringResource(R.string.cd_telegram),
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        Text(
                            text = stringResource(R.string.settings_about_version, BuildConfig.VERSION_NAME),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.settings_about_donate),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = TextDecoration.Underline
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { actions.onOpenUrl(BuildConfig.DONATE_URL) }
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.settings_about_source_code),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = TextDecoration.Underline
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { actions.onOpenUrl(BuildConfig.SOURCE_CODE_URL) }
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = stringResource(R.string.settings_about_documentation),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = TextDecoration.Underline
                            ),
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable { actions.onOpenUrl(BuildConfig.DOCUMENTATION_URL) }
                        )

                        Spacer(Modifier.height(8.dp))

                        Text(
                            text = if (state.isCheckingUpdate) {
                                stringResource(R.string.settings_about_checking_updates)
                            } else {
                                stringResource(R.string.settings_about_check_updates)
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(
                                textDecoration = TextDecoration.Underline
                            ),
                            fontWeight = FontWeight.Bold,
                            color = if (state.isCheckingUpdate) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable(enabled = !state.isCheckingUpdate) {
                                actions.onCheckForUpdates()
                            }
                        )
        }
    }

    if (state.showRegenDialog) {
        AlertDialog(
            onDismissRequest = { actions.onShowRegenDialog(false) },
            title = { Text(stringResource(R.string.dialog_regen_key_title)) },
            text = { Text(stringResource(R.string.dialog_regen_key_msg)) },
            confirmButton = {
                TextButton(onClick = actions.onConfirmRegenKey) { Text(stringResource(R.string.btn_regenerate)) }
            },
            dismissButton = {
                TextButton(onClick = { actions.onShowRegenDialog(false) }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    if (state.showClearLogsDialog) {
        AlertDialog(
            onDismissRequest = { actions.onShowClearLogsDialog(false) },
            title = { Text(stringResource(R.string.dialog_clear_logs_title)) },
            text = { Text(stringResource(R.string.dialog_clear_logs_msg)) },
            confirmButton = {
                TextButton(
                    onClick = actions.onConfirmClearLogs,
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.btn_clear)) }
            },
            dismissButton = {
                TextButton(onClick = { actions.onShowClearLogsDialog(false) }) { Text(stringResource(R.string.btn_cancel)) }
            }
        )
    }

    state.updateDialogRelease?.let { release ->
        AlertDialog(
            onDismissRequest = actions.onDismissUpdateDialog,
            title = { Text(stringResource(R.string.update_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(
                            R.string.update_dialog_msg,
                            release.versionName,
                            BuildConfig.VERSION_NAME
                        ),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (release.releaseNotes.isNotBlank()) {
                        Text(
                            text = release.releaseNotes.take(300).trim() + if (release.releaseNotes.length > 300) "…" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val url = release.downloadUrl
                    actions.onDismissUpdateDialog()
                    actions.onOpenUrl(url)
                }) {
                    Text(stringResource(R.string.update_btn_download))
                }
            },
            dismissButton = {
                TextButton(onClick = actions.onDismissUpdateDialog) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        )
    }

    if (state.showPluginPermissionsDialog) {
        PluginPermissionsDialog(
            plugins = state.installedPlugins,
            permissionEntries = state.pluginPermissions,
            onPolicyChange = actions.onSetPluginPermissionPolicy,
            onResetAll = actions.onResetAllPluginPermissions,
            onDismiss = { actions.onShowPluginPermissionsDialog(false) }
        )
    }
}

@Composable
private fun PluginPermissionsDialog(
    plugins: List<PluginManifest>,
    permissionEntries: Map<String, List<PluginPermissionEntry>>,
    onPolicyChange: (pluginId: String, permission: io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission, policy: io.github.rhythmcache.dioxamine.plugin.permissions.PermissionPolicy) -> Unit,
    onResetAll: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Filled.Security,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp),
            )
        },
        title = {
            Text(
                stringResource(R.string.settings_plugins_permissions_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            if (plugins.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        stringResource(R.string.plugins_no_plugins),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 450.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    plugins.forEach { plugin ->
                        PluginPermissionItemCard(
                            plugin = plugin,
                            entries = permissionEntries[plugin.id].orEmpty(),
                            onPolicyChange = { perm, newPolicy ->
                                onPolicyChange(plugin.id, perm, newPolicy)
                            }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_done))
            }
        },
            dismissButton = {
                if (plugins.isNotEmpty()) {
                    TextButton(
                        onClick = onResetAll
                    ) {
                        Text(stringResource(R.string.btn_reset_all), color = MaterialTheme.colorScheme.error)
                    }
                }
            }
    )
}

@Composable
private fun PluginPermissionItemCard(
    plugin: PluginManifest,
    entries: List<PluginPermissionEntry>,
    onPolicyChange: (io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission, io.github.rhythmcache.dioxamine.plugin.permissions.PermissionPolicy) -> Unit,
) {
    var expanded by remember(plugin.id) { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        ),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = plugin.name,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = plugin.id,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.width(8.dp))

                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(if (expanded) R.string.cd_collapse else R.string.cd_expand),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                        modifier = Modifier.padding(horizontal = 14.dp)
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (entries.isEmpty()) {
                            Text(
                                stringResource(R.string.settings_plugins_no_permissions),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.outline
                            )
                        } else {
                            entries.forEachIndexed { index, entry ->
                                PluginPermissionTile(
                                    permission = entry.permission,
                                    currentPolicy = entry.policy,
                                    onPolicyChange = { newPolicy ->
                                        onPolicyChange(entry.permission, newPolicy)
                                    }
                                )

                                if (index < entries.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f),
                                        modifier = Modifier.padding(vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExpandableSettingsCard(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    contentHorizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(modifier = modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(title, fontWeight = FontWeight.Bold)
                        if (subtitle != null) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(if (expanded) R.string.cd_collapse else R.string.cd_expand)
                )
            }

            if (expanded) {
                HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = contentHorizontalAlignment,
                    content = content
                )
            }
        }
    }
}
