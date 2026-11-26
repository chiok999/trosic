# No-login YouTube Music playback in native Kotlin: an engineering guide

Use this with `metrolist-no-login-playback.md`, which lists the client values: keys, versions, user agents and client IDs. This guide covers how to build the feature well in a native Android/Kotlin app.

> Risk: impersonating YouTube clients goes against YouTube's ToS. Values change often. Treat this feature as fragile, isolate it, and make it easy to update without a code release.

---

## 1. Module layout (Clean Architecture)

```text
:core:innertube      // pure Kotlin/JVM: models, client profiles, HTTP, parsing
:core:playback       // stream resolution, fallback chain, caching
:core:player         // Media3 ExoPlayer + MediaSessionService
:feature:*           // UI (Compose), ViewModels
:app
```
- Keep `:core:innertube` free of Android code so you can unit-test it on the JVM and change it without touching the UI.
- The UI only sees a `StreamRepository` interface.

## 2. Dependencies
```kotlin
implementation("io.ktor:ktor-client-okhttp:3.x")          // or Retrofit + OkHttp
implementation("io.ktor:ktor-client-content-negotiation:3.x")
implementation("io.ktor:ktor-serialization-kotlinx-json:3.x")
implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.x")
implementation("androidx.media3:media3-exoplayer:1.x")
implementation("androidx.media3:media3-session:1.x")
implementation("androidx.media3:media3-datasource-okhttp:1.x")
implementation("com.google.dagger:hilt-android:2.x")
implementation("androidx.room:room-ktx:2.x")
implementation("androidx.datastore:datastore-preferences:1.x")
```

## 3. Client profiles as data, not code
```kotlin
@Serializable
data class ClientProfile(
    val id: String,              // "TVHTML5", "WEB_REMIX", "IOS", ...
    val clientName: String,
    val clientVersion: String,
    val clientId: Int,           // X-YouTube-Client-Name
    val userAgent: String,
    val apiKey: String?,
    val osName: String? = null,
    val osVersion: String? = null,
    val deviceMake: String? = null,
    val deviceModel: String? = null,
    val needsPoToken: Boolean = false,
    val needsSignatureDecipher: Boolean = false,
    val supportsLogin: Boolean = false,
)
```
- Ship the defaults in `assets/clients.json`.
- **Remote override:** fetch a signed JSON from your server or Firebase Remote Config on start, check it, and store it in DataStore. When YouTube changes a version, you update the JSON and don't need a Play Store release.
- Validate it: if the remote JSON doesn't parse, keep the last good copy.

## 4. HTTP layer
```kotlin
class InnerTubeApi(private val http: HttpClient, private val json: Json) {
    suspend fun player(videoId: String, c: ClientProfile, visitorData: String?, poToken: String?): PlayerResponse =
        http.post("https://music.youtube.com/youtubei/v1/player") {
            c.apiKey?.let { parameter("key", it) }
            parameter("prettyPrint", false)
            header(HttpHeaders.UserAgent, c.userAgent)
            header("X-YouTube-Client-Name", c.clientId.toString())
            header("X-YouTube-Client-Version", c.clientVersion)
            visitorData?.let { header("X-Goog-Visitor-Id", it) }
            contentType(ContentType.Application.Json)
            setBody(PlayerRequest(
                context = Context(client = c.toClientContext(visitorData)),
                videoId = videoId,
                playbackContext = PlaybackContext(ContentPlaybackContext(signatureTimestamp = sigTs)),
                serviceIntegrityDimensions = poToken?.let { ServiceIntegrityDimensions(it) },
                contentCheckOk = true, racyCheckOk = true,
            ))
        }.body()
}
```
- Use `Json { ignoreUnknownKeys = true; explicitNulls = false; coerceInputValues = true }`. YouTube adds fields all the time.
- Make every response field nullable. Never crash on a missing field.
- Use one shared OkHttp client with timeouts (connect 10 s, read 15 s) and a logging interceptor that's on in debug builds only and hides keys.

## 5. Visitor data (anonymous session)
- On first launch, get `visitorData` from `responseContext.visitorData` (any `/browse` or `/guide` call) and save it in DataStore.
- Send it on every request. Refresh it if responses start failing with `LOGIN_REQUIRED` or a bot check.

## 6. Stream resolution with a fallback chain
```kotlin
sealed interface StreamResult {
    data class Ok(val url: String, val format: Format, val expiresAt: Long, val client: String) : StreamResult
    data class Fail(val reason: FailReason) : StreamResult
}

class StreamResolver(
    private val api: InnerTubeApi,
    private val profiles: ClientProfileStore,
    private val cipher: SignatureDecipherer,
    private val validator: UrlValidator,
    private val cache: StreamCache,
) {
    suspend fun resolve(videoId: String): StreamResult {
        cache.get(videoId)?.takeIf { it.expiresAt > now() + 60_000 }?.let { return it }
        var last: FailReason = FailReason.Unknown
        for (c in profiles.playbackOrder()) {          // e.g. TV -> WEB_REMIX -> VR -> visionOS -> IOS
            val r = runCatching { api.player(videoId, c, visitor(), poTokenFor(c)) }.getOrElse {
                last = FailReason.Network(it); null
            } ?: continue
            when (val s = r.playabilityStatus?.status) {
                "OK" -> {
                    val f = pickBestAudio(r.streamingData) ?: continue
                    val url = f.url ?: cipher.decipher(f.signatureCipher ?: continue) ?: continue
                    if (!validator.isPlayable(url)) continue          // HEAD/Range 0-1 check catches 403s
                    return StreamResult.Ok(url, f, expiryOf(url), c.id).also(cache::put)
                }
                "LOGIN_REQUIRED", "UNPLAYABLE", "AGE_CHECK_REQUIRED" -> last = FailReason.Status(s)
                else -> last = FailReason.Status(s ?: "null")
            }
        }
        return StreamResult.Fail(last)
    }
}
```
Key points:
- **Validate before handing a URL to the player.** A 403 inside ExoPlayer is much harder to recover from.
- **Expiry:** read the `expire=` query param and cache until about 1 minute before then (Room table `stream_cache`).
- **Save the order that works:** keep a success counter per client and try the best one first.
- **Run a few clients at once (optional):** for low latency, start the top 2 clients in parallel with `select {}` and keep the first good result, but watch the rate limits.

## 7. Picking a format
```kotlin
fun pickBestAudio(sd: StreamingData?): Format? =
    sd?.adaptiveFormats.orEmpty()
        .filter { it.mimeType.startsWith("audio/") }
        .sortedWith(compareByDescending<Format> { it.mimeType.contains("opus") }   // itag 251
            .thenByDescending { it.bitrate })
        .firstOrNull { it.url != null || it.signatureCipher != null }
```
Let the user pick a quality (Low = itag 139/249, High = 251/140) and also check whether they're on Wi-Fi or a metered network.

## 8. Signature and n-param deciphering
- WEB clients need the JS player: download `base.js`, pull out the signature and `n` functions, and run them.
- Options on Android: **QuickJS** (`app.cash.quickjs` / `quickjs-kt`), or a hidden WebView, or Mozilla Rhino.
- Cache the extracted functions by player version (use the hash in the player URL) and get `signatureTimestamp` from the same file.
- Prefer clients that return plain `url` values, such as TV/iOS/VR-type clients, so this path is only a fallback.
- If you can, reuse **NewPipeExtractor** (GPL-3, kept up to date) for this part instead of keeping your own copy. Check its license first.

## 9. PoToken (proof of origin)
- Some web clients need a PoToken. Metrolist makes one with a WebView running BotGuard.
- Wrap it in an interface `PoTokenProvider` with a no-op default, so clients that need it are skipped when no token is available.

## 10. Player integration (Media3)
```kotlin
class ResolvingDataSourceFactory(private val resolver: StreamResolver, upstream: DataSource.Factory) :
    DataSource.Factory by ResolvingDataSource.Factory(upstream) { spec ->
        val id = spec.uri.getQueryParameter("v") ?: return@Factory spec
        val r = runBlocking(Dispatchers.IO) { resolver.resolve(id) }
        spec.withUri(Uri.parse((r as? StreamResult.Ok)?.url ?: throw IOException("unresolvable $id")))
    }
```
- Media items use a placeholder URI like `ytm://play?v=VIDEO_ID`, and the URL is resolved lazily. This handles queue items and expired URLs.
- Wrap it in `CacheDataSource` with `SimpleCache` (LRU, e.g. 500 MB) and use `videoId` as the custom cache key, **not** the URL, which changes each time.
- On `PlaybackException` with HTTP 403: clear that cache entry, resolve again with the next client, and `prepare()` from the same position (at most 2 retries).
- Use a `MediaSessionService` with a foreground notification, audio focus and becoming-noisy handling. It needs the `FOREGROUND_SERVICE_MEDIA_PLAYBACK` permission (Android 14+).
- Send the Android/OkHttp user agent that matches the client on media requests. Some streams check that it matches.

## 11. Concurrency and lifecycle
- Use structured concurrency: resolver calls go on `Dispatchers.IO`, run inside a scope owned by the service, and are cancelled when the queue changes.
- Pre-resolve the next 1–2 queue items in the background so tracks change without a gap.
- Use a `Mutex` per videoId so the same song isn't resolved twice at once.

## 12. Resilience and observability
- Exponential backoff with jitter on 429/5xx, plus a circuit breaker per client: skip a client for 10 minutes after N failures in a row.
- Structured telemetry, for example Crashlytics non-fatals or your own endpoint: `client`, `status`, `itag`, `latency`, `appVersion`, and never the full URL or tokens.
- Dashboard: success rate per client. A sudden drop means YouTube changed something, so you push a new `clients.json`.

## 13. Security and secrets
- The InnerTube keys are public (they're in YouTube's own web code), but still keep them in the remote config, not hard-coded.
- Real secrets like Last.fm go in `local.properties` → `BuildConfig` via Gradle and are injected by CI. Never commit them. For more protection, put a backend proxy in front of them.
- R8: keep the `@Serializable` models (`-keep class **$$serializer`) and the QuickJS JNI.

## 14. Testing
- **Unit:** feed recorded JSON fixtures (OK, LOGIN_REQUIRED, ciphered, missing fields) to the parser and the resolver, with Ktor `MockEngine`.
- **Fallback tests:** the first client fails, then the second succeeds, so the right client gets recorded.
- **Contract canary:** a nightly CI job (GitHub Actions) calls the live `/player` endpoint for 5 known videos with each client and alerts when one breaks. This catches changes before users do.
- **Instrumented:** Media3 `TestPlayerRunHelper` for retry-on-403.

## 15. Checklist
- [ ] `:core:innertube` is pure Kotlin and fully unit-tested
- [ ] Client profiles come from a remote JSON, with a last-good fallback
- [ ] Visitor data is saved and refreshed
- [ ] Fallback chain with URL checks and success-based ordering
- [ ] Lazy resolution in `ResolvingDataSource` and a cache keyed by videoId
- [ ] Re-resolve on 403 and keep the position
- [ ] Circuit breaker, backoff and telemetry per client
- [ ] Nightly canary against the live API
- [ ] Secrets injected by CI, R8 rules in place
