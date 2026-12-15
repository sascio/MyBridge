package com.nuvio.app.features.livetv

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.BasicAlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.live_tv_parental_cancel
import nuvio.composeapp.generated.resources.live_tv_parental_incorrect
import nuvio.composeapp.generated.resources.live_tv_parental_pin_label
import nuvio.composeapp.generated.resources.live_tv_parental_unlock
import nuvio.composeapp.generated.resources.live_tv_parental_unlock_description
import nuvio.composeapp.generated.resources.live_tv_parental_unlock_title
import org.jetbrains.compose.resources.stringResource

/**
 * Asks for the PIN that unlocks one locked channel group.
 *
 * Deliberately not a full-screen flow: a parent unlocking a group mid-browse
 * should not lose their place in the grid, and the dialog dismisses back to it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LiveTvPinDialog(
    groupName: String,
    settings: LiveTvParentalSettings,
    onUnlocked: () -> Unit,
    onDismiss: () -> Unit,
) {
    val ownerProfile = remember { com.nuvio.app.features.profiles.ProfileRepository.activeProfileId }
    var typed by remember { mutableStateOf("") }
    var isWrong by remember { mutableStateOf(false) }

    BasicAlertDialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp),
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(Res.string.live_tv_parental_unlock_title),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = stringResource(Res.string.live_tv_parental_unlock_description, groupName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = typed,
                    onValueChange = {
                        typed = it.filter(Char::isDigit).take(12)
                        isWrong = false
                    },
                    label = { Text(stringResource(Res.string.live_tv_parental_pin_label)) },
                    singleLine = true,
                    isError = isWrong,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    supportingText = if (isWrong) {
                        { Text(stringResource(Res.string.live_tv_parental_incorrect)) }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(Res.string.live_tv_parental_cancel))
                        }
                        TextButton(
                            onClick = {
                                // A dialog can outlive its profile or the settings it
                                // displayed. Never unlock a later profile with stale state.
                                LiveTvParentalAndRemindersRepository.ensureLoaded()
                                if (ownerProfile != com.nuvio.app.features.profiles.ProfileRepository.activeProfileId ||
                                    settings != LiveTvParentalAndRemindersRepository.parentalSettings.value) {
                                    onDismiss()
                                } else if (LiveTvParentalGate.unlock(groupName, typed, settings)) {
                                    onUnlocked()
                                } else {
                                    isWrong = true
                                    typed = ""
                                }
                            },
                            enabled = typed.length >= LiveTvParentalSettings.MinPinLength,
                        ) {
                            Text(stringResource(Res.string.live_tv_parental_unlock))
                        }
                }
            }
        }
    }
}
