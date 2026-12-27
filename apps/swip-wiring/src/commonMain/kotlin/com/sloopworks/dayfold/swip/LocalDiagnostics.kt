package com.sloopworks.dayfold.swip

import com.sloopworks.dayfold.client.AppState
import com.sloopworks.dayfold.client.SessionExpired
import com.sloopworks.dayfold.client.SessionRestored
import com.sloopworks.dayfold.client.SignInSucceeded
import com.sloopworks.dayfold.client.SignedOut
import kotlinx.coroutines.CoroutineScope
import org.reduxkotlin.Middleware
import works.sloop.swip.CollectionMode
import works.sloop.swip.ConsentDecision
import works.sloop.swip.ConsentScope
import works.sloop.swip.DeliveryMode
import works.sloop.swip.InMemorySwipStorage
import works.sloop.swip.Swip
import works.sloop.swip.SwipDebugSink
import works.sloop.swip.SwipInitConfig
import works.sloop.swip.SwipInstance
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
  ).copy(debugSink = sink)
  return Swip.init(config, deps, scope).also {
    it.analytics.setConsent(denyAll)
    it.analytics.setCollectionMode(CollectionMode.ANONYMOUS)
  }
}

private val denyAll = ConsentScope.entries.associateWith { ConsentDecision.DENIED }

/**
 * SWIP ADR 0028. Fence the queue and invalidate pending ring writes before a
 * new account sees the inspector. Never read a session token or account ID.
 */
fun localAccountBoundary(swip: SwipInstance, clearRing: () -> Unit): Middleware<AppState> = {
  { next ->
    { action ->
      val entering = when (action) {
        SignedOut, SessionExpired -> false
        is SignInSucceeded -> true
        is SessionRestored -> action.session != null
        else -> null
      }
      if (entering != null) {
        swip.analytics.setCollectionMode(CollectionMode.OFF)
        swip.analytics.setConsent(denyAll)
        clearRing()
        if (entering) swip.analytics.setCollectionMode(CollectionMode.ANONYMOUS)
      }
      next(action)
    }
  }
}
