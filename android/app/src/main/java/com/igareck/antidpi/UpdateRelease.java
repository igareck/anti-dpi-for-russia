/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class UpdateRelease {
    private static final String REPO = "/igareck/anti-dpi-for-russia";
    private static final String LATEST = "https://api.github.com/repos" + REPO + "/releases/latest";
    private static final long APK_LIMIT = 128L * 1024 * 1024;
    private static final int TOO_MANY_REQUESTS = 429;
    final String url, name, digest;
    final long code, size;
    final int minSdk;

    private UpdateRelease(String url, String name, long code, int minSdk, long size, String digest) {
        this.url = url;
        this.name = name;
        this.code = code;
        this.minSdk = minSdk;
        this.size = size;
        this.digest = digest;
    }

    static final class CheckResult {
        final UpdateRelease release;
        final String etag;

        CheckResult(UpdateRelease release, String etag) {
            this.release = release;
            this.etag = etag;
        }
    }

    static final class HttpFailure extends IOException {
        final int status;
        final long retryAt;

        HttpFailure(int status, long retryAt, String message) {
            super(message);
            this.status = status;
            this.retryAt = retryAt;
        }
    }

    static CheckResult latest(String packageName, CheckResult previous) throws IOException, JSONException {
        HttpURLConnection connection = connect(new URL(LATEST), true, null, previous == null ? null : previous.etag);
        JSONObject release;
        String etag;
        try {
            if (connection.getResponseCode() == HttpURLConnection.HTTP_NOT_MODIFIED) return previous;
            etag = connection.getHeaderField("ETag");
            try (InputStream input = connection.getInputStream()) {
                release = new JSONObject(new String(ApkVersion.readBounded(input, 512 * 1024),
                        StandardCharsets.UTF_8));
            }
        } finally {
            connection.disconnect();
        }
        JSONArray assets = release.getJSONArray("assets");
        UpdateRelease newest = null;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String filename = asset.optString("name").toLowerCase(Locale.ROOT);
            if (!filename.startsWith("igareck_antidpi_") || !filename.contains("_android_")
                    || !filename.contains("_universal") || !filename.endsWith(".apk")) continue;
            URL download = new URL(asset.getString("browser_download_url"));
            if (!officialAsset(download)) throw new IOException("Unexpected Android asset location");
            long size = asset.getLong("size");
            String digest = asset.optString("digest", "").toLowerCase(Locale.ROOT);
            if ("null".equals(digest)) digest = "";
            if (size <= 0 || size > APK_LIMIT || !digest.isEmpty() && !digest.matches("sha256:[0-9a-f]{64}")) {
                throw new IOException("Invalid Android asset metadata");
            }
            ApkVersion version = ApkVersion.fromPrefix(prefix(download, size));
            if (!packageName.equals(version.packageName)) throw new IOException("Unexpected update APK package");
            if (newest == null || version.code > newest.code) {
                newest = new UpdateRelease(download.toExternalForm(), version.name, version.code, version.minSdk, size, digest);
            }
        }
        return new CheckResult(newest, etag);
    }

    private static byte[] prefix(URL url, long size) throws IOException {
        int length = (int) Math.min(size, ApkVersion.PREFIX_LIMIT);
        HttpURLConnection connection = connect(url, false, "bytes=0-" + (length - 1), null);
        try (InputStream input = connection.getInputStream()) {
            String range = connection.getHeaderField("Content-Range");
            if (connection.getResponseCode() == HttpURLConnection.HTTP_PARTIAL
                    && (range == null || !range.startsWith("bytes 0-"))) throw new IOException("Invalid APK prefix range");
            ByteArrayOutputStream result = new ByteArrayOutputStream(length);
            byte[] buffer = new byte[8192];
            while (result.size() < length) {
                int count = input.read(buffer, 0, Math.min(buffer.length, length - result.size()));
                if (count < 0) break;
                result.write(buffer, 0, count);
            }
            return result.toByteArray();
        } finally {
            connection.disconnect();
        }
    }

    void download(File file, IntConsumer progress) throws IOException {
        URL source = new URL(url);
        if (!officialAsset(source)) throw new IOException("Unexpected Android asset location");
        HttpURLConnection connection = connect(source, false, null, null);
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            try (DigestInputStream input = new DigestInputStream(connection.getInputStream(), hash);
                    FileOutputStream out = new FileOutputStream(file)) {
                long total = 0;
                int previous = 0;
                byte[] buffer = new byte[32768];
                for (int count; (count = input.read(buffer)) != -1;) {
                    total += count;
                    if (total > size) throw new IOException("Update is larger than advertised");
                    out.write(buffer, 0, count);
                    int current = (int) Math.min(99, total * 100 / size);
                    if (current != previous) {
                        progress.accept(current);
                        previous = current;
                    }
                }
                if (total != size) throw new IOException("Incomplete update APK");
                if (!digest.isEmpty() && !digest.equals("sha256:" + hex(hash.digest()))) {
                    throw new IOException("Update ZIP hash mismatch");
                }
            }
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        } finally {
            connection.disconnect();
        }
    }

    private static String hex(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        String digits = "0123456789abcdef";
        for (int i = 0; i < bytes.length; i++) {
            result[i * 2] = digits.charAt((bytes[i] & 255) >>> 4);
            result[i * 2 + 1] = digits.charAt(bytes[i] & 15);
        }
        return new String(result);
    }

    String serialize() throws JSONException {
        return new JSONObject().put("url", url).put("name", name).put("code", code)
                .put("sdk", minSdk).put("size", size).put("digest", digest).toString();
    }

    static UpdateRelease restore(String data) throws JSONException {
        JSONObject value = new JSONObject(data);
        return new UpdateRelease(value.getString("url"), value.getString("name"), value.getLong("code"),
                value.getInt("sdk"), value.getLong("size"), value.getString("digest"));
    }

    private static HttpURLConnection connect(URL url, boolean api, String range, String etag) throws IOException {
        for (int hop = 0; hop <= 4; hop++) {
            boolean allowed = api ? LATEST.equals(url.toExternalForm()) : officialAsset(url) || downloadCdn(url);
            if (!allowed) throw new IOException("Unexpected update redirect");
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(20000);
            connection.setUseCaches(false);
            connection.setRequestProperty("User-Agent", "Igareck-AntiDPI-Android");
            connection.setRequestProperty("Accept-Encoding", "identity");
            connection.setRequestProperty("Accept", api ? "application/vnd.github+json" : "application/octet-stream");
            if (api) connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
            if (etag != null) connection.setRequestProperty("If-None-Match", etag);
            if (range != null) connection.setRequestProperty("Range", range);
            try {
                int status = connection.getResponseCode();
                if (status == HttpURLConnection.HTTP_OK || range != null && status == HttpURLConnection.HTTP_PARTIAL
                        || etag != null && status == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    return connection;
                }
                String target = connection.getHeaderField("Location");
                if (status < 300 || status > 399 || api || target == null) {
                    throw httpFailure(connection, url.getHost(), status, api);
                }
                url = new URL(url, target);
            } catch (IOException | RuntimeException e) {
                connection.disconnect();
                throw e;
            }
            connection.disconnect();
        }
        throw new IOException("Too many update redirects");
    }

    private static HttpFailure httpFailure(HttpURLConnection connection, String host, int status, boolean api) {
        long remaining = connection.getHeaderFieldLong("X-RateLimit-Remaining", -1);
        long reset = connection.getHeaderFieldLong("X-RateLimit-Reset", -1);
        long delay = connection.getHeaderFieldLong("Retry-After", -1);
        long retryDate = delay < 0 ? connection.getHeaderFieldDate("Retry-After", -1) : -1;
        String requestId = connection.getHeaderField("X-GitHub-Request-Id");
        if (requestId == null || !requestId.matches("[a-zA-Z0-9:-]{1,96}")) requestId = "unknown";
        boolean limited = status == TOO_MANY_REQUESTS || status == HttpURLConnection.HTTP_FORBIDDEN
                && (remaining == 0 || delay >= 0 || retryDate >= 0 || api && rateLimitResponse(connection));
        long retryAt = 0;
        if (limited) {
            long now = System.currentTimeMillis();
            retryAt = Math.max(remaining == 0 ? TimeUnit.SECONDS.toMillis(reset) : 0, retryDate);
            if (delay >= 0) {
                retryAt = Math.max(retryAt, now + Math.min(TimeUnit.SECONDS.toMillis(delay), Long.MAX_VALUE - now));
            }
            if (retryAt <= now) retryAt = now + TimeUnit.MINUTES.toMillis(1);
        }
        return new HttpFailure(status, retryAt, "GitHub update HTTP " + status + " from " + host
                + " (requestId=" + requestId + ", remaining=" + remaining + ", reset=" + reset
                + ", retryAfterSeconds=" + delay + ", retryAtMs=" + retryAt + ")");
    }

    private static boolean rateLimitResponse(HttpURLConnection connection) {
        try (InputStream error = connection.getErrorStream()) {
            if (error == null) return false;
            JSONObject body = new JSONObject(new String(ApkVersion.readBounded(error, 4096), StandardCharsets.UTF_8));
            String message = body.optString("message").toLowerCase(Locale.ROOT);
            return message.contains("rate limit") || message.contains("abuse detection");
        } catch (IOException | JSONException ignored) {
            return false;
        }
    }

    private static boolean https(URL url) {
        return "https".equals(url.getProtocol()) && url.getUserInfo() == null
                && (url.getPort() == -1 || url.getPort() == 443);
    }

    private static boolean officialAsset(URL url) {
        return https(url) && "github.com".equals(url.getHost())
                && url.getPath().startsWith(REPO + "/releases/download/");
    }

    private static boolean downloadCdn(URL url) {
        String host = url.getHost();
        return https(url) && ("release-assets.githubusercontent.com".equals(host)
                || "objects.githubusercontent.com".equals(host) || "github-releases.githubusercontent.com".equals(host));
    }
}
