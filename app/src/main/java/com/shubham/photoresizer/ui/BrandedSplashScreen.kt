package com.shubham.photoresizer.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shubham.photoresizer.R
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val DeepBackdropTop = Color(0xFF062E3C)
private val DeepBackdropMid = Color(0xFF0A4E63)
private val DeepBackdropBot = Color(0xFF0E6078)
private val EmblemTop = Color(0xFF17809E)
private val EmblemMid = Color(0xFF0E6078)
private val EmblemBot = Color(0xFF07394A)
private val VerifiedEmerald = Color(0xFF159E63)
private val MintAccent = Color(0xFF5FE0A8)
private val IceTint = Color(0xFFD9F1F8)

/**
 * Branded launch overlay shown briefly on cold start while preferences load.
 * Pairs seamlessly with the Android 12+ native SplashScreen and API 24–30 starting theme.
 */
@Composable
fun BrandedSplashScreen(
    isAppReady: Boolean,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val logoScale = remember { Animatable(0.82f) }
    val logoAlpha = remember { Animatable(0f) }
    val ringProgress = remember { Animatable(0f) }
    val textOffsetY = remember { Animatable(24f) }
    val textAlpha = remember { Animatable(0f) }
    val sheenProgress = remember { Animatable(0f) }
    val badgeAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch {
            logoAlpha.animateTo(1f, tween(durationMillis = 320, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }
        launch {
            delay(140)
            ringProgress.animateTo(1f, tween(durationMillis = 780, easing = FastOutSlowInEasing))
        }
        launch {
            delay(160)
            textAlpha.animateTo(1f, tween(durationMillis = 380, easing = FastOutSlowInEasing))
        }
        launch {
            delay(160)
            textOffsetY.animateTo(0f, tween(durationMillis = 420, easing = FastOutSlowInEasing))
        }
        launch {
            delay(280)
            badgeAlpha.animateTo(1f, tween(durationMillis = 360, easing = FastOutSlowInEasing))
        }
        launch {
            delay(200)
            sheenProgress.animateTo(1f, tween(durationMillis = 820, easing = LinearEasing))
        }
    }

    LaunchedEffect(isAppReady) {
        if (isAppReady) {
            delay(1_150)
            onFinished()
        }
    }

    val appName = stringResource(R.string.app_name)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                brush = Brush.linearGradient(
                    colors = listOf(DeepBackdropTop, DeepBackdropMid, DeepBackdropBot),
                    start = Offset(0f, 0f),
                    end = Offset(1080f, 2200f),
                ),
            )
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Subtle ambient radial glows & technical viewfinder corner guides.
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x3664CBE8),
                        Color(0x100E6078),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.43f),
                    radius = size.minDimension * 0.62f,
                ),
                center = Offset(size.width * 0.5f, size.height * 0.43f),
                radius = size.minDimension * 0.62f,
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color(0x2834D399),
                        Color.Transparent,
                    ),
                    center = Offset(size.width * 0.68f, size.height * 0.51f),
                    radius = size.minDimension * 0.36f,
                ),
                center = Offset(size.width * 0.68f, size.height * 0.51f),
                radius = size.minDimension * 0.36f,
            )

            // Subtle corner framing brackets echoing the app's precision viewfinder mark.
            val inset = 28.dp.toPx()
            val arm = 22.dp.toPx()
            val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
            val bracketColor = Color(0x1FFFFFFF)

            // Top-left
            drawLine(bracketColor, Offset(inset, inset + arm), Offset(inset, inset), stroke.width, StrokeCap.Round)
            drawLine(bracketColor, Offset(inset, inset), Offset(inset + arm, inset), stroke.width, StrokeCap.Round)
            // Top-right
            drawLine(bracketColor, Offset(size.width - inset - arm, inset), Offset(size.width - inset, inset), stroke.width, StrokeCap.Round)
            drawLine(bracketColor, Offset(size.width - inset, inset), Offset(size.width - inset, inset + arm), stroke.width, StrokeCap.Round)
            // Bottom-left
            drawLine(bracketColor, Offset(inset, size.height - inset - arm), Offset(inset, size.height - inset), stroke.width, StrokeCap.Round)
            drawLine(bracketColor, Offset(inset, size.height - inset), Offset(inset + arm, size.height - inset), stroke.width, StrokeCap.Round)
            // Bottom-right
            drawLine(bracketColor, Offset(size.width - inset - arm, size.height - inset), Offset(size.width - inset, size.height - inset), stroke.width, StrokeCap.Round)
            drawLine(bracketColor, Offset(size.width - inset, size.height - inset - arm), Offset(size.width - inset, size.height - inset), stroke.width, StrokeCap.Round)
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(horizontal = 32.dp)
                .padding(bottom = 28.dp),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(164.dp),
            ) {
                // Expanding verified emerald-cyan halo ring.
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val progress = ringProgress.value
                    if (progress > 0f && progress < 1f) {
                        val ringRadius = size.minDimension * (0.34f + 0.16f * progress)
                        val alpha = (1f - progress) * 0.55f
                        drawCircle(
                            color = MintAccent.copy(alpha = alpha),
                            radius = ringRadius,
                            style = Stroke(width = 2.dp.toPx()),
                        )
                    }
                }

                // Squircle emblem badge matching the launcher icon.
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(108.dp)
                        .graphicsLayer {
                            scaleX = logoScale.value
                            scaleY = logoScale.value
                            alpha = logoAlpha.value
                        }
                        .shadow(
                            elevation = 20.dp,
                            shape = RoundedCornerShape(28.dp),
                            ambientColor = Color(0x6600151D),
                            spotColor = Color(0x8800151D),
                        )
                        .clip(RoundedCornerShape(28.dp))
                        .background(
                            brush = Brush.linearGradient(
                                colors = listOf(EmblemTop, EmblemMid, EmblemBot),
                            ),
                        )
                        .border(
                            width = 1.25.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0x66B7ECFA),
                                    Color(0x1FFFFFFF),
                                    Color(0x4434D399),
                                ),
                            ),
                            shape = RoundedCornerShape(28.dp),
                        )
                        .semantics { contentDescription = appName },
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_splash_logo),
                        contentDescription = null,
                        modifier = Modifier.size(96.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = appName,
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.2).sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = textAlpha.value
                    translationY = textOffsetY.value
                },
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = stringResource(R.string.splash_tagline),
                color = IceTint.copy(alpha = 0.86f),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.25.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer {
                    alpha = textAlpha.value
                    translationY = textOffsetY.value * 0.7f
                },
            )

            Spacer(modifier = Modifier.height(26.dp))

            // Sleek horizontal sheen indicator bar.
            Canvas(
                modifier = Modifier
                    .width(116.dp)
                    .height(4.dp)
                    .alpha(textAlpha.value),
            ) {
                val trackRadius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(
                    color = Color(0x2EFFFFFF),
                    cornerRadius = trackRadius,
                )
                val fillWidth = size.width * sheenProgress.value.coerceIn(0f, 1f)
                if (fillWidth > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF4CC6E6), MintAccent),
                        ),
                        size = Size(fillWidth, size.height),
                        cornerRadius = trackRadius,
                    )
                }
            }
        }

        // Bottom offline trust capsule.
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 28.dp, start = 24.dp, end = 24.dp)
                .alpha(badgeAlpha.value)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0x26041F28))
                .border(1.dp, Color(0x455FE0A8), RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 9.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(VerifiedEmerald)
                    .border(1.dp, MintAccent, CircleShape),
            )
            Text(
                text = stringResource(R.string.splash_offline_badge),
                color = Color(0xFFE6FAF1),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.2.sp,
            )
        }
    }
}
