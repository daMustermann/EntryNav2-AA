// Copyright (c) 2026 CallMeLewis
// When the app switches iDrive's sound to Bluetooth audio: once each time Android Auto comes on screen while the
// service says sound over Wi-Fi is not active (off in the settings, no sound library, or given up this run), or when
// the service gives sound over Wi-Fi up while Android Auto is shown. Coming back to Android Auto from the radio
// switches the source to Bluetooth again. Never during a call or in reverse: it waits for them, up to 2 minutes, then
// leaves the source alone.
//
// Pure: no BMW call, no file, no clock. tests/test_bt_audio_plan.cpp.
#ifndef AA_ENTRYNAV_HMIAPP_BT_AUDIO_PLAN_HPP
#define AA_ENTRYNAV_HMIAPP_BT_AUDIO_PLAN_HPP

namespace evo {
namespace app {

class BtAudioPlan {
public:
    enum Action { kNothing, kSwitch, kGiveUp };
    static const int kWaitS =
        120;  // a call or reverse gear longer than this after Android Auto came on screen: the switch is dropped

    BtAudioPlan() : shownAt_(0), decided_(false) {}

    // At each status poll. shown: a session with the phone and Android Auto on screen; wanted: the service reports
    // sound over Bluetooth (not Wi-Fi); busy: a call, or reverse gear; now: monotonic seconds (mono_clock.hpp), never
    // 0.
    Action poll(bool shown, bool wanted, bool busy, long now) {
        if (!shown) {
            shownAt_ = 0;
            decided_ = false;
            return kNothing;
        }
        if (decided_) {
            return kNothing;
        }
        if (!wanted) {
            return kNothing;  // sound over Wi-Fi is active: nothing now, or when it gives up later in this showing
        }
        if (shownAt_ == 0) {
            shownAt_ = now;
        }
        if (busy) {
            if (now - shownAt_ > kWaitS) {
                decided_ = true;
                return kGiveUp;
            }
            return kNothing;
        }
        decided_ = true;
        return kSwitch;
    }

private:
    long shownAt_;  // first poll with Android Auto shown and Bluetooth wanted, 0: none yet
    bool decided_;  // switched, or given up for this showing
};

}  // namespace app
}  // namespace evo

#endif
