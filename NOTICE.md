# Third-party software notices

LiquidTab's own source code is distributed under GNU GPL v3; see `LICENSE`.
The following direct dependencies are distributed under Apache License 2.0:

| Component | Use | License |
|---|---|---|
| AndroidX Activity Compose and Jetpack Compose (Animation, Foundation, Material, Material 3, UI, Tooling Preview) | Module UI and animation | Apache-2.0 |
| AndroidX Navigation 3 Runtime/UI and Navigation Event Compose | Module secondary-page navigation | Apache-2.0 |
| AndroidX Graphics Shapes | Smoothed corner geometry | Apache-2.0 |
| Miuix Compose UI, Icons, Preference, Blur, Squircle and Navigation 3 | MIUIX-style module UI and shared effects | Apache-2.0 |
| LSPosed AndroidHiddenApiBypass 6.1 | Access to Android hidden APIs where required | Apache-2.0 |

The Apache License 2.0 text is included at `licenses/Apache-2.0.txt`.

The Xposed declarations in `xposed-stubs/` are minimal compile-time API
signatures and are excluded from the APK. The module relies on the runtime
provided by the user's LSPosed installation; LSPosed itself is not bundled.

The Netease and MX Player variants include the local `melox-tabbar` component,
extracted from lladlam/MeloX-Android at commit
`723aa764462386440b76aed5df362dadf63a096f` under GPL-3.0. Its AndroidLiquidGlass
helper notices, source provenance and license files remain in the component and
APK `META-INF/melox-tabbar/`. The MX action visibility animation is an optional
local component change, tracked with original and merged hashes in
`docs/melox-import.json`; existing integrations retain their default behavior.

Dependency versions are declared in `app/build.gradle.kts`. Their upstream
license texts and notices remain authoritative. No complete dependency source
tree or binary archive is redistributed in this repository. Adapted shader
source is identified below.

## Rendering attribution: Kyant0 / AndroidLiquidGlass

Special thanks to Kyant (kyant0), author of AndroidLiquidGlass (Backdrop):
https://github.com/Kyant0/AndroidLiquidGlass

LiquidTab's liquid-glass refraction implementation draws on and adapts this
project's open-source rendering work. These upstream contributions are not
claimed as original LiquidTab work. AndroidLiquidGlass is licensed under the
Apache License 2.0; the license text is included at `licenses/Apache-2.0.txt`.
Attribution does not mean that the complete upstream library is bundled, or
that all blur, highlighting, native View integration and app adaptation code
originates from this one project. Preserve upstream copyright and license
headers wherever upstream source is adapted.

## BetterHeybox feature adaptation

The heybox flavor includes modified non-glass feature sources from
[Mrmiaomrzh/BetterHeybox](https://github.com/Mrmiaomrzh/BetterHeybox),
commit `434483f136886d5720d0df03863d97749e5cf1aa`, Copyright (C) 2026 Mrmiaomrzh,
under GPL-3.0-or-later. Preserve the complete upstream license and additional
notices in `third_party/BetterHeybox/LICENSE`. The source changes and provenance
are described in `third_party/BetterHeybox/README.md` and `docs/adapters/HEYBOX_ADAPTATION.md`.
The upstream glass renderers and modern libxposed API are not bundled; this
flavor uses LiquidTab's existing ordinary glass renderer and legacy LSPosed entry.

## Native top-bar bridge from LiquidGlass Sketch

`common/src/main/java/io/github/offlineglass/rendering/SketchGlassShaders.kt`
contains the shader source from the local `liquidglass_sketch` project's
`liquidglass/.../backdrop/Shaders.kt`, originally Copyright 2025 Kyant under
Apache License 2.0. The original copyright and license header is preserved.
Only the package and editor-only language annotations were changed.

`ViewportGlassMaterial.kt` and the native interaction in `NativeViewportGlass.kt`
adapt Sketch's Backdrop lens, Highlight, Shadow and InteractiveHighlight
behavior to existing native View headers. Source paths, parameter differences
and SHA-256 provenance are documented in `docs/architecture/TOP_GLASS_SKETCH.md`.

## LiquidGlass UI 2.0 runtime

The current tab bars consume `dev.liquidglass:liquidglass-ui:2.1.0` from the
local LiquidGlass Sketch distribution, including its transitive navigation and
core artifacts. The upstream source is at `../liquidglass_sketch`; its license
and attribution files remain in that project and the published artifacts.
The older local `melox-tabbar` and Sketch interaction snapshots remain as
historical source and are not packaged alongside the new library.

The native View connection renderer and analytic highlighter binding are
maintained in LiquidTab's `common/` source. `native_fusion_lens.agsl` and
`native_fusion_feather.agsl` adapt the corresponding LiquidGlass Sketch
shader sources, including the AndroidLiquidGlass/FlClash optical formulas.
`NativeControlGeometry.kt` adapts Flutter's RSuperellipse octant fit,
Copyright The Flutter Authors, under BSD-3-Clause. Its license is retained in
`common/src/main/resources/META-INF/liquidtab/Flutter-LICENSE`. Provenance,
local changes and upstream rollback checks are recorded in
`docs/records/NATIVE_RENDERING_LOCAL_20261104.md`.
