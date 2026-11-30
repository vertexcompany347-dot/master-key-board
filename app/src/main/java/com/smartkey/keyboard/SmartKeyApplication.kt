package com.smartkey.keyboard

import android.app.Application
import com.smartkey.keyboard.auth.AndroidKeystoreDeviceKeyProvider
import com.smartkey.keyboard.auth.AuthApiClient
import com.smartkey.keyboard.auth.AuthRepository
import com.smartkey.keyboard.auth.DeviceKeyProvider
import com.smartkey.keyboard.auth.KeystoreBackedAuthSessionStore
import com.smartkey.keyboard.auth.SessionSyncWorker
import com.smartkey.keyboard.clipboard.ClipboardCleanupWorker
import com.smartkey.keyboard.clipboard.ClipboardMonitor
import com.smartkey.keyboard.data.db.SmartKeyDatabase
import com.smartkey.keyboard.data.prefs.KeyboardPreferences
import com.smartkey.keyboard.data.repository.ClipboardRepository

class SmartKeyApplication : Application() {

    lateinit var database: SmartKeyDatabase
        private set

    lateinit var repository: ClipboardRepository
        private set

    lateinit var preferences: KeyboardPreferences
        private set

    lateinit var clipboardMonitor: ClipboardMonitor
        private set

    lateinit var deviceKeyProvider: DeviceKeyProvider
        private set

    lateinit var authRepository: AuthRepository
        private set

    override fun onCreate() {
        super.onCreate()
        database = SmartKeyDatabase.getInstance(this)
        repository = ClipboardRepository(database.clipboardDao())
        preferences = KeyboardPreferences(this)
        clipboardMonitor = ClipboardMonitor(this, repository, preferences)
        clipboardMonitor.startListening()
        ClipboardCleanupWorker.schedule(this)

        deviceKeyProvider = AndroidKeystoreDeviceKeyProvider()
        val sessionStore = KeystoreBackedAuthSessionStore(this)
        val apiClient = AuthApiClient(
            baseUrlProvider = { BuildConfig.API_BASE_URL },
            deviceKeyProvider = deviceKeyProvider
        )
        authRepository = AuthRepository(
            context = this,
            sessionStore = sessionStore,
            deviceKeyProvider = deviceKeyProvider,
            apiClient = apiClient
        )
        SessionSyncWorker.schedule(this)
    }
}
