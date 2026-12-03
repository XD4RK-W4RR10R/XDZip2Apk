package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.webkit.ConsoleMessage
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.generator.WebBundlePreparer
import com.example.data.model.AppBuildConfig
import com.example.data.model.BuildPushProgress
import com.example.data.model.SourceType
import com.example.ui.theme.ForgeAmber
import com.example.ui.theme.ForgeAmberContainer
import com.example.ui.theme.ForgeCoral
import com.example.ui.theme.ForgeCoralContainer
import com.example.ui.theme.ForgeEmerald
import com.example.ui.theme.ForgeEmeraldContainer
import com.example.ui.theme.ForgeIndigo
import com.example.ui.theme.ForgeGradientEnd
import com.example.ui.theme.ForgeGradientMid
import com.example.ui.theme.ForgeGradientStart
import com.example.ui.theme.ForgeIndigoContainer
import com.example.ui.theme.ForgeGlowAmber
import com.example.ui.theme.ForgeGlowEmerald
import com.example.ui.theme.ForgeMintGlow
import com.example.ui.theme.ForgeVioletHeat
import com.example.ui.theme.ForgeZipperSteel
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.net.URLDecoder

/** Signature emerald-to-amber gradient used across the forge identity. */
val ForgeGradientBrush: Brush
    get() = Brush.linearGradient(
        colors = listOf(ForgeGradientStart, ForgeGradientMid, ForgeGradientEnd)
    )

/** Animated signature gradient: emerald tile breathing into amber spark. */
@Composable
fun rememberForgeAnimatedBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "forgeGradient")
    val shift by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 4200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "forgeGradientShift"
    )
    return Brush.linearGradient(
        colors = listOf(ForgeGradientStart, ForgeMintGlow, ForgeGradientMid, ForgeGradientEnd, ForgeVioletHeat),
        start = Offset(shift * 420f, 0f),
        end = Offset(420f + shift * 420f, 320f)
    )
}

/** Cut-corner forged tile shape: two clipped corners, two swept corners. */
object ForgeCutShape : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val cut = minOf(size.minDimension * 0.16f, 26f * density.density)
        val r = minOf(size.minDimension * 0.22f, 30f * density.density)
        val path = Path().apply {
            moveTo(cut, 0f)
            lineTo(size.width - r, 0f)
            quadraticBezierTo(size.width, 0f, size.width, r)
            lineTo(size.width, size.height - cut)
            lineTo(size.width - cut, size.height)
            lineTo(r, size.height)
            quadraticBezierTo(0f, size.height, 0f, size.height - r)
            lineTo(0f, cut)
            close()
        }
        return Outline.Generic(path)
    }
}

/**
 * Full-screen forge backdrop: ink gradient, dot grid, emerald/amber glow
 * orbs and a faint oversized bolt watermark. Every screen inherits it
 * through the scaffold, so the identity is present without screen edits.
 */
@Composable
fun ForgeBackground(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val animated = rememberForgeAnimatedBrush()
    Box(modifier = modifier.fillMaxSize().background(scheme.background)) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Vertical ink wash
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(scheme.background, scheme.surfaceVariant.copy(alpha = 0.45f), scheme.background)
                )
            )
            // Glow orbs
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ForgeGlowEmerald, Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.06f),
                    radius = size.minDimension * 0.62f
                ),
                radius = size.minDimension * 0.62f,
                center = Offset(size.width * 0.88f, size.height * 0.06f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(ForgeGlowAmber, Color.Transparent),
                    center = Offset(size.width * 0.04f, size.height * 0.92f),
                    radius = size.minDimension * 0.55f
                ),
                radius = size.minDimension * 0.55f,
                center = Offset(size.width * 0.04f, size.height * 0.92f)
            )
            // Dot grid
            val step = 26f * density
            val dot = 1.4f * density
            var x = step / 2f
            while (x < size.width) {
                var y = step / 2f
                while (y < size.height) {
                    drawCircle(
                        color = scheme.onSurface.copy(alpha = 0.055f),
                        radius = dot,
                        center = Offset(x, y)
                    )
                    y += step
                }
                x += step
            }
            // Bolt watermark, top-right, very faint
            val bw = size.minDimension * 0.52f
            val bx = size.width - bw * 0.72f
            val by = -bw * 0.18f
            val bolt = Path().apply {
                moveTo(bx + bw * 0.58f, by)
                lineTo(bx + bw * 0.18f, by + bw * 0.56f)
                lineTo(bx + bw * 0.44f, by + bw * 0.56f)
                lineTo(bx + bw * 0.34f, by + bw)
                lineTo(bx + bw * 0.84f, by + bw * 0.40f)
                lineTo(bx + bw * 0.55f, by + bw * 0.40f)
                close()
            }
            drawPath(path = bolt, brush = animated, alpha = 0.07f)
        }
        content()
    }
}

/** Zipper-teeth divider: the ZIP motif as a horizontal rule with a pull. */
@Composable
fun ZipperDivider(modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Box(modifier = modifier.fillMaxWidth().height(14.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxWidth().height(14.dp)) {
            val toothW = 9f * density
            val toothH = 5f * density
            val gap = 5f * density
            val cy = size.height / 2f
            var x = 0f
            var up = true
            while (x + toothW < size.width) {
                drawRoundRect(
                    color = if (up) ForgeZipperSteel.copy(alpha = 0.55f) else scheme.primary.copy(alpha = 0.65f),
                    topLeft = Offset(x, if (up) cy - toothH - 1.5f * density else cy + 1.5f * density),
                    size = Size(toothW, toothH),
                    cornerRadius = CornerRadius(2f * density, 2f * density)
                )
                x += toothW + gap
                up = !up
            }
            drawLine(
                color = scheme.outline.copy(alpha = 0.35f),
                start = Offset(0f, cy),
                end = Offset(size.width, cy),
                strokeWidth = 1f * density
            )
        }
        // Zipper pull at centre
        Box(
            modifier = Modifier
                .size(width = 22.dp, height = 12.dp)
                .clip(RoundedCornerShape(50))
                .background(ForgeGradientBrush),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(width = 10.dp, height = 4.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xFF0A1F16))
            )
        }
    }
}

/** Glass card with animated gradient border and cut corners. */
@Composable
fun GradientBorderCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(elevation = 10.dp, shape = ForgeCutShape, clip = false)
            .clip(ForgeCutShape)
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        scheme.surface.copy(alpha = 0.97f),
                        scheme.surfaceVariant.copy(alpha = 0.78f)
                    )
                )
            )
            .border(width = 1.dp, brush = rememberForgeAnimatedBrush(), shape = ForgeCutShape)
    ) {
        content()
    }
}

/** Small bolt chip: the launcher-icon motif repeated as a section marker. */
@Composable
fun ForgeBoltMark(modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 28.dp) {
    Box(
        modifier = modifier
            .size(size)
            .shadow(elevation = 8.dp, shape = ForgeCutShape, clip = false)
            .clip(ForgeCutShape)
            .background(rememberForgeAnimatedBrush())
            .border(1.dp, ForgeMintGlow.copy(alpha = 0.65f), ForgeCutShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.Bolt,
            contentDescription = null,
            tint = Color(0xFF0A1F16),
            modifier = Modifier.size(size * 0.62f)
        )
    }
}

/** Gradient primary action button (emerald tile into amber spark). */
@Composable
fun ForgePrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.965f else 1f,
        label = "forgeButtonPress"
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        shape = ForgeCutShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color(0xFF06231A),
            disabledContainerColor = Color.Transparent,
            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        modifier = modifier
            .scale(scale)
            .shadow(
                elevation = if (enabled) 14.dp else 0.dp,
                shape = ForgeCutShape,
                clip = false
            )
            .clip(ForgeCutShape)
            .background(
                if (enabled) rememberForgeAnimatedBrush()
                else Brush.linearGradient(
                    listOf(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            )
            .border(
                width = 1.dp,
                color = if (enabled) ForgeMintGlow.copy(alpha = 0.7f) else Color.Transparent,
                shape = ForgeCutShape
            )
    ) {
        content()
    }
}

@Composable
fun ForgeSectionCard(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    GradientBorderCard(modifier = modifier) {
        Column(modifier = Modifier.padding(18.dp)) {
            if (title != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ForgeBoltMark()
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "XD://FORGE",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.tertiary
                        )
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge,
                            color = scheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = scheme.onSurfaceVariant
                            )
                        }
                    }
                    if (trailing != null) {
                        trailing()
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                ZipperDivider()
                Spacer(modifier = Modifier.height(12.dp))
            }
            content()
        }
    }
}

@Composable
fun BuildStatusPill(
    status: String?,
    conclusion: String?,
    modifier: Modifier = Modifier
) {
    val (label, bg, fg, icon) = when {
        status == "in_progress" -> Quad("Building", ForgeIndigoContainer, ForgeIndigo, Icons.Rounded.Sync)
        status == "queued" || status == "waiting" -> Quad("Queued", ForgeAmberContainer, ForgeAmber, Icons.Rounded.Schedule)
        conclusion == "success" -> Quad("Success", ForgeEmeraldContainer, ForgeEmerald, Icons.Rounded.CheckCircle)
        conclusion == "failure" || conclusion == "timed_out" -> Quad("Failed", ForgeCoralContainer, ForgeCoral, Icons.Rounded.Error)
        conclusion == "cancelled" -> Quad("Cancelled", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Rounded.Close)
        else -> Quad(status ?: "Unknown", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant, Icons.Rounded.Schedule)
    }

    val animatedBg by animateColorAsState(bg, label = "pillBg")

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = animatedBg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (status == "in_progress") {
                val pulse = rememberInfiniteTransition(label = "pillPulse")
                val alpha by pulse.animateFloat(
                    initialValue = 0.35f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 650),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "pillPulseAlpha"
                )
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(fg.copy(alpha = alpha))
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = fg,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

private const val PREVIEW_HOST = "preview.xdaistudio.local"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebPreviewDialog(
    config: AppBuildConfig,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var preparedAssets by remember(config) { mutableStateOf<Map<String, ByteArray>?>(null) }
    var prepError by remember(config) { mutableStateOf<String?>(null) }
    var pageProgress by remember { mutableIntStateOf(0) }
    var consoleError by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var fileUploadCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val fileChooserLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        fileUploadCallback?.onReceiveValue(uris)
        fileUploadCallback = null
    }

    LaunchedEffect(config) {
        consoleError = null
        prepError = null
        if (config.sourceType == SourceType.WEB_URL) {
            preparedAssets = emptyMap()
        } else {
            preparedAssets = null
            runCatching {
                withContext(Dispatchers.IO) {
                    WebBundlePreparer.prepareWebAssetsForRuntime(context, config)
                }
            }.onSuccess { assets ->
                preparedAssets = assets
                if (assets.isEmpty()) {
                    prepError = "No index.html or web files found inside bundle."
                }
            }.onFailure { err ->
                prepError = err.localizedMessage ?: "Failed to prepare bundle for preview"
                preparedAssets = emptyMap()
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = config.appName.ifBlank { "XD AI Studio Preview" },
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when (config.sourceType) {
                                SourceType.WEB_URL -> config.websiteUrl
                                SourceType.HTML_CODE -> "Inline HTML Live Preview"
                                SourceType.PROJECT_ZIP -> when {
                                    config.zipIsNativeAndroid -> "Native Android Project (${config.zipEntryCount} files)"
                                    config.zipIsNodeProject -> "AI Studio / React ZIP (${config.zipEntryCount} files)"
                                    else -> "ZIP Bundle (${config.zipFileName})"
                                }
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { webViewRef?.reload() },
                        modifier = Modifier.testTag("reload_preview_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Reload preview")
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_preview_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close preview")
                    }
                }

                if (pageProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { pageProgress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                    )
                }

                val assets = preparedAssets
                if (assets == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Preparing Live Runtime...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (prepError != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = prepError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    val lowerKeyMap = remember(assets) {
                        assets.keys.associateBy { it.lowercase() }
                    }
                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                webViewRef = this
                                settings.javaScriptEnabled = config.jsEnabled
                                settings.domStorageEnabled = config.domStorageEnabled
                                settings.databaseEnabled = config.domStorageEnabled
                                settings.allowFileAccess = config.allowFileAccess
                                settings.allowContentAccess = true
                                settings.mediaPlaybackRequiresUserGesture = false
                                settings.setGeolocationEnabled(config.permLocation)
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                                settings.setSupportZoom(config.zoomEnabled)
                                settings.builtInZoomControls = config.zoomEnabled
                                settings.displayZoomControls = false
                                if (config.customUserAgent.isNotBlank()) {
                                    settings.userAgentString = config.customUserAgent
                                }

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        pageProgress = newProgress
                                    }

                                    override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                                        if (msg?.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                                            consoleError = msg.message()
                                        }
                                        return super.onConsoleMessage(msg)
                                    }

                                    override fun onPermissionRequest(request: PermissionRequest?) {
                                        if (request == null) return
                                        val granted = request.resources.filter { resource ->
                                            when (resource) {
                                                PermissionRequest.RESOURCE_VIDEO_CAPTURE ->
                                                    config.permCamera &&
                                                        ctx.checkSelfPermission(Manifest.permission.CAMERA) ==
                                                        PackageManager.PERMISSION_GRANTED
                                                PermissionRequest.RESOURCE_AUDIO_CAPTURE ->
                                                    config.permMicrophone &&
                                                        ctx.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
                                                        PackageManager.PERMISSION_GRANTED
                                                else -> false
                                            }
                                        }.toTypedArray()
                                        if (granted.isEmpty()) request.deny() else request.grant(granted)
                                    }

                                    override fun onGeolocationPermissionsShowPrompt(
                                        origin: String?,
                                        callback: GeolocationPermissions.Callback?
                                    ) {
                                        val locationGranted =
                                            ctx.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
                                                PackageManager.PERMISSION_GRANTED ||
                                                ctx.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
                                                PackageManager.PERMISSION_GRANTED
                                        callback?.invoke(origin, config.permLocation && locationGranted, false)
                                    }

                                    override fun onShowFileChooser(
                                        webView: WebView?,
                                        filePathCallback: ValueCallback<Array<Uri>>?,
                                        fileChooserParams: FileChooserParams?
                                    ): Boolean {
                                        fileUploadCallback?.onReceiveValue(null)
                                        fileUploadCallback = filePathCallback
                                        val intent = fileChooserParams?.createIntent() ?: run {
                                            fileUploadCallback?.onReceiveValue(null)
                                            fileUploadCallback = null
                                            return false
                                        }
                                        return try {
                                            fileChooserLauncher.launch(intent)
                                            true
                                        } catch (e: Exception) {
                                            fileUploadCallback?.onReceiveValue(null)
                                            fileUploadCallback = null
                                            false
                                        }
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldInterceptRequest(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): WebResourceResponse? {
                                        val url = request?.url ?: return null
                                        if (!PREVIEW_HOST.equals(url.host, ignoreCase = true)) {
                                            return null
                                        }
                                        val decoded = runCatching {
                                            URLDecoder.decode(url.path ?: "/", "UTF-8")
                                        }.getOrElse { url.path ?: "/" }
                                        var relPath = decoded.trimStart('/')
                                        if (relPath.isBlank()) relPath = "index.html"

                                        val matchedKey = when {
                                            assets.containsKey(relPath) -> relPath
                                            lowerKeyMap.containsKey(relPath.lowercase()) -> lowerKeyMap[relPath.lowercase()]
                                            !relPath.substringAfterLast('/').contains('.') -> "index.html"
                                            else -> null
                                        } ?: return WebResourceResponse(
                                            "text/plain",
                                            "UTF-8",
                                            404,
                                            "Not Found",
                                            mapOf("Access-Control-Allow-Origin" to "*"),
                                            ByteArrayInputStream(ByteArray(0))
                                        )

                                        val bytes = assets[matchedKey] ?: return null
                                        val mime = guessWebMimeType(matchedKey)
                                        val encoding = if (isTextWebMime(mime)) "UTF-8" else null
                                        return WebResourceResponse(
                                            mime,
                                            encoding,
                                            200,
                                            "OK",
                                            mapOf(
                                                "Access-Control-Allow-Origin" to "*",
                                                "Cache-Control" to "no-cache"
                                            ),
                                            ByteArrayInputStream(bytes)
                                        )
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        if (config.customJsInjection.isNotBlank()) {
                                            view?.evaluateJavascript(config.customJsInjection, null)
                                        }
                                    }
                                }

                                setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                                    runCatching {
                                        if (url.startsWith("blob:") || url.startsWith("data:")) {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        } else {
                                            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
                                            val request = DownloadManager.Request(Uri.parse(url)).apply {
                                                setMimeType(mimeType)
                                                addRequestHeader("User-Agent", userAgent)
                                                setTitle(fileName)
                                                setNotificationVisibility(
                                                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                                                )
                                                setDestinationInExternalPublicDir(
                                                    Environment.DIRECTORY_DOWNLOADS,
                                                    fileName
                                                )
                                            }
                                            val dm = ctx.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                                            dm.enqueue(request)
                                            Toast.makeText(ctx, "Downloading $fileName", Toast.LENGTH_SHORT).show()
                                        }
                                    }.onFailure {
                                        runCatching {
                                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                        }
                                    }
                                }

                                when (config.sourceType) {
                                    SourceType.WEB_URL -> {
                                        val raw = config.websiteUrl.trim()
                                        val targetUrl = if (raw.startsWith("http://") || raw.startsWith("https://")) {
                                            raw
                                        } else {
                                            "https://$raw"
                                        }
                                        loadUrl(targetUrl)
                                    }
                                    SourceType.HTML_CODE, SourceType.PROJECT_ZIP -> {
                                        loadUrl("https://$PREVIEW_HOST/index.html")
                                    }
                                }
                            }
                        },
                        onRelease = { view ->
                            view.stopLoading()
                            view.webChromeClient = null
                            view.webViewClient = WebViewClient()
                            view.destroy()
                            if (webViewRef === view) webViewRef = null
                        }
                    )
                }

                if (!consoleError.isNullOrBlank()) {
                    Surface(
                        color = ForgeCoralContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = consoleError.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = ForgeCoral,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { consoleError = null },
                                modifier = Modifier.size(24.dp)
                            ) {
                                Icon(Icons.Rounded.Close, contentDescription = "Dismiss error", tint = ForgeCoral, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun guessWebMimeType(path: String): String {
    val clean = path.lowercase()
    return when {
        clean.endsWith(".html") || clean.endsWith(".htm") -> "text/html"
        clean.endsWith(".js") || clean.endsWith(".mjs") || clean.endsWith(".cjs") -> "application/javascript"
        clean.endsWith(".ts") || clean.endsWith(".tsx") || clean.endsWith(".jsx") -> "text/plain"
        clean.endsWith(".css") -> "text/css"
        clean.endsWith(".json") || clean.endsWith(".webmanifest") -> "application/json"
        clean.endsWith(".svg") -> "image/svg+xml"
        clean.endsWith(".png") -> "image/png"
        clean.endsWith(".jpg") || clean.endsWith(".jpeg") -> "image/jpeg"
        clean.endsWith(".webp") -> "image/webp"
        clean.endsWith(".gif") -> "image/gif"
        clean.endsWith(".ico") -> "image/x-icon"
        clean.endsWith(".woff2") -> "font/woff2"
        clean.endsWith(".woff") -> "font/woff"
        clean.endsWith(".ttf") -> "font/ttf"
        clean.endsWith(".mp3") -> "audio/mpeg"
        clean.endsWith(".wav") -> "audio/wav"
        clean.endsWith(".mp4") -> "video/mp4"
        else -> "application/octet-stream"
    }
}

private fun isTextWebMime(mime: String): Boolean {
    return mime.startsWith("text/") ||
        mime == "application/javascript" ||
        mime == "application/json" ||
        mime == "image/svg+xml"
}

@Composable
fun WorkflowYamlDialog(
    yaml: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "GitHub Actions Workflow",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = ".github/workflows/apkforge-release.yml",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("workflow.yml", yaml))
                        },
                        modifier = Modifier.testTag("copy_yaml_button")
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy workflow YAML")
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_yaml_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close YAML dialog")
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 180.dp, max = 420.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = yaml,
                        fontFamily = JetBrainsMonoFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
        }
    }
}

@Composable
fun BuildPushProgressDialog(
    progress: BuildPushProgress,
    onDismiss: () -> Unit,
    onViewBuildsTab: () -> Unit
) {
    val context = LocalContext.current
    if (!progress.isRunning && !progress.isSuccess && progress.errorMessage == null && progress.logs.isEmpty()) {
        return
    }

    Dialog(onDismissRequest = { if (!progress.isRunning) onDismiss() }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    progress.isSuccess -> ForgeEmeraldContainer
                                    progress.errorMessage != null -> ForgeCoralContainer
                                    else -> ForgeIndigoContainer
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = when {
                                progress.isSuccess -> Icons.Rounded.CheckCircle
                                progress.errorMessage != null -> Icons.Rounded.Error
                                else -> Icons.Rounded.RocketLaunch
                            },
                            contentDescription = null,
                            tint = when {
                                progress.isSuccess -> ForgeEmerald
                                progress.errorMessage != null -> ForgeCoral
                                else -> ForgeIndigo
                            }
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                progress.isSuccess -> "GitHub Build Triggered!"
                                progress.errorMessage != null -> "Push Failed"
                                else -> "Forging on GitHub..."
                            },
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = progress.statusMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (progress.totalSteps > 0) {
                    val fraction = (progress.currentStep.toFloat() / progress.totalSteps.toFloat()).coerceIn(0f, 1f)
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${progress.currentStep} / ${progress.totalSteps} files committed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else if (progress.isRunning) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 120.dp, max = 220.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(progress.logs) { line ->
                        Text(
                            text = line,
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (line.startsWith("✓")) ForgeEmerald
                            else if (line.startsWith("✗")) ForgeCoral
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (!progress.isRunning) {
                    Spacer(modifier = Modifier.height(16.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!progress.actionsUrl.isNullOrBlank()) {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(progress.actionsUrl))
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("open_github_actions_btn")
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Rounded.OpenInNew,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("GitHub")
                            }
                        }
                        Button(
                            onClick = {
                                onDismiss()
                                if (progress.isSuccess) onViewBuildsTab()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("progress_done_btn")
                        ) {
                            Text(if (progress.isSuccess) "Monitor Build" else "Close")
                        }
                    }
                }
            }
        }
    }
}

fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
    }
}

@Composable
fun InstantApkResultDialog(
    result: com.example.data.generator.LocalApkBuildResult?,
    onSaveAs: () -> Unit,
    onShareApk: () -> Unit,
    onViewBuilds: () -> Unit,
    onDismiss: () -> Unit
) {
    if (result == null) return

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(ForgeEmeraldContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Rounded.Android,
                            contentDescription = null,
                            tint = ForgeEmerald
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "APK Generated!",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "${result.fileName} (${formatFileSize(result.fileSizeBytes)})",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = ForgeEmerald
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Package: ${result.packageName}",
                            fontFamily = JetBrainsMonoFamily,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Text(
                            text = "Saved to: ${result.savedLocationLabel}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Signed: APK Signature Scheme v2",
                            style = MaterialTheme.typography.bodySmall,
                            color = ForgeEmerald
                        )
                    }
                }

                if (result.warnings.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = ForgeAmberContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            result.warnings.forEach { warn ->
                                Text(
                                    text = warn,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ForgeAmber
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSaveAs,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("save_instant_apk_as_btn")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save As")
                    }
                    OutlinedButton(
                        onClick = onShareApk,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("share_instant_apk_btn")
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share")
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("close_instant_apk_dialog_btn")
                    ) {
                        Text("Done")
                    }
                    Button(
                        onClick = {
                            onDismiss()
                            onViewBuilds()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("view_in_builds_btn")
                    ) {
                        Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Builds")
                    }
                }
            }
        }
    }
}
