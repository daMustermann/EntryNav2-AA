package dev.entrynav2.miniaa;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Locale;

public final class HeadUnitIntegration {
    private static int failures;

    private static void check(boolean condition, String name) {
        if (!condition) {
            System.out.println("FAIL: " + name);
            failures++;
        }
    }

    public static void main(String[] args) throws Exception {
        final int port = Integer.parseInt(args[0]);
        final Path testDir = Paths.get(args[1]);
        final byte[] archive = Files.readAllBytes(testDir.resolve("input.tar"));
        final HeadUnit unit = new HeadUnit();

        final HeadUnit.Result status = unit.status("127.0.0.1", port, "secret");
        check(status.exitCode == 0, "status exits 0 (got " + status.exitCode + ")");
        check(status.output.contains("FAKE_STATUS_OK"), "status output: " + status.output);

        final HeadUnit.Result install = unit.install("127.0.0.1", port, "secret", archive);
        check(install.exitCode == 0, "install exits 0 (got " + install.exitCode + ", output " + install.output + ")");
        check(install.output.contains("FAKE_INSTALL_OK"), "install output: " + install.output);
        check(install.output.contains("version=test-1"), "install ran setup.sh: " + install.output);

        final byte[] stored = Files.readAllBytes(testDir.resolve("upload.tar"));
        check(Arrays.equals(archive, stored), "uploaded archive matches input");
        check(
                Files.isRegularFile(testDir.resolve("unpack/entrynav2-aa-test/VERSION")),
                "archive was unpacked on the head unit");

        try {
            unit.status("127.0.0.1", port, "wrong");
            check(false, "wrong password accepted");
        } catch (Exception expected) {
            final String message = expected.getMessage() == null ? "" : expected.getMessage().toLowerCase(Locale.US);
            check(message.contains("auth"), "wrong password error: " + expected);
        }

        final HeadUnit soundUnit = new HeadUnit(null, testDir.resolve("aa-data").toString());
        HeadUnit.SoundState sound = soundUnit.readSound("127.0.0.1", port, "secret");
        check(!sound.fileExists, "sound setting starts without audio-wifi");
        check(sound.enabled, "sound over Wi-Fi starts on without the file");

        soundUnit.writeSound("127.0.0.1", port, "secret", "# keep 'quotes'\n");
        sound = soundUnit.readSound("127.0.0.1", port, "secret");
        check(sound.fileExists, "audio-wifi exists after write");
        check(sound.content.equals("# keep 'quotes'\n"), "audio-wifi keeps quotes: " + sound.content);
        check(sound.enabled, "sound over Wi-Fi is on with unknown lines");

        soundUnit.writeSound(
                "127.0.0.1", port, "secret", AudioWifiSetting.withEnabled(sound.content, false));
        sound = soundUnit.readSound("127.0.0.1", port, "secret");
        check(!sound.enabled, "sound over Wi-Fi turns off");
        check(sound.content.contains("off\n"), "audio-wifi writes off: " + sound.content);
        check(sound.content.contains("# keep 'quotes'\n"), "off keeps other lines: " + sound.content);

        soundUnit.writeSound(
                "127.0.0.1", port, "secret", AudioWifiSetting.withEnabled(sound.content, true));
        sound = soundUnit.readSound("127.0.0.1", port, "secret");
        check(sound.enabled, "sound over Wi-Fi turns on again");
        check(!sound.content.contains("off"), "on removes off line: " + sound.content);

        Files.createDirectories(testDir.resolve("aa-data"));
        Files.write(testDir.resolve("aa-data/select-bt-audio"), new byte[0]);
        Files.delete(testDir.resolve("aa-data/audio-wifi"));
        sound = soundUnit.readSound("127.0.0.1", port, "secret");
        check(!sound.fileExists && sound.selectBtExists, "select-bt-audio is seen without audio-wifi");
        check(!sound.enabled, "select-bt-audio turns sound over Wi-Fi off");

        if (failures > 0) {
            System.out.println("FAIL: updater SSH, " + failures + " check(s) failed");
            System.exit(1);
        }
        System.out.println("PASS: Mini-AA SSH status, install and sound setting");
    }
}
