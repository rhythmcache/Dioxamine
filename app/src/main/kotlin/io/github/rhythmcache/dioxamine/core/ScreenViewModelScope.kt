package io.github.rhythmcache.dioxamine.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner

/**
 * Provides a screen-scoped [ViewModelStoreOwner] that clears its [ViewModelStore]
 * when this composable leaves composition.
 *
 * Because MainActivity handles configuration changes without recreating, this keeps
 * screen-level ViewModels alive across rotation/theme changes while ensuring
 * `ViewModel.onCleared()` runs immediately when the user navigates away from the screen
 * (stopping streams, daemons, and UHID devices).
 */
@Composable
fun ScreenViewModelScope(content: @Composable () -> Unit) {
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) {
        onDispose {
            owner.viewModelStore.clear()
        }
    }
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        content()
    }
}
