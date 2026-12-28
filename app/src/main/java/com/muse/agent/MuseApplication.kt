package com.muse.agent

import android.app.Application
import com.muse.agent.data.local.MuseLocalStore
import com.muse.agent.data.remote.MuseApiClient

class MuseApplication : Application() {
    lateinit var localStore: MuseLocalStore
        private set
    lateinit var apiClient: MuseApiClient
        private set

    override fun onCreate() {
        super.onCreate()
        localStore = MuseLocalStore(this)
        apiClient = MuseApiClient()
    }
}
