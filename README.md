# Random Background Image

**English** | **[简体中文](README.zh-CN.md)**

A lightweight JetBrains IDE plugin that sets custom background images for your editor
and rotates them automatically — with a strong focus on **minimal memory footprint**.

[![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/36818?label=JetBrains%20Marketplace)](https://plugins.jetbrains.com/plugin/36818-random-background-image)
[![Downloads](https://img.shields.io/jetbrains/plugin/d/36818)](https://plugins.jetbrains.com/plugin/36818-random-background-image)
![Platform](https://img.shields.io/badge/platform-IntelliJ%202025.2%2B-blue)
![Java](https://img.shields.io/badge/bytecode-Java%2021-orange)
![License](https://img.shields.io/badge/license-MIT-green)

## Features

- **Image path**: point to a single image file or a folder (subfolders optional)
- **Rotation order**: shuffled (no repeats within a cycle) or sequential by filename
- **Rotation interval**: precise to the second (1–86400s)
- **Opacity**: 0–100% adjustable
- **Scope**: editor area only, entire IDE window, or both
- **"Next Background Image" action**: editor context menu, editor tab context menu, and View menu
- **Formats**: PNG, JPG, GIF, BMP, **WebP**
- Resumes rotation automatically after IDE restart
- **Auto-pause when idle**: rotation pauses after 10 minutes without keyboard/mouse input (covers lock screen and sleep), and resumes on the next tick after you return — no pointless GPU/memory churn while the IDE is unattended overnight
- Skips corrupt or deleted files without interrupting rotation

## Installation

**From JetBrains Marketplace (recommended)**

1. `Settings` → `Plugins` → `Marketplace` tab
2. Search for **Random Background Image** → `Install`
   (or install from the [marketplace page](https://plugins.jetbrains.com/plugin/36818-random-background-image))
3. Restart the IDE

The marketplace version receives automatic update notifications in the IDE.

**Manual installation**

1. Download `random-background-image-1.0.1.zip` from
   [Releases](../../releases) (or build it yourself, see below)
2. `Settings` → `Plugins` → ⚙ → `Install Plugin from Disk…` → select the zip
3. Restart the IDE

After installation, configure under `Settings` → `Appearance & Behavior` → `Random Background Image`.

## Usage

Open `Settings` → `Appearance & Behavior` → `Random Background Image`:

| Option | Description |
|---|---|
| Enable background rotation | Master switch |
| Image path | A single image file, or a folder of images |
| Include subfolders | Scan recursively |
| Random order | Shuffled playback (each image appears exactly once per cycle); uncheck for filename order |
| Rotation interval (seconds) | How often the image changes |
| Opacity (%) | 0 = invisible, 100 = fully opaque. Recommended: 10–30 |
| Apply to | Editor area only / Entire IDE window / Editor and IDE window |

Right-click in the editor (or on an editor tab) → **Next Background Image** to skip ahead immediately.

## Why it's memory-efficient

Similar plugins decode full-resolution photos at rotation time — a 24 MP photo costs
~96 MB of heap per decode, causing GC churn on every rotation. This plugin avoids that entirely:

1. **Pre-scaling**: each source image is downscaled once to your screen resolution
   (using ImageIO subsampling, so even the first decode never allocates the full bitmap)
   and written to a disk cache. The cache survives IDE restarts and is invalidated
   automatically when the source file changes.
2. **Prefetching**: the next image in the queue is decoded in the background ahead of time,
   so a rotation tick costs ~0 ms of image work.
3. **Platform rendering pipeline**: the plugin never paints anything itself. It only writes
   the path of the small pre-scaled file into the platform's native background-image property —
   the same battle-tested, GPU-accelerated pipeline used by the built-in *Background Image* action
   handles scaling, HiDPI and multi-window rendering.

Net effect: rotating a 6000×4000 photo costs **0–1 ms** and heap usage stays flat across rotations.

## Compatibility

- IntelliJ Platform **2025.2 (build 252) and newer** — GoLand, IntelliJ IDEA, CLion,
  PyCharm, WebStorm and other IntelliJ-based IDEs
- Plugin bytecode targets Java 21, compatible with the JetBrains Runtime of all supported IDEs

## Building from source

Requirements: JDK 21+ (JDK 25 also works as the Gradle launcher).

```bash
./gradle test          # run unit tests
./gradle buildPlugin   # produce build/distributions/random-background-image-*.zip
./gradle runIde        # launch a sandboxed IDE with the plugin installed
```

By default the build downloads IntelliJ Community 2025.2 as the compilation target
(cached in Gradle home). To compile against a locally installed IDE instead, edit
`build.gradle.kts` and use the `local(...)` variant shown in the comments.

## How it works

```
scan folder → shuffle play order → [background thread]
    decode (subsampled) → scale to screen size → disk cache (PNG/JPG)
    → write platform spec "path,opacity,SCALE,CENTER" to PropertiesComponent
    → IdeBackgroundUtil.repaintAllWindows()
```

The single-threaded scheduler owns all mutable state (actor model), so there is exactly
one timer at any moment — settings changes cancel and rebuild it, which avoids the
timer-leak bugs common in similar plugins. Corrupt files are skipped after a few attempts
without breaking the rotation cycle.

## License

[MIT](LICENSE)
