// Copyright (c) 2026 CallMeLewis
// hmiapp/bt_audio_plan.hpp: when the app switches iDrive's sound to Bluetooth audio, showing by showing.
#include <stdio.h>

#include "../hmiapp/bt_audio_plan.hpp"

namespace {

using evo::app::BtAudioPlan;

int g_failures = 0;

#define CHECK(x)                                                \
    do {                                                        \
        if (!(x)) {                                             \
            printf("FAIL %s:%d: %s\n", __FILE__, __LINE__, #x); \
            ++g_failures;                                       \
        }                                                       \
    } while (0)

void oncePerShowing() {
    BtAudioPlan p;
    CHECK(p.poll(false, true, false, 100) == BtAudioPlan::kNothing);  // Android Auto not shown
    CHECK(p.poll(true, true, false, 101) == BtAudioPlan::kSwitch);    // it comes on screen: switch
    CHECK(p.poll(true, true, false, 102) == BtAudioPlan::kNothing);   // once only
    CHECK(p.poll(true, true, false, 500) == BtAudioPlan::kNothing);
    CHECK(p.poll(false, true, false, 501) == BtAudioPlan::kNothing);  // radio screen: stepped aside
    CHECK(p.poll(true, true, false, 600) == BtAudioPlan::kSwitch);    // Android Auto back: switch again
}

void notWanted() {
    BtAudioPlan p;
    CHECK(p.poll(true, false, false, 100) == BtAudioPlan::kNothing);  // sound over Wi-Fi is active
    CHECK(p.poll(true, false, false, 200) == BtAudioPlan::kNothing);
    CHECK(p.poll(true, true, false, 201) == BtAudioPlan::kSwitch);  // gave up while shown: switch now
    CHECK(p.poll(true, true, false, 202) == BtAudioPlan::kNothing);
    CHECK(p.poll(false, true, false, 300) == BtAudioPlan::kNothing);
    CHECK(p.poll(true, true, false, 301) == BtAudioPlan::kSwitch);  // radio back, then AA again
}

void waitsForCallOrReverse() {
    BtAudioPlan p;
    CHECK(p.poll(true, true, true, 100) == BtAudioPlan::kNothing);  // in a call as Android Auto comes on screen
    CHECK(p.poll(true, true, true, 150) == BtAudioPlan::kNothing);
    CHECK(p.poll(true, true, false, 151) == BtAudioPlan::kSwitch);  // the call ended: switch now
    CHECK(p.poll(true, true, false, 152) == BtAudioPlan::kNothing);
}

void givesUpAfterTwoMinutes() {
    BtAudioPlan p;
    CHECK(p.poll(true, true, true, 100) == BtAudioPlan::kNothing);
    CHECK(p.poll(true, true, true, 100 + BtAudioPlan::kWaitS) == BtAudioPlan::kNothing);
    CHECK(p.poll(true, true, true, 101 + BtAudioPlan::kWaitS) == BtAudioPlan::kGiveUp);
    CHECK(p.poll(true, true, false, 102 + BtAudioPlan::kWaitS) == BtAudioPlan::kNothing);  // given up: left alone
}

}  // namespace

int main() {
    oncePerShowing();
    notWanted();
    waitsForCallOrReverse();
    givesUpAfterTwoMinutes();
    if (g_failures) {
        printf("FAIL bluetooth audio plan: %d checks failed\n", g_failures);
        return 1;
    }
    puts(
        "PASS bluetooth audio plan: once per showing of Android Auto, read from the service state, switches when "
        "sound over Wi-Fi gives up, waits for a call or reverse");
    return 0;
}
