package net.kdt.pojavlaunch.mirrors;

import androidx.annotation.Nullable;

import com.treelaunch.zalith.feature.log.Logging;
import com.treelaunch.zalith.setting.AllSettings;

import net.kdt.pojavlaunch.Tools;
import net.kdt.pojavlaunch.utils.DownloadUtils;

import java.io.File;
import java.io.IOException;
import java.net.ConnectException;
import java.net.MalformedURLException;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

public class DownloadMirror {
    public static final int DOWNLOAD_CLASS_LIBRARIES = 0;
    public static final int DOWNLOAD_CLASS_METADATA = 1;
    public static final int DOWNLOAD_CLASS_ASSETS = 2;

    private static final String URL_PROTOCOL_TAIL = "://";
    private static final String[] MIRROR_BMCLAPI = {
            "https://bmclapi2.bangbang93.com/maven",
            "https://bmclapi2.bangbang93.com",
            "https://bmclapi2.bangbang93.com/assets"
    };

    // ---- Host circuit breaker ----------------------------------------------------------
    // A stalled host costs EVERY queued file a full retry cascade (3 attempts x read timeout
    // plus backoff) before the other source is tried. With thousands of assets that turns one
    // stalling CDN into hours of near-only timeouts, so failures are remembered per host:
    // after HOST_FAILURE_THRESHOLD consecutive failures the host rests for HOST_COOLDOWN_MS
    // and the other source (mirror or official) is used straight away. A success clears it.
    static volatile long HOST_COOLDOWN_MS = 120_000L;
    private static final int HOST_FAILURE_THRESHOLD = 2;
    private static final ConcurrentHashMap<String, Integer> sHostFailures = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, Long> sHostCooldownUntil = new ConcurrentHashMap<>();
    // A host that alternates success and failure never reaches two CONSECUTIVE failures, yet is
    // still unhealthy. Count failures in a rolling window as a second trigger. A success clears
    // the consecutive counter (so one good file trusts the host again) but does NOT erase this
    // history: four failures in a minute trips the breaker even when successes are interleaved.
    static volatile long HOST_FAILURE_WINDOW_MS = 60_000L;
    private static final int HOST_WINDOW_FAILURE_LIMIT = 4;
    private static final ConcurrentHashMap<String, Deque<Long>> sRecentFailures = new ConcurrentHashMap<>();

    /** Called when a download from the URL's host failed; may put the host on cooldown. */
    static void recordHostFailure(String url) {
        String host = hostOf(url);
        if (host == null) return;
        if (sHostFailures.merge(host, 1, Integer::sum) >= HOST_FAILURE_THRESHOLD) {
            sHostCooldownUntil.put(host, System.currentTimeMillis() + HOST_COOLDOWN_MS);
        }
        long now = System.currentTimeMillis();
        Deque<Long> recent = sRecentFailures.computeIfAbsent(host, h -> new ArrayDeque<>());
        synchronized (recent) {
            while (!recent.isEmpty() && now - recent.peekFirst() > HOST_FAILURE_WINDOW_MS) {
                recent.removeFirst();
            }
            recent.addLast(now);
            if (recent.size() >= HOST_WINDOW_FAILURE_LIMIT) {
                sHostCooldownUntil.put(host, now + HOST_COOLDOWN_MS);
            }
        }
    }

    /** Called when a download from the URL's host succeeded; clears its consecutive failure state. */
    static void recordHostSuccess(String url) {
        String host = hostOf(url);
        if (host == null) return;
        sHostFailures.remove(host);
        sHostCooldownUntil.remove(host);
    }

    /** Clear all per-host health state. Call at the start of a fresh install session. */
    public static void resetHostHealth() {
        sHostFailures.clear();
        sHostCooldownUntil.clear();
        sRecentFailures.clear();
    }

    /** True when the host recently failed repeatedly and other downloads must skip it. */
    static boolean isHostCoolingDown(String url) {
        String host = hostOf(url);
        if (host == null) return false;
        Long until = sHostCooldownUntil.get(host);
        if (until == null) return false;
        if (until < System.currentTimeMillis()) {
            // Cooldown expired: reset the state so failures have to accumulate again.
            sHostCooldownUntil.remove(host, until);
            sHostFailures.remove(host);
            Deque<Long> recent = sRecentFailures.remove(host);
            if (recent != null) synchronized (recent) { recent.clear(); }
            return false;
        }
        return true;
    }

    private static String hostOf(String url) {
        try {
            return new URI(url).getHost();
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * True when the failure is "this host cannot be reached at all", as opposed to the file simply
     * being absent. `UnknownHostException` is the DNS case, which is exactly what users behind a
     * network that blocks or cannot resolve `resources.download.minecraft.net` see.
     */
    /** A 4xx means "this file is not on this host", not "the host is unhealthy". */
    private static boolean isClientError(Throwable failure) {
        for (Throwable t = failure; t != null; t = t.getCause()) {
            String message = t.getMessage();
            if (message != null && message.contains("HTTP 4")
                    && !message.contains("HTTP 408") && !message.contains("HTTP 429")) return true;
        }
        return false;
    }

    /**
     * When every source is cooling down, waiting briefly for the shortest cooldown and then
     * making one direct attempt is better than aborting the whole install without any request.
     */
    private static void waitBrieflyForCooldown() throws IOException {
        long waitMs = Long.MAX_VALUE;
        long now = System.currentTimeMillis();
        for (Long until : sHostCooldownUntil.values()) {
            long remaining = until - now;
            if (remaining > 0) waitMs = Math.min(waitMs, remaining);
        }
        if (waitMs == Long.MAX_VALUE) return;
        try {
            Thread.sleep(Math.min(waitMs, 1000L));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Download interrupted while sources were cooling down", e);
        }
    }

    private static boolean isUnreachable(Throwable failure) {
        Throwable current = failure;
        int guard = 0;
        while (current != null && guard++ < 8) {
            // Timeouts, resets ("Socket closed", "Connection reset") and TLS drops mean the official
            // host is not usable from this network right now, so the mirror is worth a try too.
            if (current instanceof UnknownHostException || current instanceof ConnectException
                    || current instanceof SocketTimeoutException || current instanceof SocketException
                    || current instanceof SSLException) {
                return true;
            }
            Throwable next = current.getCause();
            if (next == current) break;
            current = next;
        }
        return false;
    }

    /**
     * Map a Mojang URL onto the BMCLAPI mirror regardless of the selected download source. Used
     * only as a last resort, when the official host is completely unreachable.
     */
    private static String getFallbackMirrorUrl(int downloadClass, String mojangUrl) {
        try {
            int urlTail = getBaseUrlTail(mojangUrl);
            String baseUrl = mojangUrl.substring(0, urlTail);
            String path = mojangUrl.substring(urlTail);
            switch (downloadClass) {
                case DOWNLOAD_CLASS_ASSETS:
                case DOWNLOAD_CLASS_METADATA:
                    return MIRROR_BMCLAPI[downloadClass] + path;
                case DOWNLOAD_CLASS_LIBRARIES:
                    return mirrorLibraryUrl(baseUrl, path);
                default:
                    return null;
            }
        } catch (MalformedURLException | RuntimeException e) {
            return null;
        }
    }

    /**
     * Download a file with the current mirror. If the file is missing on the mirror,
     * fall back to the official source.
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @param outputFile The output file for the download
     * @param buffer The shared buffer
     * @param monitor The download monitor.
     */
    public static void downloadFileMirrored(int downloadClass, String urlInput, File outputFile,
                                            @Nullable byte[] buffer, Tools.DownloaderFeedback monitor) throws IOException {
        IOException lastFailure = null;
        boolean officialSkipped = false;

        // Try the mirror first (only when a mirror is actually selected and mapped to a different
        // URL). With the "default" source this is skipped entirely instead of pointlessly
        // requesting the exact same failing URL twice.
        String mirrorUrl = getMirrorMapping(downloadClass, urlInput);
        if (!mirrorUrl.equals(urlInput) && !isHostCoolingDown(mirrorUrl)) {
            try {
                DownloadUtils.downloadFileMonitored(mirrorUrl, outputFile, buffer, monitor, true);
                recordHostSuccess(mirrorUrl);
                return;
            } catch (IOException e) {
                if (!isClientError(e)) recordHostFailure(mirrorUrl);
                lastFailure = e;
                Logging.w("DownloadMirror", "Mirror download failed: " + mirrorUrl, e);
                Logging.i("DownloadMirror", "Falling back to the official source");
            }
        }

        // Official source. downloadFileMonitored already retries DNS/timeout errors internally.
        // When the host is cooling down (it just stalled repeatedly) skip it: one more guaranteed
        // 3x-timeout cascade against it helps nobody, the fallback mirror below is tried instead.
        if (!isHostCoolingDown(urlInput)) {
            try {
                DownloadUtils.downloadFileMonitored(urlInput, outputFile, buffer, monitor, true);
                recordHostSuccess(urlInput);
                return;
            } catch (IOException e) {
                if (!isClientError(e)) recordHostFailure(urlInput);
                // Surface the mirror error too if both failed, for a clearer log.
                if (lastFailure != null) e.addSuppressed(lastFailure);
                lastFailure = e;
            }
        } else {
            officialSkipped = true;
        }

        // Last resort: the official host itself is unreachable (DNS blocked, no route). Try the
        // public mirror even though the user selected the official source, so an install does not
        // die on "Unable to resolve host resources.download.minecraft.net".
        // A cancelled install also looks like a timeout or a "socket closed" failure, so the
        // interrupt flag must be honored here: falling back to the mirror after the user pressed
        // cancel would keep downloading instead of stopping.
        if (Thread.currentThread().isInterrupted()) {
            throw lastFailure != null ? lastFailure
                    : new IOException("Download cancelled while sources are in cooldown for " + urlInput);
        }
        if (lastFailure != null && !officialSkipped && !isUnreachable(lastFailure)) throw lastFailure;
        String fallbackUrl = getFallbackMirrorUrl(downloadClass, urlInput);
        if (fallbackUrl == null || fallbackUrl.equals(urlInput)) {
            throw lastFailure != null ? lastFailure
                    : new IOException("No download source is currently reachable for " + urlInput);
        }
        if (isHostCoolingDown(fallbackUrl)) {
            waitBrieflyForCooldown();
            Logging.w("DownloadMirror", "All sources were cooling down; retrying " + fallbackUrl + " once");
        }
        Logging.w("DownloadMirror", "Official host unreachable, trying mirror " + fallbackUrl);
        try {
            DownloadUtils.downloadFileMonitored(fallbackUrl, outputFile, buffer, monitor, true);
            recordHostSuccess(fallbackUrl);
        } catch (IOException fallbackFailure) {
            if (!isClientError(fallbackFailure)) recordHostFailure(fallbackUrl);
            if (lastFailure != null) fallbackFailure.addSuppressed(lastFailure);
            throw fallbackFailure;
        }
    }

    /**
     * Download a file with the current mirror. If the file is missing on the mirror,
     * fall back to the official source.
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @param outputFile The output file for the download
     */
    public static void downloadFileMirrored(int downloadClass, String urlInput, File outputFile) throws IOException {
        String mirrorUrl = getMirrorMapping(downloadClass, urlInput);
        IOException lastFailure = null;
        boolean officialSkipped = false;
        if (!mirrorUrl.equals(urlInput) && !isHostCoolingDown(mirrorUrl)) {
            try {
                DownloadUtils.downloadFile(mirrorUrl, outputFile);
                recordHostSuccess(mirrorUrl);
                return;
            } catch (IOException e) {
                if (!isClientError(e)) recordHostFailure(mirrorUrl);
                lastFailure = e;
                Logging.w("DownloadMirror", "Mirror download failed: " + mirrorUrl, e);
                Logging.i("DownloadMirror", "Falling back to default source");
            }
        }
        if (!isHostCoolingDown(urlInput)) {
            try {
                DownloadUtils.downloadFile(urlInput, outputFile);
                recordHostSuccess(urlInput);
                return;
            } catch (IOException e) {
                if (!isClientError(e)) recordHostFailure(urlInput);
                lastFailure = e;
            }
        } else {
            officialSkipped = true;
        }
        // Same guards as the monitored variant above: a failure that is not a "host unusable"
        // one (a 404) and a cancelled download must not trigger the fallback.
        if (Thread.currentThread().isInterrupted()
                || (lastFailure != null && !officialSkipped && !isUnreachable(lastFailure))) {
            throw lastFailure != null ? lastFailure
                    : new IOException("Download cancelled while sources are in cooldown for " + urlInput);
        }
        String fallbackUrl = getFallbackMirrorUrl(downloadClass, urlInput);
        if (fallbackUrl == null || fallbackUrl.equals(urlInput)) {
            throw lastFailure != null ? lastFailure
                    : new IOException("No download source is currently reachable for " + urlInput);
        }
        if (isHostCoolingDown(fallbackUrl)) {
            throw lastFailure != null ? lastFailure
                    : new IOException("All download sources are in cooldown for " + urlInput);
        }
        Logging.w("DownloadMirror", "Official host unreachable, trying mirror " + fallbackUrl);
        try {
            DownloadUtils.downloadFile(fallbackUrl, outputFile);
            recordHostSuccess(fallbackUrl);
        } catch (IOException fallbackFailure) {
            if (!isClientError(fallbackFailure)) recordHostFailure(fallbackUrl);
            if (lastFailure != null) fallbackFailure.addSuppressed(lastFailure);
            throw fallbackFailure;
        }
    }

    /**
     * Get the content length of a file on the current mirror. If the file is missing on the mirror,
     * or the mirror does not give out the length, request the length from the original source
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @return the length of the file denoted by the URL in bytes, or -1 if not available
     */
    public static long getContentLengthMirrored(int downloadClass, String urlInput) throws IOException {
        String mirrorUrl = getMirrorMapping(downloadClass, urlInput);
        if (!mirrorUrl.equals(urlInput)) {
            try {
                long length = DownloadUtils.getContentLength(mirrorUrl);
                if (length >= 1) return length;
                Logging.w("DownloadMirror", "Unable to get content length from mirror");
            } catch (IOException e) {
                Logging.w("DownloadMirror", "Content length request failed on mirror: " + mirrorUrl, e);
            }
        }
        try {
            return DownloadUtils.getContentLength(urlInput);
        } catch (IOException e) {
            // Same cancel guard as above: a cancelled download must not be retried on the mirror.
            if (!isUnreachable(e) || Thread.currentThread().isInterrupted()) throw e;
            String fallbackUrl = getFallbackMirrorUrl(downloadClass, urlInput);
            if (fallbackUrl == null || fallbackUrl.equals(urlInput)) throw e;
            Logging.w("DownloadMirror", "Content length: official host unreachable, trying mirror");
            return DownloadUtils.getContentLength(fallbackUrl);
        }
    }

    /**
     * Download a file as a string from the current mirror. If the file does not exist on the mirror
     * or the mirror returns an invalid string, request the file from the original source
     * @param downloadClass Class of the download. Can either be DOWNLOAD_CLASS_LIBRARIES,
     *                      DOWNLOAD_CLASS_METADATA or DOWNLOAD_CLASS_ASSETS
     * @param urlInput The original (Mojang) URL for the download
     * @return the contents of the downloaded file as a String.
     */
    public static String downloadStringMirrored(int downloadClass, String urlInput) throws IOException{
        String resultString = null;
        String mirrorUrl = getMirrorMapping(downloadClass, urlInput);
        if (!mirrorUrl.equals(urlInput)) {
            try {
                resultString = DownloadUtils.downloadString(mirrorUrl);
            } catch (IOException e) {
                // Any failure (DNS, timeout, 404) must fall back to the official source. Catching
                // only FileNotFoundException let an UnknownHostException escape and abort install.
                Logging.w("DownloadMirror", "Failed to download string from mirror: " + mirrorUrl, e);
            }
        }
        if(Tools.isValidString(resultString)) {
            return resultString;
        }else {
            Logging.w("DownloadMirror", "Downloaded string is invalid, falling back to default");
        }
        try {
            return DownloadUtils.downloadString(urlInput);
        } catch (IOException e) {
            // Same cancel guard as above: a cancelled download must not be retried on the mirror.
            if (!isUnreachable(e) || Thread.currentThread().isInterrupted()) throw e;
            String fallbackUrl = getFallbackMirrorUrl(downloadClass, urlInput);
            if (fallbackUrl == null || fallbackUrl.equals(urlInput)) throw e;
            Logging.w("DownloadMirror", "String download: official host unreachable, trying mirror");
            resultString = DownloadUtils.downloadString(fallbackUrl);
            if (Tools.isValidString(resultString)) return resultString;
            throw e;
        }
    }

    /**
     * Check if the current download source is a mirror and not an official source.
     * @return true if the source is a mirror, false otherwise
     */
    public static boolean isMirrored() {
        return !Objects.equals(AllSettings.getDownloadSource().getValue(), "default");
    }

    private static String[] getMirrorSettings() {
        switch (Objects.requireNonNull(AllSettings.getDownloadSource().getValue())) {
            case "bmclapi": return MIRROR_BMCLAPI;
            case "default":
            default:
                return null;
        }
    }

    private static String getMirrorMapping(int downloadClass, String mojangUrl) throws MalformedURLException{
        String[] mirrorSettings = getMirrorSettings();
        if(mirrorSettings == null) return mojangUrl;
        int urlTail = getBaseUrlTail(mojangUrl);
        String baseUrl = mojangUrl.substring(0, urlTail);
        String path = mojangUrl.substring(urlTail);
        switch(downloadClass) {
            case DOWNLOAD_CLASS_ASSETS:
            case DOWNLOAD_CLASS_METADATA:
                baseUrl = mirrorSettings[downloadClass];
                break;
            case DOWNLOAD_CLASS_LIBRARIES:
                String mapped = mirrorLibraryUrl(baseUrl, path);
                return mapped != null ? mapped : mojangUrl;
        }
        return baseUrl + path;
    }

    /**
     * Maps the three hosts that 1.20.1 actually downloads libraries from onto BMCLAPI.
     * Without this, piston-data.mojang.com (client jar) and repo1.maven.org (JNA AAR) had no
     * fallback at all and a blocked host failed the whole install.
     */
    private static String mirrorLibraryUrl(String baseUrl, String path) {
        if (baseUrl.endsWith("libraries.minecraft.net")) return MIRROR_BMCLAPI[DOWNLOAD_CLASS_LIBRARIES] + path;
        if (baseUrl.endsWith("piston-data.mojang.com")) return "https://bmclapi2.bangbang93.com" + path;
        if (baseUrl.endsWith("repo1.maven.org")) {
            String mavenPath = path.startsWith("/maven2") ? path.substring("/maven2".length()) : path;
            return "https://bmclapi2.bangbang93.com/maven" + mavenPath;
        }
        return null;
    }

    private static int getBaseUrlTail(String wholeUrl) throws MalformedURLException{
        int protocolNameEnd = wholeUrl.indexOf(URL_PROTOCOL_TAIL);
        if(protocolNameEnd == -1)
            throw new MalformedURLException("No protocol, or non path-based URL");
        protocolNameEnd += URL_PROTOCOL_TAIL.length();
        int hostnameEnd = wholeUrl.indexOf('/', protocolNameEnd);
        if(protocolNameEnd >= wholeUrl.length() || hostnameEnd == protocolNameEnd)
            throw new MalformedURLException("No hostname");
        if(hostnameEnd == -1) hostnameEnd = wholeUrl.length();
        return hostnameEnd;
    }
}
