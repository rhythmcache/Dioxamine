package io.github.rhythmcache.dioxamine.plugin

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import io.github.rhythmcache.dioxamine.BuildConfig
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.launch

enum class PluginTopTab(
    @StringRes val labelRes: Int,
    val icon: ImageVector,
) {
    INSTALLED(R.string.plugins_tab_installed, Icons.Filled.Extension),
    BROWSE(R.string.plugins_tab_browse, Icons.Filled.Search),
}

@Composable
fun PluginsTab(
    repo: PluginRepository,
    permissionGate: PluginPermissionGate? = null,
    permissionStore: PluginPermissionStore? = null,
    onOpenPlugin: (pluginId: String) -> Unit,
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val permStore = remember(context) { permissionStore ?: permissionGate?.store ?: PluginPermissionStore(context.applicationContext) }
    val installedPlugins by repo.installedPlugins.collectAsState()
    val availableUpdates by repo.availableUpdates.collectAsState()
    val updatingPluginIds = remember { mutableStateListOf<String>() }

    LaunchedEffect(installedPlugins) {
        repo.checkForUpdates()
    }

    var infoDialogManifest by remember { mutableStateOf<PluginManifest?>(null) }
    var permissionsDialogManifest by remember { mutableStateOf<PluginManifest?>(null) }
    var uninstallConfirmManifest by remember { mutableStateOf<PluginManifest?>(null) }

    val linkColor = MaterialTheme.colorScheme.primary
    val docsPrompt = stringResource(R.string.plugins_docs_prompt)
    val docsLink = stringResource(R.string.plugins_docs_link)

    val docsAnnotatedText = remember(docsPrompt, docsLink, linkColor) {
        buildAnnotatedString {
            append(docsPrompt)
            if (!docsPrompt.endsWith(" ")) {
                append(" ")
            }
            withLink(
                LinkAnnotation.Url(
                    url = BuildConfig.PLUGIN_DOCS_URL,
                    styles = TextLinkStyles(
                        style = SpanStyle(
                            color = linkColor,
                            textDecoration = TextDecoration.Underline,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    ),
                ),
            ) {
                append(docsLink)
            }
            append(".")
        }
    }

    val pickZipLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) return@rememberLauncherForActivityResult
            coroutineScope.launch {
                val result = repo.install(uri)
                val message =
                    when (result) {
                        is PluginInstallResult.Installed ->
                            context.getString(R.string.plugins_msg_installed, result.manifest.name)

                        is PluginInstallResult.Updated ->
                            context.getString(R.string.plugins_msg_updated, result.new.name, result.new.version)

                        is PluginInstallResult.UpdateRejected ->
                            context.getString(R.string.plugins_msg_rejected)

                        is PluginInstallResult.Error ->
                            context.getString(R.string.plugins_msg_error, result.message)
                    }
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }

    var selectedTopTab by rememberSaveable { mutableStateOf(PluginTopTab.INSTALLED) }

    Column(modifier = Modifier.fillMaxSize()) {
        Text(
            text = stringResource(R.string.tab_plugins),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )

        Surface(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        ) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PluginTopTab.entries.forEach { tab ->
                    val isSelected = selectedTopTab == tab
                    val backgroundColor by animateColorAsState(
                        targetValue =
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                Color.Transparent
                            },
                        label = "tab_background",
                    )
                    val contentColor by animateColorAsState(
                        targetValue =
                            if (isSelected) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        label = "tab_content",
                    )
                    Surface(
                        onClick = { selectedTopTab = tab },
                        shape = RoundedCornerShape(8.dp),
                        color = backgroundColor,
                        modifier = Modifier.weight(1f),
                    ) {
                        Row(
                            modifier =
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = null,
                                tint = contentColor,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(tab.labelRes),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                            )
                        }
                    }
                }
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            when (selectedTopTab) {
                PluginTopTab.INSTALLED -> {
                    PluginInstalledContent(
                        repo = repo,
                        permissionGate = permissionGate,
                        permStore = permStore,
                        coroutineScope = coroutineScope,
                        installedPlugins = installedPlugins,
                        availableUpdates = availableUpdates,
                        updatingPluginIds = updatingPluginIds,
                        docsAnnotatedText = docsAnnotatedText,
                        onOpenPlugin = onOpenPlugin,
                        onPickZip = { pickZipLauncher.launch(arrayOf("application/zip")) },
                        infoDialogManifest = infoDialogManifest,
                        onInfoDialogChange = { infoDialogManifest = it },
                        permissionsDialogManifest = permissionsDialogManifest,
                        onPermissionsDialogChange = { permissionsDialogManifest = it },
                        uninstallConfirmManifest = uninstallConfirmManifest,
                        onUninstallConfirmChange = { uninstallConfirmManifest = it },
                    )
                }

                PluginTopTab.BROWSE -> {
                    PluginBrowseContent(
                        repo = repo,
                        installedPlugins = installedPlugins,
                    )
                }
            }
        }
    }
}

