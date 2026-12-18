# EDX-Studio

EDX-Studio v0.2.0 is a Java 21 desktop studio for RBIScript and RBI projects. It extends the Phase 1 project hub with an RBIScript editor, a layered texture canvas, and a real Vulkan 1.3 device capability probe.

## Build and run

```bash
./gradlew test
./gradlew assemble
./gradlew run --args="--profile=code_only"
./gradlew run --args="--profile=game_3d"
./gradlew run --args="--target=mc-datapack --namespace=rbi"
```

No-argument startup selects the code-only project hub. Code-only, app UI, and kernel OS profiles do not create a Vulkan instance or initialize a 3D context. The Vulkan device probe runs only after opening a profile that enables the viewport (`game_3d`, `modding`, or `all`). It reports Vulkan 1.3 physical devices and enables hardware ray-tracing status only when the ray-tracing pipeline and acceleration-structure extensions and features are present. Missing loaders, ICDs, and devices produce a clear unavailable status.

## Phase 2 features

- **RBIScript editor:** live syntax tokenization and Rose/Rose Dawn styling, with caret position and bracket diagnostics.
- **Texture workspace:** transparent RGBA layers, Normal/Multiply/Screen/Overlay/Additive blends, wrap-around tiling (`W`), mirror axes, Sobel normal-map preview, and PNG export.
- **Vulkan viewport probe:** Vulkan 1.3 device names and API versions; real ray-tracing capability detection; portability enumeration for MoltenVK where advertised. This is a capability probe, not a renderer or GPU light baker.
- **Native packaging:** Linux `.deb` and portable `.tar.gz`, Windows `.exe`/`.msi`/`.zip`, macOS `.dmg`, plus Arch PKGBUILD and BSD build script. Tag releases with `v*` to run `.github/workflows/release.yml` and publish SHA-256 checksums.

## Profiles

Profiles are `code_only`, `app_ui`, `kernel_os`, `game_3d`, `modding`, and `all`. Use `--profile=<id>` to preselect one. `--code-only` remains an alias for `code_only`.

## Architecture and license

The project is split into `studio-core`, `studio-crate`, `studio-data`, `studio-viewport`, `studio-tools`, `studio-os-bridge`, and `app`. It is MIT licensed and follows the clean-room rule in [CLAUDE.md](CLAUDE.md): no GPL-3.0 or LGPL-3.0 source or assets are incorporated.
