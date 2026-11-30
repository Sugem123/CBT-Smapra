package com.smapra.exambro.presentation.exam

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.net.http.SslError
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JsResult
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.media.AudioManager
import androidx.compose.animation.expandVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.rotate
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smapra.exambro.security.SEBCompatibility
import com.smapra.exambro.security.SecurityViolation
import com.smapra.exambro.util.PlatformCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// PIN rahasia untuk teknisi/proktor keluar dari mode ujian
private const val PROCTOR_PIN = "131313"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ExamScreen(
    url: String,
    onExitExam: () -> Unit,
    viewModel: ExamViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val allowedDomains by viewModel.allowedDomains.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val activity = context as Activity
    var webView by remember { mutableStateOf<WebView?>(null) }

    // Secret exit: tap 5x di pojok kanan atas → PIN dialog
    var secretTapCount by remember { mutableStateOf(0) }
    var lastTapTime by remember { mutableStateOf(0L) }
    var showPinDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    // Dialog Keluar Siswa (Wajib Token Pengawas)
    var studentExitTokenInput by remember { mutableStateOf("") }
    var studentExitTokenError by remember { mutableStateOf(false) }
    var studentExitTokenErrorMsg by remember { mutableStateOf("Token keluar salah atau tidak berlaku!") }
    var isValidatingToken by remember { mutableStateOf(false) }

    // Indikator status koneksi error
    var showConnectionError by remember { mutableStateOf(false) }

    // Fullscreen custom view (image lightbox, video fullscreen) handler
    var customView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }

    // Status bar: waktu, tanggal & baterai
    var currentTime by remember {
        mutableStateOf(SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date()))
    }
    var currentDate by remember {
        mutableStateOf(SimpleDateFormat("EEE, dd MMM yyyy", Locale("id", "ID")).format(Date()))
    }
    var batteryPercentage by remember { mutableStateOf(100) }
    var isBatteryCharging by remember { mutableStateOf(false) }

    // Dropdown Settings: Kecerahan & Volume
    var showSettingsDrawer by remember { mutableStateOf(false) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }
    val maxVolume = remember { audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC) ?: 15 }
    var currentVolume by remember {
        mutableStateOf(audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC)?.toFloat() ?: 7f)
    }
    var currentBrightness by remember {
        val attrBrightness = activity.window.attributes.screenBrightness
        mutableStateOf(if (attrBrightness in 0.05f..1.0f) attrBrightness else 0.7f)
    }
    var currentTextZoom by remember { mutableStateOf(100) }

    LaunchedEffect(Unit) {
        while (true) {
            val now = Date()
            currentTime = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
            currentDate = SimpleDateFormat("EEE, dd MMM yyyy", Locale("id", "ID")).format(now)
            delay(10_000L) // perbarui setiap 10 detik
        }
    }

    // Keep-alive Moodle session: jalankan touch script setiap 4 menit
    LaunchedEffect(Unit) {
        while (true) {
            delay(4 * 60 * 1000L) // 4 menit
            webView?.evaluateJavascript(
                "(function() { if (window.M && window.M.cfg) { fetch(window.M.cfg.wwwroot + '/lib/ajax/service.php', { method: 'HEAD' }).catch(function(){}); } })();",
                null,
            )
        }
    }

    DisposableEffect(context) {
        val batteryReceiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                if (intent?.action == Intent.ACTION_BATTERY_CHANGED) {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level != -1 && scale != -1) {
                        batteryPercentage = (level * 100 / scale.toFloat()).toInt()
                    }
                    val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                    isBatteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                        status == BatteryManager.BATTERY_STATUS_FULL
                }
            }
        }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val initialIntent = context.registerReceiver(batteryReceiver, filter)
        initialIntent?.let { intent ->
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level != -1 && scale != -1) {
                batteryPercentage = (level * 100 / scale.toFloat()).toInt()
            }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            isBatteryCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
        }

        onDispose {
            try {
                context.unregisterReceiver(batteryReceiver)
            } catch (_: Exception) {}
        }
    }

    LaunchedEffect(url) {
        viewModel.initExam(url)
    }

    LaunchedEffect(Unit) {
        viewModel.startSecurityMonitoring(activity)
    }

    // Anti-sleep: keep screen on during exam
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    DisposableEffect(activity) {
        val mainActivity = activity as? com.smapra.exambro.presentation.MainActivity
        var focusLostJob: kotlinx.coroutines.Job? = null

        mainActivity?.setExamActive(true)
        mainActivity?.onFocusChangedListener = { hasFocus ->
            if (!hasFocus) {
                // Beri toleransi 3 detik agar native WebView dialog
                // (dropdown <select>, alert, confirm, prompt, date picker)
                // tidak memicu false alarm — dialog ini tetap bagian dari app
                focusLostJob?.cancel()
                focusLostJob = coroutineScope.launch {
                    delay(3000L)
                    // Cek ulang: jika activity sudah kembali focused, skip
                    if (activity.hasWindowFocus()) return@launch
                    viewModel.onAppPaused()
                }
            } else {
                // Fokus kembali — batalkan alarm
                focusLostJob?.cancel()
            }
        }

        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            focusLostJob?.cancel()
            mainActivity?.onFocusChangedListener = null
            mainActivity?.setExamActive(false)
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ExamEvent.ExitExam -> {
                    viewModel.stopSecurityMonitoring(activity)
                    webView?.destroy()
                    onExitExam()
                }
                is ExamEvent.ShowViolationAlert -> { /* handled by UI state */ }
            }
        }
    }

    // Security polling every 2 seconds
    LaunchedEffect(uiState.examState) {
        if (uiState.examState == ExamState.IN_PROGRESS || uiState.examState == ExamState.VIOLATION_DETECTED) {
            while (true) {
                delay(2_000L)
                // Safe multi-window/PiP check — returns false on API < 24/26
                val isMultiWindow = if (PlatformCompat.isApi24) activity.isInMultiWindowMode else false
                val isPip = if (PlatformCompat.isApi26) activity.isInPictureInPictureMode else false
                viewModel.performSecurityCheck(
                    activity = activity,
                    isInMultiWindowMode = isMultiWindow,
                    isInPipMode = isPip,
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.stopSecurityMonitoring(activity)
            webView?.destroy()
        }
    }

    BackHandler {
        val wv = webView
        if (wv != null && wv.canGoBack()) {
            val currentUrl = wv.url ?: ""
            // Jika di halaman utama atau sedang di lembar kuis (attempt.php),
            // tampilkan exit dialog konfirmasi agar siswa tidak kehilangan progres ujian secara tidak sengaja
            val isRootOrExamPage = currentUrl.contains("/my/") ||
                currentUrl.contains("/course/view.php") ||
                currentUrl.contains("/mod/quiz/view.php") ||
                currentUrl.contains("/mod/quiz/attempt.php") ||
                currentUrl.contains("/mod/quiz/summary.php") ||
                currentUrl.contains("/login/") ||
                (currentUrl.endsWith("/") && !currentUrl.contains("/mod/"))
            if (isRootOrExamPage) {
                viewModel.requestExit()
            } else {
                wv.goBack()
            }
        } else {
            viewModel.requestExit()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            factory = { ctx ->
                WebView.setWebContentsDebuggingEnabled(false) // JANGAN aktifkan di release — bisa dipakai bypass via chrome://inspect
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    filterTouchesWhenObscured = true

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = true
                        loadWithOverviewMode = true
                        useWideViewPort = true
                        builtInZoomControls = true
                        displayZoomControls = false
                        setSupportMultipleWindows(false)
                        javaScriptCanOpenWindowsAutomatically = false
                        allowFileAccess = false
                        allowContentAccess = false
                        mediaPlaybackRequiresUserGesture = true
                        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        userAgentString = SEBCompatibility.SEB_USER_AGENT
                        cacheMode = WebSettings.LOAD_DEFAULT
                        setSupportZoom(true)
                        textZoom = 100 // Kunci skala teks agar tidak dipengaruhi font size sistem HP
                        // Rendering optimization for older WebView
                        setRenderPriority(WebSettings.RenderPriority.HIGH)
                        setEnableSmoothTransition(true)
                    }

                    val cookieManager = CookieManager.getInstance()
                    cookieManager.setAcceptCookie(true)
                    if (PlatformCompat.isApi21) {
                        cookieManager.setAcceptThirdPartyCookies(this, true)
                    }

                    // Set WebViewClient dan WebChromeClient hanya SATU KALI di factory
                    webViewClient = createExamWebViewClient(
                        viewModel = viewModel,
                        getAllowedDomains = { allowedDomains },
                        primaryUrl = url,
                        onFatalError = { showConnectionError = true },
                        onClearError = { showConnectionError = false },
                    )

                    webChromeClient = createExamWebChromeClient(
                        viewModel = viewModel,
                        onShowCustomView = { view, callback ->
                            customView = view
                            customViewCallback = callback
                        },
                        onHideCustomView = {
                            // Hanya reset state Compose — JANGAN panggil onCustomViewHidden() di sini
                            // karena WebView engine sudah memanggilnya sendiri via onHideCustomView callback
                            customView = null
                            customViewCallback = null
                        },
                    )

                    setOnLongClickListener { true }
                    isHapticFeedbackEnabled = false
                    isLongClickable = false
                    keepScreenOn = true

                    loadUrl(url)
                    webView = this
                }
            },
            modifier = Modifier.fillMaxSize(),
            update = { _ ->
                // JANGAN re-assign webViewClient di sini!
                // Re-assigning client di update block membatalkan koneksi WebView yang sedang berlangsung.
            },
        )

        // Fullscreen Custom View Overlay (image lightbox, video fullscreen dari Moodle/WebView engine)
        // Tanpa handler ini, klik gambar soal di Moodle bisa membekukan layar terutama di Oppo/Vivo
        if (customView != null) {
            AndroidView(
                factory = { ctx ->
                    FrameLayout(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        // Pasang custom view ke container ini
                        customView?.let { cv ->
                            (cv.parent as? ViewGroup)?.removeView(cv)
                            addView(cv, ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            ))
                        }
                        // Ketuk di mana saja untuk keluar dari fullscreen
                        setOnClickListener {
                            customViewCallback?.onCustomViewHidden()
                            customView = null
                            customViewCallback = null
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )

            // Tombol tutup terapung (agar siswa tahu cara keluar dari gambar fullscreen)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                contentAlignment = Alignment.TopEnd,
            ) {
                Surface(
                    modifier = Modifier
                        .size(44.dp)
                        .clickable {
                            customViewCallback?.onCustomViewHidden()
                            customView = null
                            customViewCallback = null
                        },
                    shape = CircleShape,
                    color = Color(0xCC000000),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "✕",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            // Back handler untuk keluar dari custom view dengan tombol back
            BackHandler(enabled = true) {
                customViewCallback?.onCustomViewHidden()
                customView = null
                customViewCallback = null
            }
        }

        // Loading indicator
        AnimatedVisibility(
            visible = uiState.examState == ExamState.LOADING && !showConnectionError,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            LinearProgressIndicator(
                progress = { uiState.loadingProgress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
            )
        }

        // Overlay Koneksi Terputus (Compose Native — Tidak merusak DOM / URL asli WebView)
        AnimatedVisibility(
            visible = showConnectionError,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            ConnectionErrorOverlay(
                serverHost = remember(url) {
                    try {
                        android.net.Uri.parse(url).host ?: url
                    } catch (_: Exception) {
                        url
                    }
                },
                onRetry = {
                    showConnectionError = false
                    viewModel.onPageStarted(url)
                    webView?.loadUrl(url)
                },
            )
        }

        // Security violation overlay
        AnimatedVisibility(
            visible = uiState.examState == ExamState.VIOLATION_DETECTED,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            SecurityViolationOverlay(
                violations = uiState.currentViolations,
                onDismiss = viewModel::dismissViolation,
            )
        }

        // Exit confirmation dialog
        if (uiState.showExitDialog) {
            if (uiState.requireExitToken) {
                // ── MODE UJIAN: Wajib Token Pengawas ──
                AlertDialog(
                    onDismissRequest = {
                        if (!isValidatingToken) {
                            studentExitTokenInput = ""
                            studentExitTokenError = false
                            viewModel.dismissExitDialog()
                        }
                    },
                    title = { Text("Konfirmasi Keluar Ujian") },
                    text = {
                        Column {
                            Text(
                                text = "Untuk keluar dari mode ujian, masukkan Token Keluar yang diberikan oleh pengawas ruangan:",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            OutlinedTextField(
                                value = studentExitTokenInput,
                                onValueChange = {
                                    studentExitTokenInput = it.uppercase()
                                    studentExitTokenError = false
                                },
                                label = { Text("Token Keluar Ujian") },
                                placeholder = { Text("Minta ke pengawas") },
                                singleLine = true,
                                enabled = !isValidatingToken,
                                isError = studentExitTokenError,
                                supportingText = if (studentExitTokenError) {
                                    { Text(studentExitTokenErrorMsg, color = MaterialTheme.colorScheme.error) }
                                } else null,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (isValidatingToken) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    androidx.compose.material3.CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Memverifikasi token ke server...", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                val entered = studentExitTokenInput.trim().uppercase()
                                if (entered.isBlank()) {
                                    studentExitTokenError = true
                                    studentExitTokenErrorMsg = "Token tidak boleh kosong!"
                                    return@Button
                                }
                                isValidatingToken = true
                                studentExitTokenError = false
                                coroutineScope.launch {
                                    val isValid = viewModel.validateAndExit(entered)
                                    isValidatingToken = false
                                    if (isValid) {
                                        studentExitTokenInput = ""
                                        studentExitTokenError = false
                                        viewModel.confirmExit()
                                    } else {
                                        studentExitTokenError = true
                                        studentExitTokenErrorMsg = if (!uiState.pinSyncSuccess) {
                                            "Gagal terhubung ke server! Pastikan jaringan tersedia."
                                        } else {
                                            "Token keluar salah atau sudah kedaluwarsa!"
                                        }
                                    }
                                }
                            },
                            enabled = !isValidatingToken,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                            ),
                        ) {
                            Text("Keluar")
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                studentExitTokenInput = ""
                                studentExitTokenError = false
                                viewModel.dismissExitDialog()
                            },
                            enabled = !isValidatingToken,
                        ) {
                            Text("Batal")
                        }
                    },
                )
            } else {
                // ── MODE LATIHAN: Keluar Bebas Tanpa Token ──
                AlertDialog(
                    onDismissRequest = { viewModel.dismissExitDialog() },
                    title = { Text("Keluar Aplikasi?") },
                    text = {
                        Text(
                            text = "Anda akan keluar dari mode browser ujian. Lanjutkan?",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = { viewModel.confirmExit() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                            ),
                        ) {
                            Text("Ya, Keluar")
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { viewModel.dismissExitDialog() }) {
                            Text("Batal")
                        }
                    },
                )
            }
        }

        // ── SECRET EXIT TAP ZONE (POJOK KANAN ATAS) ──
        // Area tak terlihat 64x64 dp di pojok kanan atas: tap 5x cepat untuk membuka PIN Proktor
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(64.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    val now = System.currentTimeMillis()
                    if (now - lastTapTime > 3_000L) {
                        secretTapCount = 0
                    }
                    lastTapTime = now
                    secretTapCount++
                    if (secretTapCount >= 5) {
                        secretTapCount = 0
                        pinInput = ""
                        pinError = false
                        showPinDialog = true
                    }
                },
        )

        // ── TOP PANEL: PENGATURAN KECERAHAN & VOLUME (DROPDOWN) ──
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Tombol Toggle Kapsul Kecil
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { showSettingsDrawer = !showSettingsDrawer },
                shape = RoundedCornerShape(20.dp),
                color = Color(0xCC0F172A),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x33FFFFFF)),
                tonalElevation = 4.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = "Pengaturan",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = Color.White,
                    )
                    Icon(
                        imageVector = if (showSettingsDrawer) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }

            // Konten Panel Dropdown (Kecerahan & Volume)
            AnimatedVisibility(
                visible = showSettingsDrawer,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically(),
            ) {
                Card(
                    modifier = Modifier
                        .padding(top = 8.dp, start = 16.dp, end = 16.dp)
                        .fillMaxWidth(0.9f),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xF00F172A)),
                    elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x22FFFFFF)),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        // Slider Kecerahan
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "☀️ Kecerahan Layar",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${(currentBrightness * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFFBBF24),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = currentBrightness,
                            onValueChange = { newValue ->
                                currentBrightness = newValue
                                val lp = activity.window.attributes
                                lp.screenBrightness = newValue
                                activity.window.attributes = lp
                            },
                            valueRange = 0.05f..1.0f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFFFBBF24),
                                activeTrackColor = Color(0xFFFBBF24),
                                inactiveTrackColor = Color(0x33FFFFFF),
                            ),
                        )

                        // Slider Volume
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "🔊 Volume Media",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "${(currentVolume / maxVolume.coerceAtLeast(1).toFloat() * 100).toInt()}%",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF60A5FA),
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Slider(
                            value = currentVolume,
                            onValueChange = { newVol ->
                                currentVolume = newVol
                                audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, newVol.toInt(), 0)
                            },
                            valueRange = 0f..maxVolume.toFloat(),
                            colors = SliderDefaults.colors(
                                thumbColor = Color(0xFF60A5FA),
                                activeTrackColor = Color(0xFF60A5FA),
                                inactiveTrackColor = Color(0x33FFFFFF),
                            ),
                        )

                        // Kontrol Ukuran Teks Soal (Text Zoom)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "🔤 Ukuran Huruf Soal",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (currentTextZoom > 80) {
                                                currentTextZoom -= 10
                                                webView?.settings?.textZoom = currentTextZoom
                                            }
                                        },
                                    color = Color(0x33FFFFFF),
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = " A- ",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                }
                                Text(
                                    text = "$currentTextZoom%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFF34D399),
                                    fontWeight = FontWeight.Bold,
                                )
                                Surface(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (currentTextZoom < 140) {
                                                currentTextZoom += 10
                                                webView?.settings?.textZoom = currentTextZoom
                                            }
                                        },
                                    color = Color(0x33FFFFFF),
                                    shape = RoundedCornerShape(8.dp),
                                ) {
                                    Text(
                                        text = " A+ ",
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── BOTTOM FLOATING BAR: STATUS (KIRI) & REFRESH (KANAN) ──
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom,
        ) {
            // KIRI: Kotak Status 2 Tingkat (Atas: Jam & Baterai, Bawah: Tanggal)
            // Sekaligus Secret Tap Target 5x untuk PIN Proktor
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapTime > 3_000L) {
                            secretTapCount = 0
                        }
                        lastTapTime = now
                        secretTapCount++
                        if (secretTapCount >= 5) {
                            secretTapCount = 0
                            pinInput = ""
                            pinError = false
                            showPinDialog = true
                        }
                    },
                shape = RoundedCornerShape(14.dp),
                color = Color(0xD90F172A), // Dark translucent
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x2EFFFFFF)),
                tonalElevation = 6.dp,
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.Start,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    // Tingkat 1: Waktu & Baterai
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = currentTime,
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        )
                        Text(
                            text = "•",
                            color = Color.White.copy(alpha = 0.4f),
                            style = MaterialTheme.typography.labelSmall,
                        )
                        val batteryColor = when {
                            isBatteryCharging -> Color(0xFF4CAF50)
                            batteryPercentage <= 20 -> Color(0xFFFF5252)
                            batteryPercentage <= 40 -> Color(0xFFFFB74D)
                            else -> Color.White
                        }
                        Text(
                            text = if (isBatteryCharging) "⚡$batteryPercentage%" else "$batteryPercentage%",
                            color = batteryColor,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        )
                    }

                    // Tingkat 2: Tanggal
                    Text(
                        text = currentDate,
                        color = Color.White.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    )
                }
            }

            // KANAN: Tombol Refresh Cantik dengan Animasi Berputar Nyata
            val isRefreshing = uiState.examState == ExamState.LOADING
            val infiniteTransition = rememberInfiniteTransition(label = "refreshAnim")
            val rotateAngle by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 360f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 800, easing = LinearEasing),
                ),
                label = "rotateAngle",
            )

            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable {
                        showConnectionError = false
                        val cur = webView?.url
                        viewModel.onPageStarted(cur ?: url)
                        if (cur.isNullOrBlank() || cur == "about:blank" || cur.startsWith("data:")) {
                            webView?.loadUrl(url)
                        } else {
                            webView?.reload()
                        }
                    },
                shape = RoundedCornerShape(14.dp),
                color = Color(0xD90F172A),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x2EFFFFFF)),
                tonalElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Muat Ulang Halaman",
                        tint = if (isRefreshing) Color(0xFF93C5FD) else Color(0xFF60A5FA),
                        modifier = Modifier
                            .size(17.dp)
                            .rotate(if (isRefreshing) rotateAngle else 0f),
                    )
                    Text(
                        text = if (isRefreshing) "Memuat..." else "Refresh",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                    )
                }
            }
        }

        // PIN dialog for secret exit
        if (showPinDialog) {
            AlertDialog(
                onDismissRequest = {
                    showPinDialog = false
                    pinInput = ""
                    pinError = false
                },
                title = { Text("Akses Teknisi / Proktor") },
                text = {
                    Column {
                        Text("Masukkan PIN untuk keluar dari mode ujian.")
                        Spacer(modifier = Modifier.height(8.dp))

                        // Status sinkronisasi PIN dari server
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            val syncText = if (uiState.isSyncingPin) {
                                "Menyinkronkan..."
                            } else if (uiState.pinSyncSuccess && uiState.lastPinSyncTime > 0) {
                                val elapsed = (System.currentTimeMillis() - uiState.lastPinSyncTime) / 1000
                                if (elapsed < 60) "Tersinkron ${elapsed}d lalu"
                                else "Tersinkron ${elapsed / 60}m lalu"
                            } else {
                                "Belum tersinkron"
                            }
                            val syncColor = if (uiState.pinSyncSuccess) Color(0xFF22C55E) else Color(0xFFEF4444)

                            Text(
                                text = "● $syncText",
                                style = MaterialTheme.typography.labelSmall,
                                color = syncColor,
                            )

                            // Tombol refresh PIN manual
                            TextButton(
                                onClick = { viewModel.manualSyncPin() },
                                enabled = !uiState.isSyncingPin,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Refresh,
                                    contentDescription = "Sinkron PIN",
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Sync PIN", style = MaterialTheme.typography.labelSmall)
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        OutlinedTextField(
                            value = pinInput,
                            onValueChange = {
                                pinInput = it
                                pinError = false
                            },
                            label = { Text("PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            singleLine = true,
                            isError = pinError,
                            supportingText = if (pinError) {
                                { Text("PIN salah. Tekan Sync PIN jika baru diubah.", color = MaterialTheme.colorScheme.error) }
                            } else {
                                null
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            val activePin = uiState.proctorPin
                            if (pinInput == activePin || pinInput == PROCTOR_PIN) {
                                showPinDialog = false
                                pinInput = ""
                                viewModel.confirmExit()
                            } else {
                                pinError = true
                                // Auto-sync saat PIN salah — mungkin baru diubah di server
                                viewModel.manualSyncPin()
                            }
                        },
                    ) {
                        Text("Buka Kunci")
                    }
                },
                dismissButton = {
                    TextButton(onClick = {
                        showPinDialog = false
                        pinInput = ""
                        pinError = false
                    }) {
                        Text("Batal")
                    }
                },
            )
        }
    }
}

@Composable
private fun SecurityViolationOverlay(
    violations: List<SecurityViolation>,
    onDismiss: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.95f)),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(32.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface,
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(64.dp),
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Pelanggaran Keamanan",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.error,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(12.dp))

                violations.forEach { violation ->
                    Text(
                        text = "• ${violation.message}",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Harap tutup aplikasi yang melanggar untuk melanjutkan ujian.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("Tutup")
                }
            }
        }
    }
}

private const val TAG = "ExamWebView"

private fun createExamWebViewClient(
    viewModel: ExamViewModel,
    getAllowedDomains: () -> Set<String>,
    primaryUrl: String,
    onFatalError: () -> Unit,
    onClearError: () -> Unit,
): WebViewClient {
    var retryCount = 0

    return object : WebViewClient() {

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            super.onPageStarted(view, url, favicon)
            Log.d(TAG, "onPageStarted: $url")
            viewModel.onPageStarted(url)
            onClearError()
            retryCount = 0
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            Log.d(TAG, "onPageFinished: $url")
            viewModel.onPageFinished(url)
            onClearError()
            retryCount = 0
            view?.let {
                viewModel.onCanGoBackChanged(it.canGoBack())

                // Inject CSS/JS untuk mencegah freeze saat klik gambar soal di Moodle
                // Moodle Boost theme menggunakan lightbox/modal yang bisa membekukan layar
                // terutama pada Oppo/Vivo (ColorOS/FuntouchOS) karena overlay menutupi input
                it.evaluateJavascript("""
                    (function() {
                        // 1. Nonaktifkan Moodle image lightbox/modal yang bisa freeze
                        if (window.M && window.M.util && window.M.util.image_lightbox) {
                            window.M.util.image_lightbox = function() {};
                        }

                        // 2. Tambahkan CSS untuk membatasi ukuran gambar agar tidak fullscreen
                        var style = document.getElementById('smapra-img-fix');
                        if (!style) {
                            style = document.createElement('style');
                            style.id = 'smapra-img-fix';
                            style.textContent = [
                                '.modal-backdrop { display: none !important; }',
                                '.modal.show img { max-width: 95vw !important; max-height: 80vh !important; object-fit: contain !important; }',
                                '.moodle-dialogue-base .moodle-dialogue-lightbox { display: none !important; }',
                                '.que .formulation img { cursor: default !important; max-width: 100% !important; height: auto !important; }',
                                'img.img-responsive, img.img-fluid { pointer-events: auto !important; max-width: 100% !important; height: auto !important; }',
                            ].join('\n');
                            document.head.appendChild(style);
                        }

                        // 3. Intercept klik pada gambar soal — tampilkan inline zoom, bukan overlay
                        document.querySelectorAll('.que .formulation img, .que .qtext img').forEach(function(img) {
                            if (img.dataset.smapraHandled) return;
                            img.dataset.smapraHandled = 'true';

                            // Hapus link wrapper yang membuka gambar fullscreen
                            var parent = img.parentElement;
                            if (parent && parent.tagName === 'A' && parent.href && parent.href.match(/pluginfile\.php/)) {
                                parent.addEventListener('click', function(e) {
                                    e.preventDefault();
                                    e.stopPropagation();
                                    // Toggle zoom inline
                                    if (img.style.maxWidth === 'none') {
                                        img.style.maxWidth = '100%';
                                        img.style.transform = '';
                                    } else {
                                        img.style.maxWidth = 'none';
                                        img.style.transform = 'scale(1)';
                                    }
                                }, true);
                            }

                            // Juga tangani klik langsung pada gambar tanpa wrapper link
                            img.addEventListener('click', function(e) {
                                if (img.style.maxWidth === 'none') {
                                    img.style.maxWidth = '100%';
                                    img.style.transform = '';
                                } else {
                                    img.style.maxWidth = 'none';
                                    img.style.transform = 'scale(1)';
                                }
                            });
                        });
                    })();
                """.trimIndent(), null)
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val requestUrl = request?.url ?: return true
            val host = requestUrl.host.orEmpty().lowercase()
            val primaryHost = try {
                android.net.Uri.parse(primaryUrl).host.orEmpty().lowercase()
            } catch (_: Exception) { "" }

            // Selalu izinkan jika host sama dengan primaryHost (IP lokal maupun domain)
            if (host.isNotEmpty() && (host == primaryHost || host.endsWith(".$primaryHost"))) {
                Log.d(TAG, "Allowing primary host navigation to: $requestUrl")
                return false
            }

            val currentAllowed = getAllowedDomains()
            if (currentAllowed.isNotEmpty()) {
                val isAllowed = currentAllowed.any { domain ->
                    val d = domain.lowercase()
                    host == d || host.endsWith(".$d")
                }
                if (!isAllowed) {
                    Log.w(TAG, "Blocked navigation to $host (not in allowed domains)")
                    return true
                }
            }

            Log.d(TAG, "Allowing navigation to: $requestUrl")
            return false
        }

        override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
            Log.w(TAG, "SSL error: ${error?.primaryError} url=${error?.url}")
            // Allow self-signed certs common on school CBT servers
            handler?.proceed()
        }

        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
            val errorCode = error?.errorCode ?: 0
            val desc = error?.description?.toString() ?: ""
            val isMainFrame = request?.isForMainFrame == true
            Log.e(TAG, "WebView error: code=$errorCode desc=$desc isMainFrame=$isMainFrame url=${request?.url}")
            super.onReceivedError(view, request, error)

            // Hanya proses jika kegagalan terjadi pada dokumen utama (Main Frame)
            if (isMainFrame) {
                // Abaikan error abort (-1 / ERR_ABORTED) yang normal saat perpindahan halaman
                if (errorCode == -1 || desc.contains("ERR_ABORTED", ignoreCase = true)) {
                    return
                }

                val isConnectionError = errorCode == WebViewClient.ERROR_CONNECT ||
                    errorCode == WebViewClient.ERROR_HOST_LOOKUP ||
                    errorCode == WebViewClient.ERROR_TIMEOUT ||
                    errorCode == WebViewClient.ERROR_FAILED_SSL_HANDSHAKE

                if (isConnectionError) {
                    // Coba auto-retry hingga 2x dengan jeda 1.2 detik (menangani Wi-Fi/DNS yang baru pemanasan)
                    if (retryCount < 2) {
                        retryCount++
                        Log.d(TAG, "Connection hiccup, auto-retrying ($retryCount/2) to $primaryUrl...")
                        view?.postDelayed({
                            view.loadUrl(primaryUrl)
                        }, 1200L)
                    } else {
                        // Jika 2x retry tetap gagal, tampilkan overlay Compose (tanpa merusak DOM / URL asli WebView)
                        onFatalError()
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectionErrorOverlay(
    serverHost: String,
    onRetry: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xE60F172A))
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(0.92f),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
            elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Color(0x33EF4444)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    modifier = Modifier.size(60.dp),
                    shape = CircleShape,
                    color = Color(0x33EF4444),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Warning,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(32.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Koneksi ke Server Terputus",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                    textAlign = TextAlign.Center,
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Tidak dapat terhubung ke server CBT ($serverHost).\nPastikan Wi-Fi sekolah aktif dan stabil, lalu coba hubungkan kembali.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFF94A3B8),
                    textAlign = TextAlign.Center,
                    lineHeight = 18.sp,
                )

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = onRetry,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Coba Hubungkan Lagi",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
        }
    }
}

private fun createExamWebChromeClient(
    viewModel: ExamViewModel,
    onShowCustomView: (View, WebChromeClient.CustomViewCallback) -> Unit,
    onHideCustomView: () -> Unit,
): WebChromeClient {
    return object : WebChromeClient() {

        override fun onProgressChanged(view: WebView?, newProgress: Int) {
            super.onProgressChanged(view, newProgress)
            viewModel.onProgressChanged(newProgress)
        }

        // ── Fullscreen Custom View Handler (KRITIS untuk gambar soal Moodle) ──
        // Tanpa handler ini, klik gambar di Moodle bisa membekukan layar
        // terutama pada Oppo/Vivo (ColorOS/FuntouchOS) karena custom view
        // menutupi seluruh layar tanpa tombol keluar.
        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
            Log.d(TAG, "onShowCustomView: ${view?.javaClass?.simpleName}")
            if (view != null && callback != null) {
                onShowCustomView(view, callback)
            } else {
                callback?.onCustomViewHidden()
            }
        }

        override fun onHideCustomView() {
            Log.d(TAG, "onHideCustomView")
            onHideCustomView()
        }

        // Blokir pemanggilan file chooser / upload dokumen untuk mencegah celah kecurangan
        override fun onShowFileChooser(
            webView: WebView?,
            filePathCallback: android.webkit.ValueCallback<Array<android.net.Uri>>?,
            fileChooserParams: FileChooserParams?,
        ): Boolean {
            filePathCallback?.onReceiveValue(null) // Batalkan langsung
            Log.w(TAG, "File chooser blocked by security policy")
            return true // handled, jangan biarkan sistem membuka file manager
        }

        override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
            Log.d(TAG, "JS Console [${consoleMessage?.messageLevel()}]: ${consoleMessage?.message()} at ${consoleMessage?.sourceId()}:${consoleMessage?.lineNumber()}")
            return true
        }

        override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
            return false
        }

        override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
            return false
        }
    }
}
