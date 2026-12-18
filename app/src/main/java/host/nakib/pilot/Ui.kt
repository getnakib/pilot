package host.nakib.pilot

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Typography
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Icon

object PilotColors {
    val Bg = Color(0xFF0B1114)
    val Surface = Color(0xFF131C21)
    val SurfaceAlt = Color(0xFF18242B)
    val Border = Color(0xFF22313A)
    val Text = Color(0xFFE8F0F2)
    val Muted = Color(0xFF8FA3AD)
    val Teal = Color(0xFF2DD4BF)
    val TealDim = Color(0xFF134E4A)
    val Amber = Color(0xFFF59E0B)
    val Red = Color(0xFFEF4444)
    val Green = Color(0xFF34D399)
    val Track = Color(0xFF1E2E37)
}

/** Bundled fonts (Noto Sans / Noto Sans Mono, OFL) so the app never
 *  inherits a decorative system/theme font. */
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
            primary = PilotColors.Teal,
            background = PilotColors.Bg,
            surface = PilotColors.Surface,
            onBackground = PilotColors.Text,
            onSurface = PilotColors.Text,
        ),
        typography = PilotTypography,
        content = content,
    )
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(PilotColors.Surface)
            .padding(16.dp),
    ) { content() }
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = PilotColors.Text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
}

@Composable
fun StatusPill(text: String, color: Color) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.15f))
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
    }
}

/** Round gauge tile: ring = share of limit, value centred, label under. */
@Composable
fun GaugeTile(
    label: String,
    value: String,
    fraction: Float?,
    modifier: Modifier = Modifier,
) {
    val frac = fraction?.coerceIn(0f, 1f)
    val ringColor = when {
        frac == null -> PilotColors.Track
        frac >= 0.9f -> PilotColors.Red
        frac >= 0.75f -> PilotColors.Amber
        else -> PilotColors.Teal
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(PilotColors.Surface)
            .padding(vertical = 12.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(80.dp)) {
            Canvas(Modifier.size(80.dp)) {
                val stroke = 9.dp.toPx()
                drawArc(
                    color = PilotColors.Track,
                    startAngle = -90f, sweepAngle = 360f, useCenter = false,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
                if (frac != null && frac > 0f) {
                    drawArc(
                        color = ringColor,
                        startAngle = -90f, sweepAngle = 360f * frac, useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = Size(size.width - stroke, size.height - stroke),
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                value, color = PilotColors.Text, fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(label, color = PilotColors.Muted, fontSize = 13.sp, maxLines = 1, softWrap = false)
    }
}

/** Big runtime ring for the hero. */
@Composable
fun RuntimeRing(remainingText: String, caption: String, fraction: Float?, color: Color) {
    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(140.dp)) {
        Canvas(Modifier.size(140.dp)) {
            val stroke = 11.dp.toPx()
            drawArc(
                color = PilotColors.Track,
                startAngle = -90f, sweepAngle = 360f, useCenter = false,
                topLeft = Offset(stroke / 2, stroke / 2),
                size = Size(size.width - stroke, size.height - stroke),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            val frac = fraction?.coerceIn(0f, 1f)
            if (frac != null && frac > 0f) {
                drawArc(
                    color = color,
                    startAngle = -90f, sweepAngle = 360f * frac, useCenter = false,
                    topLeft = Offset(stroke / 2, stroke / 2),
                    size = Size(size.width - stroke, size.height - stroke),
                    style = Stroke(width = stroke, cap = StrokeCap.Round),
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                remainingText, color = PilotColors.Text, fontSize = 26.sp,
                fontWeight = FontWeight.Bold, fontFamily = PilotMono, maxLines = 1,
            )
            Text(caption, color = PilotColors.Muted, fontSize = 12.sp, maxLines = 1)
        }
    }
}

@Composable
fun UsageBar(label: String, value: String, fraction: Float?) {
    val frac = fraction?.coerceIn(0f, 1f)
    val barColor = when {
        frac == null -> PilotColors.Track
        frac >= 0.9f -> PilotColors.Red
        frac >= 0.75f -> PilotColors.Amber
        else -> PilotColors.Teal
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = PilotColors.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            Text(
                value, color = PilotColors.Text, fontSize = 14.sp,
                fontWeight = FontWeight.Medium, fontFamily = PilotMono,
                maxLines = 1, softWrap = false,
            )
        }
        Spacer(Modifier.height(6.dp))
        Box(
            Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(50))
                .background(PilotColors.Track)
        ) {
            if (frac != null && frac > 0f) {
                Box(
                    Modifier.fillMaxWidth(frac).height(6.dp)
                        .clip(RoundedCornerShape(50)).background(barColor)
                )
            }
        }
    }
}

@Composable
fun ValueRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, color = PilotColors.Muted, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            value, color = PilotColors.Text, fontSize = 14.sp,
            fontWeight = FontWeight.Medium, fontFamily = PilotMono,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = PilotColors.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF06231F),
                checkedTrackColor = PilotColors.Teal,
                uncheckedThumbColor = PilotColors.Muted,
                uncheckedTrackColor = PilotColors.Track,
                uncheckedBorderColor = PilotColors.Border,
            ),
        )
    }
}

@Composable
fun ActionButton(
    text: String,
    icon: ImageVector?,
    filled: Boolean,
    enabled: Boolean = true,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> PilotColors.Track
        filled && danger -> PilotColors.Red
        filled -> PilotColors.Teal
        else -> PilotColors.SurfaceAlt
    }
    val fg = when {
        !enabled -> PilotColors.Muted
        filled && !danger -> Color(0xFF06231F)
        filled -> Color.White
        danger -> PilotColors.Red
        else -> PilotColors.Text
    }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = text, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Chip(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) PilotColors.TealDim else PilotColors.SurfaceAlt)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) PilotColors.Teal else PilotColors.Muted,
            fontSize = 13.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}
