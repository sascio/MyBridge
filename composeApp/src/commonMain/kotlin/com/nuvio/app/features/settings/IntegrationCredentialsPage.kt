package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.credentials.CredentialKey
import com.nuvio.app.core.credentials.CredentialSource
import com.nuvio.app.core.credentials.IntegrationId
import com.nuvio.app.core.credentials.IntegrationState
import com.nuvio.app.core.credentials.IntegrationStatus
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.nuvio

/**
 * Settings → Credentials.
 *
 * One card per integration showing, separately:
 *  - which developer credentials this build/device holds and where each came from,
 *  - whether a user account is signed in,
 *  - the result of an explicit connection test.
 *
 * Editing writes through [IntegrationCredentialsRepository] only. Secret fields
 * use the shared masked text field, so a pasted secret is never rendered in
 * clear unless the user asks for it.
 */
internal fun LazyListScope.integrationCredentialsContent(isTablet: Boolean) {
    item {
        Column(verticalArrangement = Arrangement.spacedBy(if (isTablet) 16.dp else 12.dp)) {
            IntegrationCredentialsIntro()
            val uiState by IntegrationCredentialsRepository.state.collectAsStateWithLifecycle()
            val statuses = uiState.statuses
            if (statuses.isEmpty()) {
                // First composition: compute the snapshot synchronously so the page
                // never shows an empty list for a frame.
                IntegrationCredentialsRepository.ensureLoaded()
            }
            IntegrationId.entries.forEach { integration ->
                IntegrationCredentialCard(
                    integration = integration,
                    status = statuses[integration],
                    isTablet = isTablet,
                )
            }
        }
    }
}

@Composable
private fun IntegrationCredentialsIntro() {
    NuvioSurfaceCard {
        Text(
            text = "Integration credentials",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "These are the app-side credentials each integration needs before you can " +
                "sign in. Values from this build are shown as \"From build\"; a value you save " +
                "here replaces it on this device. Saving a client ID does not sign you in — " +
                "connect the account in Settings → Tracking.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun IntegrationCredentialCard(
    integration: IntegrationId,
    status: IntegrationStatus?,
    isTablet: Boolean,
) {
    val uriHandler = LocalUriHandler.current
    var busy by remember(integration) { mutableStateOf(false) }
    val state = status?.state

    NuvioSurfaceCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.fillMaxWidth(0.72f)) {
                Text(
                    text = integration.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = state?.label() ?: "Loading",
                    style = MaterialTheme.typography.labelMedium,
                    color = when (state) {
                        IntegrationState.CONNECTED, IntegrationState.READY ->
                            MaterialTheme.nuvio.colors.success
                        IntegrationState.TEST_FAILED, IntegrationState.ACCOUNT_EXPIRED ->
                            MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
            Spacer(Modifier.width(8.dp))
            TextButton(
                onClick = { uriHandler.openUri(integration.registrationUrl) },
            ) {
                Text("Get credentials")
            }
        }

        status?.accountLabel?.takeIf { status.accountConnected }?.let { label ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Signed in as $label",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))

        CredentialKey.forIntegration(integration).forEach { key ->
            CredentialRow(key = key, status = status)
        }

        Spacer(Modifier.height(12.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { busy = true; IntegrationCredentialsRepository.test(integration) { busy = false } },
                enabled = !busy && status?.credentialsConfigured == true,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text("Test connection")
            }
            OutlinedButton(
                onClick = { IntegrationCredentialsRepository.resetIntegration(integration) },
                enabled = status?.credentials?.any { it.source == CredentialSource.USER_CONFIGURED } == true,
            ) {
                Text("Reset saved")
            }
        }

        status?.test?.let { result ->
            Spacer(Modifier.height(8.dp))
            Text(
                text = result.message,
                style = MaterialTheme.typography.bodySmall,
                color = if (result.success) {
                    MaterialTheme.nuvio.colors.success
                } else if (result.skipped) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            )
        }
    }
}

@Composable
private fun CredentialRow(
    key: CredentialKey,
    status: IntegrationStatus?,
) {
    var editing by remember(key) { mutableStateOf(false) }
    var draft by remember(key) { mutableStateOf("") }
    val resolution = status?.credentials?.firstOrNull { it.key == key }
    val source = resolution?.source ?: CredentialSource.MISSING

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.fillMaxWidth(0.62f)) {
                Text(
                    text = key.displayName + if (key.isRequiredForConnect) "" else " (optional)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = when (source) {
                        CredentialSource.BUILD_CONFIGURED -> "From build"
                        CredentialSource.USER_CONFIGURED -> "Saved on this device"
                        CredentialSource.MISSING -> key.sourceHint
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { editing = !editing; draft = "" }) {
                Text(if (editing) "Cancel" else if (source == CredentialSource.MISSING) "Add" else "Replace")
            }
        }

        if (editing) {
            Spacer(Modifier.height(6.dp))
            if (key.isSecret) {
                SettingsSecretTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = key.displayName,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                androidx.compose.material3.OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(key.displayName) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        IntegrationCredentialsRepository.save(key, draft)
                        editing = false
                        draft = ""
                    },
                    enabled = draft.isNotBlank(),
                ) {
                    Text("Save")
                }
                if (source == CredentialSource.USER_CONFIGURED) {
                    OutlinedButton(
                        onClick = {
                            IntegrationCredentialsRepository.reset(key)
                            editing = false
                            draft = ""
                        },
                    ) {
                        Text("Remove")
                    }
                }
            }
        }
    }
}
