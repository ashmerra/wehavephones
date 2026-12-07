// A port of tools/wehavephones-touch-selftest/TouchSelfTest.java against the C++ touch input,
// layout and addon setup, so the Windows controls keep the Android behavior.
//   selftest.exe [addon-geometry.tsv]
#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <filesystem>
#include <fstream>
#include <set>
#include <sstream>
#include <string>
#include <vector>

#include "../src/AddonSetup.h"
#include "../src/TouchInput.h"
#include "../src/TouchLayout.h"

using namespace touch;
namespace fs = std::filesystem;

static int checks;
static void check(bool result, const std::string& message) {
    if (!result) {
        std::fprintf(stderr, "FAIL: %s\n", message.c_str());
        std::exit(1);
    }
    checks++;
}

struct TestSink : Sink {
    std::set<Key> held;
    std::vector<std::string> events;
    bool cameraDown = false, dragging = false;
    int contexts = 0, scrolls = 0, hovers = 0, clicks = 0;
    void key(Key key, bool down) override {
        if (key == Key::CORPSE && down) check(!cameraDown, "corpse targeting releases the camera grab");
        if (down) held.insert(key);
        else held.erase(key);
        events.push_back(std::string(KeyName(key)) + ":" + (down ? "true" : "false"));
    }
    void click(float, float) override {
        check(!cameraDown, "UI click releases camera grab first");
        clicks++;
        events.push_back("click");
    }
    void camera(bool down) override {
        cameraDown = down;
        events.push_back(std::string("camera:") + (down ? "true" : "false"));
    }
    void moveCamera(float, float) override { check(cameraDown, "camera movement holds right button"); }
    void contextClick(float, float) override {
        check(!cameraDown, "hold releases camera before context click");
        contexts++;
    }
    void drag(float, float, bool down) override {
        check(!cameraDown, "UI drag releases camera grab");
        dragging = down;
    }
    void hover(float, float) override { hovers++; }
    void scroll(float, float, int n) override { scrolls += n; }
    bool has(const std::string& event) const {
        for (auto& e : events) if (e == event) return true;
        return false;
    }
    int count(const std::string& event) const {
        int n = 0;
        for (auto& e : events) if (e == event) n++;
        return n;
    }
    int index(const std::string& event) const {
        for (size_t i = 0; i < events.size(); i++) if (events[i] == event) return (int)i;
        return -1;
    }
};

static const float ASPECTS[] = {1, 6.f / 5, 5.f / 4, 4.f / 3, 3.f / 2, 16.f / 10, 16.f / 9, 2, 19.5f / 9, 21.f / 9, 32.f / 9};

static void checkGestures() {
    check(TouchInput::isCameraArea(370, 690, 1000, 1000), "compact camera strip reaches the lower middle");
    check(TouchInput::isCameraArea(500, 400, 1000, 1000), "compact camera starts above the actions");
    check(TouchInput::isCameraArea(800, 400, 1000, 1000), "compact camera reaches across the upper world view");
    check(!TouchInput::isCameraArea(800, 660, 1000, 1000), "enlarged right actions stay directly tappable");
    check(!TouchInput::isCameraArea(500, 800, 1000, 1000), "middle actions and paging stay directly tappable");
    check(!TouchInput::isCameraArea(250, 600, 1000, 1000), "camera never covers the joystick");
    for (float aspect : ASPECTS) {
        float height = 1080, width = height * aspect, layoutWidth = std::min(width * .80f, height * 16 / 9);
        float left = (width - layoutWidth) / 2;
        check(TouchInput::isCameraArea(left + layoutWidth * (aspect < 1.59f ? .34f : .5f), height * .69f, width, height),
              "wider games preserve camera swipes in the lower middle");
        check(TouchInput::isCameraArea(left + layoutWidth * .8f, height * (aspect < 1.59f ? .4f : .59f), width, height),
              "wider games preserve camera swipes above the right actions");
        check(!TouchInput::isCameraArea(left + layoutWidth * .67f, height * .66f, width, height),
              "centered right actions stay directly tappable in wider games");
        check(!TouchInput::isCameraArea(left + layoutWidth * .5f, height * .8f, width, height),
              "centered middle actions stay directly tappable in wider games");
    }
    TestSink sink;
    TouchInput input(sink, 8);
    input.down(4, Zone::STICK, 100, 100, 0);
    input.move(4, 150, 40, 100, 100, 60, 0);
    check(sink.held.count(Key::FORWARD) && sink.held.count(Key::RIGHT), "stick moves diagonally");
    input.down(19, Zone::CAMERA, 600, 250, 0);
    input.move(19, 630, 250, 100, 100, 60, 0);
    check(sink.cameraDown, "second finger turns camera while moving");
    input.down(8, Zone::UI, 500, 650, 0);
    input.up(8);
    check(sink.clicks == 1 && sink.held.count(Key::FORWARD), "third finger taps spell while moving");
    input.move(19, 630, 250, 100, 100, 60, 0);
    check(!sink.cameraDown, "stationary camera finger does not re-arm when another finger moves");
    input.move(19, 645, 250, 100, 100, 60, 0);
    check(sink.cameraDown, "camera re-arms after spell tap");
    input.up(4);
    check(sink.held.empty() && sink.cameraDown, "lifting stick releases movement only");
    input.up(19);
    check(!sink.cameraDown && sink.clicks == 1, "camera drag does not click on release");
    input.down(2, Zone::CAMERA, 600, 250, 0);
    input.up(2);
    check(sink.clicks == 2, "camera region remains directly tappable");
    input.down(11, Zone::JUMP, 800, 600, 0);
    input.down(21, Zone::JUMP, 800, 600, 0);
    input.up(11);
    check(sink.held.count(Key::JUMP), "duplicate utility touches do not release another finger");
    input.down(0, Zone::UI, 400, 400, 0);
    input.move(0, 450, 400, 100, 100, 60, 0);
    check(sink.cameraDown && !sink.dragging, "a Play drag beside the camera area turns camera and character instead of the camera alone");
    input.up(0);
    check(sink.clicks == 2 && !sink.cameraDown, "a Play drag never casts an accidental spell and releases the camera");
    input.down(19, Zone::CAMERA, 600, 250, 0);
    input.down(0, Zone::UI, 400, 400, 0);
    input.move(19, 630, 250, 100, 100, 60, 0);
    input.move(0, 450, 400, 100, 100, 60, 0);
    input.up(0);
    check(sink.cameraDown && !sink.dragging, "a second Play drag leaves the camera finger in charge");
    input.up(19);
    input.cancel();
    check(sink.held.empty() && !sink.cameraDown, "cancel releases every key and mouse button");
    input.down(25, Zone::UI, 400, 400, 100);
    input.advanceTime(649);
    check(sink.contexts == 0, "short hold does not edit or right-click");
    input.advanceTime(650);
    input.advanceTime(900);
    input.up(25);
    check(sink.contexts == 1 && sink.clicks == 2, "long hold right-clicks once and never casts on release");
    input.down(2, Zone::CAMERA, 600, 250, 1000);
    input.down(3, Zone::CAMERA, 700, 250, 1000);
    input.move(3, 800, 250, 100, 100, 60, 0);
    check(sink.scrolls > 0 && !sink.cameraDown, "two camera fingers pinch to zoom without a right drag");
    input.up(3);
    input.up(2);
    check(sink.clicks == 2, "lifting pinch fingers never clicks the game");
    input.setUiMode(true);
    input.down(8, Zone::CAMERA, 600, 250, 2000);
    input.move(8, 650, 250, 100, 100, 60, 0);
    check(sink.dragging && !sink.cameraDown, "window mode drags UI under the camera area");
    input.down(9, Zone::UI, 500, 600, 2100);
    input.up(9);
    check(sink.clicks == 2, "another finger cannot click through a held UI drag");
    input.cancel();
    check(!sink.dragging, "focus cancellation releases a UI drag");
    // In Menus, a finger that rests on an item before moving drags it instead of right-clicking.
    int beforeContexts = sink.contexts, beforeClicks = sink.clicks;
    input.down(10, Zone::UI, 500, 500, 2200);
    input.advanceTime(2200 + TouchInput::HOLD_MS + 50);
    Hold restHold;
    check(sink.contexts == beforeContexts && !input.pendingHold(2200 + TouchInput::HOLD_MS + 60, 0, restHold),
          "a Menus hold waits for the finger to lift or move, without a hold ring");
    input.move(10, 560, 500, 100, 100, 60, 0);
    check(sink.dragging && sink.contexts == beforeContexts, "moving after a Menus hold drags the item");
    input.up(10);
    check(!sink.dragging && sink.contexts == beforeContexts && sink.clicks == beforeClicks, "the held drag drops on lift");
    input.down(10, Zone::UI, 500, 500, 2300);
    input.advanceTime(2300 + TouchInput::HOLD_MS + 50);
    input.advanceTime(2300 + TouchInput::HOLD_MS + 500);
    input.up(10);
    check(sink.contexts == beforeContexts + 1 && sink.clicks == beforeClicks && !sink.dragging,
          "a Menus hold lifted in place right-clicks once");
    int beforeScroll = sink.scrolls;
    input.down(1, Zone::UI, 600, 200, 3000);
    input.down(2, Zone::UI, 700, 200, 3000);
    input.updateMultiPosition(1, 600, 300);
    input.updateMultiPosition(2, 700, 300);
    input.move(1, 600, 300, 100, 100, 60, 0);
    input.move(2, 700, 300, 100, 100, 60, 0);
    check(sink.scrolls != beforeScroll && !sink.dragging, "two-finger movement scrolls windows without dragging items");
    input.setUiMode(false);
    sink.events.clear();
    input.down(30, Zone::TARGET, 900, 600, 4000);
    check(!sink.has("TARGET:true"), "Target waits for tap or hold instead of selecting an enemy immediately");
    input.up(30);
    check(sink.has("TARGET:true") && sink.held.empty(), "short Target tap cycles once and releases its key");
    sink.events.clear();
    input.down(19, Zone::CAMERA, 600, 250, 5000);
    input.move(19, 640, 250, 100, 100, 60, 0);
    input.down(30, Zone::TARGET, 900, 600, 5000);
    input.advanceTime(5549);
    check(!sink.has("CORPSE:true"), "corpse selection waits for the hold threshold");
    input.advanceTime(5550);
    input.advanceTime(5800);
    input.up(30);
    input.up(19);
    check(sink.count("CORPSE:true") == 1, "holding Target selects a corpse once");
    check(!sink.has("TARGET:true") && sink.held.empty(), "a corpse hold never cycles a living enemy on press or release");
    sink.events.clear();
    input.down(30, Zone::TARGET, 900, 600, 6000);
    input.cancel();
    input.up(30);
    check(!sink.has("TARGET:true") && !sink.has("CORPSE:true"), "cancelling a pending Target press selects nothing");
    for (Zone zone : {Zone::MORE, Zone::PLAY, Zone::MENUS, Zone::HANDLE, Zone::KEYBOARD, Zone::INSPECT}) {
        sink.events.clear();
        input.down(32, zone, 400, 40, 7000);
        input.cancel();
        check(sink.events.empty(), std::string("focus loss and rotation cannot open ") + ZoneName(zone));
        input.down(32, zone, 400, 40, 7000);
        input.up(32);
        check(sink.events.size() == 2, std::string(ZoneName(zone)) + " runs once on release");
    }
    sink.events.clear();
    input.down(32, Zone::TARGET, 900, 600, 7000);
    input.move(32, 400, 600, 100, 100, 60, 0);
    input.advanceTime(8000);
    input.up(32);
    check(sink.events.empty(), "sliding off Target cancels both tap and corpse hold");
    int beforeClick = sink.clicks, beforeContext = sink.contexts, beforeHover = sink.hovers;
    input.down(32, Zone::STICK, 100, 100, 7000);
    input.down(33, Zone::STICK, 100, 100, 7000);
    input.advanceTime(8000);
    input.up(33);
    input.up(32);
    check(sink.clicks == beforeClick && sink.contexts == beforeContext, "a duplicate stick touch never interacts with the world");
    input.setInspectMode(true);
    input.down(32, Zone::CAMERA, 700, 400, 7000);
    input.move(32, 750, 400, 100, 100, 60, 0);
    input.advanceTime(8000);
    input.up(32);
    check(input.isUiMode() && input.isInspectMode() && sink.hovers > beforeHover, "Inspect follows the finger over window content");
    check(sink.clicks == beforeClick && sink.contexts == beforeContext && !sink.dragging && !sink.cameraDown,
          "inspection cannot cast, equip, use, right-click or drag");
    input.setUiMode(false);
    check(!input.isInspectMode(), "Play exits inspection");
}

static void checkAutoRunAndFeedback() {
    TestSink sink;
    TouchInput input(sink, 8);
    float radius = 60, lockY = 300 - radius * TouchInput::RUN_LOCK_OFFSET;
    input.down(1, Zone::STICK, 200, 300, 0);
    input.move(1, 200, 270, 200, 300, radius, 0);
    check(!input.isRunLockShown(), "a short forward push does not offer auto run");
    input.move(1, 205, lockY, 200, 300, radius, 0);
    check(input.isRunLockShown() && !input.isRunLockArmed() && sink.held.count(Key::FORWARD),
          "reaching the runner keeps moving forward without immediately arming auto run");
    input.advanceTime(TouchInput::RUN_LOCK_HOLD_MS - 1);
    check(!input.isRunLockArmed(), "auto run requires the full hold on the runner");
    input.advanceTime(TouchInput::RUN_LOCK_HOLD_MS);
    check(input.isRunLockArmed(), "holding on the runner arms auto run");
    input.up(1);
    int released = sink.index("FORWARD:false"), locked = sink.index("AUTORUN:true");
    check(released >= 0 && locked > released && sink.has("AUTORUN:false") && sink.held.empty(),
          "releasing on the runner lets go of forward, then toggles auto run once");
    check(input.isAutoRunning() && !input.isRunLockShown(), "auto run stays on after the thumb lifts");
    input.down(2, Zone::STICK, 200, 300, 100);
    input.move(2, 140, 300, 200, 300, radius, 0);
    input.up(2);
    check(input.isAutoRunning(), "strafing steers without ending auto run");
    input.down(3, Zone::STICK, 200, 300, 200);
    input.move(3, 200, 350, 200, 300, radius, 0);
    input.up(3);
    check(!input.isAutoRunning(), "moving backward ends auto run, as it does in WoW");
    sink.events.clear();
    input.down(7, Zone::STICK, 200, 300, 0);
    input.move(7, 200, 300 - radius * 1.8f, 200, 300, radius, 0);
    input.advanceTime(1000);
    input.up(7);
    check(!sink.has("AUTORUN:true"), "the old lock position remains ordinary movement");
    input.down(8, Zone::STICK, 200, 300, 0);
    input.move(8, 200, lockY, 200, 300, radius, 0);
    input.advanceTime(TouchInput::RUN_LOCK_HOLD_MS - 1);
    input.up(8);
    check(!sink.has("AUTORUN:true"), "a quick overshoot never locks auto run");
    input.down(4, Zone::STICK, 200, 300, 300);
    input.move(4, 200, lockY, 200, 300, radius, 0);
    input.advanceTime(TouchInput::RUN_LOCK_HOLD_MS);
    input.move(4, 200, 280, 200, 300, radius, 0);
    input.move(4, 200, lockY, 200, 300, radius, 1000);
    input.advanceTime(1000 + TouchInput::RUN_LOCK_HOLD_MS - 1);
    check(!input.isRunLockArmed(), "leaving the target resets the full hold time");
    input.up(4);
    check(!sink.has("AUTORUN:true") && !input.isAutoRunning(), "sliding off the runner cancels the lock");
    input.down(5, Zone::STICK, 200, 300, 400);
    input.move(5, 200, lockY, 200, 300, radius, 0);
    input.advanceTime(TouchInput::RUN_LOCK_HOLD_MS);
    input.cancel();
    check(!input.isRunLockShown() && !sink.has("AUTORUN:true"), "cancellation never locks auto run");
    input.toggleAutoRun();
    check(input.isAutoRunning(), "the menu toggle tracks auto run");
    input.toggleAutoRun();

    Hold hold;
    check(!input.pendingHold(0, 120, hold), "no hold indicator without a finger");
    input.down(6, Zone::UI, 500, 400, 1000);
    check(!input.pendingHold(1100, 120, hold), "quick taps never flash a hold indicator");
    bool held = input.pendingHold(1275, 120, hold);
    check(held && hold.zone == Zone::UI && std::fabs(hold.progress - .5f) < .01f && hold.x == 500,
          "a held finger shows right-click progress where it touches");
    input.move(6, 540, 400, 200, 300, radius, 0);
    check(!input.pendingHold(1300, 120, hold), "dragging cancels the hold indicator");
    input.up(6);
    input.down(7, Zone::TARGET, 900, 500, 2000);
    check(input.isPressed(Zone::TARGET) && !input.isPressed(Zone::JUMP), "pressed keys are reported for feedback");
    held = input.pendingHold(2400, 120, hold);
    check(held && hold.zone == Zone::TARGET, "the Target key shows its corpse hold progress");
    input.advanceTime(2600);
    check(!input.isPressed(Zone::TARGET) && !input.pendingHold(2600, 120, hold), "a completed hold ends its indicator");
    input.up(7);

    for (float aspect : {1.f, 4.f / 3, 16.f / 9, 19.5f / 9}) {
        float height = 1000, width = height * aspect;
        for (auto& rect : TouchInput::cameraRects(width, height)) {
            check(TouchInput::isCameraArea((rect[0] + rect[2]) / 2 * width, (rect[1] + rect[3]) / 2 * height, width, height),
                  "drawn camera areas match their gestures");
            check(rect[0] >= 0 && rect[2] <= 1 && rect[1] >= 0 && rect[3] <= 1, "camera areas stay inside the game");
        }
    }
}

static void checkLayout(const TouchLayout& layout, float width, float height, float density, float inset, const Bounds& viewport,
                        bool windows) {
    int count = 0;
    for (int i = 0; i < TouchLayout::COUNT; i++) {
        if (!layout.buttons[i]) continue;
        const Bounds& a = *layout.buttons[i];
        count++;
        check(a.left >= inset - .01f && a.right <= width - inset + .01f && a.top >= 0 && a.bottom <= height - inset,
              "every control stays inside cutout and navigation safe bounds");
        check(a.contains((a.left + a.right) / 2, (a.top + a.bottom) / 2), "visible controls own their hit targets");
        for (int j = i + 1; j < TouchLayout::COUNT; j++) {
            if (!layout.buttons[j]) continue;
            const Bounds& b = *layout.buttons[j];
            check(a.right <= b.left + .01f || b.right <= a.left + .01f || a.bottom <= b.top + .01f || b.bottom <= a.top + .01f,
                  "native controls never overlap one another");
        }
    }
    int toolbar = layout.overflow ? 4 : 6;
    check(count == toolbar + (windows ? 0 : 3), "Menus removes the movement and combat controls");
    check(!layout.buttons[TouchLayout::HANDLE], "the collapsed handle is separate from the toolbar");
    check(layout.overflow == (layout.buttons[TouchLayout::MORE].has_value()
                              && !layout.buttons[windows ? TouchLayout::KEYBOARD : TouchLayout::MAP].has_value()),
          "only overflowed keys leave the toolbar, and the menu always remains");
    float vpH = viewport.height(), aspect = viewport.width() / vpH;
    check(layout.column == TouchLayout::isCompact(aspect), "the toolbar follows the addon's layout family");
    for (int key : {TouchLayout::ESCAPE, TouchLayout::MAP, TouchLayout::BAGS, TouchLayout::MORE, TouchLayout::PLAY,
                    TouchLayout::MENUS, TouchLayout::KEYBOARD, TouchLayout::INSPECT}) {
        if (!layout.buttons[key]) continue;
        const Bounds& b = *layout.buttons[key];
        if (!layout.column) {
            check(b.right <= viewport.right - (TouchLayout::MINIMAP_RESERVE + TouchLayout::ZONE_GAP) * vpH + .01f,
                  "the toolbar leaves the minimap square free");
            check(b.left >= viewport.right - (TouchLayout::MINIMAP_RESERVE + TouchLayout::ZONE_GAP + TouchLayout::toolbarZone(aspect)) * vpH - .01f,
                  "the toolbar stays right of the unit frames");
            if (viewport.top == 0)
                check(b.bottom <= viewport.top + TouchLayout::TOOLBAR_BAND * layout.controls * vpH + .01f,
                      "the toolbar stays inside the band the addon keeps free");
        } else {
            float layoutWidth = std::min(viewport.width() * .8f, vpH * 16 / 9);
            check(b.left >= viewport.left + (viewport.width() + layoutWidth) / 2 - .01f, "the toolbar column stays in the right rail");
            if (layout.buttons[TouchLayout::TARGET])
                check(b.bottom <= layout.buttons[TouchLayout::TARGET]->top + .01f, "the column stays above Target, Use and Jump");
        }
    }
    check(layout.stickX - layout.radius * 1.2f >= inset && layout.stickY + layout.radius * 1.2f < height - inset,
          "the entire stick hit region stays reachable");
    for (float edge : {-1000.f, .5f, 1000.f}) {
        Bounds handle = TouchLayout::handle(width, height, density, width * edge, height * edge, inset, 0, inset, inset);
        check(handle.left >= inset && handle.right <= width - inset + .01f && handle.top >= 0 && handle.bottom <= height - inset + .01f,
              "the movable Controls handle cannot be lost beyond safe screen edges");
    }
}

static void checkLayouts() {
    int compactColumns = 0, overflowed = 0;
    for (int heightInt : {480, 600, 720, 1080, 1440, 2160}) {
        float height = (float)heightInt;
        for (float aspect : ASPECTS) {
            for (float density : {1.f, 1.5f, 2.75f, 4.f}) {
                float width = height * aspect, inset = height * .035f;
                for (float guest : {aspect, 16.f / 9, 4.f / 3}) {
                    if (guest > aspect) continue;
                    Bounds viewport = TouchLayout::viewport(width, height, height * guest, height, false);
                    std::optional<TouchLayout> play;
                    for (float size : AddonSetup::SCALES) for (bool windows : {false, true}) {
                        if (!windows) play.reset();
                        TouchLayout layout(width, height, density, inset, 0, inset, inset, viewport, windows, TouchLayout::controlScale(size));
                        checkLayout(layout, width, height, density, inset, viewport, windows);
                        if (!play) play.emplace(layout);
                        else for (int key : {TouchLayout::PLAY, TouchLayout::MENUS, TouchLayout::ESCAPE, TouchLayout::MORE}) {
                            if (layout.column)
                                check(layout.buttons[key]->bottom <= play->buttons[TouchLayout::TARGET]->top + .01f,
                                      "the Menus column stays above where Target, Use and Jump return");
                            check(play->buttons[key]->left == layout.buttons[key]->left && play->buttons[key]->top == layout.buttons[key]->top,
                                  "the mode switch, Esc and Menu never move between Play and Menus");
                        }
                        if (layout.column) compactColumns++;
                        if (layout.overflow) overflowed++;
                    }
                }
            }
        }
    }
    check(compactColumns > 0 && overflowed < compactColumns, "tablet shapes use the rail column, mostly without overflow");
    const float devices[][5] = {{2340, 1080, 2.625f, 2340, 1080}, {2340, 1080, 2.625f, 1920, 1080}, {2340, 1080, 2.625f, 1440, 1080},
                                {2340, 1080, 2.8125f, 2340, 1080}, {2340, 1080, 2.8125f, 1920, 1080}, {2400, 1080, 2.75f, 2400, 1080},
                                {2560, 1600, 2, 2560, 1600}, {2048, 1536, 2, 2048, 1536}, {2208, 1840, 2.6f, 2208, 1840},
                                {2176, 1812, 2.34f, 2176, 1812}, {1920, 1200, 1.5f, 1920, 1200}};
    for (auto& device : devices) {
        Bounds viewport = TouchLayout::viewport(device[0], device[1], device[3], device[4], false);
        TouchLayout layout(device[0], device[1], device[2], 0, 0, 0, 0, viewport, false);
        check(!layout.overflow && layout.side >= 40 * device[2] - .01f, "phones, tablets and foldables keep Map and Bags on full-size keys");
        for (float size : AddonSetup::SCALES) {
            float controls = TouchLayout::controlScale(size);
            TouchLayout sized(device[0], device[1], device[2], 0, 0, 0, 0, viewport, false, controls);
            check(!sized.overflow && sized.side >= 40 * device[2] * std::min(1.f, controls) - .01f && sized.side >= 30 * device[2] - .01f,
                  "every interface size keeps Map and Bags, on keys of at least 30 dp");
            const Bounds &jump = *sized.buttons[TouchLayout::JUMP], &full = *layout.buttons[TouchLayout::JUMP];
            check(std::fabs(jump.bottom - full.bottom) < .5f && std::fabs(jump.right - full.right) < .01f,
                  "Target, Use and Jump keep their bottom right corner at every size");
            check(std::fabs(sized.radius - layout.radius * controls) < .01f && std::fabs(sized.stickY - layout.stickY) < .01f,
                  "the stick scales around the same center height");
        }
    }
    Bounds viewport = TouchLayout::viewport(2340, 1080, 1280, 720, false);
    check(std::fabs(viewport.left - 210) < .01f && viewport.top == 0 && viewport.width() == 1920,
          "16:9 guest letterboxing matches the renderer on the S23");
    check(!viewport.contains(100, 500) && viewport.contains(1000, 500), "letterbox taps cannot reach guest windows");
    viewport = TouchLayout::viewport(1600, 1200, 1920, 1080, false);
    check(std::fabs(viewport.top - 150) < .01f && viewport.left == 0, "4:3 hosts letterbox the vertical axis correctly");
    viewport = TouchLayout::viewport(1600, 1200, 1920, 1080, true);
    check(viewport.width() == 1600 && viewport.height() == 1200, "stretched guests use independent axis scaling");

    // The Windows overlay: the game fills the overlay, and an iPad-sized density keeps every key.
    for (auto size : {std::pair<float, float>{2732, 2048}, {2388, 1668}, {2360, 1640}, {1920, 1080}, {2560, 1440}, {3840, 2160}}) {
        float w = size.first, h = size.second, density = std::max(1.f, std::min(4.f, w / 1200));
        Bounds vp = TouchLayout::viewport(w, h, w, h, true);
        for (bool windows : {false, true}) {
            TouchLayout layout(w, h, density, 0, 0, 0, 0, vp, windows, TouchLayout::controlScale(1.5f));
            checkLayout(layout, w, h, density, 0, vp, windows);
            check(!layout.overflow, "streamed iPad and monitor shapes keep every toolbar key");
        }
    }
}

static void checkMovedBounds() {
    check(!TouchLayout::canHide(TouchLayout::MORE) && !TouchLayout::canHide(TouchLayout::HANDLE),
          "the editor never hides the Menu key or the Controls tab");
    check(TouchLayout::canHide(TouchLayout::JUMP) && TouchLayout::canHide(TouchLayout::PLAY) && TouchLayout::canHide(TouchLayout::COUNT),
          "other keys and the stick can be hidden");
    Bounds screen = TouchLayout::viewport(2340, 1080, 2340, 1080, true);
    Bounds safe = TouchLayout::viewport(2340, 1080, 1920, 1080, false);
    for (float size : AddonSetup::SCALES) {
        TouchLayout layout(2340, 1080, 2.75f, 100, 50, 100, 50, screen, false, TouchLayout::controlScale(size));
        const Bounds& jump = *layout.buttons[TouchLayout::JUMP];
        Bounds moved = jump.centeredInside(420, 400, safe);
        check(std::fabs(moved.width() - jump.width()) < .01f && std::fabs(moved.height() - jump.height()) < .01f,
              "moving preserves the button dimensions at every interface size");
        check(std::fabs(moved.left + moved.width() / 2 - 420) < .01f && std::fabs(moved.top + moved.height() / 2 - 400) < .01f,
              "scaling around a custom center preserves its position");
        Bounds corner = jump.centeredInside(0, 1080, safe);
        check(std::fabs(corner.left - safe.left) < .01f && std::fabs(corner.bottom - safe.bottom) < .01f,
              "moving to a corner keeps the whole hit target inside the safe area");
    }
}

static void checkWheel() {
    Bounds viewport = TouchLayout::viewport(2340, 1080, 2340, 1080, false);
    TouchLayout layout(2340, 1080, 2.625f, 0, 0, 0, 0, viewport, false);
    Wheel wheel(viewport, 2340.f / 1080, 1, NAN, NAN);
    check(wheel.contains(wheel.x - 300, wheel.y - 200), "wide games have an action wheel");
    check(!wheel.contains(wheel.x + 200, wheel.y) && !wheel.contains(wheel.x - 50, wheel.y + 120),
          "the wheel takes no touches right of its slots or below its hub");
    for (auto& button : layout.buttons) {
        if (!button) continue;
        for (float fx : {0.f, .5f, 1.f}) for (float fy : {0.f, .5f, 1.f})
            check(!wheel.contains(button->left + button->width() * fx, button->top + button->height() * fy),
                  "native keys never fall inside the wheel");
    }
    // Tablet shapes have the wheel too, in place of the taller grid: clear of every key, the
    // stick and the camera swipe areas, and on-screen, at every interface size.
    const float tablets[][3] = {{2360, 1640, 2}, {2388, 1668, 2}, {2732, 2048, 2}, {2048, 1536, 2}, {2560, 1600, 2},
                                {1920, 1200, 1.5f}, {2208, 1840, 2.6f}, {2176, 1812, 2.34f}, {2160, 1856, 2.6f}, {1800, 1800, 2.4f},
                                {1280, 1024, 1}, {1600, 1200, 4}, {2360, 1640, 1.97f},
                                // 0: the app's default, the game's height as a phone's.
                                {2360, 1640, 0}, {2388, 1668, 0}, {2732, 2048, 0}, {2048, 1536, 0}, {2560, 1600, 0},
                                {1920, 1080, 0}, {2560, 1440, 0}, {3840, 2160, 0}, {1800, 1800, 0}, {1280, 1024, 0}, {3440, 1440, 0}};
    const double RAD = 3.14159265358979323846 / 180;
    for (auto& tablet : tablets) {
        float width = tablet[0], height = tablet[1];
        float density = tablet[2] > 0 ? tablet[2] : std::max(1.f, height / TouchLayout::PHONE_HEIGHT_DP);
        std::string where = std::to_string((int)width) + "x" + std::to_string((int)height);
        for (float inset : {0.f, height * .035f}) {
            Bounds view = TouchLayout::viewport(width, height, width, height, true);
            for (float rated : {0.f, 1.f}) for (float size : AddonSetup::SCALES) {
                float controls = TouchLayout::controlScale(size, rated > 0);
                TouchLayout play(width, height, density, inset, inset, inset, inset, view, false, controls);
                Wheel tabletWheel(view, width / height, controls, NAN, NAN);
                Bounds reach = tabletWheel.bounds();
                check(reach.left >= view.left - .01f && reach.top >= view.top - .01f && reach.right <= view.right + .01f
                          && reach.bottom <= view.bottom + .01f,
                      "the tablet wheel's swipe area stays on-screen");
                for (auto& button : play.buttons) {
                    if (!button) continue;
                    for (float fx = 0; fx <= 1; fx += .25f) for (float fy = 0; fy <= 1; fy += .25f)
                        check(!tabletWheel.contains(button->left + button->width() * fx, button->top + button->height() * fy),
                              "keys never fall inside the tablet wheel at " + where);
                }
                for (int degrees = 0; degrees < 360; degrees += 10)
                    check(!tabletWheel.contains(play.stickX + play.radius * 1.2f * (float)std::cos(degrees * RAD),
                                                play.stickY + play.radius * 1.2f * (float)std::sin(degrees * RAD)),
                          "the tablet wheel stays clear of the stick at " + where);
                // The wheel takes touches before the camera. Each camera area keeps its middle for swipes.
                for (auto& rect : TouchInput::cameraRects(view.width(), view.height()))
                    check(!tabletWheel.contains(view.left + (rect[0] + rect[2]) / 2 * view.width(), view.top + (rect[1] + rect[3]) / 2 * view.height()),
                          "camera swipes keep room beside the tablet wheel at " + where);
                for (int i = 0; i < 9; i++) {
                    double a = TouchLayout::WHEEL_ANGLES[i] * RAD;
                    float r = i < 4 ? TouchLayout::WHEEL_INNER : TouchLayout::WHEEL_OUTER;
                    float cx = tabletWheel.x + r * tabletWheel.unitX * (float)std::cos(a);
                    float cy = tabletWheel.y - r * tabletWheel.unitY * (float)std::sin(a);
                    float halfX = TouchLayout::WHEEL_SLOT * tabletWheel.unitX / 2, halfY = TouchLayout::WHEEL_SLOT * tabletWheel.unitY / 2;
                    check(tabletWheel.contains(cx, cy), "every tablet wheel slot is a wheel touch");
                    for (float fx : {-1.f, 0.f, 1.f}) for (float fy : {-1.f, 0.f, 1.f}) {
                        float sx = cx + fx * halfX, sy = cy + fy * halfY;
                        for (auto& button : play.buttons)
                            if (button) check(!button->contains(sx, sy), "tablet wheel slots never cover a key at " + where);
                    }
                }
            }
        }
    }
    // On Windows the wheel shrinks until its slots match the thumb keys, and still clears them.
    for (auto& tablet : tablets) {
        float width = tablet[0], height = tablet[1];
        float density = tablet[2] > 0 ? tablet[2] : std::max(1.f, height / TouchLayout::PHONE_HEIGHT_DP);
        std::string where = std::to_string((int)width) + "x" + std::to_string((int)height);
        Bounds view = TouchLayout::viewport(width, height, width, height, true);
        float size = TouchLayout::wheelSize(width, height, density);
        check(size > 0 && size <= 1, "the wheel only ever shrinks at " + where);
        for (float rated : {0.f, 1.f}) for (float scale : AddonSetup::SCALES) {
            float controls = TouchLayout::controlScale(scale, rated > 0);
            TouchLayout play(width, height, density, 0, 0, 0, 0, view, false, controls);
            Wheel full(view, width / height, controls, NAN, NAN), small(view, width / height, controls, NAN, NAN, size);
            float slot = TouchLayout::WHEEL_SLOT * small.unitY, key = play.buttons[TouchLayout::TARGET]->height();
            check(slot <= TouchLayout::WHEEL_SLOT * full.unitY + .01f && (size == 1 || std::fabs(slot - key) < .5f),
                  "wheel slots match the thumb keys at " + where);
            Bounds reach = small.bounds();
            check(reach.left >= view.left - .01f && reach.top >= view.top - .01f && reach.right <= view.right + .01f
                      && reach.bottom <= view.bottom + .01f,
                  "the smaller wheel stays on-screen at " + where);
            for (auto& button : play.buttons) {
                if (!button) continue;
                for (float fx = 0; fx <= 1; fx += .25f) for (float fy = 0; fy <= 1; fy += .25f)
                    check(!small.contains(button->left + button->width() * fx, button->top + button->height() * fy),
                          "keys never fall inside the smaller wheel at " + where);
            }
            for (int degrees = 0; degrees < 360; degrees += 10)
                check(!small.contains(play.stickX + play.radius * 1.2f * (float)std::cos(degrees * RAD),
                                      play.stickY + play.radius * 1.2f * (float)std::sin(degrees * RAD)),
                      "the smaller wheel stays clear of the stick at " + where);
        }
    }
    check(TouchLayout::wheelSize(2340, 1080, 2.625f) == 1, "a phone keeps the full wheel, its slots already near the keys");
    for (auto& tablet : tablets) {
        if (tablet[2] > 0) continue;
        float width = tablet[0], height = tablet[1], density = std::max(1.f, height / TouchLayout::PHONE_HEIGHT_DP);
        Bounds view = TouchLayout::viewport(width, height, width, height, true);
        TouchLayout play(width, height, density, 0, 0, 0, 0, view, false);
        std::string where = std::to_string((int)width) + "x" + std::to_string((int)height);
        check(TouchLayout::wheelSize(width, height, density) == 1, "the default density keeps the full wheel at " + where);
        check(std::fabs(play.buttons[TouchLayout::TARGET]->height() - std::min(height * .115f, width * .095f)) < .5f,
              "by default the keys follow the game's height, as on a phone, at " + where);
    }
    Wheel moved(viewport, 16.f / 9, 1, .48f, .62f);
    check(std::fabs(moved.x - .48f * viewport.width()) < .01f && std::fabs(moved.y - .62f * viewport.height()) < .01f,
          "a moved wheel uses viewport-relative coordinates under fullscreen stretching");
    check(moved.contains(moved.x - .32f * moved.unitX, moved.y) && !moved.contains(wheel.x - .32f * wheel.unitX, wheel.y),
          "the swipe area travels with the wheel");
    for (float size : AddonSetup::SCALES) {
        Wheel edge(viewport, 16.f / 9, TouchLayout::controlScale(size), 0, 0);
        check(std::fabs(edge.bounds().left - viewport.left) < .01f && std::fabs(edge.bounds().top - viewport.top) < .01f,
              "moving the wheel to an edge keeps its reach on-screen at every scale");
    }
    float hx = moved.x, hy = moved.y, unit = moved.unitY, r = TouchLayout::WHEEL_OUTER * unit;
    float rx = TouchLayout::WHEEL_OUTER * moved.unitX;
    TestSink sink;
    TouchInput input(sink, 8);
    input.setWheel(hx, hy, TouchLayout::WHEEL_DEAD * unit, moved.unitX / unit);
    input.down(1, Zone::WHEEL, hx - rx, hy, 0);
    input.up(1);
    check(sink.clicks == 1 && !sink.cameraDown, "a tap on a wheel slot clicks it");
    input.down(1, Zone::WHEEL, hx - rx, hy, 100);
    input.advanceTime(700);
    input.up(1);
    check(sink.contexts == 1 && sink.clicks == 1, "a hold on a wheel slot opens the editor without casting");
    const double PI = 3.14159265358979323846;
    input.down(2, Zone::WHEEL, hx - rx, hy, 1000);
    for (int degrees = 180; degrees >= 90; degrees -= 3) {
        double a = degrees * PI / 180;
        input.move(2, hx + rx * (float)std::cos(a), hy - r * (float)std::sin(a), 0, 0, 1, 1000);
    }
    input.up(2);
    check(sink.count("RING_NEXT:true") == 1 && sink.count("RING_PREV:true") == 0, "a long swipe up the arc steps forward exactly one ring");
    input.down(7, Zone::WHEEL, hx - rx, hy, 1500);
    for (int degrees = 180; degrees >= 180 - TouchInput::RING_STEP + 4; degrees -= 3) {
        double a = degrees * PI / 180;
        input.move(7, hx + rx * (float)std::cos(a), hy - r * (float)std::sin(a), 0, 0, 1, 1500);
    }
    input.up(7);
    check(sink.count("RING_NEXT:true") == 1 && sink.clicks == 1, "a short swipe changes nothing and does not click");
    check(sink.clicks == 1 && sink.contexts == 1 && !sink.cameraDown && !sink.dragging, "a wheel swipe never clicks, drags or turns the camera");
    input.down(3, Zone::WHEEL, hx, hy - r, 2000);
    input.move(3, hx - rx * .7f, hy - r * .7f, 0, 0, 1, 2000);
    input.up(3);
    check(sink.count("RING_PREV:true") == 1, "a swipe down the arc steps back");
    input.down(4, Zone::WHEEL, hx, hy, 3000);
    input.move(4, hx - rx, hy - r * .1f, 0, 0, 1, 3000);
    input.up(4);
    check(sink.count("RING_NEXT:true") == 1 && sink.count("RING_PREV:true") == 1 && sink.clicks == 1,
          "a drag out of the hub changes nothing and does not click");
    input.down(5, Zone::CAMERA, 1200, 400, 4000);
    input.move(5, 1240, 400, 0, 0, 1, 4000);
    input.down(6, Zone::WHEEL, hx - rx, hy, 4000);
    input.move(6, hx - rx * .7f, hy - r * .7f, 0, 0, 1, 4000);
    input.move(5, 1260, 400, 0, 0, 1, 4000);
    check(sink.cameraDown && sink.count("RING_NEXT:true") == 2, "wheel swipes and camera turns work together");
    input.up(6);
    input.up(5);
    check(!sink.cameraDown, "lifting the camera finger releases it");
}

static void checkAddonGeometry(const fs::path& path) {
    std::ifstream in(path);
    std::string line;
    while (std::getline(in, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        std::vector<std::string> fields;
        std::stringstream split(line);
        for (std::string field; std::getline(split, field, '\t');) fields.push_back(field);
        if (fields.size() < 8) continue;
        float rootWidth = std::stof(fields[0]), rootHeight = std::stof(fields[1]);
        float x = std::stof(fields[2]), y = std::stof(fields[3]), w = std::stof(fields[4]), h = std::stof(fields[5]);
        float controls = TouchLayout::controlScale(std::stof(fields[7]));
        const std::string& kind = fields[6];
        for (float density : {1.f, 1.5f, 2.75f, 4.f}) {
            for (bool letterboxed : {false, true}) {
                float height = 1080, width = letterboxed ? 2340 : height * rootWidth / rootHeight, inset = height * .035f;
                Bounds viewport = TouchLayout::viewport(width, height, rootWidth, rootHeight, !letterboxed);
                TouchLayout native(width, height, density, inset, inset, inset, inset, viewport, false, controls);
                float left = viewport.left + x / rootWidth * viewport.width(), right = left + w / rootWidth * viewport.width();
                float top = viewport.bottom - (y + h) / rootHeight * viewport.height(), bottom = top + h / rootHeight * viewport.height();
                for (auto& button : native.buttons)
                    if (button)
                        check(right <= button->left + .1f || button->right <= left + .1f || bottom <= button->top + .1f || button->bottom <= top + .1f,
                              "actual Lua " + kind + " geometry stays clear of native control hit regions");
                float closestX = std::max(left, std::min(right, native.stickX)), closestY = std::max(top, std::min(bottom, native.stickY));
                check(std::hypot(closestX - native.stickX, closestY - native.stickY) >= native.radius * 1.2f - .1f,
                      "actual Lua " + kind + " geometry stays clear of the entire stick hit region");
                if (kind == "wheel") {
                    Wheel wheel(viewport, rootWidth / rootHeight, controls, NAN, NAN);
                    for (float fx : {.01f, .5f, .99f}) for (float fy : {.01f, .5f, .99f})
                        check(wheel.contains(left + (right - left) * fx, top + (bottom - top) * fy), "actual Lua wheel geometry lies inside the native wheel");
                }
                if (kind == "chat-size") {
                    TestSink sink;
                    TouchInput input(sink, 8);
                    float centerX = (left + right) / 2, centerY = (top + bottom) / 2;
                    float guestX = (centerX - viewport.left) / viewport.width() * rootWidth;
                    float guestY = (centerY - viewport.top) / viewport.height() * rootHeight;
                    Zone zone = TouchInput::isCameraArea(guestX, guestY, rootWidth, rootHeight) ? Zone::CAMERA : Zone::UI;
                    input.down(0, zone, centerX, centerY, 0);
                    input.up(0);
                    check(sink.clicks == 1 && !sink.cameraDown, "the chat expand target receives a tap in Play");
                }
                bool control = kind == "action" || kind == "pager" || kind == "class" || kind == "party";
                if (control)
                    for (float fx : {.01f, .5f, .99f}) for (float fy : {.01f, .5f, .99f}) {
                        float sampleX = (left + (right - left) * fx - viewport.left) / viewport.width() * rootWidth;
                        float sampleY = (top + (bottom - top) * fy - viewport.top) / viewport.height() * rootHeight;
                        check(!TouchInput::isCameraArea(sampleX, sampleY, rootWidth, rootHeight),
                              "actual Lua " + kind + " geometry stays outside the camera area");
                    }
            }
        }
    }
}

static std::string read(const fs::path& path) {
    std::ifstream in(path, std::ios::binary);
    std::ostringstream out;
    out << in.rdbuf();
    return out.str();
}

static bool contains(const std::string& text, const std::string& part) { return text.find(part) != std::string::npos; }

static void prepare(const fs::path& root, bool enabled, float scale = 1.5f, float wheelX = -1, float wheelY = -1, long long launch = 0) {
    AddonOptions options;
    options.enabled = enabled;
    options.scale = scale;
    options.wheelX = wheelX;
    options.wheelY = wheelY;
    options.launch = launch;
    AddonSetup::prepare(root, options, 11509, "-- fixture\n");
}

static void checkAddonSetup() {
    fs::path root = fs::temp_directory_path() / ("wehavephones-touch-fixture-" + std::to_string(std::rand()));
    fs::create_directories(root);
    prepare(root, false);
    check(!fs::exists(root / "Interface"), "default off leaves install untouched");
    fs::path addons = root / "Interface" / "AddOns";
    for (const char* name : {"ConsolePort", "ConsolePort_Bar", "ConsolePort_Cursor.disabled", "WeHavePhonesControllerSetup", "UserAddon"})
        fs::create_directories(addons / name);
    fs::path config = root / "WTF" / "Config.wtf";
    fs::create_directories(config.parent_path());
    { std::ofstream(config, std::ios::binary) << "SET portal \"us\"\r\nSET InputDeviceInterfaceStyle \"1\"\r\n"; }
    prepare(root, true);
    std::string touchConfig = read(config);
    check(contains(touchConfig, "SET GamePadEnable \"0\"\r\n") && contains(touchConfig, "SET InputDeviceInterfaceStyle \"0\"\r\n")
              && !contains(touchConfig, "InputDeviceInterfaceStyle \"1\"") && contains(touchConfig, "SET portal \"us\""),
          "touch starts the game with the controller and gamepad UI off");
    check(fs::is_directory(addons / "ConsolePort.disabled") && !fs::exists(addons / "ConsolePort"), "touch disables core");
    check(fs::is_directory(addons / "ConsolePort_Bar.disabled"), "touch disables suite");
    check(fs::is_directory(addons / "WeHavePhonesControllerSetup.disabled"), "touch disables controller setup");
    check(fs::is_directory(addons / "UserAddon"), "unrelated addons preserved");
    fs::path mode = addons / "WeHavePhonesTouch" / "Mode.lua";
    check(contains(read(mode), "true"), "generated addon enabled");
    check(contains(read(mode), "addon.scale = 1.50"), "the app-wide interface size reaches the addon");
    check(contains(read(addons / "WeHavePhonesTouch" / "Touch.lua"), "-- fixture"), "the touch script is installed");
    prepare(root, true, 1.75f);
    check(contains(read(mode), "addon.scale = 1.75"), "a chosen interface size is written for the next login");
    for (float size : AddonSetup::SCALES) {
        prepare(root, true, size);
        char expected[64];
        std::snprintf(expected, sizeof expected, "addon.scale = %.2f\n", size);
        check(contains(read(mode), expected), "every offered interface size reaches the addon unchanged");
    }
    check(AddonSetup::SCALES[0] == .75f && sizeof(AddonSetup::SCALES) / sizeof(float) == 6, "the menu offers sizes from 75% to 175%");
    prepare(root, true, 3);
    check(contains(read(mode), "addon.scale = 1.50"), "unknown sizes fall back to the default");
    prepare(root, true, 1.5f, .48f, .62f, 1234);
    std::string positioned = read(mode);
    check(contains(positioned, "addon.wheelLaunch = 1234\n") && contains(positioned, "addon.wheelX = 0.48\n")
              && contains(positioned, "addon.wheelY = 0.62\n"),
          "a new launch sends the saved wheel position");
    prepare(root, true);
    check(!contains(read(mode), "addon.wheelX"), "the default wheel position clears any previous override");
    check(contains(read(mode), "addon.density = 0.0\n"), "the addon learns the overlay's default density, for the wheel size");
    check(contains(read(mode), "addon.fullControlScale = true\n"), "the addon's controls follow the interface size one to one, as the overlay's");
    check(TouchLayout::controlScale(.75f, true) == .5f && TouchLayout::controlScale(1.5f, true) == 1
              && TouchLayout::controlScale(.75f) == .75f,
          "tablet controls follow the interface size one to one, phone controls half as much");
    {
        AddonOptions options;
        options.density = 1.5f;
        check(contains(AddonSetup::modeLua(options), "addon.density = 1.5\n"), "a density set by hand reaches the addon");
    }
    check(read(config) == touchConfig, "repeated touch launches keep the first saved controller settings");
    prepare(root, false);
    check(fs::is_directory(addons / "ConsolePort") && fs::is_directory(addons / "ConsolePort_Bar"), "opt-out restores owned folders");
    std::string restored = read(config);
    check(contains(restored, "SET InputDeviceInterfaceStyle \"1\"") && !contains(restored, "GamePadEnable")
              && !fs::exists(root / "WTF" / ".wehavephones-touch-cvars"),
          "opt-out restores the gamepad UI and removes added settings");
    check(fs::is_directory(addons / "ConsolePort_Cursor.disabled"), "user-disabled module remains disabled");
    check(contains(read(mode), "false"), "addon stays to restore each character's settings");
    prepare(root, false);
    check(!fs::exists(root / "WTF" / ".wehavephones-touch-consoleport"), "repeated opt-out is safe");
    // The interface size the addon journaled comes back before the login screen, as touch turns off.
    const std::string accountJournal =
        "\r\nWeHavePhonesTouchWheelLayout = {\r\n[\"launch\"] = 17,\r\n[\"x\"] = 0.83,\r\n}\r\n"
        "WeHavePhonesTouchAccount = {\r\n[\"rootScale\"] = 0.699999988079071,\r\n[\"playerCVars\"] = {\r\n},\r\n"
        "[\"cvars\"] = {\r\n[\"uiScale\"] = \"0.69999998807907\",\r\n[\"lootUnderMouse\"] = \"0\",\r\n"
        "[\"useUiScale\"] = \"0\",\r\n},\r\n[\"preferences\"] = {\r\n[\"lootUnderMouse\"] = \"0\",\r\n},\r\n}\r\n";
    const std::string touchSize = "SET portal \"us\"\r\nSET useUiScale \"1\"\r\nSET uiScale \"1\"\r\n";
    std::string sized = AddonSetup::restoreSizeCvars(touchSize, accountJournal);
    check(contains(sized, "SET uiScale \"0.69999998807907\"\r\n") && contains(sized, "SET useUiScale \"0\"\r\n")
              && contains(sized, "SET portal \"us\"") && !contains(sized, "lootUnderMouse"),
          "only the journaled interface size returns to Config.wtf");
    check(AddonSetup::restoreSizeCvars("SET uiScale \"0.8\"\r\nSET useUiScale \"1\"\r\n", accountJournal)
              == "SET uiScale \"0.8\"\r\nSET useUiScale \"0\"\r\n",
          "a size the player chose since stays");
    std::string chosen = accountJournal;
    const std::string emptyPlayer = "[\"playerCVars\"] = {\r\n},";
    chosen.replace(chosen.find(emptyPlayer), emptyPlayer.size(),"[\"playerCVars\"] = {\r\n[\"uiScale\"] = true,\r\n},");
    check(!contains(AddonSetup::restoreSizeCvars(touchSize, chosen), "0.69999998807907")
              && contains(AddonSetup::restoreSizeCvars(touchSize, chosen), "SET useUiScale \"0\""),
          "a size the player chose during touch mode stays");
    check(AddonSetup::restoreSizeCvars(touchSize, "WeHavePhonesTouchAccount = {\r\n[\"cvars\"] = {\r\n},\r\n}\r\n") == touchSize
              && AddonSetup::restoreSizeCvars(touchSize, "") == touchSize,
          "without a journal Config.wtf stays");
    {
        fs::path saved = root / "WTF" / "Account" / "ACCOUNT" / "SavedVariables" / "WeHavePhonesTouch.lua";
        fs::create_directories(saved.parent_path());
        { std::ofstream(saved, std::ios::binary) << accountJournal; }
        prepare(root, true);
        { std::ofstream(config, std::ios::app | std::ios::binary) << "SET useUiScale \"1\"\r\nSET uiScale \"1\"\r\n"; }
        prepare(root, false);
        std::string after = read(config);
        check(contains(after, "SET uiScale \"0.69999998807907\"") && contains(after, "SET useUiScale \"0\"")
                  && contains(after, "SET InputDeviceInterfaceStyle \"1\""),
              "turning touch off puts the interface size back for the login screen");
        fs::remove_all(root / "WTF" / "Account");
    }
    fs::create_directories(addons / "ConsolePort.disabled");
    bool refused = false;
    try {
        prepare(root, true);
    } catch (const std::exception&) {
        refused = true;
    }
    check(refused && fs::is_directory(addons / "ConsolePort"), "conflicts never overwrite an existing folder");
    std::error_code error;
    fs::remove_all(root, error);

    check(AddonSetup::interfaceFromVersion("11.2.0.62213") == 110200, "retail versions map to their interface number");
    check(AddonSetup::interfaceFromVersion("1.15.7.61582") == 11507, "classic era versions map to their interface number");
    check(AddonSetup::normalizeScale(1.1f) == 1.1f && AddonSetup::normalizeScale(.8f) == AddonSetup::DEFAULT_SCALE,
          "only offered sizes survive normalization");
    std::string value, two = "2";
    std::string edited = AddonSetup::setCvar("SET a \"1\"\r\n", "b", &two);
    check(AddonSetup::cvarValue(edited, "b", value) && value == "2" && AddonSetup::cvarValue(edited, "a", value) && value == "1",
          "CVars are added beside existing ones");
    edited = AddonSetup::setCvar(edited, "a", nullptr);
    check(!AddonSetup::cvarValue(edited, "a", value), "CVars can be removed");
}

int main(int argc, char** argv) {
    checkGestures();
    checkAutoRunAndFeedback();
    checkLayouts();
    checkMovedBounds();
    checkWheel();
    if (argc > 1) checkAddonGeometry(argv[1]);
    checkAddonSetup();
    std::printf("TouchSelfTest PASS (%d checks)\n", checks);
    return 0;
}
