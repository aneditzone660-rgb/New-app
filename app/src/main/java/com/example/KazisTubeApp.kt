package com.example

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.VideoFrameDecoder
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.example.data.db.KazisTubeDatabase
import com.example.data.db.KazisWorkspaceDatabase
import com.example.data.repository.KazisRepository
import com.example.download.KazisDownloadManager
import com.example.media.MediaExtractorEngine
import com.example.vault.VaultCryptoManager

class KazisTubeApp : Application(), ImageLoaderFactory {

    lateinit var database: KazisTubeDatabase
        private set

    lateinit var workspaceDatabase: KazisWorkspaceDatabase
        private set

    lateinit var repository: KazisRepository
        private set

    lateinit var extractorEngine: MediaExtractorEngine
        private set

    lateinit var downloadManager: KazisDownloadManager
        private set

    lateinit var vaultCrypto: VaultCryptoManager
        private set

    lateinit var adultSecurity: com.kazistube.adultmode.security.AdultModeSecurityManager
        private set

    lateinit var adultStore: com.kazistube.adultmode.data.AdultIsolatedStore
        private set

    override fun onCreate() {
        super.onCreate()
        database = KazisTubeDatabase.getInstance(this)
        workspaceDatabase = KazisWorkspaceDatabase.getInstance(this)
        repository = KazisRepository(database, workspaceDatabase)
        extractorEngine = MediaExtractorEngine()
        vaultCrypto = VaultCryptoManager(this)
        adultSecurity = com.kazistube.adultmode.security.AdultModeSecurityManager(
            context = this,
            emailOtpProvider = com.kazistube.adultmode.security.HttpEmailOtpProvider.createFromBaseUrl(
                BuildConfig.ADULT_OTP_BASE_URL
            ),
        )
        adultStore = com.kazistube.adultmode.data.AdultIsolatedStore(adultSecurity)
        downloadManager = KazisDownloadManager(
            context = this,
            repository = repository,
            okHttpClient = extractorEngine.okHttpClient,
            extractorEngine = extractorEngine,
        )
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient { extractorEngine.okHttpClient }
            .components {
                add(VideoFrameDecoder.Factory())
            }
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("image_cache"))
                    .maxSizePercent(0.03)
                    .build()
            }
            .crossfade(true)
            .build()
    }
}
