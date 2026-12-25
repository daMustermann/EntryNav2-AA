package dev.aaentrynav.soundswitch;

/**
 * Reads and changes the sound over Wi-Fi setting in /var/local/data/AA/audio-wifi.
 *
 * This matches platform/audio_wifi_setting.hpp in AA-EntryNav: the feature is on by default, a line "off" turns it
 * off, a later line "on" turns it on again, and unknown lines are kept. Without the file, select-bt-audio selects
 * Bluetooth. Turning the setting on removes off/on lines; turning it off removes them and adds "off".
 */
final class AudioWifiSetting {
    private AudioWifiSetting() {}

    static boolean isEnabled(boolean fileExists, String content, boolean selectBtExists) {
        if (!fileExists) {
            return !selectBtExists;
        }
        return enabledIn(content);
    }

    static boolean enabledIn(String content) {
        boolean enabled = true;
        int start = 0;
        final int length = content.length();
        while (start < length) {
            final int newline = content.indexOf('\n', start);
            final int end = newline < 0 ? length : newline;
            final String line = stripCr(content.substring(start, end));
            if (line.equals("off")) {
                enabled = false;
            } else if (line.equals("on")) {
                enabled = true;
            }
            if (newline < 0) {
                break;
            }
            start = newline + 1;
        }
        return enabled;
    }

    static String withEnabled(String content, boolean enabled) {
        final StringBuilder result = new StringBuilder();
        int start = 0;
        final int length = content.length();
        while (start < length) {
            final int newline = content.indexOf('\n', start);
            final int end = newline < 0 ? length : newline;
            final String line = content.substring(start, end);
            final String clean = stripCr(line);
            if (!clean.equals("off") && !clean.equals("on")) {
                result.append(line).append('\n');
            }
            if (newline < 0) {
                break;
            }
            start = newline + 1;
        }
        if (!enabled) {
            result.append("off\n");
        }
        return result.toString();
    }

    private static String stripCr(String line) {
        if (line.endsWith("\r")) {
            return line.substring(0, line.length() - 1);
        }
        return line;
    }
}
