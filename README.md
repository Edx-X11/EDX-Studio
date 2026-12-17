# EDX-Studio

EDX-Studio v0.1.0 is a native Java 21 multi-module workstation scaffold for
RBIScript, `.rbicrate`, and the RBI ecosystem.

## Build

```bash
./gradlew test
./gradlew assemble
```

## Project profiles

The project hub supports `CODE_ONLY`, `APP_UI`, `KERNEL_OS`, `GAME_3D`,
`MODDING`, and `ALL_IN_ONE`. Code-only sessions do not initialize a 3D backend.
