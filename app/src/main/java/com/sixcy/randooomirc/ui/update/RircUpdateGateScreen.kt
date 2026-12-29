package com.sixcy.randooomirc.ui.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import com.sixcy.randooomirc.ui.theme.RircMuted
import com.sixcy.randooomirc.ui.theme.RircNavy
import com.sixcy.randooomirc.ui.theme.RircNavyDark
import com.sixcy.randooomirc.ui.theme.RircOffWhite
import com.sixcy.randooomirc.ui.theme.RircRed
import com.sixcy.randooomirc.ui.theme.RircWhite
import com.sixcy.randooomirc.update.RircUpdateChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun RircUpdateGateScreen(
    onUpToDate: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(true) }
    var updateInfo by remember { mutableStateOf<RircUpdateChecker.UpdateInfo?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var downloadedFile by remember { mutableStateOf<File?>(null) }
    var statusText by remember { mutableStateOf("Memeriksa pembaruan...") }

    fun runCheck() {
        checking = true
        error = null
        statusText = "Memeriksa pembaruan..."
        scope.launch {
            val current = RircUpdateChecker.getCurrentVersionName(context)
            val info = RircUpdateChecker.checkForUpdate(current)
            RircUpdateChecker.markChecked(context)
            updateInfo = info
            checking = false
            when {
                info.hasUpdate -> {
                    statusText = "Versi baru tersedia."
                }
                info.checkError != null -> {
                    error = info.checkError
                    statusText = "Pemeriksaan pembaruan gagal."
                }
                else -> {
                    onUpToDate()
                }
            }
        }
    }

    LaunchedEffect(Unit) { runCheck() }

    fun installApk(file: File) {
        val msg = RircUpdateChecker.installDownloadedApk(context, file)
        statusText = msg ?: "Pemasang aplikasi dibuka. Lanjutkan pemasangan."
    }

    fun downloadAndInstall(url: String) {
        if (downloading) return
        downloading = true
        progress = 0
        error = null
        statusText = "Mengunduh pembaruan..."
        scope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    RircUpdateChecker.downloadApk(context, url) { p -> progress = p }
                }
                downloadedFile = file
                statusText = "Unduhan selesai. Memasang pembaruan..."
                installApk(file)
            } catch (e: Exception) {
                error = e.message ?: "Gagal mengunduh pembaruan."
                statusText = "Gagal mengunduh pembaruan."
            } finally {
                downloading = false
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = RircNavyDark) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("rIRC", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = RircWhite, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.height(8.dp))
            Text("Pembaruan Aplikasi", fontSize = 18.sp, color = RircOffWhite, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.height(16.dp))

            if (checking) {
                CircularProgressIndicator(color = RircRed)
                Spacer(Modifier.height(12.dp))
                Text(statusText, color = RircMuted, textAlign = TextAlign.Center, fontFamily = FontFamily.Monospace)
            } else {
                val info = updateInfo
                if (info != null && info.hasUpdate) {
                    Text("Versi terbaru: v${info.latestVersionName}", color = RircWhite, fontFamily = FontFamily.Monospace)
                    Text("Versi saat ini: v${RircUpdateChecker.getCurrentVersionName(context)}", color = RircMuted, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(12.dp))
                    if (info.releaseNotes.isNotBlank()) {
                        Surface(color = RircNavy, modifier = Modifier.fillMaxWidth()) {
                            Text(info.releaseNotes.take(1200), modifier = Modifier.padding(12.dp), color = RircOffWhite, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    val sha = info.apkSha256; if (!sha.isNullOrBlank()) {
                        Text("SHA-256: $sha", color = RircMuted, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(8.dp))
                    }
                    if (downloading) {
                        LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth(), color = RircRed)
                        Spacer(Modifier.height(8.dp))
                        Text("$statusText ($progress%)", color = RircMuted, fontSize = 13.sp, fontFamily = FontFamily.Monospace)
                    } else {
                        Text(statusText, color = RircMuted, fontSize = 13.sp, textAlign = TextAlign.Center, fontFamily = FontFamily.Monospace)
                    }
                    if (error != null) {
                        Spacer(Modifier.height(8.dp))
                        val err = error; if (err != null) Text(err, color = RircRed, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                    }
                    Spacer(Modifier.height(16.dp))
                    val isApkUrl = info.apkDownloadUrl.contains(".apk", ignoreCase = true)
                    Button(
                        onClick = {
                            val file = downloadedFile
                            when {
                                file != null && file.exists() -> installApk(file)
                                isApkUrl -> downloadAndInstall(info.apkDownloadUrl)
                                else -> runCatching {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(info.releaseUrl)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            }
                        },
                        enabled = !downloading && (info.apkDownloadUrl.isNotBlank() || info.releaseUrl.isNotBlank()),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite),
                    ) {
                        Text(
                            when {
                                downloadedFile?.exists() == true -> "Pasang Pembaruan"
                                isApkUrl -> "Unduh & Pasang Pembaruan"
                                else -> "Buka Halaman Rilis"
                            },
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { runCheck() }, enabled = !downloading, modifier = Modifier.fillMaxWidth()) {
                        Text("Cek Ulang", color = RircWhite, fontFamily = FontFamily.Monospace)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Pembaruan wajib sebelum melanjutkan.", color = RircMuted, fontSize = 12.sp, textAlign = TextAlign.Center, fontFamily = FontFamily.Monospace)
                } else if (error != null) {
                    Text("Gagal cek pembaruan", fontWeight = FontWeight.SemiBold, color = RircWhite, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(8.dp))
                    val err2 = error; if (err2 != null) Text(err2, color = RircRed, textAlign = TextAlign.Center, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = { runCheck() }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = RircRed, contentColor = RircWhite)) {
                        Text("Coba Lagi", fontFamily = FontFamily.Monospace)
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = onUpToDate, modifier = Modifier.fillMaxWidth()) {
                        Text("Lanjutkan Sementara", color = RircWhite, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }
    }
}
