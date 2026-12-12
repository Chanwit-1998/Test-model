package com.chanwit.testmodel

import android.content.Context
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.zip.ZipInputStream
import kotlin.math.floor
import kotlin.math.roundToInt

data class ShpEntry(
    val id: String,
    val name: String,
    val bytes: ByteArray
)

private val SUPPORTED_EXTENSIONS = listOf(".shp", ".tem", ".sno", ".des")

private fun isSupportedSpriteFile(name: String): Boolean {
    return SUPPORTED_EXTENSIONS.any { name.endsWith(it, ignoreCase = true) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                ShpViewerApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShpViewerApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    // Palettes from assets
    val paletteNames = remember { listOf("temperat.pal", "snow.pal", "plains.pal") }
    var selectedPaletteName by remember { mutableStateOf("temperat.pal") }
    val currentPalette = remember(selectedPaletteName) {
        val bytes = context.assets.open("palettes/$selectedPaletteName").use { it.readBytes() }
        ShpDecoder.loadPalette(bytes)
    }

    // Loaded sprite entries
    var entries by remember { mutableStateOf<List<ShpEntry>>(emptyList()) }
    var selectedEntry by remember { mutableStateOf<ShpEntry?>(null) }
    var parsedShp by remember { mutableStateOf<ShpFile?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Filters & Display options
    var filterText by remember { mutableStateOf("") }
    var zoomScale by remember { mutableFloatStateOf(4f) }
    var selectedTeamColor by remember { mutableStateOf(TeamColor.RED) }
    var showGrid by remember { mutableStateOf(true) }
    var shadowAsBlack by remember { mutableStateOf(true) }
    var panOffset by remember { mutableStateOf(Offset.Zero) }

    // Playback state
    var frameIndex by remember { mutableIntStateOf(0) }
    var isCompareMode by remember { mutableStateOf(false) }
    var isPlaying by remember { mutableStateOf(false) }
    var tickMs by remember { mutableLongStateOf(120L) }

    // Editor state
    var isEditMode by remember { mutableStateOf(false) }
    var activeTool by remember { mutableStateOf(EditorTool.DRAW) }
    var activeColorIndex by remember { mutableIntStateOf(1) }
    var lastPickedIndex by remember { mutableIntStateOf(1) }
    var undoStack by remember { mutableStateOf<List<List<ByteArray>>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<List<ByteArray>>>(emptyList()) }
    var showPaletteDialog by remember { mutableStateOf(false) }
    var showReplaceDialog by remember { mutableStateOf(false) }

    // Dropdown states
    var paletteMenuOpen by remember { mutableStateOf(false) }
    var teamMenuOpen by remember { mutableStateOf(false) }

    fun pushUndo(currentFrames: List<ByteArray>) {
        val snap = currentFrames.map { it.copyOf() }
        undoStack = (undoStack + listOf(snap)).takeLast(15)
        redoStack = emptyList()
    }

    fun applyNewFrames(newFrames: List<ByteArray>) {
        val shp = parsedShp ?: return
        pushUndo(shp.frames)
        parsedShp = shp.copy(frames = newFrames)
    }

    // Load built-in samples on first start
    LaunchedEffect(Unit) {
        val samples = withContext(Dispatchers.IO) {
            listOf("e1.shp", "e2.shp").mapNotNull { fn ->
                runCatching {
                    val b = context.assets.open("samples/$fn").use { it.readBytes() }
                    ShpEntry(id = "sample:$fn", name = fn, bytes = b)
                }.getOrNull()
            }
        }
        entries = samples
        selectedEntry = samples.firstOrNull()
    }

    // Parse selected sprite
    LaunchedEffect(selectedEntry) {
        val entry = selectedEntry ?: return@LaunchedEffect
        isPlaying = false
        frameIndex = 0
        panOffset = Offset.Zero
        errorMessage = null
        undoStack = emptyList()
        redoStack = emptyList()
        val result = withContext(Dispatchers.Default) {
            runCatching { ShpDecoder.parseSprite(entry.name, entry.bytes) }
        }
        result.onSuccess {
            parsedShp = it
        }.onFailure {
            parsedShp = null
            errorMessage = it.message ?: "ไม่สามารถเปิดไฟล์ ${entry.name} ได้"
        }
    }

    // Animation loop
    LaunchedEffect(isPlaying, parsedShp, tickMs) {
        val shp = parsedShp ?: return@LaunchedEffect
        if (isPlaying && shp.frames.size > 1) {
            while (true) {
                delay(tickMs)
                frameIndex = (frameIndex + 1) % shp.frames.size
            }
        }
    }

    // File picker
    val openFilesLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { readUrisToEntries(context, uris) }
            if (loaded.isNotEmpty()) {
                entries = loaded
                selectedEntry = loaded.first()
            } else {
                errorMessage = "ไม่พบไฟล์ .shp/.tem/.sno ในรายการที่เลือก"
            }
        }
    }

    // Folder picker
    val openFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { treeUri: Uri? ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { readFolderToEntries(context, treeUri) }
            if (loaded.isNotEmpty()) {
                entries = loaded
                selectedEntry = loaded.first()
            } else {
                errorMessage = "ไม่พบไฟล์ .shp/.tem/.sno ในโฟลเดอร์นี้"
            }
        }
    }

    // Import PNG into current frame
    val importPngLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        val shp = parsedShp ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val imported = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream) ?: return@use null
                    val quantized = ShpEncoder.quantizeBitmapToPalette(
                        src = bmp,
                        targetWidth = shp.width,
                        targetHeight = shp.height,
                        palette = currentPalette,
                        isTerrain = shp.isTerrain
                    )
                    bmp.recycle()
                    quantized
                }
            }
            if (imported != null) {
                val safeIdx = frameIndex.coerceIn(0, shp.frames.lastIndex)
                val updated = shp.frames.mapIndexed { i, f -> if (i == safeIdx) imported else f }
                applyNewFrames(updated)
                Toast.makeText(context, "นำเข้า PNG ลงเฟรม $safeIdx แล้ว", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "ไม่สามารถอ่านรูปภาพได้", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Export / Save file
    val saveFileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val shp = parsedShp ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val encoded = ShpEncoder.encodeSprite(shp)
                    context.contentResolver.openOutputStream(uri)?.use { it.write(encoded) }
                    encoded
                }
            }
            ok.onSuccess { encoded ->
                selectedEntry?.let { cur ->
                    val updatedEntry = cur.copy(bytes = encoded)
                    entries = entries.map { if (it.id == cur.id) updatedEntry else it }
                }
                Toast.makeText(context, "บันทึกไฟล์เรียบร้อยแล้ว", Toast.LENGTH_SHORT).show()
            }.onFailure {
                Toast.makeText(context, "บันทึกไม่สำเร็จ: ${it.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val filteredEntries = remember(entries, filterText) {
        if (filterText.isBlank()) entries
        else entries.filter { it.name.contains(filterText.trim(), ignoreCase = true) }
    }

    if (showPaletteDialog) {
        PaletteGridDialog(
            palette = currentPalette,
            selectedIndex = activeColorIndex,
            onSelect = { idx ->
                activeColorIndex = idx
                if (idx == 0) activeTool = EditorTool.ERASE else if (activeTool == EditorTool.ERASE) activeTool = EditorTool.DRAW
                showPaletteDialog = false
            },
            onDismiss = { showPaletteDialog = false }
        )
    }

    if (showReplaceDialog && parsedShp != null) {
        ColorReplaceDialog(
            palette = currentPalette,
            initialFromIndex = lastPickedIndex,
            initialToIndex = activeColorIndex,
            totalFrames = parsedShp!!.frames.size,
            onApply = { fromIdx, toIdx, allFrames ->
                val shp = parsedShp ?: return@ColorReplaceDialog
                val safeIdx = frameIndex.coerceIn(0, shp.frames.lastIndex)
                applyNewFrames(ShpEncoder.replaceColor(shp.frames, safeIdx, fromIdx, toIdx, allFrames))
                showReplaceDialog = false
            },
            onDismiss = { showReplaceDialog = false }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFC0C0C0))
            .systemBarsPadding()
            .padding(6.dp)
    ) {
        // Top Header & Controls
        Surface(
            color = Color(0xFFD4D0C8),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF808080), RoundedCornerShape(4.dp))
        ) {
            Column(modifier = Modifier.padding(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "Test-model (.shp/.tem/.sno)",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.Black,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { openFilesLauncher.launch(arrayOf("*/*")) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.FileOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("เปิด/.zip", fontSize = 12.sp)
                    }
                    OutlinedButton(
                        onClick = { openFolderLauncher.launch(null) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("โฟลเดอร์", fontSize = 12.sp)
                    }
                    FilledTonalIconToggleButton(
                        checked = isEditMode,
                        onCheckedChange = {
                            isEditMode = it
                            if (it) isPlaying = false
                        },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "โหมดแก้ไข",
                            tint = if (isEditMode) Color(0xFF1565C0) else Color.DarkGray,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Zoom, Palette, Team Color, Grid, Shadow
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("ซูม ${zoomScale.roundToInt()}x", fontSize = 12.sp, color = Color.Black)
                    Slider(
                        value = zoomScale,
                        onValueChange = { zoomScale = it },
                        valueRange = 1f..16f,
                        modifier = Modifier.weight(1f).height(28.dp)
                    )

                    Box {
                        OutlinedButton(
                            onClick = { paletteMenuOpen = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Text(selectedPaletteName.removeSuffix(".pal"), fontSize = 12.sp)
                        }
                        DropdownMenu(expanded = paletteMenuOpen, onDismissRequest = { paletteMenuOpen = false }) {
                            paletteNames.forEach { pal ->
                                DropdownMenuItem(
                                    text = { Text(pal) },
                                    onClick = {
                                        selectedPaletteName = pal
                                        paletteMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    Box {
                        val swatchColor = if (selectedTeamColor == TeamColor.NONE) Color.Gray else Color(selectedTeamColor.baseColor)
                        OutlinedButton(
                            onClick = { teamMenuOpen = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            modifier = Modifier.height(32.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(14.dp)
                                    .background(swatchColor, RoundedCornerShape(2.dp))
                                    .border(1.dp, Color.Black, RoundedCornerShape(2.dp))
                            )
                        }
                        DropdownMenu(expanded = teamMenuOpen, onDismissRequest = { teamMenuOpen = false }) {
                            TeamColor.entries.forEach { tc ->
                                DropdownMenuItem(
                                    text = { Text(tc.label) },
                                    onClick = {
                                        selectedTeamColor = tc
                                        teamMenuOpen = false
                                    }
                                )
                            }
                        }
                    }

                    IconButton(onClick = { showGrid = !showGrid }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.GridOn,
                            contentDescription = "Grid",
                            tint = if (showGrid) Color(0xFF1565C0) else Color.Gray
                        )
                    }

                    IconButton(onClick = { shadowAsBlack = !shadowAsBlack }, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Default.Contrast,
                            contentDescription = "Shadow",
                            tint = if (shadowAsBlack) Color.Black else Color(0xFF2E7D32)
                        )
                    }
                }
            }
        }

        if (isEditMode && parsedShp != null) {
            Spacer(Modifier.height(4.dp))
            EditorToolbar(
                activeTool = activeTool,
                onSelectTool = { activeTool = it },
                activeColorIndex = activeColorIndex,
                palette = currentPalette,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                onOpenPalette = { showPaletteDialog = true },
                onUndo = {
                    val shp = parsedShp ?: return@EditorToolbar
                    if (undoStack.isNotEmpty()) {
                        val prev = undoStack.last()
                        undoStack = undoStack.dropLast(1)
                        redoStack = (redoStack + listOf(shp.frames.map { it.copyOf() })).takeLast(15)
                        parsedShp = shp.copy(frames = prev)
                    }
                },
                onRedo = {
                    val shp = parsedShp ?: return@EditorToolbar
                    if (redoStack.isNotEmpty()) {
                        val next = redoStack.last()
                        redoStack = redoStack.dropLast(1)
                        undoStack = (undoStack + listOf(shp.frames.map { it.copyOf() })).takeLast(15)
                        parsedShp = shp.copy(frames = next)
                    }
                },
                onFlip = {
                    val shp = parsedShp ?: return@EditorToolbar
                    val safeIdx = frameIndex.coerceIn(0, shp.frames.lastIndex)
                    applyNewFrames(ShpEncoder.flipHorizontal(shp.frames, shp.width, shp.height, safeIdx, false))
                },
                onOpenReplaceColor = { showReplaceDialog = true },
                onImportPng = { importPngLauncher.launch(arrayOf("image/*")) },
                onSaveFile = { saveFileLauncher.launch(parsedShp?.name ?: "edited.shp") }
            )
        }

        Spacer(Modifier.height(6.dp))

        val handlePixelTouch: (Int, Int, Boolean) -> Unit = { px, py, pushHistory ->
            val shp = parsedShp
            if (shp != null && shp.frames.isNotEmpty() && px in 0 until shp.width && py in 0 until shp.height) {
                val safeIdx = frameIndex.coerceIn(0, shp.frames.lastIndex)
                val pos = py * shp.width + px
                val curFrame = shp.frames[safeIdx]
                if (pos in curFrame.indices) {
                    when (activeTool) {
                        EditorTool.EYEDROP -> {
                            val picked = curFrame[pos].toInt() and 0xFF
                            activeColorIndex = picked
                            lastPickedIndex = picked
                            activeTool = if (picked == 0) EditorTool.ERASE else EditorTool.DRAW
                        }
                        EditorTool.FILL -> {
                            if (pushHistory) {
                                val filled = ShpEncoder.floodFill(curFrame, shp.width, shp.height, px, py, activeColorIndex)
                                val updated = shp.frames.mapIndexed { i, f -> if (i == safeIdx) filled else f }
                                applyNewFrames(updated)
                            }
                        }
                        EditorTool.DRAW, EditorTool.ERASE -> {
                            val targetByte = (if (activeTool == EditorTool.ERASE) 0 else activeColorIndex).toByte()
                            if (curFrame[pos] != targetByte) {
                                if (pushHistory) pushUndo(shp.frames)
                                val updatedFrame = curFrame.copyOf()
                                updatedFrame[pos] = targetByte
                                parsedShp = shp.copy(frames = shp.frames.mapIndexed { i, f -> if (i == safeIdx) updatedFrame else f })
                            }
                        }
                        EditorTool.PAN -> Unit
                    }
                }
            }
        }

        // Main Content Area
        if (isLandscape) {
            Row(modifier = Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FileListPanel(
                    entries = filteredEntries,
                    selectedEntry = selectedEntry,
                    filterText = filterText,
                    onFilterChange = { filterText = it },
                    onSelect = { selectedEntry = it },
                    modifier = Modifier.width(210.dp).fillMaxHeight()
                )
                PreviewPanel(
                    shp = parsedShp,
                    frameIndex = frameIndex,
                    palette = currentPalette,
                    teamColor = selectedTeamColor,
                    zoomScale = zoomScale,
                    showGrid = showGrid,
                    shadowAsBlack = shadowAsBlack,
                    panOffset = panOffset,
                    isEditMode = isEditMode,
                    activeTool = activeTool,
                    onPan = { panOffset += it },
                    onPixelTouch = handlePixelTouch,
                    errorMessage = errorMessage,
                    modifier = Modifier.weight(1f).fillMaxHeight()
                )
            }
        } else {
            Column(modifier = Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                PreviewPanel(
                    shp = parsedShp,
                    frameIndex = frameIndex,
                    palette = currentPalette,
                    teamColor = selectedTeamColor,
                    zoomScale = zoomScale,
                    showGrid = showGrid,
                    shadowAsBlack = shadowAsBlack,
                    panOffset = panOffset,
                    isEditMode = isEditMode,
                    activeTool = activeTool,
                    onPan = { panOffset += it },
                    onPixelTouch = handlePixelTouch,
                    errorMessage = errorMessage,
                    modifier = Modifier.weight(1.4f).fillMaxWidth()
                )
                FileListPanel(
                    entries = filteredEntries,
                    selectedEntry = selectedEntry,
                    filterText = filterText,
                    onFilterChange = { filterText = it },
                    onSelect = { selectedEntry = it },
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // Bottom Playback Bar
        Surface(
            color = Color(0xFFD4D0C8),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, Color(0xFF808080), RoundedCornerShape(4.dp))
        ) {
            val totalFrames = parsedShp?.frames?.size ?: 0
            val maxIndex = (totalFrames - 1).coerceAtLeast(0)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp)
            ) {
                IconButton(
                    onClick = {
                        isPlaying = false
                        if (totalFrames > 0) frameIndex = (frameIndex - 1 + totalFrames) % totalFrames
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.SkipPrevious, contentDescription = "Prev")
                }

                IconButton(
                    onClick = { if (totalFrames > 1 && !isEditMode) isPlaying = !isPlaying },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = "Play/Pause"
                    )
                }

                IconButton(
                    onClick = {
                        isPlaying = false
                        frameIndex = 0
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.Stop, contentDescription = "Stop")
                }

                IconButton(
                    onClick = {
                        isPlaying = false
                        if (totalFrames > 0) frameIndex = (frameIndex + 1) % totalFrames
                    },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(Icons.Default.SkipNext, contentDescription = "Next")
                }

                Slider(
                    value = frameIndex.toFloat().coerceIn(0f, maxIndex.toFloat().coerceAtLeast(1f)),
                    onValueChange = {
                        isPlaying = false
                        frameIndex = it.roundToInt().coerceIn(0, maxIndex)
                    },
                    valueRange = 0f..maxIndex.toFloat().coerceAtLeast(1f),
                    enabled = totalFrames > 1,
                    modifier = Modifier.weight(1f).height(28.dp)
                )

                Text(
                    text = "$frameIndex / $maxIndex",
                    fontSize = 12.sp,
                    color = Color.Black,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )

                TextButton(
                    onClick = {
                        tickMs = when (tickMs) {
                            80L -> 120L
                            120L -> 220L
                            else -> 80L
                        }
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Text("${tickMs}ms", fontSize = 11.sp)
                }
            }
        }
    }
}

@Composable
fun FileListPanel(
    entries: List<ShpEntry>,
    selectedEntry: ShpEntry?,
    filterText: String,
    onFilterChange: (String) -> Unit,
    onSelect: (ShpEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(Color.White)
            .border(1.dp, Color(0xFF808080))
            .padding(4.dp)
    ) {
        OutlinedTextField(
            value = filterText,
            onValueChange = onFilterChange,
            placeholder = { Text("กรองตามชื่อ (.shp/.tem/.sno)", fontSize = 12.sp) },
            singleLine = true,
            textStyle = LocalTextStyle.current.copy(fontSize = 13.sp),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(4.dp))
        Lazyif (isCompareMode) {
        CompareSplitScreen(
            paletteNames = paletteNames,
            selectedPaletteName = selectedPaletteName,
            onSelectPalette = { selectedPaletteName = it },
            currentPalette = currentPalette,
            selectedTeamColor = selectedTeamColor,
            showGrid = showGrid,
            shadowAsBlack = shadowAsBlack,
            onExitCompare = { isCompareMode = false }
        )
        return
    }
    Column(modifier = Modifier.fillMaxSize()) {
            items(entries, key = { it.id }) { item ->
                val isSelected = item.id == selectedEntry?.id
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isSelected) Color(0xFF90CAF9) else Color.Transparent)
                        .clickable { onSelect(item) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = item.name,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = Color.Black
                    )
                }
            }
        }
    }
}

@Composable
fun PreviewPanel(
    shp: ShpFile?,
    frameIndex: Int,
    palette: IntArray,
    teamColor: TeamColor,
    zoomScale: Float,
    showGrid: Boolean,
    shadowAsBlack: Boolean,
    panOffset: Offset,
    isEditMode: Boolean,
    activeTool: EditorTool,
    onPan: (Offset) -> Unit,
    onPixelTouch: (px: Int, py: Int, pushHistory: Boolean) -> Unit,
    errorMessage: String?,
    modifier: Modifier = Modifier
) {
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    fun offsetToPixel(pos: Offset): Pair<Int, Int>? {
        val s = shp ?: return null
        if (boxSize.width == 0 || boxSize.height == 0) return null
        val dstW = (s.width * zoomScale).roundToInt().coerceAtLeast(1)
        val dstH = (s.height * zoomScale).roundToInt().coerceAtLeast(1)
        val cx = ((boxSize.width - dstW) / 2f + panOffset.x).roundToInt()
        val cy = ((boxSize.height - dstH) / 2f + panOffset.y).roundToInt()
        val px = floor((pos.x - cx) / zoomScale).toInt()
        val py = floor((pos.y - cy) / zoomScale).toInt()
        return if (px in 0 until s.width && py in 0 until s.height) px to py else null
    }

    Box(
        modifier = modifier
            .background(Color.White)
            .border(if (isEditMode) 2.dp else 1.dp, if (isEditMode) Color(0xFF1565C0) else Color(0xFF808080))
            .pointerInput(isEditMode, activeTool, shp, zoomScale, panOffset, frameIndex) {
                boxSize = size
                if (!isEditMode || activeTool == EditorTool.PAN) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        onPan(dragAmount)
                    }
                } else {
                    detectDragGestures(
                        onDragStart = { start ->
                            offsetToPixel(start)?.let { (px, py) -> onPixelTouch(px, py, true) }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            offsetToPixel(change.position)?.let { (px, py) -> onPixelTouch(px, py, false) }
                        }
                    )
                }
            }
            .pointerInput(isEditMode, activeTool, shp, zoomScale, panOffset, frameIndex) {
                boxSize = size
                if (isEditMode && activeTool != EditorTool.PAN) {
                    detectTapGestures { tap ->
                        offsetToPixel(tap)?.let { (px, py) -> onPixelTouch(px, py, true) }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        if (showGrid) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val step = 48.dp.toPx()
                var x = 0f
                while (x < size.width) {
                    drawLine(Color(0xFFE0E0E0), Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                    x += step
                }
                var y = 0f
                while (y < size.height) {
                    drawLine(Color(0xFFE0E0E0), Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                    y += step
                }
            }
        }

        if (errorMessage != null) {
            Text(errorMessage, color = Color.Red, fontSize = 13.sp, modifier = Modifier.padding(16.dp))
        } else if (shp != null && shp.frames.isNotEmpty()) {
            val safeIdx = frameIndex.coerceIn(0, shp.frames.lastIndex)
            val bitmap = remember(shp, safeIdx, palette, teamColor, shadowAsBlack) {
                ShpDecoder.renderFrame(
                    indices = shp.frames[safeIdx],
                    width = shp.width,
                    height = shp.height,
                    palette = palette,
                    teamColor = teamColor,
                    shadowAsBlack = shadowAsBlack,
                    isTerrain = shp.isTerrain
                ).asImageBitmap()
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val dstW = (shp.width * zoomScale).roundToInt().coerceAtLeast(1)
                val dstH = (shp.height * zoomScale).roundToInt().coerceAtLeast(1)
                val cx = ((size.width - dstW) / 2f + panOffset.x).roundToInt()
                val cy = ((size.height - dstH) / 2f + panOffset.y).roundToInt()
                drawImage(
                    image = bitmap,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(shp.width, shp.height),
                    dstOffset = IntOffset(cx, cy),
                    dstSize = IntSize(dstW, dstH),
                    filterQuality = FilterQuality.None
                )

                if (isEditMode && zoomScale >= 6f) {
                    for (px in 0..shp.width) {
                        val lx = cx + px * zoomScale
                        drawLine(Color(0x33000000), Offset(lx, cy.toFloat()), Offset(lx, (cy + dstH).toFloat()), strokeWidth = 1f)
                    }
                    for (py in 0..shp.height) {
                        val ly = cy + py * zoomScale
                        drawLine(Color(0x33000000), Offset(cx.toFloat(), ly), Offset((cx + dstW).toFloat(), ly), strokeWidth = 1f)
                    }
                }
            }

            Surface(
                color = Color(0xCC333333),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                Text(
                    text = "${shp.name} | ${shp.width}x${shp.height} | ${shp.frames.size} เฟรม",
                    color = Color.White,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        } else {
            Text("เลือกไฟล์ .shp/.tem/.sno เพื่อแสดงผล", color = Color.Gray, fontSize = 13.sp)
        }
    }
}

private fun readUrisToEntries(context: Context, uris: List<Uri>): List<ShpEntry> {
    val result = mutableListOf<ShpEntry>()
    for (uri in uris) {
        val name = queryFileName(context, uri) ?: "model.shp"
        if (name.endsWith(".zip", ignoreCase = true)) {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                ZipInputStream(stream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory && isSupportedSpriteFile(entry.name)) {
                            val shortName = entry.name.substringAfterLast('/')
                            result.add(ShpEntry(id = "${uri}:${entry.name}", name = shortName, bytes = zis.readBytes()))
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
        } else if (isSupportedSpriteFile(name)) {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                result.add(ShpEntry(id = uri.toString(), name = name, bytes = stream.readBytes()))
            }
        }
    }
    return result.sortedBy { it.name.lowercase() }
}

private fun readFolderToEntries(context: Context, treeUri: Uri): List<ShpEntry> {
    val doc = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
    val result = mutableListOf<ShpEntry>()
    doc.listFiles().forEach { file ->
        val name = file.name ?: return@forEach
        if (file.isFile && isSupportedSpriteFile(name)) {
            context.contentResolver.openInputStream(file.uri)?.use { stream ->
                result.add(ShpEntry(id = file.uri.toString(), name = name, bytes = stream.readBytes()))
            }
        }
    }
    return result.sortedBy { it.name.lowercase() }
}

private fun queryFileName(context: Context, uri: Uri): String? {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (idx >= 0 && cursor.moveToFirst()) return cursor.getString(idx)
    }
    return uri.lastPathSegment?.substringAfterLast('/')
}
