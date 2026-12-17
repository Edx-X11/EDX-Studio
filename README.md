# EDX-Studio

EDX-Studio v0.1.0 is a Java 21 multi-module desktop-workstation foundation for
RBIScript, `.rbicrate`, and the RBI ecosystem. The first release provides a
project-profile selector, a basic desktop shell, and headless-safe core
services.

## Build

```bash
./gradlew test
./gradlew assemble
./gradlew run --args="--profile=code_only"
./gradlew run --args="--target=mc-datapack --namespace=rbi"
```

## Project profiles

The project hub supports `CODE_ONLY`, `APP_UI`, `KERNEL_OS`, `GAME_3D`,
`MODDING`, and `ALL_IN_ONE`. Code-only sessions do not initialize a 3D backend.
Use `--profile=code_only|app_ui|kernel_os|game_3d|modding|all` to preselect a
profile. With no profile argument, the desktop selector opens with `code_only`
selected. A `--code-only` alias is retained for compatibility.

## Phase 1 scope

The current implementation includes a piece-table text model, adaptive
workspace visibility, Rose/Rose Dawn theme tokens, SHA-256 verified crate
archives, an in-memory data registry, process-based external tool bridges, and
a deterministic CPU light-baking prototype. LWJGL 3.3.6 bindings and native
runtimes are configured for the viewport module, with MoltenVK available on
macOS through LWJGL's macOS native artifact. Hardware RTX is not claimed until
a real device query and ray-tracing pipeline exist.
The archive extractor rejects
unsafe paths and symbolic-link traversal.

The desktop shell currently uses Swing. A Vulkan/LWJGL renderer, RTX tracing,
MoltenVK support, GPU light baking, production editor workspaces, and the
requested OS-specific installer matrix are not yet implemented; the viewport
reports the missing Vulkan backend rather than simulating GPU availability.
Linux, Windows, and macOS test execution is configured in CI, but this checkout
has only been run locally on Linux.
