# Bambu Handy navigation adaptation

Static evidence: user-supplied `Bambu Handy.apk`, package
`com.bambulab.creator`, version 4.3.0 / 40300, SHA-256
`6fee142ba9c15196d9f359236e35a9fbaca61405ecae9b269fb260745a6df5ee`.
Analysis used the existing JADX 1.5.5 after REA reported its Android JADX MCP
provider unconfigured. No installation or runtime acceptance is implied.

`com.bambulab.bambulab.MainActivity` owns Compose navigation around React
Native content. The current bottom bar is rendered by the raw DEX class
`a41`; `defpackage` in JADX output is synthetic and must not enter hook names.

Evidence retained in `.tmp/new-bambu/`:

- `iy0.java`: enum MODELS / DEVICES / MALL / MINE carries resource strings
  `models` / `device` / `store` / `mine`, native selected/unselected icon IDs,
  and the corresponding `MainAppRoute`.
- `b21.java:69`: MALL is filtered by a native capability flag. Lines 161–211
  compute `tab == currentTab` and pass that Boolean to the item renderer.
- `a41.java:1471`: exact item renderer
  `static void j(iy0, boolean, nod, o07, int)`. Parameter 0 is the native tab
  enum; parameter 1 is selected. The function uses the Boolean for icon,
  tint and font weight. It builds a `bottom_tab_<lowercase enum name>` test
  tag and a clickable modifier, without passing selected state to semantics.
- `dhj.java:1330`: the modifier helper `k` builds a clickable modifier; its
  Boolean is enabled, not selected. No reliable selected accessibility
  property can be inferred from those visual-only changes.

Raw `classes.dex` cross-check: `Liy0;` extends `Ljava/lang/Enum;` with access
flags `0x4011`; `La41;.j` has descriptor `(Liy0;ZLnod;Lo07;I)V` and flags
`0x19`. This confirms the runtime enum and static signature despite JADX's
enum-restoration warning.

The adapter uses the common virtual-navigation bridge for native accessibility
labels, bounds and click actions. It requires Models, Devices and Mine, accepts
3–4 visible native slots, and keeps the current native order. A capability
checked hook on the exact renderer signature observes only successfully
rendered calls whose selected argument is true. The observed enum maps to a
resource name, resolved through the live owner resources to preserve locale.
No first-tab or last-tap guess supplies selected state.

The hook checks static/void signature, exact parameter classes and enum names;
there is no application version gate. If the current classes, signature or
enum contract are absent, selected fallback remains unavailable. The common
bridge retains native navigation when the complete row contract cannot be
established.

Build verification is recorded in the batch delivery report. Actual provider
publication, software capture, chrome clipping, theme transitions, optional
Store visibility, taps and navigation selection require device acceptance.
