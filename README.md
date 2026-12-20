# EDX-Studio

[![CI](https://github.com/Edx-X11/EDX-Studio/actions/workflows/ci.yml/badge.svg)](https://github.com/Edx-X11/EDX-Studio/actions/workflows/ci.yml)
[![Release](https://github.com/Edx-X11/EDX-Studio/actions/workflows/release.yml/badge.svg)](https://github.com/Edx-X11/EDX-Studio/releases)
[![Licence: MIT](https://img.shields.io/badge/licence-MIT-F472B6.svg)](LICENSE)

**EDX-Studio** is a desktop workstation for the RBI ecosystem: write **RBIScript**, build and play
**voxel worlds**, edit **NBT / `.rbinbt` / schematics**, and share whole projects as one
**`.rbicrate`** file. It is clean-room MIT-licensed Java 21, themed in **E_DX Rose**, and runs on
Windows, macOS, Linux and FreeBSD.

Starting it costs nothing on the GPU: the default *Code* profile never creates an OpenGL or
Vulkan context (0 MB VRAM). 3D starts only when you open a 3D profile, and if the computer
cannot provide OpenGL 3.3 (a VM, a remote desktop, an old GPU) the scene switches to a CPU
preview by itself.

## Download

The installers bundle their own Java runtime, so you don't need to install Java.
Get them from the [latest release](https://github.com/Edx-X11/EDX-Studio/releases/latest)
(every push to `main` also publishes a `-ci.N` prerelease to test).

| Platform | File | Notes |
| --- | --- | --- |
| **Windows** 10/11 (x64) | `EDX-Studio-<version>-windows-x64.exe` | One-click installer, no admin needed, Start Menu shortcut, opens `.rbicrate` / `.rbis` / `.rbinbt` / `.schem` files |
| | `EDX-Studio-<version>-windows-x64.msi` | Same, as an MSI |
| | `EDX-Studio-<version>-windows-x64-portable.zip` | Unzip anywhere and run `EDX-Studio.exe` |
| **macOS** Apple silicon (M1 and later) | `EDX-Studio-<version>-mac-apple-silicon.dmg` | Drag EDX-Studio to Applications |
| **macOS** Intel | `EDX-Studio-<version>-mac-intel.dmg` | Drag EDX-Studio to Applications |
| **Linux** Debian/Ubuntu (x64) | `edx-studio_<version>_amd64.deb` | `sudo apt install ./edx-studio_<version>_amd64.deb` |
| **Linux** any distro (x64) | `EDX-Studio-<version>-linux-x64.tar.gz` | Unpack, then run `edx-studio/bin/edx-studio` |
| **Arch Linux** | `PKGBUILD` | `makepkg -si` in a folder containing it |
| **FreeBSD** | `build-bsd.sh` | `pkg install openjdk21 git`, then `sh build-bsd.sh --install <version>` |
| **Anything with Java 21** | `EDX-Studio-<version>-all.jar` | `java -jar EDX-Studio-<version>-all.jar` |

`SHA256SUMS.txt` lists a checksum for every file (`sha256sum -c SHA256SUMS.txt --ignore-missing`).

> The Windows and macOS builds are not code-signed yet. Windows SmartScreen may show
> **More info → Run anyway**; on macOS right-click the app and choose **Open** the first time
> (or **System Settings → Privacy & Security → Open Anyway**).

## 30-second quickstart

1. Install and open EDX-Studio. The **Welcome Hub** appears on first launch.
2. Pick a starting point:
   - **Code & Scripting**: RBIScript editor with tabs, live diagnostics and the offline AI assistant.
   - **3D Voxel World**: opens on the world. Press **F5** (or **▶ Play**) and you are standing in it:
     click to look around with the mouse, **WASD** to walk, left click breaks a block, right click
     places one. The controls are shown on screen.
   - **First Game Template**: copies a playable starter project into a folder of your own.
   - **Open Project / .rbicrate**: open a folder or unpack a crate someone sent you.
3. Press **Ctrl+Shift+P** (**⌘⇧P** on macOS) and type what you want to do. Every action is in the
   Command Palette.
4. Press **F1** any time for the Quick Tour and the shortcut cheat sheet.
5. Share your work with **File → Pack .rbicrate**.

## What's inside

- **Code & AI**: multi-tab piece-table editor with RBIScript highlighting, bracket checks and
  diagnostics; an offline AI diff assistant (`@file`, `@crate`, `@scene`, `@nbt` context tags,
  "Apply to Buffer"); one-click launch of installed terminal agents (Claude Code, Codex CLI,
  Gemini CLI, OpenCode) in a real terminal window.
- **NBT tools**: clean-room binary `.nbt` codec, the lossless `.rbinbt` text format
  (`rbinbt "namespace:id" { "name": type = value; }`) with line-and-column error messages, a tree
  editor, and Sponge v2/v3 `.schem` and classic `.schematic` import/export.
- **World & Hammer**: OpenGL 3.3 core viewport with orbit/fly camera, gizmos, grid snap,
  RBI Atmos 24-hour sky and HDRI loader, CPU Bakery GI bakes (Draft/High/Ultra), the
  Marshintine voxel sandbox (`16×128×16` chunks, greedy meshing, four seasons, region saves in
  `.rbicrate`), and a 2-player split-screen playtest. Vulkan 1.3 devices are listed for
  information only.
- **Modeler & 2D Studio**, **Quest & Logic** graph, and a **Kernel & OS** workbench that boots RBI
  OS images in QEMU with the COM1 serial console.
- **Export**: standalone, VPM and Steam bundles, Minecraft data packs, and `.rbicrate` packing.

### Friendly by design

- **Welcome Hub** with plain-English templates, recent projects and the **Environment Doctor**
  (checks Java, the `rbis` CLI, 3D rendering, folders and memory, with one-click fixes).
- **Command Palette** (`Ctrl/Cmd+Shift+P`) with fuzzy search and shortcut badges.
- **Quick Tour** (`F1`) with a keyboard cheat sheet; tooltips with shortcut hints on toolbars,
  workspace tabs and gizmo controls.
- Problems appear as an **E_DX Rose banner**: what happened, why, and a fix button such as
  *Switch to CPU Preview*, *Install / Locate RBIScript* or *Choose another folder*. Technical
  details stay behind *Copy details*; unexpected errors are written to a crash log.
- Remembers window size, panel layout, theme (E_DX Rose or Rose Dawn) and recent projects.
- Crisp on high-DPI screens: Windows 125–200 %, macOS Retina, and Linux/BSD via `GDK_SCALE`
  (or set `EDX_STUDIO_SCALE=1.5`).

## Keyboard shortcuts

On macOS use **⌘** where this table says **Ctrl**.

| Keys | Action |
| --- | --- |
| `Ctrl+Shift+P` | Command Palette |
| `Ctrl+1` … `Ctrl+5` | Code & AI · World & Hammer · Modeler · Quest & Logic · Kernel & OS |
| `F1` | Quick Tour and cheat sheet |
| `Ctrl+N` / `Ctrl+O` / `Ctrl+S` / `Ctrl+Shift+S` / `Ctrl+W` | New, open, save, save as, close tab |
| `F5` / `Shift+F5` | Play-In-Editor / 2-player split-screen |
| `F6` | Hot-reload `.rbis` data and scenes from disk |
| `Q` | Viewport quick-action menu (World workspace) |
| `E` | Interact with the mobsi anvil while playing |
| Right-drag · Middle-drag · Wheel · WASD | Editing: orbit · pan · zoom · fly |
| Mouse · `WASD` · `Space` · `Shift` | Playing: look · walk · jump · run |
| Left click · Right click · `1`-`9` or wheel | Playing: break a block · place a block · choose the block |
| `Esc` · `H` | Playing: free the mouse · hide the on-screen help |

## Command line

```text
edx-studio [options] [FILE_OR_FOLDER]
  --profile=code_only|game_3d|modding|app_ui|kernel_os|all   (default code_only, 0 MB VRAM)
  --project=PATH        --hub          --cpu-preview
  --doctor              --version      --help
  --export=standalone|vpm|steam [--export-dir=PATH] [--namespace=rbi] [--steam-app-id=ID]
  --target=mc-datapack [--export-dir=PATH]      --game=marshintine [--world=PATH]
```

`edx-studio --doctor` prints the Environment Doctor report, which is handy for bug reports.

## Troubleshooting

| Symptom | Fix |
| --- | --- |
| The 3D view says *CPU preview* | OpenGL 3.3 isn't available (VM, remote desktop, old driver). Everything still works; update the GPU driver for hardware rendering. Start with `--cpu-preview` or `EDX_STUDIO_RENDERER=cpu` to skip OpenGL entirely. |
| *RBIScript CLI not found* | **Help → Install / Locate RBIScript**, or set `EDX_RBISCRIPT=/path/to/rbis`. |
| Linux Wayland: no window | EDX-Studio uses XWayland; make sure it is enabled (it is by default on GNOME and KDE). |
| Text too small or blurry on Linux/BSD | `EDX_STUDIO_SCALE=2 edx-studio` (any value from 1 to 4). |
| Need a portable install with its own settings | Set `EDX_STUDIO_HOME` to a folder (for example on a USB stick). |

Settings, recent projects and crash logs live in `%APPDATA%\EDX-Studio` (Windows),
`~/Library/Application Support/EDX-Studio` (macOS) or `~/.config/edx-studio` (Linux/BSD).
New projects go to `Documents/EDX-Studio Projects`. **Help → Open Settings Folder** opens it.

## Build from source

Needs a JDK 21. The Gradle wrapper downloads everything else.

```bash
./gradlew test            # unit tests (UI tests skip themselves when there is no display)
./gradlew run             # start the studio from the checkout
./gradlew :app:allJar     # app/build/dist/EDX-Studio-<version>-all.jar
./gradlew clean test assemble
```

Installers are built per platform with `jpackage` and a slim `jlink` runtime:
`packaging/windows/package-windows.ps1`, `packaging/macos/package-macos.sh`,
`packaging/linux/build-linux.sh` and `packaging/bsd/build-bsd.sh`. The
[release workflow](.github/workflows/release.yml) runs them on GitHub's Windows, macOS
(Apple silicon and Intel) and Linux runners for every push to `main` and every `v*` tag.

| Module | Purpose |
| --- | --- |
| `studio-core` | Profiles, themes, piece-table text model, platform detection, paths, Command Palette registry, Environment Doctor |
| `studio-crate` | `.rbicrate` packing and verification, NBT codec, `.rbinbt` text format |
| `studio-data` | Composable data registry and live reload |
| `studio-viewport` | OpenGL viewport with CPU fallback, voxel engine, lighting and GI bake |
| `studio-tools` | Textures, models, schematics, world saves, exporters |
| `studio-os-bridge` | External tools (QEMU, RB-Term, RBIScript) through process boundaries |
| `app` | The Swing desktop application |

## Licence

EDX-Studio is MIT licensed and follows [CLAUDE.md](CLAUDE.md): no GPL-3.0 or LGPL-3.0 code or
assets. Binary builds include LWJGL 3.3.6 (BSD-3-Clause), lwjgl3-awt (MIT) and, in the
installers, an OpenJDK 21 runtime (GPL-2.0 with the Classpath Exception); see
[THIRD-PARTY-NOTICES.md](THIRD-PARTY-NOTICES.md).
