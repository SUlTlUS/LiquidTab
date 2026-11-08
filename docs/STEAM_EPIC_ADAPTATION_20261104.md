# Steam / Epic Games navigation contracts

Evidence date: 2026-11-04. These are static APK observations and implementation
contracts, not device acceptance. The input APKs were not installed or executed.

| Input | Package / version | SHA-256 |
| --- | --- | --- |
| `Steam.apk` | `com.valvesoftware.android.steam.community`, 3.10.11 / 10928360 | `374940b2645869dd26d977c5f142e7dabc08f4abc8445d51b54d9f306ea32f19` |
| `Epic Games.apk` | `com.epicgames.portal`, 1.7.0 / 50103 | `2dfc8ef28af20519dd9f88e8c243da8e48b74fc6bc46b345baa7809233f96266` |

Inputs are the user-selected files in `C:/Users/29373/Documents/OPPO 互联`.
REA `inspect_android_package` could not run because `REA_JADX_MCP_JAR` is not
configured. No REA evidence ID was produced. Existing Android SDK 37.0.0 `aapt2`
and existing JADX 1.5.5 were used instead. Decompiled references below are in
`.tmp/games-analysis/`; generated sources are analysis output, not original source.

## Steam

- `steam/com.valvesoftware.android.steam.community.MainActivity.java`:
  `MainActivity` extends `ReactActivity`, component name `main`, with Fabric
  enabled through `DefaultReactActivityDelegate`.
- The shipped `assets/index.android.bundle` is Hermes bytecode version 96,
  SHA-256 `f877cc35eff2a2a833c6330e8650b296369e2ccb4e07984ca6559b2daa4090a4`.
  It contains `createBottomTabNavigator`, `BottomTabBarItem`, `tabBarTestID`
  and `tabBarAccessibilityLabel` string-table content. Those strings alone
  do not establish the active runtime tab count or selected item.
- `steam/com.facebook.react.uimanager.ReactAccessibilityDelegate.java`:
  `AccessibilityRole.fromViewTag` reads `role` then `accessibility_role`;
  role `TAB` is supported. `onInitializeAccessibilityNodeInfo` consumes
  `accessibility_state`, and `setState` copies the `selected` Boolean to the
  Android accessibility node. Both legacy `ReactRootView` and Fabric
  `ReactSurfaceView` exist in the supplied DEX inventory.

`SteamAdapter` consequently accepts only a bottom horizontal RN row with
3–6 live `TAB` role views and exactly one selected accessibility node. It
keeps native left-to-right order and uses the existing common native artwork
projection. Each native slot must map to exactly one direct child in the same
order, avoiding decoration siblings being treated as tabs. Icon-only drawing
recognizes the shipped `SvgView`, `ReactImageView` and `ExpoImageView` classes
instead of assuming every native image is an Android `ImageView`.
Clicks are sent as a touch sequence to the actual RN root, so the
JavaScript touch dispatcher receives them; a child `performClick` alone does
not establish React navigation. The selected index is read back from native
accessibility state rather than inferred from the last requested target.

If the running app has no such native roles or changes renderer contracts,
discovery returns no candidate and leaves native navigation in place. Live
navigation detection, JS touch routing, native artwork and return-navigation
selection still need device verification.

## Epic Games

- `epic-decompiled/sources/com/epicgames/portal/ui/MainActivity.java` owns
  Compose content. The current obfuscated AndroidComposeView is `q2.v`,
  with public `getSemanticsOwner`; its native provider projects semantics.
- `epic-decompiled/sources/ef/n0.java` constructs native `BottomNavItem`
  values in this order: Store, optional Social, optional Communities,
  optional Authenticator, Settings. Visibility follows account capabilities.
  Hardcoding five slots would misroute taps for smaller native lists.
- Resource string names are `navbar_store`, `navbar_social`,
  `navbar_communities`, `navbar_auth`, `navbar_settings`; current IDs are
  `0x7f100100`, `0x7f1000ff`, `0x7f1000fd`, `0x7f1000fc`, `0x7f1000fe`.
  The adapter resolves names at runtime and does not hardcode these IDs.
- `ef/m.java` renders `NavigationBarWithMinHeight` and calls the Compose
  Material navigation item with each item's native selected Boolean and
  native callback. `ef/j.java` and `ef/q.java` render native icon pairs such
  as `ic_store_filled` / `ic_store_outlined` and the localized labels.

`EpicgamesAdapter` configures the common virtual-navigation bridge for the
exact main Activity, the five localized resource labels, mandatory Store and
Settings, and 2–5 native slots. It uses current semantic selected/click actions
and does not hook obfuscated class names or filter by host version.

The bridge must fail closed when provider bounds, click actions, selected
state or required labels are unavailable. Native provider publication while
system accessibility is disabled, icon projection, chrome suppression,
account-dependent tab visibility and navigation require device verification.
No successful build or static contract check establishes those observations.
