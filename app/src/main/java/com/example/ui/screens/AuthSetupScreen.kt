package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.telegram.TelegramAuthState
import com.example.localization.AppLanguage
import com.example.localization.LocalStrings

@Composable
fun AuthSetupScreen(
    authState: TelegramAuthState,
    authError: String?,
    floodWaitSeconds: Int,
    currentLanguage: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    onSubmitApiCredentials: (Int, String) -> Unit,
    onResetApiCredentials: () -> Unit,
    onSubmitPhone: (String) -> Unit,
    onSubmitOtp: (String) -> Unit,
    onSubmit2Fa: (String) -> Unit,
) {
    val s = LocalStrings.current

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.surfaceContainerLow,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .systemBarsPadding()
            .padding(20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 500.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Language selector at top
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                AppLanguage.entries.forEach { lang ->
                    FilterChip(
                        selected = currentLanguage == lang,
                        onClick = { onLanguageChange(lang) },
                        label = { Text(lang.displayName) },
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .testTag("auth_lang_${lang.code}")
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Brand emblem
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.CloudUpload,
                    contentDescription = s.appTitle,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(38.dp)
                )
            }

            Spacer(Modifier.height(14.dp))
            Text(
                text = s.appTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = s.appSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )

            Spacer(Modifier.height(24.dp))

            if (floodWaitSeconds > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp)
                ) {
                    Text(
                        text = "${s.floodWaitNotice} ${floodWaitSeconds}s",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }

            AnimatedContent(targetState = authState, label = "auth_step") { state ->
                Card(
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(22.dp)) {
                        when (state) {
                            is TelegramAuthState.Checking,
                            is TelegramAuthState.Initializing -> {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(16.dp))
                                    Text(
                                        text = s.connectingTdlib,
                                        style = MaterialTheme.typography.bodyLarge,
                                        textAlign = TextAlign.Center
                                    )
                                }
                            }

                            is TelegramAuthState.NeedsApiCredentials -> {
                                var apiIdText by remember { mutableStateOf("") }
                                var apiHashText by remember { mutableStateOf("") }
                                var validationError by remember { mutableStateOf<String?>(null) }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Key, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.size(10.dp))
                                    Text(s.setupTitle, style = MaterialTheme.typography.titleLarge)
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = s.setupSubtitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(16.dp))

                                OutlinedTextField(
                                    value = apiIdText,
                                    onValueChange = { apiIdText = it.filter { ch -> ch.isDigit() } },
                                    label = { Text(s.apiIdLabel) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("api_id_input")
                                )
                                Spacer(Modifier.height(12.dp))
                                OutlinedTextField(
                                    value = apiHashText,
                                    onValueChange = { apiHashText = it.trim() },
                                    label = { Text(s.apiHashLabel) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("api_hash_input")
                                )
                                Spacer(Modifier.height(12.dp))

                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Rounded.Shield,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.size(8.dp))
                                        Text(
                                            text = s.apiHelpHint,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                (validationError ?: authError)?.let { err ->
                                    Spacer(Modifier.height(10.dp))
                                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                }

                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = {
                                        val idInt = apiIdText.toIntOrNull()
                                        if (idInt == null || idInt <= 0 || apiHashText.length < 16) {
                                            validationError = "Please enter a valid numeric api_id and api_hash."
                                        } else {
                                            validationError = null
                                            onSubmitApiCredentials(idInt, apiHashText)
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("init_mtproto_button")
                                ) {
                                    Text(s.continueAction, fontWeight = FontWeight.SemiBold)
                                }
                            }

                            is TelegramAuthState.WaitPhoneNumber -> {
                                var phone by remember { mutableStateOf("") }
                                var submitting by remember { mutableStateOf(false) }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Phone, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.size(10.dp))
                                    Text(s.phoneTitle, style = MaterialTheme.typography.titleLarge)
                                }
                                Spacer(Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = phone,
                                    onValueChange = { phone = it },
                                    label = { Text(s.phoneLabel) },
                                    placeholder = { Text(s.phoneHint) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("phone_input")
                                )
                                authError?.let { err ->
                                    Spacer(Modifier.height(10.dp))
                                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = {
                                        submitting = true
                                        onSubmitPhone(phone)
                                    },
                                    enabled = phone.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("send_otp_button")
                                ) {
                                    Text(s.sendCode)
                                }
                                TextButton(
                                    onClick = onResetApiCredentials,
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Text(s.changeCredentials)
                                }
                            }

                            is TelegramAuthState.WaitCode -> {
                                var code by remember { mutableStateOf("") }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Sms, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.size(10.dp))
                                    Text(s.otpTitle, style = MaterialTheme.typography.titleLarge)
                                }
                                if (state.codeHint.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = state.codeHint,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = code,
                                    onValueChange = { code = it.filter { ch -> ch.isDigit() } },
                                    label = { Text(s.otpLabel) },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("otp_input")
                                )
                                authError?.let { err ->
                                    Spacer(Modifier.height(10.dp))
                                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = { onSubmitOtp(code) },
                                    enabled = code.length >= 4,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("verify_otp_button")
                                ) {
                                    Text(s.verifyCode)
                                }
                                TextButton(
                                    onClick = onResetApiCredentials,
                                    modifier = Modifier.align(Alignment.CenterHorizontally)
                                ) {
                                    Text(s.changeCredentials)
                                }
                            }

                            is TelegramAuthState.WaitPassword -> {
                                var password by remember { mutableStateOf("") }
                                var showPw by remember { mutableStateOf(false) }

                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.size(10.dp))
                                    Text(s.twoFactorTitle, style = MaterialTheme.typography.titleLarge)
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = if (state.passwordHint.isNotBlank()) {
                                        "${s.twoFactorHint} (${state.passwordHint})"
                                    } else s.twoFactorHint,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(Modifier.height(14.dp))
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = { password = it },
                                    label = { Text(s.twoFactorLabel) },
                                    singleLine = true,
                                    visualTransformation = if (showPw) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showPw = !showPw }) {
                                            Icon(
                                                if (showPw) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = "Toggle password"
                                            )
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("2fa_input")
                                )
                                authError?.let { err ->
                                    Spacer(Modifier.height(10.dp))
                                    Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                                }
                                Spacer(Modifier.height(18.dp))
                                Button(
                                    onClick = { onSubmit2Fa(password) },
                                    enabled = password.isNotBlank(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("unlock_2fa_button")
                                ) {
                                    Text(s.unlockAccount)
                                }
                            }

                            is TelegramAuthState.Error -> {
                                Text(
                                    text = state.message,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodyLarge
                                )
                                Spacer(Modifier.height(16.dp))
                                Button(
                                    onClick = onResetApiCredentials,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(s.changeCredentials)
                                }
                            }

                            is TelegramAuthState.Ready -> Unit
                        }
                    }
                }
            }
        }
    }
}
