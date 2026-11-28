package com.example.ui.components

import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.ui.theme.ChampagneGold
import com.example.ui.theme.MatteBlack
import com.example.ui.theme.MetallicGold
import com.example.visuals.SceneVisualMedia
import java.io.File

/**
 * Plays a verified local MP4 clip rendered by the Image-to-Video provider, muted so voice narration
 * remains unobstructed and synchronized with [shouldPlay].
 */
@Composable
fun SceneVideoSurface(
    videoPath: String,
    shouldPlay: Boolean,
    modifier: Modifier = Modifier,
    onPlaybackError: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    var isPrepared by remember(videoPath) { mutableStateOf(false) }
    var currentLoadedPath by remember { mutableStateOf<String?>(null) }

    val videoView = remember(context) {
        VideoView(context)
    }

    DisposableEffect(videoView) {
        onDispose {
            runCatching { videoView.stopPlayback() }
        }
    }

    LaunchedEffect(videoPath, shouldPlay, isPrepared) {
        if (isPrepared && currentLoadedPath == videoPath) {
            if (shouldPlay) {
                if (!videoView.isPlaying) {
                    runCatching { videoView.start() }
                }
            } else {
                if (videoView.isPlaying) {
                    runCatching { videoView.pause() }
                }
            }
        }
    }

    AndroidView(
        factory = { videoView },
        modifier = modifier.background(MatteBlack),
        update = { view ->
            if (currentLoadedPath != videoPath) {
                currentLoadedPath = videoPath
                isPrepared = false
                view.setOnPreparedListener { mp ->
                    runCatching {
                        mp.isLooping = true
                        mp.setVolume(0f, 0f)
                    }
                    isPrepared = true
                    if (shouldPlay) {
                        runCatching { view.start() }
                    } else {
                        runCatching {
                            view.seekTo(1)
                            view.pause()
                        }
                    }
                }
                view.setOnErrorListener { _, what, extra ->
                    isPrepared = false
                    onPlaybackError?.invoke("Video playback error ($what/$extra)")
                    true
                }
                view.setVideoURI(Uri.fromFile(File(videoPath)))
            }
        }
    )
}

/**
 * Renders the active scene's authentic visual media in priority order:
 * 1. Verified AI MP4 clip (when present and [preferVideo] is enabled)
 * 2. Generated AI scene illustration PNG
 * 3. Story category fallback artwork
 */
@Composable
fun SceneMediaStage(
    media: SceneVisualMedia?,
    fallbackCoverRes: Int,
    contentDescription: String,
    isPlaying: Boolean,
    preferVideo: Boolean,
    modifier: Modifier = Modifier,
    showBadge: Boolean = true,
    onVideoPlaybackError: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val videoPath = media?.videoPath?.takeIf { path ->
        val f = File(path)
        f.exists() && f.length() > 16L
    }
    val imagePath = media?.imagePath?.takeIf { path ->
        val f = File(path)
        f.exists() && f.length() > 24L
    }

    Box(modifier = modifier.background(MatteBlack)) {
        when {
            videoPath != null && preferVideo -> {
                SceneVideoSurface(
                    videoPath = videoPath,
                    shouldPlay = isPlaying,
                    modifier = Modifier.fillMaxSize(),
                    onPlaybackError = onVideoPlaybackError
                )
            }

            imagePath != null -> {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(File(imagePath))
                        .crossfade(true)
                        .build(),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }

            else -> {
                Image(
                    painter = painterResource(id = fallbackCoverRes),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (showBadge && ((videoPath != null && preferVideo) || imagePath != null)) {
            val badgeLabel = when {
                videoPath != null && preferVideo -> if (isPlaying) "AI VIDEO • SYNCED" else "AI VIDEO • PAUSED"
                media.usedCharacterReference -> "AI SCENE • CHARACTER SYNCED"
                else -> "AI SCENE ILLUSTRATION"
            }
            val badgeIcon = if (videoPath != null && preferVideo) Icons.Rounded.Movie else Icons.Rounded.AutoAwesome
            Surface(
                shape = RoundedCornerShape(50),
                color = MatteBlack.copy(alpha = 0.78f),
                border = BorderStroke(1.dp, MetallicGold.copy(alpha = 0.55f)),
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = badgeIcon,
                        contentDescription = null,
                        tint = ChampagneGold,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = ChampagneGold
                    )
                }
            }
        }
    }
}
