# EDX-Studio

EDX-Studio v0.4.0 is a Java 21 desktop studio for RBIScript and RBI projects. Phase 4 adds a hierarchical cuboid/voxel modeler with UV exports, visual logic graph/code generation, and an optional QEMU kernel workbench.

## Build and run

```bash
./gradlew test
./gradlew assemble
./gradlew run
./gradlew run --args="--profile=game_3d"
```

No-argument startup opens the code-only workspace. `code_only`, `app_ui`, and `kernel_os` do not create an OpenGL surface or Vulkan instance. A Vulkan 1.3 instance/device capability probe and OpenGL 3.3 core scene canvas are created only after selecting a 3D profile. If the host cannot create the OpenGL surface, the scene switches to a deterministic CPU preview. Hardware ray-tracing status is reported only from physical GPU type, Vulkan extension enumeration, and queried feature bits; the viewport does not claim a Vulkan swapchain renderer.

## Workspaces and controls

- Switch profiles from the toolbar. Workspace tabs are Code & AI, World & Hammer, Modeler & 2D Studio, Quest & Logic, and Kernel & OS.
- `Ctrl+1` … `Ctrl+5` selects workspaces. `F5` starts/stops the first-game preview. `F6` reloads `.rbis` data and scene files from disk. `E` triggers the nearby anvil `mobsi` interaction. `Ctrl+S` saves the current script.
- The left explorer shows scene services, data entries, and project files. The right inspector edits properties/components. The bottom RB-Term and diagnostics panes show runtime output and editor errors.
- The World workspace supports right-drag orbit, WASD camera movement, middle-drag pan, wheel zoom, and click selection. GI baking runs asynchronously with configurable bounces, samples, denoising, SH L1 probes, and progress feedback.

## Data and texture tools

The project loader reads `data/**/*.rbis` and `scenes/**/*.rbis` into `DataRegistry`. Play mode advances a fixed tick and a 24-hour village blacksmith schedule. `/reload` swaps parsed item, biome, and loot data while play is active. The texture canvas supports RGBA layers, five blend modes, wrap tiling, mirror axes, Sobel normal maps, and PNG export.

Workspace 3 contains the cuboid and voxel modeler, editable group hierarchy, box UV atlas, mirror/array previews, UV painting, `.rbimesh` crate export, and Minecraft block plus GeckoLib-compatible entity model JSON export. Workspace 4 edits event/condition/action graphs, supports reusable composite nodes, and keeps generated `.rbis` code in a live preview. Workspace 5 can start an installed `qemu-system-x86_64` against a user-selected ISO and display COM1 output; QEMU is optional and its absence is reported with installation guidance. These workspaces do not initialize a GPU for code-only startup.

## Packaging and releases

The release workflow builds Linux deb/portable tar.gz, Windows exe/msi/zip, and macOS dmg artifacts. A successful push/merge to `main` publishes a uniquely named `v0.4.0-ci.<run>` prerelease; a `v*` tag publishes the stable release. Release assets include `PKGBUILD`, `build-bsd.sh`, and `SHA256SUMS.txt`.

## License

EDX-Studio is MIT licensed and follows [CLAUDE.md](CLAUDE.md): no GPL-3.0 or LGPL-3.0 source code or assets are incorporated. The embedded LWJGL AWT surface dependency is MIT licensed.
