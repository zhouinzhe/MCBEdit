package com.bedrockeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bedrockeditor.bridge.EnchantmentItem
import com.bedrockeditor.bridge.ItemSlot
import com.bedrockeditor.bridge.NativeWorldBridge
import com.bedrockeditor.bridge.PlayerProfile
import com.bedrockeditor.bridge.PlayerSummary
import kotlin.math.roundToInt

private enum class SlotContainerKind {
    INVENTORY,
    ARMOR,
    OFFHAND,
    ENDER_CHEST,
}

private val MC_FORMAT_REGEX = Regex("§.")

private fun stripMcFormatting(raw: String): String = raw.replace(MC_FORMAT_REGEX, "").trim()

private fun normalizeSlots(slots: List<ItemSlot>, fixedSize: Int): List<ItemSlot> {
    val bySlot = slots.associateBy { it.slot }
    return List(fixedSize) { idx ->
        bySlot[idx] ?: slots.getOrNull(idx)?.copy(slot = idx) ?: ItemSlot(slot = idx)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun InventoryEditorScreen(
    state: AppUiState,
    vm: EditorViewModel,
) {
    val profile = state.selectedPlayer
    if (profile == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("物品栏") },
                    navigationIcon = {
                        IconButton(onClick = { vm.navigateTo(AppScreen.WORKBENCH) }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                        }
                    },
                )
            },
        ) { p ->
            Box(Modifier.fillMaxSize().padding(p), contentAlignment = Alignment.Center) {
                Text("未加载到玩家数据")
            }
        }
        return
    }

    val normalizedProfile = remember(profile) {
        profile.copy(
            inventory = normalizeSlots(profile.inventory, 36),
            armor = normalizeSlots(profile.armor, 4),
            offhand = normalizeSlots(profile.offhand, 1),
            enderChest = normalizeSlots(profile.enderChest, 27),
        )
    }

    var draft by remember(normalizedProfile) { mutableStateOf(normalizedProfile) }
    var activeTab by remember { mutableIntStateOf(0) }
    var editingSlot by remember { mutableStateOf<Pair<SlotContainerKind, Int>?>(null) }
    var showPlayerPicker by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var onlyNonEmpty by remember { mutableStateOf(false) }
    val showDangerWarnings = state.appPreferences.showDangerWarnings

    BackHandler {
        when {
            showPlayerPicker -> showPlayerPicker = false
            editingSlot != null -> editingSlot = null
            else -> vm.navigateTo(AppScreen.WORKBENCH)
        }
    }

    val catalogMap = remember {
        NativeWorldBridge.itemCatalog.associateBy { it.id }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.navigateTo(AppScreen.WORKBENCH) }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回地图")
                    }
                },
                title = {
                    Column {
                        Text(
                            "物品栏",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            draft.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { vm.openNbtTree("player", draft.key, "${draft.key} NBT") },
                    ) {
                        Icon(Icons.Default.AccountTree, contentDescription = "打开玩家原始 NBT")
                    }
                    FilledTonalButton(
                        onClick = { vm.savePlayerProfileEdit(draft) },
                        modifier = Modifier.padding(end = 8.dp),
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("应用", maxLines = 1)
                    }
                },
            )
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            // Fixed single-row player selector bar prevents layout collapse even with 100+ server players
            if (state.players.size > 1) {
                PlayerSelectorBar(
                    currentPlayer = draft,
                    totalPlayers = state.players.size,
                    onOpenPicker = { showPlayerPicker = true },
                )
            }

            // Concise single-line M3 PrimaryTabRow prevents uneven wrapping on narrow phones
            PrimaryTabRow(selectedTabIndex = activeTab) {
                val tabs = listOf("背包", "装备", "末影箱", "属性")
                tabs.forEachIndexed { idx, label ->
                    Tab(
                        selected = activeTab == idx,
                        onClick = { activeTab = idx },
                        text = {
                            Text(
                                label,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (activeTab) {
                    0 -> {
                        val occupied = draft.inventory.count { !it.isEmpty }
                        InventoryFilterToolbar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            onlyNonEmpty = onlyNonEmpty,
                            onToggleOnlyNonEmpty = { onlyNonEmpty = it },
                            summaryText = "已占用 $occupied / 36 格",
                        )

                        val hotbar = filterSlots(draft.inventory.take(9), searchQuery, onlyNonEmpty, catalogMap)
                        val backpack = filterSlots(draft.inventory.drop(9), searchQuery, onlyNonEmpty, catalogMap)

                        SectionHeader(
                            title = "快捷栏 (槽位 0–8)",
                            badge = "${draft.inventory.take(9).count { !it.isEmpty }}/9",
                            accentColor = MaterialTheme.colorScheme.primary,
                        )
                        if (hotbar.isEmpty()) {
                            EmptyFilterHint("快捷栏无匹配物品")
                        } else {
                            SlotGrid(
                                slots = hotbar,
                                columns = 3,
                                highlightBorder = MaterialTheme.colorScheme.primary,
                                catalogLookup = { id -> catalogMap[id]?.zhName },
                                onClickSlot = { slotIndex -> editingSlot = SlotContainerKind.INVENTORY to slotIndex },
                            )
                        }

                        HorizontalDivider()

                        SectionHeader(
                            title = "主背包 (槽位 9–35)",
                            badge = "${draft.inventory.drop(9).count { !it.isEmpty }}/27",
                            accentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (backpack.isEmpty()) {
                            EmptyFilterHint("主背包无匹配物品")
                        } else {
                            SlotGrid(
                                slots = backpack,
                                columns = 3,
                                highlightBorder = MaterialTheme.colorScheme.outline,
                                catalogLookup = { id -> catalogMap[id]?.zhName },
                                onClickSlot = { slotIndex -> editingSlot = SlotContainerKind.INVENTORY to slotIndex },
                            )
                        }
                    }

                    1 -> {
                        SectionHeader(
                            title = "护甲栏 (头盔 / 胸甲 / 护腿 / 靴子)",
                            badge = "${draft.armor.count { !it.isEmpty }}/4",
                            accentColor = MaterialTheme.colorScheme.secondary,
                        )
                        val armorLabels = listOf("头盔", "胸甲/鞘翅", "护腿", "靴子")
                        SlotGrid(
                            slots = draft.armor,
                            columns = 2,
                            highlightBorder = MaterialTheme.colorScheme.secondary,
                            slotLabelOverride = { slotIdx -> armorLabels.getOrElse(slotIdx) { "护甲 $slotIdx" } },
                            catalogLookup = { id -> catalogMap[id]?.zhName },
                            onClickSlot = { slotIdx -> editingSlot = SlotContainerKind.ARMOR to slotIdx },
                        )

                        HorizontalDivider()

                        SectionHeader(
                            title = "副手 (Offhand)",
                            badge = "${draft.offhand.count { !it.isEmpty }}/1",
                            accentColor = MaterialTheme.colorScheme.tertiary,
                        )
                        SlotGrid(
                            slots = draft.offhand,
                            columns = 2,
                            highlightBorder = MaterialTheme.colorScheme.tertiary,
                            slotLabelOverride = { "副手槽位" },
                            catalogLookup = { id -> catalogMap[id]?.zhName },
                            onClickSlot = { slotIdx -> editingSlot = SlotContainerKind.OFFHAND to slotIdx },
                        )
                    }

                    2 -> {
                        val occupied = draft.enderChest.count { !it.isEmpty }
                        InventoryFilterToolbar(
                            query = searchQuery,
                            onQueryChange = { searchQuery = it },
                            onlyNonEmpty = onlyNonEmpty,
                            onToggleOnlyNonEmpty = { onlyNonEmpty = it },
                            summaryText = "末影箱已占用 $occupied / 27 格",
                        )
                        val filteredEnder = filterSlots(draft.enderChest, searchQuery, onlyNonEmpty, catalogMap)
                        if (filteredEnder.isEmpty()) {
                            EmptyFilterHint("末影箱无匹配物品")
                        } else {
                            SlotGrid(
                                slots = filteredEnder,
                                columns = 3,
                                highlightBorder = MaterialTheme.colorScheme.tertiary,
                                catalogLookup = { id -> catalogMap[id]?.zhName },
                                onClickSlot = { slotIdx -> editingSlot = SlotContainerKind.ENDER_CHEST to slotIdx },
                            )
                        }
                    }

                    3 -> {
                        PlayerStatsForm(
                            draft = draft,
                            showDangerWarnings = showDangerWarnings,
                            onChange = { draft = it },
                        )
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    // Searchable ModalBottomSheet for switching players smoothly even on 100+ player multiplayer saves
    if (showPlayerPicker) {
        ModalBottomSheet(onDismissRequest = { showPlayerPicker = false }) {
            PlayerPickerSheetContent(
                players = state.players,
                selectedKey = draft.key,
                onSelect = { chosen ->
                    showPlayerPicker = false
                    if (chosen.key != draft.key) {
                        vm.openInventoryEditor(chosen.key)
                    }
                },
            )
        }
    }

    // Slot Edit Modal
    editingSlot?.let { (containerKind, index) ->
        val currentSlot = when (containerKind) {
            SlotContainerKind.INVENTORY -> draft.inventory.getOrNull(index)
            SlotContainerKind.ARMOR -> draft.armor.getOrNull(index)
            SlotContainerKind.OFFHAND -> draft.offhand.getOrNull(index)
            SlotContainerKind.ENDER_CHEST -> draft.enderChest.getOrNull(index)
        } ?: ItemSlot(slot = index)

        ItemSlotEditorDialog(
            initialSlot = currentSlot.copy(slot = index),
            showDangerWarnings = showDangerWarnings,
            onDismiss = { editingSlot = null },
            onApply = { updatedSlot ->
                val fixed = updatedSlot.copy(slot = index)
                draft = when (containerKind) {
                    SlotContainerKind.INVENTORY -> draft.copy(
                        inventory = draft.inventory.toMutableList().also { if (index in it.indices) it[index] = fixed }
                    )
                    SlotContainerKind.ARMOR -> draft.copy(
                        armor = draft.armor.toMutableList().also { if (index in it.indices) it[index] = fixed }
                    )
                    SlotContainerKind.OFFHAND -> draft.copy(
                        offhand = draft.offhand.toMutableList().also { if (index in it.indices) it[index] = fixed }
                    )
                    SlotContainerKind.ENDER_CHEST -> draft.copy(
                        enderChest = draft.enderChest.toMutableList().also { if (index in it.indices) it[index] = fixed }
                    )
                }
                editingSlot = null
            },
        )
    }
}

private fun dimensionLabel(dim: Int): String = when (dim) {
    0 -> "主世界"
    1 -> "下界"
    2 -> "末地"
    else -> "维度 $dim"
}

@Composable
private fun PlayerSelectorBar(
    currentPlayer: PlayerProfile,
    totalPlayers: Int,
    onOpenPicker: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onOpenPicker),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (currentPlayer.key == "~local_player") Icons.Default.Person else Icons.Default.People,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = currentPlayer.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${dimensionLabel(currentPlayer.dimension)} · (${currentPlayer.posX.roundToInt()}, ${currentPlayer.posY.roundToInt()}, ${currentPlayer.posZ.roundToInt()})",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "切换 ($totalPlayers)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                    )
                    Icon(
                        Icons.Default.ExpandMore,
                        contentDescription = "展开玩家列表",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun PlayerPickerSheetContent(
    players: List<PlayerSummary>,
    selectedKey: String,
    onSelect: (PlayerSummary) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(players, query) {
        val q = query.trim()
        val list = if (q.isEmpty()) {
            players
        } else {
            players.filter { p ->
                p.displayName.contains(q, ignoreCase = true) ||
                    p.key.contains(q, ignoreCase = true) ||
                    dimensionLabel(p.dimension).contains(q, ignoreCase = true) ||
                    "${p.posX.roundToInt()},${p.posZ.roundToInt()}".contains(q)
            }
        }
        // Always keep ~local_player pinned at the top
        list.sortedBy { if (it.key == "~local_player") 0 else 1 }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "选择存档玩家 (共 ${players.size} 人)",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            if (query.isNotBlank()) {
                Text(
                    "匹配 ${filtered.size} 人",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("按玩家名 / UUID / 维度 / 坐标搜索") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "清除", modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        if (filtered.isEmpty()) {
            EmptyFilterHint("未找到匹配的玩家记录")
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.key }) { p ->
                    val isSelected = p.key == selectedKey
                    val isLocal = p.key == "~local_player"
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                        },
                        border = if (isSelected) {
                            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                        } else {
                            BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(p) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = p.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (isLocal) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = MaterialTheme.colorScheme.primary,
                                        ) {
                                            Text(
                                                "房主",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                }
                                if (!isLocal) {
                                    Text(
                                        text = p.key,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "${dimensionLabel(p.dimension)} · 坐标 (${p.posX.roundToInt()}, ${p.posY.roundToInt()}, ${p.posZ.roundToInt()})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (isSelected) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    Icons.Default.Check,
                                    contentDescription = "当前选中",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun filterSlots(
    slots: List<ItemSlot>,
    query: String,
    onlyNonEmpty: Boolean,
    catalogMap: Map<String, com.bedrockeditor.bridge.ItemCatalogEntry>,
): List<ItemSlot> {
    val q = query.trim()
    return slots.filter { item ->
        if (onlyNonEmpty && item.isEmpty) return@filter false
        if (q.isEmpty()) return@filter true
        if (item.isEmpty) return@filter false
        val zh = catalogMap[item.name]?.zhName.orEmpty()
        val cn = item.customName?.let { stripMcFormatting(it) }.orEmpty()
        item.name.contains(q, ignoreCase = true) ||
            zh.contains(q, ignoreCase = true) ||
            cn.contains(q, ignoreCase = true) ||
            "#${item.slot}" == q
    }
}

@Composable
private fun InventoryFilterToolbar(
    query: String,
    onQueryChange: (String) -> Unit,
    onlyNonEmpty: Boolean,
    onToggleOnlyNonEmpty: (Boolean) -> Unit,
    summaryText: String,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            placeholder = { Text("筛选物品名称 / ID", maxLines = 1) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }) {
                        Icon(Icons.Default.Close, contentDescription = "清除", modifier = Modifier.size(18.dp))
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                summaryText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilterChip(
                selected = onlyNonEmpty,
                onClick = { onToggleOnlyNonEmpty(!onlyNonEmpty) },
                label = { Text("仅看已有物品", maxLines = 1) },
            )
        }
    }
}

@Composable
private fun SectionHeader(
    title: String,
    badge: String,
    accentColor: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = accentColor,
        )
        Text(
            badge,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun EmptyFilterHint(text: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(16.dp),
        )
    }
}

/**
 * Clean non-overlapping 3-row Column SlotCard layout:
 * - Top row: slot label + enchantment / unbreakable indicator
 * - Middle row: clean item display name (formatting codes stripped, max 2 lines)
 * - Bottom row: nested container / durability tag + crisp stack count pill
 */
@Composable
private fun SlotGrid(
    slots: List<ItemSlot>,
    columns: Int,
    highlightBorder: Color,
    slotLabelOverride: ((Int) -> String)? = null,
    catalogLookup: (String) -> String?,
    onClickSlot: (Int) -> Unit,
) {
    val rows = slots.chunked(columns)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowItems.forEach { item ->
                    val isEnch = item.enchantments.isNotEmpty()
                    val border = when {
                        isEnch -> Color(0xFFC084FC)
                        !item.isEmpty -> highlightBorder.copy(alpha = 0.85f)
                        else -> MaterialTheme.colorScheme.outlineVariant
                    }
                    val bgColor = when {
                        isEnch -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
                        !item.isEmpty -> MaterialTheme.colorScheme.surfaceVariant
                        else -> MaterialTheme.colorScheme.surface
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = bgColor,
                        border = BorderStroke(if (isEnch) 1.5.dp else 1.dp, border),
                        modifier = Modifier
                            .weight(1f)
                            .height(102.dp)
                            .clickable { onClickSlot(item.slot) },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // Top row: Slot tag + Enchant/Unbreakable badge
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = slotLabelOverride?.invoke(item.slot) ?: "#${item.slot}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (item.unbreakable) {
                                        Text(
                                            "∞",
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                    if (isEnch) {
                                        Icon(
                                            Icons.Default.AutoAwesome,
                                            contentDescription = "已附魔",
                                            tint = Color(0xFFC084FC),
                                            modifier = Modifier.size(13.dp),
                                        )
                                    }
                                }
                            }

                            // Middle row: Centered item title (never overlaps top or bottom!)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .weight(1f),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (item.isEmpty) {
                                    Text(
                                        "空",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                                        maxLines = 1,
                                    )
                                } else {
                                    val cleanCustom = item.customName?.let { stripMcFormatting(it) }
                                        ?.takeIf { it.isNotBlank() }
                                    val displayLabel = cleanCustom
                                        ?: catalogLookup(item.name)
                                        ?: item.name.removePrefix("minecraft:").replace('_', ' ')
                                    Text(
                                        text = displayLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontSize = 12.sp,
                                        lineHeight = 15.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        textAlign = TextAlign.Center,
                                        color = if (cleanCustom != null) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }

                            // Bottom row: Nested/Damage info on left + Stack Count on right
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val metaTag = when {
                                    item.isEmpty -> ""
                                    item.nestedItems.isNotEmpty() -> "箱:${item.nestedItems.size}"
                                    item.damage > 0 -> "损:${item.damage}"
                                    isEnch -> "魔:${item.enchantments.size}"
                                    else -> ""
                                }
                                Text(
                                    text = metaTag,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    color = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!item.isEmpty) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                    ) {
                                        Text(
                                            text = "×${item.count}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                repeat(columns - rowItems.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlayerStatsForm(
    draft: PlayerProfile,
    showDangerWarnings: Boolean,
    onChange: (PlayerProfile) -> Unit,
) {
    // Key strictly on draft.key so typing '-', '.', or deleting digits NEVER resets input mid-edit!
    var posX by remember(draft.key) { mutableStateOf(draft.posX.toString()) }
    var posY by remember(draft.key) { mutableStateOf(draft.posY.toString()) }
    var posZ by remember(draft.key) { mutableStateOf(draft.posZ.toString()) }
    var level by remember(draft.key) { mutableStateOf(draft.playerLevel.toString()) }
    var health by remember(draft.key) { mutableStateOf(draft.health.toString()) }
    var hunger by remember(draft.key) { mutableStateOf(draft.hunger.toString()) }

    val unsafeYReason = when {
        draft.dimension == 0 && draft.posY < -64f -> "主世界 Y < -64 位于虚空下方，进游戏将直接跌落虚空死亡！"
        draft.dimension == 1 && draft.posY >= 127f -> "下界 Y ≥ 127 位于基岩顶之上，基岩版无法在顶层放置方块，生存模式极易被困死！"
        draft.dimension == 1 && draft.posY < 1f -> "下界 Y < 1 位于底层基岩下方，可能直接坠入虚空！"
        draft.dimension == 2 && draft.posY < 0f -> "末地 Y < 0 位于虚空区域，进游戏会立即掉入虚空！"
        draft.posY > 320f -> "Y > 320 超出建筑高度上限，无鞘翅或缓降时落地可能致死。"
        else -> null
    }

    ElevatedCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("位置与维度", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = posX,
                    onValueChange = {
                        posX = it
                        it.trim().toFloatOrNull()?.let { v -> onChange(draft.copy(posX = v)) }
                    },
                    label = { Text("X") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = posY,
                    onValueChange = {
                        posY = it
                        it.trim().toFloatOrNull()?.let { v -> onChange(draft.copy(posY = v)) }
                    },
                    label = { Text("Y") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = posZ,
                    onValueChange = {
                        posZ = it
                        it.trim().toFloatOrNull()?.let { v -> onChange(draft.copy(posZ = v)) }
                    },
                    label = { Text("Z") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0 to "主世界", 1 to "下界", 2 to "末地").forEach { (d, lbl) ->
                    FilterChip(
                        selected = draft.dimension == d,
                        onClick = { onChange(draft.copy(dimension = d)) },
                        label = { Text(lbl) },
                    )
                }
            }

            if (unsafeYReason != null) {
                DangerWarningBanner(
                    title = "高危坐标警告",
                    message = unsafeYReason,
                    severity = CautionSeverity.HIGH,
                )
            } else if (showDangerWarnings) {
                DangerWarningBanner(
                    title = "坐标与跨维度传送注意事项",
                    message = "直接修改 X/Y/Z 或切换维度不会自动检测脚下方块，若目标位置为实心方块、岩浆海或悬崖上方，进游戏可能导致窒息或摔死。建议先在地图查看地表 Y 值，或优先开启安全高度。",
                    severity = CautionSeverity.MEDIUM,
                )
            }

            HorizontalDivider()
            Text("角色属性与游戏模式", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = level,
                    onValueChange = {
                        level = it
                        it.trim().toIntOrNull()?.let { v -> onChange(draft.copy(playerLevel = v)) }
                    },
                    label = { Text("经验等级") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = health,
                    onValueChange = {
                        health = it
                        it.trim().toFloatOrNull()?.let { v -> onChange(draft.copy(health = v)) }
                    },
                    label = { Text("生命值") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = hunger,
                    onValueChange = {
                        hunger = it
                        it.trim().toFloatOrNull()?.let { v -> onChange(draft.copy(hunger = v)) }
                    },
                    label = { Text("饥饿值") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0 to "生存", 1 to "创造", 2 to "冒险", 6 to "旁观").forEach { (gm, lbl) ->
                    FilterChip(
                        selected = draft.gameMode == gm,
                        onClick = { onChange(draft.copy(gameMode = gm)) },
                        label = { Text(lbl) },
                    )
                }
            }
            if (showDangerWarnings && draft.gameMode == 1) {
                DangerWarningBanner(
                    title = "切换个人创造模式提示",
                    message = "以创造模式进入世界时，基岩版会自动把 level.dat 中的 hasBeenLoadedInCreative 置为 true，可能导致 Xbox 成就被锁定。",
                    severity = CautionSeverity.INFO,
                )
            }
        }
    }
}

@Composable
private fun ItemSlotEditorDialog(
    initialSlot: ItemSlot,
    showDangerWarnings: Boolean,
    onDismiss: () -> Unit,
    onApply: (ItemSlot) -> Unit,
) {
    var name by remember(initialSlot) { mutableStateOf(initialSlot.name) }
    var countText by remember(initialSlot) { mutableStateOf(initialSlot.count.coerceAtLeast(1).toString()) }
    var damageText by remember(initialSlot) { mutableStateOf(initialSlot.damage.toString()) }
    var customName by remember(initialSlot) { mutableStateOf(initialSlot.customName.orEmpty()) }
    var unbreakable by remember(initialSlot) { mutableStateOf(initialSlot.unbreakable) }
    var keepOnDeath by remember(initialSlot) { mutableStateOf(initialSlot.keepOnDeath) }
    var enchantments by remember(initialSlot) { mutableStateOf(initialSlot.enchantments) }
    var nestedItems by remember(initialSlot) { mutableStateOf(initialSlot.nestedItems) }

    var showCatalogPicker by remember { mutableStateOf(false) }
    var showEnchantPicker by remember { mutableStateOf(false) }
    var editingNestedIdx by remember { mutableStateOf<Int?>(null) }

    val enchMap = remember { NativeWorldBridge.enchantmentCatalog.associateBy { it.id } }
    val parsedCount = countText.trim().toIntOrNull() ?: 1
    val parsedDamage = damageText.trim().toIntOrNull() ?: 0
    val hasExtremeEnchant = enchantments.any { it.level > 100 }
    val hasOverVanillaEnchant = enchantments.any { ench ->
        val maxV = enchMap[ench.id]?.maxVanillaLevel ?: 5
        ench.level > maxV
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("编辑物品槽 #${initialSlot.slot}") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("物品 ID (如 minecraft:diamond)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { showCatalogPicker = true }) {
                        Icon(Icons.Default.Search, contentDescription = "搜索物品目录")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = countText,
                        onValueChange = { countText = it },
                        label = { Text("数量 (1–64)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = damageText,
                        onValueChange = { damageText = it },
                        label = { Text("损耗/Data") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AssistChip(onClick = { countText = "64" }, label = { Text("堆叠 64") })
                    if (damageText != "0") {
                        AssistChip(onClick = { damageText = "0" }, label = { Text("满耐久修复") })
                    }
                }

                if (parsedCount > 64) {
                    DangerWarningBanner(
                        title = "超限堆叠警告 (数量 > 64)",
                        message = "基岩版原生最大堆叠通常为 64（工具/装备为 1）。超限堆叠在移动格子、丢弃或重启后可能被游戏自动截断、拆散或吞掉。",
                        severity = CautionSeverity.HIGH,
                    )
                }
                if (parsedDamage < 0 && showDangerWarnings) {
                    DangerWarningBanner(
                        title = "负损耗值注意",
                        message = "Damage 为负数时部分物品材质或耐久条可能显示异常，建议优先开启下方「无法破坏 (Unbreakable)」。",
                        severity = CautionSeverity.MEDIUM,
                    )
                }

                OutlinedTextField(
                    value = customName,
                    onValueChange = { customName = it },
                    label = { Text("自定义名称（支持 § 颜色代码）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("无法破坏 (Unbreakable)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = unbreakable, onCheckedChange = { unbreakable = it })
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("死亡保留 (keep_on_death)", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = keepOnDeath, onCheckedChange = { keepOnDeath = it })
                }

                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("附魔列表 (${enchantments.size})", style = MaterialTheme.typography.labelLarge)
                    TextButton(onClick = { showEnchantPicker = true }) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Text("添加附魔")
                    }
                }
                if (hasExtremeEnchant) {
                    DangerWarningBanner(
                        title = "超高附魔等级风险 (Lv > 100)",
                        message = "极高附魔（如时运/抢夺/击退/荆棘 32767 级）触发时会瞬间生成海量掉落物或溢出伤害计算，极易导致游戏严重卡顿、闪退甚至存档区块卡死，建议先备份！",
                        severity = CautionSeverity.HIGH,
                    )
                } else if (hasOverVanillaEnchant && showDangerWarnings) {
                    DangerWarningBanner(
                        title = "超原版上限附魔提示",
                        message = "当前包含超过原版等级上限的附魔，在联机/领域服中可能被反作弊清除或显示异常。",
                        severity = CautionSeverity.MEDIUM,
                    )
                }
                enchantments.forEachIndexed { idx, ench ->
                    val def = enchMap[ench.id]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${def?.zhName ?: "ID:${ench.id}"} Lv.${ench.level}",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFC084FC),
                        )
                        IconButton(
                            onClick = { enchantments = enchantments.filterIndexed { i, _ -> i != idx } },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "移除", modifier = Modifier.size(16.dp))
                        }
                    }
                }

                if (name.contains("shulker_box") || name.contains("bundle") || nestedItems.isNotEmpty()) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("容器内部物品 (${nestedItems.size})", style = MaterialTheme.typography.labelLarge)
                        TextButton(
                            onClick = {
                                val nextSlot = (nestedItems.maxOfOrNull { it.slot } ?: -1) + 1
                                nestedItems = nestedItems + ItemSlot(slot = nextSlot, name = "minecraft:diamond", count = 64)
                                editingNestedIdx = nestedItems.lastIndex
                            },
                        ) {
                            Text("+ 添加物品")
                        }
                    }
                    nestedItems.forEachIndexed { idx, child ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { editingNestedIdx = idx }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "#${child.slot} ${child.name.removePrefix("minecraft:")} ×${child.count}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Text("编辑", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = {
                        onApply(ItemSlot(slot = initialSlot.slot, name = "", count = 0))
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("清空此槽位", color = MaterialTheme.colorScheme.error)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val c = (countText.trim().toIntOrNull() ?: 1).coerceIn(0, 255)
                    val d = (damageText.trim().toIntOrNull() ?: 0).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                    onApply(
                        initialSlot.copy(
                            name = name.trim(),
                            count = if (name.isBlank()) 0 else c,
                            damage = d,
                            customName = customName.takeIf { it.isNotBlank() },
                            unbreakable = unbreakable,
                            keepOnDeath = keepOnDeath,
                            enchantments = enchantments,
                            nestedItems = nestedItems.filterNot { it.isEmpty },
                        )
                    )
                },
            ) {
                Text("确定")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )

    if (showCatalogPicker) {
        ItemCatalogPickerDialog(
            onSelect = { entry ->
                name = entry.id
                countText = entry.maxStack.toString()
                showCatalogPicker = false
            },
            onDismiss = { showCatalogPicker = false },
        )
    }

    if (showEnchantPicker) {
        AddEnchantmentDialog(
            showDangerWarnings = showDangerWarnings,
            onAdd = { id, lvl ->
                enchantments = enchantments.filterNot { it.id == id } + EnchantmentItem(id, lvl)
                showEnchantPicker = false
            },
            onDismiss = { showEnchantPicker = false },
        )
    }

    editingNestedIdx?.let { nIdx ->
        val child = nestedItems.getOrNull(nIdx)
        if (child != null) {
            ItemSlotEditorDialog(
                initialSlot = child,
                showDangerWarnings = showDangerWarnings,
                onDismiss = { editingNestedIdx = null },
                onApply = { updated ->
                    nestedItems = nestedItems.toMutableList().also { it[nIdx] = updated }.filterNot { it.isEmpty }
                    editingNestedIdx = null
                },
            )
        }
    }
}

@Composable
private fun ItemCatalogPickerDialog(
    onSelect: (com.bedrockeditor.bridge.ItemCatalogEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val allItems = remember { NativeWorldBridge.itemCatalog }
    val filtered = remember(query) {
        if (query.isBlank()) allItems
        else allItems.filter {
            it.zhName.contains(query, ignoreCase = true) ||
                it.enName.contains(query, ignoreCase = true) ||
                it.id.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("选择基岩版物品 (1.21–26.x)") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("搜索中文 / 英文 / ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    items(filtered, key = { it.id }) { item ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelect(item) }
                                .padding(vertical = 8.dp),
                        ) {
                            Text(item.zhName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "${item.id} · ${item.enName}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
    )
}

@Composable
private fun AddEnchantmentDialog(
    showDangerWarnings: Boolean,
    onAdd: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val defs = remember { NativeWorldBridge.enchantmentCatalog }
    var search by remember { mutableStateOf("") }
    var selectedId by remember { mutableIntStateOf(defs.first().id) }
    var levelText by remember { mutableStateOf("5") }

    val selectedDef = remember(selectedId) { defs.firstOrNull { it.id == selectedId } }
    val parsedLevel = levelText.trim().toIntOrNull() ?: 1

    val filtered = remember(search) {
        if (search.isBlank()) defs
        else defs.filter {
            it.zhName.contains(search, ignoreCase = true) ||
                it.key.contains(search, ignoreCase = true) ||
                it.id.toString() == search.trim()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加附魔（支持超限 32767）") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    label = { Text("搜索附魔名称或 ID") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = levelText,
                        onValueChange = { levelText = it },
                        label = { Text("等级 (1–32767)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    AssistChip(onClick = { levelText = "32767" }, label = { Text("32767") })
                }
                if (parsedLevel > 100) {
                    DangerWarningBanner(
                        title = "极高附魔风险警告",
                        message = "32767 级时运/抢夺挖矿或杀怪会瞬间爆出数万掉落物导致崩溃卡死；建议重要存档先创建备份。",
                        severity = CautionSeverity.HIGH,
                    )
                } else if (showDangerWarnings && selectedDef != null && parsedLevel > selectedDef.maxVanillaLevel) {
                    DangerWarningBanner(
                        title = "超出原版上限 (${selectedDef.zhName} 原版最高 ${selectedDef.maxVanillaLevel} 级)",
                        message = "超限附魔在单人存档通常生效，但进入部分多人服务器可能被自动还原或触发拦截。",
                        severity = CautionSeverity.MEDIUM,
                    )
                }
                LazyColumn(modifier = Modifier.heightIn(max = 220.dp)) {
                    items(filtered, key = { it.id }) { def ->
                        val selected = def.id == selectedId
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                                    RoundedCornerShape(6.dp),
                                )
                                .clickable {
                                    selectedId = def.id
                                    levelText = def.maxVanillaLevel.toString()
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${def.zhName} (${def.key})", style = MaterialTheme.typography.bodySmall)
                            Text("#${def.id}", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val lvl = (levelText.trim().toIntOrNull() ?: 1).coerceIn(1, 32767)
                    onAdd(selectedId, lvl)
                },
            ) {
                Text("添加")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
