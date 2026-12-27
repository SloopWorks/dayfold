package com.sloopworks.dayfold.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sloopworks.debugdrawer.DebugPlugin
import com.sloopworks.debugdrawer.DebugScope

/**
 * Local smoke probes for the error pillar and process restart. No vendor delivery.
 */
class SwipErrorsTriggerPlugin : DebugPlugin {
  override val id = "swip-errors-trigger"
  override val title = "SWIP Errors (smoke)"

  @Composable
  override fun Content(scope: DebugScope) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      Button(onClick = { swipDebugFireWtf() }) { Text("Fire wtf() (local only)") }
      Button(onClick = { swipDebugFireCrash() }) { Text("Crash app (local only)") }
    }
  }
}
