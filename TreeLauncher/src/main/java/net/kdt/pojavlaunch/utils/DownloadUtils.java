package net.kdt.pojavlaunch.utils;

import androidx.annotation.Nullable;

import com.treelaunch.zalith.feature.log.Logging;
import com.treelaunch.zalith.utils.DownloadHealth;
import com.treelaunch.zalith.utils.path.PathManager;
import com.treelaunch.zalith.utils.ZHTools;
import com.treelaunch.zalith.utils.path.UrlManager;

import net.kdt.pojavlaunch.Tools;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.concurrent.ThreadLocalRandom;

@SuppressWarnings("IOStreamConstructor")
public class DownloadUtils {
    public static void download(String url, OutputStream os) throws IOException {
        download(new URL(url), os);
    }

    public static void download(URL url, OutputStream os) throws IOException {
        IOException lastFailure = null;
        for (int attempt = 0; attempt < MAX_NETWORK_RETRIES; attempt++) {
            InputStream is = null;
            HttpURLConnection conn = null;
            boolean retryable = true;
            // Count the bytes written for this attempt. A retry must never append a second copy of
            // a partially transferred body onto the caller's stream, so once anything has been
            // written the attempt is not retried.
            long writtenThisAttempt = 0;
            try {
                conn = UrlManager.createHttpConnection(url);
                conn.setDoInput(true);
                conn.connect();
                int responseCode = conn.getResponseCode();
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    // 4xx means the file is not there (or the request is bad); retrying the exact
                    // same URL cannot help and only delays the fallback to the official source.
                    retryable = responseCode >= 500;
                    throw new IOException("Server returned HTTP " + responseCode
                            + ": " + conn.getResponseMessage());
                }
                is = conn.getInputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = is.read(buffer)) != -1) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new InterruptedIOException("Download cancelled");
                    }
                    os.write(buffer, 0, read);
                    writtenThisAttempt += read;
                }
                os.flush();
                return; // success
            } catch (InterruptedIOException e) {
                // SocketTimeoutException extends InterruptedIOException, but a timeout is a
                // recoverable network failure and must still use the retry path. Other interrupted
                // I/O is cancellation and must be propagated immediately.
                if (!(e instanceof SocketTimeoutException)) throw e;
                lastFailure = e;
                Logging.w("DownloadUtils", "Attempt " + (attempt + 1) + "/" + MAX_NETWORK_RETRIES
                        + " timed out for " + url + ": " + e.getMessage());
                if (writtenThisAttempt > 0) {
                    // A caller-owned stream cannot be truncated between attempts. Retrying after
                    // a partial timeout would append a duplicate prefix and corrupt the response.
                    throw new IOException("Download of " + url + " timed out after "
                            + writtenThisAttempt + " bytes", e);
                }
                if (attempt < MAX_NETWORK_RETRIES - 1) {
                    try {
                        Thread.sleep(backoffMillis(attempt));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            } catch (IOException e) {
                lastFailure = e;
                Logging.w("DownloadUtils", "Attempt " + (attempt + 1) + "/" + MAX_NETWORK_RETRIES
                        + " failed for " + url + ": " + e.getMessage());
                if (writtenThisAttempt > 0) {
                    // Partial data already reached the caller; retrying would corrupt the output.
                    throw new IOException("Download of " + url + " failed after "
                            + writtenThisAttempt + " bytes: " + e.getMessage(), e);
                }
                if (retryable && attempt < MAX_NETWORK_RETRIES - 1) {
                    try {
                        Thread.sleep(backoffMillis(attempt));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                } else {
                    break;
                }
            } finally {
                if (is != null) {
                    try {
                        is.close();
                    } catch (Exception e) {
                        Logging.e("DownloadUtils", Tools.printToString(e));
                    }
                }
                if (conn != null) conn.disconnect();
            }
        }
        throw new IOException("Unable to download from " + url + ": "
                + (lastFailure == null ? "unknown error" : lastFailure.getMessage()), lastFailure);
    }

    public static String downloadString(String url) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        download(url, bos);
        bos.close();
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    public static void downloadFile(String url, File out) throws IOException {
        FileUtils.ensureParentDirectory(out);
        try (FileOutputStream fileOutputStream = new FileOutputStream(out)) {
            download(url, fileOutputStream);
        } catch (IOException e) {
            // A mid-body failure leaves a truncated artifact behind. Delete it: ensureSha1 skips
            // existing files whose SHA1 is unknown, so the next install would silently accept the
            // partial file as complete and produce a broken game directory.
            org.apache.commons.io.FileUtils.deleteQuietly(out);
            throw e;
        }
    }

    /** Number of times a single URL is retried when DNS resolution or the connection fails. */
    private static final int MAX_NETWORK_RETRIES = 3;

    /**
     * Exponential-ish backoff WITH jitter. When a CDN stalls, dozens of download threads used to
     * wake up at exactly the same instant (1.5s / 3s) and hammer the recovered host together,
     * immediately re-stalling it. A small random offset spreads the retries out.
     */
    static long backoffMillis(int attempt) {
        long base = 1500L * (attempt + 1);
        return base + ThreadLocalRandom.current().nextInt(750);
    }

    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             Tools.DownloaderFeedback monitor) throws IOException {
        // Mod installers call this overload directly and have no mirror layer to fall back to,
        // so they keep all internal retries. DownloadMirror opts into fail-fast on a stall.
        downloadFileMonitored(urlInput, outputFile, buffer, monitor, false);
    }

    /**
     * @param failFastOnStall when true, a socket read stall is reported immediately instead of
     *                        retrying the same host three times. Only safe when the caller has a
     *                        second source to try (DownloadMirror).
     */
    public static void downloadFileMonitored(String urlInput, File outputFile, @Nullable byte[] buffer,
                                             Tools.DownloaderFeedback monitor,
                                             boolean failFastOnStall) throws IOException {
        FileUtils.ensureParentDirectory(outputFile);

        IOException lastFailure = null;
        for (int attempt = 0; attempt < MAX_NETWORK_RETRIES; attempt++) {
            HttpURLConnection conn = null;
            InputStream readStr = null;
            boolean retryable = true;
            try {
                // Use the configured connection (User-Agent, connect + read timeout) instead of a raw
                // openConnection(). The old code had no connect timeout, so a DNS stall could hang a
                // download thread indefinitely.
                conn = UrlManager.createHttpConnection(new URL(urlInput));
                conn.setDoInput(true);
                conn.connect();
                int responseCode = conn.getResponseCode();
                if (responseCode != HttpURLConnection.HTTP_OK) {
                    // 4xx means the file is not there (or the request is bad); retrying the exact
                    // same URL cannot help and only delays the fallback to the official source.
                    retryable = responseCode >= 500;
                    throw new IOException("Server returned HTTP " + responseCode
                            + ": " + conn.getResponseMessage());
                }
                readStr = conn.getInputStream();

                try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                    int current;
                    int overall = 0;
                    int length = conn.getContentLength();

                    if (buffer == null) buffer = new byte[65535];

                    while ((current = readStr.read(buffer)) != -1) {
                        // Cancel must stop the transfer mid-body, not after the whole file lands.
                        if (Thread.currentThread().isInterrupted()) {
                            throw new InterruptedIOException("Download cancelled");
                        }
                        overall += current;
                        fos.write(buffer, 0, current);
                        monitor.updateProgress(overall, length);
                    }
                    if (length >= 0 && overall != length) {
                        throw new IOException("Incomplete download: received " + overall
                                + " of " + length + " bytes from " + urlInput);
                    }
                }
                return; // success
            } catch (InterruptedIOException e) {
                // SocketTimeoutException extends InterruptedIOException, but a timeout is a
                // recoverable network failure and must still use the retry path. Other interrupted
                // I/O is cancellation and must be propagated immediately.
                if (!(e instanceof SocketTimeoutException)) {
                    org.apache.commons.io.FileUtils.deleteQuietly(outputFile);
                    throw e;
                }
                lastFailure = e;
                Logging.w("DownloadUtils", "Attempt " + (attempt + 1) + "/" + MAX_NETWORK_RETRIES
                        + " timed out for " + urlInput + ": " + e.getMessage());
                // A read stall on an already-connected host is a strong signal this host is bad
                // from this network. Retrying the SAME host twice more costs ~60s per file and
                // is what turns one flaky CDN into an install that takes hours. The mirror layer
                // is the right place to switch source, so hand the failure back immediately.
                // Direct callers (mod installers) keep the full retry loop.
                if (failFastOnStall || Thread.currentThread().isInterrupted()) {
                    break;
                }
                if (retryable && attempt < MAX_NETWORK_RETRIES - 1) {
                    try {
                        Thread.sleep(backoffMillis(attempt));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            } catch (IOException e) {
                lastFailure = e;
                Logging.w("DownloadUtils", "Attempt " + (attempt + 1) + "/" + MAX_NETWORK_RETRIES
                        + " failed for " + urlInput + ": " + e.getMessage());
                // A truncated body is transient and a fresh request often succeeds; give it one
                // more attempt even when the mirror layer asked for fail-fast on stalls.
                boolean truncated = DownloadHealth.INSTANCE.isTruncated(e);
                if (truncated) org.apache.commons.io.FileUtils.deleteQuietly(outputFile);
                if ((failFastOnStall && !truncated) || Thread.currentThread().isInterrupted()) {
                    break;
                }
                // A short backoff gives a flaky DNS/network a chance to recover before retrying.
                if (retryable && attempt < MAX_NETWORK_RETRIES - 1) {
                    try {
                        Thread.sleep(backoffMillis(attempt));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                } else {
                    break;
                }
            } finally {
                if (readStr != null) {
                    try {
                        readStr.close();
                    } catch (Exception ignored) { }
                }
                if (conn != null) conn.disconnect();
            }
        }
        // Never leave a truncated artifact that a later install can mistake for a complete file.
        org.apache.commons.io.FileUtils.deleteQuietly(outputFile);
        // All attempts were consumed; report the last error with the URL for a useful log.
        throw new IOException("Unable to download from " + urlInput + ": "
                + (lastFailure == null ? "unknown error" : lastFailure.getMessage()), lastFailure);
    }

    public static <T> T downloadStringCached(String url, String cacheName, boolean force, ParseCallback<T> parseCallback) throws IOException, ParseException{
        File cacheDestination = new File(PathManager.DIR_CACHE_STRING, cacheName);
        if (force && cacheDestination.exists()) org.apache.commons.io.FileUtils.deleteQuietly(cacheDestination);
        if (cacheDestination.isFile() && cacheDestination.canRead() &&
                ZHTools.getCurrentTimeMillis() < (cacheDestination.lastModified() + 86400000)) {
            try {
                String cachedString = Tools.read(new FileInputStream(cacheDestination));
                return parseCallback.process(cachedString);
            }catch(IOException e) {
                Logging.i("DownloadUtils", "Failed to read the cached file", e);
            }catch (ParseException e) {
                Logging.i("DownloadUtils", "Failed to parse the cached file", e);
            }
        }
        String urlContent = DownloadUtils.downloadString(url);
        // if we download the file and fail parsing it, we will yeet outta there
        // and not cache the unparseable sting. We will return this after trying to save the downloaded
        // string into cache
        T parseResult = parseCallback.process(urlContent);

        boolean tryWriteCache;
        if(cacheDestination.exists()) {
            tryWriteCache = cacheDestination.canWrite();
        } else {
            tryWriteCache = FileUtils.ensureParentDirectorySilently(cacheDestination);
        }

        if(tryWriteCache) try {
            Tools.write(cacheDestination.getAbsolutePath(), urlContent);
        }catch(IOException e) {
            Logging.i("DownloadUtils", "Failed to cache the string", e);
        }
        return parseResult;
    }

    private static <T> T downloadFile(Callable<T> downloadFunction) throws IOException{
        try {
            return downloadFunction.call();
        } catch (IOException e){
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static boolean verifyFile(File file, String sha1) {
        return file.exists() && Tools.compareSHA1(file, sha1);
    }

    public static <T> T ensureSha1(File outputFile, @Nullable String sha1, Callable<T> downloadFunction) throws IOException {
        // Skip if needed
        if(sha1 == null) {
            // A zero-byte file left behind by a killed process is not a valid cached artifact.
            if(outputFile.isFile() && outputFile.length() > 0) return null;
            else return downloadFile(downloadFunction);
        }

        int attempts = 0;
        boolean fileOkay = verifyFile(outputFile, sha1);
        T result = null;
        while (attempts < 5 && !fileOkay){
            attempts++;
            result = downloadFile(downloadFunction);
            fileOkay = verifyFile(outputFile, sha1);
        }
        if(!fileOkay) throw new SHA1VerificationException("SHA1 verifcation failed after 5 download attempts");
        return result;
    }

    /**
     * Get the content length for a given URL.
     * @param url the URL to get the length for
     * @return the length in bytes or -1 if not available
     * @throws IOException if an I/O error occurs.
     */
    public static long getContentLength(String url) throws IOException {
        HttpURLConnection urlConnection = UrlManager.createHttpConnection(new URL(url));
        try {
            urlConnection.setRequestMethod("HEAD");
            urlConnection.setDoInput(false);
            urlConnection.setDoOutput(false);
            urlConnection.connect();
            int responseCode = urlConnection.getResponseCode();
            if(responseCode >= 200 && responseCode <= 299) return urlConnection.getContentLength();
            return -1;
        } finally {
            urlConnection.disconnect();
        }
    }

    public interface ParseCallback<T> {
        T process(String input) throws ParseException;
    }
    public static class ParseException extends Exception {
        public ParseException(Exception e) {
            super(e);
        }
    }

    public static class SHA1VerificationException extends IOException {
        public SHA1VerificationException(String message) {
            super(message);
        }
    }
}
