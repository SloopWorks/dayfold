package com.sloopworks.dayfold.android

import android.app.Application
import com.sloopworks.dayfold.client.AndroidApiConfigHolder
import com.sloopworks.dayfold.client.ensurePeriodicRefresh

/** Initialize the local debug inspector before the store. Release uses inert glue. */
class DayfoldApp : Application() {
  override fun onCreate() {
    super.onCreate()
    swipInit(this)
    // ADR 0020 R3 — set BEFORE anything else in the process can run, so a cold WorkManager/receiver
    // dispatch that never touches MainActivity (see AndroidApiConfigHolder's doc) always finds a
    // non-null api base.
    AndroidApiConfigHolder.apiBase = BuildConfig.DAYFOLD_API
    ensurePeriodicRefresh(this)
  }
}
