package com.robin.facedemo.di

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.robin.facedemo.data.backup.FaceLibraryBackupManager
import com.robin.facedemo.data.local.AppSettingsStore
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.data.local.db.FaceDatabase
import com.robin.facedemo.data.repository.FaceRepositoryImpl
import com.robin.facedemo.data.repository.HistoryRepositoryImpl
import com.robin.facedemo.domain.repository.FaceRepository
import com.robin.facedemo.domain.repository.HistoryRepository
import com.robin.facedemo.domain.service.EmbeddingIndexCache
import com.robin.facedemo.domain.service.FaceCompareService
import com.robin.facedemo.domain.service.PrivacyLockManager
import com.robin.facedemo.engine.FaceEngine
import com.robin.facedemo.engine.OnnxInsightFaceEngine
import com.robin.facedemo.ui.compare.CompareViewModel
import com.robin.facedemo.ui.history.HistoryViewModel
import com.robin.facedemo.ui.list.FaceListViewModel
import com.robin.facedemo.ui.scan.FaceScanViewModel
import com.robin.facedemo.ui.settings.SettingsViewModel

fun interface UriDisplayNameResolver {
    fun resolve(uri: Uri): String?
}

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val settingsStore: AppSettingsStore by lazy { AppSettingsStore(appContext) }

    val privacyLockManager: PrivacyLockManager by lazy {
        PrivacyLockManager(
            initialLockEnabled = settingsStore.current.biometricLockEnabled,
            clockMs = { SystemClock.elapsedRealtime() }
        )
    }

    val faceDatabase: FaceDatabase by lazy { FaceDatabase.create(appContext) }

    val faceStorage: FaceStorage by lazy { FaceStorage(appContext) }

    val faceRepository: FaceRepository by lazy {
        FaceRepositoryImpl(faceDatabase.faceDao(), faceStorage)
    }

    val historyRepository: HistoryRepository by lazy {
        HistoryRepositoryImpl(faceDatabase.historyDao())
    }

    val embeddingIndexCache: EmbeddingIndexCache by lazy { EmbeddingIndexCache() }

    val backupManager: FaceLibraryBackupManager by lazy {
        FaceLibraryBackupManager(appContext, faceDatabase.faceDao(), faceStorage)
    }

    val faceEngine: FaceEngine by lazy {
        OnnxInsightFaceEngine(appContext)
    }

    val faceCompareService: FaceCompareService by lazy {
        FaceCompareService(engine = faceEngine, indexCache = embeddingIndexCache)
    }

    val uriDisplayNameResolver: UriDisplayNameResolver = UriDisplayNameResolver { uri ->
        try {
            appContext.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) cursor.getString(idx) else null
                    } else null
                }
        } catch (_: Exception) {
            null
        }
    }

    val viewModelFactory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return when {
                modelClass.isAssignableFrom(CompareViewModel::class.java) ->
                    CompareViewModel(
                        appContext = appContext,
                        compareService = faceCompareService,
                        faceEngine = faceEngine,
                        faceRepository = faceRepository,
                        historyRepository = historyRepository,
                        indexCache = embeddingIndexCache,
                        settingsStore = settingsStore,
                        displayNameResolver = uriDisplayNameResolver
                    ) as T
                modelClass.isAssignableFrom(FaceScanViewModel::class.java) ->
                    FaceScanViewModel(
                        repository = faceRepository,
                        faceEngine = faceEngine,
                        compareService = faceCompareService,
                        settingsStore = settingsStore,
                        historyRepository = historyRepository,
                        indexCache = embeddingIndexCache
                    ) as T
                modelClass.isAssignableFrom(FaceListViewModel::class.java) ->
                    FaceListViewModel(
                        repository = faceRepository,
                        faceEngine = faceEngine,
                        settingsStore = settingsStore,
                        indexCache = embeddingIndexCache
                    ) as T
                modelClass.isAssignableFrom(SettingsViewModel::class.java) ->
                    SettingsViewModel(
                        settingsStore = settingsStore,
                        faceRepository = faceRepository,
                        privacyLockManager = privacyLockManager,
                        backupManager = backupManager
                    ) as T
                modelClass.isAssignableFrom(HistoryViewModel::class.java) ->
                    HistoryViewModel(
                        appContext = appContext,
                        historyRepository = historyRepository
                    ) as T
                else -> throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
            }
        }
    }

    fun close() {
        faceEngine.close()
        faceDatabase.close()
    }
}
