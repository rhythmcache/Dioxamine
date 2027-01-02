package io.github.rhythmcache.dioxamine.plugin

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.rememberViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.rhythmcache.dioxamine.BuildConfig
import io.github.rhythmcache.dioxamine.R
import kotlinx.coroutines.Dispatchers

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
    val activityOwner: ViewModelStoreOwner = remember(context) {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is ComponentActivity) break
            current = current.baseContext
        }
        current as? ViewModelStoreOwner
    } ?: checkNotNull(LocalViewModelStoreOwner.current)

    // Scoped inside PluginsTab (not PluginsScreen) because PluginsScreen swaps PluginsTab out
    // for PluginRunnerScreen without a SaveableStateHolder; keeping this owner here preserves
    // resetting tab state when opening a plugin or switching main tabs.
    val tabOwner = rememberViewModelStoreOwner()
    CompositionLocalProvider(LocalViewModelStoreOwner provides tabOwner) {
        PluginsTabRoute(
            activityOwner = activityOwner,
            repo = repo,
            permissionGate = permissionGate,
            permissionStore = permissionStore,
            onOpenPlugin = onOpenPlugin,
        )
    }
}

@Composable
private fun PluginsTabRoute(
    activityOwner: ViewModelStoreOwner,
    repo: PluginRepository,
    permissionGate: PluginPermissionGate?,
    permissionStore: PluginPermissionStore?,
    onOpenPlugin: (pluginId: String) -> Unit,
) {
    val context = LocalContext.current
    val tabVm: PluginsTabViewModel = viewModel()
    val opsVm: PluginOperationsViewModel = viewModel(viewModelStoreOwner = activityOwner)

    remember(tabVm, opsVm, repo, permissionGate, permissionStore) {
        tabVm.bind(
            appContext = context.applicationContext,
            repo = repo,
            permissionGate = permissionGate,
            permissionStore = permissionStore,
            updatingPluginIdsFlow = opsVm.updatingPluginIds,
        )
        true
    }

    val uiState by tabVm.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)

    LaunchedEffect(opsVm) {
        opsVm.toastEvents.collect { event ->
            val (message, duration) = when (event) {
                is PluginOperationToast.InstallSuccess ->
                    context.getString(R.string.plugins_msg_installed, event.name) to Toast.LENGTH_LONG
                is PluginOperationToast.UpdateSuccess ->
                    context.getString(R.string.plugins_msg_updated, event.name, event.version) to Toast.LENGTH_LONG
                is PluginOperationToast.UpdateRejected ->
                    context.getString(R.string.plugins_msg_rejected) to Toast.LENGTH_LONG
                is PluginOperationToast.InstallError ->
                    context.getString(R.string.plugins_msg_error, event.message) to Toast.LENGTH_LONG
                is PluginOperationToast.Uninstalled ->
                    context.getString(R.string.plugin_msg_uninstalled, event.name) to Toast.LENGTH_SHORT
            }
            Toast.makeText(context, message, duration).show()
        }
    }

    val pickZipLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri != null) {
                opsVm.installZipUri(repo, uri)
            }
        }

    val currentOnOpenPlugin by rememberUpdatedState(onOpenPlugin)
    val actions = remember(tabVm, opsVm, context, pickZipLauncher, repo, permissionGate, permissionStore) {
        PluginsTabActions(
            onSelectTopTab = tabVm::selectTopTab,
            onOpenPlugin = { id -> currentOnOpenPlugin(id) },
            onPickZipClick = { pickZipLauncher.launch(arrayOf("application/zip")) },
            onUpdatePlugin = { manifest, updateInfo -> opsVm.updatePlugin(repo, manifest, updateInfo) },
            onShowInfoDialog = tabVm::showInfoDialog,
            onShowPermissionsDialog = tabVm::showPermissionsDialog,
            onShowUninstallConfirm = tabVm::showUninstallConfirm,
            onConfirmUninstall = { manifest ->
                tabVm.showUninstallConfirm(null)
                opsVm.uninstallPlugin(
                    appContext = context.applicationContext,
                    permissionStore = permissionStore,
                    permissionGate = permissionGate,
                    repo = repo,
                    manifest = manifest,
                )
            },
            onSetPermissionPolicy = tabVm::setPermissionPolicy,
            onResetSessionPermission = tabVm::resetSessionPermission,
            onOpenUrl = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            },
        )
    }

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

    PluginsTabContent(
        state = uiState,
        actions = actions,
        docsAnnotatedText = docsAnnotatedText,
        browseSlot = {
            // Scoped to the BROWSE branch so leaving Browse resets state and cancels refresh jobs.
            val browseOwner = rememberViewModelStoreOwner()
            CompositionLocalProvider(LocalViewModelStoreOwner provides browseOwner) {
                PluginsBrowseRoute(
                    opsVm = opsVm,
                    repo = repo,
                    onOpenUrl = actions.onOpenUrl,
                )
            }
        },
    )
}

@Composable
private fun PluginsBrowseRoute(
    opsVm: PluginOperationsViewModel,
    repo: PluginRepository,
    onOpenUrl: (String) -> Unit,
) {
    val context = LocalContext.current
    val browseVm: PluginsBrowseViewModel = viewModel()

    remember(browseVm, opsVm, repo) {
        browseVm.bind(
            appContext = context.applicationContext,
            repo = repo,
            installingPluginIdsFlow = opsVm.installingPluginIds,
        )
        true
    }

    val browseState by browseVm.uiState.collectAsStateWithLifecycle(context = Dispatchers.Main.immediate)

    LaunchedEffect(browseVm) {
        browseVm.toastEvents.collect { event ->
            val (message, duration) = when (event) {
                is PluginsBrowseToast.Refreshed ->
                    context.getString(R.string.plugins_browse_refreshed) to Toast.LENGTH_SHORT
                is PluginsBrowseToast.RefreshFailed -> {
                    val msg = event.message ?: context.getString(R.string.plugins_browse_empty)
                    context.getString(R.string.plugins_browse_refresh_failed, msg) to Toast.LENGTH_LONG
                }
            }
            Toast.makeText(context, message, duration).show()
        }
    }

    val currentOnOpenUrl by rememberUpdatedState(onOpenUrl)
    val browseActions = remember(browseVm, opsVm, context, repo) {
        PluginsBrowseActions(
            onRefresh = browseVm::refresh,
            onSearchQueryChange = browseVm::updateSearchQuery,
            onSelectDetailPlugin = browseVm::selectDetailPlugin,
            onInstallPlugin = { plugin -> opsVm.installOnlinePlugin(context.applicationContext, repo, plugin) },
            onOpenUrl = { url -> currentOnOpenUrl(url) },
        )
    }

    PluginBrowseContent(
        state = browseState,
        actions = browseActions,
        formatRelativeTime = { updatedIso, fetchedAtMs ->
            formatRelativeTime(context, updatedIso, fetchedAtMs)
        },
    )
}

@Composable
internal fun PluginsTabContent(
    state: PluginsTabUiState,
    actions: PluginsTabActions,
    docsAnnotatedText: AnnotatedString,
    browseSlot: @Composable () -> Unit,
) {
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
                    val isSelected = state.selectedTopTab == tab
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
                        onClick = { actions.onSelectTopTab(tab) },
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
            when (state.selectedTopTab) {
                PluginTopTab.INSTALLED -> {
                    PluginInstalledContent(
                        state = state,
                        actions = actions,
                        docsAnnotatedText = docsAnnotatedText,
                    )
                }

                PluginTopTab.BROWSE -> browseSlot()
            }
        }
    }
}
