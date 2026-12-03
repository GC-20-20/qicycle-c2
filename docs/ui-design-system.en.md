# C2 Monitor UI Design System

[中文](ui-design-system.md) | English

- Document version: 3.2
- Revised: 2026-12-04
- Status: Implemented; guidelines and implementation are kept in sync, related UI code is committed and covered by regression gates
- Scope: All C2 Monitor Android screens, notifications, dialogs, charts, track views, and future UI
- Implementation boundaries: minSdk 23, Java/XML Views, no third-party UI runtime libraries, no network permission, fully offline
- Relationship to code: This document defines design intent and acceptance criteria. Implementation uses project-local styles, drawables, and lightweight components; it does not introduce Material Components, XUI, or QMUI as runtime libraries

## 1. Core decisions

### 1.1 Design principles

1. **Readable at a glance while riding**: Live speed is the primary visual level; connection, recording state, and key actions follow; diagnostics come last.
2. **Fewer actions without removing safeguards**: Preserve existing features and interaction behavior. Do not add steps to one-tap actions. Retain confirmation for flows that are irreversible or may lose data/change binding, including deletion, unbinding, and discarding unsaved data.
3. **Designed outdoors, not for screenshots**: Favor high contrast, large digits, stable layouts, and explicit states. Never depend on shadows, translucency, or subtle color differences alone.
4. **A professional bike computer, not a social fitness network**: No rankings, feeds, decorative illustrations, gradient backgrounds, or marketing copy.
5. **Offline and trustworthy data**: Speed and battery come from BLE; GPS retains its current track and auxiliary-detection roles. UI must not imply unavailable capabilities.
6. **Consistency before novelty**: Reuse design tokens and components. New screens must not invent synonymous colors, buttons, type levels, or state styles.

### 1.2 Lessons from open design systems

- Material Design: Clear action hierarchy, semantic type tokens, and touch targets of at least 48 × 48 dp. Do not copy its component dimensions, shapes, or dynamic colors verbatim.
- Ant Design: One primary button per action area, understandable icon buttons, and direct copy. Do not copy desktop-web density.
- Carbon: Verb + noun action labels, complete interaction states, and readability-first product UI. Do not introduce IBM Plex or its web components.

See section 12 for references. This document and Android platform capabilities take precedence if guidance conflicts.

## 2. Design-token conventions

### 2.1 Naming

- Use `domain.semantic.level/state`, written in this document as `color.brand.primary` and `type.display.live`.
- Base values use snake_case resources: `@color/bg_canvas` for color and `@dimen/space_1` for dimensions. Do not split size and line height into separate dimens that must be manually synchronized.
- Type levels use complete `TextAppearance.C2Monitor.*` styles, such as `TextAppearance.C2Monitor.DisplayLive`; buttons use `Widget.C2Monitor.Button.*` styles.
- Do not use appearance-only or temporary names such as `blue_1`, `big_text`, or `new_button`.
- Tokens express semantics rather than a specific screen. `color.chart.speed` may encode speed across Live, History, and Summary instead of separate `live_blue` and `summary_blue` values.
- Layouts compose styles and semantic resources; they do not repeatedly override component-defined size, weight, radius, or color. Document the reason, scope, and acceptance result for every genuine exception.

### 2.2 Color

| Token | Default | Use | Do not |
|---|---|---|---|
| `color.bg.canvas` | `#F4F6F2` | Screen background | Fill everything white, then stack multiple gray card levels |
| `color.bg.surface` | `#FFFFFF` | Cards, navigation, dialog surfaces | Use surface color alone to indicate selection |
| `color.bg.subtle` | `#EEF2ED` | Secondary regions and disabled fills | Use as body text |
| `color.text.primary` | `#17211B` | Titles, body, primary values | Use pure `#000000` everywhere and create excessive weight |
| `color.text.secondary` | `#536158` | Supporting copy, units, metadata | Use for critical states or primary-action text |
| `color.text.disabled` | `#8A958E` | Disabled text; control shape must also change | Use for empty-state body copy |
| `color.border.default` | `#DCE3DD` | Card, input, and separator borders | Replace every boundary with heavy shadows |
| `color.brand.primary` | `#087F5B` | Primary buttons, current navigation, main track | Fill the entire screen with it |
| `color.brand.pressed` | `#066B4C` | Pressed primary button | Use as ordinary text color |
| `color.brand.subtle` | `#E3F2EB` | Selected backgrounds and light emphasis | Communicate state through the pale fill alone |
| `color.text.on_brand` | `#FFFFFF` | Primary-button text and icons | Use on light backgrounds |
| `color.state.recording` | `#C92A2A` | Active-recording status marker with text/dot | Turn the primary Pause button red; use red alone as a continuous flashing animation |
| `color.state.warning` | `#9C6500` | Weak location or action-needed states | Substitute for error color |
| `color.state.danger` | `#B42318` | Destructive actions such as delete and unbind | Use for ordinary hints or decoration |
| `color.state.danger_subtle` | `#FDECEA` | Pale destructive-button background | Use as a full-screen error background |
| `color.chart.speed` | `#087F5B` | Speed curve and key speed values | Swap with replay-track color |
| `color.chart.battery` | `#4263A6` | Battery curve and legend | Use red/green as the only distinction |
| `color.chart.grid` | `#E5EAE5` | Grid and axis baselines | Let high-contrast grid lines dominate data |

- **Allowed variants**: Register semantic tokens here before adding states or chart series. A dark theme requires a complete semantic mapping, not inverted black and white.
- **Acceptance**: Body text has at least 4.5:1 contrast; large text and critical icons at least 3:1. State is communicated by text, icon, or shape in addition to color.

### 2.3 Android resource mapping

This table constrains implementation naming. Defaults belong in `res/values/`; use a qualifier such as `values-sw320dp` only for genuinely different dimensions or typography, never for device-model or ROM branches.

| Design token/component | Android resource | Use |
|---|---|---|
| `color.bg.canvas` | `@color/bg_canvas` | Root layouts and screen backgrounds |
| `color.text.primary` | `@color/text_primary` | Default text and primary values |
| `color.brand.primary` | `@color/brand_primary` | Primary buttons, navigation, key graphics |
| `space.1` … `space.8` | `@dimen/space_1` … `@dimen/space_8` | Margins, padding, component gaps |
| `radius.control` / `radius.card` | `@dimen/radius_control` / `@dimen/radius_card` | Drawables and component shapes |
| `size.touch.min` | `@dimen/touch_target_min` | `minWidth`/`minHeight` baseline for clickable Views; actual hit areas also follow section 3 |
| `type.display.live` | `@style/TextAppearance.C2Monitor.DisplayLive` | Live speed value only; excludes label and unit |
| `type.unit.live` | `@style/TextAppearance.C2Monitor.UnitLive` | Separate unit TextView |
| `type.title.page` | `@style/TextAppearance.C2Monitor.TitlePage` | Page titles |
| `type.title.section` | `@style/TextAppearance.C2Monitor.TitleSection` | Section titles |
| `type.body` | `@style/TextAppearance.C2Monitor.Body` | Body and important states |
| `type.body.compact` | `@style/TextAppearance.C2Monitor.BodyCompact` | Metadata and supporting copy |
| `type.label` | `@style/TextAppearance.C2Monitor.Label` | Buttons and metric labels |
| `type.caption` | `@style/TextAppearance.C2Monitor.Caption` | Supporting and diagnostic content |
| `button.primary` | `@style/Widget.C2Monitor.Button.Primary` | Primary actions |
| `button.secondary` | `@style/Widget.C2Monitor.Button.Secondary` | Ordinary actions |
| `button.danger` | `@style/Widget.C2Monitor.Button.Danger` | Destructive actions |
| `button.icon` | `@style/Widget.C2Monitor.Button.Icon` | Icon buttons |
| `button.text` | `@style/Widget.C2Monitor.Button.Text` | Low-emphasis supporting actions |
| `surface.card` | `@drawable/bg_card` | Card containers with semantic variants only |
| `list.item` | `@style/Widget.C2Monitor.ListItem` | Clickable navigation containers such as history entries |
| `state.empty/loading/error` | `@style/Widget.C2Monitor.StateView` + appropriate content | State regions; no complex custom View required |

- A TextAppearance defines size, line height, weight, family, and text color together. Themes provide defaults; screens must not duplicate the entire style.
- Selectors cover at least `state_enabled=false`, `state_pressed`, `state_focused`, and a default item. Selectable components explicitly use `state_activated` (preferred) or `state_selected`, separate from pressed. Every selector retains a recognizable default and must not let a later default drawable hide focus.
- Do not add an incomplete, unreviewed dark mapping under `values-night/`.
- **Acceptance**: Search layouts and UI Java for repeated hard-coded colors, px text sizes, and unregistered component variants. Exceptions are limited to token definitions and genuinely dynamic data colors.

## 3. Layout, spacing, and shape

| Token | Default | Use |
|---|---:|---|
| `space.1` | 4 dp | Icon-to-short-label and tight text spacing |
| `space.2` | 8 dp | Related elements and small in-card gaps |
| `space.3` | 12 dp | Secondary content and compact card padding |
| `space.4` | 16 dp | Screen horizontal margins and standard card padding |
| `space.5` | 20 dp | Large content gaps |
| `space.6` | 24 dp | Below page titles and between sections |
| `space.8` | 32 dp | Major module separation, not between every repeated card |
| `radius.control` | 12 dp | Buttons and selection controls |
| `radius.card` | 16 dp | Cards and dialog content containers |
| `radius.pill` | 999 dp | Status pills and short filter labels |
| `size.touch.min` | 48 × 48 dp | Minimum touch area for every clickable element |
| `size.button.standard` | 52 dp high | Standard primary, secondary, and destructive buttons |
| `size.icon.default` | 24 dp | Standard outline icons |
| `size.icon.button` | 22 dp | Artwork inside icon buttons |
| `stroke.icon` | 1.8 dp visual equivalent | Consistent visual weight after converting Phosphor Regular to Vector |

- Default gap between related buttons: 12 dp. Default screen/card padding: 16 dp.
- Live should expose speed, connection, trip/time, and the primary action on the first screen of common phones, without shrinking touch targets or body text.
- Vertical scrolling is allowed when content exceeds one screen. Key actions must not overflow horizontally, require horizontal scrolling, or depend on fixed pixel widths.
- Respect status bars, navigation bars, cutouts, and gesture areas. System navigation must not obscure bottom actions.
- Safe areas use **version-specific behavior**: API 23–29 uses verified `fitsSystemWindows`/system-bar padding or version branches; API 30+ uses `WindowInsets` for system bars, display cutout, and IME where needed. Never call API 30+ methods without a guard.
- `fitsSystemWindows` is not a universal solution. The implementation must explicitly choose an edge-to-edge strategy; without it, use platform decor insets and verify no clipping, without applying padding twice.
- Verify each View's `minWidth`/`minHeight`, laid-out visible bounds, and ancestor clipping. Merely referencing a dimension resource does not pass.
- Small icons may expand their hit areas through a parent or `TouchDelegate`, but expanded rectangles must not overlap adjacent actions. Compute delegates from actual bounds after layout.
- **Acceptance**: Test API 23, the API 29/30 boundary, and API 34 in portrait/landscape, with cutouts and three-button/gesture navigation. Use layout inspection or coordinate assertions to verify every hit rectangle is at least 48 × 48 dp and unclipped by ancestors.

## 4. Font and typography

### 4.1 Families and fallbacks

| Token | Default | Allowed variants | Do not |
|---|---|---|---|
| `font.family.ui` | Android `sans-serif`; Chinese falls back to Noto Sans CJK or the OEM system sans-serif | Existing system fallbacks only | Bundle commercial fonts, require Microsoft YaHei, or download fonts |
| `font.family.numeric` | `sans-serif` with `fontFeatureSettings="tnum"`, applied only to a separate value TextView | Verify `tnum` on target ROMs; otherwise use a separate monospaced value TextView or a measured stable minimum width | Do not monospaced-set Chinese labels/units or use decorative bike-computer fonts |
| `font.family.technical` | `sans-serif-monospace` | MAC addresses, raw pulses, debug identifiers | Use for long-form copy or Chinese explanations |

- Add no font files or download requirement; do not assume identical Chinese fallbacks across ROMs.
- Stable digit width is required; monospacing an entire label is not. Labels and units remain in `font.family.ui`.
- `tnum` is preferred, not a reliable assumption. Acceptance includes target ROMs; fallbacks may change only the value container, never monospacing labels, units, or Chinese body copy.
- Use sp for all text and dp for layout. Custom Canvas text must scale with density and fontScale; never use raw pixel constants.

### 4.2 Size, weight, and line-height scale

Line height means the text line box and excludes paragraph spacing. Defaults support multiline reading; a single-line live value may use tighter leading.

| Token | Size / line height | Weight | Use | Allowed variants |
|---|---|---|---|---|
| `type.display.live` | 72 / 76 sp | 600 | **Live speed value only**, in a separate TextView | If available width is insufficient, step down to 64/68 then 56/60 sp; never smaller |
| `type.display.summary` | 40 / 44 sp | 600 | Summary distance and primary statistics | 36 / 40 sp on small screens |
| `type.data.large` | 28 / 34 sp | 600 | Secondary key data such as trip and duration | 24 / 30 sp on small screens |
| `type.title.page` | 24 / 30 sp | 600 | Page titles | 22 / 28 sp on small screens |
| `type.title.section` | 18 / 24 sp | 600 | Card groups, charts, settings sections | Do not reduce to 16 sp and retain section-title emphasis |
| `type.title.item` | 16 / 22 sp | 600 | History entries and setting titles | Long titles may wrap to two lines |
| `type.body` | 16 / 24 sp | 400 | Body, important states, setting explanations | Emphasized fragments at 500; never bold the whole paragraph; critical outdoor states use at least 18/24 sp, 500 |
| `type.body.compact` | 14 / 20 sp | 400 | Metadata, chart notes, secondary settings | Not for critical states that must be read while riding |
| `type.label` | 14 / 20 sp | 500 | Buttons, field names, metric labels | No all-caps ordinary buttons |
| `type.caption` | 12 / 16 sp | 400 | Timestamps, supplementary units, diagnostics | Not for errors, destructive confirmation, or primary empty states |
| `type.unit.live` | 16 / 20 sp | 500 | Unit beside the large live speed | Never the same size as the value |

- Use only the three **semantic levels** Regular 400, Medium 500, and Semibold 600. Do not promise native weights on API 23–25 or every Chinese ROM.
- When Medium/Semibold is unavailable, system fallback or synthetic bold is acceptable. Preserve distinguishable hierarchy and Chinese readability rather than bundling a font for exact weights.
- Acceptance uses actual target-device rendering: Regular and emphasized text must be distinguishable. If 500/600 render identically, reinforce hierarchy with size, color, or spacing rather than stacking textStyle values.
- Do not italicize Chinese. English italics are limited to necessary technical references, never buttons or states.
- Page titles are start-aligned. Data may be start-aligned by default; centered metric groups must be consistent within a module. Body copy is not force-justified.
- Avoid overly wide lines of Chinese. Long English words, MAC addresses, and paths may wrap without losing essential meaning.
- Typography variants depend only on **actual available width, measured content, and fontScale**, never device model. Size reduction follows the registered scale and never auto-shrinks indefinitely.
- Large system fonts require reflow, wrapping, or vertical scrolling. Never disable fontScale, shrink touch targets, clip text, or hide overflow with fixed heights.
- The `type.display.live` value and `type.unit.live` unit use separate TextViews aligned at the bottom baseline by default. The unit may move below the value when space is constrained, without creating an ambiguous split.

### 4.3 Live data and units

- Live speed has three levels: metric label / primary value / unit. Do not render `Speed 24.5 km/h` as one line at one size.
- Use stable localized decimal formatting: one decimal for speed and averages, two for distance, integer battery.
- Use one ASCII space between a value and a Latin unit: `24.5 km/h`, `12.80 km`, `80 m`, `45 s`; use `85%` without a space.
- Keep Latin units in Chinese prose. Natural-language rules use `持续 10 秒`; compact metrics use `10 s`. Never mix forms within one component.
- In-app elapsed and moving durations default to `HH:MM:SS`, including hours below one, so layouts do not shift. Chart axes may use a defined compact format such as `12:30`.
- **Background-notification exception**: The existing notification displays moving time (`movingMs`). Retain compact `%d:%02d` (minutes are not modulo 60; `120:00` is valid) and label it `Moving time`. Never replace it with elapsed time including pauses or change service timing semantics for layout reasons.
- If the compact notification currently lacks a duration label, add the Moving indicator through existing localized notification assembly without changing service behavior, and regression-test long rides.
- Missing values use `--`; never use `0`, `0.0`, or blank to imply unknown. Unknown battery also displays `--`.
- Data refreshes must not move labels, units, or buttons. Reserve reasonable width for values; if content is too long, adjust hierarchy or wrap rather than shrinking to illegibility.
- **Do not**: detach a value from its unit through ambiguous wrapping, force one line with tiny text, or place colored digits on a low-contrast fill.
- **Acceptance**: Test Live in Chinese and English at 320 dp width and font scales 1.0×/1.3×. Speed is neither clipped nor unstable, units remain legible, and the primary action remains visible or vertically reachable.

## 5. Button system

### 5.1 Common constraints

- Buttons trigger actions; they do not provide page navigation. Use bottom navigation, Back, or a clear list row for navigation.
- At most one primary button per action area. Button order stays stable when states change.
- Standard height: 52 dp; minimum touch area: 48 × 48 dp; horizontal padding: at least 16 dp; corner radius: 12 dp.
- Default typography: `type.label` (14/20 sp, 500). Primary actions may use 16/22 sp, 500.
- Icon + label buttons use a 20 dp icon with an 8 dp gap. Add an icon only if it improves recognition.
- Full-width primary buttons fit the main recording action. Equal-width secondary buttons are allowed only when all labels remain readable.
- No elevated shadow by default. Fill, border, and text establish hierarchy. Pressed states do not move content or change layout.

### 5.2 Types and states

| Type / token | Purpose and default | Allowed variants | Do not | Acceptance |
|---|---|---|---|---|
| `button.primary` | Most important screen action; brand-green fill and white text; Start/Resume recording | Pause may retain primary styling while recording; compact layout may be 48 dp high | Multiple primaries in one area; Finish/Delete as brand-green primaries | Primary action is immediately identifiable; text contrast ≥4.5:1; state changes preserve size |
| `button.secondary` | Export, play, rescan, ordinary settings; white surface, primary text, 1 dp border | A tonal pale-brand variant, but only one secondary treatment per screen | Match primary emphasis; borderless text with no adequate target | Does not compete with primary; complete border, target, and label |
| `button.danger` | Irreversible or binding-changing actions; pale-danger fill and danger text by default | Final dialog action may use a solid danger fill and white text | Treat ordinary Finish & save as deletion; use an unexplained danger icon alone | Consequence and action are explicit; confirm with Delete, not OK |
| `button.icon` | Familiar actions such as Settings, Back, Close, More; transparent background, 22 dp artwork, 48 dp target | Pale-brand selected background; compact top-corner placement | Replace a complex unfamiliar action with an icon; omit `contentDescription`; use emoji | TalkBack announces the action; consistent artwork; targets do not overlap |
| `button.text` | Low-priority supporting action such as Cancel or Learn more | May coexist with secondary buttons; at most one text button per area | Critical while-riding actions; height below 48 dp | Recognizably clickable and distinct from body text |

### 5.3 State matrix

| State | Default treatment | Do not |
|---|---|---|
| `enabled` | Type-specific fill, border, text, and clear meaning | Rely on shadow alone to show clickability |
| `pressed` | Primary uses `color.brand.pressed`; pale/icon buttons use a darker fill; dimensions stay fixed | Shrink controls, move text, or only flash white |
| `selected` | Toggles, segmented choices, navigation only; pale-brand fill with brand icon/text plus selected semantics | Confuse selected with pressed; leave ordinary action buttons selected |
| `disabled` | Muted gray fill and disabled text; weak/no border; no action | Reduce opacity until illegible; hide an explainable permission/connection issue behind disabled |
| `focused` | Visible, unclipped focus indicator; reachable by keyboard/assistive input | Remove system focus without a replacement |
| `loading` | Real asynchronous actions only; preserve width, show progress and a brief state, prevent duplicate submission | Fake determinate progress for ongoing processes such as BLE scanning |

- If Start recording can still explain that a bike connection is required, it is not disabled. Disable only when the action genuinely cannot run and no further explanation is useful.
- Preserve one-tap behavior. Add no long-press, swipe, or hidden double-tap interactions.
- Derive visual button state only from existing recording, connection, permission, and actual operation state. Do not create a second UI-owned source of truth; after Activity recreation, restore from service queries and existing persisted state.
- If Start/Pause/Resume/Finish uses temporary optimistic feedback, it is **unconfirmed UI feedback**, never the source of truth. Service confirmation, explicit rejection, missing-confirmation timeout, or Activity resume must trigger a fresh query and reconcile the button. Failures explain the real reason; never leave a false Pause recording state.
- A timeout may retract unconfirmed optimistic feedback and request state only. It must never fabricate success or finish an actual service-side ride.
- Use `loading` only when the caller can observe genuine in-progress/completed/failed states. Preserve button width and prevent duplicate submission; expose Cancel only if cancellation really works. Never simulate completion with a timer.
- BLE scanning/reconnection uses ongoing status text or indeterminate progress, never a fabricated percentage. When an Activity is absent, remove only its dialogs, animations, and Handler-based visual callbacks; **never stop service scanning, binding, reconnection, location, or recording for this reason**.
- `paused` is a business state, not a button interaction state: show `Paused` with the `color.state.warning` marker and a primary `Resume recording` button. A red recording marker alone must not imply that recording is still active.
- `focused` uses platform focus capabilities by default; styles must not paint over the focus indicator opaquely. Leave adequate separation between touch targets.
- Destructive confirmation names the object, explains the consequence, and labels the action: `Delete ride / This cannot be undone / Delete`.
- Finish & save ends the current ride; it does not delete data. With the existing direct interaction, use `button.secondary` rather than carrying over the red recording-state color. Use `button.danger` only if stronger warning styling is explicitly approved later.

## 6. Voice and content

### 6.1 Tone

- **Concise, objective, actionable**: State what happened, then what the user can do.
- Use user-facing language. Keep internal exceptions, GATT status codes, and protocol details in diagnostics only.
- No exaggeration, blame, or artificial urgency. Avoid “Awesome!”, “Oops!”, “Hurry”, and “Illegal operation”.
- Chinese uses natural short sentences and full-width punctuation. English uses sentence case; buttons and labels use neither Title Case nor all caps.
- Prefer verb + object: `Start recording`, `Export CSV`, `Delete ride`. Familiar short actions may be `Cancel`, `Delete`, or `Retry`.

### 6.2 Terminology

| 中文统一术语 | English | Meaning / avoid |
|---|---|---|
| 实时 | Live | Screen name; do not alternate with Home or Dashboard |
| 历史 | History | Navigation remains History; heading may be Ride history |
| 统计 | Statistics | Avoid Analytics |
| 速度 | Speed | BLE bike speed; never imply GPS speed |
| 本次里程 | Trip distance | Current ride; distinct from Total distance |
| 累计里程 | Total distance | All on-device records in Statistics |
| 记录时长 | Elapsed time | Total elapsed time including pauses; avoid Record time |
| 移动时长 | Moving time | Time satisfying the existing moving condition |
| 移动均速 | Moving average | Calculated over moving time only |
| 全程均速 | Overall average | Calculated over elapsed time; avoid ambiguous Avg (elapsed) |
| 平均速度 | Average speed | Existing live aggregate; clarify the business definition before changing copy |
| 最高速度 | Top speed | Maximum speed in a ride |
| 暂停记录 / 继续记录 | Pause recording / Resume recording | Do not use Stop for Pause |
| 结束并保存 | Finish & save | Clearly distinct from Delete |
| 未连接 / 连接中 / 已连接 | Not connected / Connecting / Connected | Do not use Offline for BLE disconnection |
| 车辆绑定 / 解绑 | Bike binding / Unbind | Do not use Pairing for app-level binding |
| 轨迹示意 | Track sketch | Retain the offline/no-map meaning; never call it map navigation |
| 脉冲原始值 | Raw pulse | Device/diagnostic information only, not a key metric |
| 示例骑行 | Demo ride | Clearly label Debug; never disguise as a real ride |

- Preserve BLE, GPS, CSV, GPX, MAC, C2, and original QiCYCLE spelling.
- Use one ASCII space between Chinese and Latin text, such as `连接 C2` and `BLE 速度`; apply section 4.3 to units.
- Do not translate word for word. English should be natural and concise while preserving state, metric definition, and severity.

### 6.3 Content by scenario

| Scenario | Structure | Example | Do not | Acceptance |
|---|---|---|---|---|
| Status | Object + current state; next step if needed | `Not connected · Scanning`; `Weak GPS signal` | Prefix every line with Status:; show only Error or Unknown | Current state remains understandable after returning to the screen |
| Loading | What is being read; no fabricated completion amount | `Reading on-device rides…` | Present loading as No rides; add artificial local-read delay | Query resolves to exactly one of content, empty, or error |
| Toast / transient hint | A completed fact or one direct action | `Ride saved`; `Connect to a bike first` | Use a toast for a persistent error; issue repeated toast floods | Short, noninteractive, does not obscure the primary action |
| Empty state | What is absent + how content appears | `No rides yet. Completed rides are saved on this device.` | Use No data for every scenario; substitute zero for unknown | Explains on-device ownership; debug entry is distinct from normal guidance |
| Error | What happened + actionable recovery | `Unable to scan for bikes. Check Bluetooth permission and retry.` | Raw exception alone; blame; promise certain recovery | Error remains until state changes; recovery entry is real and usable |
| Permission | Missing capability + purpose + system action; explain BLE, GPS, and notifications separately | `Nearby devices permission is required to connect to your bike.`; `Precise location permission is required to record a track.` | Dump every technical permission name; imply BLE alone provides a complete track; exaggerate collection | Matches actual permissions/offline boundaries; missing GPS explicitly means no track, never fabricated positions |
| Confirmation | Action object + consequence + specific action | `Unbind bike\nThis disconnects the current bike and starts scanning again.` | A bare Are you sure?; double negatives; Yes/No buttons | Default focus does not encourage destruction; Cancel is clear |
| Export result | Distinguish file creation from system sharing; filename on success, brief cause and retry on failure | `CSV file created`; `Unable to create the file. Check storage and retry.`; `File created, but sharing could not open` | Claim Saved to Downloads before verification; show raw exceptions to ordinary users | Matches actual FileProvider/share result; failures never damage the original ride |

### 6.4 Accessibility copy

- Give icon buttons concise action-based `contentDescription`, such as `Open settings` or `Back`; do not add “button” or “icon”.
- Mark decorative icons unimportant so TalkBack does not repeat adjacent text.
- Expose selected, paused, and disabled states through system semantics, not visual labels alone.
- Speed updates every two seconds must not trigger continuous accessibility announcements. Announce only user-requested values or critical state changes.
- History, Statistics, and similar content regions have exactly four mutually exclusive states: `loading`, `content`, `empty`, and `error`. Fast local reads may resolve immediately; never delay them to display animation.
- Apply the four states to **content regions**, not the entire Summary screen. If a ride exists without GPS points, Summary is `content` while the track subregion is `empty`; chart and track may have separate local states.
- `empty` means a successful query with no applicable data; `error` means the read failed. A successful Statistics query with zero rides is `empty`, but known aggregate values may show real `0`; never substitute `--` for a known zero.
- A missing or deleted detail record is an `error`/unavailable context with `Ride unavailable or deleted` and a Back action. Never exit without explanation or present it as an empty ride.
- Do not flash empty before state resolution. A failed load retains a working Retry action and never clears or overwrites the database.
- Map export failures to bounded user categories such as `No samples`, `Unable to create file`, and `Unable to open sharing`. Raw exceptions belong only in controlled diagnostic logs, never Toasts. If a file exists but sharing fails, do not call the whole export failed.

## 7. Icons and graphics

- App icon: brand-green `brand_primary` field with a white Phosphor bicycle, adaptive with a monochrome layer. The foreground must sit inside the 66 dp safe circle of the 108 dp canvas (roughly 60 dp wide and centred) so OEM masks never clip it.
- Icon family: Phosphor Icons, Regular outline, MIT license. Convert to local VectorDrawable assets packaged for offline use. Empty-state illustrations use local vectors plus Canvas-drawn motion only, with no Lottie or similar runtime dependency.
- Default size: 24 dp; icon-button artwork: 22 dp. Apply semantic colors; remove arbitrary fill colors from SVG assets.
- Use familiar forms for speed, history, statistics, settings, back, play, pause, export, delete, location, Bluetooth, and battery.
- Primary buttons do not require icons. Destructive actions need text or an accessible name in addition to an icon.
- **Allowed variant**: Selected navigation may use Phosphor Fill if one consistent switching rule applies across the bar.
- **Do not**: mix emoji, platform glyphs, colored PNGs, and outline SVGs; redraw near-matching geometry; replace necessary labels with icons.
- **Acceptance**: Consistent visual weight per screen, recognizable at 24 dp, correct TalkBack names, retained license and attribution.

## 8. Screen and component summary

| Module | Default | Allowed variants | Do not | Acceptance |
|---|---|---|---|---|
| Bottom navigation | Live/History/Statistics; icon + short label; pale-brand selection and brand color | Keep all three on small screens; never collapse core destinations | Icons only; Settings as a ride tab; swipe as the only switching method | Retain taps and existing horizontal swipes; selected state is clear |
| Live metrics | With no ride data (not connected, not recording) the data area and start/finish buttons fade out together, leaving only a 280dp bicycle animation and one line of status text beneath it; recording keeps the data area even after a disconnect; connection state is expressed by the animation: scanning expands outward, connecting speeds up, connected collapses once and rests; battery becomes a data-area metric card (hidden until a reading arrives); numeric containers reserve the widest value with tabular figures so digit changes never push units or neighbours; oversized speed first; distance/time/battery secondary; BLE/GPS on the same row; raw pulse demoted to device info | Small screens may wrap or stack secondary metrics | Four equally loud cards; treating GPS as the speed source | Ride state is readable at a glance and values never shift |
| History entry | Entire `list.item` opens details; two columns bottom-aligned: left column leads with bold `data.large` distance and `caption` date beneath, right column right-aligns duration and average in `body.compact`; delete is an independent low-emphasis danger action | Empty list contains guidance and debug entry; an over-long distance may drop one type step instead of truncating | Concatenating every metric on one line so it wraps or ellipsizes; giving secondary values the same weight as distance; delete without confirmation; nested clickable buttons with overlapping targets | Consistent density; row/delete targets never overlap; long English fits; details expose full content |
| Statistics and Summary | Primary value and four secondary metrics share one card (label + value pairs); chart title shares a row with the battery summary and the track title with replay status; export buttons sit side by side; the page aims to fit one screen; consistent names/precision; explain unavailable detail records with Back | Separate local empty states for chart/track; known zero statistics show `0` | Plot missing data as zero; confuse no track with no ride; exit without explanation | Values match the database; content-region states and local empty states are correct |
| Settings | Section titles + white groups; full switch row is clickable; rules are read-only | Long rules wrap naturally | Float every note as a separate card; ambiguous switch labels | Clear Back path; persistence behavior unchanged |
| Charts | Drawn inside a rounded card; the canvas paints no background; 2 dp speed line and 1.5 dp battery line; dense samples are centred-smoothed over about 5 s and then reduced with a pixel-budget min/max envelope; the plot shows only the peak and battery endpoints; top speed gets its own metric card and the battery start/end values sit in a fixed summary line beneath the chart; speed green, battery blue; legend is one dedicated row of dot + name + unit; left axis labels right-aligned against the plot, right-axis percentages left-aligned against the right edge; first display reveals left-to-right over 680 ms | Valid points only for sparse data; at large fonts reduce ticks, wrap legends, reposition annotations to avoid overlap; show the end state immediately when system animations are off | A canvas-painted square background covering the card corners; variable text annotations drawn inside the plot; axis labels inside the curve or overlapping each other; ambiguous dual axes; color-only encoding; peak annotation detached from real data; clipped critical labels | Complete localized units; Canvas text follows density/fontScale; real data, units, and peak remain readable after scaling; card corners stay rounded |
| Track | Drawn inside a rounded card; the canvas paints no background; offline sketch; brand-green main line; start/end shapes plus labels; first display grows continuously along the path over 820 ms with endpoints and labels fading in, starting 120 ms after the chart; replay does not obscure the full track | Dedicated no-track empty state | Direction arrows; a canvas-painted square background covering the card corners; imply map tiles or navigation | Track scaling, replay, and endpoints do not regress; card corners stay rounded |
| Dialogs | Title, brief body, explicit actions; scroll body when too tall; Cancel left, confirmation right; destructive flows initially focus Cancel | Persistently updating scan list allowed; long English buttons may stack with Cancel above confirmation | Taller than the screen with unreachable actions; outside tap performs a destructive action or loses a selection | Complete or cancel on small screens/large fonts; default focus cannot trigger destruction |

## 9. Responsive and system behavior

- Baseline widths: 320, 360, and 411 dp; test at least one small-screen device and one common 1080 px device.
- Test font scales 1.0× and 1.3×; fixed heights must not conceal overflow.
- Landscape may use two columns or more whitespace rather than simply stretching large values. If landscape is not specifically redesigned, it must at least remain scrollable and operable.
- Chart axes, legends, and peaks use fontScale-aware text. At large fonts, reduce ticks, wrap legends, and reposition annotations rather than clipping units or real peaks.
- Track stroke widths and endpoint graphics scale with density only, not fontScale. Track text labels follow fontScale and empty states may wrap.
- Buttons, state markers, and touch targets never shrink to compensate for larger text. Minimum target size takes priority over fitting everything on one screen.
- Verify both Chinese and English. English must not depend on short Chinese-label widths.
- Two-line truncation is not a universal rule: critical errors and rules may wrap fully. A list title may ellipsize only if its detail exposes the full content.
- No horizontal scrolling for primary information, no locked view sizes, and no disabling system font scaling.
- Group permission behavior by purpose: BLE permissions for scanning/connection; precise location for GPS track and existing auxiliary detection; notifications for background status. Explain only affected capabilities rather than blocking unrelated actions.
- Handle safe areas separately on API 23 and API 30+. Without physical devices, use emulators/layout inspection for each API level; one device cannot establish all-version compliance.

## 10. Implementation and change control

1. Define semantic color, type, spacing, and radius resources before migrating screens. Do not scatter synonymous hex colors or pixel text sizes through XML/Java.
2. Reuse button, card, label, navigation, and empty-state components. Before adding a variant, update both language versions of this document.
3. UI refactors must not change BLE protocol, recording state machine, automatic thresholds, database semantics, export formats, permission purposes, or existing service behavior; notification moving-time semantics and background scanning/reconnection also remain unchanged.
4. Preserve existing resource IDs or provide an explicit mapping so visual work cannot disconnect data bindings.
5. Do not commit unrelated changes or overwrite existing uncommitted backup work.
6. Claim completion only after visual and functional verification; a successful build alone is not UI acceptance.
7. State acceptance, rejection, timeout, and recovery paths belong to UI acceptance. Implementers must first confirm existing service events/query capabilities and must not invent unapproved business actions.
8. Approval is the user's decision. Only after explicit user approval may a maintainer change the status to Approved; starting implementation does not authorize changing it. Material changes to interactions, defaults, terminology, or acceptance require a version increment and a dated entry in both revision logs describing reason and impact. Typo fixes may retain the version, but both languages still stay synchronized.

## 11. Acceptance checklist

### 11.1 Buttons

- [ ] At most one primary per action area; primary, secondary, destructive, and icon buttons have appropriate roles.
- [ ] Every actual hit rectangle is at least 48 × 48 dp, non-overlapping, and unclipped by ancestors.
- [ ] Enabled, pressed, selected, disabled, focused, and genuine loading states are distinguishable; selectors include focused and use activated/selected for selection.
- [ ] Labels are complete and specific in both languages; state changes preserve dimensions.
- [ ] Icon buttons have accurate accessible names; destructive consequences are clear.
- [ ] Button state comes only from business state, restores after recreation, and reconciles optimistic feedback on rejection/timeout/resume; loading never fabricates completion.
- [ ] Hiding a screen never stops service scanning, binding, reconnection, location, or recording.
- [ ] History rows and delete actions are independently clickable without target overlap; Paused and Recording are distinct.

### 11.2 Typography and content

- [ ] Size, weight, and line height use section 4 tokens; no arbitrary extra levels.
- [ ] Live speed is the primary visual focus; changing digits do not shift layout; unknown values show `--`.
- [ ] Values, units, precision, durations, and Chinese/Latin spacing follow the rules.
- [ ] Terminology is consistent; hints, empty states, errors, and confirmations include appropriate facts and next steps; permissions explain BLE/GPS/notifications separately.
- [ ] Notifications explicitly show moving time in compact format with non-modulo minutes, never elapsed time including pauses.
- [ ] Semantic 400/500/600 levels are distinguishable on target ROMs; the spec does not claim native Medium/Semibold everywhere.
- [ ] At 320 dp and 1.3× font scale, no critical clipping, horizontal overflow, or obscured action occurs.
- [ ] Loading, content, empty, and error states are mutually exclusive; no-track does not hide a real ride; large-font chart annotations do not overlap, and track geometry does not scale with text.
- [ ] Export distinguishes creation failure, no samples, and sharing failure; raw exceptions never enter user Toasts.

### 11.3 Overall design and functionality

- [ ] Icons, color, radius, spacing, charts, and tracks use shared tokens.
- [ ] State is not color-only; contrast meets section 2.2.
- [ ] Live, History, Statistics, Summary, Settings, dialogs, and notification copy are checked in Chinese and English.
- [ ] Tap, swipe, record, pause, finish, replay, export, delete, unbind, and permission flows show no functional regression.
- [ ] Safe areas and three-button/gesture navigation are checked on API 23, the API 29/30 boundary, and API 34 in portrait/landscape, with no duplicate insets.
- [ ] APK retains no network permission and no third-party UI runtime; icon licensing remains with the project.

## 12. References

- Material Design 3 — Buttons: https://m3.material.io/components/buttons/guidelines
- Material Design 3 — Typography: https://m3.material.io/styles/typography/type-scale-tokens
- Android — Make apps more accessible: https://developer.android.com/guide/topics/ui/accessibility/views/apps-views
- Android — Support different pixel densities: https://developer.android.com/training/multiscreen/screendensities
- Ant Design — Button guidelines: https://ant.design/docs/spec/buttons-cn
- Carbon Design System — Button usage: https://carbondesignsystem.com/components/button/usage
- Carbon Design System — Button style: https://carbondesignsystem.com/components/button/style
- Carbon Design System — Typography: https://carbondesignsystem.com/building-blocks/foundations/typography/overview
- Carbon Design System — Content: https://carbondesignsystem.com/guidelines/content/general
- Phosphor Icons: https://github.com/phosphor-icons/core
- Phosphor Icons MIT License: https://github.com/phosphor-icons/core/blob/main/LICENSE

---

## 13. Revision log

| Version | Date | Changes |
|---|---|---|
| 1.0 | 2026-12-02 | Initial principles, tokens, buttons, content, typography, components, and acceptance rules |
| 1.1 | 2026-12-03 | Defined Android resource mapping, live value/unit styles, font fallback/scaling; added state derivation, list rows, four content states, paused state, large-font chart/track behavior, and dialog rules |
| 1.2 | 2026-12-03 | Corrected notification moving-time and hidden-screen boundaries; added optimistic-state reconciliation, actual hit areas, API-tiered safe areas, font fallback, selector states, grouped permissions, local empty states, export error categories, and approval authority |
| 1.3 | 2026-12-03 | History entry becomes two bottom-aligned columns with distance promoted to `data.large`; charts and track move into rounded clipped cards with no canvas background, separated legend/axis labels, and a first-display reveal animation |
| 1.4 | 2026-12-03 | Curves gain moving-average smoothing and pixel-budget downsampling with thinner strokes; in-plot text annotations move to a fixed summary line below the chart |
| 1.5 | 2026-12-03 | Top speed becomes its own metric card without the data-source line; battery start/end stay in the chart summary instead of duplicating the peak |
| 1.6 | 2026-12-03 | Summary page merges modules to save space: metrics in one card, titles sharing rows with summaries, shorter chart/track, side-by-side export buttons, aiming for a single screen |
| 1.7 | 2026-12-03 | Added `motion.*` duration tokens to unify all animation; the track now grows continuously with endpoints fading in, removing the pop at the end; dropped the offline/no-map-tiles note from the track title |
| 1.8 | 2026-12-03 | Statistics bars grow one by one with values and dates fading in; stat cards stagger in; live speed and trip reserve the widest value width so changing digits never shift the unit or layout |
| 1.9 | 2026-12-03 | Statistics bars get their own 1100 ms duration and a gentler stagger; the replay line uses a monospaced font with padded numbers and a reserved minimum width so per-second updates no longer jitter |
| 2.0 | 2026-12-03 | Live status card unified: round state-tinted dot with a pulse only for transient states; redundant status prefix removed; battery on one line with reserved width; card padding aligned to 16 dp |
| 2.1 | 2026-12-03 | Battery stays hidden until the first valid reading and then fades in, instead of showing an abrupt `--` placeholder |
| 2.2 | 2026-12-03 | Live page hides speed/distance/time/GPS when there is no ride data and shows an idle state; the idle state offers a "Simulate data (debug)" entry so development works without the bike |
| 2.3 | 2026-12-03 | Simulation can be stopped; while running the status card reads "Simulated connection" and service status broadcasts are suppressed so the two never overwrite each other |
| 2.4 | 2026-12-03 | Start/finish buttons hide while nothing is connected or recording; the first screen shows only the waiting-for-connection state and idle hint |
| 2.5 | 2026-12-03 | The idle state gains a scan animation: a Phosphor bicycle icon with two out-of-phase rings expanding outward, running only in transient states and collapsing inward once on connect |
| 2.6 | 2026-12-03 | The idle animation grows to 216 dp and fills the remaining height; new app icon: brand-green background with a white Phosphor bicycle, adaptive with a monochrome layer |
| 2.7 | 2026-12-03 | Fixed the idle block sitting high because it shared weight with a spacer; the icon foreground now sits inside the 66 dp safe zone (60.5 × 36 dp, centred at 54,54) and legacy PNGs were shrunk to match |
| 2.8 | 2026-12-03 | Live speed sizing moved into code, stepping down the registered 72/64/56 sp ladder (`autoSizeTextType` is API 26+ and silently dead on minSdk 23); each step reserves the width of `888.8`, so the unit is never pushed off screen |
| 2.9 | 2026-12-03 | Idle from the first frame: the data area and action buttons default to GONE so `0.0 / 00:00:00` never flashes; the fallback elapsed tick reschedules before its guard so it no longer dies while idle; cancelling a bind now broadcasts the disconnect, so the live page cannot stay stuck on "connected"; `QUERY_STATE` replays the last status text; finishing a ride shows a short save confirmation |
| 3.0 | 2026-12-03 | Device-level pass: backup restore uses an API 23-safe non-finite check (`Double.isFinite` is API 24); history distance steps 20–28 sp and date/duration/average ellipsize instead of hard-clipping on narrow screens; summary grid labels and the replay line are single-line with end ellipsis; summary and settings pages get the version-tiered safe area; the auto-record switch gets `labelFor` so TalkBack reads its description; the status dot's breathing floor moves from 0.35 to 0.55 alpha for outdoor legibility |
| 3.1 | 2026-12-03 | Lint clean: telemetry broadcasts are package-scoped and the receiver is not exported; dynamic pulse text uses `%s` consistently to avoid int-through-`%s` type risk; declared the COARSE location permission required by Android 12+; documented the BLE/GPS permission guards. `lintDebug` now reports 0 errors |
| 3.2 | 2026-12-04 | Live connection state is expressed by an enlarged bicycle animation (280dp): scanning expands, connecting speeds up, connected collapses and rests; the top status card was removed and the specific status text moved beneath the animation; battery became a data-area metric card; reconnecting to a bound bike uses its own text to avoid “connecting” without a scanned device |

This document is the source of truth for C2 Monitor UI design. Keep both language versions synchronized when changing design constraints. Implementation must preserve the project's existing functional, safety, and offline boundaries.
