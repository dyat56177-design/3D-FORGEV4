package app.forge3d.studio.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import java.io.File
import java.text.DateFormat
import java.util.Date

fun shareFiles(ctx: android.content.Context, files: List<File>) {
    if (files.isEmpty()) return
    val uris = ArrayList(files.map { FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", it) })
    val i = if (uris.size == 1) Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris[0]) else Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
    i.type = "*/*"; i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, "Share export"))
}

@Composable fun ProjectsDialog(vm: EditorViewModel) {
    val ctx = LocalContext.current
    val projects = remember(vm.showProjects, vm.rev.intValue) { vm.store.list() }
    var saveAs by remember { mutableStateOf(false) }; var newP by remember { mutableStateOf(false) }; var renameId by remember { mutableStateOf<String?>(null) }; var confirmDelete by remember { mutableStateOf<String?>(null) }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u ->
        if (u != null) { val n = ctx.contentResolver.query(u, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "model.glb"; vm.importModel(u, n); vm.showProjects = false } }
    Dialog2("Project", { vm.showProjects = false }) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Btn("New") { newP = true }; Btn("Save", true) { vm.saveProject() }; Btn("Save as…") { saveAs = true }
        }
        Section("Recent projects") {
            projects.forEach { p ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(RoundedCornerShape(8.dp)).background(if (p.id == vm.projectId) C.P2 else androidx.compose.ui.graphics.Color.Transparent).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { if (p.id != vm.projectId) { vm.autosaveNow(); vm.openProject(p.id); vm.recoveryPending = vm.store.hasRecovery(p.id) }; vm.showProjects = false }) {
                        Label(p.name + if (p.id == vm.projectId) "  (open)" else "", C.Tx, 12, FontWeight.SemiBold); Label(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(p.modified)), C.Dm, 10) }
                    Btn("Rename") { renameId = p.id }; Spacer(Modifier.width(4.dp)); Btn("Copy") { vm.duplicateProject(p.id) }; Spacer(Modifier.width(4.dp)); Btn("Delete", danger = true) { confirmDelete = p.id }
                }
            }
        }
        Section("Asset library") {
            Btn("Open asset library", modifier = Modifier.fillMaxWidth()) { vm.showAssets = true }
        }
        Section("Import") { Btn("Import model (GLB, GLTF, OBJ)", modifier = Modifier.fillMaxWidth()) { importer.launch("*/*") } }
        Section("Export") {
            Label("Choose a format to preview what will be exported before saving the files.", C.Dm, 10, modifier = Modifier.padding(bottom = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Btn("GLB", true, !vm.previewBusy) { vm.prepareExportPreview("glb") }; Btn("GLTF", enabled = !vm.previewBusy) { vm.prepareExportPreview("gltf") }; Btn("OBJ + MTL", enabled = !vm.previewBusy) { vm.prepareExportPreview("obj") } }
            if (vm.previewBusy) Label("Preparing preview…", C.Cyan, 11, modifier = Modifier.padding(top = 4.dp))
            if (vm.lastExport.isNotEmpty()) { Spacer(Modifier.height(6.dp)); Label("${vm.lastExport.size} file(s) ready · ${vm.lastExport.first().parentFile?.name}", C.Dm, 11); Spacer(Modifier.height(4.dp))
                Btn("Share exported files", modifier = Modifier.fillMaxWidth()) { shareFiles(ctx, vm.lastExport) } }
            Label("Exports keep geometry, UVs, normals, materials, texture images and hierarchy. OBJ has no hierarchy.", C.Dm, 10, modifier = Modifier.padding(top = 6.dp))
        }
    }
    if (saveAs) NameDialog("Save project as", vm.read { projectName } + " copy", { saveAs = false }) { vm.saveAs(it); saveAs = false }
    if (newP) NameDialog("New project", "Untitled", { newP = false }) { vm.newProject(it); newP = false; vm.showProjects = false }
    renameId?.let { id -> NameDialog("Rename project", vm.store.name(id), { renameId = null }) { vm.renameProject(id, it); renameId = null } }
    confirmDelete?.let { id -> Dialog2("Delete project?", { confirmDelete = null }) { Label("“${vm.store.name(id)}” and its textures will be removed from this device.", C.Tx, 12); Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Cancel") { confirmDelete = null }; Btn("Delete", danger = true) { vm.deleteProject(id); confirmDelete = null } } } }
}

@Composable fun SettingsDialog(vm: EditorViewModel) {
    val p = vm.prefs
    var auto by remember { mutableStateOf(p.autoQuality) }
    var orbit by remember { mutableFloatStateOf(p.orbitSens) }; var pan by remember { mutableFloatStateOf(p.panSens) }; var zoom by remember { mutableFloatStateOf(p.zoomSens) }
    var scale by remember { mutableFloatStateOf(p.renderScale) }; var circle by remember { mutableFloatStateOf(p.circleRadius) }
    Dialog2("Settings", { vm.showSettings = false }) {
        Section("Gestures") {
            Slide("Orbit", orbit, 0.3f..3f) { orbit = it; p.orbitSens = it }; Slide("Pan", pan, 0.3f..3f) { pan = it; p.panSens = it }; Slide("Zoom", zoom, 0.3f..3f) { zoom = it; p.zoomSens = it }
            Slide("Brush size", circle, 20f..120f, 0) { circle = it; p.circleRadius = it }
        }
        Section("Performance") {
            Toggle("Adaptive quality (lowers resolution when frames are slow)", auto) { auto = it; p.autoQuality = it }
            Slide("Render scale", scale, 0.5f..1f) { scale = it; p.renderScale = it; vm.applyScale?.invoke() }
            Label("Lower values draw fewer pixels and save battery. Frames are only drawn while you interact.", C.Dm, 10)
        }
        Section("Controls") {
            Label("One finger: orbit · Two fingers: zoom and pan · Tap: select · Long press: object menu · Drag a gizmo handle with Move, Rotate or Scale.", C.Dm, 11)
        }
        Spacer(Modifier.height(8.dp)); Btn("Done", true, modifier = Modifier.fillMaxWidth()) { vm.showSettings = false }
    }
}

@Composable fun RecoveryDialog(vm: EditorViewModel) {
    Dialog2("Recover unsaved work?", { vm.discardRecovery() }) {
        Label("Forge3D found an autosave that is newer than the saved project. This can happen after the app closed unexpectedly.", C.Tx, 12); Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Discard") { vm.discardRecovery() }; Btn("Restore", true) { vm.restoreRecovery() } }
    }
}

@Composable fun ApprovalDialog(a: Approval) {
    Dialog2("Allow AI to edit?", { a.result.complete(false) }) {
        Label("An external AI wants to run:", C.Dm, 11); Label(a.tool, C.Tx, 13, FontWeight.Bold); Spacer(Modifier.height(4.dp)); Label(a.summary, C.Dm, 10); Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Decline", danger = true) { a.result.complete(false) }; Btn("Allow", true) { a.result.complete(true) } }
    }
}

@Composable fun ExportPreviewDialog(vm: EditorViewModel, data: ExportPreviewData) {
    var yaw by remember { mutableFloatStateOf(0.6f) }; var pitch by remember { mutableFloatStateOf(0.4f) }; var zoom by remember { mutableFloatStateOf(1f) }
    Dialog2("Export preview · ${data.format.uppercase()}", { vm.exportPreview = null }) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canvas(Modifier.size(190.dp).clip(RoundedCornerShape(10.dp)).background(C.Bg).border(1.dp, C.Ln, RoundedCornerShape(10.dp))
                .pointerInput(Unit) { detectTransformGestures { _, pan, z, _ -> yaw += pan.x * 0.01f; pitch = (pitch + pan.y * 0.01f).coerceIn(-1.5f, 1.5f); zoom = (zoom * z).coerceIn(0.4f, 4f) } }) {
                val cy = Math.cos(yaw.toDouble()).toFloat(); val sy = Math.sin(yaw.toDouble()).toFloat(); val cp = Math.cos(pitch.toDouble()).toFloat(); val sp = Math.sin(pitch.toDouble()).toFloat()
                val s = size.minDimension * 0.34f * zoom; val l = data.lines
                fun pr(i: Int): Offset { val x = l[i]; val y = l[i + 1]; val z = l[i + 2]; val x1 = x * cy + z * sy; val z1 = -x * sy + z * cy; val y2 = y * cp - z1 * sp; return Offset(size.width / 2 + x1 * s, size.height / 2 - y2 * s) }
                var i = 0; while (i + 5 < l.size) { drawLine(Color(0xAA22D3EE), pr(i), pr(i + 3), strokeWidth = 1f); i += 6 }
            }
            Column(Modifier.weight(1f)) {
                Label("${data.verts} vertices · ${data.tris} triangles", C.Tx, 12); Label("${data.materials} materials · ${data.textures} textures", C.Tx, 12); Spacer(Modifier.height(4.dp))
                data.files.forEach { (n, sz) -> Label("$n  ·  ${if (sz > 1_000_000) fmt(sz / 1e6, 1) + " MB" else (sz / 1000).toString() + " KB"}", C.Dm, 11) }
            }
        }
        Spacer(Modifier.height(6.dp)); data.notes.forEach { Label("• $it", C.Dm, 10, modifier = Modifier.padding(bottom = 2.dp)) }
        Label("This wireframe is the exported file read back, so what you see is what the file contains.", C.Dm, 10, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Btn("Cancel") { vm.exportPreview = null }; Btn("Export", true) { vm.export(data.format); vm.exportPreview = null } }
    }
}

@Composable fun AssetLibraryDialog(vm: EditorViewModel) {
    val ctx = LocalContext.current; val items = remember(vm.showAssets) { vm.otherProjectTextures() }; val lib = remember(vm.showAssets, vm.rev.intValue) { vm.prefs.materialLibrary }
    Dialog2("Asset library", { vm.showAssets = false }) {
        Section("Materials") {
            if (lib.isEmpty()) Label("No saved materials. Use “Save to library” in the Material tab.", C.Dm, 11)
            lib.forEach { e -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(18.dp).background(runCatching { val c = forge3d.core.Colors.parse(e["color"]); Color(c[0], c[1], c[2]) }.getOrDefault(Color.Gray), RoundedCornerShape(4.dp))); Spacer(Modifier.width(8.dp))
                Label(e["name"].toString(), C.Tx, 12, modifier = Modifier.weight(1f)); Btn("Add") { vm.addFromLibrary(e) }; Spacer(Modifier.width(4.dp)); Btn("Remove", danger = true) { vm.prefs.materialLibrary = vm.prefs.materialLibrary.filter { it["name"] != e["name"] }; vm.bump() } } }
        }
        Section("Textures from other projects") {
            if (items.isEmpty()) Label("Other projects have no textures yet.", C.Dm, 11)
            items.forEach { a -> Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) { Label(a.name, C.Tx, 12); Label(a.projectName, C.Dm, 10) }; Btn("Import") { vm.importAssetTexture(a) } } }
        }
        Spacer(Modifier.height(4.dp)); Label("Textures you import into this project are copied, so the project stays self-contained.", C.Dm, 10)
    }
}
