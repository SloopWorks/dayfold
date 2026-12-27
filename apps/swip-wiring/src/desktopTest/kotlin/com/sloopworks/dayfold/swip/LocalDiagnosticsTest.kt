package com.sloopworks.dayfold.swip

import com.sloopworks.dayfold.client.AppState
import com.sloopworks.dayfold.client.NavigationState
import com.sloopworks.dayfold.client.OpenAccount
import com.sloopworks.dayfold.client.OpenFeed
import com.sloopworks.dayfold.client.Route
import com.sloopworks.dayfold.client.SearchOrigin
import com.sloopworks.dayfold.client.Session
import com.sloopworks.dayfold.client.SessionExpired
import com.sloopworks.dayfold.client.SessionRestored
import com.sloopworks.dayfold.client.SignInSucceeded
import com.sloopworks.dayfold.client.SignedOut
import com.sloopworks.dayfold.client.createAppStore
import kotlinx.coroutines.test.runTest
import org.reduxkotlin.concurrent.NotificationContext
import works.sloop.swip.CollectionMode
import works.sloop.swip.ConsentDecision
import works.sloop.swip.ConsentScope
import works.sloop.swip.DebugRecord
import works.sloop.swip.DeliveryMode
import works.sloop.swip.DropReason
import works.sloop.swip.InMemorySwipStorage
import works.sloop.swip.Swip
import works.sloop.swip.SwipDebugSink
import works.sloop.swip.lifecycle.LifecycleMachine
import works.sloop.swip.rk.ReplayGuard
import works.sloop.swip.pipeline.AnalyticsTransport
import works.sloop.swip.pipeline.EventBatch
import works.sloop.swip.pipeline.TransportResult
import works.sloop.swip.schema.dayfold.CardOpened
import works.sloop.swip.schema.dayfold.DayfoldSwip
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LocalDiagnosticsTest {
  @Test fun inspectorRequiresAnExplicitDevHostAndLocalFactory() {
    val devId = "com.sloopworks.dayfold.dev"
    val config = DayfoldSwip.androidDev()
    assertTrue(localInspectorAllowed(true, "debug", devId))
    assertFalse(localInspectorAllowed(false, "debug", devId))
    assertFalse(localInspectorAllowed(true, "debug", "com.sloopworks.dayfold"))
    for (type in listOf("release", "beta", "unknown", "")) {
      assertFalse(localInspectorAllowed(true, type, devId))
      assertFalse(config.copy(channel = type).isLocalDayfoldDev())
    }
    assertFalse(config.copy(deliveryMode = DeliveryMode.REMOTE).isLocalDayfoldDev())
    assertFalse(config.copy(stableEndpoint = "https://synthetic.invalid").isLocalDayfoldDev())
    assertFalse(config.copy(sourceKey = "different").isLocalDayfoldDev())
    assertFalse(config.copy(discovery = true).isLocalDayfoldDev())
    assertFalse(config.copy(crashVendor = "sentry").isLocalDayfoldDev())
  }

  @Test fun inspectorSeesLocalCountsAndConsentDropsWithoutRemoteBatches() = runTest {
    val records = mutableListOf<DebugRecord>()
    val sink = object : SwipDebugSink {
      override fun record(rec: DebugRecord) { records += rec }
    }
    val swip = localDiagnostics(this, sink, "synthetic", { 100L }, { 50L }, { 0.25 })
    assertEquals(CollectionMode.ANONYMOUS, swip.analytics.collectionMode())
    assertEquals("dev", records.filterIsInstance<DebugRecord.ChannelInfo>().single().channel)
    assertEquals(ConsentScope.entries.associateWith { ConsentDecision.DENIED },
      records.filterIsInstance<DebugRecord.ConsentChanged>().single().consent)

    swip.analytics.track(CardOpened)
    swip.errors.wtf("synthetic", "test only")
    swip.analytics.onBackground()
    assertEquals(0, swip.analytics.flush().sent)
    swip.shutdown()
    val observed = records.filterIsInstance<DebugRecord.Enqueued>().single { it.schema == CardOpened.schema }
    assertTrue(observed.propsRaw.isEmpty())
    assertEquals(null, observed.sessionId)
    assertTrue(records.any { it is DebugRecord.Dropped && it.eventId == observed.eventId && it.reason == DropReason.CONSENT })
    assertTrue(records.none { it is DebugRecord.Batched || it is DebugRecord.Sent || it is DebugRecord.SendFailed })
  }

  @Test fun recorderAndScreenSubscriptionFoldPrivateRoutes() {
    for (route in listOf(Route.SmartBriefings, Route.SmartContent, Route.CalendarSettings,
      Route.CalendarReview, Route.CalendarImport)) {
      assertEquals(Route.Account.name, diagnosticRouteName(AppState(navigation = NavigationState(route))))
    }
    for ((origin, expected) in listOf(SearchOrigin.NOW to Route.Feed, SearchOrigin.HUBS to Route.Hubs)) {
      val state = AppState(navigation = NavigationState(Route.Search, searchOrigin = origin))
      assertEquals(expected.name, diagnosticRouteName(state))
    }
  }

  @Test fun composedMiddlewareFencesSignOutAndScreenHistoryOnAccountReplacement() = runTest {
    val records = mutableListOf<DebugRecord>()
    val sink = object : SwipDebugSink {
      override fun record(rec: DebugRecord) { records += rec }
    }
    val swip = localDiagnostics(this, sink, "synthetic", { 100L }, { 50L }, { 0.25 })
    val lifecycle = LifecycleMachine(swip.analytics, InMemorySwipStorage()) { 50L }
    val store = createAppStore(
      notificationContext = NotificationContext.Inline,
      debug = false,
      extraEnhancer = localDiagnosticsEnhancer(swip, ReplayGuard.fixed(false), records::clear),
    )
    val screens = ReplaceableStoreSubscription<AppState, String>(::diagnosticRouteName, lifecycle::screen)
    screens.bind(store)
    val modesDuringTransition = mutableListOf<CollectionMode>()
    val unsubscribe = store.subscribe { modesDuringTransition += swip.analytics.collectionMode() }
    for (leave in listOf(SignedOut, SessionExpired, SessionRestored(null))) {
      swip.analytics.track(CardOpened)
      assertTrue(records.any { it is DebugRecord.Enqueued })
      store.dispatch(leave)
      assertEquals(CollectionMode.OFF, swip.analytics.collectionMode())
      assertTrue(records.isEmpty(), "even the mapped sign-out drop must be cleared")
      store.dispatch(SignInSucceeded(Session("synthetic", "synthetic")))
      assertEquals(CollectionMode.ANONYMOUS, swip.analytics.collectionMode())
      assertEquals("swip:event:account_signed_in:1", records.filterIsInstance<DebugRecord.Enqueued>().single().schema)
    }
    assertTrue(modesDuringTransition.all { it == CollectionMode.OFF })
    store.dispatch(OpenAccount)
    lifecycle.screen("CalendarReview") // Force the process-wide machine to remember a private prior screen.
    store.dispatch(SessionRestored(Session("replacement", "replacement")))
    assertEquals(CollectionMode.OFF, modesDuringTransition.last())
    assertTrue(records.none { it is DebugRecord.Enqueued })
    store.dispatch(OpenFeed)
    lifecycle.screen("CalendarImport") // The local sink independently protects direct SDK calls.
    val seen = records.filterIsInstance<DebugRecord.Enqueued>()
    assertTrue(seen.isNotEmpty())
    for (row in seen) {
      assertEquals("swip:event:screen_view:1", row.schema)
      assertTrue(row.propsRaw.isEmpty() && row.propsStripped.isNullOrEmpty())
      assertEquals(null, row.distinctId)
    }
    assertEquals(0, swip.analytics.flush().sent)
    unsubscribe()
    screens.dispose()
    swip.shutdown()
  }

  @Test fun generatedFactoryForcesLocalDeliveryEvenIfTheHostTriesToSend() = runTest {
    var calls = 0
    val spy = object : AnalyticsTransport {
      override suspend fun send(batch: EventBatch): TransportResult {
        calls++
        return TransportResult.Ok()
      }
      override suspend fun shutdown(flush: Boolean) { calls++ }
    }
    val swip = Swip.init(
      DayfoldSwip.androidDev(),
      DayfoldSwip.platformDeps(
        transport = spy, storage = InMemorySwipStorage(), appVersion = "synthetic", os = "android",
        nowMs = { 100L }, monotonicNowMs = { 50L }, random = { 0.25 }, flushIntervalMs = 0,
        initialMode = CollectionMode.FULL,
      ),
      this,
    )
    assertEquals(CollectionMode.OFF, swip.analytics.collectionMode())
    swip.analytics.setCollectionMode(CollectionMode.ANONYMOUS)
    swip.analytics.setConsent(mapOf(ConsentScope.ANALYTICS to ConsentDecision.GRANTED))
    swip.analytics.track(CardOpened)
    assertTrue(swip.analytics.flush().sent > 0) // A real batch was consumed by the SDK's no-op transport.
    swip.shutdown()
    assertEquals(0, calls)
  }
}
