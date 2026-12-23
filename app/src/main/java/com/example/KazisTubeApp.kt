package com.example

import android.app.Application
import com.example.data.db.KazisTubeDatabase
import com.example.data.repository.KazisRepository
import com.example.download.KazisDownloadManager
import com.example.media.MediaExtractorEngine

class KazisTubeApp : Application() {

    lateinit var database: KazisTubeDatabase
        private set

    lateinit var repository: KazisRepository
        private set

    lateinit var extractorEngine: MediaExtractorEngine
        private set

    lateinit var downloadManager: KazisDownloadManager
        private set

    override fun onCreate() {
        super.onCreate()
        database = KazisTubeDatabase.getInstance(this)
        repository = KazisRepository(database)
        extractorEngine = MediaExtractorEngine()
        downloadManager = KazisDownloadManager(
            context = this,
            repository = repository,
            okHttpClient = extractorEngine.okHttpClient,
            extractorEngine = extractorEngine,
        )
    }
}
