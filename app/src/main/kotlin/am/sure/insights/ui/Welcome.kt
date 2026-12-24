package am.sure.insights.ui

import am.sure.insights.R
import am.sure.insights.design.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Welcome(start: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Color(0xff0b0b0b)), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.lake), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Spacer(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(.28f), .18f to Color.Transparent, .42f to Color.Transparent,
            .66f to Color.Black.copy(.55f), 1f to Color.Black.copy(.82f)
        )))
        BoxWithConstraints(Modifier.widthIn(max = 560.dp).fillMaxSize().safeDrawingPadding()) {
            val fontScale = LocalDensity.current.fontScale
            val stage = (maxHeight - (288 + (fontScale - 1f).coerceAtLeast(0f) * 180).dp).coerceIn(146.dp, 580.dp)
            Column(Modifier.fillMaxSize()) {
                BoxWithConstraints(Modifier.weight(1f)) {
                    Column(Modifier.verticalScroll(rememberScrollState()).heightIn(min = maxHeight).fillMaxWidth(),
                        verticalArrangement = Arrangement.Bottom) {
                        Showcase(Modifier.height(stage).fillMaxWidth())
                        Column(Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Image(painterResource(R.drawable.sure_icon), "Sure",
                                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)))
                            Text(stringResource(R.string.welcome_title), Modifier.semantics { heading() }, color = Color.White,
                                style = type(34, FontWeight.SemiBold, -1.15))
                        }
                    }
                }
                Box(Modifier.padding(horizontal = 24.dp).padding(top = 10.dp, bottom = 24.dp)) {
                    Button(onClick = start, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                        shape = RoundedCornerShape(15.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color(0xff171717))) {
                        Text(stringResource(R.string.get_started))
                        Spacer(Modifier.width(10.dp))
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, null, Modifier.size(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun Showcase(modifier: Modifier) {
    val illustration = stringResource(R.string.illustration)
    val labels = listOf(stringResource(R.string.food), stringResource(R.string.shopping), stringResource(R.string.transport))
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val rise by animateFloatAsState(if (appeared) 1f else 0f, tween(550, 200), label = "Cards")
    val draw by animateFloatAsState(if (appeared) 1f else 0f, tween(800, 530), label = "Spending")
    BoxWithConstraints(modifier.clearAndSetSemantics { contentDescription = illustration }, contentAlignment = Alignment.Center) {
        val scale = minOf(maxWidth / 402.dp, maxHeight / 330.dp, 1.35f)
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density * scale, 1f)) {
            Box(Modifier.requiredSize(402.dp, 330.dp)) {
                Box(Modifier.matchParentSize().background(Brush.radialGradient(
                    listOf(Color(0x88bbfabc), Color.Transparent)
                )))
                val dark = Color(0xff171717)
                val green = Color(0xff06824b)
                Column(Modifier.offset(x = 32.dp, y = 25.dp).width(290.dp).graphicsLayer {
                    alpha = rise
                    translationY = (1 - rise) * 50.dp.toPx()
                    rotationZ = -8f
                }.clip(RoundedCornerShape(23.dp)).background(Color.White.copy(.95f)).padding(19.dp)) {
                    Text(stringResource(R.string.spending), style = type(15, FontWeight.Medium), color = dark)
                    Text("$1,284.60", style = type(30, FontWeight.SemiBold, -.9), color = dark)
                    Text(stringResource(R.string.sample_less), style = type(13, FontWeight.SemiBold), color = green)
                    Canvas(Modifier.padding(top = 9.dp).fillMaxWidth().height(111.dp)) {
                        val current = listOf(.04f, .1f, .12f, .12f, .2f, .21f, .32f, .38f, .39f, .43f, .52f, .53f, .62f)
                        val previous = listOf(.06f, .16f, .17f, .24f, .25f, .28f, .42f, .44f, .49f, .55f,
                            .63f, .67f, .72f, .74f, .79f, .82f, .92f, .96f)
                        fun point(i: Int, h: Float) = Offset(i * size.width / previous.lastIndex, (1f - h) * size.height)
                        repeat(4) { i ->
                            val y = i * size.height / 3
                            drawLine(Color(0xffe4e8e6), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                        }
                        clipRect(right = size.width * draw) {
                            listOf(previous to Color(0xffbec6c3), current to green).forEach { (points, color) ->
                                val curve = Path()
                                points.forEachIndexed { i, h ->
                                    val p = point(i, h)
                                    if (i == 0) curve.moveTo(p.x, p.y) else curve.lineTo(p.x, p.y)
                                }
                                drawPath(curve, color, style = Stroke(2.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
                            }
                            drawCircle(green, 4.dp.toPx(), point(current.lastIndex, current.last()))
                        }
                    }
                }
                Column(Modifier.offset(x = 115.dp, y = 181.dp).width(257.dp).graphicsLayer {
                    alpha = rise
                    rotationZ = 7f
                    translationY = (1 - rise) * 86.dp.toPx()
                }.clip(RoundedCornerShape(22.dp)).background(Color.White.copy(.98f)).padding(15.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    val icons = listOf(R.drawable.icon_dining, R.drawable.icon_bag, R.drawable.icon_car)
                    val colors = listOf(Color(0xffff692e), Color(0xffef388c), Color(0xff875bf7))
                    val amounts = listOf("$486", "$342", "$171")
                    labels.forEachIndexed { i, name ->
                        val entry by animateFloatAsState(if (appeared) 1f else 0f, tween(320, 910 + i * 170), label = name)
                        Row(Modifier.graphicsLayer { alpha = entry }, verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(30.dp).background(colors[i].copy(.16f), RoundedCornerShape(8.dp)),
                                contentAlignment = Alignment.Center) {
                                Icon(painterResource(icons[i]), null, Modifier.size(17.dp), tint = colors[i])
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text(name, style = type(13, FontWeight.SemiBold), color = dark)
                                    Text(amounts[i], style = type(13, FontWeight.SemiBold), color = dark)
                                }
                                Spacer(Modifier.fillMaxWidth(listOf(1f, .70f, .35f)[i] * entry)
                                    .height(4.dp).background(colors[i], RoundedCornerShape(2.dp)))
                            }
                        }
                    }
                }
            }
        }
    }
}
