package cloud.jplay.roam.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cloud.jplay.roam.RoamApp
import cloud.jplay.roam.ui.theme.palette
import coil.compose.AsyncImage
import kotlinx.coroutines.CancellationException

// ---------- loading data ----------

class Loaded<T>(val result: Result<T>?, val reload: () -> Unit)

/** Run `block` when `keys` change; shows null while loading. */
@Composable
fun <T> load(vararg keys: Any?, block: suspend () -> T): Loaded<T> {
    var tick by remember { mutableIntStateOf(0) }
    val state = produceState<Result<T>?>(null, *keys, tick) {
        value = null
        value = try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    return Loaded(state.value) { tick++ }
}

@Composable
fun <T> Loaded<T>.Show(content: @Composable (T) -> Unit) {
    val r = result
    when {
        r == null -> Loading()
        r.isFailure -> ErrorNotice(r.exceptionOrNull()?.message ?: "Something went wrong.", onRetry = reload)
        else -> content(r.getOrThrow())
    }
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 3.dp, modifier = Modifier.size(28.dp))
    }
}

@Composable
fun ErrorNotice(message: String, onRetry: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(12.dp))
            .background(palette.danger.copy(alpha = 0.12f)).border(1.dp, palette.danger.copy(alpha = 0.4f), RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(message, color = palette.danger)
        if (onRetry != null) OutlinedButton(onClick = onRetry) { Text("Try again") }
    }
}

@Composable
fun Empty(text: String) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { Text(text, color = palette.muted) }
}

// ---------- logo, pictures, record ----------

/** Equalizer bars + wordmark, like the JPlay logo. */
@Composable
fun Logo(prefix: String, name: String, height: Dp = 28.dp, animated: Boolean = false) {
    val accent = palette.accent
    val t = rememberInfiniteTransition(label = "bars")
    val a by t.animateFloat(1f, if (animated) 0.45f else 1f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse), label = "a")
    val b by t.animateFloat(1f, if (animated) 0.5f else 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "b")
    val c by t.animateFloat(1f, if (animated) 0.4f else 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Reverse), label = "c")
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(width = height * 0.8f, height = height)) {
            val w = size.width / 8.6f
            val gap = w * 0.55f
            fun bar(i: Int, h: Float, scale: Float) {
                val bh = size.height * h * scale
                drawRoundRect(accent, Offset(i * (w + gap), size.height - bh), androidx.compose.ui.geometry.Size(w, bh), androidx.compose.ui.geometry.CornerRadius(w / 2))
            }
            bar(0, 0.45f, a); bar(1, 0.85f, b); bar(2, 0.62f, c)
        }
        Spacer(Modifier.width(6.dp))
        Text(prefix, fontWeight = FontWeight.ExtraBold, fontSize = (height.value * 0.85f).sp, color = palette.text)
        Text(name, fontWeight = FontWeight.ExtraBold, fontSize = (height.value * 0.85f).sp, color = palette.accent)
    }
}

/** A cover picture from the music server. */
@Composable
fun Cover(thumb: String?, size: Dp, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(8.dp), px: Int = 300) {
    val api = RoamApp.graph.api
    val url = api.art(thumb, px)
    Box(modifier.size(size).clip(shape).background(palette.card).border(1.dp, palette.line, shape), contentAlignment = Alignment.Center) {
        if (url != null) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Icon(Icons.Filled.MusicNote, null, tint = palette.muted, modifier = Modifier.size(size / 2.5f))
        }
    }
}

/** The cover shape the user chose (square like CDs, rounded, or round like records). */
fun coverShape(kind: String): Shape = when (kind) {
    "record" -> CircleShape
    "rounded" -> RoundedCornerShape(18.dp)
    else -> RoundedCornerShape(8.dp)
}

/** A record: vinyl with grooves and the cover as the label; turns while playing. */
@Composable
fun Record(thumb: String?, playing: Boolean, size: Dp, modifier: Modifier = Modifier) {
    val spin = remember { Animatable(0f) }
    LaunchedEffect(playing) {
        if (playing) {
            while (true) {
                spin.animateTo(spin.value + 360f, tween(4000, easing = LinearEasing))
                if (spin.value > 100_000f) spin.snapTo(spin.value % 360f)
            }
        }
    }
    val vinyl = palette.vinyl
    val groove = palette.vinylGroove
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize().rotate(spin.value)) {
            drawCircle(vinyl)
            var r = this.size.minDimension / 2 * 0.96f
            val inner = this.size.minDimension / 2 * 0.40f
            while (r > inner) {
                drawCircle(groove, r, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2f))
                r -= this.size.minDimension * 0.012f
            }
        }
        Box(Modifier.size(size * 0.36f).rotate(spin.value).clip(CircleShape)) {
            Cover(thumb, size * 0.36f, shape = CircleShape, px = 450)
        }
        Box(Modifier.size(size * 0.035f).clip(CircleShape).background(vinyl))
    }
}

// ---------- small pieces ----------

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (action != null && onAction != null) Text(action, color = palette.accent2, modifier = Modifier.clickable { onAction() }.padding(4.dp))
    }
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    Button(
        onClick = onClick, enabled = enabled, modifier = modifier, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = palette.accentInk),
    ) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun SoftButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    OutlinedButton(onClick = onClick, enabled = enabled, modifier = modifier, shape = RoundedCornerShape(10.dp)) {
        if (icon != null) {
            Icon(icon, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun Gap(h: Dp = 8.dp) = Spacer(Modifier.height(h))

