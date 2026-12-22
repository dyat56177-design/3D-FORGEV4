package app.forge3d.studio.ui

import forge3d.core.Vec2

enum class Tool(val label: String) { SELECT("Select"), MOVE("Move"), ROTATE("Rotate"), SCALE("Scale"), PAINT("Paint") }
enum class ShadeMode(val label: String) { WIRE("Wire"), SOLID("Solid"), MATERIAL("Material") }
enum class EditMode(val label: String, val key: String) { OBJECT("Object", "object"), VERTEX("Vertex", "vertex"), EDGE("Edge", "edge"), FACE("Face", "face") }
enum class SelectTool(val label: String) { TAP("Tap"), BOX("Box"), CIRCLE("Circle") }
enum class Tab(val label: String) { SCENE("Scene"), MATERIAL("Material"), TEXTURE("Texture"), PAINT("Paint"), UV("UV"), WORLD("World"), MCP("MCP") }
enum class UvMode(val label: String) { ISLAND("Island"), VERTEX("Vertex"), EDGE("Edge") }

class Pick(val objectId: String, val face: Int, val t: Double, val uv: Vec2?)
class CtxMenu(val x: Float, val y: Float, val objectId: String?)
class Approval(val tool: String, val summary: String, val result: kotlinx.coroutines.CompletableDeferred<Boolean>)
class ExportPreviewData(val format: String, val files: List<Pair<String, Int>>, val verts: Int, val tris: Int, val materials: Int, val textures: Int, val lines: FloatArray, val notes: List<String>)
