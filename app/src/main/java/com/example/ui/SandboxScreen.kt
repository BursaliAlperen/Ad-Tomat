package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.ExitToApp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Route
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.detector.AdScenario
import com.example.detector.ClosePriority
import com.example.detector.UiNode
import com.example.ui.theme.DebounceColor
import com.example.ui.theme.PriorityOneColor
import com.example.ui.theme.PriorityThreeColor
import com.example.ui.theme.PriorityTwoColor

@Composable
fun SandboxScreen(
    state: MainUiState,
    onSelectScenario: (AdScenario) -> Unit,
    onLaunchScenario: (AdScenario) -> Unit,
    onRunRedirectTest: () -> Unit,
    onSimulateUserExit: () -> Unit,
    onRunOcrFallbackTest: () -> Unit,
    onRunAntiLoopTest: () -> Unit,
    onToggleTeachMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Smart Engine Laboratuvarı",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Yönlendirme kurtarma, kullanıcı çıkışı Grace Period, boş ağaç OCR yedek katmanı ve anti-loop throttle mekanizmalarını tek dokunuşla test edin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onRunRedirectTest,
                            modifier = Modifier.weight(1f).testTag("run_redirect_test_button")
                        ) {
                            Icon(Icons.Rounded.Route, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Redirect", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = onSimulateUserExit,
                            modifier = Modifier.weight(1f).testTag("run_user_exit_test_button")
                        ) {
                            Icon(Icons.Rounded.ExitToApp, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Çıkış 15s", maxLines = 1)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        FilledTonalButton(
                            onClick = onRunOcrFallbackTest,
                            modifier = Modifier.weight(1f).testTag("run_ocr_test_button")
                        ) {
                            Icon(Icons.Rounded.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("OCR Yedek", maxLines = 1)
                        }
                        FilledTonalButton(
                            onClick = onRunAntiLoopTest,
                            modifier = Modifier.weight(1f).testTag("run_antiloop_test_button")
                        ) {
                            Icon(Icons.Rounded.Speed, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Anti-Loop", maxLines = 1)
                        }
                    }

                    Button(
                        onClick = onToggleTeachMode,
                        modifier = Modifier.fillMaxWidth().testTag("toggle_teach_mode_button")
                    ) {
                        Icon(Icons.Rounded.School, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (state.teachModeActive) "Öğretme Modu Açık (Kapat)" else "Öğretme Modunu Başlat")
                    }
                }
            }
        }

        item {
            Text(
                text = "Reklam Senaryoları",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        items(AdScenario.entries, key = { it.windowSignature }) { scenario ->
            ScenarioCard(
                scenario = scenario,
                isSelected = scenario == state.inspectedScenario,
                onSelect = { onSelectScenario(scenario) },
                onLaunch = { onLaunchScenario(scenario) }
            )
        }

        item {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.AccountTree, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(
                    text = stringResource(R.string.section_inspector),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        item {
            NodeTreeInspectorCard(
                root = state.inspectedRoot,
                scenarioTitle = state.inspectedScenario.title,
                matchedNodeId = state.lastMatchedNodeId,
                matchedMarker = state.lastMatchedMarker
            )
        }
    }
}

@Composable
private fun ScenarioCard(
    scenario: AdScenario,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onLaunch: () -> Unit
) {
    val priorityColor = when (scenario.expectedPriority) {
        ClosePriority.PRIORITY_1_CORNER_CLICKABLE -> PriorityOneColor
        ClosePriority.PRIORITY_2_CLOSE_SYMBOL -> PriorityTwoColor
        ClosePriority.PRIORITY_3_BACK_FALLBACK -> PriorityThreeColor
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .testTag("scenario_card_${scenario.windowSignature}"),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            else MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(shape = RoundedCornerShape(6.dp), color = priorityColor.copy(alpha = 0.16f)) {
                        Text(
                            text = scenario.expectedPriority.code,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = priorityColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(
                            text = scenario.adTypeLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(scenario.title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    scenario.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Button(
                onClick = onLaunch,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.testTag("launch_scenario_${scenario.windowSignature}")
            ) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Test")
            }
        }
    }
}

@Composable
private fun NodeTreeInspectorCard(
    root: UiNode,
    scenarioTitle: String,
    matchedNodeId: String?,
    matchedMarker: String?
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(scenarioTitle, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                if (matchedMarker != null) {
                    Surface(shape = RoundedCornerShape(8.dp), color = DebounceColor.copy(alpha = 0.14f)) {
                        Text(
                            text = "Eşleşen: $matchedMarker",
                            style = MaterialTheme.typography.labelSmall,
                            color = DebounceColor,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            NodeTreeRow(node = root, depth = 0, matchedNodeId = matchedNodeId)
        }
    }
}

@Composable
private fun NodeTreeRow(node: UiNode, depth: Int, matchedNodeId: String?) {
    val isTarget = node.id == matchedNodeId
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = (depth * 14).dp)
                .background(
                    color = if (isTarget) PriorityOneColor.copy(alpha = 0.15f)
                    else MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = RoundedCornerShape(10.dp)
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (node.isClickable) {
                Icon(
                    imageVector = Icons.Rounded.TouchApp,
                    contentDescription = "Tıklanabilir",
                    tint = if (isTarget) PriorityOneColor else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${node.className}  [${node.bounds.width}×${node.bounds.height}]",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isTarget) PriorityOneColor else MaterialTheme.colorScheme.onSurface
                )
                val meta = node.text?.takeIf { it.isNotBlank() } ?: node.contentDescription?.takeIf { it.isNotBlank() }
                if (meta != null) {
                    Text(
                        text = "\"$meta\"",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (isTarget) {
                Text("HEDEF", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = PriorityOneColor)
            }
        }
        node.children.forEach { child ->
            NodeTreeRow(node = child, depth = depth + 1, matchedNodeId = matchedNodeId)
        }
    }
}
