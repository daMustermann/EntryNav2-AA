package dev.entrynav2.miniaa;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;

import java.util.HashMap;
import java.util.Map;

public final class CarLinkTest {
    private static int failures;

    private static void check(boolean condition, String name) {
        if (!condition) {
            System.out.println("FAIL: " + name);
            failures++;
        }
    }

    private static byte[] ip(int... values) {
        final byte[] bytes = new byte[values.length];
        for (int i = 0; i < values.length; i++) {
            bytes[i] = (byte) values[i];
        }
        return bytes;
    }

    public static void main(String[] args) throws Exception {
        final CarLink link =
                CarLink.parse("flaredrive://car?v=1&s=MINI%2042%20%2B%20one&p=pa%25ss%20word&h=192.168.43.1");
        check(link != null, "valid car code parsed");
        check(link != null && link.ssid.equals("MINI 42 + one"), "percent-decoded SSID");
        check(link != null && link.password.equals("pa%ss word"), "percent-decoded password");
        check(link != null && link.host.equals("192.168.43.1"), "host");

        final CarLink cafe = CarLink.parse("flaredrive://car?v=1&s=Caf%C3%A9&p=12345678&h=10.0.0.1");
        check(cafe != null && cafe.ssid.equals("Caf\u00e9"), "UTF-8 SSID");
        check(cafe != null && cafe.password.equals("12345678"), "8-character password");

        final CarLink plus = CarLink.parse("FlareDrive://CAR?v=1&s=MINI+One&p=12345678&h=169.254.1.0#x");
        check(plus != null && plus.ssid.equals("MINI+One"), "plus stays a plus");
        check(plus != null && plus.host.equals("169.254.1.0"), "fragment ignored and prefix is case-insensitive");

        final CarLink duplicate = CarLink.parse("flaredrive://car?v=1&s=FIRST&s=SECOND&p=12345678&h=172.16.0.1");
        check(duplicate != null && duplicate.ssid.equals("FIRST"), "first duplicate wins");

        final String border = "12345678901234567890123456789012";
        final String borderPassword = "123456789012345678901234567890123456789012345678901234567890123";
        final CarLink limits = CarLink.parse(
                "flaredrive://car?v=1&s=" + border + "&p=" + borderPassword + "&h=172.31.255.254");
        check(limits != null, "32-byte SSID and 63-character password accepted");
        check(CarLink.parse("flaredrive://car?v=1&s=" + border + "3&p=12345678&h=10.0.0.1") == null, "33-byte SSID refused");
        check(CarLink.parse("flaredrive://car?v=1&s=aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa%C3%A9&p=12345678&h=10.0.0.1")
                        == null,
                "multi-byte SSID over 32 bytes refused");
        check(CarLink.parse("flaredrive://car?v=1&s=MINI&p=1234567&h=10.0.0.1") == null, "7-character password refused");
        check(CarLink.parse("flaredrive://car?v=1&s=MINI&p=" + borderPassword + "8&h=10.0.0.1") == null,
                "64-character password refused");
        check(CarLink.parse("flaredrive://car?v=1&s=MINI&p=1234567%09&h=10.0.0.1") == null, "tab in password refused");

        final String[] badHosts = {
            "172.15.0.1", "172.32.0.1", "11.0.0.1", "192.169.0.1", "169.253.0.1", "192.168.01.1",
            "192.168.1", "192.168.1.256", "192.168.1.1.", "abc", "8.8.8.8"
        };
        for (String host : badHosts) {
            check(CarLink.parse("flaredrive://car?v=1&s=MINI&p=12345678&h=" + host) == null, "bad host refused: " + host);
        }
        final String[] badLinks = {
            "", "flaredrive://car", "flaredrive://car?v=2&s=MINI&p=12345678&h=192.168.43.1",
            "flaredrive://car?v=1&p=12345678&h=192.168.43.1", "flaredrive://car?v=1&s=&p=12345678&h=192.168.43.1",
            "flaredrive://car?v=1&s=MINI&p=12345678", "flaredrive://car?v=1&s=MINI&h=192.168.43.1",
            "flaredrive://car?v=1&s=MINI%ZZ&p=12345678&h=192.168.43.1",
            "flaredrive://car?v=1&s=MINI%2&p=12345678&h=192.168.43.1",
            "flaredrive://car?v=1&s=MINI%C3%28&p=12345678&h=192.168.43.1"
        };
        for (String bad : badLinks) {
            check(CarLink.parse(bad) == null, "bad car code refused: " + bad);
        }

        check(CarLink.of("MINI", "12345678", "192.168.43.1") != null, "car link restored from saved values");
        check(CarLink.of("MINI", "1234567", "192.168.43.1") == null, "saved values keep the checks");

        check(WifiJoin.isSavedCode(0), "Wi-Fi result 0 is saved");
        check(WifiJoin.isSavedCode(2), "Wi-Fi result 2 is saved");
        check(!WifiJoin.isSavedCode(1), "Wi-Fi result 1 is refused");
        check(!WifiJoin.isSavedCode(-1), "unknown Wi-Fi result is refused");
        check(WifiJoin.savedFromResults(null), "missing Wi-Fi result list means saved");
        check(WifiJoin.savedFromResults(java.util.Collections.<Integer>emptyList()), "empty result list means saved");
        check(WifiJoin.savedFromResults(java.util.Collections.singletonList(0)), "result list 0 is saved");
        check(WifiJoin.savedFromResults(java.util.Collections.singletonList(2)), "result list 2 is saved");
        check(!WifiJoin.savedFromResults(java.util.Collections.singletonList(1)), "result list 1 is refused");

        check(CarNetwork.sameSubnet(ip(192, 168, 43, 10), 24, ip(192, 168, 43, 1)), "24-bit subnet match");
        check(!CarNetwork.sameSubnet(ip(192, 168, 43, 10), 24, ip(192, 168, 44, 1)), "24-bit subnet mismatch");
        check(CarNetwork.sameSubnet(ip(169, 254, 1, 2), 16, ip(169, 254, 200, 7)), "16-bit subnet match");
        check(!CarNetwork.sameSubnet(ip(169, 254, 1, 2), 16, ip(169, 253, 1, 2)), "16-bit subnet mismatch");
        check(CarNetwork.sameSubnet(ip(10, 5, 6, 7), 8, ip(10, 99, 1, 2)), "8-bit subnet match");
        check(!CarNetwork.sameSubnet(ip(10, 5, 6, 7), 8, ip(11, 0, 0, 1)), "8-bit subnet mismatch");
        check(CarNetwork.sameSubnet(ip(192, 168, 43, 1), 32, ip(192, 168, 43, 1)), "32-bit subnet match");
        check(!CarNetwork.sameSubnet(ip(192, 168, 43, 1), 32, ip(192, 168, 43, 2)), "32-bit subnet mismatch");
        check(CarNetwork.sameSubnet(ip(1, 2, 3, 4), 0, ip(9, 8, 7, 6)), "0-bit subnet matches all");
        check(!CarNetwork.sameSubnet(ip(192, 168, 43, 10), 33, ip(192, 168, 43, 1)), "prefix 33 refused");
        check(!CarNetwork.sameSubnet(ip(192, 168, 43, 10), -1, ip(192, 168, 43, 1)), "negative prefix refused");
        check(!CarNetwork.sameSubnet(null, 24, ip(192, 168, 43, 1)), "missing local address refused");

        final String payload = "flaredrive://car?v=1&s=MINI%20F56&p=correct%20horse&h=192.168.43.1";
        for (int turn = 0; turn < 4; turn++) {
            final int size = 360;
            final Map<EncodeHintType, Object> hints = new HashMap<>();
            hints.put(EncodeHintType.MARGIN, 2);
            final BitMatrix matrix = new QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size, hints);
            byte[] image = new byte[size * size];
            for (int y = 0; y < size; y++) {
                for (int x = 0; x < size; x++) {
                    image[y * size + x] = (byte) (matrix.get(x, y) ? 0 : 255);
                }
            }
            for (int t = 0; t < turn; t++) {
                final byte[] rotated = new byte[size * size];
                for (int y = 0; y < size; y++) {
                    for (int x = 0; x < size; x++) {
                        rotated[x * size + (size - 1 - y)] = image[y * size + x];
                    }
                }
                image = rotated;
            }
            final String decoded = QrDecoder.decode(image, size, size);
            check(payload.equals(decoded), "QR decoded at " + turn * 90 + " degrees");
            if (decoded != null) {
                check(CarLink.parse(decoded) != null, "decoded QR parses as a car code");
            }
        }
        check(QrDecoder.decode(null, 10, 10) == null, "empty frame returns no code");
        check(QrDecoder.decode(new byte[10], 10, 10) == null, "blank frame returns no code");

        if (failures > 0) {
            System.out.println("FAIL: Mini-AA car code parser and QR decoding, " + failures + " check(s) failed");
            System.exit(1);
        }
        System.out.println("PASS: Mini-AA car code parser and QR decoding");
    }
}
