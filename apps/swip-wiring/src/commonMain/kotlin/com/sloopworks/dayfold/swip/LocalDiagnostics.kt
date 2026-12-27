package com.sloopworks.dayfold.swip

import com.sloopworks.dayfold.client.AppState
import com.sloopworks.dayfold.client.SessionExpired
import com.sloopworks.dayfold.client.SessionRestored
import com.sloopworks.dayfold.client.SignInSucceeded
import com.sloopworks.dayfold.client.SignedOut
import kotlinx.coroutines.CoroutineScope
import org.reduxkotlin.Middleware
import org.reduxkotlin.StoreEnhancer
import org.reduxkotlin.applyMiddleware
import works.sloop.swip.CollectionMode
import works.sloop.swip.ConsentDecision
import works.sloop.swip.ConsentScope
import works.sloop.swip.DebugRecord
import works.sloop.swip.DeliveryMode
import works.sloop.swip.InMemorySwipStorage
import works.sloop.swip.SloopAnalytics
import works.sloop.swip.Swip
import works.sloop.swip.SwipEvent
import works.sloop.swip.SwipDebugSink
import works.sloop.swip.SwipInitConfig
import works.sloop.swip.SwipInstance
import works.sloop.swip.rk.ReplayGuard
import works.sloop.swip.rk.asSloopAnalytics
import works.sloop.swip.rk.swipMiddleware
import works.sloop.swip.schema.dayfold.DayfoldSwip

/** The debug inspector and the runtime must agree on the same narrow host + source. */
fun localInspectorAllowed(debuggable: Boolean, buildType: String, applicationId: String): Boolean =
  debuggable && buildType == "debug" && applicationId == "com.sloopworks.dayfold.dev" &&
    DayfoldSwip.androidDev().isLocalDayfoldDev()

internal fun SwipInitConfig.isLocalDayfoldDev(): Boolean =
  deliveryMode == DeliveryMode.LOCAL_ONLY && channel == "dev" &&
    sourceKey == "swip_pub_dayfold_android_dev" && stableEndpoint.isEmpty() &&
    !discovery && crashVendor == "none"

/**
 * In-memory inspector only. SWIP forces OFF at init, ignores old storage, and
 * replaces transport, persistence and crash reporters in LOCAL_ONLY. With all
 * consent scopes denied, anonymous-safe mappers appear in the debug sink then
 * drop before the queue. Explicit bug reports have a separate, reviewed path.
 */
fun localDiagnostics(
  scope: CoroutineScope,
  sink: SwipDebugSink,
  appVersion: String,
  nowMs: () -> Long,
  monotonicNowMs: () -> Long,
  random: () -> Double,
): SwipInstance {
  val config = DayfoldSwip.androidDev()
  check(config.isLocalDayfoldDev())
  val deps = DayfoldSwip.platformDeps(
    storage = InMemorySwipStorage(),
    appVersion = appVersion,
    os = "android",
    nowMs = nowMs,
    monotonicNowMs = monotonicNowMs,
    random = random,
    flushIntervalMs = 0,
  ).copy(debugSink = localInspectorSink(sink))
  return Swip.init(config, deps, scope).also {
    it.analytics.setConsent(denyAll)
    it.analytics.setCollectionMode(CollectionMode.ANONYMOUS)
  }
}

// The process-wide lifecycle machine remembers its previous screen across
// accounts. Keep only counts for screen views, regardless of the call site.
// Neither account nor anonymous identity belongs in the local ring.
private fun localInspectorSink(sink: SwipDebugSink): SwipDebugSink = object : SwipDebugSink {
  override fun record(rec: DebugRecord) {
    if (rec !is DebugRecord.Enqueued) return sink.record(rec)
    val screen = rec.schema.startsWith("swip:event:screen_view:")
    sink.record(rec.copy(
      propsRaw = if (screen) emptyMap() else rec.propsRaw,
      propsStripped = if (screen) null else rec.propsStripped,
      distinctId = null,
      sessionId = null,
    ))
  }
}

private val denyAll = ConsentScope.entries.associateWith { ConsentDecision.DENIED }

/** Use the same middleware order in Android and desktop privacy tests. */
fun localDiagnosticsEnhancer(
  swip: SwipInstance,
  replayGuard: ReplayGuard,
  clearRing: () -> Unit,
): StoreEnhancer<AppState> {
  val enabled = { swip.analytics.collectionMode() == CollectionMode.ANONYMOUS }
  // swip-rk checks consentGate for breadcrumbs and exposures, but action events
  // are tracked AFTER next() regardless. Suppress even the sign-out drop in OFF.
  val gated = object : SloopAnalytics by swip.analytics.asSloopAnalytics() {
    override fun track(event: SwipEvent) {
      if (enabled()) swip.analytics.track(event)
    }
  }
  return applyMiddleware(
    swipMiddleware<AppState>(
      analytics = gated,
      errors = swip.errors,
      mappers = dayfoldMappers(),
      config = null,
      replayGuard = replayGuard,
      consentGate = enabled,
    ),
    localAccountBoundary(swip, clearRing),
  )
}

/** Keep collection OFF throughout reduction and synchronous screen callbacks. */
private fun localAccountBoundary(swip: SwipInstance, clearRing: () -> Unit): Middleware<AppState> = {
  { next ->
    { action ->
      val entering = when (action) {
        SignedOut, SessionExpired -> false
        is SignInSucceeded -> true
        is SessionRestored -> action.session != null
        else -> null
      }
      if (entering == null) {
        next(action)
      } else {
        swip.analytics.setCollectionMode(CollectionMode.OFF)
        swip.analytics.setConsent(denyAll)
        clearRing()
        val result = try {
          next(action)
        } finally {
          // Discard transient drops and invalidate pending writes, even on failure.
          clearRing()
        }
        if (entering) swip.analytics.setCollectionMode(CollectionMode.ANONYMOUS)
        result
      }
    }
  }
}
