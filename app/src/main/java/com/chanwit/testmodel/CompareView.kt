package com.chanwit.testmodel

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipInputStream
import kotlin.math.roundToInt

private fun isSupportedAsset(name: String): Boolean {
    val l = name.lowercase()
    return l.endsWith(".shp") || l.endsWith(".tem") || l.endsWith(".sno") ||
        l.endsWith(".des") || l.endsWith(".int")
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}

private fun loadCompareFromUri(context: Context, uri: Uri): List<ShpEntry> {
    val fileName = queryDisplayName(context, uri) ?: uri.lastPathSegment ?: "file"
    val out = mutableListOf<ShpEntry>()
    if (fileName.lowercase().endsWith(".zip")) {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            ZipInputStream(stream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && isSupportedAsset(entry.name)) {
                        val base = entry.name.substringAfterLast('/')
                        out.add(ShpEntry("zip:${entry.name}", base, zis.readBytes()))
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        }
    } else if (isSupportedAsset(fileName)) {
        context.contentResolver.openInputStream(uri)?.use { stream ->
            out.add(ShpEntry("file:$uri", fileName, stream.readBytes()))
        }
    }
    return out.sortedBy { it.name.lowercase() }
}

private fun loadCompareFromFolder(context: Context, treeUri: Uri): List<ShpEntry> {
    val dir = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
    val out = mutableListOf<ShpEntry>()
    for (doc in dir.listFiles()) {
        val name = doc.name ?: continue
        if (doc.isFile && isSupportedAsset(name)) {
            context.contentResolver.openInputStream(doc.uri)?.use { stream ->
                out.add(ShpEntry("doc:${doc.uri}", name, stream.readBytes()))
            }
        }
    }
    return out.sortedBy { it.name.lowercase() }
}

@Composable
fun CompareSplitScreen(
    paletteNames: List<String>,
    selectedPaletteName: String,
    onSelectPalette: (String) -> Unit,
    currentPalette: IntArray,
    selectedTeamColor: TeamColor,
    showGrid: Boolean,
    shadowAsBlack: Boolean,
    onExitCompare: () -> Unit
) {
    var syncMode by remember { mutableStateOf(true) }
    var sharedZoom by remember { mutableFloatStateOf(8f) }
    var sharedPan by remember { mutableStateOf(Offset.Zero) }
    var sharedFrame by remember { mutableIntStateOf(0) }
    var palMenuOpen by remember { mutableStateOf(false) }

    Column(modifier = Modifier.fillMaxSize().background(Color(0xFFF3F4F6))) {
        Surface(color = Color(0xFFE5E7EB), shadowElevation = 2.dp) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilledTonalButton(
                    onClick = onExitCompare,
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    modifier = Modifier.height(32.dp)
                ) {
                    Text("1 จอ", fontSize = 12.sp)
                }
                Text("โหมดเทียบ 2 จอ", fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.weight(1f))
                FilterChip(
                    selected = syncMode,
                    onClick = { syncMode = !syncMode },
                    label = { Text(if (syncMode) "ซิงก์: เปิด" else "ซิงก์: ปิด", fontSize = 11.sp) },
                    modifier = Modifier.height(30.dp)
                )
                Box {
                    OutlinedButton(
                        onClick = { palMenuOpen = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Text(selectedPaletteName.removeSuffix(".pal"), fontSize = 11.sp)
                    }
                    DropdownMenu(expanded = palMenuOpen, onDismissRequest = { palMenuOpen = false }) {
                        paletteNames.forEach { pn ->
                            DropdownMenuItem(
                                text = { Text(pn) },
                                onClick = {
                                    onSelectPalette(pn)
                                    palMenuOpen = false
                                }
                            )
                        }
                    }
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ซูม ${sharedZoom.roundToInt()}x", fontSize = 11.sp, modifier = Modifier.width(56.dp))
            Slider(
                value = sharedZoom,
                onValueChange = { sharedZoom = it },
                valueRange = 1f..20f,
                modifier = Modifier.weight(1f).height(24.dp)
            )
        }
        Row(modifier = Modifier.fillMaxSize()) {
            ComparePane(
                title = "ฝั่งซ้าย (A)",
                modifier = Modifier.weight(1f).fillMaxHeight(),
                currentPalette = currentPalette,
                selectedTeamColor = selectedTeamColor,
                showGrid = showGrid,
                shadowAsBlack = shadowAsBlack,
                syncMode = syncMode,
                sharedZoom = sharedZoom,
                sharedPan = sharedPan,
                onSharedPanChange = { sharedPan = it },
                sharedFrame = sharedFrame,
                onSharedFrameChange = { sharedFrame = it }
            )
            Box(modifier = Modifier.width(2.dp).fillMaxHeight().background(Color(0xFFDC2626)))
            ComparePane(
                title = "ฝั่งขวา (B)",
                modifier = Modifier.weight(1f).fillMaxHeight(),
                currentPalette = currentPalette,
                selectedTeamColor = selectedTeamColor,
                showGrid = showGrid,
                shadowAsBlack = shadowAsBlack,
                syncMode = syncMode,
                sharedZoom = sharedZoom,
                sharedPan = sharedPan,
                onSharedPanChange = { sharedPan = it },
                sharedFrame = sharedFrame,
                onSharedFrameChange = { sharedFrame = it }
            )
        }
    }
}

@Composable
private fun ComparePane(
    title: String,
    modifier: Modifier,
    currentPalette: IntArray,
    selectedTeamColor: TeamColor,
    showGrid: Boolean,
    shadowAsBlack: Boolean,
    syncMode: Boolean,
    sharedZoom: Float,
    sharedPan: Offset,
    onSharedPanChange: (Offset) -> Unit,
    sharedFrame: Int,
    onSharedFrameChange: (Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var entries by remember { mutableStateOf<List<ShpEntry>>(emptyList()) }
    var selectedEntry by remember { mutableStateOf<ShpEntry?>(null) }
    var parsedShp by remember { mutableStateOf<ShpFile?>(null) }
    var errMsg by remember { mutableStateOf<String?>(null) }
    var filterText by remember { mutableStateOf("") }
    var localFrame by remember { mutableIntStateOf(0) }
    var localPan by remember { mutableStateOf(Offset.Zero) }

    val activeFrame = if (syncMode) sharedFrame else localFrame
    val activePan = if (syncMode) sharedPan else localPan

    val fileLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { loadCompareFromUri(context, uri) }
                entries = loaded
                selectedEntry = loaded.firstOrNull()
                localFrame = 0
                if (syncMode) onSharedFrameChange(0)
            }
        }
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                val loaded = withContext(Dispatchers.IO) { loadCompareFromFolder(context, uri) }
                entries = loaded
                selectedEntry = loaded.firstOrNull()
                localFrame = 0
                if (syncMode) onSharedFrameChange(0)
            }
        }
    }

    LaunchedEffect(selectedEntry) {
        val e = selectedEntry ?: return@LaunchedEffect
        val res = withContext(Dispatchers.IO) { runCatching { ShpDecoder.parseAny(e.name, e.bytes) } }
        res.onSuccess {
            parsedShp = it
            errMsg = null
            localFrame = 0
        }.onFailure {
            parsedShp = null
            errMsg = it.message ?: "อ่านไฟล์ไม่สำเร็จ"
        }
    }

    val safeFrame = parsedShp?.let { activeFrame.coerceIn(0, (it.frames.size - 1).coerceAtLeast(0)) } ?: 0
    val bitmap = remember(parsedShp, safeFrame, currentPalette, selectedTeamColor, shadowAsBlack) {
        val shp = parsedShp ?: return@remember null
        if (shp.frames.isEmpty()) return@remember null
        ShpDecoder.renderFrame(shp.frames[safeFrame], shp.width, shp.height, currentPalette, selectedTeamColor, shadowAsBlack, shp.isTerrain)
    }

    Column(modifier = modifier.padding(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1)
            OutlinedButton(
                onClick = { fileLauncher.launch(arrayOf("*/*")) },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.height(26.dp)
            ) { Text("เปิด", fontSize = 10.sp) }
            OutlinedButton(
                onClick = { folderLauncher.launch(null) },
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                modifier = Modifier.height(26.dp)
            ) { Text("โฟลเดอร์", fontSize = 10.sp) }
        }
        Spacer(Modifier.height(4.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color.White, RoundedCornerShape(6.dp))
                .border(1.dp, Color(0xFFD1D5DB), RoundedCornerShape(6.dp))
                .pointerInput(syncMode) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        if (syncMode) onSharedPanChange(sharedPan + dragAmount)
                        else localPan += dragAmount
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            if (showGrid) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val step = 28.dp.toPx()
                    var x = 0f
                    while (x < size.width) {
                        drawLine(Color(0xFFE5E7EB), Offset(x, 0f), Offset(x, size.height), 1f)
                        x += step
                    }
                    var y = 0f
                    while (y < size.height) {
                        drawLine(Color(0xFFE5E7EB), Offset(0f, y), Offset(size.width, y), 1f)
                        y += step
                    }
                }
            }
            if (errMsg != null) {
                Text(errMsg!!, color = Color(0xFFDC2626), fontSize = 11.sp, modifier = Modifier.padding(6.dp))
            } else if (bitmap != null && parsedShp != null) {
                val shp = parsedShp!!
                val dw = (shp.width * sharedZoom).roundToInt().coerceAtLeast(1)
                val dh = (shp.height * sharedZoom).roundToInt().coerceAtLeast(1)
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = shp.name,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier
                        .offset { IntOffset(activePan.x.roundToInt(), activePan.y.roundToInt()) }
                        .size(
                            width = with(androidx.compose.ui.platform.LocalDensity.current) { dw.toDp() },
                            height = with(androidx.compose.ui.platform.LocalDensity.current) { dh.toDp() }
                        )
                )
                Text(
                    text = "${shp.name} (${safeFrame + 1}/${shp.frames.size})",
                    color = Color.White,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .background(Color(0xAA111827), RoundedCornerShape(4.dp))
                        .padding(horizontal = 5.dp, vertical = 2.dp)
                )
            } else {
                Text("กด 'เปิด' เพื่อเลือกไฟล์", color = Color.Gray, fontSize = 11.sp)
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = {
                    val maxF = (parsedShp?.frames?.size ?: 1) - 1
                    val next = if (safeFrame > 0) safeFrame - 1 else maxF.coerceAtLeast(0)
                    if (syncMode) onSharedFrameChange(next) else localFrame = next
                },
                modifier = Modifier.size(28.dp)
            ) { Icon(Icons.Default.SkipPrevious, contentDescription = "Prev", modifier = Modifier.size(16.dp)) }
            Text("${safeFrame}/${(parsedShp?.frames?.size ?: 1) - 1}", fontSize = 11.sp)
            IconButton(
                onClick = {
                    val maxF = (parsedShp?.frames?.size ?: 1) - 1
                    val next = if (safeFrame < maxF) safeFrame + 1 else 0
                    if (syncMode) onSharedFrameChange(next) else localFrame = next
                },
                modifier = Modifier.size(28.dp)
            ) { Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(16.dp)) }
        }
        OutlinedTextField(
            value = filterText,
            onValueChange = { filterText = it },
            placeholder = { Text("กรองชื่อ...", fontSize = 10.sp) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().height(44.dp),
            textStyle = LocalTextStyle.current.copy(fontSize = 11.sp)
        )
        val filtered = remember(entries, filterText) {
            if (filterText.isBlank()) entries else entries.filter { it.name.contains(filterText, ignoreCase = true) }
        }
        LazyColumn(modifier = Modifier.fillMaxWidth().height(130.dp)) {
            items(filtered, key = { it.id }) { item ->
                val isSel = item.id == selectedEntry?.id
                Text(
                    text = item.name,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSel) Color(0xFF93C5FD) else Color.Transparent)
                        .clickable { selectedEntry = item }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
        }
    }
}
