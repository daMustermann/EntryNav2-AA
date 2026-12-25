package dev.aaentrynav.soundswitch;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

public final class HeadUnitIntegration {
    private static int failures;

    private static void check(boolean condition, String name) {
        if (!condition) {
            System.out.println("FAIL: " + name);
            failures++;
        }
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }

    public static void main(String[] args) throws Exception {
        final int port = Integer.parseInt(args[0]);
        final Path dir = Paths.get(args[1]);
        final Path audio = dir.resolve("audio-wifi");
        final Path selectBt = dir.resolve("select-bt-audio");
        final HeadUnit unit = new HeadUnit(dir.toString());

        Files.deleteIfExists(audio);
        Files.deleteIfExists(selectBt);
        HeadUnit.ReadResult result = unit.read("127.0.0.1", port, "secret");
        check(!result.fileExists, "missing file is reported as missing");
        check(result.enabled, "missing file without select-bt-audio is on");

        Files.write(selectBt, new byte[0]);
        result = unit.read("127.0.0.1", port, "secret");
        check(!result.fileExists && result.selectBtExists && !result.enabled, "select-bt-audio means off");

        unit.write("127.0.0.1", port, "secret", AudioWifiSetting.withEnabled(result.content, false));
        check(read(audio).equals("off\n"), "write off creates off line: " + read(audio));
        result = unit.read("127.0.0.1", port, "secret");
        check(result.fileExists && result.content.equals("off\n") && !result.enabled, "read off file");

        unit.write("127.0.0.1", port, "secret", AudioWifiSetting.withEnabled(result.content, true));
        check(read(audio).equals(""), "write on leaves empty file");
        result = unit.read("127.0.0.1", port, "secret");
        check(result.fileExists && result.content.isEmpty() && result.enabled, "read empty file is on");

        Files.write(audio, "pcm=default\nit's quoted\n".getBytes(StandardCharsets.UTF_8));
        result = unit.read("127.0.0.1", port, "secret");
        check(result.content.equals("pcm=default\nit's quoted\n"), "read keeps quotes: " + result.content);
        unit.write("127.0.0.1", port, "secret", AudioWifiSetting.withEnabled(result.content, false));
        check(
                read(audio).equals("pcm=default\nit's quoted\noff\n"),
                "write off keeps settings and quotes: " + read(audio));
        result = unit.read("127.0.0.1", port, "secret");
        check(!result.enabled && result.content.equals("pcm=default\nit's quoted\noff\n"), "read off with settings");

        Files.delete(audio);
        boolean authFailed = false;
        try {
            unit.read("127.0.0.1", port, "wrong");
        } catch (Exception e) {
            authFailed = e.getMessage() != null && e.getMessage().toLowerCase().contains("auth fail");
        }
        check(authFailed, "wrong password fails authentication");

        if (failures > 0) {
            System.out.println("FAIL: head unit SSH test, " + failures + " check(s) failed");
            System.exit(1);
        }
        System.out.println("PASS: head unit SSH read and write");
    }
}
