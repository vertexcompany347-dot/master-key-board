package com.smartkey.keyboard.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.smartkey.keyboard.auth.AuthUiState
import com.smartkey.keyboard.ui.screens.ClipboardHistoryScreen
import com.smartkey.keyboard.ui.screens.CustomizeKeyboardScreen
import com.smartkey.keyboard.ui.screens.HomeSetupScreen
import com.smartkey.keyboard.ui.screens.LoginScreen
import com.smartkey.keyboard.ui.screens.SettingsPrivacyScreen
import com.smartkey.keyboard.ui.theme.SmartKeyAppTheme

private enum class AppTab(
    val key: String,
    val label: String,
    val icon: ImageVector
) {
    HOME(MainActivity.TAB_HOME, "Home", Icons.Default.Home),
    CLIPBOARD(MainActivity.TAB_CLIPBOARD, "Clipboard", Icons.Default.ContentPaste),
    CUSTOMIZE(MainActivity.TAB_CUSTOMIZE, "Themes", Icons.Default.Palette),
    SETTINGS(MainActivity.TAB_SETTINGS, "Settings", Icons.Default.Settings)
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private val requestedTabState = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestedTabState.value = intent?.getStringExtra(EXTRA_OPEN_TAB)

        setContent {
            SmartKeyAppTheme {
                val authState by viewModel.authState.collectAsState()
                val isLoggingIn by viewModel.isLoggingIn.collectAsState()
                val loginError by viewModel.loginError.collectAsState()
                val config by viewModel.config.collectAsState()
                val imeStatus by viewModel.imeStatus.collectAsState()
                val allActive by viewModel.allActiveEntries.collectAsState()
                val filteredEntries by viewModel.filteredEntries.collectAsState()
                val searchQuery by viewModel.searchQuery.collectAsState()
                val filterMode by viewModel.filterMode.collectAsState()
                val nowMillis by viewModel.nowMillis.collectAsState()
                val scratchpadText by viewModel.scratchpadText.collectAsState()
                val bannerMessage by viewModel.statusBannerMessage.collectAsState()

                val snackbarHostState = remember { SnackbarHostState() }
                LaunchedEffect(bannerMessage) {
                    val msg = bannerMessage
                    if (msg != null) {
                        snackbarHostState.showSnackbar(msg)
                        viewModel.clearBannerMessage()
                    }
                }

                when (val currentAuth = authState) {
                    is AuthUiState.LoggedOut -> {
                        Scaffold(
                            snackbarHost = { SnackbarHost(snackbarHostState) }
                        ) { innerPadding ->
                            LoginScreen(
                                isApiConfigured = viewModel.isApiConfigured,
                                isLoggingIn = isLoggingIn,
                                errorMessage = loginError ?: currentAuth.lockReason,
                                onLogin = viewModel::login,
                                modifier = Modifier.padding(innerPadding)
                            )
                        }
                    }

                    is AuthUiState.Authenticated -> {
                        var selectedTabKey by rememberSaveable { mutableStateOf(AppTab.HOME.key) }
                        val requestedTab by requestedTabState

                        LaunchedEffect(requestedTab) {
                            if (requestedTab != null && AppTab.entries.any { it.key == requestedTab }) {
                                selectedTabKey = requestedTab!!
                                requestedTabState.value = null
                            }
                        }

                        Scaffold(
                            snackbarHost = { SnackbarHost(snackbarHostState) },
                            bottomBar = {
                                NavigationBar {
                                    AppTab.entries.forEach { tab ->
                                        NavigationBarItem(
                                            selected = selectedTabKey == tab.key,
                                            onClick = { selectedTabKey = tab.key },
                                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                                            label = { Text(tab.label) }
                                        )
                                    }
                                }
                            }
                        ) { innerPadding ->
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(innerPadding)
                            ) {
                                when (selectedTabKey) {
                                    AppTab.HOME.key -> HomeSetupScreen(
                                        imeStatus = imeStatus,
                                        entries = allActive,
                                        authState = currentAuth,
                                        onVerifySession = { viewModel.syncAccountStatusIfOnline(force = true) },
                                        onSignOut = viewModel::logout,
                                        onOpenClipboardTab = { selectedTabKey = AppTab.CLIPBOARD.key },
                                        onSaveSampleClip = { viewModel.saveManualText(it) },
                                        onRefreshStatus = { viewModel.refreshImeStatus() }
                                    )

                                    AppTab.CLIPBOARD.key -> ClipboardHistoryScreen(
                                        entries = filteredEntries,
                                        totalActiveCount = allActive.size,
                                        searchQuery = searchQuery,
                                        filterMode = filterMode,
                                        nowMillis = nowMillis,
                                        scratchpadText = scratchpadText,
                                        onSearchQueryChange = viewModel::onSearchQueryChange,
                                        onFilterModeChange = viewModel::onFilterModeChange,
                                        onScratchpadChange = viewModel::onScratchpadTextChange,
                                        onPaste = viewModel::pasteEntryToScratchpad,
                                        onPasteSingleNumber = viewModel::pasteSingleTextToScratchpad,
                                        onDeleteSingleNumber = viewModel::deleteSingleNumberFromEntry,
                                        onPasteAllEntries = viewModel::pasteAllEntriesToScratchpad,
                                        onDelete = viewModel::deleteEntry,
                                        onClearAll = viewModel::clearAll,
                                        onRefreshClipboard = viewModel::forceCaptureFromClipboard
                                    )

                                    AppTab.CUSTOMIZE.key -> CustomizeKeyboardScreen(
                                        config = config,
                                        onUpdateConfig = viewModel::updateConfig,
                                        onResetDefaults = viewModel::resetCustomizationDefaults,
                                        onOpenClipboardTab = { selectedTabKey = AppTab.CLIPBOARD.key }
                                    )

                                    AppTab.SETTINGS.key -> SettingsPrivacyScreen(
                                        config = config,
                                        activeEntryCount = allActive.size,
                                        authState = currentAuth,
                                        onVerifySession = { viewModel.syncAccountStatusIfOnline(force = true) },
                                        onSignOut = viewModel::logout,
                                        onUpdateConfig = viewModel::updateConfig,
                                        onClearAllData = { viewModel.clearAll(includePinned = true) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        requestedTabState.value = intent.getStringExtra(EXTRA_OPEN_TAB)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshImeStatus()
        viewModel.syncAccountStatusIfOnline(force = false)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && viewModel.authState.value is AuthUiState.Authenticated) {
            // Android 10–15 requires window focus before reading system ClipboardManager
            viewModel.captureClipboardOnFocus()
        }
    }

    companion object {
        const val EXTRA_OPEN_TAB = "extra_open_tab"
        const val TAB_HOME = "home"
        const val TAB_CLIPBOARD = "clipboard"
        const val TAB_CUSTOMIZE = "customize"
        const val TAB_SETTINGS = "settings"
    }
}
