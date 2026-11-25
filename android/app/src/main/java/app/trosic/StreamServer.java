package app.trosic;

import android.util.Log;

import java.io.BufferedInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Arrays;
import java.util.Objects;

import javax.net.ssl.HttpsURLConnection;

import app.trosic.core.crypto.DeezerCrypto;
import app.trosic.core.deezer.DeezerApi;
import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoHTTPD.Response.Status;

/**
 * The localhost stream proxy Trosic inherited from ReFreezer.
 *
 * The native rewrite briefly replaced it with a custom ExoPlayer DataSource. That path moved
 * Deezer's 2048-byte striped decryption onto a player thread that none of our JVM tests exercise,
 * and it killed the process instead of failing one track. This server is the version that ran in
 * ReFreezer for years: ExoPlayer asks for ordinary HTTP ranges on 127.0.0.1, and every request
 * is isolated here, so a bad CDN answer is a 404 for one track - never a dead app.
 *
 * It borrows the app's one authorized Deezer session on every request. A second handshake would
 * rotate the CSRF token underneath the UI, which is the exact race TrosicSession exists to stop.
 */
public class StreamServer {

    private static final String TAG = "TrosicStreamServer";
    private static final String HOST = "127.0.0.1";
    private static final int CHUNK = 2048;

    private final DownloadLog logger = new DownloadLog();
    private final Deezer deezer = new Deezer();
    private WebServer server;
    private int boundPort = -1;

    public StreamServer() {
        deezer.init(logger, "");
    }

    public void start() {
        try {
            // Port 0 lets the OS pick a free loopback port. A fixed 36958 collides with another
            // local service (or a stale socket after an update), and every song then fails.
            WebServer started = new WebServer(HOST, 0);
            started.start();
            server = started;
            boundPort = started.getListeningPort();
            Log.i(TAG, "stream server listening on " + HOST + ":" + boundPort);
        } catch (Exception e) {
            boundPort = -1;
            Log.e(TAG, "could not start the localhost stream server", e);
        }
    }

    /** The actual loopback port, or -1 when the bind failed. */
    public int port() {
        return boundPort;
    }

    public void stop() {
        WebServer current = server;
        server = null;
        boundPort = -1;
        if (current != null) current.stop();
    }

    public boolean isRunning() {
        return server != null && server.isAlive();
    }

    private class WebServer extends NanoHTTPD {
        WebServer(String hostname, int port) {
            super(hostname, port);
        }

        @Override
        public Response serve(IHTTPSession session) {
            if (session.getMethod() != Method.GET) {
                return newFixedLengthResponse(Status.METHOD_NOT_ALLOWED, MIME_PLAINTEXT, "GET only");
            }
            try {
                int startBytes = 0;
                boolean ranged = false;
                int end = -1;
                String rangeHeader = session.getHeaders().get("range");
                if (rangeHeader != null && rangeHeader.startsWith("bytes")) {
                    ranged = true;
                    String[] ranges = rangeHeader.split("=")[1].split("-");
                    startBytes = Integer.parseInt(ranges[0]);
                    if (ranges.length > 1 && !ranges[1].trim().isEmpty()) {
                        end = Integer.parseInt(ranges[1].trim());
                    }
                }
                if (session.getParameters().size() < 6) {
                    return newFixedLengthResponse(Status.INTERNAL_ERROR, MIME_PLAINTEXT,
                            "Invalid / missing stream parameters");
                }
                return stream(session, startBytes, end, ranged);
            } catch (Exception e) {
                Log.e(TAG, "bad stream request", e);
                return newFixedLengthResponse(Status.INTERNAL_ERROR, MIME_PLAINTEXT,
                        "Stream request failed");
            }
        }

        private Response stream(IHTTPSession session, int startBytes, int end, boolean ranged) {
            Deezer.QualityInfo quality;
            try {
                DeezerApi api = TrosicSession.INSTANCE.getApi();
                deezer.adoptSession(api.getArl(), api.getSid(), api.getToken(), api.getLicenseToken());
                quality = new Deezer.QualityInfo(
                        Integer.parseInt(parameter(session, "q")),
                        parameter(session, "streamTrackId"),
                        parameter(session, "trackToken"),
                        parameter(session, "md5origin"),
                        parameter(session, "mv"),
                        logger);
            } catch (Exception e) {
                Log.e(TAG, "invalid stream parameters", e);
                return newFixedLengthResponse(Status.NOT_FOUND, MIME_PLAINTEXT, "Invalid parameters");
            }

            String signed;
            try {
                signed = quality.fallback(deezer);
                if (signed == null) throw new IOException("no playable quality");
            } catch (Exception e) {
                logger.warn("No stream for " + quality.trackId + ": " + e);
                return newFixedLengthResponse(Status.NOT_FOUND, MIME_PLAINTEXT, "Track unavailable");
            }

            final int deezerStart = quality.encrypted ? startBytes - startBytes % CHUNK : startBytes;
            final int drop = quality.encrypted ? startBytes % CHUNK : 0;

            try {
                HttpsURLConnection connection = (HttpsURLConnection) new URL(signed).openConnection();
                connection.setConnectTimeout(10_000);
                connection.setReadTimeout(15_000);
                connection.setRequestMethod("GET");
                connection.setRequestProperty("User-Agent", Deezer.USER_AGENT);
                connection.setRequestProperty("Accept-Language", "*");
                connection.setRequestProperty("Accept", "*/*");
                connection.setRequestProperty("Range", "bytes=" + deezerStart + "-"
                        + (end == -1 ? "" : end));
                connection.connect();

                String mime = quality.quality == 9 ? "audio/flac" : "audio/mpeg";
                Response response;
                if (quality.encrypted) {
                    // One key per track, read once: the secret rotation must not swap keys
                    // halfway through a chunk and turn the rest of the song into noise.
                    final byte[] key = DeezerCrypto.INSTANCE.trackKey(quality.trackId);
                    InputStream plaintext = new BufferedInputStream(new FilterInputStream(connection.getInputStream()) {
                        int counter = deezerStart / CHUNK;
                        int skipped = drop;
                        byte[] ready = new byte[0];
                        int readyAt = 0;

                        @Override
                        public int read(byte[] buffer, int offset, int length) throws IOException {
                            if (length == 0) return 0;
                            while (readyAt >= ready.length) {
                                byte[] chunk = new byte[CHUNK];
                                int total = 0;
                                while (total < CHUNK) {
                                    int read = in.read(chunk, total, CHUNK - total);
                                    if (read < 0) break;
                                    total += read;
                                }
                                if (total == 0) return -1;
                                // Only whole chunks of a striped stream are encrypted.
                                if (total == CHUNK && counter % 3 == 0) {
                                    chunk = DeezerCrypto.INSTANCE.decryptChunk(key, chunk);
                                }
                                // A seek into an encrypted chunk asks us to drop the bytes that
                                // belong to the position before the one ExoPlayer requested.
                                ready = skipped > 0
                                        ? Arrays.copyOfRange(chunk, Math.min(skipped, total), total)
                                        : Arrays.copyOf(chunk, total);
                                skipped = 0;
                                readyAt = 0;
                                counter++;
                            }
                            int count = Math.min(length, ready.length - readyAt);
                            System.arraycopy(ready, readyAt, buffer, offset, count);
                            readyAt += count;
                            return count;
                        }
                    }, CHUNK);
                    response = newFixedLengthResponse(ranged ? Status.PARTIAL_CONTENT : Status.OK,
                            mime, plaintext, connection.getContentLength() - drop);
                } else {
                    response = newFixedLengthResponse(ranged ? Status.PARTIAL_CONTENT : Status.OK,
                            mime, connection.getInputStream(), connection.getContentLength());
                }

                if (ranged) {
                    long whole = (long) deezerStart + connection.getContentLength();
                    response.addHeader("Content-Range", "bytes " + startBytes + "-"
                            + (end == -1 ? whole - 1 : end) + "/" + whole);
                }
                response.addHeader("Accept-Ranges", "bytes");
                StreamInfoLog.INSTANCE.recordStream(parameter(session, "id"), quality.quality,
                        (long) deezerStart + connection.getContentLength());
                return response;
            } catch (Exception e) {
                Log.e(TAG, "upstream stream failed", e);
                return newFixedLengthResponse(Status.INTERNAL_ERROR, MIME_PLAINTEXT, "Download failed");
            }
        }

        private String parameter(IHTTPSession session, String name) {
            return Objects.requireNonNull(session.getParameters().get(name)).get(0);
        }
    }
}
