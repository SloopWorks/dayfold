@file:OptIn(works.sloop.swip.ExperimentalSwipDebugApi::class)

package com.sloopworks.dayfold.android

import android.app.Application
import android.os.SystemClock
import com.sloopworks.dayfold.client.AppState
import com.sloopworks.dayfold.swip.ReplaceableStoreSubscription
import com.sloopworks.dayfold.swip.dayfoldMappers
import com.sloopworks.dayfold.swip.localAccountBoundary
import com.sloopworks.dayfold.swip.localDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.reduxkotlin.Store
import org.reduxkotlin.StoreEnhancer
import org.reduxkotlin.applyMiddleware
import org.reduxkotlin.compose
import works.sloop.swip.CollectionMode
import works.sloop.swip.InMemorySwipStorage
import works.sloop.swip.SwipInstance
import works.sloop.swip.lifecycle.SwipLifecycle
import works.sloop.swip.lifecycle.SwipLifecycleHandle
import works.sloop.swip.platform.isMainProcess
import works.sloop.swip.rk.ReplayGuard
import works.sloop.swip.rk.asSloopAnalytics
import works.sloop.swip.rk.swipMiddleware
import kotlin.random.Random

// Local inspector only. No remote analytics, crash hook, disk queue or background send.
// The release source set retains the inert, same-signature mirror.
internal object SwipAnalyticsHolder {
  val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  var swip: SwipInstance? = null
  val storage = InMemorySwipStorage()
  val mappers = dayfoldMappers()
  var lifecycle: SwipLifecycleHandle? = null
  var screenSubscription: ReplaceableStoreSubscription<AppState, String>? = null
  var debugSink: works.sloop.swip.debug.RingDebugSink? = null
}

/** A missing gate or inspector leaves the store recorder independent and functional. */
fun swipInit(app: Application) {
  if (!isMainProcess(app) || SwipAnalyticsHolder.swip != null) return
  val sink = SwipInspectorGlue.debugSink() ?: return
  SwipAnalyticsHolder.swip = localDiagnostics(
    scope = SwipAnalyticsHolder.scope,
    sink = sink,
    appVersion = BuildConfig.VERSION_NAME,
    nowMs = { System.currentTimeMillis() },
    monotonicNowMs = { SystemClock.elapsedRealtime() },
    random = { Random.nextDouble() },
  )
}

/** The inspector shows a mode drop for the non-anonymous error schema. */
fun swipDebugFireWtf() {
  SwipAnalyticsHolder.swip?.errors?.wtf(
    key = "dayfold.client.smoke",
    message = "deliberate client non-crash report",
    attrs = mapOf("surface" to "android-debug"),
    severity = works.sloop.swip.ErrorSeverity.ERROR,
  )
}

/** Deliberate local crash. No vendor hook is installed. */
fun swipDebugFireCrash(): Nothing =
  throw IllegalStateException("dayfold client smoke: deliberate unhandled crash")

/** The ONE enhancer MainActivity passes to createAppStore: recorder (outer) ∘ analytics middleware. */
fun debugStoreEnhancer(): StoreEnhancer<AppState>? {
  val swip = SwipAnalyticsHolder.swip ?: return bugReporterEnhancer()
  return compose(
    listOfNotNull(
      bugReporterEnhancer(),
      applyMiddleware(
        localAccountBoundary(swip) { SwipAnalyticsHolder.debugSink?.clear() },
        swipMiddleware<AppState>(
          analytics = swip.analytics.asSloopAnalytics(),
          errors = swip.errors,
          mappers = SwipAnalyticsHolder.mappers,
          config = null,
          replayGuard = ReplayGuard.detectDevtools(isDebug = BuildConfig.DEBUG),
          consentGate = { swip.analytics.collectionMode() == CollectionMode.ANONYMOUS },
        ),
      ),
    ),
  )
}

/**
 * Foreground/background lifecycle + route-driven screen_view. Call AFTER the store exists.
 * Idempotent per-process: the SwipLifecycle observer installs once and is reused across
 * Activity recreations (rotation/config change); the screen_view subscription atomically re-binds
 * to the fresh store and unsubscribes the prior one so the process singleton cannot retain it.
 */
fun swipLifecycleInstall(app: Application, store: Store<AppState>) {
  val swip = SwipAnalyticsHolder.swip ?: return
  val handle = SwipAnalyticsHolder.lifecycle
    ?: SwipLifecycle.install(app, swip.analytics, SwipAnalyticsHolder.storage).also { SwipAnalyticsHolder.lifecycle = it }
  val screens = SwipAnalyticsHolder.screenSubscription
    ?: ReplaceableStoreSubscription<AppState, String>(
      // Search is a private local utility, not an analytics surface. Map it to the already-visible
      // origin so entering/leaving Search produces no screen_view event or inspector entry.
      select = ::analyticsRouteName,
      onChanged = handle::screen,
    ).also {
      SwipAnalyticsHolder.screenSubscription = it
    }
  screens.bind(store)
}

internal fun analyticsRouteName(state: AppState): String = when (state.navigation.route) {
  com.sloopworks.dayfold.client.Route.Search -> when (state.navigation.searchOrigin) {
    com.sloopworks.dayfold.client.SearchOrigin.NOW -> com.sloopworks.dayfold.client.Route.Feed.name
    com.sloopworks.dayfold.client.SearchOrigin.HUBS -> com.sloopworks.dayfold.client.Route.Hubs.name
  }
  else -> state.navigation.route.name
}
