package com.sidekick.app.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Switch
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.sidekick.app.data.SidekickPreferences
import com.sidekick.app.skills.Skill
import com.sidekick.app.ui.onboarding.PermissionStatus

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    initialApiKey: String,
    modelList: List<String>,
    isTestingModels: Boolean,
    modelTestResults: Map<String, com.sidekick.app.ai.ModelTestResult>,
    messagingTone: String,
    showHighlights: Boolean,
    highlightColorArgb: Int,
    blockedPackages: Set<String>,
    loadedSkills: List<Skill>,
    permissions: PermissionStatus,
    currentVersionText: String,
    lastCheckedText: String,
    autoCheckUpdates: Boolean,
    updateRepo: String,
    isCheckingUpdates: Boolean,
    updateStatusMessage: String?,
    onSaveApiKey: (String) -> Unit,
    onUpdateModelList: (List<String>) -> Unit,
    onResetModelsToDefault: () -> Unit,
    onTestConnection: () -> Unit,
    onSaveMessagingTone: (String) -> Unit,
    onToggleShowHighlights: (Boolean) -> Unit,
    onSelectHighlightColor: (Int) -> Unit,
    onAddBlockedPackage: (String) -> Unit,
    onRemoveBlockedPackage: (String) -> Unit,
    onResetBlockedDefaults: () -> Unit,
    onRequestBatteryExemption: () -> Unit,
    onRequestUsageAccess: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onToggleAutoCheckUpdates: (Boolean) -> Unit,
    onSaveUpdateRepo: (String) -> Unit,
    onOpenGitHubRepo: () -> Unit,
    onBack: () -> Unit
) {
    var apiKeyInput by remember(initialApiKey) { mutableStateOf(initialApiKey) }
    var showApiKey by remember { mutableStateOf(false) }
    var apiKeySavedBanner by remember { mutableStateOf(false) }

    var toneInput by remember(messagingTone) { mutableStateOf(messagingTone) }
    var repoInput by remember(updateRepo) { mutableStateOf(updateRepo) }
    var showBlockedDialog by remember { mutableStateOf(false) }

    if (showBlockedDialog) {
        BlockedAppsDialog(
            blockedPackages = blockedPackages,
            onAddPackage = onAddBlockedPackage,
            onRemovePackage = onRemoveBlockedPackage,
            onResetDefaults = onResetBlockedDefaults,
            onDismiss = { showBlockedDialog = false }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Gemini API Key card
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
                        Icon(Icons.Default.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Gemini API Key",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text(
                        text = "Stored securely on your device using Android EncryptedSharedPreferences.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = {
                            apiKeyInput = it
                            apiKeySavedBanner = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("API Key") },
                        singleLine = true,
                        visualTransformation = if (showApiKey) {
                            VisualTransformation.None
                        } else {
                            PasswordVisualTransformation()
                        },
                        trailingIcon = {
                            IconButton(onClick = { showApiKey = !showApiKey }) {
                                Icon(
                                    imageVector = if (showApiKey) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                    contentDescription = if (showApiKey) "Hide key" else "Show key"
                                )
                            }
                        }
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (apiKeySavedBanner) {
                            Text(
                                text = "Saved securely",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        } else {
                            Spacer(modifier = Modifier.width(1.dp))
                        }
                        Button(
                            onClick = {
                                onSaveApiKey(apiKeyInput)
                                apiKeySavedBanner = true
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Save key")
                        }
                    }
                }
            }

            // Model list & Tone
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Model list",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Tried in order if Gemini is busy. The last working model is tried first for 10 minutes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    modelList.forEachIndexed { index, model ->
                        val testResult = modelTestResults[model]
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            OutlinedTextField(
                                value = model,
                                onValueChange = { edited ->
                                    val updated = modelList.toMutableList()
                                    updated[index] = edited
                                    onUpdateModelList(updated)
                                },
                                modifier = Modifier.weight(1f),
                                label = { Text(if (index == 0) "Primary" else "Backup ${index}") },
                                singleLine = true
                            )

                            Column {
                                IconButton(
                                    onClick = {
                                        if (index > 0) {
                                            val updated = modelList.toMutableList()
                                            val item = updated.removeAt(index)
                                            updated.add(index - 1, item)
                                            onUpdateModelList(updated)
                                        }
                                    },
                                    enabled = index > 0,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Text("▲", style = MaterialTheme.typography.labelSmall)
                                }
                                IconButton(
                                    onClick = {
                                        if (index < modelList.lastIndex) {
                                            val updated = modelList.toMutableList()
                                            val item = updated.removeAt(index)
                                            updated.add(index + 1, item)
                                            onUpdateModelList(updated)
                                        }
                                    },
                                    enabled = index < modelList.lastIndex,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Text("▼", style = MaterialTheme.typography.labelSmall)
                                }
                            }

                            IconButton(
                                onClick = {
                                    if (modelList.size > 1) {
                                        val updated = modelList.toMutableList()
                                        updated.removeAt(index)
                                        onUpdateModelList(updated)
                                    }
                                },
                                enabled = modelList.size > 1,
                                modifier = Modifier.size(28.dp)
                            ) {
                                Text("✕", style = MaterialTheme.typography.labelMedium)
                            }
                        }

                        if (testResult != null) {
                            val badge = if (testResult.isOk) "✓" else "✗"
                            val tint = if (testResult.isOk) {
                                MaterialTheme.colorScheme.secondary
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                            Text(
                                text = "$badge ${testResult.model}: ${testResult.summary}",
                                style = MaterialTheme.typography.labelMedium,
                                color = tint
                            )
                        }
                    }

                    // Add a new model
                    var newModelInput by remember { mutableStateOf("") }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = newModelInput,
                            onValueChange = { newModelInput = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text("Add model (e.g. gemini-3.7-flash)", style = MaterialTheme.typography.bodySmall) },
                            singleLine = true
                        )
                        OutlinedButton(
                            onClick = {
                                val cleaned = newModelInput.trim().removePrefix("models/")
                                if (cleaned.isNotEmpty()) {
                                    onUpdateModelList(modelList + cleaned)
                                    newModelInput = ""
                                }
                            },
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text("Add")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = onTestConnection,
                            enabled = !isTestingModels,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (isTestingModels) "Testing..." else "Test connection")
                        }

                        androidx.compose.material3.TextButton(
                            onClick = onResetModelsToDefault
                        ) {
                            Text("Reset to default")
                        }
                    }

                    OutlinedTextField(
                        value = toneInput,
                        onValueChange = {
                            toneInput = it
                            onSaveMessagingTone(it)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Reply tone (Messaging skill)") },
                        placeholder = { Text("e.g. warm, casual, brief") },
                        singleLine = true
                    )
                }
            }

            // Highlight Overlay ("Point to it") settings
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Show highlights",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Draw pulsing rings around recommended cards or buttons (taps pass through).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = showHighlights,
                            onCheckedChange = onToggleShowHighlights
                        )
                    }

                    Text(
                        text = "Highlight ring color",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SidekickPreferences.HIGHLIGHT_COLOR_OPTIONS.forEach { (name, argb) ->
                            val selected = argb == highlightColorArgb
                            FilterChip(
                                selected = selected,
                                onClick = { onSelectHighlightColor(argb) },
                                label = { Text(name) },
                                leadingIcon = {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .background(
                                                color = Color(argb),
                                                shape = CircleShape
                                            )
                                    )
                                }
                            )
                        }
                    }
                }
            }

            // Privacy & Blocklist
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
                        Icon(Icons.Default.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Privacy & Reliability",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Text(
                        text = "Screenshots are kept in RAM only and never written to storage.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedButton(
                        onClick = { showBlockedDialog = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Don't use in these apps (${blockedPackages.size} apps)")
                    }

                    if (!permissions.hasUsageAccess) {
                        OutlinedButton(
                            onClick = onRequestUsageAccess,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Enable Usage Access (for auto-hiding & app hints)")
                        }
                    }

                    if (!permissions.hasBatteryExemption) {
                        OutlinedButton(
                            onClick = onRequestBatteryExemption,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Request Battery Optimization Exemption")
                        }
                    }
                }
            }

            // Auto-loaded Skills
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Loaded Skills (${loadedSkills.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Auto-discovered via SkillRegistry. Sidekick selects the best match automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        loadedSkills.forEach { skill ->
                            FilterChip(
                                selected = true,
                                onClick = {},
                                label = { Text(skill.displayName) }
                            )
                        }
                    }
                }
            }

            // About & Updates
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "About & Updates",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Current version",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = currentVersionText,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Last checked",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = lastCheckedText,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto-check",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = "Check on launch and once every 24 hours.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Switch(
                            checked = autoCheckUpdates,
                            onCheckedChange = onToggleAutoCheckUpdates
                        )
                    }

                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = {
                            repoInput = it
                            onSaveUpdateRepo(it)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Update repo") },
                        placeholder = { Text("owner/repo") },
                        singleLine = true
                    )

                    if (!updateStatusMessage.isNullOrBlank()) {
                        Text(
                            text = updateStatusMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onCheckForUpdates,
                            enabled = !isCheckingUpdates,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(if (isCheckingUpdates) "Checking..." else "Check for updates")
                        }

                        OutlinedButton(
                            onClick = onOpenGitHubRepo,
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Open GitHub repo")
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
