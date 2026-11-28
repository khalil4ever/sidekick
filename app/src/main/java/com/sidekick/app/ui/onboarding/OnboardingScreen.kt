package com.sidekick.app.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

data class PermissionStatus(
    val hasOverlay: Boolean,
    val hasNotifications: Boolean,
    val hasScreenCapture: Boolean,
    val hasUsageAccess: Boolean,
    val hasBatteryExemption: Boolean
)

@Composable
fun OnboardingScreen(
    permissions: PermissionStatus,
    onRequestOverlay: () -> Unit,
    onRequestNotifications: () -> Unit,
    onRequestScreenCapture: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onCompleteOnboarding: () -> Unit
) {
    val scrollState = rememberScrollState()
    val coreReady = permissions.hasOverlay && permissions.hasNotifications

    Scaffold { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Text(
                text = "Welcome to Sidekick",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Sidekick floats quietly over any app and helps when you tap the bubble. Screenshots stay in memory only and are never saved to disk.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            PermissionStepCard(
                icon = Icons.Default.Layers,
                title = "1. Display over other apps",
                description = "Lets Sidekick show the small floating bubble over games, chats, and browsers.",
                granted = permissions.hasOverlay,
                actionLabel = "Allow overlay",
                onAction = onRequestOverlay
            )

            PermissionStepCard(
                icon = Icons.Default.Notifications,
                title = "2. Notifications",
                description = "Shows a quiet notification with a one-tap \"Stop Sidekick\" button while active.",
                granted = permissions.hasNotifications,
                actionLabel = "Allow notifications",
                onAction = onRequestNotifications
            )

            // Screen capture with Android 14+ Entire screen visual guide
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.ScreenShare,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "3. Screen capture (Entire screen)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        if (permissions.hasScreenCapture) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Granted",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    Text(
                        text = "Needed so Sidekick can read your screen when you tap the bubble. On Android 14+, choose \"Entire screen\" so it keeps working when you switch apps.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    EntireScreenDialogMockup()

                    if (!permissions.hasScreenCapture) {
                        Button(
                            onClick = onRequestScreenCapture,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Enable Entire Screen Capture")
                        }
                    }
                }
            }

            PermissionStepCard(
                icon = Icons.Default.BatteryChargingFull,
                title = "4. Stay running reliably (Recommended)",
                description = "Exempts Sidekick from aggressive battery killing so the bubble stays ready while you switch apps.",
                granted = permissions.hasBatteryExemption,
                actionLabel = "Allow background reliability",
                onAction = onRequestBatteryExemption
            )

            PermissionStepCard(
                icon = Icons.Default.Psychology,
                title = "5. App awareness (Optional)",
                description = "Lets Sidekick know which app is open (e.g., WhatsApp or Facebook for better hints, and auto-hiding in banking or password apps). You can skip this.",
                granted = permissions.hasUsageAccess,
                actionLabel = "Grant Usage Access",
                isOptional = true,
                onAction = onRequestUsageAccess
            )

            Spacer(modifier = Modifier.height(6.dp))

            Button(
                onClick = onCompleteOnboarding,
                enabled = coreReady,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = if (coreReady) "Continue to Sidekick" else "Grant Overlay & Notifications to Continue",
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PermissionStepCard(
    icon: ImageVector,
    title: String,
    description: String,
    granted: Boolean,
    actionLabel: String,
    isOptional: Boolean = false,
    onAction: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                if (granted) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Granted",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (!granted) {
                if (isOptional) {
                    OutlinedButton(
                        onClick = onAction,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(actionLabel)
                    }
                } else {
                    Button(
                        onClick = onAction,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(actionLabel)
                    }
                }
            }
        }
    }
}
