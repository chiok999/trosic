# sonora Deezer Pipeline — Complete Protocol Map & Native Kotlin Port

> **Reference, not a work list.** Written against an older tree; several sections now describe
> code that exists. See [`README.md`](./README.md) for what is implemented, what is still open, and
> which of these sections matches a current module. The protocol detail — handshake, `get_url`,
> `BF_CBC_STRIPE` decryption, wire parsing — is the part worth reading closely.


**Source scraped:** `github.com/sonorahq/sonora` @ `acb5952` (Rust desktop client, GPL).
**Scope:** every endpoint, secret, handshake, constant, data category and resilience rule sonora
uses to talk to real Deezer — each one followed by a ready-to-paste native Kotlin implementation
for an Android app (OkHttp + coroutines + org.json + media3).
**All file:line references** point into `crates/music/src/` of the sonora repo.

---

## 1. The big picture

sonora talks to **five** Deezer hosts. The catalog comes from the public REST API; everything
signed-in (library, playlists, stream URLs) comes from the web gateway that the browser player
itself uses; audio comes from the CDN after a `get_url` call.

```
                       ┌──────────────────────────────────────────────────┐
                       │  ARL cookie (from browser sign-in)               │
                       └──────────────┬───────────────────────────────────┘
                                      │ 1. deezer.ping          → sid cookie
                                      │ 2. deezer.getUserData   → checkForm token
                                      │                           license_token
                                      │                           USER profile + plan
                                      ▼
        ┌──────────────────── www.deezer.com/ajax/gw-light.php ────────────────────┐
        │  (account-scoped JSON-RPC: library, playlists, favorites, page.get,      │
        │   song.getData → TRACK_TOKEN, radio.getUserRadio → Flow, ...)            │
        └───────┬──────────────────────────────────────────────┬───────────────────┘
                │ song.getData → TRACK_TOKEN                    │ page.get (home/channels)
                ▼                                              ▼
   media.deezer.com/v1/get_url                        api.deezer.com (public REST:
   {license_token, track_tokens} →                       search, artist, album, radio)
   signed CDN URL (BF_CBC_STRIPE)
                │
                ▼
   cdns-*.dzcdn.net / ecdns-*.dzcdn.net      ← GET with Range; body is Blowfish-striped
                │
                ▼
   decrypt BF_CBC_STRIPE on the fly  →  plaintext FLAC/MP3 bytes → decoder
```

Side hosts, used only for playlist-cover editing: `auth.deezer.com` (ARL → short-lived JWT),
`upload.deezer.com` (JPEG upload), `pipe.deezer.com` (GraphQL mutation).

The cardinal rule sonora proves: **the player never sees a URL it must route**. The app fetches
the CDN stream itself, decrypts it as bytes arrive, and hands the decoder plaintext. (How that
translates to media3 is §8.2.)

---

## 2. Endpoints — the complete list

| # | Constant | URL | Auth | Purpose | sonora ref |
|---|----------|-----|------|---------|------------|
| 1 | `GATEWAY` | `https://www.deezer.com/ajax/gw-light.php` | `arl` + `sid` cookies + `checkForm` api_token | ALL account-scoped calls (JSON in, JSON out) | client.rs:27 |
| 2 | `PUBLIC` | `https://api.deezer.com` | none | Public catalog: search, artist, album, radio | client.rs:28 |
| 3 | `MEDIA` | `https://media.deezer.com/v1/get_url` | `license_token` in body | Exchange TRACK_TOKEN → signed CDN stream URL | client.rs:29 |
| 4 | `ARL_LOGIN` | `https://auth.deezer.com/login/arl?jo=p&rto=c&i=c` | `arl` cookie | Mint short-lived JWT for newer hosts | client.rs:33 |
| 5 | `PICTURE_UPLOAD` | `https://upload.deezer.com/v2/playlist/picture` | JWT bearer | Upload playlist-cover JPEG | client.rs:35 |
| 6 | `PIPE` | `https://pipe.deezer.com/api` | JWT bearer | GraphQL mutation `updatePlaylist` (cover set/reset) | client.rs:37 |
| 7 | CDN | `https://<cdns|ecdns>-*.dzcdn.net/...` (signed, from get_url) | signed URL | The audio bytes themselves | playback.rs:131 |
| 8 | `WEB_PLAYER` | `https://www.deezer.com/en/channels/explore/` | none | Scrape page → find `app-web` bundle → extract master stream secret | decrypt.rs:21 |
| 9 | Covers | `https://cdn-images.dzcdn.net/images/{kind}/{md5}/{size}x{size}-000000-80-0-0.jpg` | none | Every cover/artwork in the app | wire.rs:109 |
| 10 | Sign-in page | `https://www.deezer.com/login` | — | Webview cookie capture (proof cookie: `arl`) | mod.rs:31-37 |

Gateway URL template (exact query string):
```
https://www.deezer.com/ajax/gw-light.php?method={METHOD}&input=3&api_version=1.0&api_token={checkForm}&cid={nanos}
```

---

## 3. Secrets & constants — everything sonora knows

### 3.1 Crypto secrets

| Secret | Value / shape | Use | ref |
|--------|---------------|-----|-----|
| **Master stream secret** | 16 bytes. Extracted at runtime from the web player's `app-web` JS bundle; validated against MD5 `7ebf40da848f4a0fb3cc56ddbe6c2d09`. Last-known fallback: ASCII **`g4el58wc0zvf9na1`** | Per-track Blowfish key derivation | decrypt.rs:24-28 |
| **Track key** | `key[i] = md5hex(trackId)[i] ^ md5hex(trackId)[i+16] ^ secret[i]`, 16 bytes | Blowfish key for one track's stripes | decrypt.rs:35-46 |
| **Blowfish IV** | fixed 8 bytes `00 01 02 03 04 05 06 07` | Every encrypted stripe resets CBC from this IV | decrypt.rs:18 |
| **Stripe geometry** | `BLOCK = 2048`; **every 3rd block** (index 0, 3, 6, …) is encrypted `Blowfish/CBC/NoPadding`; a partial tail block (< 2048) is never encrypted | Wire format `BF_CBC_STRIPE` | decrypt.rs:12-15, 63-73 |
| **ARL** | ~192-char hex cookie (`>= 32` hex chars to validate). The user's own session proof — fetched from a browser/webview, never invented | Everything account-scoped | auth.rs:51-53 |

### 3.2 Tokens bound into the session

| Token | Comes from | Goes into | Lifetime |
|-------|-----------|-----------|----------|
| `sid` | `results.SESSION` of `deezer.ping` | `Cookie: sid=…` on every later gateway call | Session |
| `checkForm` | `results.checkForm` of `deezer.getUserData` | `api_token=` query param of every later gateway call | Hours; a stale one is answered with an error → refresh + retry once (client.rs:542-553) |
| `license_token` | `results.USER.OPTIONS.license_token` of `deezer.getUserData` | Body of `get_url` | Refreshed with checkForm |
| `jwt` | `POST auth.deezer.com/login/arl` with the arl cookie | Bearer for upload.deezer.com + pipe.deezer.com | Minutes; mint fresh per use (client.rs:453-455) |

### 3.3 Formats, qualities, plans

| Constant | Value | ref |
|----------|-------|-----|
| `FORMATS` (best-first ladder) | `["FLAC_24", "FLAC", "MP3_320", "MP3_128"]` | client.rs:52 |
| `UPLOAD_FORMAT` | `"MP3_MISC"` — used alone when track id is negative (user uploads) | client.rs:85, playback get_url branch |
| `QUALITIES` | HiRes = FLAC 24bit/192kHz · Lossless = FLAC 16/44.1 · High = MP3 320 · Normal = MP3 128 | client.rs:55-82 |
| Plan detection (from `USER.OPTIONS`) | `web_lossless`/`mobile_lossless` true → FLAC allowed (FLAC_24 too — Deezer has no hi-res flag); `web_hq`/`mobile_hq` true → MP3_320; missing key = "covered" | client.rs:1746-1759 |
| get_url cipher string | `"BF_CBC_STRIPE"` (mandatory — the CDN always serves striped) | client.rs:1039 |

### 3.4 Rate limits, retries, page sizes

| Constant | Value | Why | ref |
|----------|-------|-----|-----|
| `PACE` | **110 ms** between public API calls | api.deezer.com allows 50 calls / 5 s per IP | client.rs:141 |
| `RETRIES` / `BACKOFF` | 3 retries, 1 s doubling wait | On quota/busy refusals only | client.rs:145-146 |
| `QUOTA_ERROR` / `SERVICE_BUSY` | code **4** / code **700** in `error` (or HTTP 429) → retryable "Busy" | client.rs:152-153 |
| `LIBRARY_PAGE` | 2000 | One page fetches the whole library (favorites, playlist tracks) | client.rs:88 |
| `DISCOGRAPHY` | 1000 | Artist page album limit | client.rs:92 |
| `TOP_SONGS` | 100 | `/artist/{id}/top` limit | client.rs:94 |
| `WHOLE_RELEASES` / `RELEASE_SONGS` | 100 / 1000 | Discography pages for artist-queue building | client.rs:96-97 |
| `FLOW_ROUNDS` | 4 | Concurrent `radio.getUserRadio` calls (~1 dozen tracks each), deduped | client.rs:136 |
| `NUMBERING_WAIT` | 5 s | Max wait for `song.getListByAlbum` disc numbers before opening without them | client.rs:149 |
| `PORTRAIT_LIMIT` / `SIMILAR_ARTISTS` / `SIMILAR_RELEASES` | 24 / 6 / 2 | Suggestion rails | client.rs:99-103 |
| User-Agent (API calls) | `Mozilla/5.0 (X11; Linux x86_64; rv:142.0) Gecko/20100101 Firefox/142.0` | Anti-bot: browser-like UA required | client.rs:279 |
| User-Agent (webview sign-in) | Safari string matching the actual webview engine — Deezer's anti-bot rejects mismatched UA | mod.rs:37 |

---

## 4. The handshake — arl cookie to playing session

Sequence (client.rs:250-267 `connect`):

```
1. (optional) set familyUserId cookie          → remember_member(profile)
2. GET  gw-light.php?method=deezer.ping        → results.SESSION      = sid
3. gw   deezer.getUserData  (api_token="")     → checkForm, USER.OPTIONS.license_token,
                                                 USER (profile), plan flags, MULTI_ACCOUNT
   → USER.USER_ID == "0"  ⇒  arl refused/expired
4. (family) deezer.getChildAccounts → user.loginMulti {account_id}
            → deezer.userAutolog → refresh() → verify the user id actually changed
5. scrape web-player bundle → master stream secret (fallback g4el58wc0zvf9na1)
```

### 4.1 ARL validation (auth.rs:30-53)

The user pastes a full `Cookie:` header, an `arl=…` pair, or the bare token. Valid = at least 32
ASCII hex characters. Family profile id is stored next to it.

```kotlin
object DeezerAuth {
    private val HEX = Regex("^[0-9a-fA-F]+$")

    /** Extracts the arl from what the user pasted; refuses anything without one. */
    fun arl(input: String): String {
        for (pair in input.trim().split(';')) {
            val (name, value) = pair.trim().split('=', limit = 2).let {
                if (it.size == 2) it[0].trim() to it[1].trim() else continue
            }
            if (name == "arl" && valid(value)) return value
            if (name == "arl") throw DeezerError("the arl cookie does not look like one")
        }
        if (valid(input.trim())) return input.trim()
        throw DeezerError("the cookies carry no arl; sign in to deezer.com first")
    }

    fun valid(value: String) = value.length >= 32 && value.all { it.isHexDigit() }
}
```

### 4.2 The session object (client.rs:168-203)

Cookie header is rebuilt by hand on every gateway call: `arl` first, then `sid`, then every
other cookie the gateway ever set (including `familyUserId` for family plans).

```kotlin
class DeezerSession(initialArl: String) {
    var arl: String = initialArl; internal set
    var sid: String = ""
    var apiToken: String = ""      // checkForm
    var licenseToken: String = ""
    var profile: UserProfile = UserProfile.NONE
    var planIndex: Int = 0         // 0 = every format; see §7.2
    val jar = sortedMapOf<String, String>()   // familyUserId + whatever else Deezer sets

    fun cookieHeader(): String = buildString {
        append("arl=").append(arl)
        if (sid.isNotEmpty()) append("; sid=").append(sid)
        for ((name, value) in jar) append("; ").append(name).append('=').append(value)
    }
}
```

### 4.3 Cookie adoption — the part everyone gets wrong (client.rs:599-668)

After **every** gateway answer, parse all `Set-Cookie` headers:
- `arl` → validate; **if it changed, persist the new one** (Deezer rotates arls mid-session —
  clients that ignore this get logged out in hours)
- `sid` → store unless expired (`value == "deleted"`, empty, or `Max-Age=0/-…`)
- anything else → into the jar (or removed when expired)

```kotlin
/** Call after every gateway response. Returns true when the arl rotated (persist it). */
fun adoptCookies(session: DeezerSession, setCookies: List<String>): Boolean {
    var arlRotated = false
    for (raw in setCookies) {
        val first = raw.substringBefore(';')
        val (name, value) = first.split('=', limit = 2).map { it.trim() }
        val expired = value.isEmpty() || value == "deleted" ||
            raw.split(';').any { it.trim().lowercase().let { a ->
                a.startsWith("max-age=") && a.substringAfter('=').firstOrNull() in "0-"
            } }
        when (name) {
            "arl" -> runCatching { DeezerAuth.arl(value) }.getOrNull()?.let { newArl ->
                if (newArl != session.arl) { session.arl = newArl; arlRotated = true }
            }
            "sid" -> if (!expired) session.sid = value
            else -> if (expired) session.jar.remove(name) else session.jar[name] = value
        }
    }
    return arlRotated
}
```

### 4.4 Ping, refresh, family switch

```kotlin
class DeezerClient(private val http: OkHttpClient, val session: DeezerSession) {

    /** 1. deezer.ping → sid. Without it every authenticated call fails CSRF. */
    suspend fun ping() {
        val url = "$GATEWAY?method=deezer.ping&input=3&api_version=1.0&api_token="
        val answer = http.get(url) { header("Cookie", session.cookieHeader()) }
            .body<JsonObject>()
        adoptCookies(session, responseSetCookies(answer))    // §4.3 — every answer
        session.sid = wire.text(answer.obj("results"), "SESSION") ?: ""
    }

    /** 2. deezer.getUserData → checkForm + license_token + profile + plan. */
    suspend fun refresh() {
        val results = gwRaw("deezer.getUserData", apiToken = "", body = JsonObject(emptyMap()))
        val user = results.obj("USER")
        session.profile = wire.profile(user)
        session.apiToken = wire.text(results, "checkForm") ?: ""
        session.licenseToken = wire.text(user.obj("OPTIONS"), "license_token") ?: ""
        session.planIndex = plan(user.obj("OPTIONS"))
    }

    /** Family: list loggable profiles. */
    suspend fun profiles(): List<AccountChoice> {
        val results = gw("deezer.getChildAccounts", JsonObject(emptyMap()))
        val members = results.arr() ?: results.obj("data").arr() ?: emptyList()
        val picked = members.filter { truthy(it.obj("EXTRA_FAMILY"), "IS_LOGGABLE_AS") }
            .mapNotNull(::familyProfile)
        return if (picked.none { it.id == session.profile.id })
            listOf(AccountChoice(session.profile.id, session.profile.name)) + picked else picked
    }

    /** Family: switch the whole session to profile [id], the way the web player does. */
    suspend fun switchTo(id: String) {
        if (session.profile.id == id) return
        gw("user.loginMulti", obj("account_id" to id.toLongOrNull() ?: id))
        session.jar["familyUserId"] = id
        runCatching { gw("deezer.userAutolog", JsonObject(emptyMap())) }
        refresh()
        check(session.profile.id == id) { "deezer still answers as ${session.profile.id}" }
    }
}
```

---

## 5. Gateway client (`gw-light.php`) — call shape and error semantics

Exact call (client.rs:560-592):

- `POST https://www.deezer.com/ajax/gw-light.php?method={M}&input=3&api_version=1.0&api_token={checkForm}&cid={System.nanoTime() subsec nanos}`
- Headers: `Cookie: <session.cookieHeader()>`, `Content-Type: text/plain;charset=UTF-8`
  (**text/plain, not application/json** — the browser sends it that way)
- Body: the JSON payload, stringified
- **The gateway answers HTTP 200 to almost everything.** Success/failure is decided by the
  `error` field: non-empty `error` object or non-empty `error` array = failure.
- Success payload is under `results`.
- **One retry with a fresh token**: if the call fails, `deezer.getUserData` again and retry once
  with the new `checkForm` — that is what an expired token looks like (client.rs:542-553).

```kotlin
suspend fun gw(method: String, body: JsonObject): JsonObject {
    val first = runCatching { gwRaw(method, session.apiToken, body) }
    if (first.isSuccess) return first.getOrThrow()
    runCatching { refresh() }                                  // maybe checkForm expired
    return runCatching { gwRaw(method, session.apiToken, body) }
        .getOrElse { throw first.exceptionOrNull()!! }         // keep the original error
}

private suspend fun gwRaw(method: String, apiToken: String, body: JsonObject): JsonObject {
    val cid = System.nanoTime().rem(1_000_000_000L)
    val url = "$GATEWAY?method=${enc(method)}&input=3&api_version=1.0" +
              "&api_token=${enc(apiToken)}&cid=$cid"
    val response = http.newCall(
        Request.Builder().url(url)
            .header("Cookie", session.cookieHeader())
            .header("Content-Type", "text/plain;charset=UTF-8")
            .post(body.toString().toRequestBody("text/plain;charset=UTF-8".toMediaType()))
            .build()
    ).await()
    adoptSetCookies(response.headers)          // §4.3 — every answer, no exceptions
    val json = response.body.string().let { JsonParser.parseString(it).obj() }
    json.get("error")?.takeIf { (it.isJsonObject && it.obj().size() > 0) ||
                                (it.isJsonArray && it.arr().size() > 0) }
        ?.let { throw DeezerError("deezer $method refused: $it") }
    return json.obj("results") ?: JsonObject(emptyMap())
}
```

Gateway methods sonora actually calls (complete inventory — this is your feature checklist):

| Method | Payload | Returns | Used for |
|--------|---------|---------|----------|
| `deezer.ping` | — | `results.SESSION` | sid cookie (§4.2) |
| `deezer.getUserData` | `{}` | `checkForm`, `USER{USER_ID,BLOG_NAME,USER_PICTURE,OPTIONS{license_token,web_lossless,mobile_lossless,web_hq,mobile_hq},MULTI_ACCOUNT{ENABLED}}` | tokens + profile + plan |
| `deezer.getChildAccounts` | `{}` | members with `USER_ID`,`BLOG_NAME`,`EXTRA_FAMILY{IS_LOGGABLE_AS,CAPTION}` | family profile picker |
| `user.loginMulti` | `{account_id}` | — | switch family profile |
| `deezer.userAutolog` | `{}` | — | re-login after switch (best effort) |
| `song.getData` | `{SNG_ID}` | full track + `TRACK_TOKEN` + `GAIN` + `FALLBACK` (region-locked substitute) | track page + playback |
| `song.getListByAlbum` | `{ALB_ID, NB:1000}` | track list with `DISK_NUMBER`/`track_position` | album disc numbering |
| `album.getDiscography` | `{art_id, discography_mode:"all", filter_role_id:[0], nb:100, nb_songs:1000, start}` | releases with embedded `SONGS.data` + `RANK_SNG` | artist full queue |
| `deezer.pageProfile` | `{user_id, tab:"playlists"\|"albums"\|"artists", nb:2000}` | `TAB[tab].data[]` | library (incl. **private** items the public API hides) |
| `favorite_song.getList` | `{user_id, start:0, nb:2000}` | `data[]` | loved tracks |
| `favorite_song.add` / `favorite_song.remove` | `{SNG_ID}` | — | love/unlove track |
| `album.addFavorite` / `album.deleteFavorite` | `{ALB_ID}` | — | save album |
| `artist.addFavorite` / `artist.deleteFavorite` | `{ART_ID}` | — | follow artist |
| `playlist.create` | `{title, status:0, description:"", songs:[]}` | id / `PLAYLIST_ID` | create playlist |
| `playlist.update` | `{playlist_id, title}` | — | rename |
| `playlist.delete` | `{playlist_id}` | — | delete |
| `playlist.addSongs` / `playlist.deleteSongs` | `{playlist_id, songs:[[track_id, 0]]}` | — | add/remove track |
| `deezer.pagePlaylist` | `{playlist_id, start:0, nb:2000, lang:"en", tab:0, tags:true, header:true}` | `DATA` + `SONGS.data` | playlist page (**sees private playlists**, unlike public API) |
| `deezer.pageSmartTracklist` | `{SMARTTRACKLIST_ID, start:0, nb:2000}` | `DATA` + `SONGS.data` | daily mixes / discovery |
| `radio.getUserRadio` | `{user_id, config_id:"default"\|"chill"\|…}` | `data[]` tracks | **Flow** (call 4× concurrently, dedupe) |
| `song.getSearchTrackMix` | `{SNG_ID, start:0, nb:25}` | `data[]` | track radio |
| `page.get` | `{PAGE:"home"\|"channels/explore"\|"channels/{genre}", VERSION:"2.5", SUPPORT, LANG:"en"}` | `sections[]` | home feed + genre/channel pages |
| `deezer.getUserData` (again) | `{}` | fresh tokens | on any stale-token failure |

---

## 6. Public REST client (`api.deezer.com`) — pacing and busy-retry

Exact behavior (client.rs:655-739):

- `GET https://api.deezer.com{path}` — no auth at all.
- Global pace: **one call every 110 ms**, enforced with a "next slot" timestamp every call
  advances; a refusal pushes the slot out so queued calls wait too.
- Retryable failures ("Busy"): JSON `error.code == 4` (quota) or `== 700` (busy), or HTTP 429.
  Retry with 1 s → 2 s → 4 s backoff; give up after 3.
- Any other `error` object = fatal.

```kotlin
class PacedPublicApi(private val http: OkHttpClient) {
    private val slot = Mutex(System.currentTimeMillis())
    private suspend fun <T> paced(block: suspend () -> T): T {
        val wait = slot.withLock { next ->
            val at = maxOf(next, System.currentTimeMillis())
            slot.withLock { /* store */ next = at + PACE_MS }; at - System.currentTimeMillis()
        }
        if (wait > 0) delay(wait)
        return block()
    }

    suspend fun get(path: String): JsonObject {
        var waitMs = 1000L
        repeat(RETRIES + 1) { attempt ->
            try { return paced { http.get("$PUBLIC$path").body() } }
            catch (e: Busy) {
                if (attempt == RETRIES) throw DeezerError("$path stayed busy through $RETRIES retries")
                delay(waitMs); waitMs *= 2
            }
        }
        error("unreachable")
    }
}

private const val PACE_MS = 110L; private const val RETRIES = 3
class Busy(val code: Long) : Exception("deezer api is busy (code $code)")
```

---

## 7. Media: from track id to sound

### 7.1 `song.getData` — the track record and its token (client.rs:934-946, 1766-1775)

- Payload `{ "SNG_ID": trackId }` → the full gateway record.
- **Region lock:** if the record carries a non-null `FALLBACK`, that substitute record is what
  plays — use the fallback's `SNG_ID` (the *effective id*) for the Blowfish key, or you get
  white noise.
- `TRACK_TOKEN` — required by `get_url`, expires quickly: resolve → `get_url` → GET promptly.
- `GAIN` — misleading name: it is the track's **integrated loudness (LUFS)**, valid in
  `-70..0`. Feed it to your normalization, not the volume knob.

```kotlin
data class TrackData(
    val effectiveId: String,   // id whose bytes/key are the real ones (FALLBACK-aware)
    val trackToken: String,
    val durationSec: Long?,
    val lufs: Float?,
)

suspend fun trackData(trackId: String): TrackData {
    val results = gw("song.getData", obj("SNG_ID" to trackId))
    val data = results.get("FALLBACK")?.takeIf { it.isJsonObject && it.obj().size() > 0 }
                 ?.obj() ?: results
    return TrackData(
        effectiveId = text(data, "SNG_ID") ?: throw DeezerError("track has no id"),
        trackToken = text(data, "TRACK_TOKEN") ?: throw DeezerError("track is not playable"),
        durationSec = number(data, "DURATION"),
        lufs = decimal(data, "GAIN")?.toFloat()?.takeIf { it in -70f..0f },
    )
}
```

### 7.2 `get_url` — the signed CDN URL (client.rs:1035-1060)

```json
POST https://media.deezer.com/v1/get_url
{
  "license_token": "<from getUserData>",
  "media": [{ "type": "FULL",
              "formats": [{ "cipher": "BF_CBC_STRIPE", "format": "MP3_320" }] }],
  "track_tokens": ["<TRACK_TOKEN>"]
}
```

Rules sonora implements:
- **Format ladder, best first:** `FLAC_24 → FLAC → MP3_320 → MP3_128`. The license decides what
  comes back; a track never mastered hi-res simply answers **no URL for FLAC_24** → fall to the
  next format. `data[0].errors` non-empty = "format not licensed" → next.
- A track whose effective id is **negative** (user upload) is requested with the single format
  `MP3_MISC`.
- Answer: `data[0].media[0].sources[0].url`.
- Renewal rule: a fresh URL for a download that was refused must be for the **same effective
  id + format**, else bytes and key mismatch (client.rs:1001-1021 — `media_url` re-checks
  `song.getData` and fails if Deezer now serves another release).

```kotlin
private val FORMATS = listOf("FLAC_24", "FLAC", "MP3_320", "MP3_128")

suspend fun streamUrl(trackToken: String, format: String): String? {
    val payload = obj(
        "license_token" to session.licenseToken,
        "media" to arr(obj(
            "type" to "FULL",
            "formats" to arr(obj("cipher" to "BF_CBC_STRIPE", "format" to format)),
        )),
        "track_tokens" to arr(trackToken),
    )
    val answer = http.post(MEDIA).json(payload).body<JsonObject>()
    val entry = answer.arr("data")?.firstOrNull()?.obj() ?: return null
    if (!entry.arr("errors").isNullOrEmpty()) return null   // not licensed → next format
    return entry.arr("media")?.firstOrNull()?.obj()
        ?.arr("sources")?.firstOrNull()?.obj()?.str("url")
}

/** Best URL the license allows; negative id = user upload → MP3_MISC only. */
suspend fun openStreamUrl(effectiveId: String, token: String): Pair<String, String> {
    if (effectiveId.startsWith("-"))
        return (streamUrl(token, "MP3_MISC") ?: throw DeezerError("upload not playable"))
            .let { it to "MP3_MISC" }
    val ladder = FORMATS.drop(planFloor())                    // § plan: 0=all, 2=MP3_320 only…
    var last: Exception? = null
    for (format in ladder) {
        try { streamUrl(token, format)?.let { return it to format } }
        catch (e: Exception) { last = e }
    }
    throw last ?: DeezerError("the deezer track has no playable stream")
}
```

### 7.3 Fetching the CDN stream

`GET` the signed URL with a browser UA, `Accept: */*`, `Accept-Language: *`, and standard
`Range: bytes=…` support (every seek is a fresh range request; the proxy-style clients also
re-sign per request — sonora reuses the URL and renews only on refusal, ranged.rs:85-93
`Renew` trait). Timeouts sonora uses for media requests: **connect 5 s, stall 8 s** — well
under a reader's patience, so a stalled request is retried while the listener still hears music
(ranged.rs:37-42). Retry window for a dying track: 45 s with 500 ms → 8 s doubling waits.

### 7.4 `BF_CBC_STRIPE` decryption — the complete algorithm (decrypt.rs)

**Key derivation** (per track, offline, no network):
```kotlin
fun trackKey(trackId: String, secret: ByteArray): ByteArray {
    val hash = MessageDigest.getInstance("MD5").digest(trackId.toByteArray()) // 16 bytes
    val hex = hash.joinToString("") { "%02x".format(it) }.toByteArray()       // 32 ascii chars
    return ByteArray(16) { i -> (hex[i].toInt() xor hex[i + 16].toInt() xor secret[i].toInt()).toByte() }
}
```

**Master secret extraction** (decrypt.rs:139-248) — scrape it from the live web player so a
secret rotation never bricks playback; validate; fall back:
1. `GET https://www.deezer.com/en/channels/explore/`
2. In the HTML find a `https://…app-web….js` bundle URL (walk back from each `app-web`
   occurrence to the nearest `https://`, forward to the closing quote, require `.js`).
3. In the bundle find the **first half**: a URL-encoded byte array starting `0x61%2C` and ending
   `0x67` — exactly 8 bytes, returned **reversed**. Second half: starts `0x31%2C`, ends `0x34`.
4. Interleave: `secret[2i] = first[i]; secret[2i+1] = second[i]` → 16 bytes.
5. Validate `MD5(secret) == 7ebf40da848f4a0fb3cc56ddbe6c2d09`; on any failure log a warning and
   use `"g4el58wc0zvf9na1"` — **degrade, never crash**.

```kotlin
object MasterSecret {
    const val FALLBACK = "g4el58wc0zvf9na1"
    private const val SECRET_MD5 = "7ebf40da848f4a0fb3cc56ddbe6c2d09"
    private const val WEB_PLAYER = "https://www.deezer.com/en/channels/explore/"

    suspend fun fetch(http: OkHttpClient): ByteArray =
        runCatching { extract(http) }.getOrElse { e ->
            Log.w(TAG, "cannot extract stream secret (${e.message}); using fallback"); FALLBACK.toByteArray()
        }

    private suspend fun extract(http: OkHttpClient): ByteArray {
        val html = http.get(WEB_PLAYER).body.string()
        val bundle = Regex("https://[^\"]*app-web[^\"]*\\.js").find(html)?.value
            ?: throw DeezerError("no app-web bundle")
        val source = http.get(bundle).body.string()
        val first = findHalf(source, 0x61, 0x67) ?: throw DeezerError("no first half")
        val second = findHalf(source, 0x31, 0x34) ?: throw DeezerError("no second half")
        val secret = ByteArray(16) { i -> if (i % 2 == 0) first[i / 2] else second[i / 2] }
        val md5 = MessageDigest.getInstance("MD5").digest(secret)
            .joinToString("") { "%02x".format(it) }
        check(md5 == SECRET_MD5) { "extracted secret fails validation ($md5)" }
        return secret
    }

    /** One 8-byte half, encoded like `0x61%2C0x52%2C…%2C0x67`, read reversed. */
    private fun findHalf(source: String, first: Int, last: Int): ByteArray? {
        val needle = "0x%02x%%2C".format(first)
        val terminator = "0x%02x".format(last)
        var at = 0
        while (true) {
            at = source.indexOf(needle, at); if (at < 0) return null
            val end = source.indexOf(terminator, at).let { if (it < 0) -1 else it + terminator.length }
            val window = if (end < 0) "" else source.substring(at, end)
            val parts = window.split("%2C").mapNotNull { p ->
                p.removePrefix("0x").toHexStringOrNull()
            }
            if (parts.size == 8) return parts.reversed().map { it.toByte() }.toByteArray()
            at += needle.length
        }
    }
}
```

**Stripe decryption** — every whole 2048-byte block at index ≡ 0 (mod 3) is
`Blowfish/CBC/NoPadding` decrypted with the fixed IV; partial tail blocks pass through plain.
Stripe indexes count **from the start of the file**, so a ranged download starting at byte
`start` must begin counting at `start / 2048` (decrypt.rs:97-107):

```kotlin
object DeezerCrypto {
    const val BLOCK = 2048
    private val IV = byteArrayOf(0, 1, 2, 3, 4, 5, 6, 7)

    fun newCipher(trackKey: ByteArray): Cipher =
        Cipher.getInstance("Blowfish/CBC/NoPadding")
            .apply { init(Cipher.DECRYPT_MODE, SecretKeySpec(trackKey, "Blowfish"), IvParameterSpec(IV)) }

    /**
     * Decrypts [chunk] (must be a whole BLOCK) in place when its index is an encrypted stripe.
     * NOTE: Cipher instances are not thread-safe and CBC chains from IV each block, so one
     * instance per stream, used strictly serially — exactly sonora's `Cipher` per `Striped`.
     */
    fun decryptStripe(cipher: Cipher, chunk: ByteArray, blockIndex: Long) {
        if (blockIndex % 3 != 0L || chunk.size < BLOCK) return
        cipher.doFinal(chunk, 0, BLOCK, chunk, 0)
    }
}
```

If any device lacks the Blowfish JCE algorithm, add `org.bouncycastle:bcprov-jdk18on` and fetch
the cipher from the BC provider explicitly.

---

## 8. Streaming architecture — sonora's design, translated to Android

### 8.1 What sonora does (stream.rs + ranged.rs + playback.rs)

1. **Preroll spool, not a proxy.** The response body feeds a file-backed spool; the decoder
   reads the front while the download fills the back. Playback starts after **256 KB** of audio
   (stream.rs:22), a stalled read gives up after **20 s** (stream.rs:29), one track caps at
   **256 MB** (stream.rs:36).
2. **`Body` trait = per-provider byte transform.** Deezer's implementation (`Striped`) decrypts
   every whole stripe as it lands, holds a partial tail until it completes
   (decrypt.rs:110-133). Everything else — waiting, seeking, reconnects — is shared
   infrastructure.
3. **Seek past the download** = a *second* ranged download starting at the target, **aligned to
   2048-byte block boundaries** so stripe counting stays correct (`Striped::at(key, start)`,
   playback.rs:131-136). FLAC/MP3/Ogg format detection picks where a decoder can enter
   part-way (ranged.rs:1-9, `File::detect`/`enter`).
4. **URL renewal.** When the CDN refuses a signed URL mid-download, `Renewal::url()` asks
   `get_url` again — but re-checks `song.getData` first and **fails instead of splicing** if
   the effective id changed (playback.rs:140-147, client.rs:1001-1021).
5. **Offline vault.** Played tracks are cached *still striped*, keyed by `(trackId, served
   format)`; the key is re-derivable from the id so the key itself is never stored
   (playback.rs:77-119). Re-reading from the vault decrypts on the fly — the cache is useless
   without the account's own derived keys.
6. **Loudness.** `GAIN` from `song.getData` rides with every track (LUFS) — normalization uses
   it, playback never double-applies it.

### 8.2 The media3 translation — two honest options

**Option A — decrypting DataSource (sonora-faithful):** the app fetches the CDN itself and
decrypts inside a custom `DataSource` registered for its own scheme only. Never install it as
the *base* of `DefaultDataSource.Factory` — that routes **every** http URL into it and you get
`IllegalArgumentException: … is not a <scheme>:// URI`, exactly the crash class localhost-proxy
clients hit. Dispatch by scheme instead:

```kotlin
class DeezerDataSourceFactory(
    private val resolver: StreamResolver,     // id → signed URL + track key
) : DataSource.Factory {
    override fun createDataSource(): DataSource = SchemeDispatchDataSource(resolver)
}

/** trosic-stream:// (or your scheme) → decrypting source; everything else → media3 HTTP. */
private class SchemeDispatchDataSource(private val resolver: StreamResolver) : DataSource() {
    private val http: DataSource = DefaultHttpDataSource.Factory()
        .setUserAgent(DEEZER_UA)
        .setAllowCrossProtocolRedirects(true)
        .setDefaultRequestProperties(mapOf("Accept" to "*/*", "Accept-Language" to "*"))
        .createDataSource()
    private val deezer = DecryptingDataSource(resolver)
    private var active: DataSource = http

    override fun addTransferListener(l: TransferListener) { http.addTransferListener(l); deezer.addTransferListener(l) }
    override fun open(dataSpec: DataSpec): Long {
        active = if (dataSpec.uri.scheme == "deezer-stream") deezer else http
        return active.open(dataSpec)
    }
    override fun read(b: ByteArray, o: Int, len: Int) = active.read(b, o, len)
    override fun getUri() = active.uri
    override fun getResponseHeaders() = active.responseHeaders
    override fun close() = active.close()
}

/** Fetches the striped CDN stream and decrypts on the fly; seeks open aligned ranges. */
private class DecryptingDataSource(private val resolver: StreamResolver) : DataSource() {
    private var http: DataSource? = null
    private var cipher: Cipher? = null
    private var blockIndex = 0L
    private var pending = ByteArray(0)     // tail of an incomplete stripe
    private var bytesLeft = 0L
    private var openedUri: Uri? = null

    override fun open(dataSpec: DataSpec): Long {
        val resolved = resolver.resolve(dataSpec.uri)      // signed URL + effectiveId + key
        cipher = DeezerCrypto.newCipher(resolved.trackKey)
        // Start on a stripe boundary; drop the partial stripe head locally.
        val stripeAligned = dataSpec.position - dataSpec.position % DeezerCrypto.BLOCK
        val skip = (dataSpec.position % DeezerCrypto.BLOCK).toInt()
        blockIndex = stripeAligned / DeezerCrypto.BLOCK
        val inner = DefaultHttpDataSource.Factory()        // per-open: fresh timeouts, renew below
            .setUserAgent(DEEZER_UA).setAllowCrossProtocolRedirects(true).createDataSource()
        http = inner
        openedUri = dataSpec.uri
        val length = inner.open(DataSpec(
            Uri.parse(resolved.signedUrl), stripeAligned,
            if (dataSpec.length == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong()
            else dataSpec.length + skip, null))
        bytesLeft = if (length == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else length - skip
        pending = ByteArray(0)
        skipBytes(inner, skip)
        return if (bytesLeft == C.LENGTH_UNSET.toLong()) C.LENGTH_UNSET.toLong() else bytesLeft
    }

    override fun read(buffer: ByteArray, offset: Int, readLength: Int): Int {
        if (readLength == 0) return 0
        // fill `pending` until it holds >= 1 stripe or the stream ends, then emit plaintext
        while (pending.size < DeezerCrypto.BLOCK) {
            val got = http!!.read(pending, pending.size, minOf(readLength, DeezerCrypto.BLOCK - pending.size))
            if (got == C.RESULT_END_OF_INPUT) {
                // tail: partial stripes are never encrypted
                System.arraycopy(pending, 0, buffer, offset, pending.size)
                val n = pending.size; pending = ByteArray(0); return if (n == 0) C.RESULT_END_OF_INPUT else n
            }
            if (pending.size == 0 && got > 0) {} // keep filling
            // rebuffer trick: grow pending by got bytes
            pending += ByteArray(got); System.arraycopy(pending, 0, pending, 0, pending.size) // see note
        }
        val stripe = pending.copyOfRange(0, DeezerCrypto.BLOCK)
        DeezerCrypto.decryptStripe(cipher!!, stripe, blockIndex++)
        val emit = minOf(readLength, stripe.size)
        System.arraycopy(stripe, 0, buffer, offset, emit)
        pending = stripe.copyOfRange(emit, stripe.size)
        return emit
    }

    override fun getUri() = openedUri
    override fun getResponseHeaders() = http?.responseHeaders ?: emptyMap<String, List<String>>()
    override fun close() { http?.close(); http = null; cipher = null }
}
```

> The `read()` buffer bookkeeping above is intentionally explicit; in production collapse it
> into a small `StripeBuffer` class (`append(chunk)`, `take(out, offset, len)`) so the loop
> reads as clean as sonora's `Striped::feed` (decrypt.rs:113-122): extend pending → decrypt
> every whole stripe in place → move the plaintext out → keep the tail.

**Option B — localhost proxy (ReFreezer style):** ExoPlayer plays
`http://127.0.0.1:{port}/?id=…&trackToken=…`; a NanoHTTPD server does `get_url` + ranged CDN
GET + stripe decryption per request, answers plain HTTP ranges. Pros: per-request failure
containment (a bad CDN answer is a 404, not a player exception). Cons: port collisions,
cleartext-traffic manifest allowance for 127.0.0.1, one extra hop per seek. If you choose it:
- bind an **ephemeral port** and pass it into the URL builder,
- allow cleartext **only** for 127.0.0.1 (network security config),
- decrypt with the *same* `DeezerCrypto`, aligning range starts to `pos - pos % 2048` and
  dropping the prefix bytes.

Either way the **routing rule is sacred**: a DataSource that understands only your scheme must
be reachable *only* through scheme dispatch — never as the catch-all base factory.

---

## 9. Data categories — everything sonora pulls from real Deezer

This is the replacement map for any fake/hardcoded content in an app. Eleven categories,
all real, all account-scoped where they should be.

### 9.1 Home feed (client.rs:1707-1714)

`page.get` with `PAGE:"home", VERSION:"2.5", LANG:"en"` and a `SUPPORT` map that declares which
layouts/kinds you can draw. sonora's contract (client.rs:821-838):
- 9 grid layouts (`grid`, `grid-preview-one`, `grid-preview-two`, `horizontal-grid`,
  `item-highlight`, `large-card`, `long-card-horizontal-grid`, `slideshow`,
  `small-horizontal-grid`) → may contain cards of: `album`, `artist`, `channel`, `flow`,
  `playlist`, `smarttracklist`, `track`
- 2 list layouts (`horizontal-list`, `list`) → `track` only
- `filterable-grid` → `flow` only

Response: `sections[]` → each `{ title, items[] }`, each item `{ type, data, target?, title?,
pictures[]?, image_linked_item? }` — `data` is the same gateway record type as elsewhere.
Sections with zero drawable cards are dropped; a section without a title inherits the page
title (wire.rs:408-427).

### 9.2 Genres / channels (client.rs:1716-1732, wire.rs:551-572)

- Genre list = `page.get PAGE:"channels/explore"` → every item of `type:"channel"`; the genre's
  **id is the page path** (`channels/metal`, `channels/rap/hip-hop`, …); podcast channels are
  filtered out (`channels/podcasts` and any section whose card's `image_linked_item.type ==
  "talk"`).
- Genre page = `page.get PAGE:"channels/{id}"` → titled shelves, same card contract as home.

### 9.3 Smart tracklists — daily mixes / discovery (client.rs:862-885)

Home cards of `type:"smarttracklist"` carry `data.SMARTTRACKLIST_ID` (a *word* like
`discovery`, not a number). Detail: `deezer.pageSmartTracklist {SMARTTRACKLIST_ID, start:0,
nb:2000}` → `DATA` (title from `AUTO_GENERATED_TITLE`, stripping any ` - 31.10.2026` date
suffix, wire.rs:537-549) + `SONGS.data`. Cover from `COVER{TYPE,MD5}` or the first track's.

### 9.4 Flow — personal radio (client.rs:890-929)

- Flow configs appear on home as `type:"flow"` cards; the config is the card id (`default`,
  `chill`, …).
- `radio.getUserRadio {user_id, config_id}` deals **~a dozen tracks at random, never the same
  twice** → fire **4 rounds concurrently**, dedupe by track id, fail only if *all four* fail.
- A Flow has no cover of its own: fall back to the first track's cover, owner credited as
  "Deezer".

### 9.5 Search — 4 scopes (client.rs:1646-1705)

| Scope | Call |
|-------|------|
| tracks | `GET /search?q={q}&limit=50` |
| albums | `GET /search/album?q={q}&limit=30` |
| artists | `GET /search/artist?q={q}&limit=30` |
| playlists | `GET /search/playlist?q={q}&limit=30` |

All public, paced, busy-retried. Artist portraits in results come from a **cache keyed by
artist id** (`portraits`), refreshed one-at-a-time so a search never spends more than one
quota slot (client.rs:1244-1276).

### 9.6 Artist pages (client.rs:1082-1125, 1129-1221)

- Page = 3 parallel public calls: `/artist/{id}`, `/artist/{id}/top?limit=20`,
  `/artist/{id}/albums?limit=1000`. Fields: `nb_fan` (monthly listeners), `picture_xl` /
  `picture_big`.
- **Full artist queue** (`artist_tracks`): top-100 first, then `album.getDiscography` pages
  (`nb:100`, embedded `nb_songs:1000` per release) ranked **by `RANK_SNG` descending**, with
  overflow songs of big releases paged via public `/album/{id}/tracks?index=…&limit=1000`.
  If the gateway dies mid-way, keep what was already read.

### 9.7 Album pages (client.rs:1444-1477)

Public `/album/{id}` (tracks, `record_type` single/ep/compile, label, release dates) joined
with gw `song.getListByAlbum {ALB_ID, NB:1000}` — the only source of `DISK_NUMBER` /
`track_position` for multi-disc albums, merged by track id under a **5 s timeout** (album opens
without numbering rather than hanging).

### 9.8 Playlists — full CRUD + covers (client.rs:1307-1406, 1360-1386, 1559-1610)

- List (mine incl. private): `deezer.pageProfile {tab:"playlists"}`.
- Detail: `deezer.pagePlaylist` (NOT the public API — only the gateway sees private playlists).
- Create / rename / delete: `playlist.create` / `playlist.update` / `playlist.delete`.
- Add / remove track: `playlist.addSongs` / `playlist.deleteSongs` with `songs:[[track_id,0]]`.
- **Custom cover** (3-step, the hidden flow):
  1. `POST auth.deezer.com/login/arl?jo=p&rto=c&i=c` with `Cookie: arl=…`, empty body,
     `Accept: application/json` → `{jwt}` (minutes-lived, mint fresh per operation)
  2. redraw the image to a **square 1200×1200 JPEG ≤ 4 MB** (Deezer's own constraint),
     `POST upload.deezer.com/v2/playlist/picture` with `Authorization: Bearer {jwt}`,
     multipart field `file` → picture token
  3. `POST pipe.deezer.com/api` GraphQL, bearer JWT, header `Origin: https://www.deezer.com`,
     mutation `UpdatePlaylist($input: PlaylistUpdateMutationInput!)` with
     `{playlistId, picture}` — or `ResetDefaultPlaylistCoverInput` to reset.
- Deezer cannot unfollow/follow a playlist or change its visibility — sonora surfaces those as
  explicit unsupported (client.rs:1348-1358).

### 9.9 Library — favorites & profile tabs (client.rs:1278-1296, 1408-1442, 741-758)

- Loved tracks: `favorite_song.getList {user_id, nb:2000}`; add/remove via
  `favorite_song.add` / `.remove {SNG_ID}`.
- Saved albums: `deezer.pageProfile {tab:"albums"}`; save/unsave: `album.addFavorite` /
  `album.deleteFavorite {ALB_ID}`.
- Followed artists: `deezer.pageProfile {tab:"artists"}`; follow/unfollow: `artist.addFavorite`
  / `artist.deleteFavorite {ART_ID}`.
- Profile tabs return **private** items too — one more reason they go through the gateway.

### 9.10 Radio / mixes (client.rs:1612-1644)

- Track radio: `song.getSearchTrackMix {SNG_ID, start:0, nb:25}` — failure degrades to an
  empty radio, never an error.
- Artist radio: public `/artist/{id}/radio?limit=50`. Deezer has no album/playlist radio;
  sonora blends the artist's radio for those seeds (capability list at mod.rs:101:
  `collection_radio: [Artist]` only).

### 9.11 Profile / user (client.rs:1078-1080, wire.rs:84-104)

From the session: `USER_ID`, display name = `BLOG_NAME`, avatar =
`cdn-images.dzcdn.net/images/user/{USER_PICTURE-hash}/300x300-000000-80-0-0.jpg`. Family
profiles: `deezer.getChildAccounts`, members filtered by
`EXTRA_FAMILY.IS_LOGGABLE_AS`, captioned by `EXTRA_FAMILY.CAPTION`.

---

## 10. Wire parsing — tolerant readers (wire.rs:1-133)

The gateway answers **SCREAMING_SNAKE**, the public API **snake_case**, and neither is a stable
contract. sonora therefore never derives structs — every field read goes through helpers that
accept several spellings and never fail on a missing one. Port them verbatim:

```kotlin
object wire {
    /** Numeric-string id; "0" and missing = absent. Negative = user upload. */
    fun id(v: JsonElement?): String? = when {
        v == null || v.isJsonNull -> null
        v.isJsonPrimitive -> v.str()?.takeUnless { it.isEmpty() || it == "0" }
        else -> null
    }

    fun text(v: JsonObject, vararg keys: String): String? =
        keys.firstNotNullOfOrNull { k -> v.str(k) }

    /** Numbers arrive as JSON numbers *or* strings. */
    fun number(v: JsonObject, vararg keys: String): Long? =
        keys.firstNotNullOfOrNull { k ->
            val f = v.get(k) ?: return@firstNotNullOfOrNull null
            when {
                f.isJsonPrimitive && f.asJsonPrimitive.isNumber -> f.asJsonPrimitive.asLong
                f.isJsonPrimitive -> f.asJsonPrimitive.asString.toLongOrNull()
                else -> null
            }
        }

    fun decimal(v: JsonObject, vararg keys: String): Double? =
        keys.firstNotNullOfOrNull { k ->
            val f = v.get(k) ?: return@firstNotNullOfOrNull null
            when {
                f.isJsonPrimitive && f.asJsonPrimitive.isNumber -> f.asJsonPrimitive.asDouble
                f.isJsonPrimitive -> f.asJsonPrimitive.asString.trim().toDoubleOrNull()
                else -> null
            }
        }

    /** Bool spelled as boolean / 0-1 / "1"-"true". */
    fun truthy(v: JsonObject, vararg keys: String): Boolean =
        keys.firstNotNullOfOrNull { k -> v.get(k) }?.let { f ->
            when {
                f.isJsonPrimitive && f.asJsonPrimitive.isBoolean -> f.asJsonPrimitive.asBoolean
                f.isJsonPrimitive -> f.asJsonPrimitive.asString.let { it == "1" || it == "true" } ||
                    f.asJsonPrimitive.asString.toLongOrNull() != 0L
                else -> false
            }
        } ?: false
}
```

Track/album/playlist field spellings both APIs use (keep the alternates — Deezer flips between
them freely):

| Model | Gateway field | Public field |
|-------|---------------|--------------|
| Track id / title | `SNG_ID` / `SNG_TITLE` + `VERSION` (join if not contained) | `id` / `title` |
| Track artists | `SNG_CONTRIBUTORS.mainartist[]` + `ART_ID`, else `ART_NAME` | `artist{name,id}` |
| Track flags | `EXPLICIT_LYRICS`, `DISK_NUMBER`, `RANK` | `explicit_lyrics`, `track_position`, `rank` |
| Playable? | `readable` (bool; missing ≠ false in listings) | `readable` |
| Popularity | `RANK`/`RANK_SNG` → **scale: popularity = rank / 10000, capped 100** | `rank` |
| Added-at | `ADDED_AT` / `time_add` (unix) or `DATE_ADD` (`YYYY-MM-DD HH:MM:SS`) | same |
| Album | `ALB_ID`, `ALB_TITLE`, `NB_TRAK`, `PHYSICAL_RELEASE_DATE`/`DIGITAL_RELEASE_DATE`, `LABEL` | `id`, `title`, `nb_tracks`, `release_date`, `label`, `record_type` |
| Playlist | `PLAYLIST_ID`, `TITLE`, `NB_SONG`, `STATUS` (1 = public), `PARENT_USERNAME`/`PARENT_USER_ID`, `PICTURE_TYPE`, `DATE_MOD` | `id`, `title`, `nb_tracks`, `public`, `user`/`creator` |
| Cover hash | `ALB_PICTURE`, `ART_PICTURE`, `PLAYLIST_PICTURE`, `USER_PICTURE`, `md5_image`/`picture` | `cover`, `picture` (+`_big/_medium/_xl` URL variants) |

**Cover URL construction** (wire.rs:106-127) — Deezer names images by MD5 hash; the URL is built:

```kotlin
fun coverUrl(kind: String, md5: String?, size: Int): String? {
    // a "collage" is several hashes joined by '-'; every part must be hex
    val h = md5?.trim() ?: return null
    if (h.isEmpty() || h.split('-').any { it.isEmpty() || !it.all { c -> c.isHexDigit() } }) return null
    return "https://cdn-images.dzcdn.net/images/$kind/$h/${size}x${size}-000000-80-0-0.jpg"
}
// kinds: "cover" (albums/tracks), "artist", "user", "playlist" (or whatever PICTURE_TYPE says)
// sizes: 56 … 1800; sonora asks 300 for grids, 1200 for detail pages
```

If the field is a full URL instead of a hash (public API does this for some fields), pass the
URL through — never try to "fix" it into a hash.

**Link parsing** (links.rs) — accept `https://www.deezer.com/{track|album|artist|playlist}/{id}`,
`deezer://www.deezer.com/track/1` **and** `deezer://track/1` (the app puts the kind in the host
position), plus short hosts `link.deezer.com`, `deezer.page.link`, `dzr.page.link` (resolve →
follow → re-parse). Share URLs are simply `https://www.deezer.com/{kind}/{id}`; smart tracklists
(`smarttracklist:`) and Flows (`flow:`) have none — they are per-listener.

---

## 11. Resilience playbook — every failure mode sonora handles

| Failure | Detection | Response | ref |
|---------|-----------|----------|-----|
| ARL expired / revoked | `getUserData` answers `USER_ID == "0"` | Sign-out state with a "sign in to deezer.com again" message; never a crash loop | client.rs:257-259 |
| ARL rotated mid-session | `Set-Cookie: arl=…` on any gateway answer | Adopt + **persist** the new arl (store only if it belongs to the current session) | client.rs:633-650 |
| `checkForm` stale | gateway call fails | `getUserData` refresh + **one** retry with the fresh token | client.rs:542-553 |
| CSRF refusal | authenticated gateway call without sid | Prevent, not handle: `deezer.ping` before anything else; sid cookie on every call | client.rs:308-310 |
| Public API quota spent / busy | `error.code` 4 / 700, or HTTP 429 | Slot-based 110 ms pacing + 1→2→4 s backoff, 3 retries; **global** slot so parallel callers queue | client.rs:138-153, 655-679 |
| Track region-locked | `song.getData` returns non-null `FALLBACK` | Play the FALLBACK record; key derives from the **effective id** | client.rs:939-945 |
| Format not licensed | `get_url` answers `data[0].errors` | Next format down the ladder; empty-handed = "no playable stream" | client.rs:970-986 |
| CDN URL expired mid-download | HTTP refusal on the signed URL | Re-run `get_url`; **fail if the effective id changed** (never splice two recordings) | client.rs:1001-1021 |
| Master secret rotated | bundle scrape fails MD5 validation | Warn + use last-known `g4el58wc0zvf9na1`; playback continues | decrypt.rs:139-149 |
| Stalled media request | connect > 5 s / stall > 8 s | Retry within a 45 s window, 500 ms→8 s doubling — while the listener still hears buffered audio | ranged.rs:31-42 |
| Bad CDN answer for one track | any stream error | Contain per track: 404/500 for that track (proxy design) or a failed MediaItem — never a dead process | StreamServer.java:20-31 |
| Offline | connect fails but network is unreachable | Keep an "offline client": FALLBACK secret + local vault playback only | mod.rs:166-172, client.rs:271-275 |
| Family profile vanished | `getChildAccounts` lacks the stored profile | Re-prompt profile choice at next connect | mod.rs:75-90 |

---

## 12. Storing the secrets on Android

- Store `{arl, profile}` in **EncryptedSharedPreferences** (AndroidX security-crypto) or the
  Keystore-wrapped file store; sonora stores plain JSON in the provider cache dir which is
  acceptable only because desktop OS profiles are user-protected — on Android use encryption.
- **`android:allowBackup="false"`** (or backup rules excluding the credential file): an ARL in
  a cloud backup is a session hijack waiting to happen.
- Never log `arl`, `checkForm`, `license_token`, or signed CDN URLs; scrub crash reports
  (`Surrounding` redaction) — the CDN URL *is* a bearer credential for that track.
- Mint JWT per operation, never persist it.
- The master stream secret is *not* user-sensitive; cache it in memory only
  (sonora: `OnceLock`, set once at connect, client.rs:263-265).

---

## 13. Suggested Kotlin module layout

```
core/deezer/
  DeezerAuth.kt          // arl extraction/validation          (§4.1)
  DeezerSession.kt       // arl/sid/jar/checkForm/license      (§4.2-4.4)
  DeezerGateway.kt       // gw-light client + retry + adoption (§5)
  DeezerPublicApi.kt     // paced + busy-retried               (§6)
  DeezerMedia.kt         // song.getData, get_url, ladder      (§7.1-7.2)
  DeezerCrypto.kt        // trackKey, stripes, MasterSecret    (§7.4)
  DeezerWire.kt          // tolerant parsers + coverUrl        (§10)
  DeezerPages.kt         // page.get SUPPORT contract + cards  (§9.1-9.2)
  DeezerLibrary.kt       // favorites, playlists CRUD, profile (§9.8-9.9)
app/
  playback/
    SchemeDispatchDataSource.kt   // (§8.2 Option A) or StreamServer.kt (Option B)
    StreamResolver.kt    // deezer-stream://id → signed URL + key + effectiveId
  DeezerRepository.kt    // suspend façade over the above for the UI
```

Port order that gets sound fastest: Session → Gateway → `song.getData` → `get_url` →
Crypto → DataSource → then the read-only categories (search/home/artist/album/playlist) →
then library mutations.

---

## 14. sonora source map (where every fact above lives)

| Concept | File:lines |
|---------|-----------|
| Endpoints, formats, page sizes, pacing | `deezer/client.rs:27-153` |
| Session struct + cookie header | `deezer/client.rs:168-203` |
| connect / ping / refresh / family | `deezer/client.rs:246-451` |
| JWT minting, picture upload, GraphQL | `deezer/client.rs:453-537` |
| `gw` retry + `gw_raw` round trip + cookie adoption | `deezer/client.rs:542-668` |
| Public API pacing + Busy retry | `deezer/client.rs:655-739` |
| `deezer.pageProfile` tab reader | `deezer/client.rs:741-758` |
| page.get SUPPORT contract + shelves | `deezer/client.rs:821-859` |
| Smart tracklist / Flow loading | `deezer/client.rs:862-929` |
| `song.getData` + FALLBACK | `deezer/client.rs:934-946` |
| `open_stream` / `media_url` / `track_key` / `stream_url` | `deezer/client.rs:950-1060` |
| MusicApi impl — every data category | `deezer/client.rs:1060-1733` |
| Plan → format floor | `deezer/client.rs:1746-1759` |
| `playable` (effective id + TRACK_TOKEN) | `deezer/client.rs:1766-1775` |
| ARL storage/validation | `deezer/auth.rs` |
| BF_CBC_STRIPE: key, IV, stripes, secret scrape | `deezer/decrypt.rs` |
| Playback factory: vault recall, ranged reach, renewal | `deezer/playback.rs` |
| Sign-in flows, capabilities, offline client | `deezer/mod.rs` |
| Link parsing (incl. `deezer://` shapes, short hosts) | `deezer/links.rs` |
| Wire field spellings + cover URL + section/card model | `deezer/wire.rs` |
| Spool/preroll/patience streaming engine | `stream.rs:1-60` |
| Ranged seek, URL renewal, retries | `ranged.rs:1-93` |


