/*
 * Copyright (C) 2026-2027 Zexshia
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.android.azenithspace.ui.component


import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.system.Os
import android.util.LruCache
import android.view.Surface
import android.view.TextureView
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColor
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import coil.ImageLoader
import coil.compose.AsyncImage
import top.yukonga.miuix.kmp.basic.TopAppBar as MiuixTopAppBar
import coil.decode.GifDecoder
import coil.decode.ImageDecoderDecoder
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.blur.HazeBlurStyle
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.hazeSource
import com.android.azenithspace.R
import com.android.azenithspace.ui.gamespace.BentoShapes
import com.android.azenithspace.ui.gamespace.MorphBadge
import com.android.azenithspace.ui.gamespace.springPressBounce
import com.android.azenithspace.ui.util.MediaBannerProcessor
import com.android.azenithspace.ui.util.MediaBannerTransform
import com.android.azenithspace.ui.util.getBannerGradientAlpha
import com.android.azenithspace.ui.util.getCachedChipsetName
import com.android.azenithspace.ui.util.getCachedDeviceName
import com.android.azenithspace.ui.util.getChipsetName
import com.android.azenithspace.ui.util.getHeaderImage
import com.android.azenithspace.ui.util.getMediaTransform
import com.android.azenithspace.ui.util.getRealDeviceName
import com.android.azenithspace.ui.theme.currentPersonalization


private data class CachedVideoBannerFrame(
    val bitmap: ImageBitmap,
    val isPreTransformed: Boolean,
    val positionMs: Long
)

private object VideoBannerFrameCache {
    private val memory = LruCache<String, CachedVideoBannerFrame>(6)

    fun get(key: String): CachedVideoBannerFrame? = synchronized(memory) { memory.get(key) }

    fun put(key: String, frame: CachedVideoBannerFrame) {
        synchronized(memory) { memory.put(key, frame) }
    }

    fun diskFile(context: android.content.Context, key: String): File {
        val hash = key.hashCode().toUInt().toString(16)
        return File(context.cacheDir, "video_banner_poster_$hash.jpg")
    }
}

@Composable
private fun TransformedVideoPoster(
    frame: CachedVideoBannerFrame,
    transform: MediaBannerTransform,
    modifier: Modifier = Modifier
) {
    if (frame.isPreTransformed || transform.isIdentity) {
        Image(
            bitmap = frame.bitmap,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
        return
    }

    val density = LocalDensity.current
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    val mw = frame.bitmap.width.toFloat()
    val mh = frame.bitmap.height.toFloat()
    val hasDims = boxSize.width > 0 && boxSize.height > 0 && mw > 0f && mh > 0f
    val rot = ((transform.rotationDeg % 360) + 360) % 360
    val s = transform.scale.coerceIn(1f, 5f)

    val imageModifier = if (hasDims) {
        val bw = boxSize.width.toFloat()
        val bh = boxSize.height.toFloat()
        val effW = if (rot % 180 == 0) mw else mh
        val effH = if (rot % 180 == 0) mh else mw
        val baseScale = maxOf(bw / effW, bh / effH)
        val imgBaseW = with(density) { (mw * baseScale).toDp() }
        val imgBaseH = with(density) { (mh * baseScale).toDp() }
        val maxOffX = maxOf(0f, (effW * baseScale * s - bw) / 2f)
        val maxOffY = maxOf(0f, (effH * baseScale * s - bh) / 2f)
        val tx = (transform.offsetXNorm * bw).coerceIn(-maxOffX, maxOffX)
        val ty = (transform.offsetYNorm * bh).coerceIn(-maxOffY, maxOffY)

        Modifier
            .requiredSize(imgBaseW, imgBaseH)
            .graphicsLayer {
                scaleX = s * if (transform.flipX) -1f else 1f
                scaleY = s * if (transform.flipY) -1f else 1f
                rotationZ = rot.toFloat()
                translationX = tx
                translationY = ty
            }
    } else {
        Modifier.fillMaxSize()
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { boxSize = it },
        contentAlignment = Alignment.Center
    ) {
        Image(
            bitmap = frame.bitmap,
            contentDescription = null,
            modifier = imageModifier,
            contentScale = ContentScale.FillBounds
        )
    }
}

@Composable
fun MediaBannerRenderer(
    uriString: String?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (uriString == null) {
        Image(
            painter = painterResource(id = R.drawable.banner_bg),
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
        return
    }

    val uri = Uri.parse(uriString)
    val mimeType = remember(uriString) {
        val extension = MimeTypeMap.getFileExtensionFromUrl(uriString)
        MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) 
            ?: context.contentResolver.getType(uri) ?: ""
    }

    val isVideo = mimeType.startsWith("video/")
    val transform = remember(uriString) { context.getMediaTransform(uriString) }

    if (isVideo) {
        val cacheKey = remember(uriString, transform) {
            "$uriString|${transform.scale}|${transform.offsetXNorm}|${transform.offsetYNorm}|" +
                "${transform.rotationDeg}|${transform.flipX}|${transform.flipY}|" +
                "${transform.trimStartMs}|${transform.trimEndMs}"
        }
        key(cacheKey) {
            var isVideoReady by remember { mutableStateOf(false) }
            var activePlayer by remember { mutableStateOf<MediaPlayer?>(null) }
            var posterFrame by remember { mutableStateOf(VideoBannerFrameCache.get(cacheKey)) }

            val trimStartMs = transform.trimStartMs.coerceAtLeast(0L)
            val trimEndMs = transform.trimEndMs
            val resumePosMs = remember {
                val saved = VideoBannerFrameCache.get(cacheKey)?.positionMs ?: 0L
                if (trimEndMs > trimStartMs) {
                    saved.coerceIn(trimStartMs, (trimEndMs - 200L).coerceAtLeast(trimStartMs))
                } else {
                    saved.coerceAtLeast(trimStartMs)
                }
            }

            // Populate first-frame poster from disk cache or MediaMetadataRetriever once per video
            LaunchedEffect(cacheKey) {
                if (posterFrame != null) return@LaunchedEffect
                val extracted = withContext(Dispatchers.IO) {
                    val file = VideoBannerFrameCache.diskFile(context, cacheKey)
                    val diskBmp = if (file.exists()) {
                        runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                    } else null
                    val rawBmp = diskBmp ?: runCatching {
                        val retriever = MediaMetadataRetriever()
                        try {
                            retriever.setDataSource(context, uri)
                            val timeUs = trimStartMs * 1000L
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                                retriever.getScaledFrameAtTime(
                                    timeUs,
                                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                    720,
                                    720
                                )
                            } else {
                                retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                            }
                        } finally {
                            runCatching { retriever.release() }
                        }
                    }.getOrNull()?.also { bmp ->
                        runCatching {
                            FileOutputStream(file).use { out ->
                                bmp.compress(Bitmap.CompressFormat.JPEG, 82, out)
                            }
                        }
                    }
                    rawBmp?.let {
                        CachedVideoBannerFrame(
                            bitmap = it.asImageBitmap(),
                            isPreTransformed = false,
                            positionMs = trimStartMs
                        )
                    }
                }
                if (extracted != null) {
                    if (VideoBannerFrameCache.get(cacheKey) == null) {
                        VideoBannerFrameCache.put(cacheKey, extracted)
                    }
                    if (posterFrame == null) {
                        posterFrame = extracted
                    }
                }
            }

            val videoAlpha by animateFloatAsState(
                targetValue = if (isVideoReady) 1f else 0f,
                animationSpec = tween(if (posterFrame != null) 150 else 280),
                label = "videoFade"
            )

            // Fallback loop guard when a video was saved with playback trim bounds
            // (e.g. if lossless muxer trim could not handle an uncommon container).
            LaunchedEffect(activePlayer, trimStartMs, trimEndMs) {
                val player = activePlayer ?: return@LaunchedEffect
                if (trimEndMs > trimStartMs) {
                    while (isActive) {
                        try {
                            if (player.isPlaying) {
                                val pos = player.currentPosition.toLong()
                                if (pos >= trimEndMs || pos < trimStartMs - 250L) {
                                    player.seekTo(trimStartMs.toInt())
                                }
                            }
                        } catch (_: Exception) {
                            break
                        }
                        delay(100L)
                    }
                }
            }

            Box(modifier = modifier.clipToBounds()) {
                val currentPoster = posterFrame
                if (currentPoster != null && videoAlpha < 0.99f) {
                    TransformedVideoPoster(
                        frame = currentPoster,
                        transform = transform,
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (!isVideoReady) {
                    CircularWavyProgressIndicator(
                        modifier = Modifier
                            .size(40.dp)
                            .align(Alignment.Center),
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                AndroidView(
                    factory = { ctx ->
                        val textureView = TextureView(ctx)
                        var knownVideoW = 0
                        var knownVideoH = 0

                        fun applyVideoMatrix(viewW: Int, viewH: Int) {
                            if (viewW <= 0 || viewH <= 0 || knownVideoW <= 0 || knownVideoH <= 0) return
                            val matrix = MediaBannerProcessor.buildTextureViewMatrix(
                                viewWidth = viewW.toFloat(),
                                viewHeight = viewH.toFloat(),
                                videoWidth = knownVideoW.toFloat(),
                                videoHeight = knownVideoH.toFloat(),
                                transform = transform
                            )
                            textureView.setTransform(matrix)
                        }

                        textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            var mediaPlayer: MediaPlayer? = null
                            var renderSurface: Surface? = null

                            override fun onSurfaceTextureAvailable(surfaceTexture: SurfaceTexture, width: Int, height: Int) {
                                val surface = Surface(surfaceTexture)
                                renderSurface = surface
                                mediaPlayer = MediaPlayer().apply {
                                    try {
                                        setDataSource(ctx, uri)
                                        setSurface(surface)
                                        isLooping = true
                                        setVolume(0f, 0f)

                                        setOnInfoListener { _, what, _ ->
                                            if (what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                                                isVideoReady = true
                                                true
                                            } else {
                                                false
                                            }
                                        }

                                        setOnVideoSizeChangedListener { _, videoWidth, videoHeight ->
                                            knownVideoW = videoWidth
                                            knownVideoH = videoHeight
                                            applyVideoMatrix(textureView.width, textureView.height)
                                        }

                                        setOnPreparedListener { mp ->
                                            if (resumePosMs > 0L) {
                                                try {
                                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                                        mp.seekTo(resumePosMs, MediaPlayer.SEEK_CLOSEST_SYNC)
                                                    } else {
                                                        mp.seekTo(resumePosMs.toInt())
                                                    }
                                                } catch (_: Exception) {
                                                }
                                            }
                                            mp.start()
                                            activePlayer = mp
                                        }

                                        prepareAsync()
                                    } catch (e: Exception) {
                                        e.printStackTrace()
                                    }
                                }
                            }

                            override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
                                applyVideoMatrix(width, height)
                            }

                            override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                val mp = mediaPlayer
                                if (isVideoReady && textureView.width > 0 && textureView.height > 0) {
                                    val posMs = runCatching { mp?.currentPosition?.toLong() ?: resumePosMs }
                                        .getOrDefault(resumePosMs)
                                    val maxEdge = maxOf(textureView.width, textureView.height).toFloat()
                                    val scale = (540f / maxEdge).coerceAtMost(1f)
                                    val capW = (textureView.width * scale).toInt().coerceAtLeast(1)
                                    val capH = (textureView.height * scale).toInt().coerceAtLeast(1)
                                    runCatching { textureView.getBitmap(capW, capH) }.getOrNull()?.let { snap ->
                                        VideoBannerFrameCache.put(
                                            cacheKey,
                                            CachedVideoBannerFrame(
                                                bitmap = snap.asImageBitmap(),
                                                isPreTransformed = true,
                                                positionMs = posMs
                                            )
                                        )
                                    }
                                }
                                activePlayer = null
                                try {
                                    mp?.release()
                                } catch (_: Exception) {
                                }
                                mediaPlayer = null
                                try {
                                    renderSurface?.release()
                                } catch (_: Exception) {
                                }
                                renderSurface = null
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surface: SurfaceTexture) {}
                        }

                        textureView
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(videoAlpha)
                )
            }
        }
    } else {
        val imageLoader = remember {
            ImageLoader.Builder(context)
                .components {
                    if (Build.VERSION.SDK_INT >= 28) {
                        add(ImageDecoderDecoder.Factory())
                    } else {
                        add(GifDecoder.Factory())
                    }
                }
                .build()
        }

        val imageRequest = remember(uriString) {
            ImageRequest.Builder(context)
                .data(uri)
                .size(1920, 1920)
                .scale(Scale.FIT)
                .precision(Precision.INEXACT)
                .build()
        }

        if (transform.isIdentity) {
            AsyncImage(
                model = imageRequest,
                imageLoader = imageLoader,
                contentDescription = null,
                modifier = modifier,
                contentScale = ContentScale.Crop
            )
        } else {
            val density = LocalDensity.current
            var boxSize by remember { mutableStateOf(IntSize.Zero) }
            var mediaDims by remember(uriString) { mutableStateOf(0f to 0f) }

            val hasDims = boxSize.width > 0 && boxSize.height > 0 && mediaDims.first > 0f && mediaDims.second > 0f
            val rot = ((transform.rotationDeg % 360) + 360) % 360
            val s = transform.scale.coerceIn(1f, 5f)

            val imageModifier = if (hasDims) {
                val bw = boxSize.width.toFloat()
                val bh = boxSize.height.toFloat()
                val mw = mediaDims.first
                val mh = mediaDims.second
                val effW = if (rot % 180 == 0) mw else mh
                val effH = if (rot % 180 == 0) mh else mw
                val baseScale = maxOf(bw / effW, bh / effH)
                val imgBaseW = with(density) { (mw * baseScale).toDp() }
                val imgBaseH = with(density) { (mh * baseScale).toDp() }
                val maxOffX = maxOf(0f, (effW * baseScale * s - bw) / 2f)
                val maxOffY = maxOf(0f, (effH * baseScale * s - bh) / 2f)
                val tx = (transform.offsetXNorm * bw).coerceIn(-maxOffX, maxOffX)
                val ty = (transform.offsetYNorm * bh).coerceIn(-maxOffY, maxOffY)

                Modifier
                    .requiredSize(imgBaseW, imgBaseH)
                    .graphicsLayer {
                        scaleX = s * if (transform.flipX) -1f else 1f
                        scaleY = s * if (transform.flipY) -1f else 1f
                        rotationZ = rot.toFloat()
                        translationX = tx
                        translationY = ty
                    }
            } else {
                Modifier.fillMaxSize()
            }

            Box(
                modifier = modifier
                    .clipToBounds()
                    .onSizeChanged { boxSize = it },
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = imageRequest,
                    imageLoader = imageLoader,
                    contentDescription = null,
                    contentScale = if (hasDims) ContentScale.FillBounds else ContentScale.Crop,
                    onSuccess = { state ->
                        val intrinsic = state.painter.intrinsicSize
                        if (intrinsic.width.isFinite() && intrinsic.height.isFinite() &&
                            intrinsic.width > 0f && intrinsic.height > 0f
                        ) {
                            mediaDims = intrinsic.width to intrinsic.height
                        }
                    },
                    modifier = imageModifier
                )
            }
        }
    }
}




