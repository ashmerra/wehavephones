// Screen geometry shared by drawing, hit testing and host checks. Coordinates are view pixels.
// A line-for-line port of app/src/wehavephones/java/com/wehavephones/mobile/MobileTouchLayout.java.
// Keep the two in step, and both in step with the touch addon (Touch.lua).
#pragma once
#include <algorithm>
#include <optional>

namespace touch {

struct Bounds {
    float left = 0, top = 0, right = 0, bottom = 0;
    Bounds() = default;
    Bounds(float left, float top, float right, float bottom) : left(left), top(top), right(right), bottom(bottom) {}
    bool contains(float x, float y) const { return x >= left && x < right && y >= top && y < bottom; }
    float width() const { return right - left; }
    float height() const { return bottom - top; }
    /** Translate these bounds to a new center, keeping their size and fitting them inside the given area. */
    Bounds centeredInside(float x, float y, const Bounds& area) const;
};

class TouchLayout {
public:
    static constexpr int ESCAPE = 0, MAP = 1, BAGS = 2, MORE = 3, TARGET = 4, INTERACT = 5, JUMP = 6, PLAY = 7, MENUS = 8,
                         KEYBOARD = 9, INSPECT = 10, HANDLE = 11, COUNT = 12;
    /** The touch addon keeps the stock HUD out of these regions, in fractions of the game's height. */
    static constexpr float TOOLBAR_BAND = .14f, MINIMAP_RESERVE = .30f, ZONE_GAP = .012f;
    /** The action wheel, in fractions of the game's height. Keep in step with the touch addon. */
    static constexpr float WHEEL_RIGHT = .975f, WHEEL_GAP = .17f, WHEEL_HUB_X = .125f, WHEEL_HUB_Y = .075f, WHEEL_SLOT = .10f,
                           WHEEL_INNER = .21f, WHEEL_OUTER = .32f;
    static constexpr float WHEEL_KEY = .107f, WHEEL_KEY_X = -.04f, WHEEL_KEY_Y = -.069f;
    /** Swipes around the hub count from this far out, where the angle around it is steady. */
    static constexpr float WHEEL_DEAD = .052f;
    /** Slot angles in degrees, counterclockwise from the right: four inner slots, then five outer slots. */
    static constexpr float WHEEL_ANGLES[9] = {180, 143, 107, 70, 180, 154, 129, 104, 78};
    static constexpr float WHEEL_REACH = WHEEL_OUTER + WHEEL_SLOT * .7f;
    /** Below this game aspect ratio the wheel shrinks with the game's width, clear of the stick and the thumb keys. */
    static constexpr float WHEEL_NARROW = 1.25f;
    static float wheelScale(float gameAspect) { return gameAspect < WHEEL_NARROW ? gameAspect / WHEEL_NARROW : 1.f; }
    /**
     * How much smaller the wheel is drawn so its slots are no bigger than the thumb keys. On a
     * phone they are about the same size, but on a tablet the slots, a fraction of the game's
     * height, would be much bigger than the 48 dp keys. Keep in step with DefaultWheelHub in the
     * touch addon, which gets the density from Mode.lua.
     */
    static float wheelSize(float width, float height, float density);
    /**
     * A landscape phone's height in dp (1080 pixels at 2.625). At this density the keys and the
     * stick reach their caps, fractions of the game's height, as on a phone.
     */
    static constexpr float PHONE_HEIGHT_DP = 411;
    /** Each Play or Menus segment is narrower than a key. The two form one switch. */
    static constexpr float SEGMENT = .85f, GAP = .16f;

    /** The Menu key opens the editor, so it always stays, and the Controls tab is the only way back. */
    static bool canHide(int control) { return control != MORE && control != HANDLE; }
    /**
     * The controls' size for an interface size, 1 at the default 150%. On a phone they change half
     * as much as the interface, so they stay big enough for a thumb. On a tablet ({@code full})
     * they shrink as much as it does below the default, in step with the game's interface, and
     * grow as on a phone above it, never bigger than the sizes tested there. Keep in step with
     * UniformScale in the touch addon, which gets {@code full} from Mode.lua.
     */
    static float controlScale(float interfaceScale, bool full = false) {
        float phone = .5f + interfaceScale / 3.f;
        return full ? std::min(phone, interfaceScale / 1.5f) : phone;
    }
    static float toolbarZone(float aspect);
    static bool isCompact(float aspect) { return aspect < 1.59f; }
    static float rowUnits(int keys) { return keys + 2 * SEGMENT + keys * GAP; }
    /** Renderer viewport, including letterboxing. Fullscreen may stretch the two axes separately. */
    static Bounds viewport(float width, float height, float guestWidth, float guestHeight, bool fullscreen);
    /** Movable access to controls when a login screen or third-party panel needs the full view. */
    static Bounds handle(float width, float height, float density, float x, float y, float insetLeft, float insetTop,
                         float insetRight, float insetBottom);

    TouchLayout(float width, float height, float density, float insetLeft, float insetTop, float insetRight,
                float insetBottom, const Bounds& viewport, bool windows, float controls = 1);

    std::optional<Bounds> buttons[COUNT];
    float stickX, stickY, radius, textSize, side;
    /** True when the toolbar is a column in the right rail rather than a row along the top. */
    bool column;
    /** Map and Bags, or Keyboard and Inspect, moved into the menu because keys would be too small. */
    bool overflow;
    /** The area covered by the toolbar, for placing hints beside it. */
    Bounds toolbar;
    float controls;
};

/** Hub and wheel units in view pixels. Keep the anchor and its clamps in step with WheelHub in the touch addon. */
class Wheel {
public:
    /** {@code size} is TouchLayout::wheelSize, or 1 for the wheel's full size as on Android. */
    Wheel(const Bounds& viewport, float gameAspect, float controls, float xFraction, float yFraction, float size = 1);
    static bool validPosition(float x, float y) { return x >= 0 && x <= 1 && y >= 0 && y <= 1; }
    /** Swipes start within reach, left of the rightmost slot and above the hub's bottom edge. */
    bool contains(float viewX, float viewY) const;
    Bounds bounds() const;
    float x, y, unitX, unitY;
};

}  // namespace touch
