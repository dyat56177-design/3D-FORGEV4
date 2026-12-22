# Forge3D Studio: handoff (self-contained)

## 0. Owner's request and rules
Upgrade the EXISTING app (not a rewrite) into a professional, Blender-inspired 3D modeler. Owner writes in Indonesian.
- First reach a real 50% of the plan, then another account finishes the rest.
- No placeholders, fake buttons or UI-only demos. Do not count pre-existing features as new.
- Every feature reachable from the app UI, editable parameters, preview, undo/redo, touch friendly, Android performance.
- Do not claim done without tests. Keep existing features. Update this file. Deliver full source ZIP.
- Send files only when asked or finished; spend little on explanations.
- Quality targets: bent tubular chair frame, bicycle frame with clean joins, cable with connectors, sculptable organic mesh.

**Status: the 50% target is NOT confirmed reached. No APK has been built or run on a device yet (see 5).**

## 1. Project
Kotlin Android. `core/` = pure Kotlin geometry; `app/` = Jetpack Compose UI + custom OpenGL ES renderer; `mcp-server/` = TypeScript bridge (untouched). Dependencies: see Gradle files; none added.

## 2. Checklist
[T] added, core tested, app untested | [E] existed before, not verified | [P] partial | [ ] missing

**Curves**: [T] Bezier + auto/vector/aligned/free handles (numeric) [ ] NURBS [T] polyline (`smooth` off) [P] control points (move in vertex mode, "+ Control point", delete/merge via vertex ops; no reorder) [P] automatic handles (Catmull-Rom only) [T] tube sweep, resolution, smoothing, taper, closed loop [T] per-point radius [P] bevel (tube radius only) [P] curve-to-mesh (Apply modifier, untested) [ ] mesh-to-curve [T] draw curve (plane facing camera) [T] custom cross section (concave caps untested)

**Generators**: [T] pipe, cable, spring, screw, bolt (head is a separate shell), stair [ ] flat spiral, rail, mechanical joint, rounded rectangle/profile

**Surfaces**: [T] loft (two curves; `segments` across), sweep [ ] Bezier, NURBS, bridge between curves, multi-section, interpolation controls

**Mesh**: [E] extrude, inset, bridge edge loops, fill holes, edge/vertex slide, loop cut, knife, bevel (width/segments/profile), merge, separate, dissolve, recalc normals (check `Ops.kt` for connect) [ ] individual extrude/inset, spin, screw modifier, grid fill, edge/vertex relax, vertex bevel (verify), edge crease, support loops, face poke

**Quality**: [E] subdivision levels, smooth shading, smooth modifier, weighted normals [ ] mesh validation report

**Deform**: [T] bend, twist, taper, shear, stretch/squash [E] proportional move [ ] lattice, curve deform

**Sculpt**: [P] draw, clay, grab, smooth, inflate, pinch, crease, flatten, scrape, mask; radius, strength, hardness, invert, X/Y/Z symmetry (core tested, touch UI untested) [ ] clay strips, falloff choice, smoothing slider, mask display, brush cursor, numeric input

**Topology/Boolean**: [E] union, difference, intersect, cleanup/weld [ ] remesh, voxel remesh, non-manifold detection tool

**Tool system**: [P] settings, live modifier preview, undo/redo [ ] confirm/cancel, shortcuts, tool search, tool descriptions

**Later**: [ ] dynamic topology, retopology, advanced remesh, stencil/clone/smudge painting, geometry nodes, material system upgrades, asset browser, advanced viewport

## 3. Files (`core` = core/src/main/kotlin/forge3d/core, `app` = app/src/main/kotlin/app/forge3d/studio)
- core/Curve.kt `Curve.path`, `Curve.tube`: centripetal Catmull-Rom, parallel-transport frames, pipe wall, profile.
- core/Surface.kt `loft`, `profile`, `resample`, `stair`, `screw`.
- core/Deform.kt `Deform.run`.
- core/Sculpt.kt `SculptStroke.move`.
- core/Modifiers.kt: registry (`TYPES`, `defaults`, `run`); curve, loft, deforms.
- core/Primitives.kt new types; core/Editor.kt `addPrimitive`, `addCurvePoint`, `checkpoint`.
- app/ui/EditorViewModel.kt `sculptBegin/Move/End`, `pick`; app/gl/ViewportView.kt `Mode.SCULPT`.
- app/ui/Panels.kt `SculptSection`, `ModifierSection`; app/ui/EditorScreen.kt `PRIM`.
- app/gl/ForgeRenderer.kt: draws face-less curve objects; operand-aware cache.

## 4. Architecture
Editor owns Scene; SceneObject = base Mesh (vertices + polygon faces) + modifier list; `Modifiers.evaluate` builds what is drawn. A curve is a face-less mesh whose vertex order is the path. New modifier: add to `TYPES`, `defaults`, `run`; panel renders Number/Boolean params, and a String named `operand` as an object picker. Other String params need UI code. Geometry goes in `core/` with tests.

## 5. Verification (2026-12-22) and known risks
- `core`: 83/83 pass (incl. AuditTest, StressTest) (kotlinc 2.0.21 + JUnit 4.13.2, not via Gradle). `app` unit test: 2/2. `mcp-server`: 17/17, tsc build ok.
- `app`: Kotlin front-end + Compose checker report 0 errors. Method: kotlinc with android-35.jar and AndroidX classes converted (dex2jar) from a third-party debug APK with near-identical versions (Compose 1.7.6 vs 1.7.5), @Composable annotations restored from Composer signatures. Back-end codegen, dexing, packaging and @OptIn requirements were NOT verified. Resources/manifest link with aapt2 against API 30.
- Gradle build was impossible in that sandbox (Google Maven / Maven Central blocked). **A real `assembleDebug` is still required.**
- Fixed (tests in CurveWorkflowTest): cable/pipe/spring missing from OBJ/glTF export; cleanup, merge, delete or merge of control points erasing the whole curve; mirror/subsurf/etc. on a curve destroying it; join and boolean ignoring curves.
- Fixed, compile-checked only, needs device test: stray sculpt dab on two-finger gesture; sculpt on locked objects; sculpt masks leaking between projects; wrong options for weighted-normal mode; no way to clear a modifier operand; boolean not refreshing when the operand curve changes.
- Bezier, point radius, draw curve: core tested, UI compile-checked only.
- Device checklist: draw a curve; edit a point handle and radius; pinch with a brush on; tap and drag sculpt; delete a control point in vertex mode; export a cable.
- Risks: undo stores a full-scene JSON per stroke; sculpt and pick are brute force; a curve whose curve modifier is disabled draws nothing; paint tool still dabs on two-finger gestures (not changed); masks are not saved and go stale after topology changes.

## MCP expansion (38 old + 48 new = 86 tools)
Done: groups A-F plus run_workflow (core/AdvancedTools.kt, Nurbs.kt, mcp-server/src/tools-advanced.ts). Also changed: Tools.kt, Editor.kt (atomic, addCurve), Modifiers.kt (nurbs), Sculpt.kt (clay_strips, blob), Surface.kt.
Tested: every new tool through ToolDispatcher with JSON arguments and exact undo/redo; rejection and rollback; 19k-vertex mesh; server registry parity, forwarding and schema rejection.
Not tested: real app <-> server bridge on a device, viewport appearance, approval dialog, phone performance, APK build.
Not done: deform origin/falloff, NURBS editing UI, sculpt mask through MCP persistence, UV generation for new surfaces.

## 6. Build and test
`./gradlew :core:test :app:testDebugUnitTest :app:assembleDebug` (Android SDK required), or use `ZIP-BUILD-WORKFLOW.yml` on GitHub Actions with the zip named `Forge3D-Studio-Complete.zip`.

## 7. Next session, in order
1. Read this. Get the Gradle/GitHub Actions build log; fix any error.
2. Device checklist above, plus: add cable, edit points, save/load, each modifier, each sculpt brush.
3. Added, core-tested, UI compile-checked only: spiral, rounded_rect, rail, joint, relax, voxel remesh, mesh check, lattice, curve_deform, 4-section loft. Still missing: NURBS, draggable handles, gear-like generators beyond these, saved sculpt masks.
4. Audit [E] items against section 0.
5. Update this file.
