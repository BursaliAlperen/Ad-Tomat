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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BubbleChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Stop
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
import com.example.R
import com.example.service.InstalledAppItem
import com.example.ui.theme.AmberContainerDark
import com.example.ui.theme.HeroAccentMint
import com.example.ui.theme.HeroBackgroundDark
import com.example.ui.theme.PriorityOneColor
import com.example.ui.theme.PriorityThreeColor

/**
 * Tek ekranlı sade HOME sayfası:
 * 1. Sadece Ödüllü Reklam Geçici canlı durum + Mobizen tarzı baloncuk başlat/kapat
 * 2. Gerekli izinler (Erişilebilirlik + Üstte Gösterme)
 * 3. Cihazdaki gerçek uygulamaları seçme listesi
 */
@Composable
fun HomeScreen(
    engineEnabled: Boolean,
    accessibilityGranted: Boolean,
    overlayGranted: Boolean,
    bubbleActive: Boolean,
    autoClickWatchAd: Boolean,
    skippedCount: Int,
    liveStatus: String,
    installedApps: List<InstalledAppItem>,
    selectedPackages: Set<String>,
    searchQuery: String,
    isLoadingApps: Boolean,
    onToggleEngine: (Boolean) -> Unit,
    onToggleBubble: () -> Unit,
    onToggleAutoClickWatchAd: (Boolean) -> Unit,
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
        // 1. HERO: Sadece Ödüllü Reklam Otomasyonu + Baloncuk Kontrolü
        item(key = "home_hero") {
            HomeHeroCard(
                engineEnabled = engineEnabled,
                allPermissionsReady = allPermissionsReady,
                bubbleActive = bubbleActive,
                selectedCount = selectedPackages.size,
                skippedCount = skippedCount,
                liveStatus = liveStatus,
                onToggleEngine = onToggleEngine,
                onToggleBubble = onToggleBubble
            )
        }

        // 2. İZİNLER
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

                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = stringResource(R.string.opt_auto_watch_title),
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = stringResource(R.string.opt_auto_watch_desc),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = autoClickWatchAd,
                                onCheckedChange = onToggleAutoClickWatchAd,
                                modifier = Modifier.testTag("switch_auto_watch_ad")
                            )
                        }
                    }
                }
            }
        }

        // 3. UYGULAMA SEÇİCİ BAŞLIK + ARAMA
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
    }
}

@Composable
private fun HomeHeroCard(
    engineEnabled: Boolean,
    allPermissionsReady: Boolean,
    bubbleActive: Boolean,
    selectedCount: Int,
    skippedCount: Int,
    liveStatus: String,
    onToggleEngine: (Boolean) -> Unit,
    onToggleBubble: () -> Unit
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
                verticalArrangement = Arrangement.spacedBy(14.dp)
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
                                    selectedCount == 0 -> "Uygulama Seçin"
                                    else -> "Koruma Hazır"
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

                Text(
                    text = liveStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.82f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HeroMiniStat(
                        label = "Seçili",
                        value = "$selectedCount",
                        modifier = Modifier.weight(1f)
                    )
                    HeroMiniStat(
                        label = "Geçilen Ödüllü",
                        value = "$skippedCount",
                        modifier = Modifier.weight(1f)
                    )
                }

                Button(
                    onClick = onToggleBubble,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("btn_toggle_bubble"),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (bubbleActive) AmberContainerDark else HeroAccentMint,
                        contentColor = if (bubbleActive) Color.White else HeroBackgroundDark
                    )
                ) {
                    Icon(
                        imageVector = if (bubbleActive) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (bubbleActive) {
                            stringResource(R.string.btn_stop_bubble)
                        } else {
                            stringResource(R.string.btn_start_bubble)
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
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
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.68f)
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
