package com.sloopworks.dayfold.swip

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

  @Test fun accountBoundariesClearTheRingAndCloseCollectionUntilSignIn() = runTest {
    val records = mutableListOf<DebugRecord>()
    val sink = object : SwipDebugSink {
      override fun record(rec: DebugRecord) { records += rec }
    }
    val swip = localDiagnostics(this, sink, "synthetic", { 100L }, { 50L }, { 0.25 })
    val store = createAppStore(notificationContext = NotificationContext.Inline, debug = false)
    val dispatch = localAccountBoundary(swip, records::clear)(store)({ it })
    for (leave in listOf(SignedOut, SessionExpired, SessionRestored(null))) {
      swip.analytics.track(CardOpened)
      assertTrue(records.any { it is DebugRecord.Enqueued })
      dispatch(leave)
      assertEquals(CollectionMode.OFF, swip.analytics.collectionMode())
      assertTrue(records.isEmpty())
      dispatch(SignInSucceeded(Session("synthetic", "synthetic")))
      assertEquals(CollectionMode.ANONYMOUS, swip.analytics.collectionMode())
      assertTrue(records.none { it is DebugRecord.Enqueued })
    }
    swip.analytics.track(CardOpened)
    dispatch(SessionRestored(Session("replacement", "replacement")))
    assertTrue(records.none { it is DebugRecord.Enqueued })
    assertEquals(0, swip.analytics.flush().sent)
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
