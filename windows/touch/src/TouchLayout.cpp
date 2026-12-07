#include "TouchLayout.h"

#include <algorithm>
#include <cmath>
#include <vector>

namespace touch {

using std::max;
using std::min;

Bounds Bounds::centeredInside(float x, float y, const Bounds& area) const {
    float l = max(area.left, min(area.right - width(), x - width() / 2));
    float t = max(area.top, min(area.bottom - height(), y - height() / 2));
    return Bounds(l, t, l + width(), t + height());
}

float TouchLayout::toolbarZone(float aspect) {
    return max(.42f, min(.75f, aspect - MINIMAP_RESERVE - .80f));
}

Bounds TouchLayout::viewport(float width, float height, float guestWidth, float guestHeight, bool fullscreen) {
    if (fullscreen) return Bounds(0, 0, width, height);
    float scale = min(width / guestWidth, height / guestHeight);
    float l = (width - guestWidth * scale) / 2, t = (height - guestHeight * scale) / 2;
    return Bounds(l, t, width - l, height - t);
}

Bounds TouchLayout::handle(float width, float height, float density, float x, float y, float insetLeft, float insetTop,
                           float insetRight, float insetBottom) {
    float w = max(1.f, width - insetLeft - insetRight), h = max(1.f, height - insetTop - insetBottom);
    float s = min(48 * density, min(h * .10f, w * .12f));
    float handleWidth = s * 2.4f, handleHeight = s * .9f;
    float l = max(insetLeft, min(width - insetRight - handleWidth, x));
    float t = max(insetTop, min(height - insetBottom - handleHeight, y));
    return Bounds(l, t, l + handleWidth, t + handleHeight);
}

TouchLayout::TouchLayout(float width, float height, float density, float insetLeft, float insetTop, float insetRight,
                         float insetBottom, const Bounds& viewport, bool windows, float controls)
    : controls(controls) {
    float w = max(1.f, width - insetLeft - insetRight);
    float h = max(1.f, height - insetTop - insetBottom);
    float fullThumb = min(48 * density, min(h * .115f, w * .095f));
    float thumb = fullThumb * controls;
    // Larger controls shrink back to the room there is before any key moves into the menu.
    float minKey = min(40 * density * min(1.f, controls), thumb);
    float margin = min(22 * density, w * .025f);
    float top = insetTop + min(12 * density, h * .018f);
    float right = insetLeft + w - margin;
    float vpH = max(1.f, viewport.height()), aspect = viewport.width() / vpH;
    // Target, Use and Jump keep the bottom edge they have at full size, under the thumb.
    float thumbTop = insetTop + h * .48f + (fullThumb - thumb) * (3 + 2 * GAP);
    column = isCompact(aspect);
    std::vector<int> keys = windows ? std::vector<int>{ESCAPE, KEYBOARD, INSPECT, MORE} : std::vector<int>{ESCAPE, MAP, BAGS, MORE};
    std::vector<int> few = {ESCAPE, MORE};
    float s;
    bool less = false;
    Bounds band;
    if (!column) {
        // Upper right: navigation beside the minimap, clear of the unit frames on the left.
        float zoneRight = min(right, viewport.right - (MINIMAP_RESERVE + ZONE_GAP) * vpH);
        float zoneLeft = max(insetLeft + margin, zoneRight - toolbarZone(aspect) * vpH);
        float available = max(0.f, zoneRight - zoneLeft);
        // A top inset can push keys down. They still end inside the band the addon keeps free.
        float room = viewport.top + TOOLBAR_BAND * controls * vpH - top;
        float largest = room > 0 ? min(thumb, room) : thumb;
        s = min(largest, available / rowUnits((int)keys.size()));
        if (s < min(minKey, largest)) {
            less = true;
            keys = few;
            s = min(largest, available / rowUnits((int)keys.size()));
        }
        float x = zoneRight - s * rowUnits((int)keys.size());
        for (int key : keys) {
            buttons[key] = Bounds(x, top, x + s, top + s);
            x += s * (1 + GAP);
        }
        buttons[PLAY] = Bounds(x, top, x + s * SEGMENT, top + s);
        buttons[MENUS] = Bounds(x + s * SEGMENT, top, x + 2 * s * SEGMENT, top + s);
        band = Bounds(zoneRight - s * rowUnits((int)keys.size()), top, zoneRight, top + s);
    } else {
        // Right rail: outside the addon's centered layout and above Target, Use and Jump.
        float layoutWidth = min(viewport.width() * .8f, vpH * 16 / 9);
        float railLeft = max(insetLeft, viewport.left + (viewport.width() + layoutWidth) / 2);
        float rail = max(0.f, right - railLeft);
        float available = max(0.f, thumbTop - thumb * GAP - top);
        bool twoColumns = rail / (2 + GAP) >= minKey;
        if (twoColumns) {
            s = min(thumb, min(rail / (2 + GAP), available / (2 + SEGMENT + 2 * GAP)));
            float x = right - s * (2 + GAP), y = top;
            for (size_t i = 0; i < keys.size(); i++) {
                float kx = x + (i % 2) * s * (1 + GAP), ky = y + (i / 2) * s * (1 + GAP);
                buttons[keys[i]] = Bounds(kx, ky, kx + s, ky + s);
            }
            float sy = y + 2 * s * (1 + GAP), half = s * (2 + GAP) / 2;
            buttons[PLAY] = Bounds(x, sy, x + half, sy + s * SEGMENT);
            buttons[MENUS] = Bounds(x + half, sy, x + 2 * half, sy + s * SEGMENT);
            band = Bounds(x, top, right, sy + s * SEGMENT);
        } else {
            s = min(thumb, min(rail, available / rowUnits((int)keys.size())));
            if (s < minKey) {
                less = true;
                keys = few;
                s = min(thumb, min(rail, available / rowUnits((int)keys.size())));
            }
            float x = right - s, y = top;
            for (int key : keys) {
                buttons[key] = Bounds(x, y, x + s, y + s);
                y += s * (1 + GAP);
            }
            buttons[PLAY] = Bounds(x, y, right, y + s * SEGMENT);
            buttons[MENUS] = Bounds(x, y + s * SEGMENT, right, y + 2 * s * SEGMENT);
            band = Bounds(x, top, right, y + 2 * s * SEGMENT);
        }
    }
    side = s;
    overflow = less;
    toolbar = band;
    if (!windows) for (int i = TARGET; i <= JUMP; i++) {
        float y = thumbTop + (i - TARGET) * (thumb + thumb * GAP);
        buttons[i] = Bounds(right - thumb, y, right, y + thumb);
    }
    radius = min(66 * density, min(h * (w / h < 1.6f ? .12f : .13f), w * .13f)) * controls;
    stickX = insetLeft + max(radius * 1.2f + margin, w * .12f);
    stickY = insetTop + h * (w / h < 1.6f ? .68f : .70f);
    textSize = min(11 * density, s * .22f);
}

float TouchLayout::wheelSize(float width, float height, float density) {
    if (width <= 0 || height <= 0) return 1;
    float thumb = min(48 * density, min(height * .115f, width * .095f));
    return min(1.f, thumb / (WHEEL_SLOT * height * wheelScale(width / height)));
}

Wheel::Wheel(const Bounds& viewport, float gameAspect, float controls, float xFraction, float yFraction, float size) {
    unitX = viewport.width() / gameAspect * controls * TouchLayout::wheelScale(gameAspect) * size;
    unitY = viewport.height() * controls * TouchLayout::wheelScale(gameAspect) * size;
    if (validPosition(xFraction, yFraction)) {
        x = max(viewport.left + TouchLayout::WHEEL_REACH * unitX,
                min(viewport.right - TouchLayout::WHEEL_HUB_X * unitX, viewport.left + xFraction * viewport.width()));
        y = max(viewport.top + TouchLayout::WHEEL_REACH * unitY,
                min(viewport.bottom - TouchLayout::WHEEL_HUB_Y * unitY, viewport.top + yFraction * viewport.height()));
    } else {
        float layoutWidth = min(viewport.width() * .8f, viewport.width() / gameAspect * 16 / 9);
        float r = viewport.left + min((viewport.width() + layoutWidth) / 2,
                                      viewport.width() * TouchLayout::WHEEL_RIGHT - unitX * TouchLayout::WHEEL_GAP);
        x = r - TouchLayout::WHEEL_HUB_X * unitX;
        y = viewport.bottom - TouchLayout::WHEEL_HUB_Y * unitY;
    }
}

bool Wheel::contains(float viewX, float viewY) const {
    float dx = (viewX - x) / unitX, dy = (viewY - y) / unitY;
    return std::hypot(dx, dy) <= TouchLayout::WHEEL_REACH && dx <= TouchLayout::WHEEL_HUB_X && dy <= TouchLayout::WHEEL_HUB_Y;
}

Bounds Wheel::bounds() const {
    return Bounds(x - TouchLayout::WHEEL_REACH * unitX, y - TouchLayout::WHEEL_REACH * unitY,
                  x + TouchLayout::WHEEL_HUB_X * unitX, y + TouchLayout::WHEEL_HUB_Y * unitY);
}

}  // namespace touch
