package dev.decklite.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.decklite.BootStage
import dev.decklite.R

@Composable
fun BootScreen(stage: BootStage) {
    val pulse = rememberInfiniteTransition(label = "logo").animateFloat(
        initialValue = 0.82f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1100), RepeatMode.Reverse),
        label = "logo-alpha",
    )

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_decklite_logo),
                contentDescription = "DeckLite",
                modifier = Modifier.size(132.dp).alpha(pulse.value),
            )
            Text(
                text = "DeckLite",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                modifier = Modifier.padding(top = 20.dp),
            )
            Text(
                text = "Windows games on a budget ARM phone",
                style = MaterialTheme.typography.bodyMedium,
                color = DeckLiteMuted,
                modifier = Modifier.padding(top = 6.dp),
            )
            LinearProgressIndicator(
                modifier = Modifier
                    .padding(top = 32.dp)
                    .fillMaxWidth(0.34f),
                color = DeckLiteBlue,
                trackColor = DeckLiteLine,
            )
            Text(
                text = when (stage) {
                    BootStage.STARTING -> "Starting"
                    BootStage.DEVICE -> "Reading device capabilities"
                    BootStage.RUNTIME -> "Checking installed components"
                    BootStage.READY -> "Ready"
                },
                style = MaterialTheme.typography.bodySmall,
                color = DeckLiteMuted,
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        Text(
            text = "v${DeckLiteInfo.VERSION}",
            style = MaterialTheme.typography.labelSmall,
            color = DeckLiteMuted,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp),
        )
    }
}
