package com.chanwit.testmodel

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

enum class EditorTool(val label: String) {
    DRAW("วาด"),
    ERASE("ลบ"),
    EYEDROP("ดูดสี"),
    FILL("เทสี"),
    PAN("เลื่อน")
}

@Composable
fun EditorToolbar(
    activeTool: EditorTool,
    onSelectTool: (EditorTool) -> Unit,
    activeColorIndex: Int,
    palette: IntArray,
    canUndo: Boolean,
    canRedo: Boolean,
    onOpenPalette: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onFlip: () -> Unit,
    onOpenReplaceColor: () -> Unit,
    onImportPng: () -> Unit,
    onSaveFile: () -> Unit
) {
    Surface(
        color = Color(0xFFE6E2D8),
        shape = RoundedCornerShape(4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Color(0xFF808080), RoundedCornerShape(4.dp))
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            val activeColor = if (activeColorIndex == 0) Color.Transparent else Color(palette[activeColorIndex.coerceIn(0, 255)])
            OutlinedButton(
                onClick = onOpenPalette,
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .background(if (activeColorIndex == 0) Color.White else activeColor, RoundedCornerShape(2.dp))
                        .border(1.dp, Color.Black, RoundedCornerShape(2.dp))
                )
                Spacer(Modifier.width(4.dp))
                Text("#$activeColorIndex", fontSize = 11.sp, color = Color.Black)
            }

            ToolIconButton(EditorTool.DRAW, activeTool, Icons.Default.Brush, onSelectTool)
            ToolIconButton(EditorTool.ERASE, activeTool, Icons.Default.CleaningServices, onSelectTool)
            ToolIconButton(EditorTool.EYEDROP, activeTool, Icons.Default.Colorize, onSelectTool)
            ToolIconButton(EditorTool.FILL, activeTool, Icons.Default.FormatColorFill, onSelectTool)
            ToolIconButton(EditorTool.PAN, activeTool, Icons.Default.PanTool, onSelectTool)

            VerticalDivider(modifier = Modifier.height(22.dp), color = Color(0xFF999999))

            IconButton(onClick = onUndo, enabled = canUndo, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Undo, contentDescription = "Undo", tint = if (canUndo) Color.Black else Color.Gray)
            }
            IconButton(onClick = onRedo, enabled = canRedo, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Redo, contentDescription = "Redo", tint = if (canRedo) Color.Black else Color.Gray)
            }

            VerticalDivider(modifier = Modifier.height(22.dp), color = Color(0xFF999999))

            IconButton(onClick = onFlip, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.Flip, contentDescription = "พลิกภาพ", tint = Color.Black)
            }
            IconButton(onClick = onOpenReplaceColor, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.SwapHoriz, contentDescription = "แทนที่สี", tint = Color.Black)
            }
            IconButton(onClick = onImportPng, modifier = Modifier.size(32.dp)) {
                Icon(Icons.Default.AddPhotoAlternate, contentDescription = "นำเข้า PNG", tint = Color(0xFF1565C0))
            }
            Button(
                onClick = onSaveFile,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                modifier = Modifier.height(32.dp)
            ) {
                Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("บันทึก", fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ToolIconButton(
    tool: EditorTool,
    activeTool: EditorTool,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onSelect: (EditorTool) -> Unit
) {
    val selected = tool == activeTool
    IconButton(
        onClick = { onSelect(tool) },
        modifier = Modifier
            .size(32.dp)
            .background(if (selected) Color(0xFF1565C0) else Color.Transparent, RoundedCornerShape(4.dp))
    ) {
        Icon(
            imageVector = icon,
            contentDescription = tool.label,
            tint = if (selected) Color.White else Color.Black,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
fun PaletteGridDialog(
    palette: IntArray,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("เลือกสีจากพาเลต (0 = โปร่งใส)", fontSize = 15.sp, fontWeight = FontWeight.Bold) },
        text = {
            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.height(300.dp)
            ) {
                items(256) { idx ->
                    val isSel = idx == selectedIndex
                    val bg = if (idx == 0) Color.White else Color(palette[idx])
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .aspectRatio(1f)
                            .background(bg, RoundedCornerShape(2.dp))
                            .border(
                                width = if (isSel) 2.dp else 1.dp,
                                color = if (isSel) Color.Red else Color(0xFF666666),
                                shape = RoundedCornerShape(2.dp)
                            )
                            .clickable { onSelect(idx) }
                    ) {
                        if (idx == 0) {
                            Text("0", fontSize = 10.sp, color = Color.Black, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("ปิด") }
        }
    )
}

@Composable
fun ColorReplaceDialog(
    palette: IntArray,
    initialFromIndex: Int,
    initialToIndex: Int,
    totalFrames: Int,
    onApply: (fromIdx: Int, toIdx: Int, allFrames: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var fromIdx by remember { mutableIntStateOf(initialFromIndex.coerceIn(0, 255)) }
    var toIdx by remember { mutableIntStateOf(initialToIndex.coerceIn(0, 255)) }
    var applyAll by remember { mutableStateOf(totalFrames > 1) }
    var pickingFor by remember { mutableStateOf<String?>(null) }

    if (pickingFor != null) {
        PaletteGridDialog(
            palette = palette,
            selectedIndex = if (pickingFor == "from") fromIdx else toIdx,
            onSelect = { idx ->
                if (pickingFor == "from") fromIdx = idx else toIdx = idx
                pickingFor = null
            },
            onDismiss = { pickingFor = null }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("แทนที่สี", fontSize = 16.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("สีเดิม:", fontSize = 13.sp)
                    OutlinedButton(onClick = { pickingFor = "from" }) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .background(if (fromIdx == 0) Color.White else Color(palette[fromIdx]))
                                .border(1.dp, Color.Black)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Index #$fromIdx", fontSize = 12.sp)
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("เปลี่ยนเป็น:", fontSize = 13.sp)
                    OutlinedButton(onClick = { pickingFor = "to" }) {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .background(if (toIdx == 0) Color.White else Color(palette[toIdx]))
                                .border(1.dp, Color.Black)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Index #$toIdx", fontSize = 12.sp)
                    }
                }
                if (totalFrames > 1) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { applyAll = !applyAll }
                    ) {
                        Checkbox(checked = applyAll, onCheckedChange = { applyAll = it })
                        Text("ใช้กับทุกเฟรม ($totalFrames เฟรม)", fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(fromIdx, toIdx, applyAll) }) {
                Text("เปลี่ยนสี")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("ยกเลิก") }
        }
    )
}
