# Forge3D Studio

Aplikasi 3D modeling native untuk Android (Kotlin, Jetpack Compose, OpenGL ES 3.0), dengan mode landscape, editor mesh, material PBR, texture, UV, dan kontrol AI lewat MCP.

> **Status jujur:** modul `core` (geometri, scene, tool MCP, GLB/OBJ) dan `mcp-server` sudah dijalankan dan lulus tes di lingkungan pembuatnya (44 tes Kotlin, 15 tes server, 2 tes helper MCP client). **Kode aplikasi Android (UI Compose, renderer OpenGL, painting) belum pernah dikompilasi atau dijalankan di perangkat**, karena SDK Android tidak tersedia saat dibuat; hanya sintaks dan konsistensi antar-file yang diperiksa. Build pertama di GitHub Actions kemungkinan menampilkan beberapa error kompilasi kecil; tempelkan lognya ke Claude untuk diperbaiki. Perilaku visual (shadow, bevel di viewport, gesture) juga baru bisa dinilai setelah APK dijalankan.

## Struktur

```
core/         Geometri, scene, modifier, UV, material, undo, project JSON, tool MCP, OBJ/GLB (Kotlin murni, ada unit test)
app/          Aplikasi Android: UI Compose, renderer OpenGL ES, penyimpanan project, MCP client, bridge
mcp-server/   Server MCP (Node.js + TypeScript, Streamable HTTP) yang meneruskan tool ke aplikasi
docs/         Format project dan dokumentasi MCP
.github/      Workflow build APK + tes
```

## Cara mendapatkan APK dari HP (tanpa komputer)

GitHub tidak mengekstrak ZIP saat upload, jadi gunakan workflow pembantu:

1. Buat repository baru di GitHub (browser HP, mode "Desktop site" membantu).
2. **Add file → Create new file**, nama: `.github/workflows/zip-build.yml`. Isi dengan isi file `ZIP-BUILD-WORKFLOW.yml` (ada di dalam ZIP; buka dengan aplikasi file manager). Commit.
3. **Add file → Upload files**, pilih `Forge3D-Studio-Complete.zip` (jangan ganti namanya). Commit.
4. Buka tab **Actions** → run "Build from ZIP". Tunggu sekitar 10 sampai 15 menit pada build pertama.
5. Buka run yang selesai → bagian **Artifacts** → unduh `Forge3D-Studio-debug-apk` → ekstrak → pasang `app-debug.apk` (izinkan "install from unknown sources").

Source juga otomatis di-commit ke repo (tanpa folder `.github`). Jika Anda ingin workflow normal (`android.yml`) di repo, salin `.github/workflows/android.yml` lewat **Create new file** dengan cara yang sama.

Jika build gagal, buka run → job yang merah → salin baris `error:` pertama dan kirim ke Claude.

APK debug ditandatangani dengan kunci debug, cukup untuk dipakai sendiri.

## Menjalankan server MCP

```bash
cd mcp-server
cp .env.example .env        # isi FORGE_TOKEN dengan string acak panjang
npm ci && npm run build && npm start
```

Opsi hosting: Docker (`mcp-server/Dockerfile`) di Render, Railway, Fly.io, VPS; atau dari PC dengan tunnel HTTPS (misalnya `cloudflared tunnel --url http://localhost:8787`). Cek `GET /health`.

Di aplikasi: panel **MCP** → isi URL server + token → **Connect**. Lalu tambahkan server ke klien AI Anda dengan alamat `https://HOST/mcp`.

### Jika klien AI tidak bisa mengirim header token

Pakai token di URL (cadangan, sudah didukung server dan aplikasi):

- `https://HOST/t/<TOKEN>/mcp` (disarankan)
- `https://HOST/mcp?token=<TOKEN>`

Atau header `X-API-Key`. Detail dan catatan keamanan ada di `docs/MCP.md`. Gunakan HTTPS, token acak panjang, dan ganti token jika URL bocor.

Keamanan: autentikasi token, token read-only opsional, rate limit per token+IP, validasi zod, batas ukuran body, redaksi token di log, dan di aplikasi: izin per kategori tool serta opsi "tanya sebelum setiap edit".

## Fitur (semua dikodekan)

- **Viewport OpenGL ES 3.0**: orbit, pan, pinch zoom, preset view, perspective/orthographic (FOV bisa diatur), focus, Wire/Solid/Material, grid, sumbu dan titik origin, outline seleksi, gizmo Move/Rotate/Scale, long-press menu, sensitivitas gesture, skala render manual dan adaptif, shadow map (lampu directional/spot pertama) dengan ground shadow catcher, lampu directional/point/spot/area.
- **Primitive**: cube, UV sphere, icosphere, cylinder, cone, plane, torus, circle, wedge, capsule, plus **custom** (lathe dari profil titik buatan sendiri, star prism).
- **Seleksi mesh**: Object, Vertex, Edge, Face; tap, multi, box, circle, all/none/invert, select loop dan ring.
- **Edit mesh**: extrude (normal atau sumbu), inset, **bevel** (segmen, smoothness), **loop cut**, **knife**, **bisect**, subdivide, merge (center/first/last/distance), **dissolve**, **bridge edge loops**, fill, separate, join, delete vertex/edge/face, flip/recalculate normals, **symmetrize**, **proportional editing** (4 falloff), **mirror editing** (X/Y/Z), edge slide, vertex slide, loop tools (circle/flatten/space), boolean union/difference/intersect, mesh cleanup, weighted normals.
- **Transform objek**: move/rotate/scale numerik dan gizmo, duplicate, delete, rename, group/ungroup, align, snap, mirror objek, set origin/pivot (center, bottom, selection), apply scale/apply all.
- **Modifier stack**: mirror, bevel, subdivision surface, solidify, array, boolean, decimate, smooth, weighted normal; tambah, hapus, aktif/nonaktif, urutkan, apply, preview langsung.
- **Material PBR**: color wheel, HEX/RGB/HSV, **eyedropper** (ambil warna dari objek), metallic, roughness, specular, opacity, emission, normal map, AO, material per face, library material.
- **Texture**: import PNG/JPG/WebP, 5 channel, scale/rotation/offset/tiling/filter, info resolusi, library, replace, export/share, asset library lintas project.
- **Texture painting**: kuas, penghapus, ukuran, strength, hardness, warna, layer (visibilitas, opacity, urutan), undo/redo per goresan, disimpan ke PNG + folder layer.
- **UV editor**: unwrap (smart project), pack, reset, seleksi island/vertex/edge, move/rotate/scale, **pin/unpin**, grid, preview texture, zoom/pan; perubahan langsung terlihat di viewport 3D.
- **Scene**: outliner (collection, parent, hide, lock, expand/collapse), world (warna latar, ambient, ground, shadow), undo/redo, history, autosave 20 detik, pemulihan crash, manajemen project lengkap, import/export GLB/GLTF/OBJ dengan **preview sebelum export**.
- **MCP**: klien (tambah/edit/hapus server, connect, daftar tool, jalankan tool, izin) dan bridge ke server Node; 86 tool (daftar lanjutan di `docs/MCP.md`) termasuk `bevel_mesh`, `loop_cut_mesh`, `bisect_mesh`, `symmetrize_mesh`, `cleanup_mesh`.

## Batasan yang perlu Anda ketahui

- Kompresi texture (ETC2/ASTC) tidak diterapkan; texture lebih besar dari 2048 px diperkecil saat dimuat.
- Area light adalah pendekatan (highlight melembut menurut ukuran), bukan area light fisik. Shadow hanya dari satu lampu (directional atau spot pertama).
- Bevel dan dissolve vertex membutuhkan geometri manifold yang tertutup di sekitar elemen terpilih; mesh terbuka ditolak dengan pesan jelas. Boolean memakai BSP: paling stabil pada mesh tertutup, UV hasilnya dibuat ulang otomatis.
- Knife memotong seluruh mesh sepanjang arah pandang (bukan hanya sisi yang terlihat). Seleksi vertex/edge menolak sisi belakang objek kecuali mode Wire.
- Mirror editing hanya untuk Move. Gizmo edit mengabaikan transform parent. Painting mengabaikan pengaturan scale/tiling texture dan tidak mencegah UV yang tumpang tindih.
- Maksimal 4 lampu aktif di shader. Lampu dan environment tidak ikut diekspor ke GLB/OBJ.
- Boolean/solidify/dll. bekerja pada mesh sedang; mesh puluhan ribu poligon bisa lambat di ponsel.

## Pengembangan

```bash
./gradlew :core:test            # tes geometri/tool/IO
./gradlew :app:assembleDebug    # butuh Android SDK
cd mcp-server && npm test
```
