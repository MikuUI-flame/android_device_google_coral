//
// Copyright (C) 2026 The LineageOS Project
//
// SPDX-License-Identifier: Apache-2.0
//

#define LOG_TAG "libcamera_thermal_shim"

#include <aidl/android/hardware/thermal/IThermal.h>
#include <android/binder_manager.h>
#include <android/hardware/thermal/2.0/IThermal.h>
#include <log/log.h>
#include <thermalutils/ThermalHidlWrapper.h>

#include <string>
#include <utility>

namespace android::hardware::thermal::V2_0 {

::android::sp<IThermal> IThermal::getService(const std::string& serviceName, bool getStub) {
    (void)getStub;

    const std::string instance =
            std::string(::aidl::android::hardware::thermal::IThermal::descriptor) + "/" +
            serviceName;

    if (!AServiceManager_isDeclared(instance.c_str())) {
        ALOGW("Thermal AIDL service %s is not declared", instance.c_str());
        return nullptr;
    }

    auto aidlThermal = ::aidl::android::hardware::thermal::IThermal::fromBinder(
            ::ndk::SpAIBinder(AServiceManager_waitForService(instance.c_str())));
    if (!aidlThermal) {
        ALOGE("Unable to get Thermal AIDL service %s", instance.c_str());
        return nullptr;
    }

    return ::android::sp<::aidl::android::hardware::thermal::ThermalHidlWrapper>::make(
            std::move(aidlThermal));
}

}  // namespace android::hardware::thermal::V2_0
