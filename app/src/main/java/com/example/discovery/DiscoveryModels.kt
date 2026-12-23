package com.example.discovery

enum class DiscoveryCategory(val label: String, val searchTerms: String) {
    TRENDING("Trending", "nature documentary"),
    MUSIC("Music", "music concert"),
    ENTERTAINMENT("Entertainment", "animation comedy"),
    TECHNOLOGY("Technology", "technology science"),
    EDUCATION("Education", "education lecture"),
    GAMING("Gaming", "video game"),
    SPORTS("Sports", "sports athletics"),
    MOVIES("Movies", "classic film"),
}

enum class DiscoverySource(val label: String, val requiresKey: Boolean) {
    INTERNET_ARCHIVE("Internet Archive", false),
    WIKIMEDIA("Wikimedia Commons", false),
    PEXELS("Pexels", true),
    PIXABAY("Pixabay", true),
    YOUTUBE("YouTube", true),
}

data class DiscoveredVideo(
    val id: String,
    val title: String,
    val description: String,
    val source: DiscoverySource,
    val thumbnailUrl: String,
    val watchUrl: String,
    val directMediaUrl: String = "",
    val durationSeconds: Double = 0.0,
    val width: Int = 0,
    val height: Int = 0,
    val author: String = "",
    val licenseInfo: String = "See source license",
    val isDirectlyDownloadable: Boolean = false,
)

data class DiscoveryPageResult(
    val videos: List<DiscoveredVideo>,
    val hasMore: Boolean,
    val page: Int,
    val activeSources: List<String>,
    val error: String? = null,
)
