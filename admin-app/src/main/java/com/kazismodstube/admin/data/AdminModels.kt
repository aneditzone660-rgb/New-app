package com.kazismodstube.admin.data

data class AdminUser(
    val id: Int,
    val email: String,
    val displayName: String,
    val role: String,
    val status: String,
    val failedAttempts: Int = 0,
    val createdAt: Long = 0L,
    val lastLoginAt: Long? = null,
)

data class BootstrapStatus(
    val initialized: Boolean,
    val requiresBootstrapToken: Boolean,
)

data class AuthSessionResult(
    val accessToken: String,
    val sessionId: Int,
    val expiresAt: Long,
    val user: AdminUser,
    val recoveryCodes: List<String> = emptyList(),
)

data class DashboardSummary(
    val totalUsers: Int,
    val activeUsers: Int,
    val activeSessions: Int,
    val securityAlerts24h: Int,
    val downloads24h: Int,
    val totalDownloads: Int,
    val latestVersionCode: Int,
    val latestVersionName: String,
    val mandatoryUpdate: Boolean,
    val maintenanceMode: Boolean,
    val currentAdminEmail: String,
    val currentAdminRole: String,
)

data class VersionConfig(
    val latestVersionCode: Int,
    val latestVersionName: String,
    val minSupportedVersionCode: Int,
    val mandatoryUpdate: Boolean,
    val updateTitle: String,
    val updateNotes: String,
    val apkDownloadUrl: String,
    val updatedAt: Long = 0L,
)

data class AppRemoteConfig(
    val maintenanceMode: Boolean,
    val announcement: String,
    val maxConcurrentDownloads: Int,
    val adultModeGloballyEnabled: Boolean,
    val defaultLanguage: String,
    val updatedAt: Long = 0L,
)

data class StatBucket(
    val eventType: String,
    val count: Int,
)

data class SecurityEventItem(
    val id: Int,
    val severity: String,
    val eventType: String,
    val actorEmail: String,
    val deviceName: String,
    val details: String,
    val createdAt: Long,
)

data class AuditLogItem(
    val id: Int,
    val actorEmail: String,
    val action: String,
    val target: String,
    val details: String,
    val createdAt: Long,
)

data class AdminSessionItem(
    val id: Int,
    val userId: Int,
    val email: String,
    val deviceId: String,
    val deviceName: String,
    val createdAt: Long,
    val lastSeenAt: Long,
    val expiresAt: Long,
    val revokedAt: Long?,
    val isCurrent: Boolean,
    val isActive: Boolean,
)
