# Third-party and supplied visual assets

Current builds consume LiquidGlass UI 2.0 from `../liquidglass_sketch/dist/maven`.
The navigation artifact carries MeloX artwork and Google Material Design Icons
vector paths. It uses system fonts by default and includes the icons' Apache 2.0
license in `META-INF/melox-tabbar/LICENSE-MaterialDesignIcons`.
The local snapshot below is retained as historical source, not a second runtime.

`melox-tabbar/` is copied from the local liquidglass_sketch extraction of
lladlam/MeloX-Android commit 723aa764462386440b76aed5df362dadf63a096f.
Its GPL-3.0 and Apache-2.0 license texts are preserved in that module and its
packaged META-INF resources. Original fonts and brand artwork retain their
respective rights holders' terms; the upstream repository license does not
independently establish redistribution permission for third-party fonts.

Some application-specific navigation icons under
`common/src/main/assets/mi_market_icons/`, `common/src/main/assets/tiktok/`, and
`common/src/main/assets/weibo/` were prepared from the corresponding applications'
navigation UI for compatibility rendering. Their appearance, names, and marks
remain the property of their respective rights holders. They are not relicensed
under LiquidTab's GPL license. Before redistributing these files publicly, verify
that the applicable app terms and rights-holder permissions allow it. Removing
them may change the corresponding adapted app's icon rendering.

`common/src/main/res/drawable-nodpi/donation_qr.png` was supplied by the project
author for the in-app donation page. It is included at its original full image
bounds and rendered with fit/contain scaling; it is not cropped by the layout.
