// Copyright (c) 2026 Jiraiya43
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Registers the steering wheel voice key listener on HmiMain3D's proc unit (hmiapp/voice_key.hpp).
#include "voice_key.hpp"

#include <dlfcn.h>

#include "app_log.hpp"
#include "hmi_affinity.hpp"

namespace evo {
namespace app {

namespace {

const char kGetHmiProcUnit[] = "_Z14getHmiProcUnitv";
const char kDoRegisterEvent[] = "_ZN12CHmiProcUnit15doRegisterEventEPvM15CDelegateTargetFvPK9CHmiEventEtt";
const char kDoUnregisterEvent[] = "_ZN12CHmiProcUnit17doUnregisterEventEPvM15CDelegateTargetFvPK9CHmiEventEtt";
const char kMflEventGroup[] = "_ZN22CHmiMFLControllerEvent10EVENTGROUPE";
const char kMflEventVtable[] = "_ZTV22CHmiMFLControllerEvent";
const char kDialogKeysInstance[] = "_ZN16TDeviceSingletonIN6Speech25CDevControllerInteractionEE11s_pInstanceE";
const char kDialogKeysListener[] = "_ZN6Speech25CDevControllerInteraction20onMFLControllerEventEPK9CHmiEvent";
const char kGetDispatcher[] = "_ZN12CHmiProcUnit13getDispatcherEv";
const char kDispatcherVtable[] = "_ZTV14CHmiDispatcher";
const unsigned kDoRegisterSlot = 9;
const unsigned kDoUnregisterSlot = 10;

typedef void* (*GetProcUnitFn)();
typedef void* (*GetDispatcherFn)(void* procUnit);

SkipHook g_voiceKeyHook;
DialogKeyListener g_dialogKeys;

bool vtableSlotsHold(void* const* vtable, const void* function, unsigned slot, const void* function2, unsigned slot2) {
    return vtable && function && function2 && vtable[slot] == function && vtable[slot2] == function2;
}

// The proc unit a hook was registered on, as found then.
struct ProcUnitAccess {
    void* unit;
    EventListenerFn reg;
    EventListenerFn unreg;
    uint16_t group;
};

// A listener of that group of events on this thread's proc unit. `what` names it in the one line logged. access, if
// given, is filled once it is registered.
bool armHook(SkipHook& hook, const char* what, const char* groupSymbol, const char* eventName, SkipCallback callback,
             EventDecode decode, ProcUnitAccess* access = nullptr) {
    GetProcUnitFn getUnit = reinterpret_cast<GetProcUnitFn>(dlsym(RTLD_DEFAULT, kGetHmiProcUnit));
    const bool allowed = getUnit && hmiThreadAllowed("getHmiProcUnit (voice key)", kHmiMainThread);
    const uint16_t* const group = static_cast<const uint16_t*>(dlsym(RTLD_DEFAULT, groupSymbol));
    void* const unit = allowed ? getUnit() : nullptr;
    void** const vtable = unit ? *static_cast<void***>(unit) : nullptr;
    void* const reg = dlsym(RTLD_DEFAULT, kDoRegisterEvent);
    void* const unreg = dlsym(RTLD_DEFAULT, kDoUnregisterEvent);
    const char* why = !getUnit            ? "getHmiProcUnit not found"
                      : !allowed          ? "not HmiMain3D's own thread"
                      : !unit             ? "no proc unit on this thread"
                      : !group || !*group ? "the event's group not found"
                      : !vtableSlotsHold(vtable, reg, kDoRegisterSlot, unreg, kDoUnregisterSlot)
                          ? "the proc unit's vtable is another layout"
                          : nullptr;
    if (!why && !hook.arm(unit, reinterpret_cast<EventListenerFn>(vtable[kDoRegisterSlot]),
                          reinterpret_cast<EventListenerFn>(vtable[kDoUnregisterSlot]), *group, callback, decode)) {
        why = "already registered";
    }
    if (why) {
        alog("%s: not registered, %s", what, why);
        return false;
    }
    alog("%s: registered, %s group 0x%x on proc unit %p", what, eventName, static_cast<unsigned>(*group), unit);
    if (access) {
        access->unit = unit;
        access->reg = reinterpret_cast<EventListenerFn>(vtable[kDoRegisterSlot]);
        access->unreg = reinterpret_cast<EventListenerFn>(vtable[kDoUnregisterSlot]);
        access->group = *group;
    }
    return true;
}

}  // namespace

bool armVoiceKeyHook(SkipCallback callback) {
    const char* const vtable = static_cast<const char*>(dlsym(RTLD_DEFAULT, kMflEventVtable));
    if (!vtable) {
        alog("steering wheel voice key: not registered, CHmiMFLControllerEvent's vtable not found");
        return false;
    }
    mflEventVptr() = vtable + 2 * sizeof(void*);  // the offset to top, the type info, then the functions
    ProcUnitAccess access = {nullptr, nullptr, nullptr, 0};
    if (!armHook(g_voiceKeyHook, "steering wheel voice key", kMflEventGroup, "CHmiMFLControllerEvent", callback,
                 &voiceKeyEvent, &access)) {
        return false;
    }
    // Its proc unit is a CHmiProcUnit (armHook checked its vtable): its dispatcher as that class's own function gives
    // it, wherever this software has it, and taken only if it is a CHmiDispatcher.
    void* const* const instance = static_cast<void* const*>(dlsym(RTLD_DEFAULT, kDialogKeysInstance));
    void* const listener = dlsym(RTLD_DEFAULT, kDialogKeysListener);
    GetDispatcherFn getDispatcher = reinterpret_cast<GetDispatcherFn>(dlsym(RTLD_DEFAULT, kGetDispatcher));
    const char* const dispatcherVtable = static_cast<const char*>(dlsym(RTLD_DEFAULT, kDispatcherVtable));
    void* const dispatcher = getDispatcher ? getDispatcher(access.unit) : nullptr;
    const bool dispatcherChecked = dispatcherVtable && isDispatcher(dispatcher, dispatcherVtable + 2 * sizeof(void*));
    if (!g_dialogKeys.set(access.unit, access.reg, access.unreg, dispatcherChecked ? dispatcher : nullptr, access.group,
                          instance, reinterpret_cast<uintptr_t>(listener))) {
        alog(
            "steering wheel voice key: iDrive's voice dialog listener not found (%s, %s, %s): the key "
            "stays iDrive's",
            instance ? "singleton" : "no singleton", listener ? "function" : "no function",
            !getDispatcher       ? "no getDispatcher"
            : !dispatcher        ? "no dispatcher"
            : !dispatcherVtable  ? "no CHmiDispatcher vtable"
            : !dispatcherChecked ? "dispatcher of another class"
                                 : "dispatcher");
        return true;
    }
    alog(
        "steering wheel voice key: iDrive's voice dialog listener %p, its singleton %p (for now), its dispatcher at "
        "proc unit +0x%lx, set aside at a press with Android Auto on screen",
        listener, *instance,
        static_cast<unsigned long>(static_cast<const char*>(dispatcher) - static_cast<const char*>(access.unit)));
    return true;
}

int voiceKeyDialogAtPress(bool aaOnScreen) {
    return g_dialogKeys.onPress(aaOnScreen);
}

void disarmVoiceKeyHook() {
    if (g_voiceKeyHook.disarm()) {
        alog("steering wheel voice key: taken off");
    }
}

}  // namespace app
}  // namespace evo
