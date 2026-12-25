package dev.entrynav2.miniaa;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Version numbers of EntryNav2-AA releases, in the same order as tools/release_version.py:
 * X.Y.Z, or X.Y.Z-beta.N or X.Y.Z-test.N. Test builds come first, then beta builds, then the stable build.
 */
final class ReleaseVersion {
    private static final Pattern VERSION = Pattern.compile(
            "(0|[1-9]\\d*)\\.(0|[1-9]\\d*)\\.(0|[1-9]\\d*)(?:-(test|beta)\\.([1-9]\\d*))?");

    private ReleaseVersion() {}

    static boolean isValid(String version) {
        if (version == null) {
            return false;
        }
        final Matcher matcher = VERSION.matcher(version);
        if (!matcher.matches()) {
            return false;
        }
        try {
            key(matcher);
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    static boolean isPrerelease(String version) {
        if (version == null) {
            return false;
        }
        final Matcher matcher = VERSION.matcher(version);
        return matcher.matches() && matcher.group(4) != null;
    }

    /** Negative, zero or positive when a is older than, the same as, or newer than b. */
    static int compare(String a, String b) {
        final long[] left = keyOf(a);
        final long[] right = keyOf(b);
        for (int i = 0; i < left.length; i++) {
            if (left[i] != right[i]) {
                return left[i] < right[i] ? -1 : 1;
            }
        }
        return 0;
    }

    private static long[] keyOf(String version) {
        if (version == null) {
            throw new IllegalArgumentException("Missing version");
        }
        final Matcher matcher = VERSION.matcher(version);
        if (!matcher.matches()) {
            throw new IllegalArgumentException("Not a release version: " + version);
        }
        try {
            return key(matcher);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Not a release version: " + version, e);
        }
    }

    private static long[] key(Matcher matcher) {
        final long major = Long.parseLong(matcher.group(1));
        final long minor = Long.parseLong(matcher.group(2));
        final long patch = Long.parseLong(matcher.group(3));
        final String kind = matcher.group(4);
        final long rank;
        if (kind == null) {
            rank = 2;
        } else if ("beta".equals(kind)) {
            rank = 1;
        } else {
            rank = 0;
        }
        final long number = matcher.group(5) == null ? 0 : Long.parseLong(matcher.group(5));
        return new long[] {major, minor, patch, rank, number};
    }
}
