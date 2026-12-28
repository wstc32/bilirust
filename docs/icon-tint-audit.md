# Icon tint audit (2026-12-28)
Root cause: 86 core-ui ic_* vectors hardcoded fillColor #FFFFFF, relying on use-site tint; missed tint = invisible on light surface.
Fix: default fill ?attr/colorOnSurface (light dark icon / night+TV light icon); explicit tint at use sites.
- Layout icon usages audited: 80 (phone main 29, phone player 16, tablet main 20, tablet player 16, item cards 2, menus 9 via selector)
- No-tint light-surface fixed: phone top menu/search/refresh, drawer 4, tablet rail settings/refresh, player reply image/emote (bili_icon) send (bili_pink), danmaku toggle pill (bili_pink), ActionPill style drawableTint
- Dark-overlay explicit white: player back/lock/danmaku-entry phone+tablet
- Code: DynamicDetail/Article reply buttons tinted; like compound tint syncs pink selected; IconHelper call sites 61 all pass explicit tint (white only on badges/covers/dark chrome)
- Nav: selector checked bili_pink, unchecked secondary, disabled tertiary; capsule indicator + ripple confined to pill (phone bottom nav, tablet rail)

## M3 reuse audit (2026-12-28)
- Remaining custom: player HUD/danmaku/heat-map/sticky/swipe layouts (no M3 equivalent, kept); dialogs already BottomSheet/MaterialAlert wrappers; Toast 1 left (TV).
- Replaced: PublishDynamic Switch -> MaterialSwitch; mine exp ProgressBar -> LinearProgressIndicator (Go+HD).
- Deleted 18 unused drawables (incl. fill variants never wired, bg_live_badge superseded by LiveBadgeView).
