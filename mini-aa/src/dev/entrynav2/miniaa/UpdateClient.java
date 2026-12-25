package dev.entrynav2.miniaa;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the newest EntryNav2-AA release on GitHub and downloads its head-unit archive.
 *
 * The app itself stays the same: a new release only needs a new GitHub release with the archive and its .sha256
 * file. The JSON is read with MiniJson so this class also runs in the PC test without Android.
 */
final class UpdateClient {
    static final String DEFAULT_RELEASES_URL =
            "https://api.github.com/repos/daMustermann/EntryNav2-AA/releases?per_page=30";

    private static final long MAX_RELEASE_JSON = 2L * 1024 * 1024;
    private static final long MAX_ARCHIVE_BYTES = 16L * 1024 * 1024;
    private static final Pattern ARCHIVE_NAME =
            Pattern.compile("^(?:entrynav2-aa|aa-entrynav)-(.+)-armhf\\.tar$");
    private static final Pattern DIGEST = Pattern.compile("^sha256:([0-9a-fA-F]{64})$");

    interface Progress {
        void onProgress(int percent);
    }

    static final class Release {
        final String version;
        final String tag;
        final String assetName;
        final String assetUrl;
        final String checksumUrl;
        final String digest;
        final long size;
        final boolean prerelease;

        Release(
                String version,
                String tag,
                String assetName,
                String assetUrl,
                String checksumUrl,
                String digest,
                long size,
                boolean prerelease) {
            this.version = version;
            this.tag = tag;
            this.assetName = assetName;
            this.assetUrl = assetUrl;
            this.checksumUrl = checksumUrl;
            this.digest = digest;
            this.size = size;
            this.prerelease = prerelease;
        }
    }

    private final String releasesUrl;
    private final String userAgent;

    UpdateClient() {
        this(DEFAULT_RELEASES_URL, "Mini-AA");
    }

    UpdateClient(String releasesUrl, String userAgent) {
        this.releasesUrl = releasesUrl;
        this.userAgent = userAgent;
    }

    /** The newest published release with a head-unit archive, or null when there is none yet. */
    Release latest() throws IOException {
        final String body = getText(releasesUrl, MAX_RELEASE_JSON, "application/vnd.github+json");
        final Object root = MiniJson.parse(body);
        if (!(root instanceof List)) {
            throw new IOException("The release list is not a JSON array.");
        }
        Release best = null;
        for (Object item : (List<?>) root) {
            if (!(item instanceof Map)) {
                continue;
            }
            final Release release = releaseFrom((Map<?, ?>) item);
            if (release == null) {
                continue;
            }
            if (best == null) {
                best = release;
                continue;
            }
            final int order = ReleaseVersion.compare(release.version, best.version);
            if (order > 0 || (order == 0 && best.prerelease && !release.prerelease)) {
                best = release;
            }
        }
        return best;
    }

    /** Download the release's archive and check its SHA-256 checksum. */
    byte[] download(Release release, Progress progress) throws IOException {
        final byte[] data = getBytes(release.assetUrl, MAX_ARCHIVE_BYTES, progress);
        String expected = null;
        if (release.digest != null) {
            final Matcher matcher = DIGEST.matcher(release.digest);
            if (matcher.matches()) {
                expected = matcher.group(1);
            }
        }
        if (expected == null && release.checksumUrl != null) {
            expected = checksumFrom(getText(release.checksumUrl, 512, "application/octet-stream"));
        }
        if (expected == null) {
            throw new IOException("The release has no SHA-256 checksum.");
        }
        if (!expected.equalsIgnoreCase(sha256(data))) {
            throw new IOException("The update archive does not match its SHA-256 checksum.");
        }
        return data;
    }

    static String checksumFrom(String text) {
        if (text == null) {
            return null;
        }
        final String trimmed = text.trim();
        if (trimmed.length() < 64) {
            return null;
        }
        final String first = trimmed.split("\\s+")[0];
        if (first.length() != 64) {
            return null;
        }
        for (int i = 0; i < 64; i++) {
            final char c = first.charAt(i);
            final boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex) {
                return null;
            }
        }
        return first.toLowerCase(Locale.US);
    }

    static String sha256(byte[] data) {
        try {
            final MessageDigest digest = MessageDigest.getInstance("SHA-256");
            final byte[] hash = digest.digest(data);
            final StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format(Locale.US, "%02x", b & 0xFF));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private Release releaseFrom(Map<?, ?> json) {
        if (Boolean.TRUE.equals(json.get("draft"))) {
            return null;
        }
        final String tag = text(json.get("tag_name"));
        if (tag == null) {
            return null;
        }
        final boolean prerelease = Boolean.TRUE.equals(json.get("prerelease"));
        final Object assetsValue = json.get("assets");
        if (!(assetsValue instanceof List)) {
            return null;
        }
        String assetName = null;
        String assetUrl = null;
        String digest = null;
        long size = 0;
        for (Object value : (List<?>) assetsValue) {
            if (!(value instanceof Map)) {
                continue;
            }
            final Map<?, ?> asset = (Map<?, ?>) value;
            final String name = text(asset.get("name"));
            final String url = text(asset.get("browser_download_url"));
            if (name == null || url == null) {
                continue;
            }
            if (name.endsWith("-armhf.tar") && (assetName == null || name.startsWith("entrynav2-aa-"))) {
                assetName = name;
                assetUrl = url;
                digest = text(asset.get("digest"));
                final Object sizeValue = asset.get("size");
                size = sizeValue instanceof Number ? ((Number) sizeValue).longValue() : 0;
            }
        }
        if (assetName == null || assetUrl == null) {
            return null;
        }
        final String checksumName = assetName + ".sha256";
        String checksumUrl = null;
        for (Object value : (List<?>) assetsValue) {
            if (!(value instanceof Map)) {
                continue;
            }
            final Map<?, ?> asset = (Map<?, ?>) value;
            final String name = text(asset.get("name"));
            final String url = text(asset.get("browser_download_url"));
            if (checksumName.equals(name) && url != null) {
                checksumUrl = url;
                break;
            }
        }
        String version = null;
        final Matcher matcher = ARCHIVE_NAME.matcher(assetName);
        if (matcher.matches() && ReleaseVersion.isValid(matcher.group(1))) {
            version = matcher.group(1);
        } else {
            final String tagVersion = tag.startsWith("v") ? tag.substring(1) : tag;
            if (ReleaseVersion.isValid(tagVersion)) {
                version = tagVersion;
            }
        }
        if (version == null) {
            return null;
        }
        return new Release(version, tag, assetName, assetUrl, checksumUrl, digest, size, prerelease);
    }

    private static String text(Object value) {
        return value instanceof String ? (String) value : null;
    }

    private String getText(String address, long maxBytes, String accept) throws IOException {
        final byte[] bytes = read(address, maxBytes, accept, null);
        return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
    }

    private byte[] getBytes(String address, long maxBytes, Progress progress) throws IOException {
        return read(address, maxBytes, "application/octet-stream", progress);
    }

    private byte[] read(String address, long maxBytes, String accept, Progress progress) throws IOException {
        String current = address;
        HttpURLConnection connection = null;
        int redirects = 0;
        while (true) {
            final URL url;
            try {
                url = new URL(current);
            } catch (IOException e) {
                throw new IOException("Bad update address: " + current);
            }
            connection = (HttpURLConnection) url.openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(20000);
            connection.setRequestProperty("User-Agent", userAgent);
            connection.setRequestProperty("Accept", accept);
            final int code = connection.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                final String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null) {
                    throw new IOException("The update server redirected without a target.");
                }
                redirects++;
                if (redirects > 5) {
                    throw new IOException("Too many redirects.");
                }
                current = new URL(url, location).toString();
                continue;
            }
            if (code != HttpURLConnection.HTTP_OK) {
                connection.disconnect();
                throw new IOException("The update server answered with HTTP " + code + ".");
            }
            break;
        }
        try {
            final long declared = connection.getContentLengthLong();
            final long limit = maxBytes > 0 ? maxBytes : MAX_ARCHIVE_BYTES;
            if (declared > limit) {
                throw new IOException("The update is larger than expected.");
            }
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[16384];
            long total = 0;
            int lastPercent = -1;
            if (progress != null) {
                progress.onProgress(0);
            }
            try (InputStream in = connection.getInputStream()) {
                while (true) {
                    final int n = in.read(buffer);
                    if (n < 0) {
                        break;
                    }
                    total += n;
                    if (total > limit) {
                        throw new IOException("The update is larger than expected.");
                    }
                    out.write(buffer, 0, n);
                    if (progress != null && declared > 0) {
                        final int percent = (int) Math.min(99, total * 100 / declared);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            progress.onProgress(percent);
                        }
                    }
                }
            }
            if (progress != null) {
                progress.onProgress(100);
            }
            return out.toByteArray();
        } finally {
            connection.disconnect();
        }
    }
}
