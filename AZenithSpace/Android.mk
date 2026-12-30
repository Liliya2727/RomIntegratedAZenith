# Legacy Make build definition for ROM integration (system_ext/priv-app).
# Place the built APK at AZenithSpace/prebuilt/AZenithSpace.apk and add
# `AZenithSpace` to PRODUCT_PACKAGES.

LOCAL_PATH := $(call my-dir)

include $(CLEAR_VARS)
LOCAL_MODULE := AZenithSpace
LOCAL_MODULE_TAGS := optional
LOCAL_SRC_FILES := prebuilt/AZenithSpace.apk
LOCAL_MODULE_CLASS := APPS
LOCAL_MODULE_SUFFIX := $(COMMON_ANDROID_PACKAGE_SUFFIX)
# Keep PRESIGNED for ROM porters & OTA updates; AOSP builders may switch to `platform`.
LOCAL_CERTIFICATE := PRESIGNED
LOCAL_PRIVILEGED_MODULE := true
LOCAL_SYSTEM_EXT_MODULE := true
LOCAL_DEX_PREOPT := true
LOCAL_REQUIRED_MODULES := privapp-permissions-azenithspace.xml
include $(BUILD_PREBUILT)

include $(CLEAR_VARS)
LOCAL_MODULE := privapp-permissions-azenithspace.xml
LOCAL_MODULE_TAGS := optional
LOCAL_MODULE_CLASS := ETC
LOCAL_MODULE_PATH := $(TARGET_OUT_SYSTEM_EXT_ETC)/permissions
LOCAL_SRC_FILES := privapp-permissions-azenithspace.xml
include $(BUILD_PREBUILT)
