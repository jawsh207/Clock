package app.time.clock.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Scrolls a card into view and rings it while [highlighted], so a card that was picked on the
 * search screen is easy to find. The ring goes when the app clears the pick.
 */
@Composable
fun Modifier.highlightCard(highlighted: Boolean, shape: Shape): Modifier {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(highlighted) { if (highlighted) requester.bringIntoView() }
    val ring = if (highlighted) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
    return this.bringIntoViewRequester(requester).then(ring)
}
