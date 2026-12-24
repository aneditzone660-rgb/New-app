package com.example.model

enum class MediaKind(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    HLS_STREAM("HLS Stream"),
    DASH_STREAM("DASH Stream"),
    DRM_PROTECTED("Protected (DRM)"),
}

enum class DetectionSource(val label: String) {
    AUTO_NETWORK("Auto Network"),
    AUTO_DOM("Auto DOM"),
    MANUAL_SCAN("Manual Scan"),
    MANIFEST_PARSER("Manifest"),
    SELF_HOSTED_YTDLP("Self-Hosted Extractor"),
}

data class MediaFormatOption(
    val id: String,
    val url: String,
    val container: String,          // e.g., MP4, WebM, TS, MP3, M4A
    val resolutionLabel: String,    // e.g., 1080p, 720p, 480p, Audio
    val mimeType: String,
    val fileSizeBytes: Long = -1L,
    val bitrateBps: Long = -1L,
    val isAudioOnly: Boolean = false,
    val isHls: Boolean = false,
    val isDash: Boolean = false,
    val requiresMuxing: Boolean = false,
    val supportsResume: Boolean = false,
    val isDrmProtected: Boolean = false,
    val codecs: String = "",
    val note: String = "",
    val audioStreamUrl: String = "",
    val isEstimatedSize: Boolean = false,
)

data class DetectedMedia(
    val id: String,
    val title: String,
    val sourcePageUrl: String,
    val primaryUrl: String,
    val thumbnailUrl: String = "",
    val kind: MediaKind,
    val source: DetectionSource,
    val durationSeconds: Double? = null,
    val formats: List<MediaFormatOption> = emptyList(),
    val isDrmProtected: Boolean = false,
    val note: String = "",
    val detectedAt: Long = System.currentTimeMillis(),
)

data class ExtractionResult(
    val pageUrl: String,
    val candidates: List<DetectedMedia>,
    val statusMessage: String,
    val usedSelfHostedBackend: Boolean = false,
    val isUnsupportedPlatform: Boolean = false,
    val needsBackendHint: Boolean = false,
    val error: String? = null,
)

data class BrowserTab(
    val id: String,
    val title: String = "New Tab",
    val url: String = "https://www.google.com",
    val progress: Int = 0,
    val isLoading: Boolean = false,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val errorDescription: String? = null,
    val errorTitle: String? = null,
    val errorIsOffline: Boolean = false,
    val errorHttpCode: Int = 0,
    val detectedMedia: List<DetectedMedia> = emptyList(),
    val lastScannedAt: Long = 0L,
)
