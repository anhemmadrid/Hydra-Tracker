package com.anhemmadrid.hydratracker.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.anhemmadrid.hydratracker.GOAL_MAX
import com.anhemmadrid.hydratracker.GOAL_MIN
import com.anhemmadrid.hydratracker.Kind
import com.anhemmadrid.hydratracker.R
import com.anhemmadrid.hydratracker.cupsToMl
import com.anhemmadrid.hydratracker.formatCups
import com.anhemmadrid.hydratracker.formatInt
import com.anhemmadrid.hydratracker.parseIntIn

// docs/design/Design-System.md
object C {
    val Paper = Color(0xFFFAF8F1)
    val Surface = Color(0xFFFFFEFA)
    val Ink = Color(0xFF142E34)
    val Muted = Color(0xFF3F5A5D)
    val Line = Color(0xFF78928A)
    val SoftLine = Color(0xFFC5D3C8)
    val Mint = Color(0xFFDCECE2)
    val Water = Color(0xFF91D6B6)
    val Action = Color(0xFF075748)
    val Blue = Color(0xFFDFECF1)
    val Ochre = Color(0xFFF4E7D3)
    val Danger = Color(0xFF722D21)
    val Spark = Color(0xFF9E6534)
}

@Composable
fun HydraTheme(content: @Composable () -> Unit) {
    val base = Typography()
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = C.Action, onPrimary = Color.White, background = C.Paper, surface = C.Paper,
            onSurface = C.Ink, onBackground = C.Ink, outline = C.Line, error = C.Danger,
        ),
        typography = base.copy(
            bodyLarge = base.bodyLarge.copy(fontSize = 19.sp, lineHeight = 27.sp, color = C.Ink),
            bodyMedium = base.bodyMedium.copy(fontSize = 17.sp, lineHeight = 24.sp, color = C.Muted),
        ),
        content = content,
    )
}

val TitleStyle = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Bold, color = C.Ink, letterSpacing = (-0.5).sp)
val SectionStyle = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.Bold, color = C.Ink)
val LabelStyle = TextStyle(fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)

@DrawableRes
fun Kind.icon() = when (this) { Kind.WATER -> R.drawable.ic_water; Kind.MILK -> R.drawable.ic_milk; Kind.SUPPLEMENT -> R.drawable.ic_supplement }
fun Kind.tint() = when (this) { Kind.WATER -> C.Mint; Kind.MILK -> C.Blue; Kind.SUPPLEMENT -> C.Ochre }

/** True when the user picked a big system font: lay rows out vertically (spec "khi phóng chữ, xếp dọc"). */
@Composable
fun bigFont() = LocalDensity.current.fontScale >= 1.3f

@Composable
fun Icon(@DrawableRes id: Int, size: Int = 24) =
    Image(painterResource(id), contentDescription = null, modifier = Modifier.size(size.dp))

@Composable
fun Title(text: String, sub: String? = null) {
    Column(Modifier.padding(bottom = 18.dp)) {
        Text(text, style = TitleStyle, modifier = Modifier.semantics { heading() })
        if (sub != null) Text(sub, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
fun Section(text: String, modifier: Modifier = Modifier) =
    Text(text, style = SectionStyle, modifier = modifier.semantics { heading() })

private val ButtonShape = RoundedCornerShape(14.dp)

@Composable
fun MainButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null, enabled: Boolean = true) {
    Button(
        onClick = onClick, enabled = enabled, shape = ButtonShape,
        colors = ButtonDefaults.buttonColors(containerColor = C.Action, contentColor = Color.White),
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        if (icon != null) { Icon(icon, 24); Spacer(Modifier.width(10.dp)) }
        Text(text, style = LabelStyle)
    }
}

@Composable
fun SecondButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, @DrawableRes icon: Int? = null,
    danger: Boolean = false, enabled: Boolean = true, fill: Color = C.Surface,
) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, shape = ButtonShape,
        border = BorderStroke(1.dp, if (danger) Color(0xFF925D50) else C.Line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = fill, contentColor = if (danger) C.Danger else C.Ink),
        modifier = modifier.fillMaxWidth().heightIn(min = 56.dp),
    ) {
        if (icon != null) { Icon(icon, 24); Spacer(Modifier.width(10.dp)) }
        Text(text, style = LabelStyle)
    }
}

@Composable
fun BackLink(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp).offset(x = (-12).dp)) {
        Icon(R.drawable.ic_back, 22)
        Spacer(Modifier.width(6.dp))
        Text(text, style = LabelStyle, color = C.Action)
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, color: Color = C.Mint, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .background(color, RoundedCornerShape(18.dp))
            .border(1.dp, C.Line, RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) { content() }
}

@Composable
fun Divider() = Box(Modifier.fillMaxWidth().padding(vertical = 14.dp).heightIn(min = 1.dp).background(C.SoftLine))

/**
 * Glass with ticks; water rises with the logged ml. `celebrate` is true once when the goal is reached:
 * the glass hops and four sparks fly out. Purely decorative, hidden from screen readers.
 */
@Composable
fun Glass(fraction: Float, celebrate: Boolean, onCelebrated: () -> Unit = {}, modifier: Modifier = Modifier) {
    val level by animateFloatAsState(fraction, tween(550, easing = FastOutSlowInEasing), label = "level")
    val hop = remember { Animatable(0f) }
    val spark = remember { Animatable(1f) }
    LaunchedEffect(celebrate) {
        if (!celebrate) return@LaunchedEffect
        onCelebrated() // mark played first so leaving the screen mid-animation never replays it
        spark.snapTo(0f)
        hop.animateTo(1f, tween(320)); hop.animateTo(0f, tween(400))
        spark.animateTo(1f, tween(900))
    }
    Canvas(modifier.size(width = 96.dp, height = 104.dp).clearAndSetSemantics { }) {
        val w = 70.dp.toPx(); val h = 86.dp.toPx(); val stroke = 5.dp.toPx()
        val left = (size.width - w) / 2; val top = (size.height - h) / 2 - hop.value * 7.dp.toPx()
        val r = 9.dp.toPx(); val rb = 16.dp.toPx()
        val outline = Path().apply {
            addRoundRect(
                androidx.compose.ui.geometry.RoundRect(
                    left, top, left + w, top + h,
                    topLeftCornerRadius = CornerRadius(r), topRightCornerRadius = CornerRadius(r),
                    bottomLeftCornerRadius = CornerRadius(rb), bottomRightCornerRadius = CornerRadius(rb),
                ),
            )
        }
        drawPath(outline, C.Surface)
        clipPath(outline) {
            val waterTop = top + h * (1 - level)
            drawRect(Color(0xFF79C7BF), Offset(left, waterTop), Size(w, h * level))
            if (level > 0f) drawRect(Color(0xFF286D65), Offset(left, waterTop), Size(w, 2.dp.toPx()))
        }
        for (i in 1..3) {
            val y = top + h * i / 4f
            drawLine(C.Ink, Offset(left, y), Offset(left + 18.dp.toPx(), y), 2.dp.toPx())
        }
        drawPath(outline, C.Ink, style = Stroke(stroke))
        if (spark.value < 1f) {
            val p = spark.value
            val dirs = listOf(-44f to -20f, 44f to -24f, -46f to 12f, 46f to 10f)
            dirs.forEachIndexed { i, (dx, dy) ->
                drawCircle(
                    if (i < 2) Color(0xFF146B58) else C.Spark, 3.5.dp.toPx() * (1 - p),
                    Offset(size.width / 2 + dx.dp.toPx() * p, size.height * 0.35f + dy.dp.toPx() * p),
                )
            }
        }
    }
}

@Composable
fun FeedbackBar(message: String, canUndo: Boolean, onUndo: () -> Unit) {
    Row(
        Modifier
            .semantics { liveRegion = LiveRegionMode.Polite }
            .fillMaxWidth()
            .padding(top = 14.dp)
            .background(C.Mint, RoundedCornerShape(14.dp))
            .border(1.dp, C.Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(message, style = LabelStyle, color = C.Action, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        if (canUndo) TextButton(onClick = onUndo, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Hoàn tác", style = LabelStyle.copy(textDecoration = TextDecoration.Underline), color = C.Action)
        }
    }
}

@Composable
fun NumberField(
    label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, decimal: Boolean = false,
    error: String? = null, placeholder: String? = null, visual: VisualTransformation = VisualTransformation.None,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, visualTransformation = visual,
        label = { Text(label, fontSize = 16.sp) },
        placeholder = placeholder?.let { { Text(it) } },
        isError = error != null,
        supportingText = error?.let { { Text(it, color = C.Danger) } },
        textStyle = TextStyle(fontSize = 20.sp, color = C.Ink, fontWeight = FontWeight.SemiBold),
        keyboardOptions = KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = C.Surface, focusedContainerColor = C.Surface, unfocusedBorderColor = C.Line),
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    )
}

/** Two linked fields: "Lượng nước (ml)" ↔ "Số ly". Editing one converts the other with the given cup. */
@Composable
fun GoalEditor(goalMl: Int, cup: Int, onSave: (Int) -> Unit, enabled: Boolean = true) {
    var ml by remember(goalMl, cup) { mutableStateOf(goalMl.toString()) }
    var cups by remember(goalMl, cup) { mutableStateOf(formatCups(goalMl, cup)) }
    var cupsError by remember(goalMl, cup) { mutableStateOf<String?>(null) }
    val mlValue = parseIntIn(ml, GOAL_MIN..GOAL_MAX)
    val stack = bigFont()
    val fields = @Composable { m: Modifier ->
        NumberField("Lượng nước (ml)", ml, { t ->
            ml = t.filter(Char::isDigit).take(5)
            cupsError = null
            cups = parseIntIn(ml, GOAL_MIN..GOAL_MAX)?.let { formatCups(it, cup) } ?: ""
        }, m, error = if (ml.isNotEmpty() && mlValue == null) "Từ ${formatInt(GOAL_MIN)} đến ${formatInt(GOAL_MAX)} ml." else null)
    }
    val cupField = @Composable { m: Modifier ->
        NumberField("Số ly", cups, { t ->
            cups = t.take(10)
            val converted = cupsToMl(cups, cup)
            cupsError = if (cups.isBlank() || converted != null) null else "Nhập số ly hợp lệ, ví dụ 7,5."
            ml = converted?.toString() ?: ""
        }, m, decimal = true, error = cupsError)
    }
    if (stack) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { fields(Modifier); cupField(Modifier) }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { fields(Modifier.weight(1f)); cupField(Modifier.weight(1f)) }
    }
    Text("Quy đổi theo 1 ly = ${formatInt(cup)} ml.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
    MainButton("Lưu mục tiêu", { mlValue?.let(onSave) }, Modifier.padding(top = 12.dp), enabled = enabled && mlValue != null)
}
