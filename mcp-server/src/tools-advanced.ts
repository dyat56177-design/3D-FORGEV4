import { z } from 'zod'
import type { ToolDef } from './tools.js'

const n = (lo: number, hi: number) => z.number().finite().min(lo).max(hi)
const int = (lo: number, hi: number) => z.number().int().min(lo).max(hi)
const vec3 = z.array(n(-10000, 10000)).length(3)
const points = (min = 2) => z.array(vec3).min(min).max(500)
const id = z.string().min(1).max(200)
const name = z.string().min(1).max(100).optional()
const axis = z.enum(['x', 'y', 'z']).optional()
const faces = z.union([z.array(int(0, 1_000_000)).max(200000), z.enum(['all', 'selected', '+x', '-x', '+y', '-y', '+z', '-z'])])
const edges = z.array(z.tuple([int(0, 1_000_000), int(0, 1_000_000)])).min(1).max(20000)
const verts = z.array(int(0, 1_000_000)).min(1).max(20000)
const handle = z.enum(['auto', 'automatic', 'aligned', 'vector', 'free'])
const brush = z.enum(['draw', 'clay', 'clay_strips', 'inflate', 'grab', 'smooth', 'flatten', 'scrape', 'crease', 'pinch', 'blob', 'mask'])
const brushShape = { brush: brush.optional(), radius: n(0.001, 100).optional(), strength: n(0.01, 1).optional() }
const tube = { name, radius: n(0.001, 100).optional(), sides: int(3, 64).optional(), resolution: int(1, 32).optional(), closed: z.boolean().optional(), wall: n(0, 100).optional() }
const t = (name: string, description: string, shape: z.ZodRawShape): ToolDef => ({ name, description, shape })
const obj = (name: string, description: string, shape: z.ZodRawShape = {}) => t(name, description, { object_id: id, ...shape })
const place = { name, position: vec3.optional() }

export const ADVANCED_TOOLS: ToolDef[] = [
  t('create_bezier_curve', 'Editable Bezier curve drawn as a tube (cables, hoses, chair frames, handles). Points are in meters, Y up.', { points: points(), handle: handle.optional(), ...tube }),
  obj('edit_curve_points', 'Move, delete or insert control points of a curve. Applied in that order; delete uses current indices.', { set: z.array(z.object({ index: int(0, 100000), position: vec3 })).max(500).optional(), delete: verts.optional(), insert: z.object({ after: int(0, 100000), position: vec3 }).optional() }),
  obj('set_curve_handles', 'Set one point handle type. out/in are offsets from the point (aligned uses out; free uses both).', { index: int(0, 100000), type: handle, out: vec3.optional(), in: vec3.optional() }),
  obj('set_curve_radius', 'Variable thickness: tube radius, end taper, and one radius factor per control point.', { radius: n(0.001, 100).optional(), end_scale: n(0.01, 10).optional(), radii: z.array(n(0.01, 20)).min(1).max(500).optional() }),
  t('draw_curve', 'Turn a freehand stroke (dense points) into a simplified editable curve.', { points: points(), tolerance: n(0.0001, 10).optional(), radius: n(0.001, 100).optional() }),
  obj('curve_to_mesh', 'Bake a curve into an editable mesh.'),
  obj('sweep_along_path', 'Sweep a cross-section (profile curve id) along this curve. convert=true bakes it.', { profile_id: id.optional(), radius: n(0.001, 100).optional(), convert: z.boolean().optional() }),
  t('create_curve_profile', 'Closed cross-section curve for sweeps and lofts, in the XY plane.', { name, shape: z.enum(['circle', 'polygon', 'rectangle', 'rounded_rectangle', 'custom']).optional(), width: n(0.001, 100).optional(), height: n(0.001, 100).optional(), corner: n(0.001, 50).optional(), sides: int(3, 32).optional(), points: points(3).optional() }),

  t('create_loft_surface', 'Smooth surface through 2 to 16 curves, in order. Creates a new mesh.', { name, section_ids: z.array(id).min(2).max(16), segments: int(1, 64).optional() }),
  t('create_sweep_surface', 'Create a path and sweep it (with an optional profile curve) straight to a mesh.', { points: points(), profile_id: id.optional(), ...tube }),
  obj('bridge_surfaces', 'Join two meshes and connect their open borders. Each needs exactly one open loop.', { target_id: id }),
  t('create_nurbs_surface', 'Editable rational B-spline surface from a u_count x v_count control grid (row major, u fastest).', { name, u_count: int(2, 16).optional(), v_count: int(2, 16).optional(), width: n(0.01, 1000).optional(), depth: n(0.01, 1000).optional(), points: points(4).optional(), degree: int(1, 5).optional(), resolution: int(2, 128).optional() }),
  obj('edit_surface_control_points', 'Move or re-weight NURBS control points.', { points: z.array(z.object({ u: int(0, 15), v: int(0, 15), position: vec3.optional(), weight: n(0.01, 100).optional() })).min(1).max(256) }),
  obj('convert_surface_to_mesh', 'Bake a NURBS or loft surface into a mesh.'),

  obj('sculpt_mesh', 'Move real vertices with a brush along a stroke. Stroke points are object-local, on or near the surface. Needs enough vertices (subdivide or voxel_remesh first). grab needs 2+ points.', { stroke: z.array(vec3).min(1).max(500), invert: z.boolean().optional(), ...brushShape }),
  t('sculpt_brush_settings', 'Default brush, radius and strength for later sculpt_mesh calls.', brushShape),
  t('sculpt_symmetry', 'Mirror axes for later sculpt_mesh calls.', { x: z.boolean().optional(), y: z.boolean().optional(), z: z.boolean().optional() }),
  obj('voxel_remesh', 'Rebuild a closed mesh with even quads; overlapping parts are fused. Sharp edges get rounded.', { resolution: int(8, 96).optional() }),
  obj('smooth_mesh', 'Laplacian smoothing (bakes enabled modifiers).', { iterations: int(1, 50).optional(), factor: n(0, 1).optional() }),
  obj('relax_mesh', 'Even out vertices without shrinking; open borders stay.', { iterations: int(1, 50).optional() }),

  ...(['bend', 'twist'] as const).map(k => obj(`${k}_mesh`, `${k} a mesh around its center. angle in degrees; strength blends the result.`, { angle: n(-3600, 3600), axis, strength: n(0, 1).optional() })),
  ...(['taper', 'shear', 'stretch'] as const).map(k => obj(`${k}_mesh`, `${k} a mesh along an axis. strength blends the result.`, { amount: n(-100, 100), axis, strength: n(0, 1).optional() })),
  obj('lattice_deform', '2x2x2 lattice: 8 corner offsets, index bit0=+X, bit1=+Y, bit2=+Z.', { offsets: z.array(vec3).length(8) }),
  obj('curve_deform', 'Bend a mesh so the chosen axis (0=X,1=Y,2=Z) follows a curve. Needs vertices along that axis.', { curve_id: id, axis: int(0, 2).optional() }),

  obj('bridge_edge_loops', 'Connect two edge loops with faces.', { edges }),
  obj('grid_fill', 'Fill one even-sized hole loop with a quad grid.', { vertices: verts }),
  obj('edge_slide', 'Slide edges along neighbouring faces.', { edges, factor: n(-1, 1) }),
  obj('vertex_slide', 'Slide a vertex along an adjacent edge.', { vertex: int(0, 1_000_000), factor: n(-1, 1) }),
  obj('inset_faces', 'Inset face regions.', { faces, thickness: n(0, 100).optional(), depth: n(-100, 100).optional() }),
  obj('extrude_region', 'Extrude a face region along its normal.', { faces, distance: n(-100, 100).optional() }),
  obj('merge_vertices', 'Merge vertices or curve points.', { vertices: verts, mode: z.enum(['center', 'first', 'last']).optional() }),
  obj('dissolve_edges', 'Remove edges and merge the faces beside them.', { edges }),
  obj('recalculate_normals', 'Make face normals consistent and outward.'),
  obj('repair_mesh', 'Weld, drop bad faces and loose vertices, fix normals; reports open/non-manifold edges before and after.', { merge_distance: n(0, 1).optional() }),

  t('generate_cable', 'Hanging cable between two points, as an editable curve.', { start: vec3, end: vec3, sag: n(-100, 100).optional(), ...tube }),
  t('generate_pipe', 'Hollow pipe along points, as an editable curve.', { points: points(), ...tube }),
  t('generate_rail', 'Two rails with sleepers.', { ...place, length: n(0.5, 100).optional(), gauge: n(0.1, 10).optional(), sleepers: int(2, 100).optional() }),
  t('generate_spring', 'Editable coil spring.', { ...place, coil_radius: n(0.05, 20).optional(), height: n(0.05, 50).optional(), turns: int(1, 50).optional(), radius: n(0.005, 2).optional() }),
  ...(['bolt', 'screw'] as const).map(k => t(`generate_${k}`, `Threaded ${k}.`, { ...place, radius: n(0.01, 10).optional(), length: n(0.02, 50).optional(), pitch: n(0.01, 5).optional() })),
  t('generate_mechanical_joint', 'Ball joint with two shafts.', { ...place, radius: n(0.02, 10).optional(), length: n(0.05, 30).optional() }),
  t('generate_chain', 'Interlocked chain links along X.', { ...place, links: int(2, 100).optional(), radius: n(0.01, 10).optional(), thickness: n(0.002, 4).optional() }),
  t('generate_staircase', 'Straight staircase.', { ...place, steps: int(1, 64).optional(), width: n(0.1, 50).optional(), rise: n(0.02, 5).optional(), run: n(0.02, 5).optional() }),
  obj('generate_panel_lines', 'Cut a recessed groove inside selected faces.', { faces, margin: n(0, 100).optional(), width: n(0.001, 10).optional(), depth: n(0.001, 10).optional() }),

  t('run_workflow', 'Run up to 30 geometry tools as one undo step; if any fails nothing changes. "$1" refers to the object from step 1. Example: generate_cable, then curve_to_mesh with object_id "$1". Project, material and UV tools are not allowed.', { steps: z.array(z.object({ tool: id, args: z.record(z.string(), z.unknown()).optional() })).min(1).max(30) })
]
