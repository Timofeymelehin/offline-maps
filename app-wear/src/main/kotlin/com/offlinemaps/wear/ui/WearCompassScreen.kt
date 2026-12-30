package com.offlinemaps.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Scaffold
import androidx.wear.compose.material.Text
import androidx.wear.compose.material.TimeText
import com.offlinemaps.core.contract.RecordingState
import com.offlinemaps.wear.coordinator.WearMode
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Minimalist high-contrast Wear OS compass UI designed for round OLED displays.
 * Shows: mode badge (BT Phone / Autonomous GPS), compass ring, bearing arrow to waypoint,
 * distance readout, and single-tap track recording button.
 */
@Composable
fun WearCompassScreen(
    viewModel: WearNavigationViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Scaffold(
        timeText = { TimeText() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            // Outer compass ring + directional arrow to active waypoint
            Canvas(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = size.minDimension / 2f

                drawCircle(
                    color = Color(0xFF2E3B32),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 3.dp.toPx())
                )

                // Cardinal North marker rotated against device heading
                rotate(-state.headingDegrees, pivot = center) {
                    val northTick = Path().apply {
                        moveTo(center.x, center.y - radius + 2.dp.toPx())
                        lineTo(center.x - 5.dp.toPx(), center.y - radius + 12.dp.toPx())
                        lineTo(center.x + 5.dp.toPx(), center.y - radius + 12.dp.toPx())
                        close()
                    }
                    drawPath(northTick, color = Color(0xFFEF5350))
                }

                // Target bearing arrow (points straight up when facing waypoint)
                if (state.targetWaypoint != null) {
                    rotate(state.arrowAngleDegrees, pivot = center) {
                        val arrow = Path().apply {
                            moveTo(center.x, center.y - radius + 16.dp.toPx())
                            lineTo(center.x - 9.dp.toPx(), center.y - radius + 34.dp.toPx())
                            lineTo(center.x, center.y - radius + 28.dp.toPx())
                            lineTo(center.x + 9.dp.toPx(), center.y - radius + 34.dp.toPx())
                            close()
                        }
                        drawPath(arrow, color = Color(0xFFFFB300))
                    }
                }
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                Text(
                    text = if (state.mode == WearMode.COMPANION) "BT PHONE" else "GPS AUTO",
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (state.mode == WearMode.COMPANION) Color(0xFF29B6F6) else Color(0xFF66BB6A)
                )
                Spacer(Modifier.height(4.dp))

                val turn = state.activeTurn
                val distanceText = if (turn != null) {
                    if (turn.distanceToTurnMeters >= 1000) String.format(Locale.US, "%.1f км", turn.distanceToTurnMeters / 1000.0)
                    else "${turn.distanceToTurnMeters} м"
                } else {
                    state.distanceToTargetMeters?.let { dist ->
                        if (dist >= 1000.0) String.format(Locale.US, "%.2f км", dist / 1000.0)
                        else "${dist.roundToInt()} м"
                    } ?: "${state.headingDegrees.roundToInt()}°"
                }

                Text(
                    text = distanceText,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = if (turn != null) Color(0xFF29B6F6) else Color.White
                )

                Text(
                    text = turn?.instruction?.take(28)
                        ?: state.targetWaypoint?.name
                        ?: (state.fix?.let { "±${it.accuracyMeters.roundToInt()} м" } ?: "Поиск…"),
                    fontSize = 11.sp,
                    color = Color(0xFFB0BEC5)
                )

                Spacer(Modifier.height(10.dp))

                val isRecording = state.recordingState is RecordingState.Recording
                Button(
                    onClick = viewModel::toggleRecording,
                    modifier = Modifier.size(width = 96.dp, height = 34.dp),
                    colors = ButtonDefaults.buttonColors(
                        backgroundColor = if (isRecording) Color(0xFFD32F2F) else Color(0xFF2E7D32)
                    )
                ) {
                    Text(
                        text = if (isRecording) "СТОП" else "ЗАПИСЬ",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
