package io.github.rhythmcache.dioxamine.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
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
    val parentOwner = LocalViewModelStoreOwner.current
    val parentFactoryOwner = parentOwner as? HasDefaultViewModelProviderFactory
    val owner = remember(parentOwner) {
        object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore = ViewModelStore()

            override val defaultViewModelProviderFactory: ViewModelProvider.Factory
                get() = parentFactoryOwner?.defaultViewModelProviderFactory
                    ?: ViewModelProvider.NewInstanceFactory()

            override val defaultViewModelCreationExtras: CreationExtras
                get() = parentFactoryOwner?.defaultViewModelCreationExtras
                    ?: CreationExtras.Empty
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
