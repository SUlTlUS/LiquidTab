# LiquidTab split-package handoff

2.1.92 / 310 retains both adaptations in separate product flavors:
- bilibili: io.github.liquidtab.bilibili, scope tv.danmaku.bili.
- netease: io.github.liquidtab.netease, scope com.netease.cloudmusic.

App-specific sources, AppAdaptation registries, scopes and resources live in
app/src/bilibili and app/src/netease. Common lifecycle, configuration and rendering
stay in app/src/main. MeloX is a neteaseImplementation dependency only.
Netease unit tests live in app/src/testNetease. Cainiao standalone is independent.

Build both Debug or Release variants explicitly. Run
:app:testNeteaseDebugUnitTest and tools/verify-adapter-workspaces.ps1.
ConfigContract uses APPLICATION_ID for providers, broadcasts and permissions.
Do not restore retired app adapters or merge the flavor registries.
Preserve unrelated local work. Builds and installation do not prove device UI acceptance.
