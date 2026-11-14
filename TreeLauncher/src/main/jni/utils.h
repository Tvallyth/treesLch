#pragma once

#include <stdbool.h>

#define CLIPBOARD_COPY 2000
#define CLIPBOARD_PASTE 2001
#define CLIPBOARD_OPEN 2002

char** convert_to_char_array(JNIEnv *env, jobjectArray jstringArray);
jobjectArray convert_from_char_array(JNIEnv *env, char **charArray, int num_rows);
void free_char_array(JNIEnv *env, jobjectArray jstringArray, const char **charArray);
jstring convertStringJVM(JNIEnv* srcEnv, JNIEnv* dstEnv, jstring srcStr);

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