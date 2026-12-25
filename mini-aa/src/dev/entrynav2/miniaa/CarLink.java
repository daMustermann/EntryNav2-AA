package dev.entrynav2.miniaa;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * A car code from the Mini-AA page in iDrive:
 * flaredrive://car?v=1&s=&lt;Wi-Fi name&gt;&amp;p=&lt;Wi-Fi password&gt;&amp;h=&lt;head unit address&gt;.
 *
 * The link scheme stays as it is so older cars and Mini-AA builds keep working. The code never holds the root password.
 * The checks keep a code from the car to a private Wi-Fi network and a private IPv4 address.
 */
final class CarLink {
    private static final String PREFIX = "flaredrive://car?";

    final String ssid;
    final String password;
    final String host;

    private CarLink(String ssid, String password, String host) {
        this.ssid = ssid;
        this.password = password;
        this.host = host;
    }

    static CarLink parse(String text) {
        if (text == null || !text.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
            return null;
        }
        String rest = text.substring(PREFIX.length());
        final int hash = rest.indexOf('#');
        if (hash >= 0) {
            rest = rest.substring(0, hash);
        }
        final Map<String, String> params = new HashMap<>();
        for (String part : rest.split("&", -1)) {
            final int equals = part.indexOf('=');
            if (equals <= 0) {
                continue;
            }
            final String key = part.substring(0, equals);
            if (!(key.equals("v") || key.equals("s") || key.equals("p") || key.equals("h"))
                    || params.containsKey(key)) {
                continue;
            }
            final String value = decode(part.substring(equals + 1));
            if (value != null) {
                params.put(key, value);
            }
        }
        if (!"1".equals(params.get("v"))) {
            return null;
        }
        return of(params.get("s"), params.get("p"), params.get("h"));
    }

    /** Build a car link from separate values, with the same checks as a QR code. */
    static CarLink of(String ssid, String password, String host) {
        if (ssid == null
                || ssid.isEmpty()
                || ssid.getBytes(StandardCharsets.UTF_8).length > 32
                || !validPassword(password)
                || !validHost(host)) {
            return null;
        }
        return new CarLink(ssid, password, host);
    }

    private static boolean validPassword(String password) {
        if (password == null || password.length() < 8 || password.length() > 63) {
            return false;
        }
        for (int i = 0; i < password.length(); i++) {
            final char c = password.charAt(i);
            if (c < ' ' || c >= 127) {
                return false;
            }
        }
        return true;
    }

    private static boolean validHost(String host) {
        if (host == null) {
            return false;
        }
        final String[] parts = host.split("\\.", -1);
        if (parts.length != 4) {
            return false;
        }
        final int[] octets = new int[4];
        for (int i = 0; i < 4; i++) {
            final String part = parts[i];
            if (part.isEmpty() || part.length() > 3 || (part.length() > 1 && part.charAt(0) == '0')) {
                return false;
            }
            for (int j = 0; j < part.length(); j++) {
                final char c = part.charAt(j);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            octets[i] = Integer.parseInt(part);
            if (octets[i] > 255) {
                return false;
            }
        }
        return octets[0] == 10
                || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31)
                || (octets[0] == 192 && octets[1] == 168)
                || (octets[0] == 169 && octets[1] == 254);
    }

    private static String decode(String value) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream(value.length());
        for (int i = 0; i < value.length(); ) {
            final char c = value.charAt(i);
            if (c == '%') {
                if (i + 2 >= value.length()) {
                    return null;
                }
                final int high = hex(value.charAt(i + 1));
                final int low = hex(value.charAt(i + 2));
                if (high < 0 || low < 0) {
                    return null;
                }
                bytes.write((high << 4) | low);
                i += 3;
            } else {
                final int codePoint = value.codePointAt(i);
                if (Character.isSurrogate(c) && Character.charCount(codePoint) == 1) {
                    return null;
                }
                final byte[] encoded = new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8);
                bytes.write(encoded, 0, encoded.length);
                i += Character.charCount(codePoint);
            }
        }
        try {
            return StandardCharsets.UTF_8
                    .newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        return -1;
    }

    @Override
    public String toString() {
        return "CarLink(ssid=" + ssid + ", host=" + host + ")";
    }
}
