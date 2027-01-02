package io.github.rhythmcache.dioxamine.plugin.tab


import io.github.rhythmcache.dioxamine.plugin.PluginBusyOperation
import io.github.rhythmcache.dioxamine.plugin.data.PluginManifest
import io.github.rhythmcache.dioxamine.plugin.permissions.PermissionPolicy
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermission
import io.github.rhythmcache.dioxamine.plugin.permissions.PluginPermissionTile
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import io.github.rhythmcache.dioxamine.R
import io.github.rhythmcache.dioxamine.core.formatFileSize
import java.io.File

@Composable
internal fun PluginInstalledContent(
    state: PluginsTabUiState,
    actions: PluginsTabActions,
    docsAnnotatedText: AnnotatedString,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val installedPlugins = state.installedPlugins
    val availableUpdates = state.availableUpdates

                    Box(modifier = Modifier.fillMaxSize()) {
                        if (installedPlugins.isEmpty()) {
            Column(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Extension,
                    contentDescription = null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.plugins_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(R.string.plugins_description),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = docsAnnotatedText,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    text = stringResource(R.string.plugins_no_plugins),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = docsAnnotatedText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                items(installedPlugins, key = { it.id }) { manifest ->
                    var menuExpanded by remember { mutableStateOf(false) }

                    val iconBitmap = remember(manifest.id, manifest.icon, state.pluginsDir) {
                        val pluginDir = state.pluginsDir?.let { File(it, manifest.id) }
                        val iconFileName = manifest.icon ?: "icon.png"
                        val iconFile = pluginDir?.let { File(it, iconFileName) }
                        if (iconFile != null && iconFile.exists() && iconFile.isFile) {
                            try {
                                BitmapFactory.decodeFile(iconFile.absolutePath)?.asImageBitmap()
                            } catch (e: Exception) {
                                null
                            }
                        } else {
                            null
                        }
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors =
                            CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        shape = RoundedCornerShape(16.dp),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable { actions.onOpenPlugin(manifest.id) }
                                        .padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                // Left: Plugin Icon / Placeholder
                                if (iconBitmap != null) {
                                    Image(
                                        bitmap = iconBitmap,
                                        contentDescription = null,
                                        modifier =
                                            Modifier
                                                .size(50.dp)
                                                .clip(RoundedCornerShape(10.dp)),
                                        contentScale = ContentScale.Crop,
                                    )
                                } else {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        modifier = Modifier.size(50.dp),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = Icons.Filled.Extension,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.width(14.dp))

                                // Center: Title + Description + Version + Author
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = manifest.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )

                                    if (manifest.description.isNotBlank()) {
                                        Text(
                                            text = manifest.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Text(
                                        text = stringResource(R.string.plugin_info_version, manifest.version),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )

                                    if (!manifest.author.isNullOrBlank()) {
                                        Text(
                                            text = stringResource(R.string.plugin_info_author, manifest.author),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }

                                // Right: 3-dots Menu Button (Vertically centered)
                                Box(
                                    modifier = Modifier.padding(start = 4.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    IconButton(
                                        onClick = { menuExpanded = true },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.MoreVert,
                                            contentDescription = stringResource(R.string.cd_more_options),
                                        )
                                    }
                                    DropdownMenu(
                                        expanded = menuExpanded,
                                        onDismissRequest = { menuExpanded = false },
                                    ) {
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.plugin_menu_info)) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Info,
                                                    contentDescription = null,
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                actions.onShowInfoDialog(manifest)
                                            },
                                        )
                                        DropdownMenuItem(
                                            text = { Text(stringResource(R.string.plugin_menu_permissions)) },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Security,
                                                    contentDescription = null,
                                                )
                                            },
                                            onClick = {
                                                menuExpanded = false
                                                actions.onShowPermissionsDialog(manifest)
                                            },
                                        )
                                        val isPluginBusy = manifest.id in state.busyPluginOps
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = stringResource(R.string.plugin_menu_uninstall),
                                                    color = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    imageVector = Icons.Filled.Delete,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.error,
                                                )
                                            },
                                            enabled = !isPluginBusy,
                                            onClick = {
                                                menuExpanded = false
                                                actions.onShowUninstallConfirm(manifest)
                                            },
                                        )
                                    }
                                }
                            }

                            val updateInfo = availableUpdates[manifest.id]
                            if (updateInfo != null && updateInfo.versionCode > manifest.versionCode) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f),
                                )
                                Row(
                                    modifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.SystemUpdate,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Text(
                                            text = stringResource(R.string.plugin_update_available, updateInfo.version),
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }

                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        val changelogUrl = updateInfo.changelog?.trim()
                                        val isHttpChangelog = !changelogUrl.isNullOrBlank() &&
                                            (changelogUrl.startsWith("http://", ignoreCase = true) || changelogUrl.startsWith("https://", ignoreCase = true))
                                        if (isHttpChangelog) {
                                            TextButton(
                                                onClick = { actions.onOpenUrl(changelogUrl!!) },
                                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                                modifier = Modifier.height(34.dp),
                                                shape = RoundedCornerShape(8.dp),
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.plugin_btn_changelog),
                                                    style = MaterialTheme.typography.labelMedium,
                                                )
                                            }
                                        }

                                        val busyOp = state.busyPluginOps[manifest.id]
                                        val isUpdating = busyOp == PluginBusyOperation.UPDATE
                                        Button(
                                        onClick = { actions.onUpdatePlugin(manifest, updateInfo) },
                                        enabled = busyOp == null,
                                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                        modifier = Modifier.height(34.dp),
                                        shape = RoundedCornerShape(8.dp),
                                    ) {
                                        if (isUpdating) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.plugin_btn_updating),
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Filled.Download,
                                                contentDescription = null,
                                                modifier = Modifier.size(16.dp),
                                            )
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = stringResource(R.string.plugin_btn_update),
                                                style = MaterialTheme.typography.labelMedium,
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
    }

                        FloatingActionButton(
                            onClick = {
                                if (!state.isInstallingZip) {
                                    actions.onPickZipClick()
                                }
                            },
                            modifier =
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(16.dp),
                        ) {
                            if (state.isInstallingZip) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Filled.Add,
                                    contentDescription = stringResource(R.string.plugins_cd_install),
                                )
                            }
                        }
                    }

    state.infoDialogManifest?.let { manifest ->
        val dialogIconBitmap = remember(manifest.id, manifest.icon, state.pluginsDir) {
            val pluginDir = state.pluginsDir?.let { File(it, manifest.id) }
            val iconFileName = manifest.icon ?: "icon.png"
            val iconFile = pluginDir?.let { File(it, iconFileName) }
            if (iconFile != null && iconFile.exists() && iconFile.isFile) {
                try {
                    BitmapFactory.decodeFile(iconFile.absolutePath)?.asImageBitmap()
                } catch (e: Exception) {
                    null
                }
            } else {
                null
            }
        }

        val pluginDirSizeText = state.infoDialogDirSizeBytes?.let { formatFileSize(it) } ?: "…"

        AlertDialog(
            onDismissRequest = { actions.onShowInfoDialog(null) },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (dialogIconBitmap != null) {
                        Image(
                            bitmap = dialogIconBitmap,
                            contentDescription = null,
                            modifier =
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(8.dp)),
                            contentScale = ContentScale.Crop,
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Filled.Extension,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.size(24.dp),
                                )
                            }
                        }
                    }
                    Column {
                        Text(
                            text = manifest.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            Text(
                                text = "v${manifest.version} (${manifest.versionCode})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (manifest.description.isNotBlank()) {
                        Text(
                            text = manifest.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    }

                    Text(
                        text = stringResource(R.string.plugin_info_id, manifest.id),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    Text(
                        text = stringResource(R.string.plugin_info_version, "${manifest.version} (${manifest.versionCode})"),
                        style = MaterialTheme.typography.bodyMedium,
                    )

                    val author = manifest.author
                    if (!author.isNullOrBlank()) {
                        Text(
                            text = stringResource(R.string.plugin_info_author, author),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    val pluginDirSize = state.infoDialogDirSizeBytes
                    if (pluginDirSize == null || pluginDirSize > 0L) {
                        Text(
                            text = stringResource(R.string.plugin_info_size, pluginDirSizeText),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    val homepage = manifest.homepage
                    if (!homepage.isNullOrBlank()) {
                        val homepageText = stringResource(R.string.plugin_info_homepage, homepage)
                        val prefix = homepageText.substringBefore(homepage)
                        val homepageAnnotated =
                            remember(homepage, prefix, linkColor) {
                                buildAnnotatedString {
                                    append(prefix)
                                    withLink(
                                        LinkAnnotation.Url(
                                            url = homepage,
                                            styles =
                                                TextLinkStyles(
                                                    style =
                                                        SpanStyle(
                                                            color = linkColor,
                                                            textDecoration = TextDecoration.Underline,
                                                            fontWeight = FontWeight.Medium,
                                                        ),
                                                ),
                                        ),
                                    ) {
                                        append(homepage)
                                    }
                                }
                            }
                        Text(
                            text = homepageAnnotated,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    if (manifest.minAppVersionCode > 1) {
                        Text(
                            text = stringResource(R.string.plugin_info_min_app_version, manifest.minAppVersionCode),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }

                    if (manifest.permissions.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text =
                                stringResource(
                                    R.string.plugin_info_permissions,
                                    manifest.permissions.allList().joinToString(", "),
                                ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { actions.onShowInfoDialog(null) }) {
                    Text(text = stringResource(R.string.cd_close))
                }
            },
        )
    }

    state.uninstallConfirmManifest?.let { manifest ->
        AlertDialog(
            onDismissRequest = { actions.onShowUninstallConfirm(null) },
            title = {
                Text(
                    text = stringResource(R.string.plugin_uninstall_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.plugin_uninstall_confirm, manifest.name),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                TextButton(
                    enabled = manifest.id !in state.busyPluginOps,
                    onClick = { actions.onConfirmUninstall(manifest) },
                ) {
                    Text(
                        text = stringResource(R.string.plugin_menu_uninstall),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { actions.onShowUninstallConfirm(null) }) {
                    Text(text = stringResource(R.string.btn_deny))
                }
            },
        )
    }

    state.permissionsDialogManifest?.let { manifest ->
        PluginSinglePermissionsDialog(
            manifest = manifest,
            entries = state.permissionDialogEntries,
            onPolicyChange = { perm, newPolicy ->
                actions.onSetPermissionPolicy(manifest.id, perm, newPolicy)
            },
            onResetSession = { perm ->
                actions.onResetSessionPermission(manifest.id, perm)
            },
            onDismiss = { actions.onShowPermissionsDialog(null) },
        )
    }
}

@Composable
private fun PluginSinglePermissionsDialog(
    manifest: PluginManifest,
    entries: List<PluginPermissionEntry>,
    onPolicyChange: (PluginPermission, PermissionPolicy) -> Unit,
    onResetSession: (PluginPermission) -> Unit,
    onDismiss: () -> Unit,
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
                text = stringResource(R.string.plugin_perm_dialog_plugin_title, manifest.name),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            if (entries.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = stringResource(R.string.plugin_perm_no_permissions),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    entries.forEach { entry ->
                        Card(
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            PluginPermissionTile(
                                permission = entry.permission,
                                currentPolicy = entry.policy,
                                onPolicyChange = { newPolicy ->
                                    onPolicyChange(entry.permission, newPolicy)
                                },
                                isSessionGranted = entry.isSessionGranted,
                                isSessionDenied = entry.isSessionDenied,
                                onResetSession = {
                                    onResetSession(entry.permission)
                                },
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.btn_close))
            }
        },
    )
}

