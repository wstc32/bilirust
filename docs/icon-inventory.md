# Icon inventory & design tokens

Rule: **no emoji or text symbols as icons anywhere in the UI** (body content,
danmaku and user text are not icons and are untouched). Every icon is a
VectorDrawable. New icons live in `core-ui/src/main/res/drawable/ic_line_*.xml`:
24dp, viewport 24, 1.8 stroke, round caps/joins, white artwork — **always tint
at the use site** (`android:tint` in layout, or `IconHelper` in code), otherwise
the icon is white-on-white. They sit in the same visual family as the bottom-bar
`ic_bili_*` icons (which are reused where they already exist: home / dynamic /
live / person in the drawer). `core-cast` carries duplicates of the six icons it
needs because it does not depend on `core-ui`.

Code entry point: `org.bili.rust.ui.IconHelper`
(`icon` / `iconView` / `iconButton` / `compoundStart` / `compoundEnd` /
`inline` for icon+count stat lines / `menuRow` + `divider` for canonical rows).

## Old symbol → new drawable → where

| Old | New drawable | Used in |
|---|---|---|
| 🔔 | `ic_line_bell` | phone/tablet top bar message bell |
| 🔕 | `ic_line_bell_off` | message center do-not-disturb |
| ✉ ✉️ | `ic_line_mail` | mine menu 消息中心， drawer/sidebar 消息 |
| 👤 (drawer 我的） | `ic_bili_person` (existing) | phone drawer |
| 👤 (新增粉丝） | `ic_line_person` | message center entry |
| 关注与粉丝灰色胶囊 `›` | `ic_line_people` + `ic_line_chevron_right` | mine menu row (phone + tablet), was a Java-built pill |
| 👥 | `ic_line_people` | live room audience count |
| ⚙ ⚙️ | `ic_line_settings` | mine menu 设置， drawer/sidebar 设置 |
| ⏻ | `ic_line_logout` (danger tint) | mine menu 退出登录 (phone + tablet; tablet row added) |
| › | `ic_line_chevron_right` | menu rows, 历史记录， 更多/展开全部/空间/完整榜单， TV 更多/全部直播， settings choice value, mine library rows |
| ‹ | `ic_line_chevron_left` | back buttons: message center/list, relations, scan QR, search, live chrome; 返回 in article/dynamic detail |
| ∧ | `ic_line_chevron_up` | 收起评论， dynamic UP strip 收起 |
| 📡 | `ic_line_cast` | mine top 投屏， drawer/sidebar 投屏遥控 |
| ▦ | `ic_line_scan` | mine top 扫一扫 |
| 👕 | `ic_line_shirt` | mine top 主题装扮 |
| 🌙 | `ic_line_moon` | mine top 夜间模式 |
| ✎ | `ic_line_edit` | mine 编辑资料 |
| 🏠 | `ic_bili_home` (existing) | drawer 首页 |
| 📰 | `ic_bili_dynamic` (existing) | drawer 动态 |
| 📺 | `ic_bili_live` (existing) / `ic_line_tv` | drawer 直播 / cast remote header |
| 🕘 | `ic_line_history` | drawer/sidebar 观看历史 |
| ⏰ 🕐 🕒 | `ic_line_clock` | 稍后再看 (drawer/sidebar, dynamic menu), search history rows |
| ⭐ | `ic_line_star` | drawer/sidebar 我的收藏 |
| 🎚️ | `ic_line_sliders` | drawer/sidebar 画质档 |
| 🕶️ | `ic_line_glasses` | drawer/sidebar 无痕浏览 |
| 🔑 | `ic_line_key` | drawer 账号 |
| ⋮ | `ic_line_more_vert` | video card more (phone/tablet item), dynamic author menu, message center more |
| 💬 | `ic_line_chat` | message center 回复与@, dynamic stat row, dynamic detail stat |
| 👍 | `ic_line_thumb` | message center 收到喜欢 |
| ⚡ | `ic_line_bolt` | official-verification badge (dynamic avatar, message sessions, relations) |
| ♥ | `ic_line_heart` | live follow/like, dynamic stat row, dynamic detail stat |
| ↗ | `ic_line_share` | dynamic menu 分享， dynamic stat row, dynamic detail stat |
| ⊘ | `ic_line_unfollow` | dynamic menu 取消关注 |
| 🚫 | `ic_line_ban` | dynamic menu 不看TA |
| ⚑ | `ic_line_flag` | dynamic menu 举报 |
| 🔗 | `ic_line_link` | dynamic menu 复制链接 |
| ▶ | `ic_line_play` | cover play/danmaku stats (video card, dynamic video/small card), cover play mark, dynamic menu 自动播放， cast remote play |
| ⏸ | `ic_line_pause` | cast remote pause |
| ⏪ / ⏩ | `ic_line_rewind` / `ic_line_fast_forward` | cast remote ±15s |
| 🔊 | `ic_line_volume` | cast remote volume |
| ☰ | `ic_line_danmaku` | cover danmaku count, live bottom 更多菜单 |
| 👁 | `ic_line_eye` | live card 在看人数 |
| 😊 | `ic_line_emote` | live danmaku emote button |
| 🔍 | `ic_line_search` | search pill magnifier |
| ⟳ | `ic_line_refresh` | search section 刷新 |
| ✕ × | `ic_line_close` | search clear, image viewer close, auth dialog close, dynamic detail 已选图片 chip |
| ✓ | `ic_line_check` | quality sheet active option, 已关注 buttons (UP space, player, relation dialog) |
| + (in `+ 关注`) | `ic_line_plus` | follow buttons (UP space, player, relation dialog) |
| ● (直播中） | `ic_line_live_dot` | dynamic live chip/badge, dynamic detail live row |
| ↳ | — (removed; sub-reply indent already shows nesting) | reply list |
| ← (swipe hint) | — (removed, text only) | player action swipe hint |
| ✓ (live quality dialog) | text `（当前）` | phone/tablet live quality picker (plain-string dialog) |
| ✓ (HDR capability report) | text `（支持）` | `HdrDolbyEngine` diagnostic string |
| ▶▶ ◀◀ « » ↕ ↔ ⤢ ● (gesture HUD/guide) | wording only （快倍速播放中 / 快退10秒 / 上下滑动…) | `PlayerGestureOverlay` |

## Exceptions (not icons, kept)

- `×N` repeat count on merged danmaku (`DanmakuOverlayView`) — a multiplier.
- Typography: `·` separators, `…` ellipsis, `°` degrees, `—`/`–` dashes.
- Avatar initial letters, `LV0`/`正式会员` badges, `B` logo letter — content.
- `￼` (U+FFFC) inside `IconHelper.inline` — the ImageSpan placeholder itself.

Audit: grep layouts + Java strings for emoji / `✉⚙☰▶♥★›‹⋮●✓✕` etc.
Result after this change: **0 icon-symbol hits**; only the exceptions above.

## Design tokens (single source)

`core-ui/src/main/res/values/dimens.xml` — spacing scale `space_2…space_24`,
`page_padding` 16 / `page_padding_tablet` 24, `menu_row_height` 56,
`drawer_row_height` 52, `icon_size` 24 / `icon_size_small` 18 /
`icon_size_stat` 14, `chevron_size` 18, `menu_icon_gap` 14, `divider_height` 1,
`touch_target` 44, `chip_height` 30, `button_height` 40, type scale
`text_caption` 12 / `text_body_small` 13 / `text_body` 15 / `text_title` 17 /
`text_section` 19, radius `radius_sm` 8 / `radius_md` 12 / `radius_lg` 16 /
`radius_pill` 999 (pill/chip/search/dialog backgrounds reference these).

`core-ui/src/main/res/values/colors.xml` (+ night) — existing Bilibili palette
plus `bili_danger` (logout/destructive), `bili_icon` / `bili_icon_primary`
icon tint aliases.

`core-ui/src/main/res/values/styles.xml` — `Bili.MenuRow` (+ `MenuRowIcon`,
`MenuRowLabel`, `MenuRowLabelDanger`, `MenuRowChevron`, `MenuDivider`),
`Bili.DrawerRow`, `Bili.SectionTitle`, `Bili.ChipButton`, `Bili.IconButton`,
`Bili.ActionPill`. Mine menu (phone + tablet), drawer/sidebar rows, section
titles, 稍后再看/全部收藏夹 chips and player action pills all use these;
Java-built rows use `IconHelper.menuRow` with the same metrics
(56dp row, 24dp icon, 14dp gap, 15sp label, 18dp chevron, full-bleed,
hairline divider, no capsule/box). Settings switch/choice/info rows share
56/56/52dp minimum heights; choice values carry a chevron.
