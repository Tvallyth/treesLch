#ifndef TREE_LOGGER_H
#define TREE_LOGGER_H
#include <android/log.h>
#define LOG_TO_E(...) __android_log_print(ANDROID_LOG_ERROR, "TreeSDL", __VA_ARGS__)
#define LOG_TO_W(...) __android_log_print(ANDROID_LOG_WARN, "TreeSDL", __VA_ARGS__)
#define LOG_TO_I(...) __android_log_print(ANDROID_LOG_INFO, "TreeSDL", __VA_ARGS__)
#define LOG_TO_D(...) __android_log_print(ANDROID_LOG_DEBUG, "TreeSDL", __VA_ARGS__)
#endif
