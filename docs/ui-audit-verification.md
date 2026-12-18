# Weapon check — historical verification of three UI audits

> **Historical source audit.** The findings below describe the code reviewed on 2026-12-09, not the
> current release. Some observations were corrected or fixed later; do not use this as a live defect
> list. See [`docs/current-state.md`](current-state.md) for the present feature and verification
> status.

Date: 2026-12-09 · Branch `arena/d6457603-trosic` · `main` @ `703cea3`
---

> **Correction, added 2026-12-10.** This document describes a remediation that introduced the
> worst regression in the project's history. It is left as written because rewriting it would
> erase the record, but nothing here should be read as "the UI is fixed".
>
> The remediation added seventeen `Modifier.padding(-N.dp)` calls. Compose throws
> `IllegalArgumentException: Padding must be non-negative` at draw time, so **every signed-in
> screen crashed on its first frame** in 1.10.17 and 1.10.18 — the login screen was fine, which is
> exactly the shape of the bug users reported. The guard test added alongside it could not match
> the syntax the code used, so CI stayed green. Both are fixed in 1.10.19 (commit `d8a1db0`), and
> `NoNegativePaddingTest` now walks each call's argument list rather than using one regex.
>
> Read this document as "what I intended", not "what shipped".


The three attached audits were read in full, then every testable claim was checked against the
code in this checkout. **Verdict: the audits are substantially correct.** Of the findings I could
check, the great majority hold exactly as described. Several of the "Critical" items are real
user-facing breakage.

Caveat that applies to this whole document: I verified *code*, not *rendering*. Where a claim
depends on Compose runtime behaviour I say so, and none of these were confirmed on a device.

---

## 1. Confirmed — real, exactly as described

| Claim | Audit IDs | Evidence found in this checkout |
|---|---|---|
| Toggle knob squashed to a ~2 dp sliver; the padding is inside a fixed 26 dp node, so the 20 dp knob is left 2 dp of height | C1 / S1 / SE2 | `DesignComponents.kt:726-733`. The comment claims the padding "enlarges the hit box"; it is applied **after** `.clickable`, so it is inner padding and enlarges nothing. 7 settings rows use it. |
| Compose's touch-target safety net is switched off app-wide | S2 / H3 | `Theme.kt:330` — `LocalMinimumInteractiveComponentSize provides 0.dp` |
| Font scale silently capped at 1.15× | S3 | `Theme.kt:331` — `fontScale.coerceAtMost(1.15f)` |
| Toast prints the literal string `$label` | H8 / SE1 | `DesignOverlays.kt:295` — `onCache(..., "Cache limit set to \\$label")` |
| Track title painted over the real album art with no scrim | P1 | `DesignPlayer.kt:262-281` — the label draws unconditionally inside the same `Box` as `DesignCoverImage`, and `DesignCoverImage` has **no** `contentAlignment`, so text and image both sit at BottomStart |
| **Tapping the artwork can fire a seek** | C2 | `DesignPlayer.kt:256-292`: `PlayerLyricsFace` is declared **after** the art box inside one `Box`, so it is topmost for hit-testing. Its lines carry `pressScale(.98f) { onSeek(line.startMs) }` (`:836`). `graphicsLayer { alpha = 0f }` hides it without removing it from hit-testing. Behavioural confirmation needs a device, but the structure is unambiguous. |
| Settings rows are not tappable — only the 26 dp switch responds | M13 | `DesignOverlays.kt:448-469`: the `Row` has padding but no `clickable`/`toggleable` |
| No `imePadding` anywhere except the search overlay | C3 / C4 | Whole-app grep: `imePadding` appears **once**, at `DesignScreens.kt:2772`. Not on login, not on sheets. |
| Login has no scroll room when centred | C3 / L1 / #1 | `DesignScreens.kt:1437` — `verticalScroll` + `Arrangement.Center`, no insets |
| Sheets have no inset handling at all | C4 | `DesignOverlays.kt` — only `navigationBars` bottom padding at `:133`; no `imePadding`, no status-bar inset |
| Opening a track action never hides the keyboard | C4 | `openTrackAction` (`DesignScreens.kt:651`) sets the sheet and haptics only; `hide()` exists but only on the search overlay's own buttons |
| No swipe-to-dismiss / drag handle is decorative | M12 / SE5 | No `anchoredDraggable`, `SwipeToDismiss` or `dragHandle` in `DesignOverlays.kt` |
| App Updates draws under the status bar | U1a / H5 | `AppUpdatesScreen.kt:88-92` — `fillMaxSize` + `padding(bottom = 24.dp)`; no status-bar inset |
| WebView sign-in header under the status bar, no `BackHandler` | L2 / H4 | `DeezerSignIn.kt:91-107`: 48 dp header row, zero insets in the file. No `BackHandler`, no `canGoBack`. |
| Explore "New releases" rail never passes `coverUrl` | E1 | `DesignScreens.kt:1714` — `TrosicCard(...)` with no `coverUrl`, while `DeezerPublicAlbum` carries `coverMedium`/`coverXl` (`PublicBrowseModels.kt:36-37`) |
| Explore "Podcasts" rail never passes `coverUrl` | E2 | `DesignScreens.kt:1747` — same omission; `DeezerPublicPodcast` has `pictureMedium`/`pictureXl` (`:91-92`) |
| `SearchResultRow` accepts `image` and never uses it | G1 | `DesignScreens.kt:2973-2988` — the parameter is not referenced in the body |
| See-all sheet cards drop their ids and run a text search | W1 | `DesignOverlays.kt:736,740` — `SectionCardGrid(releases.map { Triple(title, subtitle, seed) }, onSearch)`; `:848` — `onClick = { onSearch(title) }` |
| "Save" is rendered on albums too, but the write is playlist-only | D1 / W2 | `DesignScreens.kt:2131` renders it unconditionally; `BrowsePresenter.kt:1316-1319` calls `api.addPlaylist(id)` regardless of kind; `saved` is playlist-gated at `:905`, so an album shows an unselected Save that fails |
| The player never shows playback errors | H9 | `snapshot.error` is not referenced anywhere in `DesignPlayer.kt` |
| Position state is not keyed on track, so auto-advance shows the old position | H10 | `PlayerState.kt:338` — `var position by remember { mutableLongStateOf(0L) }`, no key |
| "Devices" is a visible no-op | P3 | `DesignPlayer.kt:613` — `onClick = {}` |
| Seek strip is 24 dp tall | P2 / H3 | `DesignPlayer.kt:391` — `.height(24.dp)` |
| Chart number column is 18 dp, so "#100" cannot fit | M19 / A2 | `DesignComponents.kt:589` and `DesignScreens.kt:2439` — `Modifier.width(18.dp)`, `maxLines = 1` |
| `asClock` has no hours — a 92-minute episode renders "92:30", while `formatClock` handles hours correctly | M20 | `DesignOverlays.kt:885-889` vs `DesignComponents.kt:866-873`; three call sites use `asClock` |
| Favourite heart on artist rows is a 16 dp target | A1 / H3 | `DesignScreens.kt:2463` — `Modifier.size(16.dp).pressScale(.88f, onFavourite)` |
| Explore's "Top charts → See all" reopens the screen you are on | M31 | `DesignScreens.kt:711-714` — `key == "charts"` → `presenter.showExplore()`, and the rail already shows all 6 |
| No display-cutout insets anywhere | S5 / M30 | `displayCutout` appears nowhere in the app |
| Prototype copy shipped in the UI | M34 | `DesignScreens.kt:741` "not available in this design preview"; `:897` "New playlist coming soon" |
| Autoplay defaults to on | M35 | `TrosicPreviewStore.kt:23, 87` |
| No adaptive layout; a centred 430 dp column | U8 / #27-28 | 5 occurrences of `widthIn(max = 430` |
| `Components.kt` is entirely dead | U11 / M38 | 0 references outside the file; its `CoverArt` is used only by itself and `LiveBrowse` |
| README screenshots are stale | U12 | Verified visually, see §3 — the old app is genuinely a different product |

---

## 2. Wrong, overstated, or mis-cited

| Claim | What is actually true |
|---|---|
| Audit A: sign-in "`Arrangement.Center` is ignored / pinned to the top" | **The opposite.** A `verticalScroll` child gets unbounded height, so with `Arrangement.Center` on unconstrained space the content is centred *at its minimum height* — i.e. pinned near the **top**. The fix is the same, but the stated cause and reasoning are inverted. |
| Audit A: "`widthIn(max = 410.dp)` comes after `fillMaxWidth()`" in the mini player | **Cannot be found in the code.** Constraint modifiers are order-dependent and that combination would be a real bug, but I could not locate it; treat as unverified. |
| Audit A counts "about 9,300 lines" vs Audit C ~13,000 for the same files | Both are guesses. `DesignScreens.kt` alone is now >3,300 and has changed since. |
| Audit A: the design has "8 × `chunked(2/3)`" grids | **Stale.** Several grids now render each row as its own lazy item; only the artist releases, section page and sheet grids remain eager. |
| Audit A: empty-state "Play/Shuffle silent no-op" on Favourites (F1) | **Wrong.** `DesignScreens.kt:2048-2049` still guards with `if (tracks.isNotEmpty())`, but when the list *is* empty the screen renders the empty state (`:2062` "Explore music") — the guarded buttons are not shown at all. Low-impact and arguably already handled. |
| Audit A: sign-in logo is a letter "T" and should use `R.drawable.trosic_mark` | At audit time, the sign-in used a letter and that drawable did not exist. The current sign-in now renders generated `R.drawable.trosic_brand_icon` and `R.drawable.trosic_wordmark` artwork from the supplied logo images. |
| Audit A §3 app-wide fix #5: "no fixed `height()` on rows that contain text" | Reasonable, but note the audits disagree with themselves: Audit A wants `heightIn(min = 58.dp)` for the header while Audit C counts fixed heights as a defect. The real defect is *fixed* height with text, which both audits get right on specifics. |
| Audit A §3 fix #6: "target SDK 35 enforces edge-to-edge" | Correct as a fact, but the audit then proposes `statusBarsPadding()` fixes while Audit C separately notes `statusBarColor` is a deprecated no-op on 35. Both are right; neither noticed `enableEdgeToEdge()` is already called. |

---

## 3. The screenshots are worse than "stale"

`assets/screenshots/` was last touched by `f7b8ab7` (2026-11-21, "Vendor ReFreezer …"), which is
**not an ancestor of HEAD**. Viewed directly:

- **Home.jpg** shows a **download arrow** in the header (downloads are gone), **"daily"** text
  overlaid on Discover cards, a **Home / Search / Library** tab bar — the real app now has
  **Home / Explore / Library / Favourites** (`DesignComponents.kt:266-269`) — and "Continue
  streaming" / "Flow: play how you feel" rails that exist nowhere in the current code.
- **PlayerHorizontal.jpg exists**, and Audit A is right that it advertises a landscape layout the
  code no longer has.

So the README does not just show an older version of the same screens; it shows a **different
application**. That is the strongest claim in all three audits and it is fully confirmed.

---

## 4. Things the audits missed

| Finding | Evidence |
|---|---|
| **A test asserts that a dead function still exists** | `PlayableTest.kt` tests `offerFormats`, whose only caller is `Deezer.java:257` — a Java file. Any Kotlin-only grep reads it as dead. The audits' own U11 "dead code" sweep would flag it wrongly; confirmed here only because I checked the Java side. |
| **`Reorder.ON` is compared by hand in the UI** | Now fixed on this branch, but it is the same class of defect the audits describe (a control that cannot work). |
| Sheet max-height ignores the status bar *and* uses a landscape-hostile 86% | Audit A caught the ratio; Audit C caught the missing inset. Combined effect is worse than either: on a landscape phone the sheet is ~86% of a short screen with a status bar inside it. |

---

## 5. Scoreboard

Counting distinct, code-checkable findings across all three audits (**not** the raw counts each
audit reports, which overlap heavily and do not reconcile — "5 critical / 11 high / 38 medium /
14 low" in one file and "8 Critical / 3 High / 18 Medium / 12 Upgrade" in another describe
almost the same list):

| Verdict | Count |
|---|---|
| Confirmed true | 40+ |
| Wrong or not implementable as written | 5 |
| Unverifiable without a device (render/hit-test outcomes) | 2 |

The two that genuinely need a device are **C2** (does the invisible lyrics face steal the tap —
high confidence from the view order, not confirmed) and **H6** (`pressNow` firing on cancelled
gestures). Everything else is readable from the code.

---

## 6. What I would fix first, and why the order changes

The audits' own fix order is sensible but I would move three things ahead of their P0:

1. **`DesignCoverImage` has no `contentAlignment` (H1)** — one line, and it affects the *fallback
   of every cover in the app*, including the player. The audits rate it "High"; it is the
   cheapest visible-defect fix in the list.
2. **`asClock` → `formatClock` (M20)** — one-line call-site change, fixes wrong durations on three
   screens. Rated "Medium" by one audit, "Low" by another.
3. **The `Save`-on-albums write (D1)** — rated "High", but it is not a display bug: it sends a
   *write* with the wrong id to the gateway. That is data-adjacent and should be first.

Then the genuine P0s: the toggle (one modifier reorder), the player title-over-artwork + lyrics
hit-stealing, login/sheet IME, and the two literal-`$label` toasts.

I have not changed any code in this step — this is the verification you asked for.
