package com.bedrockeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun WorldSettingsScreen(
    state: AppUiState,
    vm: EditorViewModel,
) {
    val ws = state.worldSettings ?: return
    val showWarnings = state.appPreferences.showDangerWarnings

    var draft by remember(ws) { mutableStateOf(ws) }
    var spawnX by remember(ws) { mutableStateOf(ws.spawnX.toString()) }
    var spawnY by remember(ws) { mutableStateOf(ws.spawnY.toString()) }
    var spawnZ by remember(ws) { mutableStateOf(ws.spawnZ.toString()) }
    var tickSpeed by remember(ws) { mutableStateOf(ws.randomTickSpeed.toString()) }

    BackHandler {
        vm.navigateTo(AppScreen.WORKBENCH)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.navigateTo(AppScreen.WORKBENCH) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回地图")
                    }
                },
                title = { Text("世界设置 (level.dat)") },
                actions = {
                    FilledTonalButton(
                        onClick = {
                            vm.saveWorldSettingsEdit(draft)
                            vm.navigateTo(AppScreen.WORKBENCH)
                        },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("应用")
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("基本信息", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(
                        value = draft.levelName,
                        onValueChange = { draft = draft.copy(levelName = it) },
                        label = { Text("世界名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = draft.seed,
                        onValueChange = { draft = draft.copy(seed = it) },
                        label = { Text("世界种子 (RandomSeed)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (showWarnings || draft.seed != ws.seed) {
                        DangerWarningBanner(
                            title = "修改种子注意事项",
                            message = "更改世界种子不会重建已生成的区块，新探索区域将按新种子生成，导致新旧区块交界处出现垂直断崖或生物群系突变。",
                            severity = if (draft.seed != ws.seed) CautionSeverity.HIGH else CautionSeverity.MEDIUM,
                        )
                    }
                    Text("默认游戏模式", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "生存", 1 to "创造", 2 to "冒险").forEach { (gm, lbl) ->
                            FilterChip(
                                selected = draft.gameType == gm,
                                onClick = { draft = draft.copy(gameType = gm) },
                                label = { Text(lbl) },
                            )
                        }
                    }
                    Text("难度", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "和平", 1 to "简单", 2 to "普通", 3 to "困难").forEach { (diff, lbl) ->
                            FilterChip(
                                selected = draft.difficulty == diff,
                                onClick = { draft = draft.copy(difficulty = diff) },
                                label = { Text(lbl) },
                            )
                        }
                    }
                    Text(
                        "存档格式版本：StorageVersion=${draft.storageVersion} · 最近打开游戏版本：${draft.lastOpenedVersion}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("出生点与时间", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = spawnX,
                            onValueChange = {
                                spawnX = it
                                it.trim().toIntOrNull()?.let { v -> draft = draft.copy(spawnX = v) }
                            },
                            label = { Text("Spawn X") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = spawnY,
                            onValueChange = {
                                spawnY = it
                                it.trim().toIntOrNull()?.let { v -> draft = draft.copy(spawnY = v) }
                            },
                            label = { Text("Spawn Y") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedTextField(
                            value = spawnZ,
                            onValueChange = {
                                spawnZ = it
                                it.trim().toIntOrNull()?.let { v -> draft = draft.copy(spawnZ = v) }
                            },
                            label = { Text("Spawn Z") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (showWarnings) {
                        DangerWarningBanner(
                            title = "出生点高度提醒",
                            message = "修改出生点时请确保 Y 高度位于安全地表或空旷处，避免重生时卡在实心方块中窒息或高空坠落。",
                            severity = CautionSeverity.INFO,
                        )
                    }
                    OutlinedTextField(
                        value = draft.time,
                        onValueChange = { draft = draft.copy(time = it) },
                        label = { Text("世界时间 (Ticks)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("清晨" to "1000", "正午" to "6000", "黄昏" to "12500", "午夜" to "18000").forEach { (lbl, ticks) ->
                            AssistChip(onClick = { draft = draft.copy(time = ticks) }, label = { Text(lbl) })
                        }
                        AssistChip(
                            onClick = { draft = draft.copy(rainLevel = 0f, lightningLevel = 0f) },
                            label = { Text("放晴") },
                        )
                    }
                }
            }

            ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("成就与游戏规则 (Gamerules)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (showWarnings || draft.commandsEnabled || draft.gameType == 1) {
                        DangerWarningBanner(
                            title = "Xbox 成就解锁注意事项",
                            message = "开启作弊 (commandsEnabled) 或将默认模式设为创造会导致该存档永久失去 Xbox 成就资格。若需恢复成就，请同时保持生存模式、关闭作弊并关闭「已开过创造标记」。",
                            severity = if (draft.commandsEnabled || draft.gameType == 1) CautionSeverity.MEDIUM else CautionSeverity.INFO,
                        )
                    }
                    RuleSwitch("启用作弊 (commandsEnabled)", draft.commandsEnabled) {
                        draft = draft.copy(commandsEnabled = it)
                    }
                    RuleSwitch("已开过创造标记 (hasBeenLoadedInCreative)", draft.hasBeenLoadedInCreative) {
                        draft = draft.copy(hasBeenLoadedInCreative = it)
                    }
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    RuleSwitch("死亡不掉落 (keepinventory)", draft.keepInventory) {
                        draft = draft.copy(keepInventory = it)
                    }
                    RuleSwitch("显示坐标 (showcoordinates)", draft.showCoordinates) {
                        draft = draft.copy(showCoordinates = it)
                    }
                    RuleSwitch("生物破坏方块 (mobgriefing)", draft.mobGriefing) {
                        draft = draft.copy(mobGriefing = it)
                    }
                    RuleSwitch("昼夜交替 (dodaylightcycle)", draft.doDaylightCycle) {
                        draft = draft.copy(doDaylightCycle = it)
                    }
                    RuleSwitch("天气变化 (doweathercycle)", draft.doWeatherCycle) {
                        draft = draft.copy(doWeatherCycle = it)
                    }
                    RuleSwitch("自然生成生物 (domobspawning)", draft.doMobSpawning) {
                        draft = draft.copy(doMobSpawning = it)
                    }
                    RuleSwitch("玩家伤害 (pvp)", draft.pvp) {
                        draft = draft.copy(pvp = it)
                    }
                    RuleSwitch("自然生命恢复 (naturalregeneration)", draft.naturalRegeneration) {
                        draft = draft.copy(naturalRegeneration = it)
                    }
                    OutlinedTextField(
                        value = tickSpeed,
                        onValueChange = {
                            tickSpeed = it
                            it.trim().toIntOrNull()?.let { v -> draft = draft.copy(randomTickSpeed = v) }
                        },
                        label = { Text("随机刻速度 (randomtickspeed，默认 1)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                    val tickVal = tickSpeed.trim().toIntOrNull() ?: draft.randomTickSpeed
                    if (showWarnings || tickVal > 10 || tickVal < 0) {
                        DangerWarningBanner(
                            title = if (tickVal > 100 || tickVal < 0) "高危：随机刻速度异常！" else "随机刻速度性能提示",
                            message = "原版默认值为 1。数值过高（如 >100）会导致火焰/藤蔓/作物瞬间爆发、TPS 归零卡死甚至无法重新进入存档！",
                            severity = if (tickVal > 100 || tickVal < 0) CautionSeverity.HIGH else CautionSeverity.MEDIUM,
                        )
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun RuleSwitch(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
