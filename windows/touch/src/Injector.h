// Keyboard and mouse input for the game, through SendInput.
// Every call checks that the game is the foreground window first, so a touch can never type
// or click into another program.
#pragma once
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>

#include <functional>
#include <set>

namespace touch {

class Injector {
public:
    ~Injector() { setSteadyMotion(false); }
    /** Returns true while input may reach the game. */
    std::function<bool()> allowed;

    void keyDown(WORD vk);
    void keyUp(WORD vk);
    void tap(WORD vk);
    /** Session-only override bindings from the touch addon: function keys with Ctrl or Shift, never Alt. */
    void chord(WORD modifier, WORD key);
    void chord(WORD first, WORD second, WORD key);
    /** Places the cursor at a screen pixel. */
    void moveTo(int x, int y);
    /**
     * Moves the cursor to a screen pixel through the input queue, so the game sees the move before
     * any key sent after it. SetCursorPos alone leaves the game's own pointer position stale.
     */
    void moveToQueued(int x, int y);
    /** A relative move for mouselook. Fractions carry over to the next move. */
    void moveBy(float dx, float dy);
    /** Adds a relative move to the fraction carried over, and takes the whole counts to send. */
    bool takeMove(float dx, float dy, long& ix, long& iy);
    void moveRelative(long dx, long dy);
    void button(int button, bool down);  // 0 left, 1 right
    void wheel(int clicks);
    /**
     * Turns Windows mouse acceleration ("Enhance pointer precision") off while the camera turns,
     * so each touch pixel moves the camera the same amount. The change is not saved and is
     * undone when the drag ends.
     */
    void setSteadyMotion(bool steady);
    /** Releases every key and button this injector still holds. */
    void releaseAll();

private:
    bool send(INPUT* inputs, UINT count);
    std::set<WORD> heldKeys;
    bool heldButtons[2] = {};
    float carryX = 0, carryY = 0;
    bool accelerationOff = false;
    int savedMouse[3] = {};
};

}  // namespace touch
