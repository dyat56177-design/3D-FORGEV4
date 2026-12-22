package app.forge3d.studio.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import app.forge3d.studio.gl.ViewportView
import forge3d.core.*
import kotlinx.coroutines.delay

@Composable fun EditorScreen(vm: EditorViewModel) {
    Box(Modifier.fillMaxSize().background(C.Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(Modifier.fillMaxSize()) {
            ToolRail(vm)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                AndroidView(factory = { ViewportView(it, vm) }, modifier = Modifier.fillMaxSize())
                SelectionOverlay(vm)
                TopBar(vm, Modifier.align(Alignment.TopStart))
                OperatorPanel(vm, Modifier.align(Alignment.BottomStart))
                StatusLine(vm, Modifier.align(Alignment.BottomEnd))
                ContextMenuHost(vm)
                // Always reachable, even when nothing is selected and the modifier panel is hidden.
                if (vm.drawMode) Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).clip(RoundedCornerShape(10.dp)).background(C.P2).border(1.dp, C.Cyan, RoundedCornerShape(10.dp)).clickable { vm.drawMode = false }.padding(horizontal = 16.dp, vertical = 10.dp)) { Label("Stop drawing", C.Tx, 12) }
                vm.message?.let { m ->
                    LaunchedEffect(m) { delay(3200); if (vm.message == m) vm.message = null }
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp).clip(RoundedCornerShape(10.dp)).background(C.P2).border(1.dp, C.Ln, RoundedCornerShape(10.dp)).padding(horizontal = 14.dp, vertical = 9.dp)) { Label(m, C.Tx, 12) }
                }
            }
            AnimatedVisibility(vm.drawerOpen, enter = expandHorizontally(), exit = shrinkHorizontally()) { Drawer(vm) }
        }
        if (vm.showProjects) ProjectsDialog(vm)
        if (vm.showSettings) SettingsDialog(vm)
        if (vm.showPrimitive) PrimitiveDialog(vm)
        if (vm.recoveryPending) RecoveryDialog(vm)
        vm.exportPreview?.let { ExportPreviewDialog(vm, it) }
        if (vm.showAssets) AssetLibraryDialog(vm)
        vm.pendingApproval?.let { ApprovalDialog(it) }
    }
}

@Composable private fun ToolRail(vm: EditorViewModel) {
    var opsOpen by remember { mutableStateOf(false) }
    fun quick(key: String) { val op = Ops.byKey[key]!!; vm.activeOp = key; if (vm.editMode == EditMode.OBJECT && key in listOf("extrude", "inset")) vm.switchEditMode(EditMode.FACE); if (key == "loopcut" && vm.editMode != EditMode.EDGE) vm.switchEditMode(EditMode.EDGE); if (op.interactive) vm.toast(op.hint) }
    Column(Modifier.width(54.dp).fillMaxHeight().background(C.P1).border(1.dp, C.Ln).verticalScroll(rememberScrollState()).padding(4.dp), verticalArrangement = Arrangement.spacedBy(2.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        for (t in Tool.values()) RailButton(when (t) { Tool.SELECT -> Ic.select; Tool.MOVE -> Ic.move; Tool.ROTATE -> Ic.rotate; Tool.SCALE -> Ic.scale; Tool.PAINT -> Ic.paint }, t.label, vm.tool == t) {
            if (t == Tool.PAINT) { vm.tab = Tab.PAINT; vm.drawerOpen = true; if (vm.paint.isOpen) vm.tool = Tool.PAINT else vm.startPainting() } else { vm.tool = t; vm.requestRender?.invoke() } }
        HorizontalDivider(Modifier.width(30.dp).padding(vertical = 4.dp), color = C.Ln)
        RailButton(Ic.add, "Add") { vm.showPrimitive = true }
        RailButton(Ic.ops, "All ops") { opsOpen = true }
        RailButton(Ic.extrude, "Extrude", vm.activeOp == "extrude") { quick("extrude") }
        RailButton(Ic.inset, "Inset", vm.activeOp == "inset") { quick("inset") }
        RailButton(Ic.bevel, "Bevel", vm.activeOp == "bevel") { quick("bevel") }
        RailButton(Ic.loop, "Loop cut", vm.activeOp == "loopcut") { quick("loopcut") }
        RailButton(Ic.knife, "Knife", vm.activeOp == "knife") { quick("knife") }
        RailButton(Ic.duplicate, "Duplicate") { vm.edit { duplicate(selected ?: throw ToolError("Select an object")) } }
        RailButton(Ic.close, "Delete") { vm.edit { deleteObject(selected ?: throw ToolError("Select an object")) } }
    }
    if (opsOpen) OpsDialog(vm) { opsOpen = false }
}

@Composable private fun OpsDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    Dialog2("Modeling tools", onDismiss) {
        Label("Tools act on the current selection. Use Vertex, Edge or Face mode in the top bar to select elements.", C.Dm, 11); Spacer(Modifier.height(6.dp))
        for (g in Ops.groups) { val ops = Ops.all.filter { it.group == g }; if (ops.isEmpty()) continue
            Label(g.uppercase(), C.Dm, 10, FontWeight.SemiBold, Modifier.padding(top = 8.dp, bottom = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (op in ops) Row(Modifier.clip(RoundedCornerShape(8.dp)).background(C.P2).border(1.dp, if (vm.activeOp == op.key) C.Violet else C.Ln, RoundedCornerShape(8.dp)).clickable { vm.activeOp = op.key; if (op.interactive) vm.toast(op.hint); onDismiss() }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { Ico(op.icon, C.Cyan, 16); Label(op.label, C.Tx, 12) } }
        }
    }
}

@Composable private fun TopBar(vm: EditorViewModel, modifier: Modifier) {
    val canUndo = vm.read { canUndo() }; val canRedo = vm.read { canRedo() }; val name = vm.read { projectName }; val dirty = vm.read { dirty }
    var viewsOpen by remember { mutableStateOf(false) }; var moreOpen by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xE614161C)).border(1.dp, C.Ln, RoundedCornerShape(8.dp)).clickable { vm.showProjects = true }.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Box(Modifier.size(7.dp).background(if (dirty) C.Violet else C.Cyan, RoundedCornerShape(4.dp))); Label(name, C.Tx, 12, FontWeight.SemiBold)
            }
            IconBtn(Ic.undo, "Undo", canUndo) { vm.edit { undo() } }
            IconBtn(Ic.redo, "Redo", canRedo) { vm.edit { redo() } }
            Seg(EditMode.values().toList(), vm.editMode, { it.label }) { vm.switchEditMode(it) }
            Seg(ShadeMode.values().toList(), vm.shade, { it.label }) { vm.shade = it; vm.requestRender?.invoke() }
            Seg(listOf(false, true), vm.camera.ortho, { if (it) "Ortho" else "Persp" }) { vm.camera.ortho = it; vm.bump() }
            Box {
                IconBtn(Ic.views, "Views") { viewsOpen = true }
                DropdownMenu(viewsOpen, { viewsOpen = false }) { for (v in listOf("front", "back", "left", "right", "top", "bottom")) DropdownMenuItem({ Label(v.replaceFirstChar { it.uppercase() } + " view", C.Tx, 12) }, { vm.camera.preset(v); vm.requestRender?.invoke(); viewsOpen = false }) }
            }
            IconBtn(Ic.focus, "Focus selected") { vm.focusSelected() }
            IconBtn(Ic.save, "Save") { vm.saveProject() }
            IconBtn(Ic.settings, "Settings") { vm.showSettings = true }
            IconBtn(Ic.panel, "Panels") { vm.drawerOpen = !vm.drawerOpen }
        }
        if (vm.editMode != EditMode.OBJECT) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Seg(SelectTool.values().toList(), vm.selectTool, { it.label }) { vm.selectTool = it }
            Pill("Multi", vm.multiSelect) { vm.multiSelect = !vm.multiSelect }
            Btn("All") { vm.selectAllFaces() }; Btn("None") { vm.deselectAll() }; Btn("Invert") { vm.invertFaces() }
            if (vm.editMode == EditMode.EDGE) { Btn("Loop") { vm.selectLoop(false) }; Btn("Ring") { vm.selectLoop(true) } }
            val n = vm.read { when (editMode0(vm)) { EditMode.VERTEX -> vertSel.size; EditMode.EDGE -> edgeSel.size; else -> faceSel.size } }
            Label("$n selected", C.Dm, 11)
        }
        if (vm.editMode != EditMode.OBJECT) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Proportional", vm.propEnabled) { vm.propEnabled = !vm.propEnabled }
            if (vm.propEnabled) {
                Box(Modifier.width(150.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xE614161C)).padding(horizontal = 8.dp)) { Slide("Radius", vm.propRadius, 0.05f..3f) { vm.propRadius = it } }
                listOf("smooth", "linear", "sharp", "constant").forEach { Pill(it, vm.propFalloff == it) { vm.propFalloff = it } }
            }
            listOf("X" to 0, "Y" to 1, "Z" to 2).forEach { (n, ax) -> Pill("Mirror $n", vm.mirrorEdit == ax) { vm.mirrorEdit = if (vm.mirrorEdit == ax) -1 else ax } }
        }
    }
}

private fun editMode0(vm: EditorViewModel) = vm.editMode

@Composable private fun StatusLine(vm: EditorViewModel, modifier: Modifier) {
    val (v, f) = vm.read { val o = selectedObject(); (o?.mesh?.p?.size ?: 0) to (o?.mesh?.f?.size ?: 0) }
    val n = vm.read { scene.objects.size }
    Row(modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) { Label("Objects $n", C.Dm, 10); Label("Verts $v", C.Dm, 10); Label("Faces $f", C.Dm, 10) }
}

@Composable private fun SelectionOverlay(vm: EditorViewModel) {
    val k = vm.knifeLine
    if (k != null) Canvas(Modifier.fillMaxSize()) { drawLine(C.Cyan, Offset(k[0], k[1]), Offset(k[2], k[3]), strokeWidth = 4f); drawCircle(C.Cyan, 8f, Offset(k[0], k[1])); drawCircle(C.Cyan, 8f, Offset(k[2], k[3])) }
    val r = vm.selRect ?: return
    Canvas(Modifier.fillMaxSize()) {
        if (vm.selectTool == SelectTool.CIRCLE) drawCircle(Color(0x3322D3EE), r.width() / 2, Offset(r.centerX(), r.centerY())).also { drawCircle(C.Cyan, r.width() / 2, Offset(r.centerX(), r.centerY()), style = Stroke(2f)) }
        else { drawRect(Color(0x2222D3EE), Offset(r.left, r.top), Size(r.width(), r.height())); drawRect(C.Cyan, Offset(r.left, r.top), Size(r.width(), r.height()), style = Stroke(2f)) }
    }
}

@Composable private fun OperatorPanel(vm: EditorViewModel, modifier: Modifier) {
    val key = vm.activeOp ?: return; val op = Ops.byKey[key] ?: return
    Column(modifier.padding(8.dp).width(260.dp).heightIn(max = 300.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xF014161C)).border(1.dp, C.Ln, RoundedCornerShape(10.dp)).padding(10.dp).verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ico(op.icon, C.Cyan, 16); Spacer(Modifier.width(6.dp)); Label(op.label, C.Tx, 12, FontWeight.Bold, Modifier.weight(1f))
            Box(Modifier.clickable { vm.activeOp = null }.padding(2.dp)) { Ico(Ic.close, C.Dm, 15) }
        }
        if (op.hint.isNotEmpty()) Label(op.hint, C.Dm, 10, modifier = Modifier.padding(top = 3.dp, bottom = 3.dp))
        Spacer(Modifier.height(4.dp))
        if (op.special) { SpecialOp(vm, key); return@Column }
        val p = remember(key) { mutableStateMapOf<String, Float>().also { m -> op.prms.forEach { m[it.key] = it.def } } }
        val c = remember(key) { mutableStateMapOf<String, String>().also { m -> op.chos.forEach { m[it.key] = it.def } } }
        for (pr in op.prms) Slide(pr.label, p[pr.key] ?: pr.def, pr.min..pr.max, pr.decimals) { p[pr.key] = if (pr.int) Math.round(it).toFloat() else it }
        for (ch in op.chos) { Label(ch.label, C.Dm, 10, modifier = Modifier.padding(top = 4.dp)); Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { ch.options.forEach { o -> Pill(o, c[ch.key] == o) { c[ch.key] = o } } } }
        if (!op.interactive) { Spacer(Modifier.height(6.dp)); Btn("Apply", true, modifier = Modifier.fillMaxWidth()) { vm.edit { val o = selectedObject() ?: throw ToolError("Select an object first"); if (o.kind != "mesh") throw ToolError("Select a mesh object"); op.run(OpCtx(vm, this, o, p.toMap(), c.toMap())) } } }
    }
}

@Composable private fun SpecialOp(vm: EditorViewModel, key: String) {
    val others = vm.read { scene.objects.values.filter { it.id != selected && it.kind == "mesh" }.map { it.id to it.name } }
    if (key == "boolean") {
        var operand by remember { mutableStateOf<String?>(null) }; var kind by remember { mutableStateOf("difference") }; var menu by remember { mutableStateOf(false) }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("union", "difference", "intersect").forEach { Pill(it.replaceFirstChar { c -> c.uppercase() }, kind == it) { kind = it } } }; Spacer(Modifier.height(6.dp))
        Box { Btn(others.firstOrNull { it.first == operand }?.second ?: "Choose operand object", modifier = Modifier.fillMaxWidth()) { menu = true }
            DropdownMenu(menu, { menu = false }) { others.forEach { (id, n) -> DropdownMenuItem({ Label(n, C.Tx, 12) }, { operand = id; menu = false }) } } }
        Spacer(Modifier.height(6.dp))
        Btn("Apply to the selected object", true, modifier = Modifier.fillMaxWidth()) { vm.edit { boolean(selected ?: throw ToolError("Select the target object first"), operand ?: throw ToolError("Choose an operand object"), kind, true) } }
    } else {
        Label("Select the first object, then pick objects to join into it.", C.Dm, 11); Spacer(Modifier.height(4.dp)); val picked = remember { mutableStateListOf<String>() }
        others.forEach { (id, n) -> Row(Modifier.fillMaxWidth().clickable { if (id in picked) picked.remove(id) else picked.add(id) }.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) { Ico(if (id in picked) Ic.check else Ic.chevron, if (id in picked) C.Cyan else C.Dm, 14); Spacer(Modifier.width(6.dp)); Label(n, C.Tx, 12) } }
        Btn("Join", true, picked.isNotEmpty(), Modifier.fillMaxWidth()) { vm.edit { join(listOf(selected ?: throw ToolError("Select an object")) + picked.toList()) }; picked.clear() }
    }
}

private class P(val key: String, val def: Float, val min: Float, val max: Float, val int: Boolean = false)
private val PRIM = linkedMapOf(
    "cube" to listOf(P("width", 1f, .1f, 5f), P("height", 1f, .1f, 5f), P("depth", 1f, .1f, 5f)),
    "uv_sphere" to listOf(P("radius", .5f, .1f, 3f), P("segments", 24f, 3f, 64f, true), P("rings", 12f, 2f, 32f, true)),
    "icosphere" to listOf(P("radius", .5f, .1f, 3f), P("subdivisions", 2f, 0f, 4f, true)),
    "cylinder" to listOf(P("radius", .5f, .1f, 3f), P("height", 1f, .1f, 5f), P("segments", 24f, 3f, 64f, true)),
    "cone" to listOf(P("radius", .5f, .1f, 3f), P("height", 1f, .1f, 5f), P("segments", 24f, 3f, 64f, true)),
    "plane" to listOf(P("width", 2f, .1f, 10f), P("depth", 2f, .1f, 10f), P("segments", 1f, 1f, 32f, true)),
    "torus" to listOf(P("major_radius", .5f, .1f, 3f), P("minor_radius", .15f, .02f, 1f), P("segments", 24f, 3f, 64f, true), P("rings", 12f, 3f, 32f, true)),
    "circle" to listOf(P("radius", .5f, .1f, 3f), P("segments", 24f, 3f, 64f, true)),
    "wedge" to listOf(P("width", 1f, .1f, 5f), P("height", 1f, .1f, 5f), P("depth", 1f, .1f, 5f)),
    "capsule" to listOf(P("radius", .25f, .05f, 2f), P("height", 1f, .2f, 5f), P("segments", 16f, 3f, 64f, true), P("rings", 6f, 2f, 24f, true)),
    "star_prism" to listOf(P("points", 5f, 3f, 24f, true), P("outer_radius", .6f, .1f, 3f), P("inner_radius", .25f, .05f, 3f), P("height", .3f, .05f, 3f)),
    "stair" to listOf(P("steps", 8f, 1f, 30f, true), P("width", 1f, .3f, 4f), P("rise", .18f, .05f, .5f), P("run", .28f, .1f, .6f)),
    "screw" to listOf(P("radius", .1f, .03f, .5f), P("length", .8f, .1f, 3f), P("pitch", .08f, .02f, .3f)),
    "bolt" to listOf(P("radius", .1f, .03f, .5f), P("length", .8f, .1f, 3f), P("pitch", .08f, .02f, .3f)),
    "pipe" to listOf(P("radius", .1f, .02f, .5f), P("wall", .025f, .005f, .2f), P("sides", 16f, 3f, 32f, true)),
    "cable" to listOf(P("radius", .06f, .01f, .5f), P("sides", 12f, 3f, 32f, true)),
    "spiral" to listOf(P("inner_radius", .1f, 0f, 2f), P("outer_radius", .8f, .1f, 4f), P("turns", 3f, 1f, 10f, true)),
    "rounded_rect" to listOf(P("width", 1f, .1f, 4f), P("height", .6f, .1f, 4f), P("corner", .15f, .01f, 1f)),
    "rail" to listOf(P("length", 3f, .5f, 10f), P("gauge", .6f, .2f, 2f), P("sleepers", 10f, 2f, 40f, true)),
    "joint" to listOf(P("radius", .2f, .05f, 1f), P("length", .6f, .1f, 3f)),
    "spring" to listOf(P("coil_radius", .4f, .1f, 3f), P("height", 1.2f, .1f, 5f), P("turns", 5f, 1f, 20f, true), P("radius", .05f, .01f, .5f)),
    "custom_lathe" to listOf(P("segments", 24f, 3f, 64f, true)))

@Composable private fun PrimitiveDialog(vm: EditorViewModel) {
    var type by remember { mutableStateOf("cube") }
    val values = remember { mutableStateMapOf<String, Float>() }
    val defs = PRIM[type]!!
    var profile by remember { mutableStateOf("0,0.6; 0.35,0.6; 0.5,0.1; 0.25,-0.6; 0,-0.6") }
    Dialog({ vm.showPrimitive = false }) {
        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(C.P1).border(1.dp, C.Ln, RoundedCornerShape(14.dp)).padding(14.dp).widthIn(max = 460.dp)) {
            Label("New primitive", C.Tx, 14, FontWeight.Bold); Spacer(Modifier.height(8.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { PRIM.keys.forEach { k -> Pill(k.replace('_', ' '), type == k) { type = k; values.clear() } } }
            Spacer(Modifier.height(8.dp))
            Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
                for (p in defs) { val v = values[p.key] ?: p.def; Slide(p.key.replace('_', ' '), v, p.min..p.max, if (p.int) 0 else 2) { values[p.key] = if (p.int) Math.round(it).toFloat() else it } }
            }
            if (type == "custom_lathe") { Label("Profile: radius,y pairs separated by ';' (top to bottom). Radius 0 at an end closes it to a point.", C.Dm, 10, modifier = Modifier.padding(top = 4.dp)); TextInput(profile, Modifier.fillMaxWidth()) { profile = it } }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                Btn("Cancel") { vm.showPrimitive = false }
                Btn("Create", true) {
                    val args = HashMap<String, Any?>(defs.associate { it.key to (values[it.key] ?: it.def).toDouble() })
                    if (type == "custom_lathe") args["profile"] = profile.split(';').mapNotNull { s -> s.split(',').mapNotNull { it.trim().toDoubleOrNull() }.takeIf { it.size == 2 } }
                    vm.edit { val o = addPrimitive(type, args); o.mesh.bounds()?.let { b -> o.transform.position = Vec3(0.0, -b.first.y, 0.0) } }
                    vm.showPrimitive = false
                }
            }
        }
    }
}

@Composable private fun ContextMenuHost(vm: EditorViewModel) {
    val m = vm.ctxMenu ?: return
    var renaming by remember { mutableStateOf(false) }
    Box(Modifier.offset { IntOffset(m.x.toInt(), m.y.toInt()) }) {
        DropdownMenu(!renaming, { vm.ctxMenu = null }) {
            if (m.objectId == null) DropdownMenuItem({ Label("Add primitive…", C.Tx, 12) }, { vm.showPrimitive = true; vm.ctxMenu = null })
            else {
                val o = vm.read { scene.objects[m.objectId] }
                fun item(t: String, f: () -> Unit) = @Composable { DropdownMenuItem({ Label(t, C.Tx, 12) }, { f(); vm.ctxMenu = null }) }
                DropdownMenuItem({ Label("Rename", C.Tx, 12) }, { renaming = true })
                item("Duplicate") { vm.edit { duplicate(m.objectId) } }()
                item("Focus") { vm.focusSelected() }()
                item(if (o?.visible == false) "Show" else "Hide") { vm.edit { setVisible(m.objectId, o?.visible == false) } }()
                item(if (o?.locked == true) "Unlock" else "Lock") { vm.edit { setLocked(m.objectId, o?.locked != true) } }()
                item(if (o?.smooth == true) "Flat shading" else "Smooth shading") { vm.edit { setSmooth(m.objectId, o?.smooth != true) } }()
                item("Set origin to center") { vm.edit { setOriginToCenter(m.objectId) } }()
                item("Apply scale") { vm.edit { applyTransform(m.objectId) } }()
                item("Delete") { vm.edit { deleteObject(m.objectId) } }()
            }
        }
    }
    if (renaming && m.objectId != null) NameDialog("Rename object", vm.read { scene.objects[m.objectId]?.name ?: "" }, { renaming = false; vm.ctxMenu = null }) { n -> vm.edit { rename(m.objectId, n) }; renaming = false; vm.ctxMenu = null }
}

@Composable fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit) {
    var t by remember { mutableStateOf(initial) }
    Dialog(onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(C.P1).border(1.dp, C.Ln, RoundedCornerShape(14.dp)).padding(14.dp).widthIn(max = 380.dp)) {
            Label(title, C.Tx, 14, FontWeight.Bold); Spacer(Modifier.height(8.dp))
            TextInput(t, Modifier.fillMaxWidth()) { t = it }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) { Btn("Cancel", onClick = onDismiss); Btn("OK", true) { if (t.isNotBlank()) onOk(t.trim()) } }
        }
    }
}
