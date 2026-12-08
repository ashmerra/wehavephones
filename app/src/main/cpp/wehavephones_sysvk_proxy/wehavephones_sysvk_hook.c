/*
 * LD_PRELOAD hook for Wine guest processes using the system Vulkan driver
 * through libvulkan_wrapper.so.
 *
 * When WEHAVEPHONES_SYSVK_PROXY is set, libvulkan_wrapper.so is directed
 * through adrenotools_open_libvulkan(), which this hook intercepts to load
 * libwehavephones_sysvk_proxy.so instead of calling adrenotools. That proxy
 * opens /system/lib64/libvulkan.so and clamps vkEnumeratePhysicalDevices()
 * without touching dlopen/dlsym (which libadrenotools relies on for linker
 * namespace bypass) and without exporting any vk* symbols into LD_PRELOAD.
 */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <stdlib.h>

#define SHIM_EXPORT __attribute__((visibility("default")))

typedef void *(*adrenotools_open_fn)(
        int dlopenFlags,
        int featureFlags,
        const char *tmpLibDir,
        const char *hookLibDir,
        const char *customDriverDir,
        const char *customDriverName,
        const char *fileRedirectDir,
        void **userMappingHandle);

SHIM_EXPORT void *adrenotools_open_libvulkan(
        int dlopenFlags,
        int featureFlags,
        const char *tmpLibDir,
        const char *hookLibDir,
        const char *customDriverDir,
        const char *customDriverName,
        const char *fileRedirectDir,
        void **userMappingHandle) {
    const char *proxy = getenv("WEHAVEPHONES_SYSVK_PROXY");
    if (proxy && *proxy) {
        return dlopen(proxy, dlopenFlags);
    }
    adrenotools_open_fn real_fn = (adrenotools_open_fn)dlsym(RTLD_NEXT, "adrenotools_open_libvulkan");
    if (!real_fn) return NULL;
    return real_fn(dlopenFlags, featureFlags, tmpLibDir, hookLibDir, customDriverDir,
                   customDriverName, fileRedirectDir, userMappingHandle);
}
