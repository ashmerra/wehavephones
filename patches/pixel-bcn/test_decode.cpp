#include "pixel_bcn.h"
#include <array>
#include <cassert>
#include <cstdio>
#include <vector>

int main() {
  // Two padded rows of BC1 blocks, in each of two slices. The tiny second
  // block on each axis exercises the same packing used for mip levels.
  alignas(8) std::array<uint8_t, 128> src = {};
  for (int z = 0; z < 2; z++) {
    for (int y = 0; y < 2; y++) {
      for (int x = 0; x < 2; x++) {
        uint16_t color = z ? 0x07e0 : x == y ? 0xf800 : 0x001f;
        std::memcpy(src.data() + z * 64 + y * 24 + x * 8, &color, 2);
      }
    }
  }
  std::array<uint8_t, 2 * 7 * 5 * 4 + 2> dst;
  dst.fill(0x5a);
  pixel_bcn::decode(VK_FORMAT_BC1_RGBA_UNORM_BLOCK, src.data(), 24, 64, dst.data() + 1, 7, 5, 2);
  assert(dst.front() == 0x5a && dst.back() == 0x5a);
  for (int z = 0; z < 2; z++)
    for (int y = 0; y < 5; y++)
      for (int x = 0; x < 7; x++) {
        const uint8_t* pixel = dst.data() + 1 + ((z * 5 + y) * 7 + x) * 4;
        const unsigned channel = z ? 1 : (x / 4 == y / 4 ? 0 : 2);
        for (unsigned c = 0; c < 4; c++) assert(pixel[c] == (c == channel || c == 3 ? 255 : 0));
      }
  // Every supported format must respect a one-texel destination.
  for (int f = VK_FORMAT_BC1_RGB_UNORM_BLOCK; f <= VK_FORMAT_BC7_SRGB_BLOCK; ++f) {
    auto fmt = static_cast<VkFormat>(f);
    std::vector<uint8_t> tiny(2 + pixel_bcn::texelSize(fmt), 0xad);
    pixel_bcn::decode(fmt, src.data(), 16, 16, tiny.data() + 1, 1, 1, 1);
    assert(tiny.front() == 0xad && tiny.back() == 0xad);
  }
  puts("BC1 padded rows and array slices, clipped edges, BC1-7 one-texel mips passed.");
}
