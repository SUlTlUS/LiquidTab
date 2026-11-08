# BetterHeybox feature sources

Source: https://github.com/Mrmiaomrzh/BetterHeybox

Pinned upstream commit: `434483f136886d5720d0df03863d97749e5cf1aa`.

Copyright (C) 2026 Mrmiaomrzh. Original license: GPL-3.0-or-later;
the complete upstream license and notices are in [LICENSE](LICENSE).

The non-glass feature sources in `app/src/heybox/java/com/better/heybox/`
are derived from that revision. LiquidTab modifications: legacy LSPosed
callback adapter, host-local preferences, explicit initialization from the
Heybox target adapter, and a link to LiquidTab's appearance settings in place
of the upstream glass renderer. The upstream liquidglass dependency and its
renderers are not included. Target compatibility is tracked in
`docs/HEYBOX_ADAPTATION.md`.

Modified on 2026-10-29. The upstream hidden account watermark overlay is not
registered; visible source notices and original license terms are retained.
This is a LiquidTab modification and is not endorsed or released by the
original author. This project has no affiliation with, authorization from,
or endorsement by Qingfeng (Beijing) Technology Co., Ltd.

This source inclusion does not demonstrate runtime acceptance on a device.
