cmake_minimum_required(VERSION 3.22.1)

Project(ParsWow)

set(CMAKE_C_FLAGS "${CMAKE_C_FLAGS} -O2 -Wno-unused-function -Wimplicit-function-declaration")
# Keep the original flags until the opt-in experiment has device measurements.
option(PARSWOW_OPTIMIZE_DEBUG_C "Optimize native C hot paths in Dev builds" OFF)
if(PARSWOW_OPTIMIZE_DEBUG_C)
    # NDK Debug flags append -O0 after CMAKE_C_FLAGS. Apply the intended -O2
    # after those flags while preserving debug symbols and assertions.
    add_compile_options("$<$<AND:$<CONFIG:Debug>,$<COMPILE_LANGUAGE:C>>:-O2>")
endif()
# Align LOAD segments for 16 KB page-size devices. NDK 22 defaults to 4 KB, and
# Android warns about unaligned libraries in debuggable builds.
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384")
set(CMAKE_EXE_LINKER_FLAGS "${CMAKE_EXE_LINKER_FLAGS} -Wl,-z,max-page-size=16384")
# Keep build paths out of the libraries. __FILE__ strings (PRoot's talloc
# locations) and debug info name the source, build and NDK directories
# relatively, so the output does not depend on where the checkout lives.
add_compile_options("-ffile-prefix-map=${CMAKE_SOURCE_DIR}=."
                    "-ffile-prefix-map=${CMAKE_BINARY_DIR}=.")
if(ANDROID_NDK)
    add_compile_options("-ffile-prefix-map=${ANDROID_NDK}=ndk")
endif()

add_subdirectory(patchelf)
add_subdirectory(adrenotools)
add_subdirectory(proot)
add_subdirectory(virglrenderer)
add_subdirectory(OpenXR-SDK)

add_library(parswow SHARED
            xr/engine.c
            xr/framebuffer.c
            xr/input.c
            xr/main.c
            xr/math.c
            xr/renderer.c
            parswow/drawable.c
            parswow/gpu_image.c
            parswow/sysvshared_memory.c
            parswow/xconnector_epoll.c
            parswow/xsocket_output.c
            parswow/alsa_client.c
            parswow/vulkan.c
            parswow/gpu_probe.c)

target_link_libraries(parswow
                      log
                      android
                      jnigraphics
                      openxr_loader
                      aaudio
                      EGL
                      GLESv2
                      GLESv3
                      adrenotools)

# Implicit Vulkan layer loaded by Wine from the app's native library directory
# on GPUs without native BCn (Pixel 8a, Mali-G715); see VulkanCompatLayer.java.
add_library(parswow_vulkan_compat SHARED parswow_vulkan_compat/parswow_vulkan_compat.c)
target_compile_options(parswow_vulkan_compat PRIVATE -fvisibility=hidden)
target_link_libraries(parswow_vulkan_compat dl)

# LD_PRELOAD for Wine processes on Android 17+ (Pixel 8a); see
# GuestProgramLauncherComponent.
add_library(parswow_fdsan SHARED parswow_fdsan/parswow_fdsan.c)
target_link_libraries(parswow_fdsan dl)

# System Vulkan loader proxy and adrenotools_open_libvulkan LD_PRELOAD hook for
# non-adrenotools wrapper sessions (works around PowerVR C-Series
# vkEnumeratePhysicalDevices returning unreduced count with NULL trailing slots).
add_library(parswow_sysvk_hook SHARED parswow_sysvk_proxy/parswow_sysvk_hook.c)
target_compile_options(parswow_sysvk_hook PRIVATE -fvisibility=hidden)
target_link_libraries(parswow_sysvk_hook dl)

add_library(parswow_sysvk_proxy SHARED parswow_sysvk_proxy/parswow_sysvk_proxy.c)
target_compile_options(parswow_sysvk_proxy PRIVATE -fvisibility=hidden)
target_link_libraries(parswow_sysvk_proxy dl)
