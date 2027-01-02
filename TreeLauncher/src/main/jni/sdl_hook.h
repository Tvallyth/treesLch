#ifndef ZALITH_SDL_HOOK_H
#define ZALITH_SDL_HOOK_H

/** 把 SDL 符号的 dlsym 解析结果换成 dlsym 层代理，返回 NULL 表示该符号不拦截 */
void *sdlDlsymProxy(const char *symbol, void *real);
#include <bytehook.h>
typedef bytehook_stub_t (*bytehook_hook_all_fn)(const char *callee_path_name, const char *sym_name, void *new_func, bytehook_hooked_t hooked, void *hooked_arg);
void create_sdl_hooks(bytehook_hook_all_fn hookAll);
void create_sdl_dlopen_hooks(bytehook_hook_all_fn hookAll);

#endif
