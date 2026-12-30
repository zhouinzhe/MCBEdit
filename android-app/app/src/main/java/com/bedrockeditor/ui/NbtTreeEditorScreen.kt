package com.bedrockeditor.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bedrockeditor.bridge.NbtTreeNode

private data class FlattenedNbtRow(
    val path: List<String>,
    val depth: Int,
    val node: NbtTreeNode,
    val pathKey: String,
    val meta: NbtKeyMeta?,
    val valueExplain: String?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NbtTreeEditorScreen(
    state: AppUiState,
    vm: EditorViewModel,
) {
    val root = state.nbtTree
    val target = state.nbtTarget
    val showTranslations = state.appPreferences.nbtShowChineseTranslations
    val showWarnings = state.appPreferences.showDangerWarnings

    var query by remember { mutableStateOf("") }
    var expandedPaths by remember(target) { mutableStateOf(setOf("")) }
    var editTarget by remember { mutableStateOf<FlattenedNbtRow?>(null) }
    var addChildParent by remember { mutableStateOf<FlattenedNbtRow?>(null) }
    var confirmDeleteRow by remember { mutableStateOf<FlattenedNbtRow?>(null) }

    BackHandler {
        when {
            editTarget != null -> editTarget = null
            addChildParent != null -> addChildParent = null
            confirmDeleteRow != null -> confirmDeleteRow = null
            else -> vm.navigateTo(AppScreen.WORKBENCH)
        }
    }

    val rows = remember(root, expandedPaths, query, showTranslations) {
        if (root == null) emptyList()
        else flattenNbtTree(root, expandedPaths, query.trim(), showTranslations)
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
                        Text("通用 NBT 树编辑器", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                        Text(
                            target?.title ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            vm.updateAppPreferences { it.copy(nbtShowChineseTranslations = !it.nbtShowChineseTranslations) }
                        },
                    ) {
                        Icon(
                            Icons.Default.Translate,
                            contentDescription = "切换 NBT 中文翻译",
                            tint = if (showTranslations) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
            if (showWarnings) {
                DangerWarningBanner(
                    title = "高危高级编辑提示",
                    message = "直接修改原始 NBT 节点或删除关键结构字段可能导致存档损坏、玩家数据重置或游戏闪退。强烈建议先创建备份；保存前支持顶部一键撤销。",
                    severity = CautionSeverity.MEDIUM,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text(if (showTranslations) "搜索英文键名 / 中文翻译 / 数值..." else "过滤键名或值...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(rows, key = { it.pathKey }) { row ->
                    val isContainer = row.node.tagType == "compound" || row.node.tagType == "list"
                    val isExpanded = row.pathKey in expandedPaths || query.isNotBlank()
                    val isCritical = row.node.name in NbtDictionary.CRITICAL_KEYS || row.meta?.dangerWarning != null

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (isContainer) {
                                    expandedPaths = if (row.pathKey in expandedPaths) {
                                        expandedPaths - row.pathKey
                                    } else {
                                        expandedPaths + row.pathKey
                                    }
                                } else {
                                    editTarget = row
                                }
                            }
                            .padding(
                                start = (10 + row.depth * 14).dp,
                                end = 8.dp,
                                top = 7.dp,
                                bottom = 7.dp,
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isContainer) {
                            Icon(
                                if (isExpanded) Icons.Default.ExpandMore else Icons.Default.ExpandLess,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Spacer(Modifier.width(18.dp))
                        }

                        Spacer(Modifier.width(4.dp))
                        TagBadge(row.node.tagType)
                        Spacer(Modifier.width(6.dp))

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    row.node.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (showTranslations && row.meta != null) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = if (isCritical) {
                                            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                        },
                                    ) {
                                        Text(
                                            text = row.meta.zhName,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            color = if (isCritical) {
                                                MaterialTheme.colorScheme.onErrorContainer
                                            } else {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                            val baseSub = if (isContainer) {
                                "${row.node.children.size} 项" + (row.node.elemType?.let { " ($it)" } ?: "")
                            } else {
                                row.node.value.orEmpty()
                            }
                            val subText = if (showTranslations && row.valueExplain != null) {
                                "$baseSub · ${row.valueExplain}"
                            } else if (showTranslations && isContainer && !row.meta?.description.isNullOrBlank()) {
                                "$baseSub · ${row.meta?.description}"
                            } else {
                                baseSub
                            }
                            Text(
                                subText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (isContainer) {
                            IconButton(
                                onClick = { addChildParent = row },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Default.Add, contentDescription = "新增子节点", modifier = Modifier.size(18.dp))
                            }
                        } else {
                            IconButton(
                                onClick = { editTarget = row },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "编辑", modifier = Modifier.size(16.dp))
                            }
                        }

                        if (row.path.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    if (isCritical || showWarnings) {
                                        confirmDeleteRow = row
                                    } else {
                                        vm.mutateNbtNode(row.path, "delete")
                                    }
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "删除",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.18f))
                }
            }
        }
    }

    editTarget?.let { row ->
        var valueInput by remember(row) { mutableStateOf(row.node.value.orEmpty()) }
        val meta = row.meta
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = {
                Column {
                    Text("修改 ${row.node.name} (${row.node.tagType})")
                    if (meta != null) {
                        Text(
                            meta.zhName + if (meta.description.isNotBlank()) " · ${meta.description}" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (meta?.dangerWarning != null) {
                        DangerWarningBanner(
                            title = "危险字段注意",
                            message = meta.dangerWarning,
                            severity = CautionSeverity.HIGH,
                        )
                    } else if (showWarnings) {
                        DangerWarningBanner(
                            title = "类型格式提示",
                            message = "请按 ${row.node.tagType} 类型填写合法数值（如 Byte 范围 -128~127，Short 范围 -32768~32767）。",
                            severity = CautionSeverity.INFO,
                        )
                    }
                    OutlinedTextField(
                        value = valueInput,
                        onValueChange = { valueInput = it },
                        label = { Text("数值 / 字符串") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        vm.mutateNbtNode(row.path, "set", row.node.tagType, valueInput)
                        editTarget = null
                    },
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { editTarget = null }) { Text("取消") } },
        )
    }

    confirmDeleteRow?.let { row ->
        val isCritical = row.node.name in NbtDictionary.CRITICAL_KEYS || row.meta?.dangerWarning != null
        AlertDialog(
            onDismissRequest = { confirmDeleteRow = null },
            icon = {
                Icon(
                    Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            title = { Text(if (isCritical) "高危：删除关键 NBT 节点？" else "确认删除 NBT 节点？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "目标路径：${row.path.joinToString(" / ")}" +
                            (row.meta?.zhName?.let { "（$it）" } ?: ""),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    if (isCritical) {
                        DangerWarningBanner(
                            title = "可能导致存档异常或数据丢失",
                            message = row.meta?.dangerWarning
                                ?: "该字段属于 Minecraft 基岩版核心数据结构，删除后可能导致背包清空、世界无法读取或闪退！",
                            severity = CautionSeverity.HIGH,
                        )
                    } else {
                        Text("删除后在写入磁盘前仍可通过顶部「撤销」按钮恢复。", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    onClick = {
                        vm.mutateNbtNode(row.path, "delete")
                        confirmDeleteRow = null
                    },
                ) { Text("确认删除") }
            },
            dismissButton = { TextButton(onClick = { confirmDeleteRow = null }) { Text("取消") } },
        )
    }

    addChildParent?.let { parentRow ->
        AddNbtChildDialog(
            isList = parentRow.node.tagType == "list",
            defaultElemType = parentRow.node.elemType ?: "string",
            showWarnings = showWarnings,
            onAdd = { keyName, tagType, valueStr, elemType ->
                val childPath = if (parentRow.node.tagType == "list") {
                    parentRow.path + "+"
                } else {
                    parentRow.path + keyName
                }
                vm.mutateNbtNode(childPath, "set", tagType, valueStr, elemType)
                expandedPaths = expandedPaths + parentRow.pathKey
                addChildParent = null
            },
            onDismiss = { addChildParent = null },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddNbtChildDialog(
    isList: Boolean,
    defaultElemType: String,
    showWarnings: Boolean,
    onAdd: (keyName: String, tagType: String, value: String, elemType: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var keyName by remember { mutableStateOf("") }
    var tagType by remember { mutableStateOf(if (isList && defaultElemType != "end") defaultElemType else "string") }
    var valueStr by remember { mutableStateOf("") }
    val types = listOf("byte", "short", "int", "long", "float", "double", "string", "compound", "list")
    val liveMeta = remember(keyName) { NbtDictionary.lookup(keyName.trim()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isList) "向 List 追加元素" else "向 Compound 添加字段") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (showWarnings) {
                    DangerWarningBanner(
                        title = "新增字段注意",
                        message = "若键名或 Tag 类型与基岩版预期不符，游戏加载时可能忽略或报错。List 内所有元素必须使用一致的 Tag 类型。",
                        severity = CautionSeverity.INFO,
                    )
                }
                if (!isList) {
                    OutlinedTextField(
                        value = keyName,
                        onValueChange = { keyName = it },
                        label = { Text("键名") },
                        supportingText = liveMeta?.let { m ->
                            { Text("已识别：${m.zhName}" + if (m.description.isNotBlank()) " · ${m.description}" else "") }
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text("Tag 类型", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    types.forEach { t ->
                        FilterChip(
                            selected = tagType == t,
                            onClick = { tagType = t },
                            label = { Text(t, fontSize = 11.sp) },
                        )
                    }
                }
                if (tagType != "compound" && tagType != "list") {
                    OutlinedTextField(
                        value = valueStr,
                        onValueChange = { valueStr = it },
                        label = { Text("初始值") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = isList || keyName.isNotBlank(),
                onClick = { onAdd(keyName.trim(), tagType, valueStr, "compound") },
            ) { Text("添加") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun TagBadge(tagType: String) {
    val (label, color) = when (tagType) {
        "byte" -> "B" to Color(0xFF38BDF8)
        "short" -> "S" to Color(0xFF60A5FA)
        "int" -> "I" to Color(0xFF34D399)
        "long" -> "L" to Color(0xFF2DD4BF)
        "float" -> "F" to Color(0xFFFBBF24)
        "double" -> "D" to Color(0xFFF59E0B)
        "string" -> "T" to Color(0xFFA78BFA)
        "list" -> "[]" to Color(0xFFF472B6)
        "compound" -> "{}" to Color(0xFFFB7185)
        else -> "A" to Color(0xFF94A3B8)
    }
    Text(
        text = label,
        color = Color(0xFF0B0F14),
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
        modifier = Modifier
            .background(color, RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    )
}

private fun flattenNbtTree(
    root: NbtTreeNode,
    expanded: Set<String>,
    query: String,
    includeChineseInSearch: Boolean,
): List<FlattenedNbtRow> {
    val out = mutableListOf<FlattenedNbtRow>()

    fun matchesQuery(node: NbtTreeNode): Boolean {
        if (query.isEmpty()) return true
        if (node.name.contains(query, ignoreCase = true)) return true
        if (node.value?.contains(query, ignoreCase = true) == true) return true
        if (includeChineseInSearch) {
            val meta = NbtDictionary.lookup(node.name)
            if (meta != null && (meta.zhName.contains(query, ignoreCase = true) || meta.description.contains(query, ignoreCase = true))) {
                return true
            }
            val exp = NbtDictionary.explainValue(node.name, node.tagType, node.value)
            if (exp != null && exp.contains(query, ignoreCase = true)) return true
        }
        return node.children.any { matchesQuery(it) }
    }

    fun walk(node: NbtTreeNode, path: List<String>, depth: Int) {
        if (!matchesQuery(node)) return
        val key = path.joinToString("/")
        val meta = NbtDictionary.lookup(node.name)
        val explain = NbtDictionary.explainValue(node.name, node.tagType, node.value)
        out.add(FlattenedNbtRow(path, depth, node, key, meta, explain))
        val isContainer = node.tagType == "compound" || node.tagType == "list"
        if (isContainer && (key in expanded || query.isNotEmpty())) {
            node.children.forEachIndexed { idx, child ->
                val seg = if (node.tagType == "list") idx.toString() else child.name
                walk(child, path + seg, depth + 1)
            }
        }
    }

    walk(root, emptyList(), 0)
    return out
}
