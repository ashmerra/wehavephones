#pragma once

#include <algorithm>
#include <cstdint>
#include <cstring>
#include <vulkan/vulkan.h>

// iOrange/bcdec 80859ed3b7afb1c527a2a99d70c61457bea72d0c, license in bcdec.h.
#define BCDEC_STATIC
#define BCDEC_BC4BC5_PRECISE
#define BCDEC_IMPLEMENTATION
#include "bcdec.h"

namespace pixel_bcn {
  // Match get_format_for_bcn in the pinned single-device wrapper.
  inline unsigned texelSize(VkFormat format) {
    if (format < VK_FORMAT_BC1_RGB_UNORM_BLOCK || format > VK_FORMAT_BC7_SRGB_BLOCK) return 0;
    if (format <= VK_FORMAT_BC3_SRGB_BLOCK) return 4;
    if (format <= VK_FORMAT_BC4_SNORM_BLOCK) return 1;
    if (format <= VK_FORMAT_BC5_SNORM_BLOCK) return 2;
    if (format <= VK_FORMAT_BC6H_SFLOAT_BLOCK) return 6;
    return 4;
  }

  inline unsigned blockSize(VkFormat format) {
    return format <= VK_FORMAT_BC1_RGBA_SRGB_BLOCK || texelSize(format) == 1 ? 8 : 16;
  }

  inline void decodeBlock(VkFormat format, const void* src, uint8_t* out) {
    if (format <= VK_FORMAT_BC1_RGBA_SRGB_BLOCK) {
      bcdec_bc1(src, out, 16);
      if (format <= VK_FORMAT_BC1_RGB_SRGB_BLOCK)
        for (unsigned i = 0; i < 16; i++) out[4 * i + 3] = 255;
    } else if (format <= VK_FORMAT_BC2_SRGB_BLOCK) {
      bcdec_bc2(src, out, 16);
    } else if (format <= VK_FORMAT_BC3_SRGB_BLOCK) {
      bcdec_bc3(src, out, 16);
    } else if (format <= VK_FORMAT_BC4_SNORM_BLOCK) {
      bcdec_bc4(src, out, 4, format == VK_FORMAT_BC4_SNORM_BLOCK);
    } else if (format <= VK_FORMAT_BC5_SNORM_BLOCK) {
      bcdec_bc5(src, out, 8, format == VK_FORMAT_BC5_SNORM_BLOCK);
    } else if (format <= VK_FORMAT_BC6H_SFLOAT_BLOCK) {
      bcdec_bc6h_half(src, out, 12, format == VK_FORMAT_BC6H_SFLOAT_BLOCK);
    } else {
      bcdec_bc7(src, out, 16);
    }
  }

  inline void decode(VkFormat format, const uint8_t* src, size_t srcRow, size_t srcSlice,
                     uint8_t* dst, unsigned width, unsigned height, size_t slices) {
    const size_t texel = texelSize(format);
    const size_t block = blockSize(format);
    const size_t dstRow = size_t(width) * texel;
    alignas(8) uint8_t tile[4 * 4 * 6];
    for (size_t z = 0; z < slices; z++) {
      for (unsigned y = 0; y < height; y += 4) {
        for (unsigned x = 0; x < width; x += 4) {
          const auto* source = src + z * srcSlice + (y / 4) * srcRow + (x / 4) * block;
          decodeBlock(format, source, tile);
          const auto bytes = std::min(4u, width - x) * texel;
          for (unsigned i = 0; i < std::min(4u, height - y); i++)
            std::memcpy(dst + ((z * height + y + i) * dstRow) + x * texel, tile + i * 4 * texel, bytes);
        }
      }
    }
  }
}
