# Forge3D project format (version 1)

A project is a folder in the app's private storage: `files/projects/<id>/`

| File | Purpose |
|---|---|
| `project.json` | The scene (see below). Written atomically (temp file + rename). |
| `meta.json` | `{ "name": "…" }`, used for the project list. |
| `autosave.json` | Written every 20 s while there are unsaved changes and when the app stops. Deleted on a successful save. If it is newer than `project.json` the app offers recovery. |
| `textures/` | Imported or painted images (`tex_<n>.png|jpg|webp`). Painted textures also keep `tex_<n>.layers/` (one PNG per layer plus `layers.json`). |

## project.json

```
{
  "format": "forge3d-project", "version": 1, "counter": 12, "selected": "obj_3",
  "environment": { "background": [r,g,b], "ambient": 0.35, "ground": true, "shadows": true },
  "collections": [ { "id", "name", "parent", "expanded", "visible" } ],
  "materials":   [ { "id", "name", "baseColor": [r,g,b], "metallic", "roughness", "specular", "opacity",
                     "emission": [r,g,b], "emissionStrength", "textures": { "base|roughness|metallic|normal|ao": "tex_id" } } ],
  "textures":    [ { "id", "name", "file", "width", "height", "scale": [u,v], "rotation", "offset": [u,v], "tiling": [u,v], "filter" } ],
  "lights":      [ { "id", "name", "type": "directional|point|spot", "color", "intensity", "position", "rotation", "range", "angle", "visible" } ],
  "objects":     [ { "id", "name", "kind": "mesh|empty", "parent", "collection", "visible", "locked", "smooth",
                     "position", "rotation" (Euler XYZ degrees), "scale", "materials": ["mat_id", …],
                     "modifiers": [ { "id", "type", "enabled", "params": {…} } ],
                     "vertices": [x,y,z, …],
                     "faces": [ { "v": [indices], "uv": [u,v, … one pair per corner], "m": materialSlot, "p": [0|1 per corner, optional UV pins] } ] } ]
}
```

Conventions: right-handed, Y up, meters. Faces are polygons with counter-clockwise winding facing outward. UV origin is bottom-left (v up); GLB export flips v for glTF.
Undo/redo uses snapshots of this same JSON.
