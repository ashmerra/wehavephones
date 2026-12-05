// Direct2D drawing into a per-pixel-alpha layered window.
//
// The overlay covers the game with an almost invisible layer (alpha 1 of 255), so every finger
// lands on it, like the Android view that owns all touches over the game. Windows hit-tests
// layered windows by their pixels, so a few fully transparent pixels at the mouse cursor let the
// mouse input the overlay synthesizes, and a real mouse, fall through to the game underneath.
#pragma once
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <d2d1.h>
#include <dwrite.h>
#include <wrl/client.h>

#include <map>
#include <string>
#include <vector>

#include "Icons.h"

namespace touch {

using Microsoft::WRL::ComPtr;

struct RectF {
    float left = 0, top = 0, right = 0, bottom = 0;
    RectF() = default;
    RectF(float l, float t, float r, float b) : left(l), top(t), right(r), bottom(b) {}
    float width() const { return right - left; }
    float height() const { return bottom - top; }
    float centerX() const { return (left + right) / 2; }
    float centerY() const { return (top + bottom) / 2; }
    bool isEmpty() const { return left >= right || top >= bottom; }
    bool contains(float x, float y) const { return left < right && top < bottom && x >= left && x < right && y >= top && y < bottom; }
    void setEmpty() { left = top = right = bottom = 0; }
    void offset(float dx, float dy) { left += dx; right += dx; top += dy; bottom += dy; }
    void inset(float dx, float dy) { left += dx; right -= dx; top += dy; bottom -= dy; }
    void unite(const RectF& o);
    bool intersect(const RectF& o);
    static bool intersects(const RectF& a, const RectF& b) {
        return a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom;
    }
};

enum class Weight { Medium, Bold, Black };
enum class Align { Left, Center, Right };

/** Font metrics in pixels, signed like Android's Paint: ascent is negative. */
struct FontMetrics { float ascent, descent; };

class Canvas {
public:
    bool init();
    /** Resizes the backing bitmap. Returns false on failure. */
    bool resize(int width, int height);
    int width() const { return width_; }
    int height() const { return height_; }

    /** Starts drawing the whole canvas, or only {@code area}, which then is all that changes. */
    bool begin(const RECT* area = nullptr);
    void end();

    // Shapes. Colors are Android ARGB ints.
    void clear(uint32_t argb);
    void fillRect(const RectF& r, uint32_t argb);
    void fillRoundRect(const RectF& r, float radius, uint32_t argb);
    void fillRoundRectGradient(const RectF& r, float radius, uint32_t top, uint32_t bottom, float alpha = 1);
    void strokeRoundRect(const RectF& r, float radius, uint32_t argb, float width);
    void fillCircle(float cx, float cy, float r, uint32_t argb);
    void fillCircleGradient(float cx, float cy, float r, uint32_t top, uint32_t bottom);
    void strokeCircle(float cx, float cy, float r, uint32_t argb, float width);
    void strokeOval(const RectF& r, uint32_t argb, float width);
    /** Clockwise arc from {@code startDegrees} (0 is 3 o'clock, -90 is 12 o'clock), as Android's drawArc. */
    void strokeArc(float cx, float cy, float r, float startDegrees, float sweepDegrees, uint32_t argb, float width);
    void line(float x1, float y1, float x2, float y2, uint32_t argb, float width, float dash = 0, float gap = 0);
    void dashedRoundRect(const RectF& r, float radius, uint32_t argb, float width, float dash, float gap);
    void fillTriangle(float x1, float y1, float x2, float y2, float x3, float y3, uint32_t argb);

    /** Draws an icon centered at (cx, cy). A zero tint keeps the icon's own colors. */
    void icon(Icon icon, float cx, float cy, float size, uint32_t tint, float alpha = 1);

    FontMetrics metrics(float size, Weight weight);
    float measure(const std::wstring& text, float size, Weight weight);
    /** Single-line text with its baseline at y, aligned on x. */
    void text(const std::wstring& text, float x, float baseline, float size, Weight weight, uint32_t argb, Align align);
    /** Wrapped text inside a box, centered vertically when {@code centerV}. Returns the laid-out height. */
    float textBox(const std::wstring& text, const RectF& box, float size, Weight weight, uint32_t argb, Align align,
                  bool centerV, int maxLines = 0);

    /** Everything drawn until popOpacity() is faded, like Android's saveLayerAlpha. */
    void pushOpacity(const RectF& bounds, float opacity);
    void popOpacity();

    // Layered window output and the click-through hole.
    HDC dc() const { return memDc; }
    uint32_t* pixels() const { return bits; }

private:
    ID2D1SolidColorBrush* brush(uint32_t argb, float alpha = 1);
    ComPtr<ID2D1LinearGradientBrush> gradient(float top, float bottom, uint32_t topColor, uint32_t bottomColor, float alpha);
    ComPtr<ID2D1PathGeometry> geometry(const char* data, bool evenOdd);
    IDWriteTextFormat* format(float size, Weight weight);
    ComPtr<ID2D1Geometry> roundRect(const RectF& r, float radius);

    ComPtr<ID2D1Factory> factory;
    ComPtr<IDWriteFactory> write;
    ComPtr<ID2D1DCRenderTarget> target;
    ComPtr<ID2D1SolidColorBrush> solid;
    std::map<const char*, ComPtr<ID2D1PathGeometry>> geometries;
    std::map<std::pair<int, int>, ComPtr<IDWriteTextFormat>> formats;
    std::vector<ComPtr<ID2D1Layer>> layers;
    HDC memDc = nullptr;
    HBITMAP bitmap = nullptr;
    HGDIOBJ previous = nullptr;
    uint32_t* bits = nullptr;
    int width_ = 0, height_ = 0;
};

/**
 * The overlay's layered window contents and its click-through hole. The hole follows the mouse
 * cursor: synthesized clicks move the cursor first, then reach the game below.
 */
class LayeredSurface {
public:
    static constexpr int HOLE = 2;  // pixels on each side of the cursor
    /** Uploads the whole canvas after a render, keeping the hole open. */
    void present(HWND hwnd, Canvas& canvas, POINT screenOrigin);
    /** Uploads one area after it was drawn again, keeping the hole open. */
    void presentArea(HWND hwnd, Canvas& canvas, const RECT& area);
    /** Moves the hole to view pixel (x, y), updating only the pixels that change. */
    void moveHole(HWND hwnd, Canvas& canvas, int x, int y);
    void resetHole() { holeX = holeY = -10000; saved.clear(); }
    int x() const { return holeX; }
    int y() const { return holeY; }

private:
    void punch(Canvas& canvas, RECT& dirty);
    void restore(Canvas& canvas, RECT& dirty);
    void upload(HWND hwnd, Canvas& canvas, const RECT* dirty);
    int holeX = -10000, holeY = -10000;
    POINT origin{0, 0};
    std::vector<std::pair<int, uint32_t>> saved;
};

}  // namespace touch
