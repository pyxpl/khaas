package com.khaas.player.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** A floating Library menu, deliberately outside the content's lensed() layer. */
@Composable fun QuickFab(
    bottomInset: Dp,
    hasPlaying: Boolean,
    onTop: () -> Unit,
    onLocate: () -> Unit,
    onShuffle: () -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    val rotation by androidx.compose.animation.core.animateFloatAsState(if (open) 45f else 0f, label = "quickFabRotation")
    val noRipple = remember { MutableInteractionSource() }
    Box(modifier.fillMaxSize()) {
        if (open) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.22f)).clickable(noRipple, null) { open = false })
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomInset + 10.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            AnimatedVisibility(open, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
                QuickFabAction("Back to top", Icons.Default.KeyboardArrowUp) { open = false; onTop() }
            }
            if (hasPlaying) AnimatedVisibility(open, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
                QuickFabAction("Find playing song", Icons.Default.GpsFixed) { open = false; onLocate() }
            }
            AnimatedVisibility(open, enter = fadeIn() + scaleIn(initialScale = 0.8f), exit = fadeOut() + scaleOut(targetScale = 0.8f)) {
                QuickFabAction("Shuffle all", Icons.Default.Shuffle) { open = false; onShuffle() }
            }
            Box(
                Modifier.size(52.dp).floatingGlass(CircleShape, 999f).clip(CircleShape)
                    .clickable { open = !open },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Default.Add, if (open) "Close quick actions" else "Quick actions",
                    Modifier.size(26.dp).graphicsLayer { rotationZ = rotation })
            }
        }
    }
}

@Composable private fun QuickFabAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.floatingGlass(RoundedCornerShape(50), 999f).clickable(onClick = onClick)
            .padding(start = 14.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(21.dp))
        }
    }
}
