package app.trosic;

import android.util.Log;

import org.jaudiotagger.audio.AudioFile;
import org.jaudiotagger.audio.AudioFileIO;
import org.jaudiotagger.tag.FieldKey;
import org.jaudiotagger.tag.Tag;
import org.jaudiotagger.tag.TagOptionSingleton;
import org.jaudiotagger.tag.flac.FlacTag;
import org.jaudiotagger.tag.id3.ID3v23Tag;
import org.jaudiotagger.tag.id3.valuepair.ImageFormats;
import org.jaudiotagger.tag.images.Artwork;
import org.jaudiotagger.tag.images.ArtworkFactory;
import org.jaudiotagger.tag.reference.PictureTypes;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.DataOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Scanner;

import javax.net.ssl.HttpsURLConnection;


public class Deezer {

    static String USER_AGENT = app.trosic.core.deezer.DeezerUserAgent.VALUE;
    DownloadLog logger;
    String token;
    String arl;
    String sid;
    String licenseToken;
    String contentLanguage = "en";
    boolean authorized = false;
    boolean authorizing = false;

    Deezer() {}

    //Initialize for logging
    void init(DownloadLog logger, String arl) {
        //Load native
        //System.loadLibrary("decryptor-jni");

        this.logger = logger;
        this.arl = arl;
    }

    // Method for when using c libraries for decryption
    //public native void decryptFile(String trackId, String inputFilename, String outputFilename);

    /**
     * Adopts a session that is already authorized instead of performing its own handshake.
     *
     * The app has exactly one authorized Deezer session, held by the Kotlin client. Letting this
     * class authorize separately means two handshakes, and Deezer rotates the sid and the CSRF
     * token: the second handshake retires the first, which turns a working browse screen into a
     * wall of CSRF errors the moment a track plays. Called before every resolve so a rotation
     * the browse client has already picked up is seen here too.
     */
    void adoptSession(String arl, String sid, String token, String licenseToken) {
        this.arl = arl;
        this.sid = sid;
        this.token = token;
        this.licenseToken = licenseToken;
        // A token is what makes callGWAPI skip its own getUserData; without this it would
        // re-authorize anyway and undo the whole point.
        this.authorized = token != null && !token.equals("null");
    }

    //Authorize GWLight API
    public void authorize() {
        if (!authorized || sid == null || token == null) {
            authorizing = true;
            try {
                callGWAPI("deezer.getUserData", "{}");
                authorized = true;
            } catch (Exception e) {
                logger.warn("Error authorizing to Deezer API! " + e);
            }
        }
        authorizing = false;
    }

    //Make POST request
    private String POST(String _url, String data,  Map<String, String> additionalHeaders) {
        String result = null;

        try {
            URL url = new URL(_url);
            HttpsURLConnection connection = (HttpsURLConnection) url.openConnection();
            connection.setConnectTimeout(20000);
            // Every open and seek goes through get_url. Without a read timeout a stalled CDN
            // reply parks a media3 loader thread forever and the player buffers without end.
            // Media reads retry on a short timeout; they must never wait indefinitely.
            connection.setReadTimeout(8000);
            connection.setDoOutput(true);
            connection.setRequestMethod("POST");
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept-Language", contentLanguage + ",*");
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("Accept", "*/*");

            // Add additional headers if provided
            if (additionalHeaders != null && !additionalHeaders.isEmpty()) {
                for (Map.Entry<String, String> entry : additionalHeaders.entrySet()) {
                    connection.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }

            //Write body
            if (data != null) {
                try (DataOutputStream wr = new DataOutputStream(connection.getOutputStream())) {
                    wr.writeBytes(data);
                }
            }

            //Get response. The gateway reports application errors in JSON with HTTP 200, but
            // media.deezer.com and the pipe can answer with a real 4xx/5xx. Consume the error
            // stream (leaving it unread leaks the connection) and hand back an empty object
            // rather than null, so callers get "no results" instead of a confusing JSONException.
            int status = connection.getResponseCode();
            if (status >= 400) {
                StringBuilder body = new StringBuilder();
                InputStream errorStream = connection.getErrorStream();
                if (errorStream != null) {
                    try (Scanner scanner = new Scanner(errorStream)) {
                        while (scanner.hasNext() && body.length() < 2048) body.append(scanner.nextLine());
                    }
                }
                logger.warn("Deezer POST " + _url + " returned HTTP " + status + ": " + body);
                return "{}";
            }
            try (Scanner scanner = new Scanner(connection.getInputStream())) {
                StringBuilder output = new StringBuilder();
                while (scanner.hasNext()) {
                    output.append(scanner.nextLine());
                }
                result = output.toString();
            }
        } catch (Exception e) {
            e.printStackTrace();
            logger.error("Error posting Deezer request: " + e);
        }

        return result;
    }

    public JSONObject callGWAPI(String method, String body) throws Exception {
        //Get token
        if (token == null) {
            token = "null";
            callGWAPI("deezer.getUserData", "{}");
        }

        // Construct cookie header
        Map<String, String> cookies = new HashMap<>();
        cookies.put("Cookie", "arl=" + arl + (sid == null ? "" : "; sid=" + sid));

        String data = POST(
                "https://www.deezer.com/ajax/gw-light.php?method=" + method + "&input=3&api_version=1.0&api_token=" + token,
                body,
                cookies
        );

        //Parse JSON
        JSONObject out = new JSONObject(data);

        //Save token
        if ((token == null || token.equals("null")) && method.equals("deezer.getUserData")) {
            token = out.getJSONObject("results").getString("checkForm");
            sid = out.getJSONObject("results").getString("SESSION_ID");

            // Get User license code
            try {
                JSONObject userData = out.getJSONObject("results").getJSONObject("USER");
                licenseToken = userData.getJSONObject("OPTIONS").getString("license_token");
            } catch (JSONException e) {
                e.printStackTrace();
                logger.warn("Error getting user License Token - FLAC not available! " + e);
            }
        }

        return out;
    }

    //api.deezer.com/$method/$param
    public JSONObject callPublicAPI(String method, String param) throws Exception {
        URL url = new URL("https://api.deezer.com/" + method + "/" + param);
        HttpsURLConnection connection = (HttpsURLConnection)url.openConnection();
        connection.setRequestMethod("GET");
        connection.setRequestProperty("Accept-Language", contentLanguage + ",*");
        connection.setConnectTimeout(20000);
        connection.connect();

        //Get string data
        StringBuilder data = new StringBuilder();
        InputStream inputStream = connection.getInputStream();
        try (Scanner scanner = new Scanner(new InputStreamReader(inputStream))) {
            while (scanner.hasNext()) {
                data.append(scanner.nextLine());
            }
        } finally {
            connection.disconnect();
        }

        //Parse JSON & return
        return new JSONObject(data.toString());
    }

    // Method to call the Pipe API

    // Method to get JSON Web Token


    /** A resolved CDN url and the format that produced it, so the vault can key on it. */
    public static final class Resolved {
        public final String url;
        public final String format;
        public final boolean encrypted;

        Resolved(String url, String format, boolean encrypted) {
            this.url = url;
            this.format = format;
            this.encrypted = encrypted;
        }
    }

    /**
     * Resolves a stream, walking the ladder once.
     *
     * @return the winning url and format, or null when the track has no licensed stream.
     */
    public Resolved resolve(String trackId, String trackToken, String md5origin, String mediaVersion,
            int quality, int planIndex) {
        return resolveInternal(trackId, trackToken, md5origin, mediaVersion, quality, planIndex, null, 0);
    }

    /**
     * @param refreshAttempt how many times an expired track token has already been refreshed.
     *     One refresh is allowed; a token that expires twice means the session, not the token.
     */
    public Resolved resolve(String trackId, String trackToken, String md5origin, String mediaVersion,
            int quality, int planIndex, int refreshAttempt) {
        return resolveInternal(trackId, trackToken, md5origin, mediaVersion, quality, planIndex, null, refreshAttempt);
    }

    /** Renews a stream in its original exact format instead of walking down the quality ladder. */
    public Resolved resolvePinned(String trackId, String trackToken, String md5origin, String mediaVersion,
            int quality, int planIndex, String requiredFormat) {
        if (requiredFormat == null || requiredFormat.isEmpty()) return null;
        return resolveInternal(trackId, trackToken, md5origin, mediaVersion, quality, planIndex, requiredFormat, 0);
    }

    private Resolved resolveInternal(String trackId, String trackToken, String md5origin, String mediaVersion,
            int quality, int planIndex, String requiredFormat, int refreshAttempt) {
        // Legit url gen
        if (this.licenseToken != null && (quality > 0)) {
            String url = null;
            // On initial resolution walk the licensed quality ladder. Renewal pins the exact
            // previously served format: a signed URL is replaceable, the encoded bytes are not.
            Iterable<app.trosic.core.deezer.DeezerFormat> offers;
            if (requiredFormat == null) {
                offers = app.trosic.core.deezer.PlayableKt.offerFormats(trackId, planIndex, quality);
            } else {
                app.trosic.core.deezer.DeezerFormat pinned = null;
                for (app.trosic.core.deezer.DeezerFormat candidate : app.trosic.core.deezer.DeezerFormat.values()) {
                    if (requiredFormat.equals(candidate.getWire())) {
                        pinned = candidate;
                        break;
                    }
                }
                if (pinned == null) return null;
                offers = Collections.singletonList(pinned);
            }
            for (app.trosic.core.deezer.DeezerFormat offer : offers) {
                String format = offer.getWire();
                try {
                    //arl cookie
                    Map<String, String> cookies = new HashMap<>();
                    cookies.put("Cookie", "arl=" + arl);
                    // Create track_url payload
                    String payload = "{\n" +
                            "\"license_token\": \"" + licenseToken + "\",\n" +
                            "\"media\": [{ \"type\": \"FULL\", \"formats\": [{ \"cipher\": \"BF_CBC_STRIPE\", \"format\": \"" + format + "\"}]}],\n" +
                            "\"track_tokens\": [\"" + trackToken + "\"]\n" +
                            "}";
                    String output = POST("https://media.deezer.com/v1/get_url", payload, cookies);

                    JSONObject result = new JSONObject(output);

                    if (result.has("data")){
                        for (int i = 0; i < result.getJSONArray("data").length(); i++){
                            JSONObject data = result.getJSONArray("data").getJSONObject(i);
                            if (data.has("errors")){
                                JSONArray errors = data.getJSONArray("errors");
                                for (int j = 0; j < errors.length(); j++) {
                                    JSONObject error = errors.getJSONObject(j);
                                    if (error.getInt("code") == 2001 && refreshAttempt < 1) {
                                        // Track token is expired, attempt 1 track data refresh
                                        JSONObject privateJson = callGWAPI("song.getListData", "{\"sng_ids\": [" + trackId + "]}");
                                        JSONObject trackData = privateJson.getJSONObject("results").getJSONArray("data").getJSONObject(0);
                                        trackId = trackData.getString("SNG_ID");
                                        trackToken = trackData.getString("TRACK_TOKEN");
                                        md5origin = trackData.getString("MD5_ORIGIN");
                                        mediaVersion = trackData.getString("MEDIA_VERSION");

                                        // Retry the walk with refreshed track data. The guard is
                                        // the `refreshAttempt < 1` above: a token that expires
                                        // twice is a session problem, not a token one.
                                        return resolveInternal(trackId, trackToken, md5origin, mediaVersion,
                                                quality, planIndex, requiredFormat, refreshAttempt + 1);
                                    }
                                }
                                logger.warn("Deezer refused " + format + ": " + data.get("errors"));
                            }
                            if (data.has("media") && data.getJSONArray("media").length() > 0){
                                url = data.getJSONArray("media").getJSONObject(0).getJSONArray("sources").getJSONObject(0).getString("url");
                                break;
                            }
                        }
                    }
                } catch (Exception e) {
                    logger.warn("Error getting streaming URL for " + format + ": " + e);
                }
                if (url != null) return new Resolved(url, format, true);
            }
            // Every rung was refused. The record already says why in most cases - no token for
            // this account, or a region refusal - and saying "no playable quality" sends the
            // listener to the quality setting for a problem quality cannot fix.
            // resolve() is not given the record's `readable` flag, so a region refusal is not
            // distinguishable here - pass null rather than invent a value. The other two causes
            // are exactly what the token and the licence answer.
            app.trosic.core.deezer.NotPlayableReason reason =
                    app.trosic.core.deezer.PlayableKt.notPlayableReason(
                            trackId, trackToken, null, licenseToken != null);
            logger.warn("Not streaming " + trackId + ": "
                    + (reason != null ? reason.getMessage() : "no format was licensed"));
            return null;
        }
        // No licence token, or no quality to ask for: this track cannot be streamed at all.
        // The old code built a signed URL from AES-ECB here, a scheme Deezer retired; it
        // answered a URL that always failed at the CDN, which read as a network fault rather
        // than as "not licensed". Returning null says which one it is.
        logger.warn("Not streaming " + trackId + ": no licence token for this account");
        return null;
    }

    /**
     * The plan ceiling as the index positions in {@code DeezerFormat.LICENSED}, for callers
     * that only hold the account's quality setting.
     *
     * A bridge for callers holding only a settings quality number; the real ladder lives in
     * {@code core/deezer/DeezerFormat.kt}, which is the only place a format name appears.
     */
    static int planIndexForQuality(int quality) {
        if (quality == 9 || quality == 8) return 0;
        if (quality == 3) return 2;
        return 3;
    }

    public static String sanitize(String input) {
        return input.replaceAll("[\\\\/?*:%<>|\"]", "").replace("$", "\\$");
    }

    public static String generateFilename(String original, JSONObject publicTrack, JSONObject publicAlbum, int newQuality) throws Exception {
        original = original.replaceAll("%title%", sanitize(publicTrack.getString("title")));
        original = original.replaceAll("%album%", sanitize(publicTrack.getJSONObject("album").getString("title")));
        original = original.replaceAll("%artist%", sanitize(publicTrack.getJSONObject("artist").getString("name")));
        // Album might not be available
        try {
            original = original.replaceAll("%albumArtist%", sanitize(publicAlbum.getJSONObject("artist").getString("name")));
        } catch (Exception e) {
            original = original.replaceAll("%albumArtist%", sanitize(publicTrack.getJSONObject("artist").getString("name")));
        }

        //Artists
        StringBuilder artists = new StringBuilder();
        StringBuilder feats = new StringBuilder();
        for (int i=0; i<publicTrack.getJSONArray("contributors").length(); i++) {
            String artist = publicTrack.getJSONArray("contributors").getJSONObject(i).getString("name");
            if (!artists.toString().contains(artist))
                artists.append(", ").append(artist);
            if (i > 0 && !artists.toString().contains(artist) && !feats.toString().contains(artist))
                feats.append(", ").append(artist);
        }
        original = original.replaceAll("%artists%", sanitize(artists.toString()).substring(2));
        if (feats.length() >= 2)
            original = original.replaceAll("%feats%", sanitize(feats.toString()).substring(2));
        //Track number
        int trackNumber = publicTrack.getInt("track_position");
        original = original.replaceAll("%trackNumber%", Integer.toString(trackNumber));
        original = original.replaceAll("%0trackNumber%", String.format(java.util.Locale.ROOT, "%02d", trackNumber));
        //Year
        original = original.replaceAll("%year%", publicTrack.getString("release_date").substring(0, 4));
        original = original.replaceAll("%date%", publicTrack.getString("release_date"));

        //Remove leading dots
        original = original.replaceAll("/\\.+", "/");

        if (newQuality == 9) return original + ".flac";
        return original + ".mp3";
    }

    //Deezer patched something so getting metadata of user uploaded MP3s is not working anymore
    public static String generateUserUploadedMP3Filename(String original, String title) {
        String[] ignored = {"%feats%", "%trackNumber%", "%0trackNumber%", "%year%", "%date%", "%album%", "%artist%", "%artists%", "%albumArtist%"};
        for (String i : ignored) {
            original = original.replaceAll(i, "");
        }

        original = original.replace("%title%", sanitize(title));
        return original;
    }

    //Tag track with data from API

    //Create JSON file, privateJsonData = `song.getLyrics`

    static class QualityInfo {
        int quality;
        String md5origin;
        String mediaVersion;
        String trackId;
        String trackToken;
        int initialQuality;
        /** The account's format ceiling as a FORMATS index: 0 lossless, 2 MP3 320, 3 MP3 128. */
        int planIndex;
        DownloadLog logger;
        boolean encrypted;
        /** The format the broker actually licensed, e.g. {@code MP3_320}. */
        String format;
        /** Non-null only for a URL renewal that must preserve the original byte representation. */
        final String requiredFormat;

        QualityInfo(int quality, String trackId, String trackToken, String md5origin, String mediaVersion, DownloadLog logger) {
            this(quality, trackId, trackToken, md5origin, mediaVersion, planIndexForQuality(quality), logger, null);
        }

        QualityInfo(int quality, String trackId, String trackToken, String md5origin, String mediaVersion,
                int planIndex, DownloadLog logger) {
            this(quality, trackId, trackToken, md5origin, mediaVersion, planIndex, logger, null);
        }

        QualityInfo(int quality, String trackId, String trackToken, String md5origin, String mediaVersion,
                int planIndex, DownloadLog logger, String requiredFormat) {
            this.quality = quality;
            this.initialQuality = quality;
            this.planIndex = planIndex;
            this.trackId = trackId;
            this.trackToken = trackToken;
            this.mediaVersion = mediaVersion;
            this.md5origin = md5origin;
            this.logger = logger;
            this.requiredFormat = requiredFormat;
        }

        String fallback(Deezer deezer) {
            // Quality fallback - one walk down the licensed formats, best to worst, exactly as
            // Sonora's open_stream does over FORMATS (FLAC_24, FLAC, MP3_320, MP3_128). The walk
            // itself lives in Deezer.resolve(); this only supplies the account's ceiling.
            // No HEAD probe: signed CDN URLs can answer 403 to HEAD and 200 to GET, so a HEAD
            // check would wrongly kill a working stream.
            try {
                Deezer.Resolved resolved = requiredFormat == null
                        ? deezer.resolve(trackId, trackToken, md5origin, mediaVersion, quality, planIndex)
                        : deezer.resolvePinned(
                                trackId, trackToken, md5origin, mediaVersion, quality, planIndex, requiredFormat);
                if (resolved != null) {
                    this.encrypted = resolved.encrypted;
                    this.format = resolved.format;
                    return resolved.url;
                }
            } catch (Exception e) {
                logger.warn("Quality fallback failed! ID: " + trackId + " " + e);
            }

            //Track ID Fallback - Deezer serves a FALLBACK record for region-restricted tracks;
            //the fallback's own id and tokens are what play.
            try {
                JSONObject privateRaw = deezer.callGWAPI("deezer.pageTrack", "{\"sng_id\": \"" + trackId + "\"}");
                JSONObject privateJson = privateRaw.getJSONObject("results").getJSONObject("DATA");
                if (privateJson.has("FALLBACK")) {
                    String fallbackId = privateJson.getJSONObject("FALLBACK").getString("SNG_ID");
                    if (!fallbackId.equals(trackId)) {
                        JSONObject newPrivate = deezer.callGWAPI("song.getListData", "{\"sng_ids\": [" + fallbackId + "]}");
                        JSONObject trackData = newPrivate.getJSONObject("results").getJSONArray("data").getJSONObject(0);
                        trackId = trackData.getString("SNG_ID");
                        trackToken = trackData.getString("TRACK_TOKEN");
                        md5origin = trackData.getString("MD5_ORIGIN");
                        mediaVersion = trackData.getString("MEDIA_VERSION");
                        quality = initialQuality;
                        return fallback(deezer);
                    }
                }
            } catch (Exception e) {
                logger.error("ID fallback failed! ID: " + trackId + " " + e);
            }

            return null;
        }

    }
}
