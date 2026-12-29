package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.service.AutomationTapPoints
import com.example.service.InstalledAppItem
import com.example.ui.theme.AmberContainerDark
import com.example.ui.theme.HeroAccentMint
import com.example.ui.theme.HeroBackgroundDark
import com.example.ui.theme.PriorityOneColor
import com.example.ui.theme.PriorityThreeColor
import com.example.vision.SavedTemplate
import kotlin.math.roundToInt

/**
 * Tek ekranlı GERÇEK otomasyon HOME sayfası (simülasyon yok):
 * 1. Canlı adım/sayaçlar, Ekranı Hep Açık Tut, Oyunu Aç & Başlat, Baloncuk Kontrolü
 * 2. Gerekli izinler (Erişilebilirlik + Üstte Gösterme)
 * 3. Otomasyon ayarları (Oto Çark → Ücretsiz + Hedef Konum Kalibrasyonu)
 * 4. Cihazdaki gerçek oyun/uygulama seçici listesi
 */
@Composable
fun HomeScreen(
    engineEnabled: Boolean,
    accessibilityGranted: Boolean,
    overlayGranted: Boolean,
    bubbleActive: Boolean,
    autoClickWatchAd: Boolean,
    autoWheelFreeLoop: Boolean,
    keepScreenOn: Boolean,
    autoVisionX: Boolean,
    screenCaptureActive: Boolean,
    savedTemplates: List<SavedTemplate>,
    recentLogs: List<String>,
    tapPoints: AutomationTapPoints,
    wheelTapCount: Int,
    freeTapCount: Int,
    spinCycleCount: Int,
    adCycleCount: Int,
    simulationTapCount: Int,
    skippedCount: Int,
    currentStepLabel: String,
    liveStatus: String,
    installedApps: List<InstalledAppItem>,
    selectedPackages: Set<String>,
    searchQuery: String,
    isLoadingApps: Boolean,
    onToggleEngine: (Boolean) -> Unit,
    onToggleBubble: () -> Unit,
    onToggleScreenCapture: () -> Unit,
    onLaunchTargetGame: () -> Unit,
    onToggleAutoClickWatchAd: (Boolean) -> Unit,
    onToggleAutoWheelFreeLoop: (Boolean) -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onToggleAutoVisionX: (Boolean) -> Unit,
    onPickImageForCrop: () -> Unit,
    onCaptureLiveForCrop: () -> Unit,
    onDeleteTemplate: (String) -> Unit,
    onStartCalibration: () -> Unit,
    onResetTapPoints: () -> Unit,
    onOpenAccessibilitySettings: () -> Unit,
    onOpenOverlaySettings: () -> Unit,
    onSearchChange: (String) -> Unit,
    onToggleAppSelection: (String) -> Unit,
    onClearSelectedApps: () -> Unit,
    onRefreshApps: () -> Unit,
    modifier: Modifier = Modifier
) {
    val filteredApps = remember(installedApps, selectedPackages, searchQuery) {
        val q = searchQuery.trim().lowercase()
        installedApps
            .filter { app ->
                q.isEmpty() ||
                    app.label.lowercase().contains(q) ||
                    app.packageName.lowercase().contains(q)
            }
            .sortedWith(
                compareByDescending<InstalledAppItem> { it.packageName in selectedPackages }
                    .thenBy { it.label.lowercase() }
            )
    }

    val allPermissionsReady = accessibilityGranted && overlayGranted

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. HERO: Gerçek Ödüllü Oto-Tıklayıcı + Canlı Sayaçlar + Oyunu Aç & Başlat
        item(key = "home_hero") {
            HomeHeroCard(
                engineEnabled = engineEnabled,
                allPermissionsReady = allPermissionsReady,
                bubbleActive = bubbleActive,
                selectedCount = selectedPackages.size,
                wheelTapCount = wheelTapCount,
                freeTapCount = freeTapCount,
                spinCycleCount = spinCycleCount,
                adCycleCount = adCycleCount,
                simulationTapCount = simulationTapCount,
                skippedCount = skippedCount,
                currentStepLabel = currentStepLabel,
                liveStatus = liveStatus,
                onToggleEngine = onToggleEngine,
                onToggleBubble = onToggleBubble,
                onLaunchTargetGame = onLaunchTargetGame
            )
        }

        // 2. OTOMASYON & EKRANI HEP AÇIK TUT
        item(key = "home_automation_controls") {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Otomasyon Ayarları",
                        style = MaterialTheme.typography.titleMedium
                    )

                    SettingToggleRow(
                        icon = Icons.Rounded.WbSunny,
                        iconTint = PriorityThreeColor,
                        title = stringResource(R.string.keep_screen_on_title),
                        subtitle = stringResource(R.string.keep_screen_on_desc),
                        checked = keepScreenOn,
                        switchTag = "switch_keep_screen_on",
                        onCheckedChange = onToggleKeepScreenOn
                    )

                    SettingToggleRow(
                        icon = Icons.Rounded.Autorenew,
                        iconTint = PriorityOneColor,
                        title = stringResource(R.string.auto_wheel_free_title),
                        subtitle = stringResource(R.string.auto_wheel_free_desc),
                        checked = autoWheelFreeLoop,
                        switchTag = "switch_auto_wheel_free",
                        onCheckedChange = onToggleAutoWheelFreeLoop
                    )

                    SettingToggleRow(
                        icon = Icons.Rounded.Visibility,
                        iconTint = HeroAccentMint,
                        title = stringResource(R.string.auto_vision_x_title),
                        subtitle = stringResource(R.string.auto_vision_x_desc),
                        checked = autoVisionX,
                        switchTag = "switch_auto_vision_x",
                        onCheckedChange = onToggleAutoVisionX
                    )

                    // CANLI EKRAN KAYDI / TARAMA (MediaProjection Foreground Service)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (screenCaptureActive) {
                            PriorityOneColor.copy(alpha = 0.12f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        border = BorderStroke(
                            1.dp,
                            if (screenCaptureActive) PriorityOneColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background((if (screenCaptureActive) PriorityOneColor else MaterialTheme.colorScheme.primary).copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (screenCaptureActive) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff,
                                        contentDescription = null,
                                        tint = if (screenCaptureActive) PriorityOneColor else MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.screen_capture_title),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = stringResource(R.string.screen_capture_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Button(
                                onClick = onToggleScreenCapture,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("btn_toggle_screen_capture"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (screenCaptureActive) AmberContainerDark else PriorityOneColor,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = if (screenCaptureActive) Icons.Rounded.Stop else Icons.Rounded.Videocam,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = if (screenCaptureActive) {
                                        stringResource(R.string.btn_stop_screen_capture)
                                    } else {
                                        stringResource(R.string.btn_start_screen_capture)
                                    },
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    SettingToggleRow(
                        icon = Icons.Rounded.SkipNext,
                        iconTint = MaterialTheme.colorScheme.primary,
                        title = stringResource(R.string.opt_auto_watch_title),
                        subtitle = stringResource(R.string.opt_auto_watch_desc),
                        checked = autoClickWatchAd,
                        switchTag = "switch_auto_watch_ad",
                        onCheckedChange = onToggleAutoClickWatchAd
                    )

                    // EKRANDAN GÖRSEL KIRP (Çark / Ücretsiz / X şablonları)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, HeroAccentMint.copy(alpha = 0.4f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Crop,
                                    contentDescription = null,
                                    tint = HeroAccentMint,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.vision_crop_title),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = stringResource(R.string.vision_crop_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            if (savedTemplates.isNotEmpty()) {
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    items(savedTemplates, key = { it.id }) { tmpl ->
                                        val bmp = remember(tmpl.id, tmpl.preview) { tmpl.preview.asImageBitmap() }
                                        Surface(
                                            shape = RoundedCornerShape(12.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                            border = BorderStroke(1.dp, HeroAccentMint.copy(alpha = 0.35f))
                                        ) {
                                            Box(modifier = Modifier.padding(6.dp)) {
                                                Column(
                                                    horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Image(
                                                        bitmap = bmp,
                                                        contentDescription = tmpl.kind.label,
                                                        contentScale = ContentScale.Fit,
                                                        modifier = Modifier
                                                            .size(48.dp)
                                                            .clip(RoundedCornerShape(8.dp))
                                                            .background(Color.Black)
                                                    )
                                                    Text(
                                                        text = if (tmpl.isBuiltIn) {
                                                            "${tmpl.kind.label} · ${stringResource(R.string.tmpl_builtin_badge)}"
                                                        } else {
                                                            tmpl.kind.label
                                                        },
                                                        style = MaterialTheme.typography.labelSmall,
                                                        maxLines = 1
                                                    )
                                                }
                                                if (!tmpl.isBuiltIn) {
                                                    IconButton(
                                                        onClick = { onDeleteTemplate(tmpl.id) },
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .size(48.dp)
                                                            .testTag("btn_del_tmpl_${tmpl.id}")
                                                    ) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(18.dp)
                                                                .clip(CircleShape)
                                                                .background(Color(0xFFD32F2F)),
                                                            contentAlignment = Alignment.Center
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Rounded.Close,
                                                                contentDescription = "Şablonu sil",
                                                                tint = Color.White,
                                                                modifier = Modifier.size(12.dp)
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onPickImageForCrop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("btn_pick_gallery_crop"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.btn_pick_gallery_crop), maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = onCaptureLiveForCrop,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("btn_capture_live_crop"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(Icons.Rounded.Screenshot, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.btn_capture_live_crop), maxLines = 1)
                                }
                            }
                        }
                    }

                    // Hedef Noktalar Kalibrasyon Kartı (1 Çark / 2 Ücretsiz)
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MyLocation,
                                    contentDescription = null,
                                    tint = PriorityOneColor,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.tap_points_title),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                    Text(
                                        text = stringResource(R.string.tap_points_desc),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = "1 Çark: %${(tapPoints.wheelXRatio * 100).roundToInt()}, %${(tapPoints.wheelYRatio * 100).roundToInt()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                                Surface(
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                                ) {
                                    Text(
                                        text = "2 Ücretsiz: %${(tapPoints.freeXRatio * 100).roundToInt()}, %${(tapPoints.freeYRatio * 100).roundToInt()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = onStartCalibration,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("btn_calibrate_points"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.MyLocation,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.btn_calibrate_points),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                                OutlinedButton(
                                    onClick = onResetTapPoints,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("btn_reset_points"),
                                    shape = RoundedCornerShape(14.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.btn_reset_points),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2.5 CANLI TEŞHİS GÜNLÜĞÜ (neden bastı / basmadı hemen görünür)
        item(key = "home_diag_logs") {
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.diag_log_title),
                        style = MaterialTheme.typography.titleSmall
                    )
                    if (recentLogs.isEmpty()) {
                        Text(
                            text = stringResource(R.string.diag_log_empty),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        recentLogs.forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }

        // 3. İZİNLER
        item(key = "home_permissions") {
            Card(
                shape = RoundedCornerShape(22.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.home_permissions_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (allPermissionsReady) "Tüm izinler hazır" else "Çalışması için 2 izin gerekli",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (allPermissionsReady) PriorityOneColor else PriorityThreeColor
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = (if (allPermissionsReady) PriorityOneColor else PriorityThreeColor).copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = if (allPermissionsReady) "2 / 2" else "${(if (accessibilityGranted) 1 else 0) + (if (overlayGranted) 1 else 0)} / 2",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (allPermissionsReady) PriorityOneColor else PriorityThreeColor,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    PermissionRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = stringResource(R.string.perm_accessibility_title),
                        subtitle = stringResource(R.string.perm_accessibility_desc),
                        granted = accessibilityGranted,
                        buttonTag = "btn_perm_accessibility",
                        onClick = onOpenAccessibilitySettings
                    )

                    PermissionRow(
                        icon = Icons.Rounded.Layers,
                        title = stringResource(R.string.perm_overlay_title),
                        subtitle = stringResource(R.string.perm_overlay_desc),
                        granted = overlayGranted,
                        buttonTag = "btn_perm_overlay",
                        onClick = onOpenOverlaySettings
                    )
                }
            }
        }

        // 4. UYGULAMA SEÇİCİ BAŞLIK + ARAMA
        item(key = "home_apps_header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.home_apps_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                text = if (selectedPackages.isEmpty()) {
                                    stringResource(R.string.home_apps_none_selected)
                                } else {
                                    "${selectedPackages.size} uygulama seçili · sadece bunlarda çalışır"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selectedPackages.isEmpty()) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    PriorityOneColor
                                }
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selectedPackages.isNotEmpty()) {
                            TextButton(
                                onClick = onClearSelectedApps,
                                modifier = Modifier.testTag("btn_clear_apps")
                            ) {
                                Text("Temizle")
                            }
                        }
                        IconButton(
                            onClick = onRefreshApps,
                            modifier = Modifier.testTag("btn_refresh_apps")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Uygulamaları yenile"
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = onSearchChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_search_apps"),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    placeholder = { Text(stringResource(R.string.home_apps_search_hint)) },
                    leadingIcon = {
                        Icon(Icons.Rounded.Search, contentDescription = null)
                    },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { onSearchChange("") }) {
                                Icon(Icons.Rounded.Clear, contentDescription = "Aramayı temizle")
                            }
                        }
                    }
                )
            }
        }

        if (isLoadingApps) {
            item(key = "home_apps_loading") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp))
                }
            }
        } else if (filteredApps.isEmpty()) {
            item(key = "home_apps_empty") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = if (searchQuery.isBlank()) {
                                "Listelenecek uygulama bulunamadı."
                            } else {
                                "\"$searchQuery\" ile eşleşen uygulama yok."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            items(filteredApps, key = { it.packageName }) { app ->
                val isSelected = app.packageName in selectedPackages
                AppSelectionRow(
                    app = app,
                    selected = isSelected,
                    onToggle = { onToggleAppSelection(app.packageName) }
                )
            }
        }

        item(key = "home_version_footer") {
            Text(
                text = "Sürüm ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun HomeHeroCard(
    engineEnabled: Boolean,
    allPermissionsReady: Boolean,
    bubbleActive: Boolean,
    selectedCount: Int,
    wheelTapCount: Int,
    freeTapCount: Int,
    spinCycleCount: Int,
    adCycleCount: Int,
    simulationTapCount: Int,
    skippedCount: Int,
    currentStepLabel: String,
    liveStatus: String,
    onToggleEngine: (Boolean) -> Unit,
    onToggleBubble: () -> Unit,
    onLaunchTargetGame: () -> Unit
) {
    Card(
        shape = RoundedCornerShape(26.dp),
        colors = CardDefaults.cardColors(containerColor = HeroBackgroundDark),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.hero_shield_banner_1798392836520),
                contentDescription = stringResource(R.string.cd_hero_banner),
                contentScale = ContentScale.Crop,
                alpha = 0.22f,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                HeroBackgroundDark.copy(alpha = 0.65f),
                                HeroBackgroundDark.copy(alpha = 0.94f)
                            )
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .background(
                                    if (engineEnabled) HeroAccentMint.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.1f)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (engineEnabled) Icons.Rounded.SkipNext else Icons.Rounded.Shield,
                                contentDescription = stringResource(R.string.cd_shield_status),
                                tint = if (engineEnabled) HeroAccentMint else Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                        Column {
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = HeroAccentMint.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = stringResource(R.string.home_rewarded_only_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = HeroAccentMint,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = when {
                                    !engineEnabled -> "Duraklatıldı"
                                    !allPermissionsReady -> "İzin Bekleniyor"
                                    selectedCount == 0 -> "Oyun Seçin"
                                    else -> "Gerçek Oto-Aktif"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                color = Color.White
                            )
                        }
                    }

                    Switch(
                        checked = engineEnabled,
                        onCheckedChange = onToggleEngine,
                        modifier = Modifier.testTag("switch_engine_main")
                    )
                }

                // Canlı adım rozeti
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = HeroAccentMint.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, HeroAccentMint.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "${stringResource(R.string.home_live_step_prefix)} $currentStepLabel",
                        style = MaterialTheme.typography.labelMedium,
                        color = HeroAccentMint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                Text(
                    text = liveStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMiniStat(
                        label = stringResource(R.string.stat_wheel_taps),
                        value = "$wheelTapCount",
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniStat(
                        label = stringResource(R.string.stat_free_taps),
                        value = "$freeTapCount",
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniStat(
                        label = stringResource(R.string.stat_closed_x),
                        value = "$skippedCount",
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HeroMiniStat(
                        label = "Spin Döngüsü #",
                        value = "$spinCycleCount",
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniStat(
                        label = "Reklam Döngüsü #",
                        value = "$adCycleCount",
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniStat(
                        label = "Simülasyon Tıklaması",
                        value = "$simulationTapCount",
                        modifier = Modifier.weight(1f)
                    )
                }

                Button(
                    onClick = onLaunchTargetGame,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("btn_launch_target_game"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = HeroAccentMint,
                        contentColor = HeroBackgroundDark
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RocketLaunch,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.btn_launch_target_game),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedButton(
                    onClick = onToggleBubble,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("btn_toggle_bubble"),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        1.dp,
                        if (bubbleActive) AmberContainerDark else HeroAccentMint.copy(alpha = 0.55f)
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (bubbleActive) Color(0xFFFFD599) else HeroAccentMint
                    )
                ) {
                    Icon(
                        imageVector = if (bubbleActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (bubbleActive) {
                            stringResource(R.string.btn_stop_bubble)
                        } else {
                            stringResource(R.string.btn_start_bubble)
                        },
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BubbleChart,
                        contentDescription = null,
                        tint = HeroAccentMint.copy(alpha = 0.85f),
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = stringResource(R.string.home_bubble_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroMiniStat(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = Color.White.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = HeroAccentMint
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    checked: Boolean,
    switchTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                modifier = Modifier.testTag(switchTag)
            )
        }
    }
}

@Composable
private fun PermissionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    granted: Boolean,
    buttonTag: String,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = if (granted) BorderStroke(1.dp, PriorityOneColor.copy(alpha = 0.45f)) else null
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background((if (granted) PriorityOneColor else PriorityThreeColor).copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (granted) Icons.Rounded.CheckCircle else icon,
                    contentDescription = null,
                    tint = if (granted) PriorityOneColor else PriorityThreeColor,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (granted) {
                OutlinedButton(
                    onClick = onClick,
                    modifier = Modifier.testTag(buttonTag),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("Açık", style = MaterialTheme.typography.labelMedium, color = PriorityOneColor)
                }
            } else {
                FilledTonalButton(
                    onClick = onClick,
                    modifier = Modifier.testTag(buttonTag),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Text("İzin Ver", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

@Composable
private fun AppSelectionRow(
    app: InstalledAppItem,
    selected: Boolean,
    onToggle: () -> Unit
) {
    val iconBitmap = remember(app.packageName, app.icon) { app.icon?.asImageBitmap() }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onToggle)
            .testTag("app_item_${app.packageName}"),
        shape = RoundedCornerShape(16.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) {
                PriorityOneColor
            } else {
                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            }
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (iconBitmap != null) {
                Image(
                    bitmap = iconBitmap,
                    contentDescription = app.label,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp)),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Apps,
                        contentDescription = app.label,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = app.packageName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Checkbox(
                checked = selected,
                onCheckedChange = { onToggle() },
                colors = CheckboxDefaults.colors(checkedColor = PriorityOneColor)
            )
        }
    }
}
