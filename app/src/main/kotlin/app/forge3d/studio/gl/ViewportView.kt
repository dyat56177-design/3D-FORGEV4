package app.forge3d.studio.gl

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.RectF
import android.opengl.GLSurfaceView
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.ViewConfiguration
import app.forge3d.studio.ui.*
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max

/**
 * Native GL viewport with touch navigation.
 *  - one finger on empty space: orbit      - two fingers: pinch to zoom + drag to pan
 *  - tap: select object / face              - long press: object menu
 *  - drag a gizmo handle (Move/Rotate/Scale tools): transform the selection
 *  - Box / Circle select tools: drag to select faces
 */
@SuppressLint("ViewConstructor")
class ViewportView(ctx: Context, private val vm: EditorViewModel) : GLSurfaceView(ctx) {
    private val renderer = ForgeRenderer(vm)
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val handler = Handler(Looper.getMainLooper())

    private enum class Mode { NONE, PENDING, ORBIT, MULTI, GIZMO, SELECT, PAINT, SCULPT_PENDING, SCULPT, KNIFE, DRAW }
    private var mode = Mode.NONE
    private var downX = 0f; private var downY = 0f; private var lastX = 0f; private var lastY = 0f
    private var lastSpan = 0f; private var lastCx = 0f; private var lastCy = 0f
    private var axis = -1; private var longPressed = false
    private val longPress = Runnable {
        if (mode == Mode.PENDING) {
            longPressed = true
            val hit = vm.pick(downX, downY, width, height)
            if (hit != null) vm.edit { select(hit.objectId) }
            vm.ctxMenu = CtxMenu(downX, downY, hit?.objectId)
        }
    }

    init {
        setEGLContextClientVersion(3)
        setEGLConfigChooser(8, 8, 8, 8, 24, 8)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true
        vm.requestRender = { requestRender() }
        vm.applyScale = { applyRenderScale() }
    }

    fun applyRenderScale() {
        // Adaptive quality: render at a lower resolution on weak devices (Settings > Render quality).
        val s = vm.prefs.renderScale.coerceIn(0.4f, 1f)
        post { if (width > 0 && s < 0.99f) holder.setFixedSize((width * s).toInt(), (height * s).toInt()) else holder.setSizeFromLayout() }
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) { super.onSizeChanged(w, h, ow, oh); applyRenderScale() }

    override fun onDetachedFromWindow() { vm.requestRender = null; super.onDetachedFromWindow() }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val orbitK = 0.35f * vm.prefs.orbitSens; val panK = vm.prefs.panSens; val zoomK = vm.prefs.zoomSens
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; longPressed = false; vm.ctxMenu = null
                axis = -1
                val origin = if (vm.tool != Tool.SELECT && vm.tool != Tool.PAINT) vm.selectedOrigin() else null
                if (origin != null) axis = GizmoMath.hit(vm.camera, origin, e.x, e.y, width, height)
                // Sculpting only starts on drag or release, so a second finger (pinch/pan) never leaves a stray dab.
                if (vm.drawMode) { mode = Mode.DRAW; vm.drawBegin(); vm.drawTo(e.x, e.y, width, height) }
                else if (vm.sculptHit(e.x, e.y, width, height)) mode = Mode.SCULPT_PENDING
                else if (vm.tool == Tool.PAINT && vm.paint.isOpen && vm.read { selected != null }) { mode = Mode.PAINT; vm.paintBegin(); vm.paintMove(e.x, e.y, width, height); requestRender() }
                else if (vm.activeOp == "knife" && vm.read { selected != null }) { mode = Mode.KNIFE; vm.knifeLine = floatArrayOf(e.x, e.y, e.x, e.y) }
                else if (axis >= 0) { mode = Mode.GIZMO; vm.activeAxis = axis; vm.beginTransformDrag(); requestRender() }
                else { mode = Mode.PENDING; handler.postDelayed(longPress, 450) }
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                handler.removeCallbacks(longPress)
                if (mode == Mode.PAINT) vm.paintEnd(); if (mode == Mode.SCULPT) vm.sculptEnd(); if (mode == Mode.KNIFE) vm.knifeLine = null
                if (mode == Mode.GIZMO) vm.activeAxis = -1
                if (mode == Mode.DRAW) vm.drawCancel()
                mode = Mode.MULTI; vm.selRect = null
                lastSpan = span(e); lastCx = cx(e); lastCy = cy(e)
            }
            MotionEvent.ACTION_MOVE -> when (mode) {
                Mode.PENDING -> if (hypot(e.x - downX, e.y - downY) > slop) {
                    handler.removeCallbacks(longPress)
                    val canSelect = vm.editMode != EditMode.OBJECT && vm.selectTool != SelectTool.TAP && vm.read { selected != null }
                    mode = if (canSelect) Mode.SELECT else Mode.ORBIT
                }
                Mode.ORBIT -> { vm.camera.orbit((e.x - lastX) * orbitK, (e.y - lastY) * orbitK); requestRender() }
                Mode.MULTI -> if (e.pointerCount >= 2) {
                    val sp = span(e); if (lastSpan > 10f && sp > 10f) vm.camera.zoom(Math.pow((lastSpan / sp).toDouble(), zoomK.toDouble()).toFloat())
                    vm.camera.pan((cx(e) - lastCx) * panK, (cy(e) - lastCy) * panK, height)
                    lastSpan = sp; lastCx = cx(e); lastCy = cy(e); requestRender()
                }
                Mode.GIZMO -> gizmoDrag(e.x - lastX, e.y - lastY)
                Mode.SCULPT_PENDING -> if (hypot(e.x - downX, e.y - downY) > slop) {
                    mode = if (vm.sculptBegin(downX, downY, width, height)) Mode.SCULPT else Mode.ORBIT
                    if (mode == Mode.SCULPT) { vm.sculptMove(e.x, e.y, width, height); requestRender() }
                }
                Mode.DRAW -> { vm.drawTo(e.x, e.y, width, height); requestRender() }
                Mode.SCULPT -> { vm.sculptMove(e.x, e.y, width, height); requestRender() }
                Mode.PAINT -> { vm.paintMove(e.x, e.y, width, height); requestRender() }
                Mode.KNIFE -> vm.knifeLine = floatArrayOf(downX, downY, e.x, e.y)
                Mode.SELECT -> if (vm.selectTool == SelectTool.BOX) vm.selRect = RectF(minOf(downX, e.x), minOf(downY, e.y), maxOf(downX, e.x), maxOf(downY, e.y))
                    else { vm.selRect = RectF(e.x - vm.prefs.circleRadius, e.y - vm.prefs.circleRadius, e.x + vm.prefs.circleRadius, e.y + vm.prefs.circleRadius); vm.paintFaces(e.x, e.y, vm.prefs.circleRadius, width, height) }
                else -> {}
            }
            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPress)
                when (mode) {
                    Mode.PENDING -> if (!longPressed) vm.tapSelect(e.x, e.y, width, height)
                    Mode.SELECT -> { val r = vm.selRect; if (vm.selectTool == SelectTool.BOX && r != null) vm.selectFacesInRect(r, width, height, vm.multiSelect); vm.selRect = null }
                    Mode.GIZMO -> { vm.activeAxis = -1; requestRender() }
                    Mode.PAINT -> vm.paintEnd()
                    Mode.SCULPT -> vm.sculptEnd()
                    Mode.SCULPT_PENDING -> if (vm.sculptBegin(downX, downY, width, height)) { vm.sculptEnd(); requestRender() }
                    Mode.KNIFE -> { val k = vm.knifeLine; vm.knifeLine = null; if (k != null && hypot(k[2] - k[0], k[3] - k[1]) > 24f) vm.applyKnife(k[0], k[1], k[2], k[3], width, height) }
                    else -> {}
                }
                mode = Mode.NONE
            }
            MotionEvent.ACTION_CANCEL -> { handler.removeCallbacks(longPress); vm.activeAxis = -1; vm.selRect = null; vm.knifeLine = null; vm.sculptEnd(); if (mode == Mode.DRAW) vm.drawCancel(); if (mode == Mode.PAINT) vm.paintEnd(); mode = Mode.NONE }
            MotionEvent.ACTION_POINTER_UP -> if (e.pointerCount <= 2) { mode = Mode.NONE; val i = if (e.actionIndex == 0) 1 else 0; lastX = e.getX(i); lastY = e.getY(i) }
        }
        lastX = e.x; lastY = e.y
        return true
    }

    private fun gizmoDrag(dx: Float, dy: Float) {
        val origin = vm.selectedOrigin() ?: return
        when (vm.tool) {
            Tool.MOVE -> { val a = GizmoMath.screenAxis(vm.camera, origin, axis.coerceAtMost(2), width, height) ?: return
                if (axis == 3) return; val l2 = a[0] * a[0] + a[1] * a[1]; if (l2 < 1e-3f) return
                vm.dragTransform(axis, Tool.MOVE, (dx * a[0] + dy * a[1]) / l2) }
            Tool.ROTATE -> { if (axis > 2) return; val a = GizmoMath.screenAxis(vm.camera, origin, axis, width, height) ?: return
                val l = hypot(a[0], a[1]); val sign = if (l > 1e-3f) (dx * a[0] + dy * a[1]) / l else dx
                vm.dragTransform(axis, Tool.ROTATE, sign * 0.6f) }
            Tool.SCALE -> { val a = if (axis <= 2) GizmoMath.screenAxis(vm.camera, origin, axis, width, height) else null
                val l = if (a != null) hypot(a[0], a[1]) else 1f; val d = if (a != null && l > 1e-3f) (dx * a[0] + dy * a[1]) / l else dx - dy
                vm.dragTransform(axis, Tool.SCALE, d * 0.006f) }
            else -> {}
        }
    }

    private fun span(e: MotionEvent) = hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1))
    private fun cx(e: MotionEvent) = (e.getX(0) + e.getX(1)) / 2
    private fun cy(e: MotionEvent) = (e.getY(0) + e.getY(1)) / 2
}
