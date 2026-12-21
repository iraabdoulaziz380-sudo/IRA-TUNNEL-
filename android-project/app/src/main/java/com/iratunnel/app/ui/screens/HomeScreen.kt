package com.iratunnel.app.ui.screens

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iratunnel.app.R
import com.iratunnel.app.data.model.ServerProfile
import com.iratunnel.app.data.model.TunnelState
import com.iratunnel.app.data.model.TunnelStats
import com.iratunnel.app.ui.theme.IraColors
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(
    stats: TunnelStats,
    selectedServer: ServerProfile?,
    onConnectToggle: () -> Unit,
    onOpenServers: () -> Unit
) {
    var elapsedSec by remember { mutableLongStateOf(0L) }

    LaunchedEffect(stats.state, stats.connectedSinceMillis) {
        if (stats.state == TunnelState.CONNECTED && stats.connectedSinceMillis != null) {
            while (true) {
                elapsedSec = ((System.currentTimeMillis() - stats.connectedSinceMillis) / 1000L).coerceAtLeast(0L)
                delay(1000L)
            }
        } else {
            elapsedSec = 0L
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "vpnRing")
    val sweepRotation by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweepRotation"
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // En-tête Logo IRA TUNNEL
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ira_tunnel_logo),
                    contentDescription = "Logo IRA TUNNEL",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, IraColors.CyanGlow.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                )
                Column {
                    Text(
                        text = "IRA TUNNEL",
                        color = MaterialTheme.colorScheme.onBackground,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Client VPN sing-box / libbox",
                        color = IraColors.TextSecondary,
                        fontSize = 12.sp
                    )
                }
            }

            val (stateLabel, stateColor) = when (stats.state) {
                TunnelState.CONNECTED -> "CONNECTÉ" to IraColors.SuccessGreen
                TunnelState.CONNECTING -> "CONNEXION…" to IraColors.CyanGlow
                TunnelState.DISCONNECTING -> "ARRÊT…" to IraColors.WarningAmber
                TunnelState.ERROR -> "ERREUR" to IraColors.DangerRed
                TunnelState.DISCONNECTED -> "DÉCONNECTÉ" to IraColors.TextSecondary
            }

            Text(
                text = stateLabel,
                color = stateColor,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .border(1.dp, stateColor.copy(alpha = 0.5f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Grand bouton circulaire CONNECTER / DÉCONNECTER
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(220.dp)
        ) {
            Canvas(modifier = Modifier.size(216.dp)) {
                val baseStroke = 6.dp.toPx()
                drawCircle(
                    color = IraColors.BorderDark,
                    style = Stroke(width = baseStroke)
                )
                when (stats.state) {
                    TunnelState.CONNECTING, TunnelState.DISCONNECTING -> {
                        drawArc(
                            brush = Brush.sweepGradient(
                                listOf(Color.Transparent, IraColors.ElectricBlue, IraColors.CyanGlow)
                            ),
                            startAngle = sweepRotation,
                            sweepAngle = 220f,
                            useCenter = false,
                            style = Stroke(width = 8.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    TunnelState.CONNECTED -> {
                        drawCircle(
                            brush = Brush.linearGradient(
                                listOf(IraColors.ElectricBlue, IraColors.CyanGlow)
                            ),
                            style = Stroke(width = 8.dp.toPx())
                        )
                    }
                    else -> Unit
                }
            }

            val buttonBg = when (stats.state) {
                TunnelState.CONNECTED -> Brush.verticalGradient(
                    listOf(IraColors.ElectricBlue, Color(0xFF0A3D91))
                )
                TunnelState.CONNECTING -> Brush.verticalGradient(
                    listOf(Color(0xFF0F2B57), IraColors.MidnightBlue)
                )
                else -> Brush.verticalGradient(
                    listOf(IraColors.SurfaceElevated, IraColors.MidnightBlue)
                )
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(176.dp)
                    .clip(CircleShape)
                    .background(buttonBg)
                    .border(
                        width = 1.5.dp,
                        color = if (stats.state == TunnelState.CONNECTED) IraColors.CyanGlow else IraColors.BorderDark,
                        shape = CircleShape
                    )
                    .clickable(onClick = onConnectToggle)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (stats.state == TunnelState.CONNECTED) Icons.Default.Lock else Icons.Default.PowerSettingsNew,
                        contentDescription = null,
                        tint = if (stats.state == TunnelState.CONNECTED) IraColors.CyanGlow else Color.White,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = when (stats.state) {
                            TunnelState.CONNECTED -> "DÉCONNECTER"
                            TunnelState.CONNECTING -> "ANNULER"
                            TunnelState.DISCONNECTING -> "ARRÊT…"
                            else -> "CONNECTER"
                        },
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                }
            }
        }

        // Message d'erreur réel s'il y a lieu
        if (!stats.errorMessage.isNullOrBlank()) {
            Surface(
                color = IraColors.DangerRed.copy(alpha = 0.14f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, IraColors.DangerRed.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
            ) {
                Text(
                    text = stats.errorMessage,
                    color = Color(0xFFFCA5A5),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(14.dp)
                )
            }
        }

        // Serveur actuellement sélectionné
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenServers)
        ) {
            Row(
                modifier = Modifier.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "SERVEUR SÉLECTIONNÉ",
                        color = IraColors.TextSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = selectedServer?.name ?: "Aucun serveur configuré",
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (selectedServer != null) {
                            "${selectedServer.protocol.displayName} · ${selectedServer.server}:${selectedServer.port}"
                        } else {
                            "Appuyez ici pour importer une configuration"
                        },
                        color = IraColors.CyanGlow,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "Changer",
                    color = IraColors.ElectricBlue,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Grille des métriques réelles (Débit descendant/montant, Durée, IP publique)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.ArrowDownward,
                label = "Débit descendant",
                value = formatSpeed(stats.downlinkBytesPerSec),
                accent = IraColors.CyanGlow
            )
            MetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.ArrowUpward,
                label = "Débit montant",
                value = formatSpeed(stats.uplinkBytesPerSec),
                accent = IraColors.ElectricBlue
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            MetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Schedule,
                label = "Temps de connexion",
                value = formatDuration(elapsedSec),
                accent = IraColors.TextPrimary
            )
            MetricCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Default.Public,
                label = "IP publique",
                value = if (stats.state == TunnelState.CONNECTED) {
                    stats.publicIp ?: "Vérification…"
                } else {
                    "—"
                },
                accent = IraColors.TextPrimary
            )
        }
    }
}

@Composable
private fun MetricCard(
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    accent: Color
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = label,
                    color = IraColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatSpeed(bytesPerSec: Long): String {
    return when {
        bytesPerSec < 1024 -> "$bytesPerSec o/s"
        bytesPerSec < 1024 * 1024 -> "${bytesPerSec / 1024} Ko/s"
        else -> String.format("%.2f Mo/s", bytesPerSec / (1024.0 * 1024.0))
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return String.format("%02d:%02d:%02d", h, m, s)
}
