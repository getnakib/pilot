package host.nakib.pilot

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Night Rack tokens, 1:1 with the approved v1.0 preview.
 *  Amber = alive/power. Ice = instrument reading. Nothing else is coloured. */
object PilotColors {
    val Bg = Color(0xFF0B0E11)
    val Surface = Color(0xFF12171C)
    val SurfaceAlt = Color(0xFF0E1216)
    val Panel3 = Color(0xFF161D24)
    val Raised = Color(0xFF1D242C)
    // Dock sits one clear step above Bg/Surface so the floating bar
    // reads against content at a glance (v1.0.1 device feedback).
    val Dock = Color(0xFF202932)
    val DockBorder = Color(0xFF46545F)
    val DockActive = Color(0xFF303C47)
    val Border = Color(0xFF232B33)
    val Border2 = Color(0xFF2C3640)
    val Text = Color(0xFFE8EDF1)
    val Muted = Color(0xFF8B97A3)
    val Dim = Color(0xFF5D6873)
    val Amber = Color(0xFFFFB224)
    val AmberInk = Color(0xFF1A1200)
    val AmberLine = Color(0xFF4A3A14)
    val Ice = Color(0xFF7CC7FF)
    val Green = Color(0xFF3DDC84)
    val Red = Color(0xFFFF5C5C)
    val DangerLine = Color(0xFF47262A)
    val DangerBg = Color(0xFF1C1214)
    val Track = Color(0xFF20272F)
    val BarFill = Color(0xFFAEB9C4)
    val TermBg = Color(0xFF080A0C)
    val RackFace = Color(0xFF1A222B)
    val RackTop = Color(0xFF1B232C)
    val RackSide = Color(0xFF10151A)
    val RackVent = Color(0xFF39434E)
    val CabTop = Color(0xFF141A20)
    // Legacy names kept so untouched logic files still compile; mapped to Night Rack.
    val Teal = Amber
    val TealDim = Raised
}

/** Bundled fonts so the app never inherits a decorative system/theme font. */
val PilotSans = FontFamily(
    Font(R.font.pilot_sans_regular, FontWeight.Normal),
    Font(R.font.pilot_sans_medium, FontWeight.Medium),
    Font(R.font.pilot_sans_semibold, FontWeight.SemiBold),
    Font(R.font.pilot_sans_bold, FontWeight.Bold),
)

val PilotMono = FontFamily(
    Font(R.font.pilot_mono_regular, FontWeight.Normal),
    Font(R.font.pilot_mono_medium, FontWeight.Medium),
    Font(R.font.pilot_mono_medium, FontWeight.SemiBold),
    Font(R.font.pilot_mono_medium, FontWeight.Bold),
)

private val PilotTypography = Typography().let { base ->
    Typography(
        displayLarge = base.displayLarge.copy(fontFamily = PilotSans),
        displayMedium = base.displayMedium.copy(fontFamily = PilotSans),
        displaySmall = base.displaySmall.copy(fontFamily = PilotSans),
        headlineLarge = base.headlineLarge.copy(fontFamily = PilotSans),
        headlineMedium = base.headlineMedium.copy(fontFamily = PilotSans),
        headlineSmall = base.headlineSmall.copy(fontFamily = PilotSans),
        titleLarge = base.titleLarge.copy(fontFamily = PilotSans),
        titleMedium = base.titleMedium.copy(fontFamily = PilotSans),
        titleSmall = base.titleSmall.copy(fontFamily = PilotSans),
        bodyLarge = base.bodyLarge.copy(fontFamily = PilotSans),
        bodyMedium = base.bodyMedium.copy(fontFamily = PilotSans),
        bodySmall = base.bodySmall.copy(fontFamily = PilotSans),
        labelLarge = base.labelLarge.copy(fontFamily = PilotSans),
        labelMedium = base.labelMedium.copy(fontFamily = PilotSans),
        labelSmall = base.labelSmall.copy(fontFamily = PilotSans),
    )
}

@Composable
fun PilotTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = PilotColors.Amber,
            onPrimary = PilotColors.AmberInk,
            background = PilotColors.Bg,
            surface = PilotColors.Surface,
            onBackground = PilotColors.Text,
            onSurface = PilotColors.Text,
            error = PilotColors.Red,
        ),
        typography = PilotTypography,
        content = content,
    )
}

val PanelShape = RoundedCornerShape(10.dp)
val ControlShape = RoundedCornerShape(6.dp)

fun Modifier.panel(): Modifier = this
    .clip(PanelShape)
    .background(PilotColors.Surface)
    .border(1.dp, PilotColors.Border, PanelShape)

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().panel().padding(16.dp),
    ) { content() }
}

@Composable
fun Eyebrow(text: String, modifier: Modifier = Modifier) {
    Text(
        text, color = PilotColors.Dim, fontSize = 12.sp,
        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        overflow = TextOverflow.Ellipsis, modifier = modifier,
    )
}

@Composable
fun SectionTitle(text: String) = Eyebrow(text)

@Composable
fun InfoChip(text: String, amber: Boolean = false) {
    Box(
        Modifier
            .clip(ControlShape)
            .border(1.dp, if (amber) PilotColors.AmberLine else PilotColors.Border2, ControlShape)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text, color = if (amber) PilotColors.Amber else PilotColors.Muted,
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, softWrap = false,
        )
    }
}

/** Status = dot + plain text. No pill, no glow. */
@Composable
fun StatusPill(text: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(8.dp))
        Text(
            text, color = PilotColors.Text, fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
        )
    }
}

@Composable
fun StatusDot(on: Boolean) {
    Box(
        Modifier.size(8.dp).clip(CircleShape)
            .background(if (on) PilotColors.Green else PilotColors.Dim)
    )
}

/** Quiet bar. Neutral fill; amber only when a consumable nears its limit. */
@Composable
fun QuietBar(fraction: Float?, modifier: Modifier = Modifier) {
    val frac = fraction?.coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50))
            .background(PilotColors.Track)
    ) {
        if (frac != null && frac > 0f) {
            Box(
                Modifier.fillMaxWidth(frac).height(5.dp)
                    .clip(RoundedCornerShape(50))
                    .background(
                        when {
                            frac >= 0.9f -> PilotColors.Red
                            frac >= 0.75f -> PilotColors.Amber
                            else -> PilotColors.BarFill
                        }
                    )
            )
        }
    }
}

/** Metric tile: label + chip, big mono value, sparkline or bar. */
@Composable
fun MetricTile(
    label: String,
    chip: String,
    value: String,
    unit: String,
    fraction: Float?,
    spark: List<Float>? = null,
    dimmed: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.panel().padding(12.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Eyebrow(label)
            InfoChip(chip)
        }
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.Bottom,
            modifier = Modifier.alpha(if (dimmed) 0.4f else 1f),
        ) {
            Text(
                value, color = PilotColors.Text, fontSize = 27.sp,
                fontWeight = FontWeight.Bold, fontFamily = PilotMono,
                maxLines = 1, softWrap = false,
            )
            if (unit.isNotBlank()) {
                Text(
                    unit, color = PilotColors.Muted, fontSize = 12.sp,
                    fontWeight = FontWeight.Medium, fontFamily = PilotMono,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }
        if (spark != null) {
            Spacer(Modifier.height(8.dp))
            Canvas(
                Modifier.fillMaxWidth().height(30.dp)
                    .alpha(if (dimmed) 0.4f else 1f)
            ) {
                if (spark.size >= 2) {
                    val path = Path()
                    spark.forEachIndexed { i, v ->
                        val x = size.width * i / (spark.size - 1)
                        val y = size.height - (v.coerceIn(0f, 100f) / 100f) * size.height * 0.9f -
                            size.height * 0.05f
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(
                        path, PilotColors.Ice,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
            QuietBar(fraction)
        }
    }
}

/** Usage row: name, bar, mono value. fraction=null renders value only. */
@Composable
fun UsageBar(label: String, value: String, fraction: Float?) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = PilotColors.Text, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.width(12.dp))
        if (fraction != null) {
            QuietBar(fraction, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
        } else {
            Spacer(Modifier.weight(1f))
        }
        Text(
            value, color = PilotColors.Text, fontSize = 13.sp,
            fontFamily = PilotMono, maxLines = 1, softWrap = false,
        )
    }
}

@Composable
fun RowDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(PilotColors.Border))
}

@Composable
fun ValueRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label, color = PilotColors.Muted, fontSize = 14.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value, color = PilotColors.Text, fontSize = 13.sp,
            fontFamily = PilotMono, maxLines = 1, softWrap = false,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, value: String = "", onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label, color = PilotColors.Text, fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (value.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    value, color = PilotColors.Muted, fontSize = 11.5.sp,
                    fontFamily = PilotMono, maxLines = 1, softWrap = false,
                )
            }
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = PilotColors.AmberInk,
                checkedTrackColor = PilotColors.Amber,
                checkedBorderColor = PilotColors.Amber,
                uncheckedThumbColor = PilotColors.Muted,
                uncheckedTrackColor = PilotColors.Border,
                uncheckedBorderColor = PilotColors.Border2,
            ),
        )
    }
}

/** Toggle that exists but the plan locks: visible, honest, not fake. */
@Composable
fun LockedToggleRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                label, color = PilotColors.Text, fontSize = 14.5.sp,
                fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                value, color = PilotColors.Muted, fontSize = 11.5.sp,
                fontFamily = PilotMono, maxLines = 1, softWrap = false,
            )
        }
        Switch(
            checked = true, onCheckedChange = null, enabled = false,
            colors = SwitchDefaults.colors(
                disabledCheckedThumbColor = PilotColors.Muted,
                disabledCheckedTrackColor = PilotColors.Border2,
                disabledCheckedBorderColor = PilotColors.Border2,
            ),
        )
    }
}

@Composable
fun ActionButton(
    text: String,
    icon: ImageVector?,
    filled: Boolean = false,
    enabled: Boolean = true,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = when {
        filled && danger -> PilotColors.Red
        filled -> PilotColors.Amber
        danger -> PilotColors.DangerBg
        else -> PilotColors.Panel3
    }
    val fg = when {
        filled && danger -> Color.White
        filled -> PilotColors.AmberInk
        danger -> PilotColors.Red
        else -> PilotColors.Text
    }
    val line = when {
        filled && danger -> PilotColors.Red
        filled -> PilotColors.Amber
        danger -> PilotColors.DangerLine
        else -> PilotColors.Border2
    }
    Row(
        modifier = modifier
            .height(46.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(ControlShape)
            .background(bg)
            .border(1.dp, line, ControlShape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = text, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun SmallButton(
    text: String,
    icon: ImageVector?,
    filled: Boolean = false,
    enabled: Boolean = true,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = when {
        filled -> PilotColors.Amber
        danger -> PilotColors.DangerBg
        else -> PilotColors.Panel3
    }
    val fg = when {
        filled -> PilotColors.AmberInk
        danger -> PilotColors.Red
        else -> PilotColors.Text
    }
    val line = when {
        filled -> PilotColors.Amber
        danger -> PilotColors.DangerLine
        else -> PilotColors.Border2
    }
    Row(
        modifier = modifier
            .height(38.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(ControlShape)
            .background(bg)
            .border(1.dp, line, ControlShape)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = text, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(
            text, color = fg, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun IconBtn(
    icon: ImageVector,
    label: String,
    danger: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(40.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(ControlShape)
            .background(PilotColors.Panel3)
            .border(1.dp, if (danger) PilotColors.DangerLine else PilotColors.Border2, ControlShape)
            .clickable(enabled = enabled) { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, contentDescription = label,
            tint = if (danger) PilotColors.Red else PilotColors.Muted,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** Segmented / filter chip: selected = amber filled. */
@Composable
fun Chip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .height(40.dp)
            .clip(ControlShape)
            .background(if (selected) PilotColors.Amber else PilotColors.Panel3)
            .border(
                1.dp,
                if (selected) PilotColors.Amber else PilotColors.Border2,
                ControlShape,
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) PilotColors.AmberInk else PilotColors.Muted,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Giant mono countdown, amber colons. Paused = muted. */
@Composable
fun CountdownText(text: String, paused: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        text.forEach { ch ->
            Text(
                ch.toString(),
                color = when {
                    ch == ':' && paused -> PilotColors.Dim
                    ch == ':' -> PilotColors.Amber
                    paused -> PilotColors.Muted
                    else -> PilotColors.Text
                },
                fontSize = 62.sp, fontWeight = FontWeight.Bold,
                fontFamily = PilotMono, maxLines = 1, softWrap = false,
            )
        }
    }
}

data class RackUnit(val name: String, val value: String)

/**
 * Touchable server rack, drawn 1:1 from the preview geometry
 * (viewBox 55 2 270 188). Tap a unit: it slides out on a spring,
 * readout under the rack names it. LEDs amber when running, off paused.
 */
@Composable
fun RackFigure(
    units: List<RackUnit>,
    selected: Int,
    running: Boolean,
    onSelect: (Int) -> Unit,
) {
    Column {
        Box(Modifier.fillMaxWidth().height(168.dp)) {
            // One animated slide offset per unit.
            val slides = units.indices.map { i ->
                val target = if (i == selected) 1f else 0f
                val animated by animateFloatAsState(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 0.62f, stiffness = 260f),
                    label = "rack$i",
                )
                animated
            }
            Canvas(
                Modifier.fillMaxWidth().height(168.dp)
                    .pointerInput(units.size) {
                        detectTapGestures { tap ->
                            val scaleX = size.width / 270f
                            val scaleY = size.height / 188f
                            val x = tap.x / scaleX + 55f
                            val y = tap.y / scaleY + 2f
                            var best = -1
                            var bestDist = Float.MAX_VALUE
                            units.indices.forEach { i ->
                                val uy = 45f + i * 27f
                                val cx = 182f
                                val cy = uy + 11f
                                val d = (x - cx) * (x - cx) + (y - cy) * (y - cy)
                                if (d < bestDist) { bestDist = d; best = i }
                            }
                            if (best >= 0) onSelect(best)
                        }
                    }
            ) {
                val sx = size.width / 270f
                val sy = size.height / 188f
                fun px(x: Float) = (x - 55f) * sx
                fun py(y: Float) = (y - 2f) * sy
                fun poly(points: List<Pair<Float, Float>>, fill: Color, stroke: Color) {
                    val path = Path()
                    points.forEachIndexed { i, (x, y) ->
                        if (i == 0) path.moveTo(px(x), py(y)) else path.lineTo(px(x), py(y))
                    }
                    path.close()
                    drawPath(path, fill)
                    drawPath(path, stroke, style = Stroke(width = 1.dp.toPx()))
                }
                // Cabinet
                poly(
                    listOf(96f to 38f, 138f to 14f, 308f to 14f, 266f to 38f),
                    PilotColors.CabTop, PilotColors.Border2,
                )
                poly(
                    listOf(266f to 38f, 308f to 14f, 308f to 158f, 266f to 182f),
                    PilotColors.SurfaceAlt, PilotColors.Border2,
                )
                drawRect(
                    PilotColors.Bg,
                    topLeft = Offset(px(96f), py(38f)),
                    size = androidx.compose.ui.geometry.Size(170f * sx, 144f * sy),
                )
                drawRect(
                    PilotColors.Border2,
                    topLeft = Offset(px(96f), py(38f)),
                    size = androidx.compose.ui.geometry.Size(170f * sx, 144f * sy),
                    style = Stroke(width = 1.dp.toPx()),
                )
                // Units: unselected first, selected last (on top).
                val order = units.indices.sortedBy { if (it == selected) 1 else 0 }
                order.forEach { i ->
                    val slide = slides[i]
                    val dx = -20f * slide
                    val dy = 12f * slide
                    val y = 45f + i * 27f + dy
                    val x0 = 104f + dx
                    poly(
                        listOf(x0 to y, x0 + 24f to y - 13f, x0 + 180f to y - 13f, x0 + 156f to y),
                        PilotColors.RackTop, PilotColors.Border2,
                    )
                    poly(
                        listOf(x0 + 156f to y, x0 + 180f to y - 13f, x0 + 180f to y + 9f, x0 + 156f to y + 22f),
                        PilotColors.RackSide, PilotColors.Border2,
                    )
                    drawRect(
                        PilotColors.RackFace,
                        topLeft = Offset(px(x0), py(y)),
                        size = androidx.compose.ui.geometry.Size(156f * sx, 22f * sy),
                    )
                    drawRect(
                        if (i == selected) PilotColors.Amber else PilotColors.Border2,
                        topLeft = Offset(px(x0), py(y)),
                        size = androidx.compose.ui.geometry.Size(156f * sx, 22f * sy),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                    val led = if (running) PilotColors.Amber else PilotColors.RackVent
                    drawCircle(led, 3f * sx, Offset(px(x0 + 14f), py(y + 11f)))
                    drawCircle(led.copy(alpha = 0.55f), 3f * sx, Offset(px(x0 + 25f), py(y + 11f)))
                    drawLine(
                        PilotColors.RackVent,
                        Offset(px(x0 + 42f), py(y + 7f)), Offset(px(x0 + 92f), py(y + 7f)),
                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                    )
                    drawLine(
                        PilotColors.RackVent,
                        Offset(px(x0 + 42f), py(y + 15f)), Offset(px(x0 + 92f), py(y + 15f)),
                        strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round,
                    )
                    drawRect(
                        PilotColors.RackVent,
                        topLeft = Offset(px(x0 + 128f), py(y + 6f)),
                        size = androidx.compose.ui.geometry.Size(18f * sx, 10f * sy),
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
                drawLine(
                    PilotColors.Border2,
                    Offset(px(96f), py(182f)), Offset(px(266f), py(182f)),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Text(
                units.getOrNull(selected)?.name ?: "",
                color = PilotColors.Amber, fontSize = 14.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                units.getOrNull(selected)?.value ?: "",
                color = PilotColors.Muted, fontSize = 12.5.sp,
                fontFamily = PilotMono, maxLines = 1, softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
