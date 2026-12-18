# EDX-Studio

EDX-Studio v0.5.0 is a clean-room MIT Java 21 desktop workstation for RBIScript and RBI projects. Phase 5 completes multi-tab piece-table editing, full dark E_DX Rose Swing UI polish, the Welcome/Template Hub, typed inspector controls, RBI Atmos skybox & HDRI loader, advanced Bakery GI, custom vector brand icons, binary `.nbt` / `.rbinbt` / `.schem` tools, `16x128x16` 3D Perlin voxel chunks with 6-axis greedy meshing & Marshintine 4-season tinting, `.rbicrate` voxel world saves & `rbitex.json` texture packs, an offline-first AI diff assistant, split-screen 2-player playtest, and standalone/VPM/Steam exporters.

## Build and run

```bash
./gradlew test
./gradlew assemble
./gradlew run
./gradlew run --args="--profile=game_3d"
```

No-argument startup and `--profile=code_only` do not initialize an OpenGL surface or Vulkan instance (`0 MB` VRAM). A Vulkan 1.3 instance/device capability probe and OpenGL 3.3 core scene canvas are created only after selecting a 3D profile. If the host cannot create the OpenGL surface, the scene switches to a deterministic CPU preview. Hardware ray-tracing status is reported only from physical GPU type, Vulkan extension enumeration, and queried feature bits.

## Workspaces and controls

- Switch profiles from the toolbar or the **Templates / Hub** dialog. Workspace tabs are Code & AI, World & Hammer, Modeler & 2D Studio, Quest & Logic, and Kernel & OS.
- `Ctrl+1` … `Ctrl+5` selects workspaces. `F5` starts/stops Play-In-Editor. `Shift+F5` launches the 2-player split-screen playtest. `F6` reloads `.rbis` data and scene files from disk. `E` triggers the nearby anvil `mobsi` interaction. `Q` opens the Blender-style viewport quick-action menu. `Ctrl+S` saves the current script; `Ctrl+W` closes the active script tab.
- The left explorer shows scene services, data entries, and `Project Files` (defaulting to `templates/first-game`). The right inspector provides typed X/Y/Z color-coded numeric spinners, visual color pickers, and component editing.
- The World workspace supports right-drag orbit, WASD camera movement, middle-drag pan, wheel zoom, click selection, top gizmo/shading bar, RBI Atmos 24h skybox + HDRI/cubemap loader, and Bakery GI baking with `Draft`/`High`/`Ultra` presets, chart padding, `Color Only`/`Dominant Dir`/`Full SH L1` modes, emissive Rose Crystal bounce light, and edge-aware denoising.

## Voxel, NBT, AI, and Export Tools

- **NBT & Schematics**: Clean-room binary `.nbt` codec, lossless `.rbinbt` text format (`rbinbt "namespace:id" { ... }`), interactive tree editor, and Sponge v2/v3 `.schem` + classic `.schematic` import/export.
- **Voxel & Texture Packs**: `VoxelChunkEngine` (`16x128x16` 3D Perlin terrain, 6-axis greedy meshing, Marshintine 4-season tinting, Rose Crystals), `VoxelWorldSaveManager` (`.rbicrate` with `level.rbinbt` & RLE `region/r.<rx>.<rz>.rbinbt`), and `TexturePackLoader` (`.rbicrate` / `.zip` gated by root `rbitex.json` `"format": "0.1"`).
- **AI & Export**: `StudioAiAgent` supports configurable API/Ollama endpoints plus offline RBIScript generation and diagnostic repair with `@file`/`@crate`/`@scene`/`@nbt` context tags and one-click `"Apply to Buffer"`. `GameExporter` supports `--export=standalone`, `--export=vpm`, and `--export=steam`.

## Packaging and releases

The release workflow builds Linux deb/portable tar.gz, Windows exe/msi/zip, and macOS dmg artifacts with custom EDX-Studio icons (`16x16`–`512x512` PNG, `.ico`, `.icns`, `.svg`). A successful push/merge to `main` publishes a uniquely named `v0.5.0-ci.<run>` prerelease; a `v*` tag publishes the stable release. Release assets include `PKGBUILD`, `build-bsd.sh`, and `SHA256SUMS.txt`.

## License

EDX-Studio is MIT licensed and follows [CLAUDE.md](CLAUDE.md): no GPL-3.0 or LGPL-3.0 source code or assets are incorporated. The embedded LWJGL 3.3.6 dependencies are MIT/BSD licensed.
