# Material 3 adoption

Owner adopted all three M3 items; this batch also carries home-tab swipe,
detail/UP-space swipe pair, avatar placeholder geometry, and live danmaku
pacing.

## 1. Icons — Material Symbols Rounded

Every hand-drawn `ic_line_*` / `ic_action_*` / `ic_bili_*` / `ic_reply_*`
VectorDrawable (core-ui + core-cast duplicates, 81 files) now contains the
official Material Symbols Rounded path for its mapped symbol, same file
name, white artwork tinted at the use site as before. Each file header
names its symbol; attribution is in `NOTICE` (Apache-2.0). Mapping
examples: bell→notifications, danmaku→subtitles, sliders→tune,
glasses→eyeglasses, shirt→apparel, coin→toll, toview→timer (no
`watch_later` symbol exists), dynamic→dynamic_feed, fire→
local_fire_department. Full mapping is recoverable from the file headers.

Selected-state Fill variants (`*_fill.xml`, FILL 1) exist for home /
dynamic / live / person / heart / star / thumb / bell / like / fav and are
wired where selection exists: phone bottom nav and tablet rail swap to
Fill on the selected item; live-room like heart fills when liked.

Kept: `ic_app_logo` is the app brand mark, not an icon; launcher icons
unchanged.

## 2. Standard components

- ChoiceSheetDialog → `BottomSheetDialog` (same API); QualitySheetDialog
  and SubReplySheetDialog likewise. Rows stay focusable for D-Pad/TV.
- Confirm/list dialogs: all 55 `AlertDialog.Builder` sites →
  `MaterialAlertDialogBuilder`.
- Prompts: all 311 `Toast.makeText` sites → `M3Feedback.snackbar(...)`
  (real Snackbar anchored to the Activity content; core-cast has its own
  `CastFeedback` because it does not depend on core-ui). Toast remains
  only as the fallback for contexts with no Activity, which cannot host a
  Snackbar.
- Pills → ChipGroup: search order, emote packages, relation tabs
  （关注/粉丝）, tablet region strip, comment sort （最热门/最新， layout
  ChipGroup), settings group nav (Chips, vertical on wide/TV for focus).
  Home tab strip is a scrollable `TabLayout` (see swipe below).
- Sliders: cast remote seek + volume `SeekBar` → M3 `Slider`. The player
  scrubber is a custom gesture HUD (not a SeekBar) and the mini progress
  bar is a passive indicator; both retained deliberately.
- Inputs → `TextInputLayout`: all 15 programmatic inputs (outlined for
  forms/dialogs, filled pill variant for composers, transparent variant
  inside the composite search pill) and all 6 layout inputs (search,
  reply, live danmaku on phone/tablet). Retained: PublishDynamic's
  full-bleed editor title/body inputs (`plainInput`) — a boxed field
  would break the writing canvas; they are still `TextInputEditText`.

Full-page custom dialogs (auth, search hub, message center, settings,
relations, QR login, image viewer, UP space) are pages, not choice/confirm
sheets, and stay custom Dialogs; their internal confirms are
MaterialAlertDialog. TV top-nav pills keep their D-Pad focus-ring
drawables (focus visibility must not regress).

## 3. Theme tokens

One definition in core-ui, inherited by phone/tablet/TV:
`values/themes.xml` + `values-night/themes.xml` carry the full M3
colorScheme (surface containers, outline, error…), typography
(`TextAppearance.Bili.*`) and shape (`ShapeAppearance.Bili.*`, brand
rounded corners larger than M3 defaults) from `values/styles.xml`, plus
component styles for Chip / Tab / Slider / Snackbar / BottomSheet /
AlertDialog / TextInput. Brand pink `#FB7299` drives
secondary/tertiary/containers/indicator; `colorPrimary` keeps the
AA-contrast pink (`#D81B60` light / `#FF7AA3` night) so filled buttons
and selected text stay readable — visibility is not traded away.

## Home tab swipe (phone)

Tabs 直播/推荐/热门/分区/番剧/影视 (+ custom regions) are a TabLayout.
Horizontal drag on the feed follows the finger, the tab indicator tracks
via `setScrollPosition`, commit by distance/fling with slide-out/in,
snap-back otherwise. Gestures starting in the 24dp edge zones are never
claimed (system back), vertical drags stay with the feed scroll. Tapping
分区 still opens the picker; swiping onto it loads the first custom
region. Tablet has a rail + region ChipGroup instead of this tab strip,
so no tab swipe there; TV has no touch.

## Detail ⇄ UP space swipe pair

Left swipe on the detail area below the player (phone + tablet) follows
the finger and opens UP space; the author row is also tappable (phone
row click added, tablet already had it). Video-area gestures are
untouched: horizontal seek, brightness/volume and sticky shrink keep
their arbitration, vertical detail drags stay with page scroll, edge
starts stay with system back. In UP space, right swipe follows the
finger and dismisses back to the detail page, which was never destroyed,
so playback position and scroll are preserved.

## Avatar placeholder geometry

Placeholder and loaded avatar now share bounds, circle and crop exactly:
`bg_circle_avatar` lost its stroke inset (placeholder diameter == loaded
diameter), circle loads force `CENTER_CROP`, a cached rect tier is
circle-cropped before showing as placeholder (was square, then jumped to
circle), and standalone avatars (dynamic / message / live / relations /
detail / article) carry the same-size circular placeholder background.
Letter avatars behind the image keep showing through during load.

## Live danmaku pacing and border

Root cause of "every live danmaku had a box": incoming live messages were
fed through `addLocalDanmaku`, which marks them as self-sent. They now go
through `addLiveDanmaku`: queued and paced one by one per
`LiveDanmakuPacing`, modelled on the reference implementation checked
read-only on the owner's 2060 machine (wiliwili-yoga `LiveDanmakuCore`:
bounded queue, promotion only when a track's tail has entered —
tail time = start + length×1.05/speed — and 80ms stagger per promoted
item; here 160ms stagger, 4s max lag, track-gate postponement instead of
overlap/pop-in). Only danmaku the user sent gets the sakura border;
others render borderless, and the ×N merge pill no longer shows in live.
