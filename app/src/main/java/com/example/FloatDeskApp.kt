package com.example

import android.app.Application
import com.example.data.db.FloatDeskDatabase
import com.example.data.prefs.FloatDeskPreferences
import com.example.data.repository.FloatDeskRepository
import com.example.domain.OverlayStateCoordinator

class AppContainer(application: Application) {
    private val database by lazy { FloatDeskDatabase.getInstance(application) }
    private val preferences by lazy { FloatDeskPreferences(application) }

    val repository: FloatDeskRepository by lazy {
        FloatDeskRepository(database.floatDeskDao(), preferences)
    }

    val overlayCoordinator: OverlayStateCoordinator by lazy {
        OverlayStateCoordinator()
    }
}

class FloatDeskApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
