package dev.decklite.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.decklite.R

val DeckLiteBlue = Color(0xFF66C0F4)
val DeckLiteBackground = Color(0xFF0E1216)
val DeckLitePanel = Color(0xFF171D23)
val DeckLiteLine = Color(0xFF2A343E)
val DeckLiteMuted = Color(0xFF93A1AD)
val DeckLiteGreen = Color(0xFF7BD88F)
val DeckLiteAmber = Color(0xFFE6C46A)
val DeckLiteRed = Color(0xFFF08A8A)

object DeckLiteInfo {
    const val VERSION = "1.0.0"
}

@Composable
fun DeckLiteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = DeckLiteBlue,
            onPrimary = Color(0xFF06131C),
            secondary = DeckLiteGreen,
            background = DeckLiteBackground,
            onBackground = Color(0xFFE6EDF3),
            surface = DeckLitePanel,
            onSurface = Color(0xFFE6EDF3),
            surfaceVariant = Color(0xFF1E262E),
            onSurfaceVariant = DeckLiteMuted,
            error = DeckLiteRed,
            outline = DeckLiteLine,
        ),
        content = content,
    )
}

@Composable
fun LogoTile(size: Int = 40) {
    Image(
        painter = painterResource(R.drawable.ic_decklite_logo),
        contentDescription = "DeckLite logo",
        modifier = Modifier.size(size.dp),
    )
}

@Composable
fun ConsoleSection(title: String) {
    Column(modifier = Modifier.padding(top = 12.dp, bottom = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        HorizontalDivider(modifier = Modifier.padding(top = 4.dp), color = DeckLiteLine)
    }
}

@Composable
fun ConsoleKeyValue(key: String, value: String, valueColor: Color = DeckLiteBlue) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(key, style = MaterialTheme.typography.bodyMedium)
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = valueColor,
        )
    }
}

@Composable
fun StatusChip(text: String, ok: Boolean, warn: Boolean = false) {
    val color = when {
        ok -> DeckLiteGreen
        warn -> DeckLiteAmber
        else -> DeckLiteRed
    }
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = RoundedCornerShape(999.dp),
    ) {
        Text(
            text = text,
            color = color,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}
