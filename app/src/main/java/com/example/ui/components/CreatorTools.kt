package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

// ---------------------------------------------------------------------------
// HTML template picker
// ---------------------------------------------------------------------------

private data class HtmlTemplate(
    val name: String,
    val description: String,
    val glyph: String,
    val html: String
)

private val htmlTemplates: List<HtmlTemplate> by lazy {
    listOf(
        HtmlTemplate(
            name = "Portfolio",
            description = "Personal profile, skills and project cards",
            glyph = "◉",
            html = portfolioTemplate
        ),
        HtmlTemplate(
            name = "Business Landing",
            description = "Hero, services, pricing and contact CTA",
            glyph = "◆",
            html = businessTemplate
        ),
        HtmlTemplate(
            name = "Online Shop",
            description = "Product grid with working cart counter",
            glyph = "▦",
            html = shopTemplate
        ),
        HtmlTemplate(
            name = "Blog / News",
            description = "Article list with categories and reading view",
            glyph = "☰",
            html = blogTemplate
        ),
        HtmlTemplate(
            name = "Calculator / Utility",
            description = "Working calculator plus unit converter",
            glyph = "＋",
            html = calculatorTemplate
        )
    )
}

@Composable
fun HtmlTemplatePickerDialog(
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose a Template") },
        text = {
            Column {
                Text(
                    text = "Offline-ready starter pages. Pick one, then edit the text in the HTML editor.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.height(360.dp)
                ) {
                    items(htmlTemplates) { template ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(template.html) }
                                .testTag("html_template_${template.name}")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = template.glyph,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = template.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = template.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        text = "${template.html.lines().size} lines • ${template.html.length / 1024} KB • offline-ready",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

// ---------------------------------------------------------------------------
// Icon generator
// ---------------------------------------------------------------------------

private enum class IconShape(val label: String) {
    ROUNDED("Rounded"),
    CIRCLE("Circle"),
    SQUIRCLE("Squircle")
}

private data class IconPalette(val name: String, val start: Color, val end: Color)

private val iconPalettes = listOf(
    IconPalette("Emerald", Color(0xFF00E69A), Color(0xFF009E6B)),
    IconPalette("Indigo", Color(0xFF818CF8), Color(0xFF4F46E5)),
    IconPalette("Ocean", Color(0xFF38BDF8), Color(0xFF0369A1)),
    IconPalette("Sunset", Color(0xFFFBBF24), Color(0xFFEA580C)),
    IconPalette("Rose", Color(0xFFFB7185), Color(0xFFBE123C)),
    IconPalette("Violet", Color(0xFFC084FC), Color(0xFF7E22CE)),
    IconPalette("Slate", Color(0xFF64748B), Color(0xFF1E293B)),
    IconPalette("Mint Dark", Color(0xFF134E4A), Color(0xFF042F2E)),
    IconPalette("Forge", Color(0xFF00E69A), Color(0xFFFFB020)),
    IconPalette("Coral", Color(0xFFFF8A65), Color(0xFFD84315)),
    IconPalette("Lime", Color(0xFFA3E635), Color(0xFF3F6212)),
    IconPalette("Sky Violet", Color(0xFF38BDF8), Color(0xFF7C3AED)),
    IconPalette("Gold", Color(0xFFFDE68A), Color(0xFFB45309)),
    IconPalette("Teal", Color(0xFF2DD4BF), Color(0xFF0F766E)),
    IconPalette("Magenta", Color(0xFFF472B6), Color(0xFF86198F)),
    IconPalette("Midnight", Color(0xFF334155), Color(0xFF020617))
)

@Composable
fun IconGeneratorDialog(
    initialLetter: String,
    onIconReady: (Uri) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var symbol by remember(initialLetter) {
        mutableStateOf(initialLetter.trim().take(2).ifBlank { "A" })
    }
    var palette by remember { mutableStateOf(iconPalettes[0]) }
    var shape by remember { mutableStateOf(IconShape.ROUNDED) }
    var errorText by remember { mutableStateOf("") }
    var letterWeight by remember { mutableStateOf(FontWeight.Bold) }
    var letterScale by remember { mutableStateOf(1f) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate App Icon") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            ) {
                // Live preview
                Box(
                    modifier = Modifier.size(120.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(120.dp)) {
                        val brush = Brush.linearGradient(
                            colors = listOf(palette.start, palette.end),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height)
                        )
                        when (shape) {
                            IconShape.CIRCLE -> drawCircle(brush = brush)
                            IconShape.ROUNDED -> drawRoundRect(
                                brush = brush,
                                cornerRadius = CornerRadius(size.width * 0.22f, size.height * 0.22f),
                                size = Size(size.width, size.height)
                            )
                            IconShape.SQUIRCLE -> drawRoundRect(
                                brush = brush,
                                cornerRadius = CornerRadius(size.width * 0.38f, size.height * 0.38f),
                                size = Size(size.width, size.height)
                            )
                        }
                    }
                    Text(
                        text = symbol.ifBlank { "?" },
                        color = Color.White,
                        fontSize = (52 * letterScale).sp,
                        fontWeight = letterWeight,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.height(14.dp))

                OutlinedTextField(
                    value = symbol,
                    onValueChange = { value ->
                        // 1-2 letters, or one emoji (surrogate pair / ZWJ sequence).
                        if (value.length <= 4) symbol = value
                    },
                    label = { Text("Letter or emoji") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("icon_generator_symbol_input")
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Color swatches (two rows of four)
                iconPalettes.chunked(4).forEach { rowPalettes ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 4.dp)
                    ) {
                        rowPalettes.forEach { option ->
                            val selected = option == palette
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        Brush.linearGradient(listOf(option.start, option.end))
                                    )
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onSurface
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                        shape = CircleShape
                                    )
                                    .clickable { palette = option }
                                    .testTag("icon_palette_${option.name}"),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Text(text = "✓", color = Color.White, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IconShape.entries.forEach { option ->
                        FilterChip(
                            selected = shape == option,
                            onClick = { shape = option },
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("icon_shape_${option.name}")
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        "Normal" to FontWeight.Normal,
                        "Bold" to FontWeight.Bold,
                        "Extra" to FontWeight.ExtraBold
                    ).forEach { (label, weight) ->
                        FilterChip(
                            selected = letterWeight == weight,
                            onClick = { letterWeight = weight },
                            label = { Text(label) },
                            modifier = Modifier.testTag("icon_letter_weight_$label")
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Letter size ${(letterScale * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = letterScale,
                    onValueChange = { letterScale = it },
                    valueRange = 0.6f..1.25f,
                    modifier = Modifier.fillMaxWidth().testTag("icon_letter_size_slider")
                )

                if (errorText.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val uri = runCatching {
                        renderIconPng(
                            context = context,
                            symbol = symbol.trim().ifBlank { "A" },
                            palette = palette,
                            shape = shape,
                            letterWeight = letterWeight,
                            letterScale = letterScale
                        )
                    }.getOrElse { error ->
                        errorText = "Could not generate icon: ${error.message ?: "unknown error"}"
                        null
                    }
                    if (uri != null) onIconReady(uri)
                },
                modifier = Modifier.testTag("generate_icon_button")
            ) {
                Text("Generate Icon")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun renderIconPng(
    context: android.content.Context,
    symbol: String,
    palette: IconPalette,
    shape: IconShape,
    letterWeight: FontWeight = FontWeight.Bold,
    letterScale: Float = 1f
): Uri {
    val sizePx = 512
    val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(bitmap)

    val bounds = RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat())
    val clipPath = AndroidPath()
    when (shape) {
        IconShape.CIRCLE -> clipPath.addCircle(
            sizePx / 2f, sizePx / 2f, sizePx / 2f, AndroidPath.Direction.CW
        )
        IconShape.ROUNDED -> clipPath.addRoundRect(
            bounds, sizePx * 0.22f, sizePx * 0.22f, AndroidPath.Direction.CW
        )
        IconShape.SQUIRCLE -> {
            // Cubic approximation of a squircle.
            val s = sizePx.toFloat()
            val c = s * 0.18f
            clipPath.moveTo(s / 2f, 0f)
            clipPath.cubicTo(s - c, 0f, s, c, s, s / 2f)
            clipPath.cubicTo(s, s - c, s - c, s, s / 2f, s)
            clipPath.cubicTo(c, s, 0f, s - c, 0f, s / 2f)
            clipPath.cubicTo(0f, c, c, 0f, s / 2f, 0f)
            clipPath.close()
        }
    }
    canvas.clipPath(clipPath)

    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, sizePx.toFloat(), sizePx.toFloat(),
            palette.start.toArgb(), palette.end.toArgb(),
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(bounds, bgPaint)

    // Soft top highlight.
    val highlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        alpha = 36
    }
    canvas.drawRect(0f, 0f, sizePx.toFloat(), sizePx * 0.5f, highlightPaint)

    // Centered bold symbol, shrunk to fit.
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.WHITE
        typeface = Typeface.create(
            Typeface.DEFAULT,
            when (letterWeight) {
                FontWeight.Normal -> Typeface.NORMAL
                FontWeight.ExtraBold -> Typeface.BOLD
                else -> Typeface.BOLD
            }
        )
        if (letterWeight == FontWeight.ExtraBold) {
            isFakeBoldText = true
        }
        textAlign = Paint.Align.CENTER
        textSize = sizePx * 0.46f * letterScale
    }
    val maxTextWidth = sizePx * 0.68f
    val measured = textPaint.measureText(symbol)
    if (measured > maxTextWidth && measured > 0f) {
        textPaint.textSize = textPaint.textSize * (maxTextWidth / measured)
    }
    val metrics = textPaint.fontMetrics
    val baseline = sizePx / 2f - (metrics.ascent + metrics.descent) / 2f
    canvas.drawText(symbol, sizePx / 2f, baseline, textPaint)

    // filesDir/workspace is exposed by the FileProvider (file_paths.xml).
    val dir = File(context.filesDir, "workspace/generated-icons").apply { mkdirs() }
    val file = File(dir, "icon-${System.currentTimeMillis()}.png")
    FileOutputStream(file).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
    }
    bitmap.recycle()
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
}

// ---------------------------------------------------------------------------
// Offline HTML templates (self-contained: inline CSS/JS, no external assets)
// ---------------------------------------------------------------------------

private val portfolioTemplate = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>My Portfolio</title>
<style>
  *{margin:0;padding:0;box-sizing:border-box;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}
  body{background:#0b111e;color:#e8eef7;line-height:1.6}
  .wrap{max-width:720px;margin:0 auto;padding:24px 18px 48px}
  .hero{text-align:center;padding:44px 0 28px}
  .avatar{width:104px;height:104px;border-radius:50%;margin:0 auto 16px;display:flex;align-items:center;justify-content:center;font-size:42px;font-weight:800;color:#06281b;background:linear-gradient(135deg,#00e69a,#009e6b)}
  h1{font-size:30px;letter-spacing:-.5px}
  .role{color:#00d084;font-weight:600;margin-top:4px}
  .bio{color:#94a3b8;margin:14px auto 0;max-width:520px}
  .btn{display:inline-block;margin-top:20px;padding:12px 26px;border-radius:999px;background:#00d084;color:#06281b;font-weight:700;text-decoration:none}
  h2{font-size:20px;margin:34px 0 14px}
  .chips{display:flex;flex-wrap:wrap;gap:8px}
  .chip{background:#16213a;border:1px solid #26355a;color:#c7d2fe;padding:7px 14px;border-radius:999px;font-size:13px;font-weight:600}
  .card{background:#111a2e;border:1px solid #1f2c4a;border-radius:18px;padding:18px;margin-bottom:12px}
  .card h3{font-size:16px;margin-bottom:6px}
  .card p{color:#94a3b8;font-size:14px}
  .tag{color:#00d084;font-size:12px;font-weight:700;text-transform:uppercase;letter-spacing:.6px}
  footer{text-align:center;color:#5b6b87;font-size:13px;margin-top:40px}
</style>
</head>
<body>
<div class="wrap">
  <section class="hero">
    <div class="avatar">YN</div>
    <h1>Your Name</h1>
    <p class="role">Designer &amp; Developer</p>
    <p class="bio">Write a short line about yourself here. What you do, what you love, and what you can help people with.</p>
    <a class="btn" href="mailto:you@example.com">Contact Me</a>
  </section>

  <h2>Skills</h2>
  <div class="chips">
    <span class="chip">UI Design</span><span class="chip">Android</span>
    <span class="chip">Web</span><span class="chip">Branding</span>
    <span class="chip">Photography</span>
  </div>

  <h2>Projects</h2>
  <div class="card"><p class="tag">App</p><h3>Project One</h3><p>Describe your best project here — what it does and why it matters.</p></div>
  <div class="card"><p class="tag">Web</p><h3>Project Two</h3><p>Another project. Keep it short: problem, solution, result.</p></div>
  <div class="card"><p class="tag">Design</p><h3>Project Three</h3><p>Showcase your work with a clear, simple description.</p></div>

  <footer>Made with XD AI Studio</footer>
</div>
</body>
</html>
""".trimIndent()

private val businessTemplate = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>My Business</title>
<style>
  *{margin:0;padding:0;box-sizing:border-box;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}
  body{background:#0b111e;color:#e8eef7;line-height:1.6}
  .wrap{max-width:760px;margin:0 auto;padding:22px 18px 48px}
  nav{display:flex;justify-content:space-between;align-items:center;padding:6px 0 18px}
  .logo{font-weight:800;font-size:19px}.logo span{color:#00d084}
  .call{background:#00d084;color:#06281b;font-weight:700;padding:9px 18px;border-radius:999px;text-decoration:none;font-size:14px}
  .hero{text-align:center;padding:36px 8px 30px;background:linear-gradient(160deg,#10203c,#0b111e);border:1px solid #1f2c4a;border-radius:24px}
  h1{font-size:30px;line-height:1.25;letter-spacing:-.5px}
  h1 span{color:#00d084}
  .sub{color:#94a3b8;margin:14px auto 22px;max-width:520px}
  .btn{display:inline-block;padding:13px 28px;border-radius:999px;background:#00d084;color:#06281b;font-weight:700;text-decoration:none}
  h2{font-size:20px;margin:34px 0 14px;text-align:center}
  .grid{display:grid;grid-template-columns:1fr 1fr;gap:12px}
  .card{background:#111a2e;border:1px solid #1f2c4a;border-radius:18px;padding:18px}
  .icon{font-size:26px;margin-bottom:8px}
  .card h3{font-size:15px;margin-bottom:5px}
  .card p{color:#94a3b8;font-size:13px}
  .price{text-align:center;background:#111a2e;border:1px solid #00d084;border-radius:20px;padding:24px}
  .amount{font-size:34px;font-weight:800;color:#00d084}
  footer{text-align:center;color:#5b6b87;font-size:13px;margin-top:40px}
  @media(max-width:480px){.grid{grid-template-columns:1fr}}
</style>
</head>
<body>
<div class="wrap">
  <nav><div class="logo">My<span>Business</span></div><a class="call" href="tel:+8801000000000">Call Us</a></nav>

  <section class="hero">
    <h1>We help your business <span>grow faster</span></h1>
    <p class="sub">Replace this with your main promise. One clear sentence about the result your customers get.</p>
    <a class="btn" href="https://wa.me/8801000000000">Chat on WhatsApp</a>
  </section>

  <h2>Our Services</h2>
  <div class="grid">
    <div class="card"><div class="icon">⚡</div><h3>Fast Service</h3><p>Describe service one and its benefit.</p></div>
    <div class="card"><div class="icon">🛡️</div><h3>Trusted Quality</h3><p>Describe service two and its benefit.</p></div>
    <div class="card"><div class="icon">💬</div><h3>Friendly Support</h3><p>Describe service three and its benefit.</p></div>
    <div class="card"><div class="icon">🏷️</div><h3>Fair Price</h3><p>Describe service four and its benefit.</p></div>
  </div>

  <h2>Popular Package</h2>
  <div class="price">
    <p>Starter Package</p>
    <p class="amount">999 Tk</p>
    <p style="color:#94a3b8;font-size:14px">Everything included. No hidden charges.</p>
    <a class="btn" style="margin-top:16px" href="tel:+8801000000000">Order Now</a>
  </div>

  <footer>Your address here · Open every day 9 AM – 9 PM</footer>
</div>
</body>
</html>
""".trimIndent()

private val shopTemplate = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>My Shop</title>
<style>
  *{margin:0;padding:0;box-sizing:border-box;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}
  body{background:#0b111e;color:#e8eef7;line-height:1.55}
  .wrap{max-width:760px;margin:0 auto;padding:20px 16px 48px}
  header{display:flex;justify-content:space-between;align-items:center;margin-bottom:6px}
  .logo{font-weight:800;font-size:21px}.logo span{color:#00d084}
  .cart{position:relative;background:#16213a;border:1px solid #26355a;border-radius:999px;padding:9px 16px;font-weight:700;font-size:14px}
  .badge{position:absolute;top:-7px;right:-5px;background:#f59e0b;color:#2b1a00;font-size:11px;font-weight:800;min-width:20px;height:20px;border-radius:999px;display:flex;align-items:center;justify-content:center;padding:0 5px}
  .sub{color:#94a3b8;font-size:14px;margin-bottom:18px}
  .grid{display:grid;grid-template-columns:1fr 1fr;gap:12px}
  .card{background:#111a2e;border:1px solid #1f2c4a;border-radius:18px;padding:14px}
  .thumb{height:96px;border-radius:13px;display:flex;align-items:center;justify-content:center;font-size:42px;margin-bottom:11px}
  .card h3{font-size:15px}
  .desc{color:#94a3b8;font-size:12.5px;margin:3px 0 9px}
  .row{display:flex;justify-content:space-between;align-items:center}
  .price{color:#00d084;font-weight:800}
  .add{background:#00d084;color:#06281b;border:none;font-weight:700;padding:8px 15px;border-radius:999px;cursor:pointer;font-size:13px}
  .add:active{transform:scale(.96)}
  .order{display:block;text-align:center;margin-top:20px;padding:14px;border-radius:999px;background:#f59e0b;color:#2b1a00;font-weight:800;text-decoration:none}
  footer{text-align:center;color:#5b6b87;font-size:13px;margin-top:32px}
</style>
</head>
<body>
<div class="wrap">
  <header>
    <div class="logo">My<span>Shop</span></div>
    <div class="cart">🛒 Cart <span class="badge" id="cartCount">0</span></div>
  </header>
  <p class="sub">Quality products, cash on delivery. Tap Add to build your order.</p>

  <div class="grid" id="products"></div>

  <a class="order" id="orderBtn" href="https://wa.me/8801000000000">Order via WhatsApp</a>
  <footer>Delivery charge may apply · Replace products, prices and number</footer>
</div>
<script>
  var products = [
    {name:'Product One', desc:'Short description here', price:499, emoji:'🎧', bg:'linear-gradient(135deg,#134e4a,#042f2e)'},
    {name:'Product Two', desc:'Short description here', price:799, emoji:'⌚', bg:'linear-gradient(135deg,#312e81,#1e1b4b)'},
    {name:'Product Three', desc:'Short description here', price:349, emoji:'🎒', bg:'linear-gradient(135deg,#7c2d12,#431407)'},
    {name:'Product Four', desc:'Short description here', price:1299, emoji:'👟', bg:'linear-gradient(135deg,#831843,#500724)'}
  ];
  var cart = {};
  function render(){
    var html = '';
    products.forEach(function(p, i){
      html += '<div class="card"><div class="thumb" style="background:' + p.bg + '">' + p.emoji + '</div>'
        + '<h3>' + p.name + '</h3><p class="desc">' + p.desc + '</p>'
        + '<div class="row"><span class="price">' + p.price + ' Tk</span>'
        + '<button class="add" onclick="addToCart(' + i + ')">Add</button></div></div>';
    });
    document.getElementById('products').innerHTML = html;
  }
  function addToCart(i){
    cart[i] = (cart[i] || 0) + 1;
    var count = 0, total = 0, lines = [];
    Object.keys(cart).forEach(function(k){
      count += cart[k];
      total += cart[k] * products[k].price;
      lines.push(products[k].name + ' x' + cart[k]);
    });
    document.getElementById('cartCount').textContent = count;
    var msg = 'Hello! I want to order: ' + lines.join(', ') + ' — Total ' + total + ' Tk';
    document.getElementById('orderBtn').href =
      'https://wa.me/8801000000000?text=' + encodeURIComponent(msg);
    document.getElementById('orderBtn').textContent =
      'Order via WhatsApp · Total ' + total + ' Tk';
  }
  render();
</script>
</body>
</html>
""".trimIndent()

private val blogTemplate = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>My Blog</title>
<style>
  *{margin:0;padding:0;box-sizing:border-box;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}
  body{background:#0b111e;color:#e8eef7;line-height:1.65}
  .wrap{max-width:700px;margin:0 auto;padding:22px 18px 48px}
  .logo{font-weight:800;font-size:22px}.logo span{color:#00d084}
  .sub{color:#94a3b8;font-size:14px;margin:4px 0 18px}
  .chips{display:flex;gap:8px;overflow-x:auto;padding-bottom:6px;margin-bottom:14px}
  .chip{white-space:nowrap;background:#16213a;border:1px solid #26355a;color:#c7d2fe;padding:7px 15px;border-radius:999px;font-size:13px;font-weight:600;cursor:pointer}
  .chip.active{background:#00d084;color:#06281b;border-color:#00d084}
  .card{background:#111a2e;border:1px solid #1f2c4a;border-radius:18px;padding:18px;margin-bottom:12px;cursor:pointer}
  .cat{color:#00d084;font-size:11.5px;font-weight:700;text-transform:uppercase;letter-spacing:.7px}
  .card h2{font-size:18px;line-height:1.35;margin:6px 0}
  .card p{color:#94a3b8;font-size:14px}
  .meta{color:#5b6b87;font-size:12.5px;margin-top:10px}
  .reader{display:none;background:#111a2e;border:1px solid #1f2c4a;border-radius:18px;padding:22px}
  .reader h2{font-size:23px;line-height:1.3;margin:8px 0 14px}
  .reader p{color:#cbd5e1;margin-bottom:14px}
  .back{background:none;border:1px solid #26355a;color:#c7d2fe;padding:8px 16px;border-radius:999px;font-weight:600;cursor:pointer}
  footer{text-align:center;color:#5b6b87;font-size:13px;margin-top:36px}
</style>
</head>
<body>
<div class="wrap">
  <div class="logo">My<span>Blog</span></div>
  <p class="sub">Stories, tips and updates — tap an article to read.</p>

  <div class="chips" id="chips"></div>
  <div id="list"></div>

  <article class="reader" id="reader">
    <button class="back" onclick="closeArticle()">← All articles</button>
    <p class="cat" id="rCat" style="margin-top:16px"></p>
    <h2 id="rTitle"></h2>
    <div id="rBody"></div>
  </article>

  <footer>Made with XD AI Studio</footer>
</div>
<script>
  var articles = [
    {cat:'Tech', title:'Your first article title goes here', date:'Today',
     excerpt:'A short summary that makes readers want to tap and read more.',
     body:'Write the full article here. First paragraph: introduce the topic in simple words.\n\nSecond paragraph: share the useful details, tips or story.\n\nLast paragraph: end with a clear takeaway for the reader.'},
    {cat:'Tips', title:'Five simple tips anyone can follow', date:'Yesterday',
     excerpt:'Practical advice written in easy language for everyday readers.',
     body:'Tip one: start small and stay consistent.\n\nTip two: keep it simple — clear beats clever.\n\nTip three: review your progress every week and adjust.'},
    {cat:'News', title:'Latest update from our team', date:'This week',
     excerpt:'Share announcements, new features or community news here.',
     body:'We are excited to share this update with you.\n\nReplace this text with your real announcement, and add dates or links your readers need.'}
  ];
  var filter = 'All';
  function renderChips(){
    var cats = ['All'];
    articles.forEach(function(a){ if (cats.indexOf(a.cat) < 0) cats.push(a.cat); });
    document.getElementById('chips').innerHTML = cats.map(function(c){
      return '<span class="chip' + (c === filter ? ' active' : '') + '" onclick="setFilter(\'' + c + '\')">' + c + '</span>';
    }).join('');
  }
  function renderList(){
    var html = '';
    articles.forEach(function(a, i){
      if (filter !== 'All' && a.cat !== filter) return;
      html += '<div class="card" onclick="openArticle(' + i + ')"><p class="cat">' + a.cat + '</p>'
        + '<h2>' + a.title + '</h2><p>' + a.excerpt + '</p>'
        + '<p class="meta">' + a.date + ' · Tap to read</p></div>';
    });
    document.getElementById('list').innerHTML = html || '<p style="color:#94a3b8">No articles in this category yet.</p>';
  }
  function setFilter(c){ filter = c; renderChips(); renderList(); }
  function openArticle(i){
    var a = articles[i];
    document.getElementById('rCat').textContent = a.cat + ' · ' + a.date;
    document.getElementById('rTitle').textContent = a.title;
    document.getElementById('rBody').innerHTML =
      a.body.split('\n\n').map(function(p){ return '<p>' + p + '</p>'; }).join('');
    document.getElementById('list').style.display = 'none';
    document.getElementById('chips').style.display = 'none';
    document.getElementById('reader').style.display = 'block';
    window.scrollTo(0, 0);
  }
  function closeArticle(){
    document.getElementById('reader').style.display = 'none';
    document.getElementById('list').style.display = 'block';
    document.getElementById('chips').style.display = 'flex';
  }
  renderChips(); renderList();
</script>
</body>
</html>
""".trimIndent()

private val calculatorTemplate = """
<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>Calculator</title>
<style>
  *{margin:0;padding:0;box-sizing:border-box;font-family:system-ui,-apple-system,'Segoe UI',Roboto,sans-serif}
  body{background:#0b111e;color:#e8eef7}
  .wrap{max-width:430px;margin:0 auto;padding:24px 18px 48px}
  h1{font-size:22px;text-align:center}
  .sub{color:#94a3b8;font-size:13.5px;text-align:center;margin:5px 0 20px}
  .display{background:#111a2e;border:1px solid #1f2c4a;border-radius:20px;padding:22px 18px;text-align:right;margin-bottom:14px;min-height:96px}
  .expr{color:#94a3b8;font-size:15px;min-height:22px;word-break:break-all}
  .result{font-size:38px;font-weight:800;word-break:break-all}
  .keys{display:grid;grid-template-columns:repeat(4,1fr);gap:10px}
  button.key{border:none;border-radius:16px;padding:19px 0;font-size:19px;font-weight:700;cursor:pointer;background:#16213a;color:#e8eef7}
  button.key:active{transform:scale(.96)}
  button.op{background:#1d2c52;color:#93c5fd}
  button.eq{background:#00d084;color:#06281b}
  button.clear{background:#3b1420;color:#fda4af}
  .panel{background:#111a2e;border:1px solid #1f2c4a;border-radius:20px;padding:18px;margin-top:22px}
  .panel h2{font-size:16px;margin-bottom:12px}
  .row{display:flex;gap:10px;align-items:center}
  input,select{flex:1;background:#0b111e;border:1px solid #26355a;color:#e8eef7;border-radius:12px;padding:12px;font-size:15px;min-width:0}
  .conv-out{margin-top:12px;color:#00d084;font-weight:700;font-size:16px}
</style>
</head>
<body>
<div class="wrap">
  <h1>Calculator</h1>
  <p class="sub">Fast, offline, no ads. Edit this template to make it yours.</p>

  <div class="display">
    <div class="expr" id="expr"></div>
    <div class="result" id="result">0</div>
  </div>
  <div class="keys" id="keys"></div>

  <div class="panel">
    <h2>Unit Converter</h2>
    <div class="row">
      <input type="number" id="convInput" value="1" oninput="convert()">
      <select id="convType" onchange="convert()">
        <option value="km-mi">Kilometres → Miles</option>
        <option value="mi-km">Miles → Kilometres</option>
        <option value="kg-lb">Kilograms → Pounds</option>
        <option value="lb-kg">Pounds → Kilograms</option>
        <option value="c-f">Celsius → Fahrenheit</option>
        <option value="f-c">Fahrenheit → Celsius</option>
      </select>
    </div>
    <p class="conv-out" id="convOut"></p>
  </div>
</div>
<script>
  var expr = '';
  var keys = ['C','⌫','%','÷','7','8','9','×','4','5','6','−','1','2','3','+','±','0','.','='];
  function renderKeys(){
    document.getElementById('keys').innerHTML = keys.map(function(k){
      var cls = 'key';
      if (k === '=') cls += ' eq';
      else if (k === 'C') cls += ' clear';
      else if ('÷×−+%⌫±'.indexOf(k) >= 0) cls += ' op';
      var span = (k === '=') ? ' style="grid-column:span 1"' : '';
      return '<button class="' + cls + '"' + span + ' onclick="press(\'' + k + '\')">' + k + '</button>';
    }).join('');
  }
  function show(value){
    document.getElementById('expr').textContent = expr;
    document.getElementById('result').textContent = value;
  }
  function press(k){
    if (k === 'C'){ expr = ''; show('0'); return; }
    if (k === '⌫'){ expr = expr.slice(0, -1); show(expr || '0'); return; }
    if (k === '±'){ expr = expr.startsWith('-') ? expr.slice(1) : '-' + expr; show(expr || '0'); return; }
    if (k === '='){
      try {
        var js = expr.replace(/÷/g,'/').replace(/×/g,'*').replace(/−/g,'-').replace(/%/g,'/100');
        if (!/^[0-9+\-*/.() ]+${'$'}/.test(js)) throw new Error('bad');
        var value = Function('"use strict";return (' + js + ')')();
        value = Math.round(value * 1e10) / 1e10;
        show(String(value));
        expr = String(value);
      } catch (e) { show('Error'); expr = ''; }
      return;
    }
    expr += k;
    show(expr);
  }
  function convert(){
    var v = parseFloat(document.getElementById('convInput').value) || 0;
    var t = document.getElementById('convType').value;
    var out = '';
    if (t === 'km-mi') out = v + ' km = ' + (v * 0.621371).toFixed(3) + ' miles';
    if (t === 'mi-km') out = v + ' miles = ' + (v * 1.60934).toFixed(3) + ' km';
    if (t === 'kg-lb') out = v + ' kg = ' + (v * 2.20462).toFixed(3) + ' lb';
    if (t === 'lb-kg') out = v + ' lb = ' + (v * 0.453592).toFixed(3) + ' kg';
    if (t === 'c-f') out = v + ' °C = ' + (v * 9 / 5 + 32).toFixed(1) + ' °F';
    if (t === 'f-c') out = v + ' °F = ' + ((v - 32) * 5 / 9).toFixed(1) + ' °C';
    document.getElementById('convOut').textContent = out;
  }
  renderKeys(); convert();
</script>
</body>
</html>
""".trimIndent()
