# Trosic lyrics: clean deletion and rebuild plan

**Status:** implementation underway; this is not a completion claim. The lyrics-only transport uses a BitChord-style OkHttp path. The shared lookup now performs bounded Binimum recording identification when that source is enabled, forwards the resulting ISRC, and shares TTML document downloads between lrc.red and Binimum; source search names are normalized before fan-out. The provider paths now include BitChord's lrc.red document/search flow, Unison host/format dispatch, LRCLIB exact-then-search behavior, and KuGou's LRC (not KRC) flow. These edits and added tests remain uncompiled and unrun because Java is unavailable in the workspace; other provider, parser, ranking/cache, app-build, and same-phone verification work remains outstanding.

## 1. Decision and scope

The user's same-phone, same-network comparison is sufficient evidence to treat this as a **Trosic-specific lyrics-path failure**: the compared reference apps return lyrics there, while Trosic does not. The rebuild therefore targets Trosic's lyrics implementation and integration. It does not start by blaming a provider, endpoint, network, TLS version, parser, or matching rule. The comparison identifies the app that needs replacement; it does not by itself identify which internal Trosic component is wrong.

The task is a clean replacement of `android/core/lyrics` production logic, not another patch to its existing provider implementations. Keep the existing app-facing entry points and stable provider preference keys during the replacement so the player, settings, cache store, and preview code are not needlessly rewritten. Replace the internals and tests behind that boundary. Do not retain old lookup/provider/parser code as a fallback after a replacement is accepted.

This plan intentionally does **not** promise a latency number, an 800 ms cache debounce, zero requests on every reopen, identical responses from two hosts, or any specific phone-side network status. Those claims are not needed to make a source-faithful rebuild and are not established by the cited code.

## 2. Source-of-truth rule

Use **BitChord as the primary port source for Kotlin provider implementations and their request/response handling**. Its lyric providers, transport wrapper, models, parsers, and repository are Kotlin, and it contains direct implementations for the configured Trosic providers except Trosic's Deezer catalogue wrapper. Use Sonora as a separately cited reference for overlapping matching/ranking/cache behavior and for its providers where BitChord has no matching implementation. Do not merge two different endpoint flows into a synthetic provider and call that a direct port.

Where the references disagree, select one implementation for production and record the choice. For the first lrc.red implementation, use **BitChord's `/search.json` plus validated `/s/{ISRC}.ttml` flow and `LrcRed.best` matcher**. Do not splice in Sonora's `/api/v1` response model or `lyricsUrl` flow. Sonora remains a comparison source, not a second half of the same lrc.red provider.

This is a source-selection decision, not a claim that BitChord is more correct than Sonora. Both apps are part of the user's working comparison. The reason to avoid a hybrid is to make every request and transformation traceable to one inspected implementation and test set.

## 3. Exact replacement boundary

### Replace all existing `android/core/lyrics` production logic

The current module contains the following production files; each is to be removed as old implementation and replaced with the fresh implementation described below:

| Existing file | Replacement responsibility |
|---|---|
| `Providers.kt` | Separate provider implementations for LRCLIB, NetEase, KuGou, Deezer wrapper, and Apple Music/Binimum. |
| `AdditionalProviders.kt` | Separate lrc.red, BetterLyrics, LyricsPlus, and Unison providers. |
| `Lookup.kt` | New lookup orchestration, provider selection, cancellation, result publication, and cache boundary. |
| `Cache.kt` | New cache model/serialization/expiry behavior, retaining the `LyricsCacheStore` seam only if its app caller still uses it. |
| `Models.kt` | New explicit query, result, line, word, attribution, provider preference, and outcome models compatible with the actual Trosic callers. |
| `Rank.kt` | New matching, quality eligibility, grading, ordering, and duplicate removal, with tests pinned to the chosen reference rules. |
| `Text.kt` | New normalization and text-match helpers used by the selected provider and ranking ports. |
| `Ttml.kt` | Fresh TTML port and tested conversion into the Trosic lyric model. |
| `Krc.kt` | Remove the old KRC implementation. It is replaced only if the selected KuGou implementation uses KRC; the selected BitChord KuGou path downloads LRC, so no KRC decode should be added to that provider by assumption. |
| `Lrc.kt` | Fresh LRC parser from the selected reference behavior, including only formats demonstrated by that implementation and its tests. |
| `Source.kt` | New provider interface and request boundary used by the replacement module. |

The exact replacement class/file layout can be chosen during implementation, but each provider must be independently testable and each parser or ranker must have a single implementation. No old provider method is kept merely because it already exists.

### Replace the old lyrics unit-test suite

Rewrite tests in `android/core/lyrics/src/test/...` as the replacement lands. The current suite includes provider, lookup, cache, parser, ranking/model, and fake-HTTP tests (`ProvidersTest`, `AdditionalProvidersTest`, `BinimumTest`, `LookupTest`, `CacheTest`, `TtmlTest`, `KrcTest`, `LyricsTest`, `SourceTest`, `FakeHttp`). Preserve useful edge cases by translating them into tests for the new contract; do not leave tests that only exercise deleted code or loosen assertions to make the port pass.

### Keep the real application boundary stable

- Keep `android/core/lyrics/build.gradle` as the module unless a dependency change is required by an inspected BitChord implementation. Record and test any dependency change rather than silently changing transport libraries.
- Keep the app's `Http` seam in `:core:deezer` and the `FileLyricsCacheStore` integration in `android/app/src/main/java/app/trosic/ui/Lyrics.kt`. The app now injects a lyrics-only OkHttp adapter into the providers while the Deezer API keeps its existing client. This ports BitChord's transport shape (6 s call timeout, 3 s connect timeout, JSON Accept header) without claiming that transport caused the phone failure or changed Deezer networking.
- Keep the externally consumed lyric types and signatures compatible where possible. Their actual consumers include `Lyrics.kt`, `LyricsAdapter.kt`, `DesignPlayer.kt`, `AmllLyricsScreen.kt`, `DesignScreens.kt`, `SettingsIndexScreen.kt`, `TrosicPreviewStore.kt`, and `MainActivity.kt`. If an unavoidable model change is needed for a reference feature, adapt it at this boundary and update every compile-time caller deliberately.
- Keep the configured provider keys stable: `lrc.red`, `Apple Music`, `BetterLyrics`, `LyricsPlus`, `Deezer`, `LRCLIB`, `NetEase`, `KuGou`, and `Unison` (`Models.kt:82-93`). A source key change is a settings/cache migration, not a cosmetic rename.
- Do not expand scope to Genius, translation, romanization, UI redesign, or unrelated media playback work in this rebuild.

## 4. Provider port manifest

The request construction, response parsing, failure behavior, and source-specific matching for each port must be copied from the cited implementation and tested against it. Do not invent shared request parameters or apply one provider's matching function to another provider unless the reference does so.

| Trosic source key | Primary implementation to port | Important boundary to preserve |
|---|---|---|
| `lrc.red` | BitChord `LrcRed.kt` | `/search.json?q=...`; validate candidate ISRC and recording metadata with `best`; fetch only the selected `/s/{ISRC}.ttml` document. The matcher checks title core, version words, credited artists, and duration tolerance (`LrcRed.kt:40-46, 73-119`). |
| `Apple Music` | BitChord `BiniLyrics.kt` | Port its identify/search and `lyricsFor` flow, including how its result is handed to lrc.red. Do not claim that Sonora's `/api/v1` response carries or supplies the same ISRC: Sonora's inspected `Match` fields do not include ISRC (`lrcred/mod.rs:94-114`). |
| `BetterLyrics` | BitChord `BetterLyrics.kt` | Keep its base and Portato request paths as separate explicit behavior; assert request and response parsing from the source. |
| `LyricsPlus` | BitChord `LyricsPlus.kt` | Port the actual host and response validation behavior. Do not promote a host-probe result or service availability observation into a guarantee about the user's device. |
| `Unison` | BitChord `Unison.kt` | Port the BitChord host and its response formats as written. Sonora uses a different Unison host (`unison/mod.rs:10-12`); do not claim the hosts are byte-identical or switch hosts without recording and testing that decision. |
| `LRCLIB` | BitChord `LrcLib.kt` | Preserve the exact-first request and its documented fallback behavior in that implementation. |
| `KuGou` | BitChord `KuGou.kt` | This selected implementation requests a song search, then lyric candidates, then downloads `fmt=lrc` and base64-decodes it (`KuGou.kt:50-100`). Do not attribute Sonora's KRC decode to BitChord: Sonora's `kugou/mod.rs:84-113, 238-254` is a distinct KRC path. |
| `NetEase` | Sonora `netease/mod.rs` | Port Sonora's own request sequence, parameters, and required `Referer` behavior; cover request construction and parsing in tests. |
| `Deezer` | Trosic's existing Deezer catalogue endpoint, rewritten behind the new provider interface | Neither selected reference is the source for this Trosic-specific endpoint. Keep it as an explicitly documented exception, use the current Deezer API seam, and assert parity against the existing behavior before deleting the old wrapper. Do not falsely label it a BitChord or Sonora port. |

**lrc.red flow choice:** BitChord and Sonora are intentionally not combined. Sonora's `lrcred/mod.rs:11, 30-69, 72-90, 128-162` uses `/api/v1`, metadata matching, optional retry without album, a `lyricsUrl`, and TTML parsing. BitChord's `LrcRed.kt:73-119` uses `/search.json` and its stricter `best` selection before constructing the document URL. This plan selects the latter as one complete flow.

**KuGou flow choice:** BitChord LRC is selected. Sonora KRC is not mixed into that provider. If a later product decision selects KRC instead, make that a separate, explicit provider/format decision with its own decoder tests; do not quietly infer KRC from a `KuGou` source name.

## 5. Shared model, lookup, rank, and cache behavior

1. **Model boundary first.** Inventory the fields actually read by Trosic UI and settings code before replacing the model. Represent every feature used by those callers, including line timing, word timing, background lanes, writers/attribution when displayed, provider identity, and playback position helpers. Do not copy an incomplete model and silently discard information.
2. **Provider interface and HTTP seam.** Make every provider use the same injectable request boundary so tests can assert method, URL, headers, response status, and body handling without network access. Keep production requests aligned with the selected reference. Do not add protocol pins or hand-set compression headers without source evidence and a specific tested need.
3. **Lookup behavior.** Port BitChord's repository behavior as one unit (provider ordering, concurrent jobs, ISRC identification, and cancellation semantics), or document a deliberate alternative before coding. Do not describe it as completion-order selection: BitChord starts jobs concurrently but `pick` awaits source results in configured sequence (`LyricsRepository.kt:155-212` and its `pick` implementation). If the Trosic UI needs progress events, adapt that behavior through its current lookup boundary and test lifecycle/cancellation; do not substitute Sonora's streaming semantics while claiming an exact BitChord port.
4. **Matching and ranking.** Keep provider candidate selection distinct from cross-provider ranking. Port the selected BitChord provider-specific matchers. For shared ranking, compare Sonora's documented behavior and tests, then select exact rules: Sonora filters eligibility, grades truncated/worded/synced/plain sheets, applies source priority before score among equal grades, and deduplicates (`lyrics/src/lib.rs:96-142, 172-214, 235-262`). Put every adopted rule in tests; do not describe these rules as BitChord behavior.
5. **Cache.** Preserve Trosic's user-visible cache contract and file-store integration, but create a new explicit serialized schema and migration path if the model or key changes. Sonora's cache is a reference for storing both hits and provider `answered` state (`mobile/src/lyrics/sheets.rs:13-25, 76-98, 125-160`); it does not establish an 800 ms debounce. Tests must separately cover a cached success, a prior provider failure, changed enabled sources, an expired/invalid entry, and persistence/reopen. State the expected network calls per case; never use an unconditional “second open is zero requests” assertion.

## 6. Build and verification sequence

### Phase A — freeze the real contract

- Record current public constructors, preference keys, cache behavior, and data fields consumed by the app before deleting implementation files.
- Capture the current passing test/build baseline and list the existing device-visible behaviors to preserve.
- Create a reference map for every provider function and parser, with repository path, symbol, and line range. No function enters the port without an identifiable source or an explicit Trosic-only exception.

### Phase B — establish reference-based tests first

- Add exact request-construction tests from the selected source implementations. Assert host, path, query parameters, required headers, and request sequence; avoid weak assertions such as merely checking that a URL contains `track=`.
- Use reference test fixtures where present. For gaps, add fixtures from a captured response whose provenance is recorded. Do not fabricate “live” responses or call hand-written simplified XML a real-provider fixture.
- Add focused tests for lrc.red `best` edge cases from BitChord's tests, TTML parsing against actual reference fixtures, KuGou LRC decoding, and any Sonora ranking rule explicitly selected for production.
- Add an app-boundary compatibility compile/test so the UI and settings continue consuming the intended stable types.

### Phase C — replace the implementation, not patch around it

- Add the new models and HTTP/provider boundary.
- Replace parsers and source-specific matchers with their selected reference implementations; run their tests before wiring lookup.
- Replace each configured provider with its manifest implementation and provider tests.
- Replace lookup, ranking, and cache as complete units; preserve cancellation, preference order, and migration behavior explicitly.
- Delete each old production file only when its replacement and tests are in place. At the end of this phase, remove all obsolete implementations and obsolete tests. There must not be two competing implementations selected by fallback or hidden feature flags.

### Phase D — verify Trosic end-to-end

- Run the module JVM unit tests, Android app compile, and relevant UI/unit tests.
- On the same phone and network used for the comparison, exercise each configured provider through Trosic using the same known tracks used in the working reference apps. Verify the provider was enabled and asked, its request/response was parsed, the candidate was accepted, and the lyric sheet reached the UI. This is a Trosic integration acceptance test, not a request to re-prove that the reference apps work.
- Include both a timed and plain response where available; verify playback highlighting and line/word timing against the returned fixture/result.
- Repeat cache checks with explicit state: first successful lookup, immediate reopen, prior failed provider, provider settings changed, and cache cleared. Record request counts for each case rather than asserting a universal zero-request rule.
- Recheck the existing Deezer source after replacement; it must keep working, since it is not supplied by either reference provider implementation.

## 7. Completion criteria

The rebuild is complete only when all of the following are true:

- Every configured Trosic source key has one implementation listed in the provider manifest; every implementation is either traceable to a selected BitChord/Sonora source or explicitly marked as Trosic-specific.
- Unit tests assert exact provider request construction and parse representative responses; matching and ranking tests cover the selected rules and wrong-recording cases.
- The old `android/core/lyrics` implementations are deleted rather than retained as shadow fallbacks, and no app-facing consumer is left uncompilable.
- Cache migration and the specified cache scenarios pass.
- Trosic returns and displays lyrics for the same-phone comparison tracks through each enabled provider, with no regression to the existing working Deezer path.
- The result is described as a successful replacement of Trosic's failing lyrics path. It is not described as proof of a specific historical root cause unless the rebuilt path's captured behavior establishes that cause.

## 8. Reference index

Line ranges refer to the checked-out reference files inspected for this plan; upstream links make the source directly checkable.

- **BitChord provider package:** [`shared/src/jvmSharedMain/kotlin/com/music/bitchord/data/lyrics/`](https://github.com/TeamBitChord/BitChord/tree/main/shared/src/jvmSharedMain/kotlin/com/music/bitchord/data/lyrics) — `LyricsRepository.kt`, `LyricsHttp.kt`, `LyricsQuery.kt`, `LyricLine.kt`, `ProviderLyrics.kt`, `LrcRed.kt`, `BiniLyrics.kt`, `BetterLyrics.kt`, `LyricsPlus.kt`, `Unison.kt`, `LrcLib.kt`, `KuGou.kt`. The lrc.red matching tests are in [`LrcRedTest.kt`](https://github.com/TeamBitChord/BitChord/blob/main/app/src/test/java/com/music/bitchord/LrcRedTest.kt).
- **Sonora source providers:** [`crates/lyric-sources/src/`](https://github.com/sonorahq/sonora/tree/main/crates/lyric-sources/src) — `lrcred/mod.rs`, `netease/mod.rs`, `kugou/mod.rs`, `unison/mod.rs`.
- **Sonora shared ranking/model behavior:** [`crates/lyrics/src/`](https://github.com/sonorahq/sonora/tree/main/crates/lyrics/src) — `lib.rs`, `lrc.rs`, `ttml.rs`, `shape.rs`.
- **Sonora lookup/cache behavior:** [`crates/logic/src/lyrics.rs`](https://github.com/sonorahq/sonora/blob/main/crates/logic/src/lyrics.rs), [`crates/mobile/src/lyrics.rs`](https://github.com/sonorahq/sonora/blob/main/crates/mobile/src/lyrics.rs), [`crates/mobile/src/lyrics/sheets.rs`](https://github.com/sonorahq/sonora/blob/main/crates/mobile/src/lyrics/sheets.rs), [`crates/storage/src/cache.rs`](https://github.com/sonorahq/sonora/blob/main/crates/storage/src/cache.rs).
- **Trosic integration boundary inspected:** `android/core/lyrics/src/main/java/app/trosic/core/lyrics/`, `android/app/src/main/java/app/trosic/MainActivity.kt:146-155`, `android/app/src/main/java/app/trosic/ui/Lyrics.kt:98-113`, and `android/core/lyrics/src/main/java/app/trosic/core/lyrics/Models.kt:64-93`.
