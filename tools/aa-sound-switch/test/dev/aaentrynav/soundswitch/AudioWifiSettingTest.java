package dev.aaentrynav.soundswitch;

public final class AudioWifiSettingTest {
    private static int failures;

    private static void check(boolean condition, String name) {
        if (!condition) {
            System.out.println("FAIL: " + name);
            failures++;
        }
    }

    public static void main(String[] args) {
        check(AudioWifiSetting.isEnabled(false, "", false), "missing file defaults to on");
        check(!AudioWifiSetting.isEnabled(false, "", true), "missing file with select-bt-audio is off");
        check(AudioWifiSetting.isEnabled(true, "", false), "empty file is on");
        check(!AudioWifiSetting.enabledIn("off\n"), "off line turns it off");
        check(AudioWifiSetting.enabledIn("off\non\n"), "last line wins");
        check(!AudioWifiSetting.enabledIn("off\r\n"), "CRLF off line turns it off");
        check(AudioWifiSetting.enabledIn("pcm=default\noff\non\n"), "on after off turns it on");

        check(AudioWifiSetting.withEnabled("", false).equals("off\n"), "off creates the line");
        check(AudioWifiSetting.withEnabled("", true).equals(""), "on leaves an empty file");
        check(
                AudioWifiSetting.withEnabled("pcm=default\ngain=80\noff\n", true)
                        .equals("pcm=default\ngain=80\n"),
                "on keeps other settings and drops off");
        check(
                AudioWifiSetting.withEnabled("pcm=default\noff\non\n", false)
                        .equals("pcm=default\noff\n"),
                "off replaces old on/off lines and keeps other settings");
        check(
                AudioWifiSetting.withEnabled("off\nunknown=1\n", false).equals("unknown=1\noff\n"),
                "off keeps unknown lines");
        check(
                AudioWifiSetting.withEnabled("pcm=default", true).equals("pcm=default\n"),
                "a file without a trailing newline gets one");
        check(
                AudioWifiSetting.withEnabled("# comment\n\n", false).equals("# comment\n\noff\n"),
                "blank lines and comments survive");

        if (failures > 0) {
            System.out.println("FAIL: audio wifi setting, " + failures + " check(s) failed");
            System.exit(1);
        }
        System.out.println("PASS: audio wifi setting file changes");
    }
}
