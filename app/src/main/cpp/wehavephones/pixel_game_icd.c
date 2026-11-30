#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <strings.h>
#include <vulkan/vulkan.h>

static PFN_vkGetInstanceProcAddr instance_proc;
static PFN_vkGetInstanceProcAddr physical_proc;
static VkResult (*negotiate)(uint32_t *);

__attribute__((constructor)) static void select_game_driver(void) {
    char name[1024] = {0};
    FILE *stream = fopen("/proc/self/cmdline", "r");
    if (!stream) return;
    fread(name, 1, sizeof(name) - 1, stream);
    fclose(stream);
    const char *base = name;
    for (const char *p = name; *p; ++p) {
        if (*p == '/' || *p == '\\') base = p + 1;
    }
    const char *games[] = {"Wow-arm64.exe", "WowT-arm64.exe", "WowB-arm64.exe",
                           "WowClassic-arm64.exe", "WowClassicT-arm64.exe", "WowClassicB-arm64.exe"};
    for (size_t i = 0; i < sizeof(games)/sizeof(games[0]); ++i) {
        if (strcasecmp(base, games[i])) continue;
        const char *path = getenv("WHP_GAME_WRAPPER");
        void *driver = path ? dlopen(path, RTLD_NOW | RTLD_LOCAL) : NULL;
        if (driver) {
            instance_proc = dlsym(driver, "vk_icdGetInstanceProcAddr");
            physical_proc = dlsym(driver, "vk_icdGetPhysicalDeviceProcAddr");
            negotiate = dlsym(driver, "vk_icdNegotiateLoaderICDInterfaceVersion");
        }
        return;
    }
}

VkResult vk_icdNegotiateLoaderICDInterfaceVersion(uint32_t *version) {
    return negotiate ? negotiate(version) : VK_ERROR_INCOMPATIBLE_DRIVER;
}
PFN_vkVoidFunction vk_icdGetInstanceProcAddr(VkInstance instance, const char *name) {
    return instance_proc ? instance_proc(instance, name) : NULL;
}
PFN_vkVoidFunction vk_icdGetPhysicalDeviceProcAddr(VkInstance instance, const char *name) {
    return physical_proc ? physical_proc(instance, name) : NULL;
}
