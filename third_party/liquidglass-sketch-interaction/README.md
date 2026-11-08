# Unchanged LiquidGlass Sketch interaction sources

The three Kotlin files under `src/main/kotlin` are byte-for-byte copies from
`C:/IDE/Android/liquidglass_sketch/liquidglass/src/main/java`:

- `InteractiveHighlight.kt`: the original gesture state and both Compose springs.
- `DragGestureInspector.kt`: the original pointer gesture handling.
- `LiquidGlassStyles.kt`: the original button's default 4dp expansion and 0.05 drag derivative.

The body of `LiquidButtonCore`'s `layerBlock` is copied without changes into
the app's `OriginalSketchButtonMotion.kt`. Only its surrounding imports and
function signature provide a native bridge. `OriginalSketchInteraction.kt`
hosts the original gesture modifier in an empty ComposeView and forwards its
original graphics-layer transform to native rendering. It renders no replacement
icons. Netease does not apply the previous 4dp cap, ink-margin restriction,
custom 650ms animator or custom expansion/drag settings to this source path.

`provenance.json` records the exact files and source hashes.
Run `python tools/import-sketch-interaction.py --check` from the repository root
to verify that neither the original sources nor the copied body was modified.

The local original project is read-only. The original library's rendering work
derives from AndroidLiquidGlass by Kyant (Apache-2.0); see the repository's
NOTICE.md and the bundled license.
