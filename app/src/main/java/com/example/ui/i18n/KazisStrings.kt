package com.example.ui.i18n

import androidx.compose.runtime.staticCompositionLocalOf

enum class AppLanguage(val code: String, val displayLabel: String) {
    ENGLISH("EN", "English"),
    BENGALI("BN", "বাংলা"),
    ;

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}

data class KazisStrings(
    val language: AppLanguage,
    val byline: String,
    val navHome: String,
    val navBrowser: String,
    val navDownloads: String,
    val navGallery: String,
    val navSettings: String,
    val searchPlaceholder: String,
    val settingsTitle: String,
    val settingsSubtitle: String,
    val sectionLibrary: String,
    val sectionAppearance: String,
    val sectionLanguage: String,
    val sectionUpdates: String,
    val languageLabel: String,
    val languageSubtitle: String,
    val checkUpdatesNow: String,
    val adminServerUrlLabel: String,
    val maintenanceNoticeTitle: String,
    val updateAvailableTitle: String,
    val mandatoryUpdateTitle: String,
    val updateNow: String,
    val dismiss: String,
    val aboutTitle: String,
    val quickActions: String,
    val recentDownloads: String,
)

private val EnglishStrings = KazisStrings(
    language = AppLanguage.ENGLISH,
    byline = "by KazisMods",
    navHome = "Home",
    navBrowser = "Browser",
    navDownloads = "Downloads",
    navGallery = "Gallery",
    navSettings = "Settings",
    searchPlaceholder = "Search Google or paste video URL…",
    settingsTitle = "Settings",
    settingsSubtitle = "Appearance, language, browser, downloads, gallery, vault & updates",
    sectionLibrary = "Library & Shortcuts",
    sectionAppearance = "Appearance",
    sectionLanguage = "Language / ভাষা",
    sectionUpdates = "App Updates & Remote Config",
    languageLabel = "Display Language",
    languageSubtitle = "Switch smoothly between English and বাংলা",
    checkUpdatesNow = "Check for Updates",
    adminServerUrlLabel = "Update Server HTTPS URL (optional)",
    maintenanceNoticeTitle = "Maintenance Notice",
    updateAvailableTitle = "Update Available",
    mandatoryUpdateTitle = "Required Update",
    updateNow = "Open Update",
    dismiss = "Later",
    aboutTitle = "About KazisTube",
    quickActions = "Quick Actions",
    recentDownloads = "Recent Downloads",
)

private val BengaliStrings = KazisStrings(
    language = AppLanguage.BENGALI,
    byline = "KazisMods দ্বারা",
    navHome = "হোম",
    navBrowser = "ব্রাউজার",
    navDownloads = "ডাউনলোড",
    navGallery = "গ্যালারি",
    navSettings = "সেটিংস",
    searchPlaceholder = "ওয়েবে খুঁজুন বা ভিডিও লিংক পেস্ট করুন…",
    settingsTitle = "সেটিংস",
    settingsSubtitle = "থিম, ভাষা, ব্রাউজার, ডাউনলোড, গ্যালারি, ভল্ট ও আপডেট",
    sectionLibrary = "লাইব্রেরি ও শর্টকাট",
    sectionAppearance = "থিম ও লুক",
    sectionLanguage = "ভাষা / Language",
    sectionUpdates = "অ্যাপ আপডেট ও রিমোট কনফিগ",
    languageLabel = "প্রদর্শন ভাষা",
    languageSubtitle = "ইংরেজি ও বাংলার মধ্যে দ্রুত পরিবর্তন করুন",
    checkUpdatesNow = "আপডেট পরীক্ষা করুন",
    adminServerUrlLabel = "আপডেট সার্ভার HTTPS লিংক (ঐচ্ছিক)",
    maintenanceNoticeTitle = "মেইনটেন্যান্স বিজ্ঞপ্তি",
    updateAvailableTitle = "নতুন আপডেট পাওয়া গেছে",
    mandatoryUpdateTitle = "বাধ্যতামূলক আপডেট",
    updateNow = "আপডেট খুলুন",
    dismiss = "পরে",
    aboutTitle = "KazisTube সম্পর্কে",
    quickActions = "কুইক অ্যাকশন",
    recentDownloads = "সাম্প্রতিক ডাউনলোড",
)

fun kazisStringsFor(language: AppLanguage): KazisStrings = when (language) {
    AppLanguage.ENGLISH -> EnglishStrings
    AppLanguage.BENGALI -> BengaliStrings
}

val LocalKazisStrings = staticCompositionLocalOf { EnglishStrings }
