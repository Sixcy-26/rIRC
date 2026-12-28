package com.sixcy.randooomirc.ui.auth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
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
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import com.sixcy.randooomirc.ui.model.AuthScreenMode
import com.sixcy.randooomirc.ui.model.AuthUiState
import com.sixcy.randooomirc.ui.theme.IrcMonospaceSmallStyle
import com.sixcy.randooomirc.ui.theme.RircBorder
import com.sixcy.randooomirc.ui.theme.RircMuted
import com.sixcy.randooomirc.ui.theme.RircNavy
import com.sixcy.randooomirc.ui.theme.RircNavyDark
import com.sixcy.randooomirc.ui.theme.RircOffWhite
import com.sixcy.randooomirc.ui.theme.RircRed
import com.sixcy.randooomirc.ui.theme.RircWhite

@Composable
fun RircAuthScreen(
    state: AuthUiState,
    onModeChange: (AuthScreenMode) -> Unit,
    onNicknameChange: (String) -> Unit,
    onBackupCodeChange: (String) -> Unit,
    onBackupPasswordChange: (String) -> Unit,
    onCreateAccount: () -> Unit,
    onRestoreBackup: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var passwordVisible by remember { mutableStateOf(false) }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedTextColor = RircOffWhite,
        unfocusedTextColor = RircOffWhite,
        focusedBorderColor = RircRed,
        unfocusedBorderColor = RircBorder,
        focusedPlaceholderColor = RircMuted,
        unfocusedPlaceholderColor = RircMuted,
        focusedLabelColor = RircOffWhite,
        unfocusedLabelColor = RircMuted,
        cursorColor = RircRed,
        focusedContainerColor = RircNavy.copy(alpha = 0.45f),
        unfocusedContainerColor = RircNavy.copy(alpha = 0.30f),
    )

    Surface(
        modifier = modifier.fillMaxSize(),
        color = RircNavyDark,
        contentColor = RircOffWhite,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = "Randooom IRC",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = RircWhite,
            )
            Text(
                "Masuk dengan cara yang mudah. Istilah teknis disimpan di Diagnostik.",
                style = IrcMonospaceSmallStyle,
                color = RircMuted,
            )

            TabRow(
                selectedTabIndex = if (state.mode == AuthScreenMode.CREATE_ACCOUNT) 0 else 1,
                containerColor = RircNavy,
                contentColor = RircWhite,
            ) {
                Tab(
                    selected = state.mode == AuthScreenMode.CREATE_ACCOUNT,
                    onClick = { onModeChange(AuthScreenMode.CREATE_ACCOUNT) },
                    text = { Text("Buat Akun", color = RircWhite) },
                )
                Tab(
                    selected = state.mode == AuthScreenMode.SIGN_IN,
                    onClick = { onModeChange(AuthScreenMode.SIGN_IN) },
                    text = { Text("Masuk Kembali", color = RircWhite) },
                )
            }

            if (state.mode == AuthScreenMode.CREATE_ACCOUNT) {
                Text("Nama panggilan", style = IrcMonospaceSmallStyle, color = RircOffWhite)
                OutlinedTextField(
                    value = state.nickname,
                    onValueChange = onNicknameChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Contoh: budi") },
                    colors = fieldColors,
                )
                Button(
                    onClick = onCreateAccount,
                    enabled = !state.isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RircRed,
                        contentColor = RircWhite,
                        disabledContainerColor = RircRed.copy(alpha = 0.5f),
                        disabledContentColor = RircWhite.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = RircWhite,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (state.isBusy) "Memproses..." else "Mulai Ngobrol")
                }
                Text(
                    "Akun lokal dibuat aman di perangkat ini. Setelah masuk, kamu akan diminta membuat kode cadangan.",
                    style = IrcMonospaceSmallStyle,
                    color = RircMuted,
                )
            } else {
                Text(
                    "Pakai kode cadangan (RIRC_BK1) dan password/PIN untuk memulihkan akun di perangkat ini.",
                    style = IrcMonospaceSmallStyle,
                    color = RircMuted,
                )
                OutlinedTextField(
                    value = state.backupCodeInput,
                    onValueChange = onBackupCodeChange,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                    maxLines = 6,
                    placeholder = { Text("Tempel kode cadangan RIRC_BK1:...") },
                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    colors = fieldColors,
                )
                OutlinedTextField(
                    value = state.backupPasswordInput,
                    onValueChange = onBackupPasswordChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Password/PIN cadangan") },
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
                Button(
                    onClick = onRestoreBackup,
                    enabled = !state.isBusy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = RircRed,
                        contentColor = RircWhite,
                        disabledContainerColor = RircRed.copy(alpha = 0.5f),
                        disabledContentColor = RircWhite.copy(alpha = 0.7f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = RircWhite,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (state.isBusy) "Memulihkan..." else "Pulihkan Akun")
                }
            }

            state.errorMessage?.let {
                Surface(
                    color = RircRed.copy(alpha = 0.16f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        it,
                        color = RircRed,
                        style = IrcMonospaceSmallStyle,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
            state.infoMessage?.let {
                Surface(
                    color = RircNavy,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        it,
                        color = RircOffWhite,
                        style = IrcMonospaceSmallStyle,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }
}
