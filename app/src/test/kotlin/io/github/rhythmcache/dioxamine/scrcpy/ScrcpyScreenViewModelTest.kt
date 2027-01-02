package io.github.rhythmcache.dioxamine.scrcpy

import android.content.Context
import io.github.rhythmcache.dioxamine.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyConfig
import io.github.rhythmcache.dioxamine.scrcpy.config.ScrcpyCustomOptions

class ScrcpyScreenViewModelTest {

    private class FakeConfigBridge : ScrcpyConfigBridge {
        var customOptions = ScrcpyCustomOptions()
        val savedCustomValues = mutableMapOf<AddCustomDialogType, List<Int>>()
        val deviceConfigs = mutableMapOf<String, ScrcpyConfig>()
        val rememberFlags = mutableMapOf<String, Boolean>()

        override fun loadCustomOptions(appContext: Context?): ScrcpyCustomOptions = customOptions
        override fun saveCustomValues(appContext: Context?, type: AddCustomDialogType, values: List<Int>) {
            savedCustomValues[type] = values
        }
        override fun loadDeviceConfig(appContext: Context?, deviceKey: String): ScrcpyConfig? = deviceConfigs[deviceKey]
        override fun saveDeviceConfig(appContext: Context?, deviceKey: String, config: ScrcpyConfig) {
            deviceConfigs[deviceKey] = config
        }
        override fun isRememberEnabled(appContext: Context?, deviceKey: String?): Boolean =
            deviceKey != null && (rememberFlags[deviceKey] ?: false)
        override fun setRememberEnabled(appContext: Context?, deviceKey: String, enabled: Boolean) {
            rememberFlags[deviceKey] = enabled
        }
        override fun resetToDefaults(appContext: Context?, deviceKey: String) {
            deviceConfigs.remove(deviceKey)
            rememberFlags.remove(deviceKey)
        }
    }

    @Test
    fun syncConnectionState_loadsSavedConfigWhenNotMirroringAndSwitchesTabOnDisconnect() {
        val bridge = FakeConfigBridge()
        bridge.deviceConfigs["dev1"] = ScrcpyConfig(maxSize = 720, showFloatingNav = true)
        bridge.rememberFlags["dev1"] = true

        val vm = ScrcpyScreenViewModel(configBridge = bridge)
        var appliedNav = false
        vm.syncConnectionState(
            isDeviceConnected = true,
            deviceKey = "dev1",
            supportsCamera = true,
            supportsVirtual = true,
            isMirroring = false,
            activeSessionConfig = null,
            appContext = null
        ) { nav, _, _ -> appliedNav = nav }

        assertEquals(ScrcpyTab.CONFIGURATOR, vm.screenState.value.selectedTab)
        assertEquals(720, vm.screenState.value.config.maxSize)
        assertTrue(vm.screenState.value.rememberSettings)
        assertTrue(appliedNav)

        vm.syncConnectionState(
            isDeviceConnected = false,
            deviceKey = null,
            supportsCamera = true,
            supportsVirtual = true,
            isMirroring = false,
            activeSessionConfig = null,
            appContext = null
        ) { _, _, _ -> }

        assertEquals(ScrcpyTab.RECORDINGS, vm.screenState.value.selectedTab)
    }

    @Test
    fun confirmAddDialog_validatesPositiveIntAndSavesCustomValue() {
        val bridge = FakeConfigBridge()
        val vm = ScrcpyScreenViewModel(configBridge = bridge)

        vm.openAddDialog(AddCustomDialogType.FPS)
        vm.updateDialogInput("-5")
        vm.confirmAddDialog(null)
        assertTrue(vm.screenState.value.dialogErrorUseInvalidNum)
        assertEquals(AddCustomDialogType.FPS, vm.screenState.value.activeAddDialog)

        vm.updateDialogInput("90")
        vm.confirmAddDialog(null)
        assertFalse(vm.screenState.value.dialogErrorUseInvalidNum)
        assertNull(vm.screenState.value.activeAddDialog)
        assertEquals(listOf(90), vm.screenState.value.customFps)
        assertEquals(90, vm.screenState.value.config.maxFps)
        assertEquals(listOf(90), bridge.savedCustomValues[AddCustomDialogType.FPS])
    }

    @Test
    fun resetDefaults_clearsConfigAndEmitsToast() {
        val bridge = FakeConfigBridge()
        bridge.deviceConfigs["dev1"] = ScrcpyConfig(maxSize = 480)
        val vm = ScrcpyScreenViewModel(configBridge = bridge)

        vm.resetDefaults("dev1", null)
        assertEquals(ScrcpyConfig(), vm.screenState.value.config)
        assertNull(bridge.deviceConfigs["dev1"])
        assertEquals(R.string.scrcpy_settings_reset, (vm.toastEvent.value as ScrcpyScreenToast.Resource).resId)
    }
}
