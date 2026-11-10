package dev.orbit.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG

/** Starts the foreground service after boot / app update (connectedDevice is allowed from BOOT_COMPLETED). */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "boot receiver: ${intent.action}")
        OrbitRepository.init(context)
        if (!OrbitRepository.cfg.onboardingDone) return
        OrbitService.start(context)
    }
}
