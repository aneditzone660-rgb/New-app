package com.kazismodstube.admin.ui

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.kazismodstube.admin.data.AdminApiClient
import com.kazismodstube.admin.data.AdminSessionItem
import com.kazismodstube.admin.data.AdminUser
import com.kazismodstube.admin.data.AppRemoteConfig
import com.kazismodstube.admin.data.AuditLogItem
import com.kazismodstube.admin.data.BootstrapStatus
import com.kazismodstube.admin.data.DashboardSummary
import com.kazismodstube.admin.data.SecurityEventItem
import com.kazismodstube.admin.data.StatBucket
import com.kazismodstube.admin.data.VersionConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class AuthMode { LOGIN, BOOTSTRAP, RECOVER }

enum class AdminSection(val label: String) {
    DASHBOARD("Dashboard"),
    USERS("Users"),
    RELEASE("Updates"),
    SECURITY("Security"),
    SESSIONS("Sessions"),
}

data class AdminUiState(
    val serverUrl: String = "",
    val isDarkTheme: Boolean = true,
    val authMode: AuthMode = AuthMode.LOGIN,
    val bootstrapStatus: BootstrapStatus? = null,
    val accessToken: String? = null,
    val currentUser: AdminUser? = null,
    val pendingRecoveryCodes: List<String> = emptyList(),
    val activeSection: AdminSection = AdminSection.DASHBOARD,
    val isBusy: Boolean = false,
    val bannerMessage: String? = null,
    val errorMessage: String? = null,
    val dashboard: DashboardSummary? = null,
    val users: List<AdminUser> = emptyList(),
    val versionConfig: VersionConfig? = null,
    val appConfig: AppRemoteConfig? = null,
    val stats: List<StatBucket> = emptyList(),
    val securityEvents: List<SecurityEventItem> = emptyList(),
    val auditLogs: List<AuditLogItem> = emptyList(),
    val sessions: List<AdminSessionItem> = emptyList(),
)

class AdminViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("kazis_admin_prefs", 0)
    private val deviceId: String = prefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
        prefs.edit().putString("device_id", it).apply()
    }
    private val deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim().ifBlank { "Android Device" }

    private val _state = MutableStateFlow(
        AdminUiState(serverUrl = prefs.getString("server_url", "").orEmpty())
    )
    val state: StateFlow<AdminUiState> = _state.asStateFlow()

    fun toggleTheme() = _state.update { it.copy(isDarkTheme = !it.isDarkTheme) }

    fun setAuthMode(mode: AuthMode) = _state.update { it.copy(authMode = mode, errorMessage = null, bannerMessage = null) }

    fun selectSection(section: AdminSection) {
        _state.update { it.copy(activeSection = section, errorMessage = null) }
        refreshAllData()
    }

    fun clearMessages() = _state.update { it.copy(errorMessage = null, bannerMessage = null) }

    fun dismissRecoveryCodes() = _state.update { it.copy(pendingRecoveryCodes = emptyList()) }

    fun updateServerUrl(url: String) {
        _state.update { it.copy(serverUrl = url) }
        prefs.edit().putString("server_url", url.trim()).apply()
    }

    fun checkServerStatus() {
        val url = _state.value.serverUrl.trim()
        if (AdminApiClient.normalizeHttpsBaseUrl(url) == null) {
            _state.update { it.copy(errorMessage = "Enter a valid public https:// server URL.") }
            return
        }
        prefs.edit().putString("server_url", url).apply()
        _state.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
        viewModelScope.launch {
            AdminApiClient.getBootstrapStatus(url).fold(
                onSuccess = { st ->
                    _state.update {
                        it.copy(
                            isBusy = false,
                            bootstrapStatus = st,
                            authMode = if (st.initialized) AuthMode.LOGIN else AuthMode.BOOTSTRAP,
                            bannerMessage = if (st.initialized) {
                                "Server connected. Sign in with your Admin credentials."
                            } else {
                                "Fresh server detected. Complete one-time Super Admin setup."
                            },
                        )
                    }
                },
                onFailure = { err ->
                    _state.update { it.copy(isBusy = false, errorMessage = err.message ?: "Connection failed.") }
                },
            )
        }
    }

    fun bootstrap(email: String, displayName: String, password: String, bootstrapToken: String) {
        val url = _state.value.serverUrl.trim()
        _state.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
        viewModelScope.launch {
            AdminApiClient.bootstrap(url, email, displayName, password, bootstrapToken, deviceId, deviceName).fold(
                onSuccess = { res ->
                    _state.update {
                        it.copy(
                            isBusy = false,
                            accessToken = res.accessToken,
                            currentUser = res.user,
                            pendingRecoveryCodes = res.recoveryCodes,
                            bannerMessage = "Super Admin created. Save your recovery codes offline!",
                        )
                    }
                    refreshAllData()
                },
                onFailure = { err ->
                    _state.update { it.copy(isBusy = false, errorMessage = err.message ?: "Setup failed.") }
                },
            )
        }
    }

    fun login(email: String, password: String) {
        val url = _state.value.serverUrl.trim()
        _state.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
        viewModelScope.launch {
            AdminApiClient.login(url, email, password, deviceId, deviceName).fold(
                onSuccess = { res ->
                    _state.update {
                        it.copy(
                            isBusy = false,
                            accessToken = res.accessToken,
                            currentUser = res.user,
                            activeSection = AdminSection.DASHBOARD,
                            bannerMessage = "Signed in as ${res.user.email}.",
                        )
                    }
                    refreshAllData()
                },
                onFailure = { err ->
                    _state.update { it.copy(isBusy = false, errorMessage = err.message ?: "Sign in failed.") }
                },
            )
        }
    }

    fun recover(email: String, recoveryCode: String, newPassword: String, revokeAll: Boolean) {
        val url = _state.value.serverUrl.trim()
        _state.update { it.copy(isBusy = true, errorMessage = null, bannerMessage = null) }
        viewModelScope.launch {
            AdminApiClient.recoverPassword(url, email, recoveryCode, newPassword, revokeAll).fold(
                onSuccess = { revoked ->
                    _state.update {
                        it.copy(
                            isBusy = false,
                            authMode = AuthMode.LOGIN,
                            bannerMessage = "Password reset complete. Revoked $revoked session(s). Sign in now.",
                        )
                    }
                },
                onFailure = { err ->
                    _state.update { it.copy(isBusy = false, errorMessage = err.message ?: "Recovery failed.") }
                },
            )
        }
    }

    fun logout() {
        val url = _state.value.serverUrl.trim()
        val token = _state.value.accessToken
        if (!token.isNullOrBlank()) {
            viewModelScope.launch {
                AdminApiClient.logout(url, token)
            }
        }
        _state.update {
            AdminUiState(
                serverUrl = it.serverUrl,
                isDarkTheme = it.isDarkTheme,
                authMode = AuthMode.LOGIN,
                bannerMessage = "Signed out securely.",
            )
        }
    }

    fun refreshAllData() {
        val url = _state.value.serverUrl.trim()
        val token = _state.value.accessToken ?: return
        _state.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            val dash = AdminApiClient.getDashboard(url, token)
            val users = AdminApiClient.listUsers(url, token)
            val ver = AdminApiClient.getVersion(url, token)
            val cfg = AdminApiClient.getAppConfig(url, token)
            val stats = AdminApiClient.getStats(url, token)
            val sec = AdminApiClient.getSecurityEvents(url, token)
            val audits = AdminApiClient.getAuditLogs(url, token)
            val sessions = AdminApiClient.listSessions(url, token)

            val firstError = listOf(dash, users, ver, cfg, stats, sec, audits, sessions)
                .firstOrNull { it.isFailure }?.exceptionOrNull()?.message

            if (firstError != null && (firstError.contains("401") || firstError.contains("revoked", true) || firstError.contains("expired", true))) {
                _state.update {
                    AdminUiState(
                        serverUrl = it.serverUrl,
                        isDarkTheme = it.isDarkTheme,
                        errorMessage = "Session expired or revoked. Please sign in again.",
                    )
                }
                return@launch
            }

            _state.update {
                it.copy(
                    isBusy = false,
                    errorMessage = firstError,
                    dashboard = dash.getOrNull() ?: it.dashboard,
                    users = users.getOrNull() ?: it.users,
                    versionConfig = ver.getOrNull() ?: it.versionConfig,
                    appConfig = cfg.getOrNull() ?: it.appConfig,
                    stats = stats.getOrNull() ?: it.stats,
                    securityEvents = sec.getOrNull() ?: it.securityEvents,
                    auditLogs = audits.getOrNull() ?: it.auditLogs,
                    sessions = sessions.getOrNull() ?: it.sessions,
                )
            }
        }
    }

    fun setUserStatus(userId: Int, status: String) {
        val url = _state.value.serverUrl.trim()
        val token = _state.value.accessToken ?: return
        _state.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            AdminApiClient.updateUserStatus(url, token, userId, status).fold(
                onSuccess = {
                    _state.update { it.copy(bannerMessage = "Updated user status to $status.") }
                    refreshAllData()
                },
                onFailure = { err -> _state.update { it.copy(isBusy = false, errorMessage = err.message) } },
            )
        }
    }

    fun saveVersionConfig(cfg: VersionConfig) {
        val url = _state.value.serverUrl.trim()
        val token = _state.value.accessToken ?: return
        _state.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            AdminApiClient.updateVersion(url, token, cfg).fold(
                onSuccess = {
                    _state.update { it.copy(bannerMessage = "Release v${cfg.latestVersionName} published to /api/app/config.") }
                    refreshAllData()
                },
                onFailure = { err -> _state.update { it.copy(isBusy = false, errorMessage = err.message) } },
            )
        }
    }

    fun saveAppConfig(cfg: AppRemoteConfig) {
        val url = _state.value.serverUrl.trim()
        val token = _state.value.accessToken ?: return
        _state.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            AdminApiClient.updateAppConfig(url, token, cfg).fold(
                onSuccess = {
                    _state.update { it.copy(bannerMessage = "App configuration saved.") }
                    refreshAllData()
                },
                onFailure = { err -> _state.update { it.copy(isBusy = false, errorMessage = err.message) } },
            )
        }
    }

    fun revokeSession(sessionId: Int) {
        val url = _state.value.serverUrl.trim()
        val token = _state.value.accessToken ?: return
        _state.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            AdminApiClient.revokeSession(url, token, sessionId).fold(
                onSuccess = {
                    _state.update { it.copy(bannerMessage = "Revoked session #$sessionId.") }
                    refreshAllData()
                },
                onFailure = { err -> _state.update { it.copy(isBusy = false, errorMessage = err.message) } },
            )
        }
    }

    fun emergencyRevokeAll(includeCurrent: Boolean) {
        val url = _state.value.serverUrl.trim()
        val token = _state.value.accessToken ?: return
        _state.update { it.copy(isBusy = true, errorMessage = null) }
        viewModelScope.launch {
            AdminApiClient.revokeAllSessions(url, token, includeCurrent).fold(
                onSuccess = { count ->
                    if (includeCurrent) {
                        _state.update {
                            AdminUiState(
                                serverUrl = it.serverUrl,
                                isDarkTheme = it.isDarkTheme,
                                bannerMessage = "Emergency revoke completed ($count sessions ended).",
                            )
                        }
                    } else {
                        _state.update { it.copy(bannerMessage = "Revoked $count other device session(s).") }
                        refreshAllData()
                    }
                },
                onFailure = { err -> _state.update { it.copy(isBusy = false, errorMessage = err.message) } },
            )
        }
    }
}
