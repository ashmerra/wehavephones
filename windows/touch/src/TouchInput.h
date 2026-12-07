// Pointer ownership for simultaneous movement, camera and direct UI taps.
// A line-for-line port of app/src/wehavephones/java/com/wehavephones/mobile/MobileTouchInput.java.
// Keep the two in step: tools/wehavephones-touch-selftest and windows/touch/tests check the same cases.
#pragma once
#include <map>
#include <vector>

namespace touch {

enum class Key { FORWARD, BACK, LEFT, RIGHT, JUMP, TARGET, INTERACT, BAGS, MAP, ESCAPE, BAR, MORE, CORPSE, PLAY, MENUS,
                 HANDLE, KEYBOARD, INSPECT, AUTORUN, RING_NEXT, RING_PREV, COUNT };
enum class Zone { STICK, CAMERA, UI, JUMP, TARGET, INTERACT, BAGS, MAP, ESCAPE, BAR, MORE, PLAY, MENUS, HANDLE, KEYBOARD,
                  INSPECT, WHEEL };

const char* KeyName(Key key);
const char* ZoneName(Zone zone);

class Sink {
public:
    virtual ~Sink() = default;
    virtual void key(Key key, bool down) = 0;
    virtual void click(float x, float y) = 0;
    virtual void camera(bool down) = 0;
    virtual void moveCamera(float dx, float dy) = 0;
    virtual void contextClick(float x, float y) = 0;
    virtual void drag(float x, float y, bool down) = 0;
    virtual void hover(float x, float y) = 0;
    virtual void scroll(float x, float y, int clicks) = 0;
};

/** A pending long press, for drawing its progress around the finger or the Target key. */
struct Hold {
    Zone zone;
    float x, y, progress;
};

class TouchInput {
public:
    static constexpr long long RUN_LOCK_HOLD_MS = 450;
    static constexpr long long HOLD_MS = 550;
    /** Auto run target above the stick, in stick radii. Hold on it briefly, then release to lock running. */
    static constexpr float RUN_LOCK_OFFSET = 2.4f, RUN_LOCK_RADIUS = .45f;
    /** Degrees of travel around the wheel's hub before a swipe changes ring. One swipe changes one ring. */
    static constexpr float RING_STEP = 40;

    TouchInput(Sink& sink, float slop) : sink(sink), slop(slop) {}

    void setWheel(float x, float y, float minimum, float aspect);
    /** Camera swipe rectangles as {left, top, right, bottom} fractions of the guest view. */
    static std::vector<std::vector<float>> cameraRects(float width, float height);
    static bool isCameraArea(float x, float y, float width, float height);

    void down(int id, Zone zone, float x, float y, long long now);
    void advanceTime(long long now);
    /** The long press closest to firing. Taps shorter than {@code delay} show nothing. */
    bool pendingHold(long long now, long long delay, Hold& out) const;
    bool isPressed(Zone zone) const;

    bool isUiMode() const { return uiMode; }
    void setUiMode(bool enabled) { cancel(); uiMode = enabled; inspectMode = false; }
    bool isInspectMode() const { return inspectMode; }
    void setInspectMode(bool enabled) { cancel(); inspectMode = enabled; if (enabled) uiMode = true; }
    bool isRunLockShown() const { return runReach || runArmed; }
    bool isRunLockArmed() const { return runArmed; }
    bool isRunLockPending() const { return runTargetSince >= 0 && !runArmed; }
    bool isAutoRunning() const { return autoRun; }
    void toggleAutoRun() { autoRun = !autoRun; }

    /** Supply both paired positions before interpreting one move event. */
    void updateMultiPosition(int id, float x, float y);
    void move(int id, float x, float y, float stickX, float stickY, float radius, long long now);
    void up(int id);
    void cancel();

private:
    struct Finger {
        Zone zone;
        float startX, startY;
        float x, y;
        bool dragged = false;
        bool consumed = false;
        // A Menus finger held past HOLD_MS: a right-click if it lifts in place, a drag if it moves.
        bool held = false;
        float angle = 0;
        bool swiping = false, stepped = false;
        long long downAt;
        Finger(Zone zone, float x, float y, long long now) : zone(zone), startX(x), startY(y), x(x), y(y), downAt(now) {}
    };
    double wheelDistance(float x, float y) const;
    float wheelAngle(float x, float y) const;
    void refreshKeys();
    void pulse(Key key);
    void setKey(Key key, bool down);
    void setCamera(bool down);
    Finger* finger(int id);

    // Ordered like Java's HashMap of small Integer keys, so pairing picks the same finger.
    std::map<int, Finger> fingers;
    Sink& sink;
    float slop;
    int stick = -1, camera_ = -1;
    bool cameraDown = false;
    bool uiMode = false;
    bool inspectMode = false;
    int drag_ = -1, multiA = -1, multiB = -1;
    float multiDistance = 0, multiY = 0;
    int multiMode = 0;
    bool runReach = false, runArmed = false, autoRun = false;
    long long runTargetSince = -1;
    float wheelX = 0, wheelY = 0, wheelMin = 0, wheelAspect = 1;
    bool keys[(int)Key::COUNT] = {};
};

}  // namespace touch
