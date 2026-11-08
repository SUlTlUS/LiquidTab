# LiquidTab split-package handoff

Current layout: common/src/{main,debug,test} owns shared implementation;
adapters/<key>/src/{main,test} owns each isolated adaptation. app/build.gradle.kts
discovers adapter.properties automatically (identity/version/optional dependencies).
Use tools/new-adapter.py to create from the buildable adapters/generic template.
See ADAPTER_ARCHITECTURE.md. Compile all flavors after common changes; never
copy common code into adapters. Source moves preserve existing uncommitted work.

Miyoushe is a fourth isolated flavor (2.1.111 / 329),
io.github.liquidtab.miyoushe, scope com.mihoyo.hyperion. The supplied 2.117.0
APK confirms HomeBottomContainerLayout / ll_bottom_button, four native page
controls and the separate mHomePageIvPost. The user explicitly requires the
ordinary shared View glass, with no MeloX dependency/resources/host. Use the
standard HookEntry and GlassHostLayout with MiyousheNavigationState. Five
physical slots are Home/Dynamic/Publish/Message/Mine; centre action is never
selected. Forward native performClick and read HomeRadioButton.getMSelectedStatus(),
never generic View.isSelected. Icon slot, Lottie and badges remain native.
Restore owned bottom margin/scroll padding and source chrome on disposal.
No shared renderer or MeloX source changes.
See MIYOUSHE_ADAPTATION.md and tools/verify-miyoushe-apk.py for source evidence
and device acceptance. Do not describe static/build checks as runtime success.

2.1.100 / 318 retains both adaptations in separate product flavors:
- bilibili: io.github.liquidtab.bilibili, scope tv.danmaku.bili.
- netease: io.github.liquidtab.netease, scope com.netease.cloudmusic.

App-specific sources, AppAdaptation registries, scopes and resources live in
adapters/bilibili/src/main and adapters/netease/src/main. Common lifecycle, configuration and rendering
stay in common/src/main. MeloX is a neteaseImplementation/mxplayerImplementation
dependency; bilibili does not depend on it.
Netease unit tests live in adapters/netease/src/test. Cainiao standalone is independent.

Build both Debug or Release variants explicitly. Run
:app:testNeteaseDebugUnitTest and tools/verify-adapter-workspaces.ps1.
ConfigContract uses APPLICATION_ID for providers, broadcasts and permissions.
Do not restore retired app adapters or merge the flavor registries.
Preserve unrelated local work. Builds and installation do not prove device UI acceptance.

MX Player is a third independent flavor under adapters/mxplayer/src/main (2.1.101 / 319,
io.github.liquidtab.mxplayer, scope com.mxtech.videoplayer.ad). Existing flavor
versions are unchanged. It uses the shared bottom glass with native artwork;
only online_bottom_layout and source-confirmed tab IDs are accepted. Preserve
native GONE tabs and map clicks/selection through the visible physical order.
Its native row retains layout space; MX top bars are outside this adaptation.
See MXPLAYER_ADAPTATION.md for artifact identity, static evidence and pending
runtime acceptance. Verify all three workspace registries/scopes; package checks
can select --flavor mxplayer. No connected device was available for this task.

MX 2.1.102 / 320 responds to the user's gray-bar/low-contrast screenshot:
use this artifact's native SkinManager (yri.b().j()) instead of label luminance,
temporarily tint only local monochrome unselected artwork for capture, and
sample visible page content separately from the native row's root. The version
gate applies only to the obfuscated theme bridge; unknown versions use app
Configuration. User explicitly owns testing: compile/package only from this
point, no device UI control, installs or app restarts. Visual/gesture acceptance
and the reported horizontal line remain pending user feedback.

MX 2.1.103 / 321 removes the original bottom-row reservation after feedback
that the solid footer remains. MxPlayerBottomContent cancels the measured row
height with a negative topMargin only in MX's vertical toolbar_activity_layout.
Native row size, parent, bottom coordinates and callbacks remain intact; weighted
page content gains the former footer area. Restore owned margins/divider alpha
on disable, source replacement, row hide or disposal. Shared glass fill is
unchanged. User still owns device testing; no device operations for this revision.

MX 2.1.104 / 322 switches to its own MxPlayerMeloXHost. The shared View glass
host is no longer installed for MX. Native toolbar_activity_layout and MeloX
are sibling subtrees, so sampling never includes the glass. Native tab order,
labels, icons and clicks are retained. The component's separate action capsule
uses a blue PlayArrow and calls the current native e7() View.performClick();
Search is only the component's action-slot key, never a selected MX page.
User requires hasMedia=false and minimized=false: no mini-player integration,
playback observers or scroll-collapse hooks. Native floating play pixels/touch
are suppressed while the action is available and restored on disable/dispose.
Keep the original footer-reservation cleanup. No MeloX component source changes
are needed; source-provenance hashes remain unchanged. User tests on device.

MX 2.1.105 / 323 addresses the report that 2.1.104 reverted to the native bar.
No current device log was collected, so package visibility is a suspected path,
not a proven cause. MX now has its own xposed_init/MxPlayerEntry capturing the
startup module APK path. MxPlayerModuleContext tries package resources, then
isolated APK assets using the startup path or a module-classloader resource URL.
Only compile-time Xposed API declarations were added; never bundle those stubs.
Allow intermediate native parent containers, report skipped gates and complete
failure stacks, back off failed construction and roll back partial attachment.
Keep native controls until MeloX reports a nonzero composition layout. Five
module-path regression cases cover startup and URL fallbacks. Device testing
still belongs to the user, with no installs, app restarts or UI operations here.

MX 2.1.106 / 324 opts into animateSearchVisibility for the Play action capsule.
MeloX uses one 260ms reveal value for alpha/scale/offset and adjacent width
budgets, retains the capsule until exit completes and gates hidden touch.
The option defaults false for Netease/other callers; mini-player and collapse
remain off for MX. Both modified component files keep their original baseline
hashes and updated merged hashes/reasons in docs/melox-import.json.

Top bars share NativeViewportGlass with the Sketch material bridge; see
TOP_GLASS_SKETCH.md for shader provenance, native touch observation and GPU
acceptance fixture. Do not sample a parent containing the glass. Standalone
debug preview uses a separately recorded page, never the header's own tree.
TopGlassConfig carries 15 top-only parameters through prefs and IPC. Both themes
expose them in Settings. Native content drawing must use the same motion as its
glass; Compose binds only the specific draw scope, Netease binds capsule members.
ViewportGlassClipLease temporarily releases ancestor clipping and reference-counts
overlapping animations; always restore on settle, disable, detach and release.
Bilibili RowState enables clipContentToSurface: preserve the row's own child
clipping while releasing ancestors, clip native content to the moving capsule,
and include native scrollX/Y in its drawing coordinates. This fixes the code
paths behind the reported category-strip rectangle/overflow regression.
Skin drawing maps the original viewport first, then applies the glass affine
motion so a full-opacity native skin cannot remain a fixed rectangle inside it.
For 2.1.95 the user owns device/interaction testing; compile/package only.
2.1.96 playback headers reserve content insets before enabling the overlay.
Global layout invalidates discovery immediately; existing vertical feeds have
their inset reconciled every frame. Horizontal pager containers are excluded.
Use live pager LayoutParams, cover both tabs and danmaku height, and retain the
native below-tabs layout when no visible supported content owner is available.
Pre-draw waits for owned geometry updates; repeated native rewrites fall back
to the native layout instead of indefinitely delaying frames. The user still
owns device/interaction testing; only compile and package this revision.
2.1.97 playback tabs/danmaku use native projected outline shadows to avoid
rectangular clipping inside their tight View display lists. Base/input use
BilibiliPlaybackShadow (24dp material radius maps to 4dp native elevation);
selected indicator omits external shadow. NativeViewportGlass exposes its
moving outline only for this opt-in mode; restore all native shadow properties.
2.1.98 adds BilibiliPlaybackBackToTop for the exact 9.16.1
theseus_intro_scroll_button layout. Replace the plate image with a size-only
transparent Drawable plus glass background; never replace native click/state
listeners. Icon/text are separate content owners. Preserve Top/Down semantics,
measurement, visibility and margins; source independent body content and restore
all image/background/shadow state. Static identities come from retained DEX and
resource caches; the original APK path is gone. User owns runtime acceptance.
2.1.99 latches playback overlay after first activation. Do not restore insets
because cached pages detach or either page becomes less than 80% visible during
a swipe. Cached Views are weakly held. Selection changes trigger discovery;
Compose must check BilibiliComposeInsets.isApplied and rebind cleared insets.
Remeasure the visible cached Compose owner once after changing the selected page.
Only actual repeated native rewrites count toward fallback, not new-page layout.
Device/interaction tests remain with the user; compile/package only.
2.1.100 keeps back-to-top icon/text sibling branches above the elevated glass
plate using translationZ. The native shadow elevation had raised the plate
over its foreground. Track native Z changes and restore owned Z values on exit;
do not replace the native arrow/label or click listeners. User owns runtime QA.
