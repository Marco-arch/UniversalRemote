package br.com.universalremote.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import br.com.universalremote.R
import br.com.universalremote.core.TestKey
import kotlin.math.abs

@Composable
fun TouchpadSurface(
    onSend: (TestKey) -> Unit,
    onHaptic: () -> Unit,
    modifier: Modifier = Modifier
) {
    var accumulatedX by remember { mutableFloatStateOf(0f) }
    var accumulatedY by remember { mutableFloatStateOf(0f) }
    val dragThreshold = 80f // Threshold in pixels for directional swipe

    Box(
        modifier = modifier
            .size(260.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(Color(0xFF141414))
            .border(2.dp, Color(0xFF262626), RoundedCornerShape(32.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        onHaptic()
                        onSend(TestKey.SELECT)
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        accumulatedX = 0f
                        accumulatedY = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        accumulatedX += dragAmount.x
                        accumulatedY += dragAmount.y

                        if (abs(accumulatedX) > dragThreshold || abs(accumulatedY) > dragThreshold) {
                            if (abs(accumulatedX) > abs(accumulatedY)) {
                                if (accumulatedX > dragThreshold) {
                                    onHaptic()
                                    onSend(TestKey.RIGHT)
                                    accumulatedX = 0f
                                    accumulatedY = 0f
                                } else if (accumulatedX < -dragThreshold) {
                                    onHaptic()
                                    onSend(TestKey.LEFT)
                                    accumulatedX = 0f
                                    accumulatedY = 0f
                                }
                            } else {
                                if (accumulatedY > dragThreshold) {
                                    onHaptic()
                                    onSend(TestKey.DOWN)
                                    accumulatedX = 0f
                                    accumulatedY = 0f
                                } else if (accumulatedY < -dragThreshold) {
                                    onHaptic()
                                    onSend(TestKey.UP)
                                    accumulatedX = 0f
                                    accumulatedY = 0f
                                }
                            }
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        // Center tactile hint
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_touchpad),
                contentDescription = null,
                tint = Color(0xFF404040),
                modifier = Modifier.size(36.dp)
            )
            Text(
                "Deslize para navegar\nToque para selecionar",
                style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                color = Color(0xFF555555),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}
