package app.trosic;

import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Callable;

import javax.net.ssl.HttpsURLConnection;

import app.trosic.core.crypto.DeezerCrypto;
import app.trosic.core.deezer.DeezerApi;
import app.trosic.core.stream.ContentRange;
import app.trosic.core.stream.SonoraStream;
import app.trosic.core.stream.StreamFailure;
import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoHTTPD.Response.Status;

/**
 * The localhost stream proxy.
 *
 * Sonora's CDN layer absorbs connection drops and expired URLs *inside* the download, so the
 * player never sees them. This proxy is Trosic's equivalent: media3 gets an ordinary HTTP range
 * on 127.0.0.1, while the body below keeps the same track alive with Sonora's ladder - resume
 * from the first missing byte, renew the signed URL at most three times, 500 ms → 8 s backoff
 * inside a 45 s window. One resolve per track replaces the old gateway + HEAD round trip on
 * every ExoPlayer range, which is what made a healthy song fail at random.
 */
public class StreamServer {

    private static final String TAG = "TrosicStreamServer";
    private static final String HOST = "127.0.0.1";
    private static final int BLOCK = SonoraStream.BLOCK_BYTES;
    private static final int CACHE_LIMIT = 4;

    private final DownloadLog logger = new DownloadLog();
    private final Deezer deezer = new Deezer();
    private final StreamCache cache = new StreamCache();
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
        cache.clear();
        if (current != null) current.stop();
    }

    public boolean isRunning() {
        return server != null && server.isAlive();
    }

    private void adoptSharedSession() {
        DeezerApi api = TrosicSession.INSTANCE.getApi();
        deezer.adoptSession(api.getArl(), api.getSid(), api.getToken(), api.getLicenseToken());
    }

    /** One signed URL per playing track, reused by every range until the CDN refuses it. */
    private final class StreamState {
        final Deezer.QualityInfo quality;
        String signedUrl;
        int renewalsLeft = SonoraStream.RENEWALS;

        StreamState(Deezer.QualityInfo quality, String signedUrl) {
            this.quality = quality;
            this.signedUrl = signedUrl;
        }

        synchronized String url() {
            return signedUrl;
        }

        synchronized int quality() {
            return quality.quality;
        }

        synchronized String effectiveTrackId() {
            return quality.trackId;
        }

        synchronized boolean encrypted() {
            return quality.encrypted;
        }

        /** A 403/410 means the URL died, not the track. Ask for one fresh URL, at most 3 times. */
        synchronized boolean renew() {
            if (renewalsLeft <= 0) return false;
            try {
                adoptSharedSession();
                String fresh = quality.fallback(deezer);
                if (fresh == null) return false;
                signedUrl = fresh;
                renewalsLeft--;
                return true;
            } catch (Exception e) {
                logger.warn("stream renewal failed: " + SonoraStream.withoutUrl(e.toString()));
                return false;
            }
        }
    }

    /** Small LRU so a token rotation or a long listening session cannot grow it without bound. */
    private final class StreamCache {
        private final LinkedHashMap<String, StreamState> entries =
                new LinkedHashMap<>(CACHE_LIMIT * 2, 0.75f, true);

        synchronized StreamState resolve(String key, Callable<StreamState> resolver) throws Exception {
            StreamState existing = entries.get(key);
            if (existing != null) return existing;
            StreamState resolved = resolver.call();
            if (resolved == null) throw new IOException("no playable stream");
            entries.put(key, resolved);
            while (entries.size() > CACHE_LIMIT) {
                Iterator<String> oldest = entries.keySet().iterator();
                oldest.next();
                oldest.remove();
            }
            return resolved;
        }

        synchronized void clear() {
            entries.clear();
        }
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
                long startBytes = 0;
                boolean ranged = false;
                long end = -1;
                String rangeHeader = session.getHeaders().get("range");
                if (rangeHeader != null && rangeHeader.toLowerCase().startsWith("bytes")) {
                    ranged = true;
                    String[] ranges = rangeHeader.split("=", 2)[1].split("-", -1);
                    startBytes = Long.parseLong(ranges[0].trim());
                    if (ranges.length > 1 && !ranges[1].trim().isEmpty()) {
                        end = Long.parseLong(ranges[1].trim());
                    }
                }
                if (session.getParameters().size() < 6) {
                    return newFixedLengthResponse(Status.INTERNAL_ERROR, MIME_PLAINTEXT,
                            "Invalid / missing stream parameters");
                }
                return stream(session, startBytes, end, ranged);
            } catch (Exception e) {
                Log.e(TAG, "bad stream request: " + SonoraStream.withoutUrl(e.toString()));
                return newFixedLengthResponse(Status.INTERNAL_ERROR, MIME_PLAINTEXT,
                        "Stream request failed");
            }
        }

        private Response stream(IHTTPSession session, long startBytes, long end, boolean ranged) {
            String key = String.join("\u0000",
                    parameter(session, "q"), parameter(session, "id"),
                    parameter(session, "streamTrackId"), parameter(session, "trackToken"),
                    parameter(session, "mv"), parameter(session, "md5origin"));

            StreamState state;
            try {
                state = cache.resolve(key, () -> {
                    adoptSharedSession();
                    Deezer.QualityInfo quality = new Deezer.QualityInfo(
                            Integer.parseInt(parameter(session, "q")),
                            parameter(session, "streamTrackId"),
                            parameter(session, "trackToken"),
                            parameter(session, "md5origin"),
                            parameter(session, "mv"),
                            logger);
                    String url = quality.fallback(deezer);
                    if (url == null) throw new IOException("no playable quality");
                    return new StreamState(quality, url);
                });
            } catch (Exception e) {
                logger.warn("No stream for " + parameter(session, "id") + ": "
                        + SonoraStream.withoutUrl(e.toString()));
                return newFixedLengthResponse(Status.NOT_FOUND, MIME_PLAINTEXT, "Track unavailable");
            }

            // Only whole stripes can be decrypted. A seek into one drops the prefix on the way
            // out, but the byte numbering of the cipher stream still starts at the stripe.
            long cipherStart = state.encrypted()
                    ? startBytes - startBytes % BLOCK : startBytes;
            int drop = state.encrypted() ? (int) (startBytes % BLOCK) : 0;

            RangeBody body;
            try {
                body = new RangeBody(state, cipherStart, end);
            } catch (IOException e) {
                logger.warn("Stream died for " + parameter(session, "id") + ": "
                        + SonoraStream.withoutUrl(e.toString()));
                return newFixedLengthResponse(Status.NOT_FOUND, MIME_PLAINTEXT, "Track unavailable");
            }

            long plainLength = body.cipherLength() - drop;
            if (plainLength <= 0) {
                return newFixedLengthResponse(Status.NOT_FOUND, MIME_PLAINTEXT, "Track unavailable");
            }
            InputStream plaintext = state.encrypted()
                    ? new StripedBody(body, state, cipherStart, drop) : body;
            String mime = state.quality() == 9 ? "audio/flac" : "audio/mpeg";

            Response response = newFixedLengthResponse(ranged ? Status.PARTIAL_CONTENT : Status.OK,
                    mime, plaintext, plainLength);
            if (ranged) {
                long whole = body.total() > 0 ? body.total() : body.cipherLength() + cipherStart;
                response.addHeader("Content-Range", "bytes " + startBytes + "-"
                        + (startBytes + plainLength - 1) + "/" + whole);
            }
            response.addHeader("Accept-Ranges", "bytes");
            StreamInfoLog.INSTANCE.recordStream(parameter(session, "id"), state.quality(),
                    body.cipherLength());
            return response;
        }

        private String parameter(IHTTPSession session, String name) {
            return Objects.requireNonNull(session.getParameters().get(name)).get(0);
        }
    }

    /**
     * A ranged CDN download that resumes from the first missing byte. Every retry asks for
     * `cipherStart + delivered`, never for the whole file again, and a range answered from a
     * different byte is fatal: two files must never be spliced into one song.
     */
    private final class RangeBody extends InputStream {
        private final StreamState state;
        private final long from;
        private final long requestedEnd;
        private long available = -1;
        private HttpURLConnection connection;
        private InputStream upstream;
        private long delivered;
        private long responseRemaining;
        private long total = -1;
        private long firstFailureNanos = Long.MIN_VALUE;
        private int failureIndex;

        RangeBody(StreamState state, long from, long requestedEnd) throws IOException {
            this.state = state;
            this.from = from;
            this.requestedEnd = requestedEnd;
            connect();
            if (available <= 0) throw new IOException("empty stream");
        }

        private void connect() throws IOException {
            while (true) {
                long at = from + delivered;
                if (available >= 0 && at >= from + available) return;
                closeCurrent();

                HttpURLConnection next = null;
                try {
                    next = (HttpsURLConnection) new URL(state.url()).openConnection();
                    next.setConnectTimeout(SonoraStream.MEDIA_CONNECT_MS);
                    next.setReadTimeout(SonoraStream.MEDIA_STALL_MS);
                    next.setRequestMethod("GET");
                    next.setRequestProperty("User-Agent", Deezer.USER_AGENT);
                    next.setRequestProperty("Accept-Language", "*");
                    next.setRequestProperty("Accept", "*/*");
                    next.setRequestProperty("Range", "bytes=" + at + "-"
                            + (requestedEnd < 0 ? "" : requestedEnd));
                    next.connect();

                    int status = next.getResponseCode();
                    StreamFailure kind = SonoraStream.classifyStatus(status);
                    if (status >= 400) {
                        consumeError(next);
                        closeQuietly(next);
                        if (kind == StreamFailure.EXPIRED && state.renew()) {
                            closeQuietly(next);
                            continue;
                        }
                        if (kind == StreamFailure.PASSING) {
                            retryOrThrow(new IOException("cdn answered " + status));
                            continue;
                        }
                        throw new FinalStreamException("cdn refused the stream with " + status);
                    }

                    long count;
                    if (status == HttpURLConnection.HTTP_PARTIAL) {
                        ContentRange range = SonoraStream.contentRange(next.getHeaderField("Content-Range"));
                        if (range == null || range.getStart() != at) {
                            throw new FinalStreamException("cdn answered outside the requested byte");
                        }
                        if (total > 0 && range.getTotal() != null && range.getTotal() != total) {
                            throw new FinalStreamException("cdn changed the file length");
                        }
                        if (range.getTotal() != null) total = range.getTotal();
                        count = range.getEnd() - range.getStart() + 1;
                    } else if (at == 0) {
                        long length = next.getContentLengthLong();
                        if (length < 0) {
                            throw new FinalStreamException("cdn did not say how long the stream is");
                        }
                        total = length;
                        count = length;
                    } else {
                        throw new FinalStreamException("cdn cannot start a download part way");
                    }

                    long wanted;
                    if (available >= 0) {
                        wanted = available - delivered;
                    } else if (requestedEnd >= 0) {
                        wanted = requestedEnd - at + 1;
                        if (total > 0) wanted = Math.min(wanted, total - at);
                    } else if (total > 0) {
                        wanted = total - at;
                    } else {
                        wanted = count;
                    }
                    responseRemaining = Math.min(count, wanted);
                    if (responseRemaining <= 0) {
                        if (available < 0) available = 0;
                        closeQuietly(next);
                        return;
                    }
                    if (available < 0) {
                        // The first answer fixes the length of this download. Later reconnects
                        // must deliver exactly the remaining bytes of *this* file.
                        available = requestedEnd >= 0
                                ? (total > 0
                                    ? Math.min(requestedEnd + 1, total) - from
                                    : requestedEnd + 1 - from)
                                : (total > 0 ? total - from : responseRemaining);
                        responseRemaining = Math.min(responseRemaining, available);
                    }
                    connection = next;
                    upstream = next.getInputStream();
                    return;
                } catch (FinalStreamException fatal) {
                    closeQuietly(next);
                    throw fatal;
                } catch (IOException e) {
                    closeQuietly(next);
                    retryOrThrow(e);
                }
            }
        }

        /** How many cipher bytes this response is allowed to hand to media3. */
        private long plainAvailable() {
            return available;
        }

        private static final class FinalStreamException extends IOException {
            FinalStreamException(String message) {
                super(message);
            }
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            while (true) {
                long left = plainAvailable() - delivered;
                if (left <= 0) return -1;
                if (upstream == null) connect();
                if (upstream == null) return -1;
                int want = (int) Math.min(Math.min(length, left), responseRemaining);
                if (want <= 0) {
                    closeCurrent();
                    resetAfterBoundary();
                    continue;
                }
                IOException failure = null;
                try {
                    int read = upstream.read(buffer, offset, want);
                    if (read > 0) {
                        delivered += read;
                        responseRemaining -= read;
                        if (responseRemaining == 0) {
                            closeCurrent();
                            resetAfterBoundary();
                        }
                        return read;
                    }
                    if (read < 0) {
                        failure = new IOException("cdn stream ended "
                                + (plainAvailable() - delivered) + " bytes early");
                    }
                } catch (IOException e) {
                    failure = e;
                }
                closeCurrent();
                retryOrThrow(failure != null ? failure : new IOException("cdn stream stalled"));
            }
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        private void resetAfterBoundary() {
            // A planned range boundary is not a failure: it starts a fresh 45 s window.
            if (delivered < plainAvailable()) {
                firstFailureNanos = Long.MIN_VALUE;
                failureIndex = 0;
            }
        }

        private void retryOrThrow(IOException error) throws IOException {
            if (firstFailureNanos == Long.MIN_VALUE) firstFailureNanos = System.nanoTime();
            if (SonoraStream.windowExpired(firstFailureNanos, System.nanoTime())) throw error;
            long delay = SonoraStream.retryDelayMs(failureIndex++);
            try {
                Thread.sleep(delay);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw error;
            }
        }

        private void closeCurrent() {
            closeQuietly(upstream);
            closeQuietly(connection);
            upstream = null;
            connection = null;
        }

        long cipherLength() {
            return available;
        }

        long total() {
            return total;
        }

        @Override
        public void close() {
            closeCurrent();
        }

        private void consumeError(HttpURLConnection failed) {
            try {
                InputStream error = failed.getErrorStream();
                if (error != null) error.close();
            } catch (IOException ignored) {
                // The response status is all the classification needs.
            }
        }
    }

    private static void closeQuietly(InputStream stream) {
        if (stream == null) return;
        try {
            stream.close();
        } catch (IOException ignored) {
            // Closing a dead socket cannot make the stream any deader.
        }
    }

    private static void closeQuietly(HttpURLConnection connection) {
        if (connection == null) return;
        try {
            connection.disconnect();
        } catch (RuntimeException ignored) {
            // Disconnect is best effort; the body is already closed.
        }
    }

    /** Decrypts whole stripes on the way to media3, as Sonora's `Striped` reader does. */
    private final class StripedBody extends InputStream {
        private final RangeBody source;
        private final StreamState state;
        private final long firstBlock;
        private int drop;
        private long blockIndex;
        private byte[] pending = new byte[0];
        private int pendingAt;

        StripedBody(RangeBody source, StreamState state, long cipherStart, int drop) {
            this.source = source;
            this.state = state;
            this.firstBlock = cipherStart / BLOCK;
            this.blockIndex = firstBlock;
            this.drop = drop;
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) return 0;
            while (pendingAt >= pending.length) {
                byte[] block = new byte[BLOCK];
                int read = 0;
                while (read < BLOCK) {
                    int n = source.read(block, read, BLOCK - read);
                    if (n < 0) break;
                    read += n;
                }
                if (read == 0) return -1;
                byte[] out = block;
                if (read == BLOCK && (blockIndex - firstBlock) % SonoraStream.STRIPE == 0) {
                    out = DeezerCrypto.INSTANCE.decryptChunk(key(), block);
                }
                blockIndex++;
                if (drop > 0) {
                    int skip = Math.min(drop, read);
                    drop -= skip;
                    pending = Arrays.copyOfRange(out, skip, read);
                } else {
                    pending = out == block && read == BLOCK ? block : Arrays.copyOf(out, read);
                }
                pendingAt = 0;
            }
            int count = Math.min(length, pending.length - pendingAt);
            System.arraycopy(pending, pendingAt, buffer, offset, count);
            pendingAt += count;
            return count;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        private byte[] key() {
            synchronized (state) {
                // A renewal may carry a different effective id (FALLBACK). Read the key once per
                // stripe so nobody can swap it halfway through a block.
                return DeezerCrypto.INSTANCE.trackKey(state.quality.trackId);
            }
        }

        @Override
        public void close() throws IOException {
            source.close();
        }
    }
}
