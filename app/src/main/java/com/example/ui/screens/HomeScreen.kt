package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.DeviceCapabilities
import com.example.ui.components.ConnectionCapabilityPill
import com.example.ui.theme.ZyzoomAmber
import com.example.ui.theme.ZyzoomAmberDeep
import com.example.ui.theme.ZyzoomBlue
import com.example.ui.theme.ZyzoomBlueDeep
import com.example.ui.theme.ZyzoomEmerald
import com.example.ui.theme.ZyzoomEmeraldDeep

/**
 * Main Zyzoom Share home screen.
 * Intentionally contains strictly THREE primary buttons: SEND, RECEIVE, HTTP HOST.
 * No ads, no settings clutter, no unnecessary panels.
 */
@Composable
fun HomeScreen(
    deviceName: String,
    capabilities: DeviceCapabilities,
    onSendClick: () -> Unit,
    onReceiveClick: () -> Unit,
    onHttpHostClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glowPrimary = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
    val glowSecondary = MaterialTheme.colorScheme.secondary.copy(alpha = 0.11f)

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowPrimary, Color.Transparent),
                        center = Offset(size.width * 0.15f, size.height * 0.08f),
                        radius = size.maxDimension * 0.55f,
                    ),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glowSecondary, Color.Transparent),
                        center = Offset(size.width * 0.9f, size.height * 0.88f),
                        radius = size.maxDimension * 0.45f,
                    ),
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        val isWide = maxWidth >= 680.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = if (isWide) 960.dp else 540.dp)
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Minimal brand header
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_zyzoom_logo_1798313306121),
                            contentDescription = "Zyzoom Share logo",
                            modifier = Modifier
                                .size(42.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.headlineSmall,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            Text(
                                text = deviceName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    ConnectionCapabilityPill(method = capabilities.recommendedMethod)
                }
            }

            // Strictly THREE primary hero action buttons
            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    PrimaryActionButton(
                        title = stringResource(R.string.home_send_title),
                        subtitle = stringResource(R.string.home_send_subtitle),
                        icon = Icons.Rounded.ArrowUpward,
                        startColor = ZyzoomBlue,
                        endColor = ZyzoomBlueDeep,
                        onClick = onSendClick,
                        testTag = "home_send_button",
                        isVerticalCard = true,
                        modifier = Modifier
                            .weight(1f)
                            .height(240.dp),
                    )
                    PrimaryActionButton(
                        title = stringResource(R.string.home_receive_title),
                        subtitle = stringResource(R.string.home_receive_subtitle),
                        icon = Icons.Rounded.ArrowDownward,
                        startColor = ZyzoomEmerald,
                        endColor = ZyzoomEmeraldDeep,
                        onClick = onReceiveClick,
                        testTag = "home_receive_button",
                        isVerticalCard = true,
                        modifier = Modifier
                            .weight(1f)
                            .height(240.dp),
                    )
                    PrimaryActionButton(
                        title = stringResource(R.string.home_http_host_title),
                        subtitle = stringResource(R.string.home_http_host_subtitle),
                        icon = Icons.Rounded.Language,
                        startColor = ZyzoomAmber,
                        endColor = ZyzoomAmberDeep,
                        onClick = onHttpHostClick,
                        testTag = "home_http_host_button",
                        isVerticalCard = true,
                        modifier = Modifier
                            .weight(1f)
                            .height(240.dp),
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(vertical = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically),
                ) {
                    PrimaryActionButton(
                        title = stringResource(R.string.home_send_title),
                        subtitle = stringResource(R.string.home_send_subtitle),
                        icon = Icons.Rounded.ArrowUpward,
                        startColor = ZyzoomBlue,
                        endColor = ZyzoomBlueDeep,
                        onClick = onSendClick,
                        testTag = "home_send_button",
                        isVerticalCard = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(142.dp),
                    )
                    PrimaryActionButton(
                        title = stringResource(R.string.home_receive_title),
                        subtitle = stringResource(R.string.home_receive_subtitle),
                        icon = Icons.Rounded.ArrowDownward,
                        startColor = ZyzoomEmerald,
                        endColor = ZyzoomEmeraldDeep,
                        onClick = onReceiveClick,
                        testTag = "home_receive_button",
                        isVerticalCard = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(142.dp),
                    )
                    PrimaryActionButton(
                        title = stringResource(R.string.home_http_host_title),
                        subtitle = stringResource(R.string.home_http_host_subtitle),
                        icon = Icons.Rounded.Language,
                        startColor = ZyzoomAmber,
                        endColor = ZyzoomAmberDeep,
                        onClick = onHttpHostClick,
                        testTag = "home_http_host_button",
                        isVerticalCard = false,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(142.dp),
                    )
                }
            }

            // Quiet footer tagline
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = stringResource(R.string.brand_tagline),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun PrimaryActionButton(
    title: String,
    subtitle: String,
    icon: ImageVector,
    startColor: Color,
    endColor: Color,
    onClick: () -> Unit,
    testTag: String,
    isVerticalCard: Boolean,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.975f else 1f,
        animationSpec = spring(stiffness = 600f),
        label = "btn_scale",
    )

    Surface(
        modifier = modifier
            .scale(scale)
            .clip(RoundedCornerShape(28.dp))
            .background(
                brush = Brush.linearGradient(listOf(startColor, endColor)),
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = Color.White.copy(alpha = 0.25f)),
                onClick = onClick,
            )
            .testTag(testTag),
        color = Color.Transparent,
        shape = RoundedCornerShape(28.dp),
        shadowElevation = 6.dp,
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.12f),
                        radius = size.height * 0.85f,
                        center = Offset(size.width * 0.92f, size.height * 0.1f),
                    )
                }
                .padding(horizontal = 24.dp, vertical = 22.dp),
        ) {
            if (isVerticalCard) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.Start,
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = title,
                            tint = Color.White,
                            modifier = Modifier.size(34.dp),
                        )
                    }
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.displaySmall.copy(
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp,
                            ),
                            color = Color.White,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.88f),
                        )
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = title,
                                tint = Color.White,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        Column {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontSize = 30.sp,
                                    letterSpacing = 0.8.sp,
                                ),
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = subtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.88f),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        }
    }
}
