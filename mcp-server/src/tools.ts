import { z } from 'zod'
import { ADVANCED_TOOLS } from './tools-advanced.js'

const finite = z.number().finite()
const vec3 = z.array(finite).length(3)
const vec2 = z.array(finite).length(2)
const id = z.string().min(1).max(200).describe('Object id (e.g. obj_3) or exact object name')
const hex = z.string().regex(/^#?([0-9a-fA-F]{3}|[0-9a-fA-F]{6})$/, 'Use #RRGGBB')
const color = z.union([hex, z.array(z.number().min(0).max(1)).length(3)]).describe('"#RRGGBB" or [r,g,b] in 0..1')
const unit = z.number().min(0).max(1)
const faces = z.union([
  z.array(z.number().int().min(0)).max(200000),
  z.enum(['all', 'selected', 'none', '+x', '-x', '+y', '-y', '+z', '-z'])
]).describe("Face indices, or a selector: 'all', 'selected', or the faces whose normal points along '+x','-x','+y','-y','+z','-z'")

export interface ToolDef { name: string; description: string; shape: z.ZodRawShape; readOnly?: boolean }

const PRIMS = ['cube', 'uv_sphere', 'icosphere', 'cylinder', 'cone', 'plane', 'torus', 'circle', 'wedge', 'capsule', 'custom_lathe', 'star_prism'] as const
const edgeRef = z.tuple([z.number().int().min(0), z.number().int().min(0)]).describe('An edge as [vertexIndexA, vertexIndexB]')

const CORE_TOOLS: ToolDef[] = [
  // ---- scene ----
  { name: 'inspect_scene', readOnly: true, description: 'Full snapshot of the scene: objects (transforms, mesh size, materials, modifiers), materials, textures, collections, lights, selection.', shape: {} },
  { name: 'list_objects', readOnly: true, description: 'Compact list of object ids, names and kinds.', shape: {} },
  { name: 'select_object', description: 'Select an object (and optionally faces). Pass no object_id to deselect.', shape: { object_id: id.optional(), faces: faces.optional() } },
  { name: 'create_collection', description: 'Create an outliner collection.', shape: { name: z.string().min(1).max(100), parent_id: z.string().max(100).optional() } },
  { name: 'rename_object', description: 'Rename an object.', shape: { object_id: id, name: z.string().min(1).max(100) } },
  { name: 'delete_object', description: 'Delete an object and its children.', shape: { object_id: id } },
  // ---- modeling ----
  { name: 'create_primitive', description: 'Create a mesh primitive. Sizes are in meters (Y is up). Not every parameter applies to every shape: cube(width,height,depth|size), uv_sphere(radius,segments,rings), icosphere(radius,subdivisions 0-5), cylinder/cone(radius,height,segments), plane(width,depth,segments), torus(major_radius,minor_radius,segments,rings), circle(radius,segments), wedge(width,height,depth), capsule(radius,height,segments,rings), custom_lathe(profile: [[radius,y],...] top to bottom, radius 0 at an end makes a pole; segments), star_prism(points, outer_radius, inner_radius, height).',
    shape: { type: z.enum(PRIMS), name: z.string().min(1).max(100).optional(), position: vec3.optional(), size: z.number().positive().max(1000).optional(), width: z.number().positive().max(1000).optional(),
      height: z.number().positive().max(1000).optional(), depth: z.number().positive().max(1000).optional(), radius: z.number().positive().max(1000).optional(), major_radius: z.number().positive().max(1000).optional(),
      minor_radius: z.number().positive().max(1000).optional(), profile: z.array(z.tuple([z.number().min(0).max(1000), z.number().min(-1000).max(1000)])).min(2).max(128).optional(), points: z.number().int().min(3).max(64).optional(), outer_radius: z.number().positive().max(1000).optional(), inner_radius: z.number().positive().max(1000).optional(), segments: z.number().int().min(3).max(256).optional(), rings: z.number().int().min(2).max(128).optional(), subdivisions: z.number().int().min(0).max(5).optional() } },
  { name: 'transform_object', description: 'Set (or with relative=true, add to) position, rotation (Euler XYZ degrees) and scale.', shape: { object_id: id, position: vec3.optional(), rotation: vec3.optional(), scale: vec3.optional(), relative: z.boolean().optional() } },
  { name: 'duplicate_object', description: 'Duplicate an object (mesh, materials, modifiers).', shape: { object_id: id, offset: vec3.optional() } },
  { name: 'extrude_mesh', description: 'Extrude faces along their normal. Faces default to the current face selection. The extruded faces stay selected, so call inset_mesh/extrude_mesh again with faces="selected" to chain operations.', shape: { object_id: id, faces: faces.optional(), distance: z.number().min(-100).max(100) } },
  { name: 'inset_mesh', description: 'Inset face regions (mitered). Optional depth moves the inset along the normal. Inset faces stay selected.', shape: { object_id: id, faces: faces.optional(), thickness: z.number().min(0).max(100), depth: z.number().min(-100).max(100).optional() } },
  { name: 'bevel_mesh', description: "Bevel edges. edges: 'sharp' (edges whose faces meet at more than angle degrees, default 30), 'all', 'selected', or a list of [vertexA, vertexB] pairs. Needs closed manifold geometry around the edges. segments>1 makes a rounded profile; smooth blends flat (0) to circular (1).", shape: { object_id: id, edges: z.union([z.enum(['sharp', 'all', 'selected']), z.array(edgeRef).max(100000)]).optional(), angle: z.number().min(0).max(180).optional(), width: z.number().min(0.0001).max(100), segments: z.number().int().min(1).max(16).optional(), smooth: z.number().min(0).max(1).optional() } },
  { name: 'loop_cut_mesh', description: 'Insert edge loops across the quad ring that contains the given edge. slide (-1..1) shifts the cuts along the ring.', shape: { object_id: id, edge: edgeRef, cuts: z.number().int().min(1).max(32).optional(), slide: z.number().min(-1).max(1).optional() } },
  { name: 'bisect_mesh', description: 'Cut the mesh with a plane (also the knife operation). clear removes the inner (negative normal side), outer, or neither side.', shape: { object_id: id, point: vec3.optional(), normal: vec3, clear: z.enum(['none', 'inner', 'outer']).optional() } },
  { name: 'symmetrize_mesh', description: 'Make the mesh symmetric along a local axis by keeping one half and mirroring it.', shape: { object_id: id, axis: z.enum(['x', 'y', 'z']).optional(), direction: z.enum(['positive', 'negative']).optional() } },
  { name: 'cleanup_mesh', description: 'Remove loose vertices, zero-area and duplicate faces, weld close vertices and optionally fix normals.', shape: { object_id: id, merge_distance: z.number().min(0).max(1).optional(), fix_normals: z.boolean().optional() } },
  { name: 'subdivide_mesh', description: 'Subdivide the whole mesh. smooth=true uses Catmull-Clark (rounds the shape); false keeps the shape and only adds geometry.', shape: { object_id: id, levels: z.number().int().min(1).max(4).optional(), smooth: z.boolean().optional() } },
  { name: 'mirror_mesh', description: 'Mirror the mesh across a local axis plane through the origin, duplicating geometry and welding the seam.', shape: { object_id: id, axis: z.enum(['x', 'y', 'z']).optional(), merge: z.boolean().optional() } },
  { name: 'boolean_mesh', description: 'Boolean between two closed meshes. The result replaces object_id; the operand is deleted unless delete_operand=false.', shape: { object_id: id, operand_id: id, operation: z.enum(['union', 'difference', 'intersect']).optional(), delete_operand: z.boolean().optional() } },
  { name: 'join_objects', description: 'Join several mesh objects into the first one.', shape: { object_ids: z.array(id).min(2).max(100) } },
  { name: 'add_modifier', description: 'Add a non-destructive modifier. Types and params: mirror{axis 0-2,merge,threshold}, subsurf{levels,smooth}, solidify{thickness,offset}, array{count,offset_x,offset_y,offset_z}, boolean{operation,operand}, decimate{ratio}, smooth{iterations,factor}, bevel{width,segments,angle,smooth}, weighted_normal{mode area|angle,power,threshold}.',
    shape: { object_id: id, type: z.enum(['mirror', 'subsurf', 'solidify', 'array', 'boolean', 'decimate', 'smooth', 'bevel', 'weighted_normal']), params: z.record(z.string(), z.union([z.number(), z.string(), z.boolean()])).optional() } },
  { name: 'apply_modifier', description: 'Bake a modifier (and the enabled modifiers above it) into the mesh.', shape: { object_id: id, modifier_id: z.string().min(1).max(100) } },
  // ---- materials ----
  { name: 'create_material', description: 'Create a PBR material, optionally assigning it to an object.', shape: { name: z.string().min(1).max(100).optional(), base_color: color.optional(), metallic: unit.optional(), roughness: unit.optional(), specular: unit.optional(),
      opacity: unit.optional(), emission_color: color.optional(), emission_strength: z.number().min(0).max(100).optional(), assign_to: id.optional() } },
  { name: 'modify_material', description: 'Change material parameters.', shape: { material_id: z.string().min(1).max(200), name: z.string().min(1).max(100).optional(), base_color: color.optional(), metallic: unit.optional(), roughness: unit.optional(),
      specular: unit.optional(), opacity: unit.optional(), emission_color: color.optional(), emission_strength: z.number().min(0).max(100).optional() } },
  { name: 'assign_material', description: 'Assign a material to a whole object, or to specific faces (creates a material slot).', shape: { object_id: id, material_id: z.string().min(1).max(200), faces: faces.optional() } },
  { name: 'change_object_color', description: 'Quickly recolor an object. Creates a private material if the current one is shared.', shape: { object_id: id, color: color } },
  // ---- textures ----
  { name: 'import_texture', description: 'Import a PNG/JPG/WebP image into the texture library from base64 data or a URL.', shape: { name: z.string().min(1).max(100).optional(), data_base64: z.string().max(30 * 1024 * 1024).optional(), url: z.string().url().max(2000).optional() } },
  { name: 'assign_texture', description: 'Assign a library texture to a material channel (omit texture_id to clear).', shape: { material_id: z.string().min(1).max(200), channel: z.enum(['base', 'roughness', 'metallic', 'normal', 'ao']), texture_id: z.string().max(200).optional() } },
  { name: 'inspect_texture', readOnly: true, description: 'Resolution and mapping settings of a texture.', shape: { texture_id: z.string().min(1).max(200) } },
  { name: 'modify_texture_settings', description: 'Change texture scale, rotation (degrees), offset, tiling and filtering.', shape: { texture_id: z.string().min(1).max(200), scale: vec2.optional(), rotation: finite.optional(), offset: vec2.optional(), tiling: vec2.optional(), filter: z.enum(['nearest', 'linear', 'trilinear']).optional() } },
  // ---- uv ----
  { name: 'unwrap_uv', description: 'Smart UV project: groups faces into islands and packs them into the 0..1 square.', shape: { object_id: id, margin: z.number().min(0).max(0.2).optional() } },
  { name: 'transform_uv', description: 'Move/rotate/scale the UVs of faces around their center. scale may be a number or [u,v].', shape: { object_id: id, faces: faces.optional(), offset: vec2.optional(), rotation: finite.optional(), scale: z.union([z.number().positive(), vec2]).optional() } },
  { name: 'pack_uv_islands', description: 'Repack the existing UV islands without re-projecting.', shape: { object_id: id, margin: z.number().min(0).max(0.2).optional() } },
  // ---- project ----
  { name: 'save_project', description: 'Save the project on the device.', shape: { name: z.string().min(1).max(100).optional() } },
  { name: 'inspect_project', readOnly: true, description: 'Project name, location, size and unsaved-changes state.', shape: {} },
  { name: 'export_project', description: 'Export the scene to GLB, GLTF or OBJ on the device.', shape: { format: z.enum(['glb', 'gltf', 'obj']), name: z.string().min(1).max(100).optional() } },
  { name: 'undo', description: 'Undo the last edit.', shape: {} },
  { name: 'redo', description: 'Redo the last undone edit.', shape: {} }
]

export const TOOLS: ToolDef[] = [...CORE_TOOLS, ...ADVANCED_TOOLS]
