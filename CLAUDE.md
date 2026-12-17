# EDX-Studio

EDX-Studio is a clean-room MIT Java 21 desktop studio for the RBI ecosystem.
It must not copy GPL/LGPL source into this repository.

## Architecture

- `studio-core`: project profiles, themes, piece-table text model, and shared desktop contracts.
- `studio-crate`: `.rbicrate` packing, verification, and manifest handling.
- `studio-data`: composable data registry and live reload support.
- `studio-viewport`: Vulkan capability detection and viewport contracts.
- `studio-tools`: texture, paint, and bake-oriented utilities.
- `studio-os-bridge`: external QEMU and archive bridge processes.
- `app`: native desktop entry point.

## Engineering rules

- Java 21 language level; deterministic and testable code.
- No external GPL/LGPL source code or assets.
- Integrate RBI tools only through public APIs or process boundaries.
- Phase 1 is headless-safe: graphical modules must fall back cleanly in CI.
