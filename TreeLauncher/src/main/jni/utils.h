#pragma once

#include <stdbool.h>
#include <jni.h>
#include "logger/logger.h"

#define NOTIF_TYPE_SDL 0
#define ACTION_INIT_LAUNCHER_INTEGRATION 0
#define ACTION_SEND_TEXTBOX_RECT 1

#define DECL_DLSYM(fn) typedef typeof(&fn) fn##_t;

#define SET_DLSYM_PTR(handle, fn) fn##_t fn##_p; do { dlerror(); void *_p = (handle) ? dlsym((handle), #fn) : NULL; const char *_e = dlerror(); if (_e || !_p) { LOG_TO_E("dlsym(" #fn ") failed: %s", _e ? _e : "unknown error"); } fn##_p = (fn##_t)_p; } while (0)

#define TRY_ATTACH_ENV(env_name, vm, error_message, then) JNIEnv* env_name; do { env_name = get_attached_env(vm); if (env_name == NULL) { LOG_TO_E("%s", error_message); then } } while(0)

JNIEnv* get_attached_env(JavaVM* jvm);
bool notifyLauncher(JNIEnv *dvm_env, int type, int actions[], int len);

#define CLIPBOARD_COPY 2000
#define CLIPBOARD_PASTE 2001
#define CLIPBOARD_OPEN 2002

char** convert_to_char_array(JNIEnv *env, jobjectArray jstringArray);
jobjectArray convert_from_char_array(JNIEnv *env, char **charArray, int num_rows);
void free_char_array(JNIEnv *env, jobjectArray jstringArray, const char **charArray);
jstring convertStringJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jstring srcStr);
jintArray convertIntArrayJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jintArray srcIntArray);

void hookExec();
void installLwjglDlopenHook();
void installEMUIIteratorMititgation();

/**
 * Pins the calling thread onto the fastest CPU cluster of the device.
 *
 * Defined in bigcoreaffinity.c. Only called when the user enabled the big core affinity
 * setting, which reaches the native side as the POJAV_BIG_CORE_AFFINITY environment variable.
 */
void bigcore_set_affinity();
JNIEXPORT jstring JNICALL Java_org_lwjgl_glfw_CallbackBridge_nativeClipboard(JNIEnv* env, jclass clazz, jint action, jbyteArray copySrc);