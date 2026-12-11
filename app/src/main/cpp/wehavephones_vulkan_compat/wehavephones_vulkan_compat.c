/*
 * Implicit Vulkan layer for the wrapper on GPUs without native BCn, found on
 * the Pixel 8a (Mali-G715). It forwards what DXVK 2.3 does through Vulkan 1.3
 * entry points to the fixes the wrapper and the BCn compute layer only apply
 * through the Vulkan 1.0 ones:
 *
 * - BCn: both emulations report support through
 *   vkGetPhysicalDeviceFormatProperties and decode in vkCmdCopyBufferToImage.
 *   DXVK reads VkFormatProperties3 and uploads with vkCmdCopyBufferToImage2,
 *   so it rejected every BC shader resource view (WoW then looped on device
 *   recovery until Android killed it) and later sampled undecoded blocks.
 *   For BC formats this layer ORs the emulated flags into the v2/v3 result
 *   and turns v2 buffer-to-image copies into v1 copies.
 * - Shaders: see the Mali shader fixes below.
 * - Multi-draw indirect: see the emulation below.
 * - Command pool memory on Mali: see the reset fix below.
 *
 * Everything else passes through. Enabled by ENABLE_WEHAVEPHONES_VULKAN_COMPAT=1
 * (see VulkanCompatLayer.java).
 */
#include <dlfcn.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <vulkan/vulkan.h>

#define LAYER_EXPORT __attribute__((visibility("default")))
#define LOG_PREFIX "wehavephones-vulkan-compat: "

/* vk_layer.h is not in NDK 22; these definitions match the loader ABI. */
typedef enum {
    LAYER_LINK_INFO = 0
} LayerFunction;

typedef struct LayerInstanceLink {
    struct LayerInstanceLink *pNext;
    PFN_vkGetInstanceProcAddr pfnNextGetInstanceProcAddr;
    void *pfnNextGetPhysicalDeviceProcAddr;
} LayerInstanceLink;

typedef struct {
    VkStructureType sType;
    const void *pNext;
    LayerFunction function;
    union {
        LayerInstanceLink *pLayerInfo;
        void *other;
    } u;
} LayerInstanceCreateInfo;

typedef struct LayerDeviceLink {
    struct LayerDeviceLink *pNext;
    PFN_vkGetInstanceProcAddr pfnNextGetInstanceProcAddr;
    PFN_vkGetDeviceProcAddr pfnNextGetDeviceProcAddr;
} LayerDeviceLink;

typedef struct {
    VkStructureType sType;
    const void *pNext;
    LayerFunction function;
    union {
        LayerDeviceLink *pLayerInfo;
        void *other;
    } u;
} LayerDeviceCreateInfo;

/* Vulkan 1.3 VkFormatProperties3 (VK_STRUCTURE_TYPE_FORMAT_PROPERTIES_3). */
#define STRUCTURE_TYPE_FORMAT_PROPERTIES_3 ((VkStructureType)1000360000)
typedef struct {
    VkStructureType sType;
    void *pNext;
    uint64_t linearTilingFeatures;
    uint64_t optimalTilingFeatures;
    uint64_t bufferFeatures;
} FormatProperties3;

/* What the wrapper reports for an emulated BCn format. */
#define EMULATED_BCN_FEATURES (VK_FORMAT_FEATURE_SAMPLED_IMAGE_BIT | VK_FORMAT_FEATURE_BLIT_SRC_BIT \
        | VK_FORMAT_FEATURE_SAMPLED_IMAGE_FILTER_LINEAR_BIT | VK_FORMAT_FEATURE_TRANSFER_DST_BIT)

#define MAX_ENTRIES 32

typedef struct {
    void *key;
    VkInstance instance;
    PFN_vkGetInstanceProcAddr nextGipa;
    PFN_vkDestroyInstance destroyInstance;
    PFN_vkGetPhysicalDeviceFormatProperties formatProperties;
    PFN_vkGetPhysicalDeviceFormatProperties2 formatProperties2;
    PFN_vkGetPhysicalDeviceFormatProperties2 formatProperties2Khr;
    PFN_vkGetPhysicalDeviceImageFormatProperties imageFormatProperties;
    PFN_vkGetPhysicalDeviceImageFormatProperties2 imageFormatProperties2;
    PFN_vkGetPhysicalDeviceImageFormatProperties2 imageFormatProperties2Khr;
    PFN_vkGetPhysicalDeviceFeatures features;
    PFN_vkGetPhysicalDeviceFeatures2 features2;
    PFN_vkGetPhysicalDeviceFeatures2 features2Khr;
} InstanceEntry;

/* VK_KHR_copy_commands2 / Vulkan 1.3 buffer-to-image copy. */
typedef struct {
    VkStructureType sType;
    const void *pNext;
    VkDeviceSize bufferOffset;
    uint32_t bufferRowLength;
    uint32_t bufferImageHeight;
    VkImageSubresourceLayers imageSubresource;
    VkOffset3D imageOffset;
    VkExtent3D imageExtent;
} BufferImageCopy2;

typedef struct {
    VkStructureType sType;
    const void *pNext;
    VkBuffer srcBuffer;
    VkImage dstImage;
    VkImageLayout dstImageLayout;
    uint32_t regionCount;
    const BufferImageCopy2 *pRegions;
} CopyBufferToImageInfo2;

typedef void (VKAPI_PTR *PFN_CmdCopyBufferToImage2)(VkCommandBuffer, const CopyBufferToImageInfo2 *);

typedef struct {
    void *key;
    PFN_vkGetDeviceProcAddr nextGdpa;
    PFN_vkDestroyDevice destroyDevice;
    PFN_CmdCopyBufferToImage2 copyBufferToImage2;
    PFN_CmdCopyBufferToImage2 copyBufferToImage2Khr;
    PFN_vkCreateShaderModule createShaderModule;
    PFN_vkCreateGraphicsPipelines createGraphicsPipelines;
    PFN_vkCreateComputePipelines createComputePipelines;
    PFN_vkAllocateDescriptorSets allocateDescriptorSets;
    PFN_vkQueueWaitIdle queueWaitIdle;
    PFN_vkQueuePresentKHR queuePresentKHR;
    int powervr;
    int bgra8StorageCompat;
    PFN_vkCreateImage createImage;
    int splitMultiDraw;
    PFN_vkCmdDrawIndirect drawIndirect;
    PFN_vkCmdDrawIndexedIndirect drawIndexedIndirect;
    PFN_vkResetCommandPool resetCommandPool;
} DeviceEntry;

static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
/* One lock for both PowerVR upload paths: see copyBufferToImage2. Recursive so a
   BCn layer above this one can allocate while its own copy holds it. */
static pthread_mutex_t powervrUploadLock = PTHREAD_RECURSIVE_MUTEX_INITIALIZER_NP;
static InstanceEntry instances[MAX_ENTRIES];
static DeviceEntry devices[MAX_ENTRIES];
static InstanceEntry lastInstance;
static uint32_t loggedFormats[8];
static int loggedBgra8StorageFeat;
static int loggedBgra8StorageQuery;
static int loggedBgra8StorageCreate;
static int loggedQueuePresentSync;

static void *dispatchKey(const void *handle) {
    return handle ? *(void **)handle : NULL;
}

/* Instances and their physical devices share the loader dispatch key. */
static InstanceEntry findInstance(const void *handle) {
    void *key = dispatchKey(handle);
    InstanceEntry found = {0};
    pthread_mutex_lock(&lock);
    found = lastInstance;
    for (int i = 0; i < MAX_ENTRIES; i++) {
        if (instances[i].key && instances[i].key == key) {
            found = instances[i];
            break;
        }
    }
    pthread_mutex_unlock(&lock);
    return found;
}

static DeviceEntry findDevice(const void *handle) {
    void *key = dispatchKey(handle);
    DeviceEntry found = {0};
    pthread_mutex_lock(&lock);
    for (int i = 0; i < MAX_ENTRIES; i++) {
        if (devices[i].key && devices[i].key == key) {
            found = devices[i];
            break;
        }
    }
    pthread_mutex_unlock(&lock);
    return found;
}

#define VENDOR_ID_ARM 0x13B5
#define VENDOR_ID_IMAGINATION 0x1010

static uint32_t vendorOf(const InstanceEntry *entry, VkPhysicalDevice physicalDevice) {
    PFN_vkGetPhysicalDeviceProperties properties = entry->nextGipa
            ? (PFN_vkGetPhysicalDeviceProperties)entry->nextGipa(entry->instance, "vkGetPhysicalDeviceProperties") : NULL;
    if (!properties) return 0;
    VkPhysicalDeviceProperties native;
    memset(&native, 0, sizeof(native));
    properties(physicalDevice, &native);
    return native.vendorID;
}

/*
 * The PowerVR workarounds (BGRA8 storage, upload locking and the wait before
 * present) only run on Imagination GPUs, such as the Pixel 11's C-Series.
 * WEHAVEPHONES_VULKAN_COMPAT_POWERVR=1 forces them on another driver for
 * testing, and 0 turns them off.
 */
static int isPowerVR(const InstanceEntry *entry, VkPhysicalDevice physicalDevice) {
    const char *value = getenv("WEHAVEPHONES_VULKAN_COMPAT_POWERVR");
    if (value && *value) return value[0] == '1';
    return vendorOf(entry, physicalDevice) == VENDOR_ID_IMAGINATION;
}

static int isBcFormat(VkFormat format) {
    return format >= VK_FORMAT_BC1_RGB_UNORM_BLOCK && format <= VK_FORMAT_BC7_SRGB_BLOCK;
}

static void logOnce(VkFormat format, uint32_t before, uint32_t emulated) {
    uint32_t bit = (uint32_t)(format - VK_FORMAT_BC1_RGB_UNORM_BLOCK);
    int first;
    pthread_mutex_lock(&lock);
    first = !(loggedFormats[bit / 32] & (1u << (bit % 32)));
    loggedFormats[bit / 32] |= 1u << (bit % 32);
    pthread_mutex_unlock(&lock);
    if (first) {
        fprintf(stderr, LOG_PREFIX "format %d optimal 0x%x -> 0x%x\n", (int)format, before, before | emulated);
    }
}

static void addEmulatedFeatures(const InstanceEntry *entry, VkPhysicalDevice physicalDevice,
                                VkFormat format, VkFormatProperties2 *properties) {
    if (!entry->formatProperties || !properties) return;
    if (format == VK_FORMAT_B8G8R8A8_UNORM) {
        if (!(properties->formatProperties.optimalTilingFeatures & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT)
                && isPowerVR(entry, physicalDevice)) {
            VkFormatProperties rgba;
            memset(&rgba, 0, sizeof(rgba));
            entry->formatProperties(physicalDevice, VK_FORMAT_R8G8B8A8_UNORM, &rgba);
            if (rgba.optimalTilingFeatures & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT) {
                uint32_t before = properties->formatProperties.optimalTilingFeatures;
                properties->formatProperties.optimalTilingFeatures |= VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT;
                for (VkBaseOutStructure *next = (VkBaseOutStructure *)properties->pNext; next; next = next->pNext) {
                    if (next->sType != STRUCTURE_TYPE_FORMAT_PROPERTIES_3) continue;
                    ((FormatProperties3 *)next)->optimalTilingFeatures |= VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT;
                }
                if (!loggedBgra8StorageFeat) {
                    loggedBgra8StorageFeat = 1;
                    fprintf(stderr, LOG_PREFIX "format B8G8R8A8_UNORM optimal 0x%x -> 0x%x (+STORAGE_IMAGE)\n",
                            before, properties->formatProperties.optimalTilingFeatures);
                }
            }
        }
        return;
    }
    if (!isBcFormat(format)) return;
    VkFormatProperties emulated;
    memset(&emulated, 0, sizeof(emulated));
    entry->formatProperties(physicalDevice, format, &emulated);
    /* The BCn compute layer can sit above this one; it decodes these formats
       for sampling and transfers, as the wrapper's own emulation does. */
    if (!emulated.optimalTilingFeatures) emulated.optimalTilingFeatures = EMULATED_BCN_FEATURES;
    logOnce(format, properties->formatProperties.optimalTilingFeatures, emulated.optimalTilingFeatures);

    properties->formatProperties.linearTilingFeatures |= emulated.linearTilingFeatures;
    properties->formatProperties.optimalTilingFeatures |= emulated.optimalTilingFeatures;
    properties->formatProperties.bufferFeatures |= emulated.bufferFeatures;
    for (VkBaseOutStructure *next = (VkBaseOutStructure *)properties->pNext; next; next = next->pNext) {
        if (next->sType != STRUCTURE_TYPE_FORMAT_PROPERTIES_3) continue;
        FormatProperties3 *properties3 = (FormatProperties3 *)next;
        properties3->linearTilingFeatures |= emulated.linearTilingFeatures;
        properties3->optimalTilingFeatures |= emulated.optimalTilingFeatures;
        properties3->bufferFeatures |= emulated.bufferFeatures;
    }
}

static VKAPI_ATTR void VKAPI_CALL layerGetPhysicalDeviceFormatProperties2(
        VkPhysicalDevice physicalDevice, VkFormat format, VkFormatProperties2 *properties) {
    InstanceEntry entry = findInstance(physicalDevice);
    PFN_vkGetPhysicalDeviceFormatProperties2 next = entry.formatProperties2 ? entry.formatProperties2 : entry.formatProperties2Khr;
    if (!next) return;
    next(physicalDevice, format, properties);
    addEmulatedFeatures(&entry, physicalDevice, format, properties);
}

static VKAPI_ATTR void VKAPI_CALL layerGetPhysicalDeviceFormatProperties2Khr(
        VkPhysicalDevice physicalDevice, VkFormat format, VkFormatProperties2 *properties) {
    InstanceEntry entry = findInstance(physicalDevice);
    PFN_vkGetPhysicalDeviceFormatProperties2 next = entry.formatProperties2Khr ? entry.formatProperties2Khr : entry.formatProperties2;
    if (!next) return;
    next(physicalDevice, format, properties);
    addEmulatedFeatures(&entry, physicalDevice, format, properties);
}

/*
 * PowerVR C-Series (Pixel 11 Pro) supports VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT
 * on R8G8B8A8_UNORM but omits it on B8G8R8A8_UNORM. WoW still creates a
 * 512x512x16 mipmapped B8G8R8A8_UNORM texture with D3D11_BIND_UNORDERED_ACCESS
 * even after detecting BGRA8 UAV support is false, causing DXVK's
 * CheckImageSupport query to fail with VK_ERROR_FORMAT_NOT_SUPPORTED and WoW
 * to enter an infinite GxRestart device-recovery loop. Retrying the query and
 * image creation with VK_IMAGE_CREATE_EXTENDED_USAGE_BIT satisfies Vulkan
 * (R8G8B8A8_UNORM is format-compatible and supports STORAGE_IMAGE) while
 * leaving B8G8R8A8_UNORM format features truthful.
 */
static int needsBgra8StorageCompat(const InstanceEntry *entry, VkPhysicalDevice physicalDevice) {
    if (!entry->formatProperties) return 0;
    VkFormatProperties props;
    memset(&props, 0, sizeof(props));
    entry->formatProperties(physicalDevice, VK_FORMAT_B8G8R8A8_UNORM, &props);
    return !(props.optimalTilingFeatures & VK_FORMAT_FEATURE_STORAGE_IMAGE_BIT);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerGetPhysicalDeviceImageFormatProperties(
        VkPhysicalDevice physicalDevice, VkFormat format, VkImageType type,
        VkImageTiling tiling, VkImageUsageFlags usage, VkImageCreateFlags flags,
        VkImageFormatProperties *properties) {
    InstanceEntry entry = findInstance(physicalDevice);
    if (!entry.imageFormatProperties) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult result = entry.imageFormatProperties(physicalDevice, format, type, tiling, usage, flags, properties);
    if (result == VK_ERROR_FORMAT_NOT_SUPPORTED && format == VK_FORMAT_B8G8R8A8_UNORM
            && (usage & VK_IMAGE_USAGE_STORAGE_BIT) && !(flags & VK_IMAGE_CREATE_EXTENDED_USAGE_BIT)
            && isPowerVR(&entry, physicalDevice)) {
        result = entry.imageFormatProperties(physicalDevice, format, type, tiling, usage,
                flags | VK_IMAGE_CREATE_EXTENDED_USAGE_BIT, properties);
        if (!loggedBgra8StorageQuery) {
            loggedBgra8StorageQuery = 1;
            fprintf(stderr, LOG_PREFIX "B8G8R8A8_UNORM storage image query retried with EXTENDED_USAGE -> %d\n", (int)result);
        }
    }
    return result;
}

static VkResult getImageFormatProperties2(
        VkPhysicalDevice physicalDevice, const VkPhysicalDeviceImageFormatInfo2 *info,
        VkImageFormatProperties2 *properties, int khr) {
    InstanceEntry entry = findInstance(physicalDevice);
    PFN_vkGetPhysicalDeviceImageFormatProperties2 next = khr && entry.imageFormatProperties2Khr
            ? entry.imageFormatProperties2Khr
            : entry.imageFormatProperties2 ? entry.imageFormatProperties2 : entry.imageFormatProperties2Khr;
    if (!next) return VK_ERROR_INITIALIZATION_FAILED;
    VkResult result = next(physicalDevice, info, properties);
    if (result == VK_ERROR_FORMAT_NOT_SUPPORTED && info && info->format == VK_FORMAT_B8G8R8A8_UNORM
            && (info->usage & VK_IMAGE_USAGE_STORAGE_BIT)
            && !(info->flags & VK_IMAGE_CREATE_EXTENDED_USAGE_BIT)
            && isPowerVR(&entry, physicalDevice)) {
        VkPhysicalDeviceImageFormatInfo2 retry = *info;
        retry.flags |= VK_IMAGE_CREATE_EXTENDED_USAGE_BIT;
        result = next(physicalDevice, &retry, properties);
        if (!loggedBgra8StorageQuery) {
            loggedBgra8StorageQuery = 1;
            fprintf(stderr, LOG_PREFIX "B8G8R8A8_UNORM storage image query2 retried with EXTENDED_USAGE -> %d\n", (int)result);
        }
    }
    return result;
}

static VKAPI_ATTR VkResult VKAPI_CALL layerGetPhysicalDeviceImageFormatProperties2(
        VkPhysicalDevice physicalDevice, const VkPhysicalDeviceImageFormatInfo2 *info,
        VkImageFormatProperties2 *properties) {
    return getImageFormatProperties2(physicalDevice, info, properties, 0);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerGetPhysicalDeviceImageFormatProperties2Khr(
        VkPhysicalDevice physicalDevice, const VkPhysicalDeviceImageFormatInfo2 *info,
        VkImageFormatProperties2 *properties) {
    return getImageFormatProperties2(physicalDevice, info, properties, 1);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerCreateImage(
        VkDevice device, const VkImageCreateInfo *createInfo,
        const VkAllocationCallbacks *allocator, VkImage *image) {
    DeviceEntry entry = findDevice(device);
    if (!entry.createImage) return VK_ERROR_INITIALIZATION_FAILED;
    if (entry.bgra8StorageCompat && createInfo && createInfo->format == VK_FORMAT_B8G8R8A8_UNORM
            && (createInfo->usage & VK_IMAGE_USAGE_STORAGE_BIT)
            && !(createInfo->flags & VK_IMAGE_CREATE_EXTENDED_USAGE_BIT)) {
        VkImageCreateInfo patched = *createInfo;
        patched.flags |= VK_IMAGE_CREATE_EXTENDED_USAGE_BIT;
        VkResult result = entry.createImage(device, &patched, allocator, image);
        if (!loggedBgra8StorageCreate) {
            loggedBgra8StorageCreate = 1;
            fprintf(stderr, LOG_PREFIX "vkCreateImage B8G8R8A8_UNORM (%ux%u mips=%u layers=%u usage=0x%x flags=0x%x) with EXTENDED_USAGE -> %d\n",
                    createInfo->extent.width, createInfo->extent.height,
                    createInfo->mipLevels, createInfo->arrayLayers,
                    createInfo->usage, createInfo->flags, (int)result);
        }
        return result;
    }
    return entry.createImage(device, createInfo, allocator, image);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerCreateInstance(
        const VkInstanceCreateInfo *createInfo, const VkAllocationCallbacks *allocator, VkInstance *instance) {
    LayerInstanceCreateInfo *link = (LayerInstanceCreateInfo *)createInfo->pNext;
    while (link && !(link->sType == VK_STRUCTURE_TYPE_LOADER_INSTANCE_CREATE_INFO && link->function == LAYER_LINK_INFO)) {
        link = (LayerInstanceCreateInfo *)link->pNext;
    }
    if (!link) return VK_ERROR_INITIALIZATION_FAILED;

    PFN_vkGetInstanceProcAddr nextGipa = link->u.pLayerInfo->pfnNextGetInstanceProcAddr;
    link->u.pLayerInfo = link->u.pLayerInfo->pNext;
    PFN_vkCreateInstance createInstance = (PFN_vkCreateInstance)nextGipa(VK_NULL_HANDLE, "vkCreateInstance");
    if (!createInstance) return VK_ERROR_INITIALIZATION_FAILED;

    VkResult result = createInstance(createInfo, allocator, instance);
    if (result != VK_SUCCESS) return result;

    InstanceEntry entry = {0};
    entry.key = dispatchKey(*instance);
    entry.instance = *instance;
    entry.nextGipa = nextGipa;
    entry.destroyInstance = (PFN_vkDestroyInstance)nextGipa(*instance, "vkDestroyInstance");
    entry.formatProperties = (PFN_vkGetPhysicalDeviceFormatProperties)nextGipa(*instance, "vkGetPhysicalDeviceFormatProperties");
    entry.formatProperties2 = (PFN_vkGetPhysicalDeviceFormatProperties2)nextGipa(*instance, "vkGetPhysicalDeviceFormatProperties2");
    entry.formatProperties2Khr = (PFN_vkGetPhysicalDeviceFormatProperties2)nextGipa(*instance, "vkGetPhysicalDeviceFormatProperties2KHR");
    entry.imageFormatProperties = (PFN_vkGetPhysicalDeviceImageFormatProperties)nextGipa(*instance, "vkGetPhysicalDeviceImageFormatProperties");
    entry.imageFormatProperties2 = (PFN_vkGetPhysicalDeviceImageFormatProperties2)nextGipa(*instance, "vkGetPhysicalDeviceImageFormatProperties2");
    entry.imageFormatProperties2Khr = (PFN_vkGetPhysicalDeviceImageFormatProperties2)nextGipa(*instance, "vkGetPhysicalDeviceImageFormatProperties2KHR");
    entry.features = (PFN_vkGetPhysicalDeviceFeatures)nextGipa(*instance, "vkGetPhysicalDeviceFeatures");
    entry.features2 = (PFN_vkGetPhysicalDeviceFeatures2)nextGipa(*instance, "vkGetPhysicalDeviceFeatures2");
    entry.features2Khr = (PFN_vkGetPhysicalDeviceFeatures2)nextGipa(*instance, "vkGetPhysicalDeviceFeatures2KHR");

    pthread_mutex_lock(&lock);
    lastInstance = entry;
    for (int i = 0; i < MAX_ENTRIES; i++) {
        if (!instances[i].key || instances[i].key == entry.key) {
            instances[i] = entry;
            break;
        }
    }
    pthread_mutex_unlock(&lock);
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL layerDestroyInstance(VkInstance instance, const VkAllocationCallbacks *allocator) {
    InstanceEntry entry = findInstance(instance);
    void *key = dispatchKey(instance);
    pthread_mutex_lock(&lock);
    for (int i = 0; i < MAX_ENTRIES; i++) {
        if (instances[i].key == key) memset(&instances[i], 0, sizeof(instances[i]));
    }
    if (lastInstance.key == key) memset(&lastInstance, 0, sizeof(lastInstance));
    pthread_mutex_unlock(&lock);
    if (entry.destroyInstance) entry.destroyInstance(instance, allocator);
}

/*
 * Multi-draw indirect. DXVK requires multiDrawIndirect for D3D11 feature
 * level 11_0, which retail WoW needs, and Samsung's Mali-G68 driver (Galaxy
 * A35, driver 38.1) lacks it, so WoW reported an unsupported 3D accelerator.
 * DXVK only issues counts above one when it merges consecutive D3D11
 * indirect draws, so this layer reports the feature, keeps it out of device
 * creation and replays such draws one at a time. It also hides
 * drawIndirectCount, whose GPU-side count cannot be split. Set
 * WEHAVEPHONES_VULKAN_COMPAT_SPLIT_MULTI_DRAW=1 to force this on a driver
 * with the feature, or 0 to turn it off.
 */
#define STRUCTURE_TYPE_VULKAN_1_2_FEATURES ((VkStructureType)51)

static int splitMultiDrawMode(void) {
    const char *value = getenv("WEHAVEPHONES_VULKAN_COMPAT_SPLIT_MULTI_DRAW");
    if (!value || !*value) return -1;
    return value[0] == '1';
}

static int emulatesMultiDraw(const InstanceEntry *entry, VkPhysicalDevice physicalDevice) {
    int mode = splitMultiDrawMode();
    if (mode >= 0) return mode;
    if (!entry->features) return 0;
    VkPhysicalDeviceFeatures native;
    memset(&native, 0, sizeof(native));
    entry->features(physicalDevice, &native);
    return !native.multiDrawIndirect;
}

static void reportMultiDraw(VkPhysicalDeviceFeatures *features, void *chain) {
    features->multiDrawIndirect = VK_TRUE;
    for (VkBaseOutStructure *next = chain; next; next = next->pNext) {
        if (next->sType == STRUCTURE_TYPE_VULKAN_1_2_FEATURES) {
            ((VkPhysicalDeviceVulkan12Features *)next)->drawIndirectCount = VK_FALSE;
        }
    }
}

static VKAPI_ATTR void VKAPI_CALL layerGetPhysicalDeviceFeatures(
        VkPhysicalDevice physicalDevice, VkPhysicalDeviceFeatures *features) {
    InstanceEntry entry = findInstance(physicalDevice);
    if (!entry.features) return;
    entry.features(physicalDevice, features);
    if (emulatesMultiDraw(&entry, physicalDevice)) reportMultiDraw(features, NULL);
}

static void getFeatures2(VkPhysicalDevice physicalDevice, VkPhysicalDeviceFeatures2 *features, int khr) {
    InstanceEntry entry = findInstance(physicalDevice);
    PFN_vkGetPhysicalDeviceFeatures2 next = khr && entry.features2Khr ? entry.features2Khr
            : entry.features2 ? entry.features2 : entry.features2Khr;
    if (!next) return;
    next(physicalDevice, features);
    if (emulatesMultiDraw(&entry, physicalDevice)) reportMultiDraw(&features->features, features->pNext);
}

static VKAPI_ATTR void VKAPI_CALL layerGetPhysicalDeviceFeatures2(
        VkPhysicalDevice physicalDevice, VkPhysicalDeviceFeatures2 *features) {
    getFeatures2(physicalDevice, features, 0);
}

static VKAPI_ATTR void VKAPI_CALL layerGetPhysicalDeviceFeatures2Khr(
        VkPhysicalDevice physicalDevice, VkPhysicalDeviceFeatures2 *features) {
    getFeatures2(physicalDevice, features, 1);
}

static VKAPI_ATTR void VKAPI_CALL layerCmdDrawIndirect(VkCommandBuffer commandBuffer, VkBuffer buffer,
        VkDeviceSize offset, uint32_t drawCount, uint32_t stride) {
    DeviceEntry entry = findDevice(commandBuffer);
    if (!entry.drawIndirect) return;
    if (drawCount <= 1) {
        entry.drawIndirect(commandBuffer, buffer, offset, drawCount, stride);
        return;
    }
    for (uint32_t i = 0; i < drawCount; i++) {
        entry.drawIndirect(commandBuffer, buffer, offset + (VkDeviceSize)i * stride, 1, stride);
    }
}

static VKAPI_ATTR void VKAPI_CALL layerCmdDrawIndexedIndirect(VkCommandBuffer commandBuffer, VkBuffer buffer,
        VkDeviceSize offset, uint32_t drawCount, uint32_t stride) {
    DeviceEntry entry = findDevice(commandBuffer);
    if (!entry.drawIndexedIndirect) return;
    if (drawCount <= 1) {
        entry.drawIndexedIndirect(commandBuffer, buffer, offset, drawCount, stride);
        return;
    }
    for (uint32_t i = 0; i < drawCount; i++) {
        entry.drawIndexedIndirect(commandBuffer, buffer, offset + (VkDeviceSize)i * stride, 1, stride);
    }
}

/*
 * Command pool memory on Mali. DXVK resets each command pool for reuse
 * without VK_COMMAND_POOL_RESET_RELEASE_RESOURCES_BIT. Arm's driver (Pixel 8a,
 * Mali-G715) then keeps a 64 KiB block of host memory from every few resets
 * and never reuses it, so WoW grew by about 13 MB a minute until Android ran
 * out of memory and the game froze. Releasing the resources on every reset
 * keeps the memory flat with no measurable frame rate cost. Set
 * WEHAVEPHONES_VULKAN_COMPAT_RELEASE_POOLS=1 to force this on another driver,
 * or 0 to turn it off.
 */
static int releasesPoolMemory(const InstanceEntry *entry, VkPhysicalDevice physicalDevice) {
    const char *value = getenv("WEHAVEPHONES_VULKAN_COMPAT_RELEASE_POOLS");
    if (value && *value) return value[0] == '1';
    return vendorOf(entry, physicalDevice) == VENDOR_ID_ARM;
}

static VKAPI_ATTR VkResult VKAPI_CALL layerResetCommandPool(VkDevice device, VkCommandPool commandPool,
        VkCommandPoolResetFlags flags) {
    DeviceEntry entry = findDevice(device);
    if (!entry.resetCommandPool) return VK_ERROR_DEVICE_LOST;
    return entry.resetCommandPool(device, commandPool, flags | VK_COMMAND_POOL_RESET_RELEASE_RESOURCES_BIT);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerCreateDevice(
        VkPhysicalDevice physicalDevice, const VkDeviceCreateInfo *createInfo,
        const VkAllocationCallbacks *allocator, VkDevice *device) {
    LayerDeviceCreateInfo *link = (LayerDeviceCreateInfo *)createInfo->pNext;
    while (link && !(link->sType == VK_STRUCTURE_TYPE_LOADER_DEVICE_CREATE_INFO && link->function == LAYER_LINK_INFO)) {
        link = (LayerDeviceCreateInfo *)link->pNext;
    }
    if (!link) return VK_ERROR_INITIALIZATION_FAILED;

    PFN_vkGetInstanceProcAddr nextGipa = link->u.pLayerInfo->pfnNextGetInstanceProcAddr;
    PFN_vkGetDeviceProcAddr nextGdpa = link->u.pLayerInfo->pfnNextGetDeviceProcAddr;
    link->u.pLayerInfo = link->u.pLayerInfo->pNext;
    InstanceEntry instance = findInstance(physicalDevice);
    PFN_vkCreateDevice createDevice = (PFN_vkCreateDevice)nextGipa(instance.instance, "vkCreateDevice");
    if (!createDevice) return VK_ERROR_INITIALIZATION_FAILED;

    /* An emulated multiDrawIndirect is not enabled on the driver. DXVK owns
       the chained feature structs, so the flag is cleared and restored. */
    int splitMultiDraw = emulatesMultiDraw(&instance, physicalDevice);
    VkDeviceCreateInfo patchedInfo = *createInfo;
    VkPhysicalDeviceFeatures enabledFeatures;
    VkPhysicalDeviceFeatures2 *features2 = NULL;
    VkBool32 features2MultiDraw = VK_FALSE;
    if (splitMultiDraw) {
        if (createInfo->pEnabledFeatures) {
            enabledFeatures = *createInfo->pEnabledFeatures;
            enabledFeatures.multiDrawIndirect = VK_FALSE;
            patchedInfo.pEnabledFeatures = &enabledFeatures;
        }
        for (const VkBaseInStructure *next = createInfo->pNext; next; next = next->pNext) {
            if (next->sType == VK_STRUCTURE_TYPE_PHYSICAL_DEVICE_FEATURES_2) {
                features2 = (VkPhysicalDeviceFeatures2 *)next;
                features2MultiDraw = features2->features.multiDrawIndirect;
                features2->features.multiDrawIndirect = VK_FALSE;
                break;
            }
        }
    }

    VkResult result = createDevice(physicalDevice, &patchedInfo, allocator, device);
    if (features2) features2->features.multiDrawIndirect = features2MultiDraw;
    if (result != VK_SUCCESS) return result;

    DeviceEntry entry = {0};
    entry.key = dispatchKey(*device);
    entry.nextGdpa = nextGdpa;
    entry.destroyDevice = (PFN_vkDestroyDevice)nextGdpa(*device, "vkDestroyDevice");
    entry.copyBufferToImage2 = (PFN_CmdCopyBufferToImage2)nextGdpa(*device, "vkCmdCopyBufferToImage2");
    entry.copyBufferToImage2Khr = (PFN_CmdCopyBufferToImage2)nextGdpa(*device, "vkCmdCopyBufferToImage2KHR");
    entry.createShaderModule = (PFN_vkCreateShaderModule)nextGdpa(*device, "vkCreateShaderModule");
    entry.createGraphicsPipelines = (PFN_vkCreateGraphicsPipelines)nextGdpa(*device, "vkCreateGraphicsPipelines");
    entry.createComputePipelines = (PFN_vkCreateComputePipelines)nextGdpa(*device, "vkCreateComputePipelines");
    entry.powervr = isPowerVR(&instance, physicalDevice);
    if (entry.powervr) {
        entry.allocateDescriptorSets = (PFN_vkAllocateDescriptorSets)nextGdpa(*device, "vkAllocateDescriptorSets");
        entry.queueWaitIdle = (PFN_vkQueueWaitIdle)nextGdpa(*device, "vkQueueWaitIdle");
        entry.queuePresentKHR = (PFN_vkQueuePresentKHR)nextGdpa(*device, "vkQueuePresentKHR");
        entry.bgra8StorageCompat = needsBgra8StorageCompat(&instance, physicalDevice);
        entry.createImage = (PFN_vkCreateImage)nextGdpa(*device, "vkCreateImage");
        fprintf(stderr, LOG_PREFIX "PowerVR workarounds on (BGRA8 storage %s)\n",
                entry.bgra8StorageCompat ? "emulated" : "native");
    }
    entry.splitMultiDraw = splitMultiDraw;
    entry.drawIndirect = (PFN_vkCmdDrawIndirect)nextGdpa(*device, "vkCmdDrawIndirect");
    entry.drawIndexedIndirect = (PFN_vkCmdDrawIndexedIndirect)nextGdpa(*device, "vkCmdDrawIndexedIndirect");
    if (releasesPoolMemory(&instance, physicalDevice)) {
        entry.resetCommandPool = (PFN_vkResetCommandPool)nextGdpa(*device, "vkResetCommandPool");
        if (entry.resetCommandPool) fprintf(stderr, LOG_PREFIX "command pool resets release their memory\n");
    }
    if (splitMultiDraw) fprintf(stderr, LOG_PREFIX "multi-draw indirect is emulated with single draws\n");
    pthread_mutex_lock(&lock);
    for (int i = 0; i < MAX_ENTRIES; i++) {
        if (!devices[i].key || devices[i].key == entry.key) {
            devices[i] = entry;
            break;
        }
    }
    pthread_mutex_unlock(&lock);
    return VK_SUCCESS;
}

static VKAPI_ATTR void VKAPI_CALL layerDestroyDevice(VkDevice device, const VkAllocationCallbacks *allocator) {
    DeviceEntry entry = findDevice(device);
    void *key = dispatchKey(device);
    pthread_mutex_lock(&lock);
    for (int i = 0; i < MAX_ENTRIES; i++) {
        if (devices[i].key == key) memset(&devices[i], 0, sizeof(devices[i]));
    }
    pthread_mutex_unlock(&lock);
    if (entry.destroyDevice) entry.destroyDevice(device, allocator);
}

/*
 * The loader's exported vkCmdCopyBufferToImage dispatches from the top of the
 * layer chain, so the BCn compute layer sees the copy even when it sits above
 * this layer; the wrapper's emulation sees it either way.
 */
static PFN_vkCmdCopyBufferToImage loaderCopyBufferToImage;
static pthread_once_t loaderCopyOnce = PTHREAD_ONCE_INIT;

static void resolveLoaderCopy(void) {
    void *loader = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_NOLOAD);
    if (!loader) loader = dlopen("libvulkan.so", RTLD_NOW | RTLD_NOLOAD);
    if (loader) loaderCopyBufferToImage = (PFN_vkCmdCopyBufferToImage)dlsym(loader, "vkCmdCopyBufferToImage");
    fprintf(stderr, LOG_PREFIX "v2 buffer-to-image copies %s\n",
            loaderCopyBufferToImage ? "go through vkCmdCopyBufferToImage" : "pass through (no loader entry point)");
}

static PFN_vkCmdCopyBufferToImage topCopyBufferToImage(void) {
    pthread_once(&loaderCopyOnce, resolveLoaderCopy);
    return loaderCopyBufferToImage;
}

/*
 * Both BCn decoders only hook vkCmdCopyBufferToImage, while DXVK 2.x uploads
 * with the copy_commands2 variant, so compressed blocks reached the RGBA
 * replacement images undecoded. Regions with extension structs pass through.
 */
static void copyBufferToImage2(VkCommandBuffer commandBuffer, const CopyBufferToImageInfo2 *info,
                               PFN_CmdCopyBufferToImage2 next, int serialize) {
    PFN_vkCmdCopyBufferToImage copy = topCopyBufferToImage();
    int plain = copy && !info->pNext && info->regionCount <= 64;
    for (uint32_t i = 0; plain && i < info->regionCount; i++) {
        if (info->pRegions[i].pNext) plain = 0;
    }
    if (!plain) {
        if (next) next(commandBuffer, info);
        return;
    }

    VkBufferImageCopy regions[64];
    for (uint32_t i = 0; i < info->regionCount; i++) {
        const BufferImageCopy2 *region = &info->pRegions[i];
        regions[i].bufferOffset = region->bufferOffset;
        regions[i].bufferRowLength = region->bufferRowLength;
        regions[i].bufferImageHeight = region->bufferImageHeight;
        regions[i].imageSubresource = region->imageSubresource;
        regions[i].imageOffset = region->imageOffset;
        regions[i].imageExtent = region->imageExtent;
    }
    /*
     * On PowerVR, concurrent DXVK uploads crashed with a Scudo double free in
     * IMG_vkAllocateDescriptorSets: the BCn decoder allocates descriptor sets
     * inside this copy while DXVK allocates its own on another thread. The copy
     * and every descriptor set allocation share one lock, so they never overlap
     * in the driver, wherever the BCn layer sits.
     */
    if (serialize) pthread_mutex_lock(&powervrUploadLock);
    copy(commandBuffer, info->srcBuffer, info->dstImage, info->dstImageLayout, info->regionCount, regions);
    if (serialize) pthread_mutex_unlock(&powervrUploadLock);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerAllocateDescriptorSets(
        VkDevice device, const VkDescriptorSetAllocateInfo *allocateInfo, VkDescriptorSet *descriptorSets) {
    DeviceEntry entry = findDevice(device);
    if (!entry.allocateDescriptorSets) return VK_ERROR_INITIALIZATION_FAILED;
    pthread_mutex_lock(&powervrUploadLock);
    VkResult result = entry.allocateDescriptorSets(device, allocateInfo, descriptorSets);
    pthread_mutex_unlock(&powervrUploadLock);
    return result;
}

/*
 * PowerVR only. Winlator's PresentExtension ignores DRI3 wait_fence and immediately locks
 * and reads the swapchain AHardwareBuffer on the CPU. Without waiting for
 * PowerVR to finish rendering and resolving the swapchain image before
 * vkQueuePresentKHR hands it to X11, PresentExtension periodically reads
 * in-flight tiled/FBCDC data (full-screen horizontal rainbow streaks).
 */
static VKAPI_ATTR VkResult VKAPI_CALL layerQueuePresentKHR(
        VkQueue queue, const VkPresentInfoKHR *presentInfo) {
    DeviceEntry entry = findDevice(queue);
    if (!entry.queuePresentKHR) return VK_ERROR_INITIALIZATION_FAILED;
    if (entry.queueWaitIdle) {
        if (!loggedQueuePresentSync) {
            loggedQueuePresentSync = 1;
            fprintf(stderr, LOG_PREFIX "syncing queue with vkQueueWaitIdle before vkQueuePresentKHR\n");
        }
        entry.queueWaitIdle(queue);
    }
    return entry.queuePresentKHR(queue, presentInfo);
}

static VKAPI_ATTR void VKAPI_CALL layerCmdCopyBufferToImage2(VkCommandBuffer commandBuffer, const CopyBufferToImageInfo2 *info) {
    DeviceEntry entry = findDevice(commandBuffer);
    copyBufferToImage2(commandBuffer, info, entry.copyBufferToImage2 ? entry.copyBufferToImage2 : entry.copyBufferToImage2Khr,
                       entry.powervr);
}

static VKAPI_ATTR void VKAPI_CALL layerCmdCopyBufferToImage2Khr(VkCommandBuffer commandBuffer, const CopyBufferToImageInfo2 *info) {
    DeviceEntry entry = findDevice(commandBuffer);
    copyBufferToImage2(commandBuffer, info, entry.copyBufferToImage2Khr ? entry.copyBufferToImage2Khr : entry.copyBufferToImage2,
                       entry.powervr);
}


/*
 * Mali shader fixes. The wrapper rewrites SPIR-V for Mali in
 * vkCreateShaderModule only: it strips ClipDistance/CullDistance, which Mali
 * lacks although the wrapper reports support, and turns OpConstantComposite
 * of spec-constant booleans into OpSpecConstantComposite. Its second pass
 * reads its byte count as a word count and writes past the copied code,
 * corrupting the heap (Scudo "invalid chunk state" on world entry), so
 * WRAPPER_NO_PATCH_OPCONSTCOMP=1 disables it and this layer applies a bounded
 * version. DXVK 2.3 also chains raw SPIR-V into pipeline stages (always with
 * graphics pipeline libraries, and next to its module otherwise), which
 * skipped both passes; such stages get a module created through the top of
 * the chain instead.
 */
#define SPIRV_OP_TYPE_BOOL 20
#define SPIRV_OP_TYPE_VECTOR 23
#define SPIRV_OP_CONSTANT_COMPOSITE 44
#define SPIRV_OP_SPEC_CONSTANT_TRUE 48
#define SPIRV_OP_SPEC_CONSTANT_FALSE 49
#define SPIRV_OP_SPEC_CONSTANT 50
#define SPIRV_OP_SPEC_CONSTANT_COMPOSITE 51
#define SPIRV_ID_BOOL 1
#define SPIRV_ID_SPEC_CONSTANT 2

static void patchSpecConstantComposites(uint32_t *code, size_t wordCount) {
    if (wordCount < 5) return;
    uint32_t bound = code[3];
    if (!bound || bound > (1u << 22)) return;
    uint8_t *flags = calloc(bound, 1);
    uint8_t *vectorSize = calloc(bound, 1);
    if (!flags || !vectorSize) {
        free(flags);
        free(vectorSize);
        return;
    }

    for (size_t offset = 5; offset < wordCount;) {
        uint32_t length = code[offset] >> 16;
        uint32_t opcode = code[offset] & 0xffffu;
        if (!length || offset + length > wordCount) break;

        if (opcode == SPIRV_OP_TYPE_BOOL && length >= 2 && code[offset + 1] < bound) {
            flags[code[offset + 1]] |= SPIRV_ID_BOOL;
        }
        else if (opcode == SPIRV_OP_TYPE_VECTOR && length >= 4 && code[offset + 1] < bound
                 && code[offset + 2] < bound && (flags[code[offset + 2]] & SPIRV_ID_BOOL)) {
            vectorSize[code[offset + 1]] = (uint8_t)code[offset + 3];
        }
        else if ((opcode == SPIRV_OP_SPEC_CONSTANT_TRUE || opcode == SPIRV_OP_SPEC_CONSTANT_FALSE
                  || opcode == SPIRV_OP_SPEC_CONSTANT) && length >= 3 && code[offset + 2] < bound) {
            flags[code[offset + 2]] |= SPIRV_ID_SPEC_CONSTANT;
        }
        else if (opcode == SPIRV_OP_CONSTANT_COMPOSITE && length >= 3 && code[offset + 1] < bound) {
            uint32_t components = vectorSize[code[offset + 1]];
            int allSpec = components && 3 + components <= length;
            for (uint32_t i = 0; allSpec && i < components; i++) {
                uint32_t id = code[offset + 3 + i];
                allSpec = id < bound && (flags[id] & SPIRV_ID_SPEC_CONSTANT);
            }
            if (allSpec) code[offset] = (code[offset] & ~0xffffu) | SPIRV_OP_SPEC_CONSTANT_COMPOSITE;
        }
        offset += length;
    }
    free(flags);
    free(vectorSize);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerCreateShaderModule(
        VkDevice device, const VkShaderModuleCreateInfo *info,
        const VkAllocationCallbacks *allocator, VkShaderModule *module) {
    DeviceEntry entry = findDevice(device);
    if (!entry.createShaderModule) return VK_ERROR_INITIALIZATION_FAILED;
    uint32_t *code = info->codeSize >= 20 ? malloc(info->codeSize) : NULL;
    if (!code) return entry.createShaderModule(device, info, allocator, module);

    memcpy(code, info->pCode, info->codeSize);
    patchSpecConstantComposites(code, info->codeSize / sizeof(uint32_t));
    VkShaderModuleCreateInfo patched = *info;
    patched.pCode = code;
    VkResult result = entry.createShaderModule(device, &patched, allocator, module);
    free(code);
    return result;
}

static PFN_vkCreateShaderModule loaderCreateShaderModule;
static PFN_vkDestroyShaderModule loaderDestroyShaderModule;
static pthread_once_t loaderModuleOnce = PTHREAD_ONCE_INIT;

static void resolveLoaderModules(void) {
    void *loader = dlopen("libvulkan.so.1", RTLD_NOW | RTLD_NOLOAD);
    if (!loader) loader = dlopen("libvulkan.so", RTLD_NOW | RTLD_NOLOAD);
    if (loader) {
        loaderCreateShaderModule = (PFN_vkCreateShaderModule)dlsym(loader, "vkCreateShaderModule");
        loaderDestroyShaderModule = (PFN_vkDestroyShaderModule)dlsym(loader, "vkDestroyShaderModule");
    }
    fprintf(stderr, LOG_PREFIX "inline pipeline SPIR-V %s\n", loaderCreateShaderModule && loaderDestroyShaderModule
            ? "goes through vkCreateShaderModule" : "passes through (no loader entry point)");
}

typedef struct {
    VkShaderModule *items;
    uint32_t count;
} ShaderModules;

static int hasInlineCode(const VkPipelineShaderStageCreateInfo *stage) {
    const VkBaseInStructure *next = stage->pNext;
    return next && next->sType == VK_STRUCTURE_TYPE_SHADER_MODULE_CREATE_INFO;
}

/* Replaces inline SPIR-V (chained first, as DXVK does) with a module. */
static VkResult replaceInlineCode(VkDevice device, VkPipelineShaderStageCreateInfo *stage, ShaderModules *modules) {
    const VkShaderModuleCreateInfo *inlineInfo = stage->pNext;
    if (stage->module == VK_NULL_HANDLE) {
        VkShaderModuleCreateInfo info = *inlineInfo;
        info.pNext = NULL;
        VkShaderModule module = VK_NULL_HANDLE;
        VkResult result = loaderCreateShaderModule(device, &info, NULL, &module);
        if (result != VK_SUCCESS) return result;
        modules->items[modules->count++] = module;
        stage->module = module;
    }
    stage->pNext = inlineInfo->pNext;
    return VK_SUCCESS;
}

static void destroyModules(VkDevice device, ShaderModules *modules) {
    for (uint32_t i = 0; i < modules->count; i++) loaderDestroyShaderModule(device, modules->items[i], NULL);
    free(modules->items);
}

static VKAPI_ATTR VkResult VKAPI_CALL layerCreateGraphicsPipelines(
        VkDevice device, VkPipelineCache cache, uint32_t count, const VkGraphicsPipelineCreateInfo *infos,
        const VkAllocationCallbacks *allocator, VkPipeline *pipelines) {
    DeviceEntry entry = findDevice(device);
    if (!entry.createGraphicsPipelines) return VK_ERROR_INITIALIZATION_FAILED;
    pthread_once(&loaderModuleOnce, resolveLoaderModules);

    uint32_t stageCount = 0;
    int inlineCode = 0;
    for (uint32_t i = 0; i < count; i++) {
        stageCount += infos[i].stageCount;
        for (uint32_t s = 0; s < infos[i].stageCount; s++) inlineCode |= hasInlineCode(&infos[i].pStages[s]);
    }
    if (!inlineCode || !loaderCreateShaderModule || !loaderDestroyShaderModule) {
        return entry.createGraphicsPipelines(device, cache, count, infos, allocator, pipelines);
    }

    VkGraphicsPipelineCreateInfo *copies = malloc(count * sizeof(*copies));
    VkPipelineShaderStageCreateInfo *stages = malloc(stageCount * sizeof(*stages));
    ShaderModules modules = { malloc(stageCount * sizeof(VkShaderModule)), 0 };
    VkResult result = copies && stages && modules.items ? VK_SUCCESS : VK_ERROR_OUT_OF_HOST_MEMORY;
    for (uint32_t i = 0, base = 0; result == VK_SUCCESS && i < count; base += infos[i].stageCount, i++) {
        copies[i] = infos[i];
        copies[i].pStages = stages + base;
        for (uint32_t s = 0; result == VK_SUCCESS && s < infos[i].stageCount; s++) {
            stages[base + s] = infos[i].pStages[s];
            if (hasInlineCode(&stages[base + s])) result = replaceInlineCode(device, &stages[base + s], &modules);
        }
    }
    if (result == VK_SUCCESS) result = entry.createGraphicsPipelines(device, cache, count, copies, allocator, pipelines);
    destroyModules(device, &modules);
    free(stages);
    free(copies);
    return result;
}

static VKAPI_ATTR VkResult VKAPI_CALL layerCreateComputePipelines(
        VkDevice device, VkPipelineCache cache, uint32_t count, const VkComputePipelineCreateInfo *infos,
        const VkAllocationCallbacks *allocator, VkPipeline *pipelines) {
    DeviceEntry entry = findDevice(device);
    if (!entry.createComputePipelines) return VK_ERROR_INITIALIZATION_FAILED;
    pthread_once(&loaderModuleOnce, resolveLoaderModules);

    int inlineCode = 0;
    for (uint32_t i = 0; i < count; i++) inlineCode |= hasInlineCode(&infos[i].stage);
    if (!inlineCode || !loaderCreateShaderModule || !loaderDestroyShaderModule) {
        return entry.createComputePipelines(device, cache, count, infos, allocator, pipelines);
    }

    VkComputePipelineCreateInfo *copies = malloc(count * sizeof(*copies));
    ShaderModules modules = { malloc(count * sizeof(VkShaderModule)), 0 };
    VkResult result = copies && modules.items ? VK_SUCCESS : VK_ERROR_OUT_OF_HOST_MEMORY;
    for (uint32_t i = 0; result == VK_SUCCESS && i < count; i++) {
        copies[i] = infos[i];
        if (hasInlineCode(&copies[i].stage)) result = replaceInlineCode(device, &copies[i].stage, &modules);
    }
    if (result == VK_SUCCESS) result = entry.createComputePipelines(device, cache, count, copies, allocator, pipelines);
    destroyModules(device, &modules);
    free(copies);
    return result;
}

LAYER_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL WeHavePhonesVulkanCompat_GetDeviceProcAddr(VkDevice device, const char *name);

LAYER_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL WeHavePhonesVulkanCompat_GetInstanceProcAddr(VkInstance instance, const char *name) {
    if (!strcmp(name, "vkGetInstanceProcAddr")) return (PFN_vkVoidFunction)WeHavePhonesVulkanCompat_GetInstanceProcAddr;
    if (!strcmp(name, "vkGetDeviceProcAddr")) return (PFN_vkVoidFunction)WeHavePhonesVulkanCompat_GetDeviceProcAddr;
    if (!strcmp(name, "vkCreateInstance")) return (PFN_vkVoidFunction)layerCreateInstance;
    if (!strcmp(name, "vkDestroyInstance")) return (PFN_vkVoidFunction)layerDestroyInstance;
    if (!strcmp(name, "vkCreateDevice")) return (PFN_vkVoidFunction)layerCreateDevice;
    if (!strcmp(name, "vkDestroyDevice")) return (PFN_vkVoidFunction)layerDestroyDevice;
    if (!strcmp(name, "vkGetPhysicalDeviceFormatProperties2")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceFormatProperties2;
    if (!strcmp(name, "vkGetPhysicalDeviceFormatProperties2KHR")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceFormatProperties2Khr;
    if (!strcmp(name, "vkGetPhysicalDeviceImageFormatProperties")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceImageFormatProperties;
    if (!strcmp(name, "vkGetPhysicalDeviceImageFormatProperties2")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceImageFormatProperties2;
    if (!strcmp(name, "vkGetPhysicalDeviceImageFormatProperties2KHR")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceImageFormatProperties2Khr;
    if (!strcmp(name, "vkGetPhysicalDeviceFeatures")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceFeatures;
    if (!strcmp(name, "vkGetPhysicalDeviceFeatures2")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceFeatures2;
    if (!strcmp(name, "vkGetPhysicalDeviceFeatures2KHR")) return (PFN_vkVoidFunction)layerGetPhysicalDeviceFeatures2Khr;

    InstanceEntry entry = findInstance(instance);
    return entry.nextGipa ? entry.nextGipa(instance, name) : NULL;
}

LAYER_EXPORT VKAPI_ATTR PFN_vkVoidFunction VKAPI_CALL WeHavePhonesVulkanCompat_GetDeviceProcAddr(VkDevice device, const char *name) {
    if (!strcmp(name, "vkGetDeviceProcAddr")) return (PFN_vkVoidFunction)WeHavePhonesVulkanCompat_GetDeviceProcAddr;
    if (!strcmp(name, "vkDestroyDevice")) return (PFN_vkVoidFunction)layerDestroyDevice;

    DeviceEntry entry = findDevice(device);
    if (!strcmp(name, "vkCmdCopyBufferToImage2") && entry.copyBufferToImage2) return (PFN_vkVoidFunction)layerCmdCopyBufferToImage2;
    if (!strcmp(name, "vkCmdCopyBufferToImage2KHR") && entry.copyBufferToImage2Khr) return (PFN_vkVoidFunction)layerCmdCopyBufferToImage2Khr;
    if (!strcmp(name, "vkCreateShaderModule") && entry.createShaderModule) return (PFN_vkVoidFunction)layerCreateShaderModule;
    if (!strcmp(name, "vkCreateGraphicsPipelines") && entry.createGraphicsPipelines) return (PFN_vkVoidFunction)layerCreateGraphicsPipelines;
    if (!strcmp(name, "vkCreateComputePipelines") && entry.createComputePipelines) return (PFN_vkVoidFunction)layerCreateComputePipelines;
    if (!strcmp(name, "vkResetCommandPool") && entry.resetCommandPool) return (PFN_vkVoidFunction)layerResetCommandPool;
    if (entry.powervr && !strcmp(name, "vkAllocateDescriptorSets") && entry.allocateDescriptorSets) return (PFN_vkVoidFunction)layerAllocateDescriptorSets;
    if (entry.powervr && !strcmp(name, "vkQueuePresentKHR") && entry.queuePresentKHR) return (PFN_vkVoidFunction)layerQueuePresentKHR;
    if (entry.bgra8StorageCompat && !strcmp(name, "vkCreateImage") && entry.createImage) return (PFN_vkVoidFunction)layerCreateImage;
    if (entry.splitMultiDraw && !strcmp(name, "vkCmdDrawIndirect") && entry.drawIndirect) return (PFN_vkVoidFunction)layerCmdDrawIndirect;
    if (entry.splitMultiDraw && !strcmp(name, "vkCmdDrawIndexedIndirect") && entry.drawIndexedIndirect) return (PFN_vkVoidFunction)layerCmdDrawIndexedIndirect;
    return entry.nextGdpa ? entry.nextGdpa(device, name) : NULL;
}
