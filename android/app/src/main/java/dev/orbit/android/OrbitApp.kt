package dev.orbit.android

import android.app.Application
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.service.Notifier
import dev.orbit.android.update.Updater

class OrbitApp : Application() {
    override fun onCreate() {
        super.onCreate()
        OrbitRepository.init(this)
        Notifier.createChannels(this)
        Updater.init(this)
    }
}
