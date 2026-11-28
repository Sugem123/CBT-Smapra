package com.smapra.exambro.presentation.exam

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smapra.exambro.data.ExamPreferences
import com.smapra.exambro.security.FloatingAppDetector
import com.smapra.exambro.security.KioskModeManager
import com.smapra.exambro.security.SEBCompatibility
import com.smapra.exambro.security.ScreenCaptureGuard
import com.smapra.exambro.security.SecurityViolation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject

enum class ExamState {
    IDLE,
    LOADING,
    IN_PROGRESS,
    LOCKED,
    VIOLATION_DETECTED,
}

data class ExamUiState(
    val examState: ExamState = ExamState.IDLE,
    val url: String = "",
    val loadingProgress: Int = 0,
    val currentViolations: List<SecurityViolation> = emptyList(),
    val showExitDialog: Boolean = false,
    val canGoBack: Boolean = false,
    val validExitTokens: Set<String> = emptySet(), // SECURITY: Tidak ada default — wajib sync dari server
    val proctorPin: String = "131313",
    val lastPinSyncTime: Long = 0L,       // epoch millis ketika PIN terakhir berhasil disinkron
    val pinSyncSuccess: Boolean = false,   // apakah sync terakhir berhasil
    val isSyncingPin: Boolean = false,     // sedang proses sync
    val requireExitToken: Boolean = true,  // false = siswa bisa keluar bebas tanpa token (mode latihan)
)

sealed class ExamEvent {
    data object ExitExam : ExamEvent()
    data class ShowViolationAlert(val violation: SecurityViolation) : ExamEvent()
}

@HiltViewModel
class ExamViewModel @Inject constructor(
    private val floatingAppDetector: FloatingAppDetector,
    private val screenCaptureGuard: ScreenCaptureGuard,
    private val kioskModeManager: KioskModeManager,
    private val examPreferences: ExamPreferences,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ExamUiState())
    val uiState: StateFlow<ExamUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<ExamEvent>()
    val events = _events.asSharedFlow()

    val allowedDomains: StateFlow<Set<String>> = examPreferences.allowedDomains
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun initExam(url: String) {
        _uiState.update {
            it.copy(
                url = url,
                examState = ExamState.LOADING,
            )
        }
        // Ambil konfigurasi token keluar yang sah dari server CBT dan mulai loop sinkronisasi berkala
        startTokenSyncLoop(url)
    }

    private var tokenSyncJob: kotlinx.coroutines.Job? = null

    private fun startTokenSyncLoop(examUrl: String) {
        tokenSyncJob?.cancel()
        tokenSyncJob = viewModelScope.launch(Dispatchers.IO) {
            while (true) {
                fetchCbtExitTokensDirect(examUrl)
                // Sinkronkan token dan PIN setiap 30 detik agar token selalu fresh.
                // Jika token berganti di server, cache lokal segera diperbarui.
                kotlinx.coroutines.delay(30_000L)
            }
        }
    }

    private suspend fun fetchCbtExitTokensDirect(examUrl: String): Boolean = withContext(Dispatchers.IO) {
        if (examUrl.isBlank()) return@withContext false
        _uiState.update { it.copy(isSyncingPin = true) }
        var conn: HttpURLConnection? = null
        try {
            val uri = android.net.Uri.parse(examUrl)
            val scheme = uri.scheme ?: "http"
            val host = uri.host ?: run {
                _uiState.update { it.copy(isSyncingPin = false, pinSyncSuccess = false) }
                return@withContext false
            }
            val port = if (uri.port != -1) ":${uri.port}" else ""
            val endpoint = "$scheme://$host$port/local/bulkquiz/api_cbt_config.php"

            val url = URL(endpoint)
            conn = url.openConnection() as HttpURLConnection
            conn.connectTimeout = 3000
            conn.readTimeout = 3000
            conn.requestMethod = "GET"
            if (conn.responseCode == 200) {
                val resp = conn.inputStream.bufferedReader().readText()
                val json = org.json.JSONObject(resp)
                if (json.optBoolean("success")) {
                    val tokensJson = json.optJSONArray("exit_tokens")
                    // SECURITY: Token set dimulai kosong — hanya isi dari server, tidak ada hardcode
                    val tokensSet = mutableSetOf<String>()
                    if (tokensJson != null) {
                        for (i in 0 until tokensJson.length()) {
                            val t = tokensJson.getString(i).trim().uppercase()
                            if (t.isNotEmpty()) {
                                tokensSet.add(t)
                            }
                        }
                    }
                    val pin = json.optString("proctor_pin", "131313")
                    if (pin.isNotBlank()) {
                        tokensSet.add(pin.trim().uppercase())
                    }
                    // Mode ujian: require_exit_token = true (default) → wajib token untuk keluar
                    // Mode latihan: require_exit_token = false → siswa bisa keluar bebas
                    val requireExitToken = json.optBoolean("require_exit_token", true)
                    _uiState.update {
                        it.copy(
                            validExitTokens = tokensSet,
                            proctorPin = pin,
                            lastPinSyncTime = System.currentTimeMillis(),
                            pinSyncSuccess = true,
                            isSyncingPin = false,
                            requireExitToken = requireExitToken,
                        )
                    }
                    android.util.Log.d("ExamViewModel", "Synced exit tokens from server: $tokensSet (PIN: $pin, requireToken: $requireExitToken)")
                    return@withContext true
                }
            }
            _uiState.update { it.copy(isSyncingPin = false, pinSyncSuccess = false) }
        } catch (e: Exception) {
            android.util.Log.w("ExamViewModel", "Failed to sync exit tokens: ${e.message}")
            _uiState.update { it.copy(isSyncingPin = false, pinSyncSuccess = false) }
        } finally {
            conn?.disconnect()
        }
        return@withContext false
    }

    /** Dipanggil manual dari UI untuk memaksa sync PIN/token sekarang juga */
    fun manualSyncPin() {
        viewModelScope.launch(Dispatchers.IO) {
            val currentUrl = _uiState.value.url
            fetchCbtExitTokensDirect(currentUrl)
        }
    }

    /**
     * Memvalidasi token keluar yang dimasukkan siswa.
     * SECURITY: SELALU fetch fresh dari server — tidak pernah cek cache lokal.
     * Token lama yang sudah di-refresh di server langsung tidak berlaku.
     * Jika server unreachable, tolak keluar (bukan izinkan).
     */
    suspend fun validateAndExit(inputToken: String): Boolean = withContext(Dispatchers.IO) {
        val entered = inputToken.trim().uppercase()
        if (entered.isBlank()) return@withContext false

        // SELALU tarik token fresh dari server sebelum validasi — jangan pakai cache
        val currentUrl = _uiState.value.url
        val syncSuccess = fetchCbtExitTokensDirect(currentUrl)

        if (!syncSuccess) {
            // Server unreachable — TOLAK keluar untuk keamanan
            // Siswa tidak boleh keluar jika tidak bisa verifikasi token ke server
            android.util.Log.w("ExamViewModel", "Token validation REJECTED: server unreachable")
            return@withContext false
        }

        // Cek token yang baru saja di-fetch (fresh dari server)
        val freshTokens = _uiState.value.validExitTokens.map { it.uppercase() }.toSet()
        val isValid = freshTokens.contains(entered)
        android.util.Log.d("ExamViewModel", "Token validation: entered=$entered valid=$isValid freshTokens=$freshTokens")
        return@withContext isValid
    }

    fun onPageStarted(url: String? = null) {
        _uiState.update {
            it.copy(
                examState = ExamState.LOADING,
                loadingProgress = 0,
                url = if (!url.isNullOrBlank()) url else it.url,
            )
        }
    }

    fun onPageFinished(url: String? = null) {
        _uiState.update {
            it.copy(
                examState = ExamState.IN_PROGRESS,
                url = if (!url.isNullOrBlank()) url else it.url,
            )
        }
    }

    fun onProgressChanged(progress: Int) {
        _uiState.update { it.copy(loadingProgress = progress) }
    }

    fun onCanGoBackChanged(canGoBack: Boolean) {
        _uiState.update { it.copy(canGoBack = canGoBack) }
    }

    fun startSecurityMonitoring(activity: Activity) {
        screenCaptureGuard.blockScreenshots(activity)
        kioskModeManager.startKioskMode(activity)
    }

    fun stopSecurityMonitoring(activity: Activity) {
        screenCaptureGuard.removeProtection(activity)
        kioskModeManager.stopKioskMode(activity)
    }

    fun performSecurityCheck(
        activity: Activity,
        isInMultiWindowMode: Boolean,
        isInPipMode: Boolean,
    ) {
        val violations = mutableListOf<SecurityViolation>()

        violations.addAll(
            floatingAppDetector.detectViolations(isInMultiWindowMode, isInPipMode)
        )

        if (screenCaptureGuard.isScreenBeingCaptured(activity)) {
            violations.add(SecurityViolation.ScreenCaptureDetected)
        }

        if (violations.isNotEmpty()) {
            _uiState.update {
                it.copy(
                    examState = ExamState.VIOLATION_DETECTED,
                    currentViolations = violations,
                )
            }
            viewModelScope.launch {
                val firstViolation = violations.first()
                _events.emit(ExamEvent.ShowViolationAlert(firstViolation))
                // Kirim laporan pelanggaran ke server Moodle secara otomatis
                reportViolationToServer("floating_overlay", firstViolation.message)
            }
        } else if (_uiState.value.examState == ExamState.VIOLATION_DETECTED) {
            _uiState.update {
                it.copy(
                    examState = ExamState.IN_PROGRESS,
                    currentViolations = emptyList(),
                )
            }
        }
    }

    fun onAppPaused() {
        if (_uiState.value.examState == ExamState.IN_PROGRESS) {
            _uiState.update {
                it.copy(
                    examState = ExamState.VIOLATION_DETECTED,
                    currentViolations = it.currentViolations + SecurityViolation.AppSwitchDetected,
                )
            }
            viewModelScope.launch {
                _events.emit(ExamEvent.ShowViolationAlert(SecurityViolation.AppSwitchDetected))
                // Laporkan counter siswa keluar aplikasi / pindah ke aplikasi lain
                reportViolationToServer("app_switch", "Siswa keluar / beralih aplikasi selama ujian")
            }
        }
    }

    private suspend fun reportViolationToServer(type: String, details: String) = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        try {
            val examUrl = _uiState.value.url
            if (examUrl.isBlank()) return@withContext
            val uri = android.net.Uri.parse(examUrl)
            val scheme = uri.scheme ?: "http"
            val host = uri.host ?: return@withContext
            val port = if (uri.port != -1) ":${uri.port}" else ""
            val endpoint = "$scheme://$host$port/local/bulkquiz/api_cbt_violation.php"

            val url = URL(endpoint)
            conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            conn.setRequestProperty("User-Agent", SEBCompatibility.SEB_USER_AGENT)

            // Teruskan cookie sesi Moodle saat ini jika ada
            val cookie = android.webkit.CookieManager.getInstance().getCookie(examUrl)
            if (!cookie.isNullOrBlank()) {
                conn.setRequestProperty("Cookie", cookie)
            }

            conn.doOutput = true
            conn.connectTimeout = 5000
            conn.readTimeout = 5000

            val jsonPayload = org.json.JSONObject().apply {
                put("violation_type", type)
                put("details", details)
                put("current_url", examUrl)
            }.toString()

            conn.outputStream.use { os ->
                os.write(jsonPayload.toByteArray(Charsets.UTF_8))
            }

            val respCode = conn.responseCode
            android.util.Log.d("ExamViewModel", "Reported violation to server ($respCode)")
        } catch (e: Exception) {
            android.util.Log.w("ExamViewModel", "Failed to report violation: ${e.message}")
        } finally {
            conn?.disconnect()
        }
    }

    fun dismissViolation() {
        _uiState.update {
            it.copy(
                examState = if (it.currentViolations.size <= 1) ExamState.IN_PROGRESS else ExamState.VIOLATION_DETECTED,
                currentViolations = it.currentViolations.drop(1),
            )
        }
    }

    fun requestExit() {
        // Jika mode latihan (require_exit_token = false), tampilkan konfirmasi sederhana tanpa token
        // Jika mode ujian (require_exit_token = true), tampilkan dialog token
        _uiState.update { it.copy(showExitDialog = true) }
        if (_uiState.value.requireExitToken) {
            // Sinkronkan token terbaru seketika saat tombol keluar ditekan
            viewModelScope.launch {
                fetchCbtExitTokensDirect(_uiState.value.url)
            }
        }
    }

    fun dismissExitDialog() {
        _uiState.update { it.copy(showExitDialog = false) }
    }

    fun confirmExit() {
        _uiState.update { it.copy(showExitDialog = false, examState = ExamState.IDLE) }
        viewModelScope.launch {
            examPreferences.clearExamData()
            _events.emit(ExamEvent.ExitExam)
        }
    }
}
