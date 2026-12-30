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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NbtTreeEditorScreen(
    state: AppUiState,
    vm: EditorViewModel,
) {
    val root = state.nbtTree
    val target = state.nbtTarget
    var query by remember { mutableStateOf("") }
    var expandedPaths by remember(target) { mutableStateOf(setOf("")) }
    var editTarget by remember { mutableStateOf<FlattenedNbtRow?>(null) }
    var addChildParent by remember { mutableStateOf<FlattenedNbtRow?>(null) }

    BackHandler {
        when {
            editTarget != null -> editTarget = null
            addChildParent != null -> addChildParent = null
            else -> vm.navigateTo(AppScreen.WORKBENCH)
        }
    }

    val rows = remember(root, expandedPaths, query) {
        if (root == null) emptyList()
        else flattenNbtTree(root, expandedPaths, query.trim())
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
                        Text("通用 NBT 树编辑器", style = MaterialTheme.typography.titleMedium)
                        Text(
                            target?.title ?: "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("过滤键名或值...") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 24.dp),
            ) {
                items(rows, key = { it.pathKey }) { row ->
                    val isContainer = row.node.tagType == "compound" || row.node.tagType == "list"
                    val isExpanded = row.pathKey in expandedPaths || query.isNotBlank()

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

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                row.node.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subText = if (isContainer) {
                                "${row.node.children.size} 项" + (row.node.elemType?.let { " ($it)" } ?: "")
                            } else {
                                row.node.value.orEmpty()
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
                                onClick = { vm.mutateNbtNode(row.path, "delete") },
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
        AlertDialog(
            onDismissRequest = { editTarget = null },
            title = { Text("修改 ${row.node.name} (${row.node.tagType})") },
            text = {
                OutlinedTextField(
                    value = valueInput,
                    onValueChange = { valueInput = it },
                    label = { Text("数值 / 字符串") },
                    modifier = Modifier.fillMaxWidth(),
                )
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

    addChildParent?.let { parentRow ->
        AddNbtChildDialog(
            isList = parentRow.node.tagType == "list",
            defaultElemType = parentRow.node.elemType ?: "string",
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
    onAdd: (keyName: String, tagType: String, value: String, elemType: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var keyName by remember { mutableStateOf("") }
    var tagType by remember { mutableStateOf(if (isList && defaultElemType != "end") defaultElemType else "string") }
    var valueStr by remember { mutableStateOf("") }
    val types = listOf("byte", "short", "int", "long", "float", "double", "string", "compound", "list")

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isList) "向 List 追加元素" else "向 Compound 添加字段") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isList) {
                    OutlinedTextField(
                        value = keyName,
                        onValueChange = { keyName = it },
                        label = { Text("键名") },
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
): List<FlattenedNbtRow> {
    val out = mutableListOf<FlattenedNbtRow>()

    fun matchesQuery(node: NbtTreeNode): Boolean {
        if (query.isEmpty()) return true
        if (node.name.contains(query, ignoreCase = true)) return true
        if (node.value?.contains(query, ignoreCase = true) == true) return true
        return node.children.any { matchesQuery(it) }
    }

    fun walk(node: NbtTreeNode, path: List<String>, depth: Int) {
        if (!matchesQuery(node)) return
        val key = path.joinToString("/")
        out.add(FlattenedNbtRow(path, depth, node, key))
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
