package com.auramusic.app.ui.player

import androidx.compose.animation.core.withInfiniteAnimationFrameMillis
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.auramusic.app.R
import coil3.compose.AsyncImage

/** How far the record turns in a millisecond: 33 and a third turns a minute. */
private const val DEGREES_PER_MS = 0.2f

/** The cover as a record: grooves around the artwork, turning while it plays. */
@Composable
fun BoxScope.RecordCover(artworkUri: String?, spinning: Boolean) {
    var angle by remember { mutableFloatStateOf(0f) }
    // Stops where it is on pause and carries on from there.
    LaunchedEffect(spinning) {
        if (!spinning) return@LaunchedEffect
        var last = withInfiniteAnimationFrameMillis { it }
        while (true) {
            withInfiniteAnimationFrameMillis {
                angle = (angle + (it - last) * DEGREES_PER_MS) % 360f
                last = it
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { rotationZ = angle },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = size.minDimension / 2
            drawCircle(Color(0xFF111111), radius)
            var groove = radius * 0.66f
            while (groove < radius * 0.97f) {
                drawCircle(Color.White.copy(alpha = 0.07f), groove, style = Stroke(1f))
                groove += radius * 0.035f
            }
        }
        // The label shows through when a song has no artwork.
        Box(
            modifier = Modifier
                .fillMaxSize(0.62f)
                .clip(CircleShape)
                .background(Color(0xFFF4672B)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.music_note),
                contentDescription = null,
                tint = Color(0xFFFFF1E4),
                modifier = Modifier.fillMaxSize(0.4f),
            )
        }
        AsyncImage(
            model = artworkUri,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize(0.62f)
                .clip(CircleShape),
        )
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Color(0xFF111111), size.minDimension * 0.025f)
        }
    }
}
