package com.sixcy.randooomirc

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.sixcy.randooomirc.auth.NostrKeyVault
import com.sixcy.randooomirc.auth.RircAuthStore
import com.sixcy.randooomirc.data.ChatRepository
import com.sixcy.randooomirc.data.RircLocalChatStore
import com.sixcy.randooomirc.nostr.NostrEventValidator
import com.sixcy.randooomirc.nostr.OkHttpNostrRelayClient
import com.sixcy.randooomirc.nostr.crypto.Bip340SchnorrVerifier
import com.sixcy.randooomirc.notify.RircNotifier
import com.sixcy.randooomirc.ui.auth.RircAuthScreen
import com.sixcy.randooomirc.ui.auth.RircBackupCheckpointScreen
import com.sixcy.randooomirc.ui.chat.RircAvatarStore
import com.sixcy.randooomirc.ui.chat.RircChatRoute
import com.sixcy.randooomirc.ui.chat.RircMediaStore
import com.sixcy.randooomirc.ui.chat.RircViewModel
import com.sixcy.randooomirc.ui.theme.RIRCTheme
import com.sixcy.randooomirc.ui.update.RircUpdateGateScreen
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {

    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val requestNotifPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    private val pickAvatarLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        handlePickedAvatar(uri)
    }
    private val getContentAvatarLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        handlePickedAvatar(uri)
    }
    private val pickChatMediaLauncher = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        handlePickedChatMedia(uri)
    }
    private val getContentChatMediaLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        handlePickedChatMedia(uri)
    }

    private val viewModel: RircViewModel by viewModels {
        object : ViewModelProvider.Factory {
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val relayClient = OkHttpNostrRelayClient()
                val validator = NostrEventValidator(Bip340SchnorrVerifier())
                val repository = ChatRepository(
                    relayClient = relayClient,
                    validator = validator,
                    baseMediaDir = File(filesDir, "chat_media"),
                    localStore = RircLocalChatStore(File(filesDir, "chat_state")),
                )
                val authStore = RircAuthStore(applicationContext)
                val keyVault = NostrKeyVault(applicationContext)

                @Suppress("UNCHECKED_CAST")
                return RircViewModel(
                    repository = repository,
                    authStore = authStore,
                    keyVault = keyVault,
                    appFilesDir = filesDir,
                    appContext = applicationContext,
                ) as T
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        registerNetworkResume()
        RircNotifier.ensureChannels(applicationContext)
        requestPostNotificationsIfNeeded()
        setContent {
            RIRCTheme {
                val state by viewModel.uiState.collectAsStateWithLifecycle()
                var updateGatePassed by remember { mutableStateOf(false) }
                when {
                    !updateGatePassed -> {
                        RircUpdateGateScreen(onUpToDate = { updateGatePassed = true })
                    }
                    !state.isLoggedIn -> {
                        RircAuthScreen(
                            state = state.auth,
                            onModeChange = viewModel::onAuthModeChange,
                            onNicknameChange = viewModel::onAuthNicknameChange,
                            onBackupCodeChange = viewModel::onAuthBackupCodeChange,
                            onBackupPasswordChange = viewModel::onAuthBackupPasswordChange,
                            onCreateAccount = viewModel::onCreateAccount,
                            onRestoreBackup = viewModel::onRestoreFromBackup,
                        )
                    }
                    state.isBackupScreenOpen -> {
                        val isSuccessMsg = state.generatedBackupCode.isNotBlank() &&
                            state.statusMessage?.contains("berhasil", ignoreCase = true) == true
                        RircBackupCheckpointScreen(
                            generatedBackupCode = state.generatedBackupCode,
                            passwordInput = state.backupPasswordInput,
                            confirmPasswordInput = state.backupPasswordConfirmInput,
                            isBusy = state.auth.isBusy,
                            errorMessage = if (isSuccessMsg) null else state.statusMessage,
                            infoMessage = if (isSuccessMsg) state.statusMessage else null,
                            onPasswordChange = viewModel::onBackupPasswordChange,
                            onConfirmPasswordChange = viewModel::onBackupPasswordConfirmChange,
                            onCreateBackupCode = viewModel::onCreateBackupCode,
                            onCopyBackupCode = {
                                val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("kode cadangan", state.generatedBackupCode))
                                Toast.makeText(this, "Kode cadangan disalin", Toast.LENGTH_SHORT).show()
                            },
                            onSkip = viewModel::onSkipBackupCheckpoint,
                            onDone = viewModel::onCloseBackupScreen,
                        )
                    }
                    else -> {
                        RircChatRoute(
                            viewModel = viewModel,
                            onPickAvatar = { launchAvatarPicker() },
                            onPickChatMedia = { launchChatMediaPicker() },
                            onCheckUpdate = { viewModel.checkForAppUpdate(applicationContext, force = true) },
                            onOpenUpdateRelease = { viewModel.openAppUpdateRelease(applicationContext) },
                            onDismissUpdate = { viewModel.dismissAppUpdate(applicationContext) },
                            onCopyUpdateSha = {
                                val sha = state.updateSha256
                                if (sha.isNotBlank()) {
                                    val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("sha256 rirc", sha))
                                    Toast.makeText(this, "SHA-256 disalin", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun launchAvatarPicker() {
        val pickMediaAvailable = ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)
        if (pickMediaAvailable) {
            pickAvatarLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            getContentAvatarLauncher.launch("image/*")
        }
    }

    private fun launchChatMediaPicker() {
        val pickMediaAvailable = ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)
        if (pickMediaAvailable) {
            pickChatMediaLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } else {
            getContentChatMediaLauncher.launch("image/*")
        }
    }

    private fun handlePickedAvatar(uri: Uri?) {
        if (uri == null) return
        val uid = viewModel.currentUidForAvatar()
        if (uid.isBlank()) return
        lifecycleScope.launch {
            val copied = withContext(Dispatchers.IO) {
                runCatching { RircAvatarStore.copyAvatarForUid(applicationContext, uid, uri) }.getOrNull()
            }
            viewModel.onAvatarCopiedForCurrentUid(copied)
        }
    }

    private fun handlePickedChatMedia(uri: Uri?) {
        if (uri == null) return
        val uid = viewModel.currentUid()
        if (uid.isBlank()) return
        lifecycleScope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching { RircMediaStore.importChatImage(applicationContext, uid, uri) }.getOrNull()
            }
            if (imported != null) {
                viewModel.onChatMediaImported(imported.mediaId, imported.localPath)
            } else {
                Toast.makeText(this@MainActivity, "Gagal memuat gambar. Coba file lain.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun requestPostNotificationsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                requestNotifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Saat kembali ke foreground, reset backoff hanya jika jaringan tersedia.
        viewModel.onAppResume(isOnline = isNetworkAvailable())
    }

    override fun onStop() {
        super.onStop()
        viewModel.flushPersistence()
    }

    override fun onDestroy() {
        super.onDestroy()
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val cb = networkCallback
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
    }

    private fun registerNetworkResume() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                // Jaringan kembali tersedia: minta resume (tanpa storm; ViewModel/client mengatur guard).
                viewModel.onAppResume(isOnline = true)
            }
        }
        networkCallback = callback
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                cm.registerDefaultNetworkCallback(callback)
            } else {
                val req = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                cm.registerNetworkCallback(req, callback)
            }
        }
    }

    private fun isNetworkAvailable(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } else {
            @Suppress("DEPRECATION")
            val info = cm.activeNetworkInfo
            @Suppress("DEPRECATION")
            info != null && info.isConnected
        }
    }
}
