/*
 * Thin proxy around Android's /system/lib64/libvulkan.so loaded by
 * libvulkan_wrapper.so via libwehavephones_sysvk_hook.so.
 *
 * libvulkan_wrapper.so calls vkEnumeratePhysicalDevices(inst, &16, pdevs)
 * without querying the device count first. On Pixel 11 Pro's PowerVR C-Series
 * Vulkan driver (25.3@6908880, Android 17), passing a count larger than the
 * actual physical device count leaves *pPhysicalDeviceCount > 1 with NULL
 * trailing entries, causing Android's /system/lib64/libvulkan.so to SIGSEGV
 * while validating dispatch magic (and deadlocking win32u's display_lock).
 *
 * This proxy performs the standard two-step Vulkan query whenever a caller
 * requests more than 1 physical device and clamps *pPhysicalDeviceCount to
 * the actual available count before calling into /system/lib64/libvulkan.so.
 */
#include <dlfcn.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <vulkan/vulkan.h>

#define PROXY_EXPORT __attribute__((visibility("default")))

static pthread_once_t sysvk_once = PTHREAD_ONCE_INIT;
static void *sysvk_handle = NULL;
static PFN_vkCreateInstance real_create_instance = NULL;
static PFN_vkGetInstanceProcAddr real_get_instance_proc_addr = NULL;
static PFN_vkEnumerateInstanceExtensionProperties real_enum_ext_props = NULL;
static PFN_vkEnumerateInstanceVersion real_enum_version = NULL;
static PFN_vkEnumerateInstanceLayerProperties real_enum_layer_props = NULL;

static void init_sysvk(void) {
    sysvk_handle = dlopen("/system/lib64/libvulkan.so", RTLD_NOW);
    if (!sysvk_handle) return;
    real_create_instance = (PFN_vkCreateInstance)dlsym(sysvk_handle, "vkCreateInstance");
    real_get_instance_proc_addr = (PFN_vkGetInstanceProcAddr)dlsym(sysvk_handle, "vkGetInstanceProcAddr");
    real_enum_ext_props = (PFN_vkEnumerateInstanceExtensionProperties)dlsym(
            sysvk_handle, "vkEnumerateInstanceExtensionProperties");
    real_enum_version = (PFN_vkEnumerateInstanceVersion)dlsym(sysvk_handle, "vkEnumerateInstanceVersion");
    real_enum_layer_props = (PFN_vkEnumerateInstanceLayerProperties)dlsym(
            sysvk_handle, "vkEnumerateInstanceLayerProperties");
}

static VKAPI_ATTR VkResult VKAPI_CALL fixed_vkEnumeratePhysicalDevices(
        VkInstance instance,
        uint32_t *pPhysicalDeviceCount,
        VkPhysicalDevice *pPhysicalDevices) {
    pthread_once(&sysvk_once, init_sysvk);
    if (!real_get_instance_proc_addr) return VK_ERROR_INITIALIZATION_FAILED;
    PFN_vkEnumeratePhysicalDevices fn = (PFN_vkEnumeratePhysicalDevices)real_get_instance_proc_addr(
            instance, "vkEnumeratePhysicalDevices");
    if (!fn) return VK_ERROR_INITIALIZATION_FAILED;

    if (pPhysicalDevices && pPhysicalDeviceCount && *pPhysicalDeviceCount > 1) {
        uint32_t available = 0;
        VkResult res = fn(instance, &available, NULL);
        if (res != VK_SUCCESS && res != VK_INCOMPLETE) return res;
        if (available == 0) {
            *pPhysicalDeviceCount = 0;
            return VK_SUCCESS;
        }
        if (*pPhysicalDeviceCount > available) {
            *pPhysicalDeviceCount = available;
        }
    }
    return fn(instance, pPhysicalDeviceCount, pPhysicalDevices);
}

PROXY_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkCreateInstance(
        const VkInstanceCreateInfo *pCreateInfo,
        const VkAllocationCallbacks *pAllocator,
        VkInstance *pInstance) {
    pthread_once(&sysvk_once, init_sysvk);
    return real_create_instance
            ? real_create_instance(pCreateInfo, pAllocator, pInstance)
            : VK_ERROR_INITIALIZATION_FAILED;
}

PROXY_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL vkGetInstanceProcAddr(
        VkInstance instance,
        const char *pName) {
    pthread_once(&sysvk_once, init_sysvk);
    if (!real_get_instance_proc_addr) return NULL;
    if (pName && strcmp(pName, "vkEnumeratePhysicalDevices") == 0) {
        if (real_get_instance_proc_addr(instance, pName)) {
            return (PFN_vkVoidFunction)fixed_vkEnumeratePhysicalDevices;
        }
        return NULL;
    }
    return real_get_instance_proc_addr(instance, pName);
}

PROXY_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkEnumerateInstanceExtensionProperties(
        const char *pLayerName,
        uint32_t *pPropertyCount,
        VkExtensionProperties *pProperties) {
    pthread_once(&sysvk_once, init_sysvk);
    return real_enum_ext_props
            ? real_enum_ext_props(pLayerName, pPropertyCount, pProperties)
            : VK_ERROR_INITIALIZATION_FAILED;
}

PROXY_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkEnumerateInstanceVersion(uint32_t *pApiVersion) {
    pthread_once(&sysvk_once, init_sysvk);
    return real_enum_version ? real_enum_version(pApiVersion) : VK_ERROR_INITIALIZATION_FAILED;
}

PROXY_EXPORT VKAPI_ATTR VkResult VKAPI_CALL vkEnumerateInstanceLayerProperties(
        uint32_t *pPropertyCount,
        VkLayerProperties *pProperties) {
    pthread_once(&sysvk_once, init_sysvk);
    return real_enum_layer_props
            ? real_enum_layer_props(pPropertyCount, pProperties)
            : VK_ERROR_INITIALIZATION_FAILED;
}
