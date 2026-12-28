package com.sixcy.randooomirc.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.sixcy.randooomirc.ui.theme.IrcMonospaceSmallStyle
import com.sixcy.randooomirc.ui.theme.RircBorder
import com.sixcy.randooomirc.ui.theme.RircMuted
import com.sixcy.randooomirc.ui.theme.RircNavy
import com.sixcy.randooomirc.ui.theme.RircNavyDark
import com.sixcy.randooomirc.ui.theme.RircOffWhite
import com.sixcy.randooomirc.ui.theme.RircRed
import com.sixcy.randooomirc.ui.theme.RircWhite

@Composable
fun RircBackupCheckpointScreen(
    generatedBackupCode: String,
    passwordInput: String,
    confirmPasswordInput: String,
    isBusy: Boolean,
    errorMessage: String?,
    onPasswordChange: (String) -> Unit,
    onConfirmPasswordChange: (String) -> Unit,
    onCreateBackupCode: () -> Unit,
    onCopyBackupCode: () -> Unit,
    onSkip: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    infoMessage: String? = null,
) {
    var passwordVisible by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = RircOffWhite,
        unfocusedTextColor = RircOffWhite,
        focusedBorderColor = RircRed,
        unfocusedBorderColor = RircBorder,
        focusedPlaceholderColor = RircMuted,
        unfocusedPlaceholderColor = RircMuted,
        cursorColor = RircRed,
        focusedContainerColor = RircNavy.copy(alpha = 0.45f),
        unfocusedContainerColor = RircNavy.copy(alpha = 0.30f),
    )

    Surface(modifier = modifier.fillMaxSize(), color = RircNavyDark, contentColor = RircOffWhite) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Amankan Akun",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = RircWhite,
            )
            Text(
                "Buat kode cadangan agar akun bisa dipulihkan. Simpan kode ini dan password/PIN kamu di tempat aman.",
                style = IrcMonospaceSmallStyle,
                color = RircMuted,
            )
            OutlinedTextField(
                value = passwordInput,
                onValueChange = onPasswordChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Buat password/PIN cadangan (min. 4 karakter)") },
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    IconButton(onClick = { passwordVisible = !passwordVisible }) {
                        Icon(
                            imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = if (passwordVisible) "Sembunyikan password" else "Tampilkan password",
                            tint = RircMuted,
                        )
                    }
                },
                colors = fieldColors,
            )
            OutlinedTextField(
                value = confirmPasswordInput,
                onValueChange = onConfirmPasswordChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("Ulangi password/PIN") },
                visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                colors = fieldColors,
            )
            Button(
                onClick = onCreateBackupCode,
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = RircRed,
                    contentColor = RircWhite,
                    disabledContainerColor = RircRed.copy(alpha = 0.5f),
                    disabledContentColor = RircWhite.copy(alpha = 0.7f),
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = RircWhite,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(if (isBusy) "Membuat..." else "Buat Kode Cadangan")
            }

            if (generatedBackupCode.isNotBlank()) {
                Text("Kode cadangan (simpan aman):", style = IrcMonospaceSmallStyle, color = RircOffWhite)
                OutlinedTextField(
                    value = generatedBackupCode,
                    onValueChange = {},
                    modifier = Modifier.fillMaxWidth(),
                    readOnly = true,
                    minLines = 4,
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    colors = fieldColors,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onCopyBackupCode,
                        colors = ButtonDefaults.buttonColors(containerColor = RircNavy, contentColor = RircWhite),
                        modifier = Modifier.weight(1f),
                    ) { Text("Salin Kode") }
                    Button(
                        onClick = onDone,
                        colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
                        modifier = Modifier.weight(1f),
                    ) { Text("Selesai") }
                }
            }

            infoMessage?.let {
                Surface(
                    color = RircNavy,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(it, color = RircOffWhite, style = IrcMonospaceSmallStyle, modifier = Modifier.padding(10.dp))
                }
            }

            errorMessage?.let {
                Surface(
                    color = RircRed.copy(alpha = 0.16f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(it, color = RircRed, style = IrcMonospaceSmallStyle, modifier = Modifier.padding(10.dp))
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            TextButton(onClick = onSkip, enabled = !isBusy) {
                Text("Lewati Dulu (Ingatkan Nanti)", color = RircMuted)
            }
        }
    }
}

@Composable
fun RircBackupReminderBanner(
    onAmankan: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxWidth(), color = RircNavy, contentColor = RircOffWhite) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Akun belum diamankan", style = IrcMonospaceSmallStyle, fontWeight = FontWeight.SemiBold)
                Text("Buat kode cadangan agar bisa masuk kembali.", style = IrcMonospaceSmallStyle, color = RircMuted)
            }
            TextButton(onClick = onAmankan) { Text("Amankan", color = RircWhite) }
            TextButton(onClick = onDismiss) { Text("Nanti", color = RircMuted) }
        }
    }
}
