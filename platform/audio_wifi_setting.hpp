// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Sound over Wi-Fi settings shared by the service (platform/evo_audio.cpp) and the iDrive app
// (hmiapp/cluster_player.cpp). On by default; a line "off" in audio-wifi uses Bluetooth, "on" turns it on again.
// Without the file, select-bt-audio chooses Bluetooth (for an older setup that only had that file).
#ifndef AA_ENTRYNAV_PLATFORM_AUDIO_WIFI_SETTING_HPP
#define AA_ENTRYNAV_PLATFORM_AUDIO_WIFI_SETTING_HPP

#include <stdio.h>
#include <string.h>
#include <unistd.h>

namespace evo {

// One trimmed line of audio-wifi: 1 for "on", 0 for "off", -1 for any other line.
inline int audioWifiLine(const char* line) {
    if (!strcmp(line, "off")) {
        return 0;
    }
    if (!strcmp(line, "on")) {
        return 1;
    }
    return -1;
}

// True when sound over Wi-Fi is selected: on by default, off with a last "off" line, or with select-bt-audio when
// there is no audio-wifi file.
inline bool audioWifiSelected(const char* audioFile, const char* selectBtFile) {
    FILE* f = fopen(audioFile, "r");
    if (!f) {
        return access(selectBtFile, F_OK) != 0;
    }
    bool on = true;
    char line[96];
    while (fgets(line, sizeof(line), f)) {
        size_t n = strlen(line);
        while (n && (line[n - 1] == '\n' || line[n - 1] == '\r')) {
            line[--n] = 0;
        }
        const int toggle = audioWifiLine(line);
        if (toggle >= 0) {
            on = toggle != 0;
        }
    }
    fclose(f);
    return on;
}

}  // namespace evo

#endif
