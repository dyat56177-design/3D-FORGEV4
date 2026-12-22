package app.forge3d.studio.ui

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import app.forge3d.studio.data.AuthMode
import app.forge3d.studio.data.McpServerConfig
import app.forge3d.studio.data.ToolCategories
import forge3d.core.*
import kotlinx.coroutines.launch
import java.util.UUID

private val TAB_ICON = mapOf(Tab.SCENE to Ic.scene, Tab.MATERIAL to Ic.material, Tab.TEXTURE to Ic.texture, Tab.PAINT to Ic.paint, Tab.UV to Ic.uv, Tab.WORLD to Ic.light, Tab.MCP to Ic.plug)

@Composable fun Drawer(vm: EditorViewModel) {
    Column(Modifier.width(300.dp).fillMaxHeight().background(C.P1).border(1.dp, C.Ln)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).border(1.dp, C.Ln)) {
            for (t in Tab.values()) Column(Modifier.clickable { vm.tab = t }.padding(horizontal = 12.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Ico(TAB_ICON[t]!!, if (vm.tab == t) C.Cyan else C.Dm, 18); Label(t.label, if (vm.tab == t) C.Tx else C.Dm, 9)
                Box(Modifier.padding(top = 3.dp).width(20.dp).height(2.dp).background(if (vm.tab == t) C.Violet else Color.Transparent))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(12.dp)) {
            when (vm.tab) { Tab.SCENE -> ScenePanel(vm); Tab.MATERIAL -> MaterialPanel(vm); Tab.TEXTURE -> TexturePanel(vm); Tab.PAINT -> PaintPanel(vm); Tab.UV -> UvPanel(vm); Tab.WORLD -> WorldPanel(vm); Tab.MCP -> McpPanel(vm) }
        }
    }
}

// ------------------------------------------------------------------ SCENE
@Composable private fun ScenePanel(vm: EditorViewModel) {
    data class Row_(val id: String, val name: String, val depth: Int, val isCol: Boolean, val visible: Boolean, val locked: Boolean, val selected: Boolean, val kind: String, val kids: Boolean = false)
    val rows = vm.read {
        val out = ArrayList<Row_>()
        fun addObj(o: SceneObject, d: Int) { val kids = scene.children(o.id); out.add(Row_(o.id, o.name, d, false, o.visible, o.locked, o.id == selected, o.kind, kids.isNotEmpty())); if (o.id !in vm.collapsed) kids.forEach { addObj(it, d + 1) } }
        fun addCol(parent: String?, d: Int) {
            scene.collections.values.filter { it.parent == parent }.forEach { c -> out.add(Row_(c.id, c.name, d, true, c.visible, false, false, "collection"))
                if (c.expanded) { scene.objects.values.filter { it.collection == c.id && it.parent == null }.forEach { addObj(it, d + 1) }; addCol(c.id, d + 1) } }
        }
        addCol(null, 0); scene.objects.values.filter { (it.collection == null || scene.collections[it.collection] == null) && it.parent == null }.forEach { addObj(it, 0) }
        out
    }
    var newCol by remember { mutableStateOf(false) }; var renameCol by remember { mutableStateOf<String?>(null) }
    Row(verticalAlignment = Alignment.CenterVertically) { Label("OUTLINER", C.Dm, 10, FontWeight.SemiBold, Modifier.weight(1f)); Btn("+ Collection") { newCol = true } }
    Spacer(Modifier.height(6.dp))
    if (rows.isEmpty()) Label("Scene is empty. Tap Add on the left rail.", C.Dm, 11)
    for (r in rows) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(if (r.selected) C.P2 else Color.Transparent).clickable {
        if (r.isCol) vm.edit { scene.collections[r.id]?.let { it.expanded = !it.expanded } } else vm.edit { select(r.id) } }.padding(start = (r.depth * 12).dp, top = 4.dp, bottom = 4.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        if (r.selected) Box(Modifier.width(2.dp).height(16.dp).background(C.Violet)); Spacer(Modifier.width(4.dp))
        if (r.kids) Box(Modifier.clickable { if (r.id in vm.collapsed) vm.collapsed.remove(r.id) else vm.collapsed.add(r.id); vm.bump() }.padding(end = 4.dp)) { Label(if (r.id in vm.collapsed) "▸" else "▾", C.Dm, 11) }
        Ico(if (r.isCol) Ic.folder else Ic.subdivide, if (r.isCol) C.Cyan else C.Dm, 14); Spacer(Modifier.width(6.dp))
        Label(r.name, if (r.selected) C.Tx else C.Dm, 12, modifier = Modifier.weight(1f).then(if (r.isCol) Modifier.clickable { renameCol = r.id } else Modifier))
        Box(Modifier.clickable { if (r.isCol) vm.edit { scene.collections[r.id]?.let { it.visible = !it.visible } } else vm.edit { setVisible(r.id, !r.visible) } }.padding(4.dp)) { Ico(if (r.visible) Ic.eye else Ic.eyeOff, if (r.visible) C.Dm else C.Ln, 15) }
        if (!r.isCol) Box(Modifier.clickable { vm.edit { setLocked(r.id, !r.locked) } }.padding(4.dp)) { Ico(if (r.locked) Ic.lock else Ic.unlock, if (r.locked) C.Violet else C.Ln, 15) }
        else Box(Modifier.clickable { vm.edit { deleteCollection(r.id) } }.padding(4.dp)) { Ico(Ic.close, C.Ln, 14) }
    }
    if (newCol) NameDialog("New collection", "Collection", { newCol = false }) { n -> vm.edit { createCollection(n) }; newCol = false }
    renameCol?.let { id -> NameDialog("Rename collection", vm.read { scene.collections[id]?.name ?: "" }, { renameCol = null }) { n -> vm.edit { renameCollection(id, n) }; renameCol = null } }

    val o = vm.read { selectedObject()?.let { Triple(it.id, it.transform, it) } } ?: return
    val obj = o.third; val t = o.second
    Section("Transform · ${obj.name}") {
        XYZ("Pos", Vec3Like(t.position.x, t.position.y, t.position.z)) { i, v -> vm.edit { setTransform(obj.id, pos = t.position.withAxis(i, v)) } }
        XYZ("Rot", Vec3Like(t.rotation.x, t.rotation.y, t.rotation.z), 1) { i, v -> vm.edit { setTransform(obj.id, rot = t.rotation.withAxis(i, v)) } }
        XYZ("Scale", Vec3Like(t.scale.x, t.scale.y, t.scale.z)) { i, v -> vm.edit { setTransform(obj.id, scl = t.scale.withAxis(i, if (v == 0.0) 0.001 else v)) } }
        Row(verticalAlignment = Alignment.CenterVertically) { Label("Snap step", C.Dm, 11, modifier = Modifier.width(68.dp)); NumField(vm.snap.toDouble(), Modifier.width(70.dp)) { vm.snap = it.toFloat().coerceAtLeast(0f) }; Spacer(Modifier.width(6.dp)); Label("0 = off", C.Dm, 10) }
    }
    Section("Object") {
        var menu by remember { mutableStateOf<String?>(null) }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Btn("Origin: center") { vm.edit { setOriginToCenter(obj.id) } }; Btn("Origin: bottom") { vm.edit { setOriginToCenter(obj.id, true) } }
            Btn("Apply scale") { vm.edit { applyTransform(obj.id) } }; Btn("Apply all") { vm.edit { applyTransform(obj.id, true) } }; Btn("Origin: selection") { vm.edit { setOriginToSelection(obj.id, if (vm.editMode == EditMode.OBJECT) "face" else vm.editMode.key) } }; Btn("Drop to ground") { vm.edit { val b = obj.mesh.bounds(); if (b != null) setTransform(obj.id, pos = obj.transform.position.withAxis(1, -b.first.y * obj.transform.scale.y)) } }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Btn("Align X=0") { vm.edit { setTransform(obj.id, pos = obj.transform.position.withAxis(0, 0.0)) } }; Btn("Align Z=0") { vm.edit { setTransform(obj.id, pos = obj.transform.position.withAxis(2, 0.0)) } }
            Btn("Group") { vm.edit { group(listOf(obj.id)) } }; if (obj.kind == "empty") Btn("Ungroup") { vm.edit { ungroup(obj.id) } }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) { Label("Mirror object", C.Dm, 11, modifier = Modifier.width(80.dp)); listOf("X", "Y", "Z").forEachIndexed { i, a -> Btn(a) { vm.edit { mirrorObject(obj.id, i) } } } }
        var alAxis by remember { mutableIntStateOf(0) }; var alMode by remember { mutableStateOf("center") }; var alMenu by remember { mutableStateOf(false) }
        Spacer(Modifier.height(6.dp)); Label("Align to another object", C.Dm, 11)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("X", "Y", "Z").forEachIndexed { i, a -> Pill(a, alAxis == i) { alAxis = i } }; listOf("min", "center", "max").forEach { Pill(it, alMode == it) { alMode = it } } }
        Box { Btn("Align to…") { alMenu = true }; DropdownMenu(alMenu, { alMenu = false }) { vm.read { scene.objects.values.filter { it.id != obj.id && it.kind == "mesh" }.map { it.id to it.name } }.forEach { (id, n) -> DropdownMenuItem({ Label(n, C.Tx, 12) }, { vm.edit { alignTo(obj.id, id, alAxis, alMode) }; alMenu = false }) } } }
        Spacer(Modifier.height(6.dp)); Toggle("Smooth shading", obj.smooth) { v -> vm.edit { setSmooth(obj.id, v) } }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box { Btn("Parent…") { menu = "parent" }
                DropdownMenu(menu == "parent", { menu = null }) {
                    DropdownMenuItem({ Label("None (unparent)", C.Tx, 12) }, { vm.edit { setParent(obj.id, null) }; menu = null })
                    vm.read { scene.objects.values.filter { it.id != obj.id }.map { it.id to it.name } }.forEach { (id, n) -> DropdownMenuItem({ Label(n, C.Tx, 12) }, { vm.edit { setParent(obj.id, id) }; menu = null }) } } }
            Box { Btn("Collection…") { menu = "col" }
                DropdownMenu(menu == "col", { menu = null }) {
                    DropdownMenuItem({ Label("None", C.Tx, 12) }, { vm.edit { moveToCollection(obj.id, null) }; menu = null })
                    vm.read { scene.collections.values.map { it.id to it.name } }.forEach { (id, n) -> DropdownMenuItem({ Label(n, C.Tx, 12) }, { vm.edit { moveToCollection(obj.id, id) }; menu = null }) } } }
        }
    }
    SculptSection(vm, obj)
    ModifierSection(vm, obj)
    Section("History") {
        val h = vm.read { history() }; if (h.isEmpty()) Label("No edits yet", C.Dm, 11)
        h.takeLast(12).reversed().forEachIndexed { i, s -> Label((if (i == 0) "› " else "   ") + s, if (i == 0) C.Tx else C.Dm, 11) }
    }
}

@Composable private fun SculptSection(vm: EditorViewModel, obj: SceneObject) {
    Section("Sculpt") {
        @Composable fun choices(title: String, items: List<Pair<String, Boolean>>, pick: (Int) -> Unit) {
            Label(title, C.Dm, 11)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                items.forEachIndexed { i, (name, on) -> Pill(name, on) { pick(i) } }
            }
        }
        val brushes = listOf<String?>(null) + SculptStroke.BRUSHES
        choices("Brush", brushes.map { (it ?: "off") to (vm.sculptBrush == it) }) { vm.sculptBrush = brushes[it] }
        val radii = listOf(0.1, 0.25, 0.5, 1.0); choices("Radius", radii.map { "$it" to (vm.sculptRadius == it) }) { vm.sculptRadius = radii[it] }
        val power = listOf(0.25, 0.5, 1.0); choices("Strength", power.map { "$it" to (vm.sculptStrength == it) }) { vm.sculptStrength = power[it] }
        val hard = listOf(0.0, 0.5, 0.9); choices("Hardness", hard.map { "$it" to (vm.sculptHardness == it) }) { vm.sculptHardness = hard[it] }
        choices("Symmetry", listOf("X", "Y", "Z").mapIndexed { i, n -> n to (i in vm.sculptSymmetry) }) { vm.sculptSymmetry = if (it in vm.sculptSymmetry) vm.sculptSymmetry - it else vm.sculptSymmetry + it }
        choices("Options", listOf("Invert" to vm.sculptInvert, "Clear mask" to false)) { if (it == 0) vm.sculptInvert = !vm.sculptInvert else vm.sculptMasks.remove(obj.id) }
    }
}

@Composable private fun ModifierSection(vm: EditorViewModel, obj: SceneObject) {
    var add by remember { mutableStateOf(false) }
    val mods = vm.read { obj.modifiers.map { it } }
    Section("Modifiers") {
        mods.forEachIndexed { idx, m ->
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(8.dp)).background(C.P2).padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Switch(m.enabled, { v -> vm.edit { toggleModifier(obj.id, m.id, v) } }, modifier = Modifier.height(24.dp), colors = SwitchDefaults.colors(checkedTrackColor = C.Violet))
                    Spacer(Modifier.width(6.dp)); Label(m.type.replaceFirstChar { it.uppercase() }, C.Tx, 12, FontWeight.SemiBold, Modifier.weight(1f))
                    Box(Modifier.clickable { vm.edit { moveModifier(obj.id, m.id, -1) } }.padding(4.dp)) { Label("▲", C.Dm, 11) }; Box(Modifier.clickable { vm.edit { moveModifier(obj.id, m.id, 1) } }.padding(4.dp)) { Label("▼", C.Dm, 11) }
                    Box(Modifier.clickable { vm.edit { removeModifier(obj.id, m.id) } }.padding(4.dp)) { Ico(Ic.close, C.Dm, 14) }
                }
                for ((k, v) in m.params.entries.toList()) when (v) {
                    is Boolean -> Toggle(k.replace('_', ' '), v) { b -> vm.edit { setModifierParam(obj.id, m.id, k, b) } }
                    is Number -> Row(verticalAlignment = Alignment.CenterVertically) { Label(k.replace('_', ' '), C.Dm, 11, modifier = Modifier.weight(1f)); NumField(v.toDouble(), Modifier.width(80.dp)) { d -> vm.edit { setModifierParam(obj.id, m.id, k, d) } } }
                    is String -> if (k.startsWith("operand")) { var open by remember { mutableStateOf(false) }
                        Box { Btn(vm.read { scene.findObject(v)?.name } ?: "Choose operand") { open = true }
                            DropdownMenu(open, { open = false }) { DropdownMenuItem({ Label("None", C.Dm, 12) }, { vm.edit { setModifierParam(obj.id, m.id, k, "") }; open = false }); vm.read { scene.objects.values.filter { it.id != obj.id }.map { it.id to it.name } }.forEach { (id, n) -> DropdownMenuItem({ Label(n, C.Tx, 12) }, { vm.edit { setModifierParam(obj.id, m.id, k, id) }; open = false }) } } } }
                        else Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { (if (k == "mode") listOf("area", "angle") else listOf("union", "difference", "intersect")).forEach { Pill(it.take(5), v == it) { vm.edit { setModifierParam(obj.id, m.id, k, it) } } } }
                    else -> {}
                }
                if (m.type == "curve") Btn("+ Control point", modifier = Modifier.fillMaxWidth()) { vm.edit { addCurvePoint(obj.id) } }
                val sel = if (m.type == "curve") vm.read { vertSel.singleOrNull()?.takeIf { it in obj.mesh.p.indices && obj.mesh.p.size > 1 } } else null
                if (sel != null) key(m.id, sel) { // fresh fields for every point
                    val k = vm.read { Curve.knot(m.params, sel) }
                    Row(verticalAlignment = Alignment.CenterVertically) { Label("point radius", C.Dm, 11, modifier = Modifier.weight(1f)); NumField(k[0], Modifier.width(80.dp)) { d -> vm.edit { setKnot(obj.id, sel, radius = d) } } }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) { Curve.HANDLES.forEachIndexed { h, n -> Pill(n, m.params["bezier"] == true && k[1].toInt() == h) { vm.edit { setKnot(obj.id, sel, mode = h) } } } }
                    @Composable fun handle(title: String, at: Int, set: (Vec3) -> Unit) { Label(title, C.Dm, 11)
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { for (a in 0..2) NumField(k[at + a], Modifier.weight(1f)) { d -> set(Vec3(k[at], k[at + 1], k[at + 2]).withAxis(a, d)) } } }
                    if (k[1].toInt() >= 2) handle("out handle", 2) { v -> vm.edit { setKnot(obj.id, sel, out = v) } }
                    if (k[1].toInt() == 3) handle("in handle", 5) { v -> vm.edit { setKnot(obj.id, sel, inn = v) } }
                }
                Spacer(Modifier.height(4.dp)); Btn("Apply modifier", modifier = Modifier.fillMaxWidth()) { vm.edit { applyModifier(obj.id, m.id) } }
            }
        }
        Btn(if (vm.drawMode) "Stop drawing" else "Draw curve", vm.drawMode, modifier = Modifier.fillMaxWidth()) { vm.drawMode = !vm.drawMode }
        Box { Btn("+ Add modifier") { add = true }
            DropdownMenu(add, { add = false }) { Modifiers.TYPES.forEach { t -> DropdownMenuItem({ Label(t.replace('_', ' ').replaceFirstChar { it.uppercase() }, C.Tx, 12) }, { vm.edit { addModifier(obj.id, t) }; add = false }) } } }
        
    }
}

// ------------------------------------------------------------------ MATERIAL
@Composable private fun MaterialPanel(vm: EditorViewModel) {
    val mats = vm.read { scene.materials.values.map { it.id to it.name } }
    val cur = vm.read { (vm.selectedMaterialId?.let { scene.materials[it] } ?: selectedObject()?.materials?.firstOrNull()?.let { scene.materials[it] } ?: scene.materials.values.firstOrNull()) }
    var showLib by remember { mutableStateOf(false) }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Btn("+ New", true) { vm.edit { createMaterial("Material", floatArrayOf(0.8f, 0.8f, 0.85f)) }?.let { vm.selectedMaterialId = it.id } }
        mats.forEach { (id, n) -> Pill(n, cur?.id == id) { vm.selectedMaterialId = id; vm.bump() } }
    }
    if (cur == null) { Spacer(Modifier.height(10.dp)); Label("No materials yet. Create one, then assign it to the selected object.", C.Dm, 11); return }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(54.dp)) {
            val c = Color(cur.baseColor[0], cur.baseColor[1], cur.baseColor[2]); val dark = Color(c.red * 0.25f, c.green * 0.25f, c.blue * 0.25f)
            drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha = 0.35f + cur.metallic * 0.4f * (1 - cur.roughness)), c.copy(alpha = cur.opacity), dark.copy(alpha = cur.opacity)), Offset(size.width * 0.35f, size.height * 0.3f), size.width * 0.8f))
        }
        Column(Modifier.weight(1f)) { TextInput(cur.name, Modifier.fillMaxWidth()) { n -> if (n.isNotBlank() && n != cur.name) vm.edit { checkpoint("Rename material"); cur.name = n } } }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Btn("Assign to object") { vm.edit { assignMaterial(selected ?: throw ToolError("Select an object"), cur.id) } }
        Btn("Assign to faces") { vm.edit { val s = selected ?: throw ToolError("Select an object"); if (faceSel.isEmpty()) throw ToolError("Select faces first (Face mode)"); assignMaterial(s, cur.id, faceSel.toSet()) } }
        Btn("Remove") { vm.edit { removeMaterial(selected ?: throw ToolError("Select an object")) } }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Btn("Duplicate") { vm.edit { duplicateMaterial(cur.id) }?.let { vm.selectedMaterialId = it.id } }; Btn("Delete", danger = true) { vm.edit { deleteMaterial(cur.id) }; vm.selectedMaterialId = null }
        Btn("Save to library") { vm.saveToLibrary(cur.id) }; Btn("Library…") { showLib = true }
    }
    val begin = { vm.edit { checkpoint("Edit material") }; Unit }
    Section("Base color") { ColorPicker(cur.baseColor, begin, { vm.eyedropper = { c -> begin(); synchronized(vm.ed) { cur.baseColor = c; vm.ed.touch() }; vm.bump() }; vm.toast("Tap an object in the viewport to pick its color") }) { c -> synchronized(vm.ed) { cur.baseColor = c; vm.ed.touch() }; vm.bump() } }
    Section("Surface") {
        Slide("Metallic", cur.metallic, 0f..1f, onStart = { begin() }) { synchronized(vm.ed) { cur.metallic = it; vm.ed.touch() }; vm.bump() }
        Slide("Roughness", cur.roughness, 0f..1f, onStart = { begin() }) { synchronized(vm.ed) { cur.roughness = it; vm.ed.touch() }; vm.bump() }
        Slide("Specular", cur.specular, 0f..1f, onStart = { begin() }) { synchronized(vm.ed) { cur.specular = it; vm.ed.touch() }; vm.bump() }
        Slide("Opacity", cur.opacity, 0f..1f, onStart = { begin() }) { synchronized(vm.ed) { cur.opacity = it; vm.ed.touch() }; vm.bump() }
    }
    Section("Emission") {
        Slide("Strength", cur.emissionStrength, 0f..10f, onStart = { begin() }) { synchronized(vm.ed) { cur.emissionStrength = it; vm.ed.touch() }; vm.bump() }
        ColorPicker(cur.emission, begin) { c -> synchronized(vm.ed) { cur.emission = c; vm.ed.touch() }; vm.bump() }
    }
    Section("Texture channels") {
        val texs = vm.read { scene.textures.values.map { it.id to it.name } }
        for (ch in Editor.CHANNELS) { var open by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 4.dp)) { Label(ch, C.Dm, 11, modifier = Modifier.width(68.dp))
                Box(Modifier.weight(1f)) { Btn(texs.firstOrNull { it.first == cur.textures[ch] }?.second ?: "None", modifier = Modifier.fillMaxWidth()) { open = true }
                    DropdownMenu(open, { open = false }) { DropdownMenuItem({ Label("None", C.Tx, 12) }, { vm.edit { assignTexture(cur.id, ch, null) }; open = false })
                        texs.forEach { (id, n) -> DropdownMenuItem({ Label(n, C.Tx, 12) }, { vm.edit { assignTexture(cur.id, ch, id) }; open = false }) } } } } }
        Label("Import images in the Texture tab. Mapping settings come from the base color texture.", C.Dm, 10)
    }
    if (showLib) Dialog2("Material library", { showLib = false }) {
        val lib = vm.prefs.materialLibrary; if (lib.isEmpty()) Label("Empty. Use “Save to library” on a material.", C.Dm, 12)
        lib.forEach { e -> Row(Modifier.fillMaxWidth().clickable { vm.addFromLibrary(e); showLib = false }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(18.dp).background(runCatching { val c = Colors.parse(e["color"]); Color(c[0], c[1], c[2]) }.getOrDefault(Color.Gray), RoundedCornerShape(4.dp))); Spacer(Modifier.width(8.dp)); Label(e["name"].asStr(), C.Tx, 12) } }
    }
}

@Composable fun Dialog2(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(14.dp)).background(C.P1).border(1.dp, C.Ln, RoundedCornerShape(14.dp)).padding(14.dp).widthIn(max = 480.dp).heightIn(max = 340.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { Label(title, C.Tx, 14, FontWeight.Bold, Modifier.weight(1f)); Box(Modifier.clickable(onClick = onDismiss).padding(4.dp)) { Ico(Ic.close, C.Dm, 16) } }
            Spacer(Modifier.height(8.dp)); Column(Modifier.verticalScroll(rememberScrollState())) { content() }
        }
    }
}

// ------------------------------------------------------------------ TEXTURE
private fun displayName(ctx: android.content.Context, uri: android.net.Uri): String =
    ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } ?: "image"

@Composable private fun TexThumb(vm: EditorViewModel, id: String, size: Int) {
    val bmp = remember(id) { vm.textureFile(id)?.takeIf { it.exists() }?.let { f -> val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
        var s = 1; while (o.outWidth / s > 256 || o.outHeight / s > 256) s *= 2; BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap() } }
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(8.dp)).background(C.P2).border(1.dp, C.Ln, RoundedCornerShape(8.dp))) { if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop) }
}

@Composable private fun TexturePanel(vm: EditorViewModel) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> if (u != null) vm.importTexture(u, displayName(ctx, u)) }
    val replace = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { u -> val id = vm.selectedTextureId; if (u != null && id != null) vm.replaceTexture(id, u, displayName(ctx, u)) }
    val texs = vm.read { scene.textures.values.map { it } }
    Btn("Import texture (PNG, JPG, WebP)", true, modifier = Modifier.fillMaxWidth()) { pick.launch("image/*") }
    Spacer(Modifier.height(8.dp))
    if (texs.isEmpty()) Label("The texture library is empty.", C.Dm, 11)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        texs.forEach { t -> Column(Modifier.clickable { vm.selectedTextureId = t.id }.border(if (vm.selectedTextureId == t.id) 2.dp else 0.dp, C.Cyan, RoundedCornerShape(10.dp)).padding(2.dp)) { TexThumb(vm, t.id, 64); Label(t.name.take(10), C.Dm, 9) } }
    }
    val t = texs.firstOrNull { it.id == vm.selectedTextureId } ?: return
    val s = t.settings; val begin = { vm.edit { checkpoint("Texture settings") }; Unit }
    Section("${t.name}") {
        Label("${t.width} × ${t.height} px · ${t.file.substringAfterLast('.').uppercase()} · ${"%.1f".format(java.util.Locale.US, t.width * t.height / 1e6)} MP", C.Dm, 11)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { Btn("Replace") { replace.launch("image/*") }; Btn("Paint", true) { vm.openPaintFor(t.id) }
            Btn("Export") { vm.textureFile(t.id)?.takeIf { it.exists() }?.let { f -> val c = java.io.File(ctx.cacheDir, "tex_export").apply { mkdirs() }; val out = java.io.File(c, t.name.replace(Regex("[^A-Za-z0-9_-]+"), "_") + "." + t.file.substringAfterLast('.')); f.copyTo(out, true); shareFiles(ctx, listOf(out)) } }
            Btn("Remove", danger = true) { vm.deleteTexture(t.id) } }
        Spacer(Modifier.height(6.dp))
        fun upd(f: () -> Unit) { synchronized(vm.ed) { f(); vm.ed.touch() }; vm.bump() }
        Slide("Scale U", s.scale.u.toFloat(), 0.1f..8f, onStart = { begin() }) { upd { s.scale = Vec2(it.toDouble(), s.scale.v) } }
        Slide("Scale V", s.scale.v.toFloat(), 0.1f..8f, onStart = { begin() }) { upd { s.scale = Vec2(s.scale.u, it.toDouble()) } }
        Slide("Rotation", s.rotation.toFloat(), -180f..180f, 0, { begin() }) { upd { s.rotation = it.toDouble() } }
        Slide("Offset U", s.offset.u.toFloat(), -1f..1f, onStart = { begin() }) { upd { s.offset = Vec2(it.toDouble(), s.offset.v) } }
        Slide("Offset V", s.offset.v.toFloat(), -1f..1f, onStart = { begin() }) { upd { s.offset = Vec2(s.offset.u, it.toDouble()) } }
        Slide("Tiling U", s.tiling.u.toFloat(), 1f..16f, 1, { begin() }) { upd { s.tiling = Vec2(it.toDouble(), s.tiling.v) } }
        Slide("Tiling V", s.tiling.v.toFloat(), 1f..16f, 1, { begin() }) { upd { s.tiling = Vec2(s.tiling.u, it.toDouble()) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("nearest", "linear", "trilinear").forEach { f -> Pill(f, s.filter == f) { begin(); upd { s.filter = f } } } }
    }
}

// ------------------------------------------------------------------ UV
@Composable private fun UvPanel(vm: EditorViewModel) {
    val obj = vm.read { selectedObject() }
    if (obj == null || obj.kind != "mesh") { Label("Select a mesh object to edit its UVs.", C.Dm, 11); return }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Btn("Unwrap", true) { vm.edit { unwrap(obj.id, 0.02) }; vm.uvCorners = emptySet() }; Btn("Pack islands") { vm.edit { packUv(obj.id, 0.02) }; vm.uvCorners = emptySet() }; Btn("Reset") { vm.edit { unwrap(obj.id, 0.01) }; vm.uvCorners = emptySet() }
    }
    Spacer(Modifier.height(6.dp))
    Seg(UvMode.values().toList(), vm.uvMode, { it.label }) { vm.uvMode = it; vm.uvCorners = emptySet() }
    Spacer(Modifier.height(6.dp))
    val rev = vm.rev.intValue
    var zoom by remember { mutableFloatStateOf(1f) }; var pan by remember { mutableStateOf(Offset.Zero) }
    val texBmp = remember(rev, vm.selectedMaterialId) { synchronized(vm.ed) { val m = obj.materials.firstOrNull()?.let { vm.ed.scene.materials[it] }; m?.textures?.get("base") }?.let { id -> vm.textureFile(id)?.takeIf { it.exists() }?.let { f -> val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(f.path, o)
        var s = 1; while (o.outWidth / s > 512) s *= 2; BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = s })?.asImageBitmap() } } }
    val sel = vm.uvCorners
    Canvas(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0D0E12)).border(1.dp, C.Ln, RoundedCornerShape(8.dp))
        .pointerInput(Unit) { detectTransformGestures { _, p, z, _ -> zoom = (zoom * z).coerceIn(0.4f, 12f); pan += p } }
        .pointerInput(rev, vm.uvMode) { detectTapGestures { pt ->
            val w = size.width.toFloat(); val base = w * 0.8f * zoom; val o0 = Offset(w / 2 + pan.x - base / 2, w / 2 + pan.y + base / 2)
            val u = ((pt.x - o0.x) / base).toDouble(); val v = ((o0.y - pt.y) / base).toDouble(); val rad = 16.0 / base
            val picked: Set<Pair<Int, Int>> = synchronized(vm.ed) { val m = obj.mesh; when (vm.uvMode) {
                UvMode.VERTEX -> Uv.pickVertex(m, u, v, rad); UvMode.EDGE -> Uv.pickEdge(m, u, v, rad)
                UvMode.ISLAND -> { val hit = m.f.indices.firstOrNull { fi -> inPoly(m.f[fi].uv.map { it.u to it.v }, u, v) }
                    if (hit == null) emptySet() else { val isl = Uv.islands(m).firstOrNull { hit in it } ?: listOf(hit); vm.ed.faceSel.clear(); vm.ed.faceSel.addAll(isl); Uv.cornersOfFaces(m, isl) } } } }
            vm.uvCorners = if (vm.multiSelect) sel + picked else picked; vm.bump() } }) {
        val w = size.width; val base = w * 0.8f * zoom; val o0 = Offset(w / 2 + pan.x - base / 2, w / 2 + pan.y + base / 2)
        fun px(u: Double, v: Double) = Offset(o0.x + u.toFloat() * base, o0.y - v.toFloat() * base)
        if (texBmp != null) drawImage(texBmp, dstOffset = IntOffset(o0.x.toInt(), (o0.y - base).toInt()), dstSize = IntSize(base.toInt(), base.toInt()))
        else for (i in 0..10) { val a = i / 10.0; drawLine(Color(0x22FFFFFF), px(a, 0.0), px(a, 1.0)); drawLine(Color(0x22FFFFFF), px(0.0, a), px(1.0, a)) }
        drawRect(Color(0x66FFFFFF), Offset(o0.x, o0.y - base), androidx.compose.ui.geometry.Size(base, base), style = Stroke(1.5f))
        synchronized(vm.ed) { obj.mesh.f.forEachIndexed { fi, f ->
            val inSel = (0 until f.v.size).all { (fi to it) in sel } && vm.uvMode == UvMode.ISLAND
            val path = Path(); f.uv.forEachIndexed { k, c -> val p = px(c.u, c.v); if (k == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }; path.close()
            if (inSel) drawPath(path, Color(0x5522D3EE)); drawPath(path, if (inSel) C.Cyan else C.Violet, style = Stroke(if (inSel) 2f else 1.2f)) }
            for ((fi, k) in sel) obj.mesh.f.getOrNull(fi)?.let { f -> if (k < f.uv.size) { val c = px(f.uv[k].u, f.uv[k].v); drawCircle(C.Cyan, 7f, c); drawCircle(Color.Black, 7f, c, style = Stroke(1.5f)) } }
            obj.mesh.f.forEach { f -> f.pin?.forEachIndexed { k, pinned -> if (pinned && k < f.uv.size) { val c = px(f.uv[k].u, f.uv[k].v); drawRect(C.Danger, Offset(c.x - 6f, c.y - 6f), androidx.compose.ui.geometry.Size(12f, 12f)); drawRect(Color.White, Offset(c.x - 6f, c.y - 6f), androidx.compose.ui.geometry.Size(12f, 12f), style = Stroke(1.5f)) } } } }
    }
    Spacer(Modifier.height(6.dp))
    Label("Pinch to zoom, drag to pan, tap to select. Red squares are pinned corners. Turn on Multi in the top bar to add to the selection.", C.Dm, 10)
    Section("Edit selection (${sel.size} corners)") {
        val on = sel.isNotEmpty()
        fun tr(du: Double, dv: Double, rot: Double, sc: Double) { vm.edit { transformUvCorners(obj.id, vm.uvCorners, Vec2(du, dv), rot, Vec2(sc, sc)) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) { Btn("◀", enabled = on) { tr(-0.05, 0.0, 0.0, 1.0) }; Btn("▶", enabled = on) { tr(0.05, 0.0, 0.0, 1.0) }; Btn("▲", enabled = on) { tr(0.0, 0.05, 0.0, 1.0) }; Btn("▼", enabled = on) { tr(0.0, -0.05, 0.0, 1.0) } }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) { Btn("Rotate −15°", enabled = on) { tr(0.0, 0.0, -15.0, 1.0) }; Btn("Rotate +15°", enabled = on) { tr(0.0, 0.0, 15.0, 1.0) }; Btn("Scale −", enabled = on) { tr(0.0, 0.0, 0.0, 0.9) }; Btn("Scale +", enabled = on) { tr(0.0, 0.0, 0.0, 1.1) } }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Btn("Pin", enabled = on) { vm.edit { pinUv(obj.id, vm.uvCorners, true) } }; Btn("Unpin", enabled = on) { vm.edit { pinUv(obj.id, vm.uvCorners, false) } } }
        Label("Pinned corners ignore moves and stay put when you unwrap or pack.", C.Dm, 10, modifier = Modifier.padding(top = 4.dp))
    }
}

// ------------------------------------------------------------------ PAINT
@Composable private fun PaintPanel(vm: EditorViewModel) {
    val pe = vm.paint
    val target = vm.read { selectedObject()?.let { o -> o.materials.firstOrNull()?.let { scene.materials[it] }?.textures?.get("base") } }
    if (!pe.isOpen) {
        Label("Paint directly on the model. Strokes go to the base color texture of the selected object.", C.Dm, 11); Spacer(Modifier.height(8.dp))
        Btn("Paint the existing base texture", true, target != null, Modifier.fillMaxWidth()) { vm.startPainting() }
        Section("New paint texture") {
            var px by remember { mutableIntStateOf(1024) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(512, 1024, 2048).forEach { Pill("$it", px == it) { px = it } } }; Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Btn("White canvas") { vm.createPaintTexture(px, 0xFFFFFFFF.toInt()) }; Btn("Gray canvas") { vm.createPaintTexture(px, 0xFF808080.toInt()) } }
            Label("Creates a texture for the selected object (its UVs must not overlap; use Unwrap in the UV tab first).", C.Dm, 10, modifier = Modifier.padding(top = 4.dp))
        }
        return
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        Btn("Done", true) { vm.stopPainting() }; Btn("Undo", enabled = pe.undoCount > 0) { pe.undoStroke(); vm.bump() }; Btn("Redo", enabled = pe.redoCount > 0) { pe.redoStroke(); vm.bump() }
    }
    Label("One finger paints on the model. Two fingers orbit, pan and zoom.", C.Dm, 10, modifier = Modifier.padding(top = 4.dp))
    Section("Brush") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Pill("Brush", !pe.eraser) { pe.eraser = false }; Pill("Eraser", pe.eraser) { pe.eraser = true } }; Spacer(Modifier.height(4.dp))
        Slide("Size", pe.size, 2f..200f, 0) { pe.size = it }; Slide("Strength", pe.strength, 0.02f..1f) { pe.strength = it }; Slide("Hardness", pe.hardness, 0f..1f) { pe.hardness = it }
        if (!pe.eraser) { Spacer(Modifier.height(4.dp)); val c = pe.color; val rgb = floatArrayOf((c shr 16 and 255) / 255f, (c shr 8 and 255) / 255f, (c and 255) / 255f)
            fun set(f: FloatArray) { pe.color = (0xFF shl 24) or ((f[0] * 255).toInt().coerceIn(0, 255) shl 16) or ((f[1] * 255).toInt().coerceIn(0, 255) shl 8) or (f[2] * 255).toInt().coerceIn(0, 255) }
            ColorPicker(rgb, {}, { vm.eyedropper = { f -> set(f) }; vm.toast("Tap the model to pick a color") }) { f -> set(f) } }
    }
    Section("Layers") {
        for (i in pe.layers.indices.reversed()) { val l = pe.layers[i]
            Column(Modifier.fillMaxWidth().padding(bottom = 4.dp).clip(RoundedCornerShape(8.dp)).background(if (pe.active == i) C.P2 else Color.Transparent).border(1.dp, if (pe.active == i) C.Violet else C.Ln, RoundedCornerShape(8.dp)).clickable { pe.active = i }.padding(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clickable { l.visible = !l.visible; pe.layerChanged() }.padding(end = 6.dp)) { Ico(if (l.visible) Ic.eye else Ic.eyeOff, if (l.visible) C.Dm else C.Ln, 15) }
                    Label(l.name, C.Tx, 12, modifier = Modifier.weight(1f))
                    Box(Modifier.clickable { pe.moveLayer(i, 1) }.padding(4.dp)) { Label("▲", C.Dm, 11) }; Box(Modifier.clickable { pe.moveLayer(i, -1) }.padding(4.dp)) { Label("▼", C.Dm, 11) }
                    Box(Modifier.clickable { pe.deleteLayer(i) }.padding(4.dp)) { Ico(Ic.close, C.Dm, 14) }
                }
                Slide("Opacity", l.opacity, 0f..1f) { l.opacity = it; pe.layerChanged() }
            } }
        Btn("+ Layer", modifier = Modifier.fillMaxWidth()) { pe.addLayer() }
    }
}

private fun inPoly(pts: List<Pair<Double, Double>>, x: Double, y: Double): Boolean {
    var inside = false; var j = pts.size - 1
    for (i in pts.indices) { val (xi, yi) = pts[i]; val (xj, yj) = pts[j]; if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) inside = !inside; j = i }
    return inside
}

// ------------------------------------------------------------------ WORLD
@Composable private fun WorldPanel(vm: EditorViewModel) {
    val lights = vm.read { scene.lights.values.map { it } }
    val cur = lights.firstOrNull { it.id == vm.selectedLightId } ?: lights.firstOrNull()
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        lights.forEach { l -> Pill(l.name, cur?.id == l.id) { vm.selectedLightId = l.id; vm.bump() } }
    }
    Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (t in listOf("directional", "point", "spot", "area")) Btn("+ ${t.replaceFirstChar { it.uppercase() }}") { vm.edit { addLight(t) }?.let { vm.selectedLightId = it.id } }
    }
    if (cur != null) {
        val begin = { vm.edit { checkpoint("Edit light") }; Unit }
        fun upd(f: () -> Unit) { synchronized(vm.ed) { f(); vm.ed.touch() }; vm.bump() }
        Section("${cur.name} (${cur.type})") {
            Toggle("Enabled", cur.visible) { v -> begin(); upd { cur.visible = v } }
            Slide("Intensity", cur.intensity.toFloat(), 0f..20f, onStart = { begin() }) { upd { cur.intensity = it.toDouble() } }
            if (cur.type != "directional") Slide("Range", cur.range.toFloat(), 1f..100f, 1, { begin() }) { upd { cur.range = it.toDouble() } }
            if (cur.type == "spot") Slide("Angle", cur.angle.toFloat(), 5f..120f, 0, { begin() }) { upd { cur.angle = it.toDouble() } }
            if (cur.type == "area") { Slide("Size", cur.angle.toFloat(), 10f..120f, 0, { begin() }) { upd { cur.angle = it.toDouble() } }; Label("Area lights are approximated: they soften highlights by their size and fall off like a panel.", C.Dm, 10) }
            ColorPicker(cur.color, begin) { c -> upd { cur.color = c } }
            Spacer(Modifier.height(6.dp))
            if (cur.type != "directional") XYZ("Pos", Vec3Like(cur.position.x, cur.position.y, cur.position.z)) { i, v -> begin(); upd { cur.position = cur.position.withAxis(i, v) } }
            if (cur.type != "point") XYZ("Rot", Vec3Like(cur.rotation.x, cur.rotation.y, cur.rotation.z), 1) { i, v -> begin(); upd { cur.rotation = cur.rotation.withAxis(i, v) } }
            Btn("Delete light", danger = true) { vm.edit { deleteLight(cur.id) }; vm.selectedLightId = null }
        }
    }
    val env = vm.read { scene.env }; val begin = { vm.edit { checkpoint("Edit environment") }; Unit }
    Section("Camera") {
        Slide("Field of view", vm.camera.fov, 20f..100f, 0) { vm.camera.fov = it; vm.bump() }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { Pill("Perspective", !vm.camera.ortho) { vm.camera.ortho = false; vm.bump() }; Pill("Orthographic", vm.camera.ortho) { vm.camera.ortho = true; vm.bump() } }
        Spacer(Modifier.height(4.dp)); Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("front", "back", "left", "right", "top", "bottom").forEach { v -> Btn(v.replaceFirstChar { it.uppercase() }) { vm.camera.preset(v); vm.requestRender?.invoke() } } }
    }
    Section("Environment") {
        Slide("Ambient", env.ambient, 0f..1.5f, onStart = { begin() }) { synchronized(vm.ed) { env.ambient = it; vm.ed.touch() }; vm.bump() }
        Toggle("Shadows (first directional or spot light)", env.shadows) { v -> begin(); synchronized(vm.ed) { env.shadows = v; vm.ed.touch() }; vm.bump() }
        Toggle("Ground plane and grid", env.ground) { v -> begin(); synchronized(vm.ed) { env.ground = v; vm.ed.touch() }; vm.bump() }
        Label("Background", C.Dm, 11, modifier = Modifier.padding(vertical = 4.dp)); ColorPicker(env.background, begin) { c -> synchronized(vm.ed) { env.background = c; vm.ed.touch() }; vm.bump() }
    }
}

// ------------------------------------------------------------------ MCP
@Composable private fun McpPanel(vm: EditorViewModel) {
    val scope = rememberCoroutineScope()
    val status by vm.bridgeStatus.collectAsState()
    var url by remember { mutableStateOf(vm.prefs.bridgeUrl) }; var token by remember { mutableStateOf(vm.prefs.bridgeToken) }; var mode by remember { mutableStateOf(vm.prefs.bridgeAuth) }
    Label("BRIDGE · let an AI control this app", C.Dm, 10, FontWeight.SemiBold)
    Spacer(Modifier.height(4.dp))
    Label("Run the Forge3D MCP server (see README), then connect the app to it with the same token. Your AI client connects to the server's /mcp address.", C.Dm, 11)
    Spacer(Modifier.height(6.dp))
    TextInput(url, Modifier.fillMaxWidth(), "https://your-server.example") { url = it }; Spacer(Modifier.height(4.dp))
    TextInput(token, Modifier.fillMaxWidth(), "Token", password = true) { token = it }; Spacer(Modifier.height(6.dp))
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { AuthMode.values().forEach { m -> Pill(m.label, mode == m) { mode = m } } }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Btn("Connect", true, url.isNotBlank() && token.isNotBlank()) { vm.connectBridge(url.trim(), token.trim(), mode) }; Btn("Disconnect") { vm.disconnectBridge() }
    }
    Spacer(Modifier.height(4.dp)); Label("Status: $status", if (status == "Connected") C.Cyan else C.Dm, 11)
    Section("Permissions for external AI") {
        ToolCategories.ALL.forEach { (k, n) -> Toggle(n, vm.perms[k] == true) { vm.setPerm(k, it) } }
        Spacer(Modifier.height(4.dp)); Toggle("Ask me before each edit", vm.askBeforeEdit) { vm.setAsk(it) }
    }
    Section("Activity") { if (vm.mcpLog.isEmpty()) Label("No calls yet", C.Dm, 11); vm.mcpLog.take(12).forEach { Label(it, if (it.startsWith("✓")) C.Tx else C.Dm, 11) } }
    Section("MCP servers (this app as client)") {
        var edit by remember { mutableStateOf<McpServerConfig?>(null) }; var runTool by remember { mutableStateOf<Pair<McpServerConfig, String>?>(null) }
        vm.servers.forEach { s ->
            Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(8.dp)).background(C.P2).padding(8.dp)) {
                Label(s.name, C.Tx, 12, FontWeight.SemiBold); Label(s.url, C.Dm, 10); Label(vm.serverStatus[s.id] ?: "Not connected", if (vm.serverTools.containsKey(s.id)) C.Cyan else C.Dm, 10)
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    Btn("Connect", true) { vm.connectServer(s) }; Btn("Disconnect") { vm.disconnectServer(s) }; Btn("Edit") { edit = s }; Btn("Remove", danger = true) { vm.saveServers(vm.servers.filter { it.id != s.id }) } }
                vm.serverTools[s.id]?.let { tools -> Spacer(Modifier.height(4.dp)); Label("${tools.size} tools · tap to run", C.Dm, 10)
                    tools.forEach { t -> Label("• ${t.name}", C.Tx, 11, modifier = Modifier.clickable { runTool = s to t.name }.padding(vertical = 2.dp)) } }
            }
        }
        Btn("+ Add server") { edit = McpServerConfig(UUID.randomUUID().toString().take(8), "", "", "", AuthMode.HEADER) }
        edit?.let { s -> ServerDialog(s, { edit = null }) { n -> vm.saveServers(vm.servers.filter { it.id != n.id } + n); edit = null } }
        runTool?.let { (s, name) -> RunToolDialog(name, { runTool = null }) { args -> scope.launch { val r = vm.executeRemoteTool(s, name, args); vm.message = r.take(160); vm.mcpLog.add(0, "→ $name: ${r.take(80)}") } } }
    }
}

@Composable private fun ServerDialog(s: McpServerConfig, onDismiss: () -> Unit, onSave: (McpServerConfig) -> Unit) {
    var name by remember { mutableStateOf(s.name) }; var url by remember { mutableStateOf(s.url) }; var token by remember { mutableStateOf(s.token) }; var mode by remember { mutableStateOf(s.auth) }
    Dialog2(if (s.name.isEmpty()) "Add MCP server" else "Edit MCP server", onDismiss) {
        TextInput(name, Modifier.fillMaxWidth(), "Name") { name = it }; Spacer(Modifier.height(6.dp))
        TextInput(url, Modifier.fillMaxWidth(), "https://host or http://192.168.1.5:8787") { url = it }; Spacer(Modifier.height(6.dp))
        TextInput(token, Modifier.fillMaxWidth(), "Token (optional)", password = true) { token = it }; Spacer(Modifier.height(6.dp))
        Label("How is the token sent? If a service cannot send headers, use the URL options.", C.Dm, 10); Spacer(Modifier.height(4.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { AuthMode.values().forEach { m -> Pill(m.label, mode == m) { mode = m } } }
        Spacer(Modifier.height(10.dp)); Btn("Save", true, url.isNotBlank(), Modifier.fillMaxWidth()) { onSave(McpServerConfig(s.id, name.ifBlank { url }, url.trim(), token.trim(), mode)) }
    }
}

@Composable private fun RunToolDialog(tool: String, onDismiss: () -> Unit, onRun: (String) -> Unit) {
    var args by remember { mutableStateOf("{}") }
    Dialog2("Run $tool", onDismiss) {
        Label("Arguments as JSON", C.Dm, 11); Spacer(Modifier.height(4.dp)); TextInput(args, Modifier.fillMaxWidth()) { args = it }; Spacer(Modifier.height(8.dp))
        Btn("Run", true, modifier = Modifier.fillMaxWidth()) { onRun(args); onDismiss() }
    }
}
