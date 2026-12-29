package com.example

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.WindowManager
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.service.AutoAdCloserService
import com.example.service.FloatingBubbleService
import com.example.service.InstalledAppItem
import com.example.service.ScreenCaptureService
import com.example.service.TargetAppStore
import com.example.ui.HomeScreen
import com.example.ui.MobizenPreviewBubble
import com.example.ui.TemplateCropScreen
import com.example.ui.theme.ReklamKapaticiTheme
import com.example.vision.TemplateStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ReklamKapaticiTheme {
                RewardedHomeApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RewardedHomeApp() {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val serviceRunning by AutoAdCloserService.isRunning.collectAsStateWithLifecycle()
    val engineEnabled by AutoAdCloserService.engineEnabled.collectAsStateWithLifecycle()
    val skippedCount by AutoAdCloserService.skippedCount.collectAsStateWithLifecycle()
    val wheelTapCount by AutoAdCloserService.wheelTapCount.collectAsStateWithLifecycle()
    val freeTapCount by AutoAdCloserService.freeTapCount.collectAsStateWithLifecycle()
    val spinCycleCount by AutoAdCloserService.spinCycleCount.collectAsStateWithLifecycle()
    val adCycleCount by AutoAdCloserService.adCycleCount.collectAsStateWithLifecycle()
    val simulationTapCount by AutoAdCloserService.simulationTapCount.collectAsStateWithLifecycle()
    val currentStepLabel by AutoAdCloserService.currentStepLabel.collectAsStateWithLifecycle()
    val liveStatus by AutoAdCloserService.lastStatus.collectAsStateWithLifecycle()
    val recentLogs by AutoAdCloserService.recentLogs.collectAsStateWithLifecycle()
    val tapPoints by AutoAdCloserService.tapPoints.collectAsStateWithLifecycle()
    val systemBubbleRunning by FloatingBubbleService.isRunning.collectAsStateWithLifecycle()
    val screenCaptureActive by ScreenCaptureService.isCapturing.collectAsStateWithLifecycle()

    val savedTemplates by TemplateStorage.templates.collectAsStateWithLifecycle()
    val pendingCropBitmap by TemplateStorage.pendingCropBitmap.collectAsStateWithLifecycle()

    var accessibilityGranted by remember { mutableStateOf(isSystemAccessibilityEnabledForPackage(context)) }
    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var showPreviewBubble by remember { mutableStateOf(false) }

    var installedApps by remember { mutableStateOf<List<InstalledAppItem>>(emptyList()) }
    var isLoadingApps by remember { mutableStateOf(true) }
    var selectedPackages by remember { mutableStateOf(TargetAppStore.loadSelectedPackages(context)) }
    var autoClickWatchAd by remember { mutableStateOf(TargetAppStore.loadAutoClickWatchAd(context)) }
    var autoWheelFreeLoop by remember { mutableStateOf(TargetAppStore.loadAutoWheelFreeLoop(context)) }
    var keepScreenOn by remember { mutableStateOf(TargetAppStore.loadKeepScreenOn(context)) }
    var autoVisionX by remember { mutableStateOf(TargetAppStore.loadAutoVisionX(context)) }
    var searchQuery by remember { mutableStateOf("") }

    // İzin gerektirmeyen Android Photo Picker (Galeriden ekran görüntüsü kırpmak için)
    val galleryPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val bmp = withContext(Dispatchers.IO) { decodeBitmapFromUri(context, uri) }
                if (bmp != null) {
                    TemplateStorage.setPendingCropBitmap(bmp)
                } else {
                    snackbarHostState.showSnackbar("Görsel okunamadı, başka bir ekran görüntüsü deneyin.")
                }
            }
        }
    }

    // Gerçek MediaProjection (Canlı Ekran Kaydı / Tarama) izin istemi
    val mediaProjectionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val svcIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_START
                putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenCaptureService.EXTRA_DATA_INTENT, data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svcIntent)
            } else {
                context.startService(svcIntent)
            }
            scope.launch {
                snackbarHostState.showSnackbar("Canlı ekran tarama başladı! Oyun ve reklamlarda X otomatik aranacak.")
            }
        } else {
            scope.launch {
                snackbarHostState.showSnackbar("Ekran kaydı izni verilmedi.")
            }
        }
    }

    val requestStartMediaProjection = {
        val mgr = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mgr != null) {
            runCatching { mediaProjectionLauncher.launch(mgr.createScreenCaptureIntent()) }
        }
        Unit
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        // İzin verilsin veya verilmesin MediaProjection akışını devam ettir
        requestStartMediaProjection()
    }

    val toggleScreenCapture = {
        if (screenCaptureActive) {
            context.startService(Intent(context, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_STOP
            })
            scope.launch { snackbarHostState.showSnackbar("Canlı ekran tarama durduruldu.") }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            requestStartMediaProjection()
        }
        Unit
    }

    fun reloadPermissions() {
        accessibilityGranted = isSystemAccessibilityEnabledForPackage(context) || serviceRunning
        overlayGranted = Settings.canDrawOverlays(context)
    }

    fun reloadApps() {
        scope.launch {
            isLoadingApps = true
            val apps = withContext(Dispatchers.IO) { TargetAppStore.queryLaunchableApps(context) }
            installedApps = apps
            isLoadingApps = false
            if (selectedPackages.isEmpty()) {
                val autoBlobs = withContext(Dispatchers.IO) {
                    TargetAppStore.autoSelectBlobsIfInstalled(context, apps)
                }
                if (autoBlobs != null) {
                    val autoSet = setOf(autoBlobs)
                    selectedPackages = autoSet
                    AutoAdCloserService.setSelectedPackages(autoSet)
                    snackbarHostState.showSnackbar("Blobs otomatik seçildi ($autoBlobs)")
                }
            }
        }
    }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        reloadPermissions()
        AutoAdCloserService.setTapPoints(TargetAppStore.loadTapPoints(context))
    }

    LaunchedEffect(Unit) {
        TemplateStorage.ensureLoaded(context)
        AutoAdCloserService.setSelectedPackages(selectedPackages)
        AutoAdCloserService.setAutoClickWatchAd(autoClickWatchAd)
        AutoAdCloserService.setAutoWheelFreeLoop(autoWheelFreeLoop)
        AutoAdCloserService.setKeepScreenOn(keepScreenOn)
        AutoAdCloserService.setAutoVisionX(autoVisionX)
        AutoAdCloserService.setTapPoints(TargetAppStore.loadTapPoints(context))
        reloadPermissions()
        reloadApps()
    }

    LaunchedEffect(keepScreenOn, activity) {
        if (keepScreenOn) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(systemBubbleRunning) {
        if (systemBubbleRunning) {
            showPreviewBubble = false
        }
    }

    val openAccessibilitySettings = {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
        Unit
    }

    val openOverlaySettings = {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
        Unit
    }

    val launchRealApp: (String) -> Unit = { pkg ->
        val launchIntent = context.packageManager.getLaunchIntentForPackage(pkg)?.apply {
            addFlags(
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        if (launchIntent != null) {
            runCatching { context.startActivity(launchIntent) }
        } else {
            scope.launch { snackbarHostState.showSnackbar("Uygulama açılamadı: $pkg") }
        }
    }

    val startBubbleIfPermitted: () -> Boolean = {
        val hasOverlay = Settings.canDrawOverlays(context)
        overlayGranted = hasOverlay
        if (hasOverlay) {
            val started = runCatching {
                context.startService(Intent(context, FloatingBubbleService::class.java))
            }.isSuccess
            if (started) showPreviewBubble = false
            started
        } else {
            false
        }
    }

    val toggleBubble = {
        val hasOverlay = Settings.canDrawOverlays(context)
        overlayGranted = hasOverlay
        if (systemBubbleRunning) {
            context.stopService(Intent(context, FloatingBubbleService::class.java))
            scope.launch { snackbarHostState.showSnackbar("Baloncuk kapatıldı.") }
        } else if (hasOverlay) {
            if (startBubbleIfPermitted()) {
                scope.launch {
                    snackbarHostState.showSnackbar("Baloncuk açıldı · Uzun basarak oyun/reklam kırpabilirsiniz.")
                }
            }
        } else {
            showPreviewBubble = !showPreviewBubble
            scope.launch {
                snackbarHostState.showSnackbar(
                    if (showPreviewBubble) {
                        "Önizleme baloncuk açık. Oyunlarda görmek için 'Üstte Gösterme' iznini verin."
                    } else {
                        "Önizleme baloncuk kapatıldı."
                    }
                )
            }
            openOverlaySettings()
        }
        Unit
    }

    val startCalibration = {
        val hasOverlay = Settings.canDrawOverlays(context)
        overlayGranted = hasOverlay
        if (!hasOverlay) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.overlay_required_for_calibration))
            }
            openOverlaySettings()
        } else {
            runCatching {
                val intent = Intent(context, FloatingBubbleService::class.java).apply {
                    action = FloatingBubbleService.ACTION_START_CALIBRATION
                }
                context.startService(intent)
            }
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.calibration_hint_toast))
            }
            selectedPackages.firstOrNull()?.let { launchRealApp(it) }
        }
        Unit
    }

    val launchTargetGameAndStart = {
        val targetPkg = selectedPackages.firstOrNull()
        if (targetPkg == null) {
            scope.launch {
                snackbarHostState.showSnackbar(context.getString(R.string.select_game_first_toast))
            }
        } else {
            AutoAdCloserService.setSelectedPackages(selectedPackages)
            AutoAdCloserService.setAutoClickWatchAd(autoClickWatchAd)
            AutoAdCloserService.setAutoWheelFreeLoop(autoWheelFreeLoop)
            AutoAdCloserService.setKeepScreenOn(keepScreenOn)
            AutoAdCloserService.setAutoVisionX(autoVisionX)
            AutoAdCloserService.setEngineEnabled(true)

            val bubbleOk = startBubbleIfPermitted()
            if (!accessibilityGranted) {
                scope.launch {
                    snackbarHostState.showSnackbar("Oto-tıklama için Erişilebilirlik iznini açın.")
                }
            } else if (!bubbleOk) {
                scope.launch {
                    snackbarHostState.showSnackbar("Ekranı açık tutmak için Üstte Gösterme iznini verin.")
                }
            }
            launchRealApp(targetPkg)
        }
        Unit
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentAlignment = Alignment.TopCenter
            ) {
                HomeScreen(
                    engineEnabled = engineEnabled,
                    accessibilityGranted = accessibilityGranted,
                    overlayGranted = overlayGranted,
                    bubbleActive = systemBubbleRunning || showPreviewBubble,
                    autoClickWatchAd = autoClickWatchAd,
                    autoWheelFreeLoop = autoWheelFreeLoop,
                    keepScreenOn = keepScreenOn,
                    autoVisionX = autoVisionX,
                    screenCaptureActive = screenCaptureActive,
                    savedTemplates = savedTemplates,
                    recentLogs = recentLogs,
                    tapPoints = tapPoints,
                    wheelTapCount = wheelTapCount,
                    freeTapCount = freeTapCount,
                    spinCycleCount = spinCycleCount,
                    adCycleCount = adCycleCount,
                    simulationTapCount = simulationTapCount,
                    skippedCount = skippedCount,
                    currentStepLabel = currentStepLabel,
                    liveStatus = liveStatus,
                    installedApps = installedApps,
                    selectedPackages = selectedPackages,
                    searchQuery = searchQuery,
                    isLoadingApps = isLoadingApps,
                    onToggleEngine = { AutoAdCloserService.setEngineEnabled(it) },
                    onToggleBubble = toggleBubble,
                    onToggleScreenCapture = toggleScreenCapture,
                    onLaunchTargetGame = launchTargetGameAndStart,
                    onToggleAutoClickWatchAd = { enabled ->
                        autoClickWatchAd = enabled
                        TargetAppStore.saveAutoClickWatchAd(context, enabled)
                        AutoAdCloserService.setAutoClickWatchAd(enabled)
                    },
                    onToggleAutoWheelFreeLoop = { enabled ->
                        autoWheelFreeLoop = enabled
                        TargetAppStore.saveAutoWheelFreeLoop(context, enabled)
                        AutoAdCloserService.setAutoWheelFreeLoop(enabled)
                    },
                    onToggleKeepScreenOn = { enabled ->
                        keepScreenOn = enabled
                        TargetAppStore.saveKeepScreenOn(context, enabled)
                        AutoAdCloserService.setKeepScreenOn(enabled)
                    },
                    onToggleAutoVisionX = { enabled ->
                        autoVisionX = enabled
                        TargetAppStore.saveAutoVisionX(context, enabled)
                        AutoAdCloserService.setAutoVisionX(enabled)
                    },
                    onPickImageForCrop = {
                        galleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    onCaptureLiveForCrop = {
                        if (!serviceRunning) {
                            scope.launch {
                                snackbarHostState.showSnackbar("Canlı yakalama için Erişilebilirlik iznini açın veya Galeriden Kırp kullanın.")
                            }
                        } else {
                            AutoAdCloserService.captureScreenAndOpenCrop { ok ->
                                if (!ok) {
                                    scope.launch {
                                        snackbarHostState.showSnackbar("Canlı ekran alınamadı (Android 11+ gerekir).")
                                    }
                                }
                            }
                        }
                    },
                    onDeleteTemplate = { id ->
                        TemplateStorage.deleteTemplate(context, id)
                    },
                    onStartCalibration = startCalibration,
                    onResetTapPoints = {
                        val defaults = TargetAppStore.resetTapPoints(context)
                        AutoAdCloserService.setTapPoints(defaults)
                        scope.launch {
                            snackbarHostState.showSnackbar("Hedef noktalar Blobs varsayılanlarına sıfırlandı.")
                        }
                    },
                    onOpenAccessibilitySettings = openAccessibilitySettings,
                    onOpenOverlaySettings = openOverlaySettings,
                    onSearchChange = { searchQuery = it },
                    onToggleAppSelection = { pkg ->
                        val next = if (pkg in selectedPackages) selectedPackages - pkg else selectedPackages + pkg
                        selectedPackages = next
                        TargetAppStore.markUserModifiedSelection(context, true)
                        TargetAppStore.saveSelectedPackages(context, next)
                        AutoAdCloserService.setSelectedPackages(next)
                    },
                    onClearSelectedApps = {
                        selectedPackages = emptySet()
                        TargetAppStore.markUserModifiedSelection(context, true)
                        TargetAppStore.saveSelectedPackages(context, emptySet())
                        AutoAdCloserService.setSelectedPackages(emptySet())
                    },
                    onRefreshApps = { reloadApps() },
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 720.dp)
                )
            }
        }

        // Tam ekran şablon kırpma editörü (canlı yakalama veya galeriden seçilen görsel)
        val cropBmp = pendingCropBitmap
        if (cropBmp != null) {
            TemplateCropScreen(
                sourceBitmap = cropBmp,
                onSave = { kind, cropped, srcW, srcH ->
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) {
                            TemplateStorage.saveCroppedTemplate(context, kind, cropped, srcW, srcH)
                        }
                        TemplateStorage.setPendingCropBitmap(null)
                        if (saved != null) {
                            AutoAdCloserService.pushLog("${kind.label} şablonu kaydedildi (${cropped.width}×${cropped.height})")
                            snackbarHostState.showSnackbar("${kind.label} şablonu kaydedildi! Ekranda görünce oto tıklayacak.")
                        } else {
                            snackbarHostState.showSnackbar("Şablon kaydedilemedi.")
                        }
                    }
                },
                onCancel = {
                    TemplateStorage.setPendingCropBitmap(null)
                }
            )
        }

        // Üstte gösterme izni verilmemişse uygulama içi önizleme baloncuğu
        MobizenPreviewBubble(
            visible = showPreviewBubble && !systemBubbleRunning && cropBmp == null,
            engineEnabled = engineEnabled,
            onToggleEnabled = {
                val next = !engineEnabled
                AutoAdCloserService.setEngineEnabled(next)
                scope.launch {
                    snackbarHostState.showSnackbar(
                        if (next) "Ödüllü oto-geçme aktif." else "Ödüllü oto-geçme duraklatıldı."
                    )
                }
            },
            onDismiss = {
                showPreviewBubble = false
                scope.launch { snackbarHostState.showSnackbar("Baloncuk kapatıldı.") }
            }
        )
    }
}

private fun decodeBitmapFromUri(context: Context, uri: Uri): android.graphics.Bitmap? {
    return runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.isMutableRequired = false
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
        }
    }.getOrNull()
}

private fun isSystemAccessibilityEnabledForPackage(context: Context): Boolean {
    return runCatching {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val component = splitter.next()
            if (component.startsWith("${context.packageName}/", ignoreCase = true)) {
                return true
            }
        }
        false
    }.getOrDefault(false)
}
