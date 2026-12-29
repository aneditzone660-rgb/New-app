package com.kazismodstube.admin

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kazismodstube.admin.theme.KazisAdminTheme
import com.kazismodstube.admin.ui.AdminAuthScreen
import com.kazismodstube.admin.ui.AdminConsoleHeader
import com.kazismodstube.admin.ui.AdminSection
import com.kazismodstube.admin.ui.AdminViewModel
import com.kazismodstube.admin.ui.DashboardSection
import com.kazismodstube.admin.ui.RecoveryCodesDialog
import com.kazismodstube.admin.ui.ReleaseAndConfigSection
import com.kazismodstube.admin.ui.SecurityAndAuditSection
import com.kazismodstube.admin.ui.SessionsSection
import com.kazismodstube.admin.ui.UsersSection

class MainActivity : ComponentActivity() {
    private val viewModel: AdminViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Prevent screenshots/screen-recording of sensitive admin credentials, recovery codes, and sessions
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            KazisAdminRoot(viewModel = viewModel)
        }
    }
}

@Composable
private fun KazisAdminRoot(viewModel: AdminViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    KazisAdminTheme(darkTheme = state.isDarkTheme) {
        if (state.accessToken.isNullOrBlank()) {
            Scaffold(contentWindowInsets = WindowInsets.safeDrawing) { padding ->
                AdminAuthScreen(
                    state = state,
                    onServerUrlChange = viewModel::updateServerUrl,
                    onCheckServer = viewModel::checkServerStatus,
                    onSelectMode = viewModel::setAuthMode,
                    onLogin = viewModel::login,
                    onBootstrap = viewModel::bootstrap,
                    onRecover = viewModel::recover,
                    modifier = Modifier.padding(padding),
                )
            }
            return@KazisAdminTheme
        }

        if (state.activeSection != AdminSection.DASHBOARD) {
            BackHandler { viewModel.selectSection(AdminSection.DASHBOARD) }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 840.dp
            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            AdminSection.entries.forEach { section ->
                                NavigationBarItem(
                                    selected = state.activeSection == section,
                                    onClick = { viewModel.selectSection(section) },
                                    icon = { Icon(sectionIcon(section), contentDescription = section.label) },
                                    label = { Text(section.label, maxLines = 1) },
                                    modifier = Modifier.testTag("admin_nav_${section.name.lowercase()}"),
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    if (useRail) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.windowInsetsPadding(WindowInsets.safeDrawing),
                        ) {
                            AdminSection.entries.forEach { section ->
                                NavigationRailItem(
                                    selected = state.activeSection == section,
                                    onClick = { viewModel.selectSection(section) },
                                    icon = { Icon(sectionIcon(section), contentDescription = section.label) },
                                    label = { Text(section.label) },
                                    modifier = Modifier.testTag("admin_rail_${section.name.lowercase()}"),
                                )
                            }
                        }
                    }
                    Column(modifier = Modifier.weight(1f).fillMaxSize()) {
                        AdminConsoleHeader(
                            title = state.activeSection.label,
                            subtitle = state.currentUser?.let { "${it.role} • ${it.email}" }.orEmpty(),
                            isBusy = state.isBusy,
                            onRefresh = viewModel::refreshAllData,
                            onLogout = viewModel::logout,
                        )
                        Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                            when (state.activeSection) {
                                AdminSection.DASHBOARD -> DashboardSection(state)
                                AdminSection.USERS -> UsersSection(state, viewModel::setUserStatus)
                                AdminSection.RELEASE -> ReleaseAndConfigSection(
                                    state = state,
                                    onSaveVersion = viewModel::saveVersionConfig,
                                    onSaveConfig = viewModel::saveAppConfig,
                                )
                                AdminSection.SECURITY -> SecurityAndAuditSection(state)
                                AdminSection.SESSIONS -> SessionsSection(
                                    state = state,
                                    onRevokeSession = viewModel::revokeSession,
                                    onEmergencyRevokeAll = viewModel::emergencyRevokeAll,
                                )
                            }
                        }
                    }
                }
            }
        }

        if (state.pendingRecoveryCodes.isNotEmpty()) {
            RecoveryCodesDialog(
                codes = state.pendingRecoveryCodes,
                onDismiss = viewModel::dismissRecoveryCodes,
            )
        }
    }
}

private fun sectionIcon(section: AdminSection) = when (section) {
    AdminSection.DASHBOARD -> Icons.Rounded.Dashboard
    AdminSection.USERS -> Icons.Rounded.Group
    AdminSection.RELEASE -> Icons.Rounded.SystemUpdate
    AdminSection.SECURITY -> Icons.Rounded.Shield
    AdminSection.SESSIONS -> Icons.Rounded.Devices
}
