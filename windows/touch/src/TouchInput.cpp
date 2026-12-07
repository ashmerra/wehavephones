#include "TouchInput.h"
#include "TouchLayout.h"

#include <algorithm>
#include <cmath>
#include <cstring>

namespace touch {

static const float PI_F = 3.14159265358979f;

const char* KeyName(Key key) {
    static const char* names[] = {"FORWARD", "BACK", "LEFT", "RIGHT", "JUMP", "TARGET", "INTERACT", "BAGS", "MAP", "ESCAPE",
                                  "BAR", "MORE", "CORPSE", "PLAY", "MENUS", "HANDLE", "KEYBOARD", "INSPECT", "AUTORUN",
                                  "RING_NEXT", "RING_PREV"};
    return names[(int)key];
}

const char* ZoneName(Zone zone) {
    static const char* names[] = {"STICK", "CAMERA", "UI", "JUMP", "TARGET", "INTERACT", "BAGS", "MAP", "ESCAPE", "BAR",
                                  "MORE", "PLAY", "MENUS", "HANDLE", "KEYBOARD", "INSPECT", "WHEEL"};
    return names[(int)zone];
}

void TouchInput::setWheel(float x, float y, float minimum, float aspect) {
    wheelX = x;
    wheelY = y;
    wheelMin = minimum;
    wheelAspect = aspect;
}

double TouchInput::wheelDistance(float x, float y) const {
    return std::hypot((x - wheelX) / wheelAspect, y - wheelY);
}

float TouchInput::wheelAngle(float x, float y) const {
    return (float)(std::atan2(wheelY - y, (x - wheelX) / wheelAspect) * 180.0 / PI_F);
}

std::vector<std::vector<float>> TouchInput::cameraRects(float width, float height) {
    float layoutWidth = std::min(width * .80f, height * 16 / 9);
    float left = (width - layoutWidth) / 2 / width, scale = layoutWidth / width;
    std::vector<std::vector<float>> rects;
    if (TouchLayout::isCompact(width / height)) {
        // The 4x3 action grid leaves a tall camera strip beside it.
        rects = {{.38f, .31f, .90f, width / height < 1.25f ? .45f : .50f}, {.32f, .52f, .54f, .72f}};
    } else rects = {{.38f, .31f, .66f, .72f}, {.66f, .31f, .90f, .60f}};
    for (auto& rect : rects) {
        rect[0] = left + rect[0] * scale;
        rect[2] = left + rect[2] * scale;
    }
    return rects;
}

bool TouchInput::isCameraArea(float x, float y, float width, float height) {
    float fx = x / width, fy = y / height;
    for (auto& rect : cameraRects(width, height)) {
        if (fx > rect[0] && fx < rect[2] && fy > rect[1] && fy < rect[3]) return true;
    }
    return false;
}

TouchInput::Finger* TouchInput::finger(int id) {
    auto it = fingers.find(id);
    return it == fingers.end() ? nullptr : &it->second;
}

void TouchInput::down(int id, Zone zone, float x, float y, long long now) {
    if (fingers.count(id)) return;
    if (uiMode && zone == Zone::CAMERA) zone = Zone::UI;
    // A second thumb in the stick must never click or drag the game underneath it.
    if (zone == Zone::STICK && stick != -1) {
        Finger ignored(zone, x, y, now);
        ignored.consumed = true;
        fingers.emplace(id, ignored);
        return;
    }
    Finger& added = fingers.emplace(id, Finger(zone, x, y, now)).first->second;
    if (zone == Zone::WHEEL) added.angle = wheelAngle(x, y);
    if (inspectMode && (zone == Zone::UI || zone == Zone::CAMERA)) {
        added.consumed = true;
        setCamera(false);
        sink.hover(x, y);
        return;
    }
    if (drag_ != -1 && (zone == Zone::UI || zone == Zone::CAMERA)) added.consumed = true;
    if (zone == Zone::STICK) stick = id;
    else if (zone == Zone::CAMERA && camera_ == -1) camera_ = id;
    // Pair only fingers in the same gesture area. A spell tap must stay independent
    // from the camera finger during three-finger movement/camera/casting.
    if (multiA == -1 && drag_ == -1 && (zone == Zone::CAMERA || zone == Zone::UI)) {
        for (auto& entry : fingers) {
            Finger& other = entry.second;
            if (entry.first == id || other.zone != zone || other.consumed) continue;
            multiA = entry.first;
            multiB = id;
            multiDistance = (float)std::hypot(other.x - x, other.y - y);
            multiY = (other.y + y) / 2;
            multiMode = 0;
            other.consumed = fingers.at(id).consumed = true;
            setCamera(false);
            break;
        }
    }
    refreshKeys();
}

void TouchInput::advanceTime(long long now) {
    if (runTargetSince >= 0) runArmed = now - runTargetSince >= RUN_LOCK_HOLD_MS;
    if (drag_ != -1 || multiA != -1) return;
    for (auto& entry : fingers) {
        Finger& f = entry.second;
        if (f.zone == Zone::TARGET && !f.dragged && !f.consumed && now - f.downAt >= HOLD_MS) {
            f.consumed = true;
            setCamera(false);
            pulse(Key::CORPSE);
        } else if ((f.zone == Zone::UI || f.zone == Zone::CAMERA || f.zone == Zone::WHEEL) && !f.dragged
                   && !f.consumed && !f.held && now - f.downAt >= HOLD_MS) {
            // Unlike the Android original: in Menus, a touch player often rests on an item
            // before dragging it. Right-clicking at the hold used or equipped the item and left
            // nothing to drag. Wait for the finger to lift in place, or drag once it moves.
            if (uiMode && f.zone == Zone::UI) {
                f.held = true;
                continue;
            }
            f.consumed = true;
            setCamera(false);
            sink.contextClick(f.x, f.y);
        }
    }
}

bool TouchInput::pendingHold(long long now, long long delay, Hold& out) const {
    if (drag_ != -1 || multiA != -1) return false;
    bool found = false;
    for (auto& entry : fingers) {
        const Finger& f = entry.second;
        bool holdable = f.zone == Zone::TARGET || f.zone == Zone::UI || f.zone == Zone::CAMERA || f.zone == Zone::WHEEL;
        if (!holdable || f.dragged || f.consumed || f.held || now - f.downAt < delay) continue;
        float progress = std::min(1.0f, (now - f.downAt) / (float)HOLD_MS);
        if (!found || progress > out.progress) out = Hold{f.zone, f.x, f.y, progress};
        found = true;
    }
    return found;
}

bool TouchInput::isPressed(Zone zone) const {
    for (auto& entry : fingers) if (entry.second.zone == zone && !entry.second.consumed && !entry.second.dragged) return true;
    return false;
}

void TouchInput::updateMultiPosition(int id, float x, float y) {
    if (id != multiA && id != multiB) return;
    Finger* f = finger(id);
    if (f) { f->x = x; f->y = y; }
}

void TouchInput::move(int id, float x, float y, float stickX, float stickY, float radius, long long now) {
    Finger* f = finger(id);
    if (!f) return;
    float dx = x - f->x, dy = y - f->y;
    f->x = x;
    f->y = y;
    if (std::hypot(x - f->startX, y - f->startY) > slop) f->dragged = true;
    if (id == multiA || id == multiB) {
        Finger* a = finger(multiA);
        Finger* b = finger(multiB);
        if (!a || !b) return;
        float distance = (float)std::hypot(a->x - b->x, a->y - b->y);
        float centerY = (a->y + b->y) / 2;
        if (multiMode == 0) {
            if (std::fabs(distance - multiDistance) > slop * 3) multiMode = 1;
            else if (std::fabs(centerY - multiY) > slop * 3) multiMode = 2;
        }
        float delta = multiMode == 1 ? distance - multiDistance : centerY - multiY;
        int clicks = multiMode == 0 ? 0 : (int)(delta / (slop * 4));
        if (clicks != 0) {
            sink.scroll((a->x + b->x) / 2, centerY, std::max(-4, std::min(4, clicks)));
            if (multiMode == 1) multiDistance = distance;
            else multiY = centerY;
        }
        return;
    }
    if (id == stick) {
        setKey(Key::LEFT, x - stickX < -radius * .24f);
        setKey(Key::RIGHT, x - stickX > radius * .24f);
        setKey(Key::FORWARD, y - stickY < -radius * .24f);
        setKey(Key::BACK, y - stickY > radius * .24f);
        runReach = y - stickY < -radius * .9f && std::fabs(x - stickX) < radius;
        bool onTarget = std::hypot(x - stickX, y - (stickY - radius * RUN_LOCK_OFFSET)) <= radius * RUN_LOCK_RADIUS;
        if (!onTarget) runTargetSince = -1;
        else if (runTargetSince < 0) runTargetSince = now;
        runArmed = onTarget && now - runTargetSince >= RUN_LOCK_HOLD_MS;
    } else if (f->zone == Zone::WHEEL) {
        // A swipe around the hub changes ring. It never clicks, drags or turns the camera.
        // A finger whose hold already fired stays on its slot.
        if (!f->dragged || f->stepped || (f->consumed && !f->swiping)) return;
        if (wheelDistance(x, y) < wheelMin) return;
        float angle = wheelAngle(x, y);
        if (!f->swiping) {
            f->swiping = f->consumed = true;
            // A swipe that starts on the hub counts from where it leaves the hub.
            if (wheelDistance(f->startX, f->startY) < wheelMin) f->angle = angle;
        }
        float delta = f->angle - angle;
        if (delta > 180) delta -= 360;
        if (delta < -180) delta += 360;
        if (std::fabs(delta) >= RING_STEP) {
            f->stepped = true;
            pulse(delta > 0 ? Key::RING_NEXT : Key::RING_PREV);
        }
    } else if (inspectMode && f->zone == Zone::UI) sink.hover(x, y);
    else if (f->consumed) return;
    else if (id == camera_ && f->dragged && (dx != 0 || dy != 0)) {
        setCamera(true);
        sink.moveCamera(dx, dy);
    } else if (!uiMode && f->zone == Zone::UI && f->dragged) {
        // Play has no UI drags. Every Play drag turns the camera and the character together,
        // as the camera area does.
        if (camera_ == -1) camera_ = id;
        if (camera_ == id && (dx != 0 || dy != 0)) {
            setCamera(true);
            sink.moveCamera(dx, dy);
        }
    } else if (f->zone == Zone::UI && f->dragged) {
        if (drag_ == -1) {
            drag_ = id;
            setCamera(false);
            sink.drag(f->startX, f->startY, true);
        }
        if (drag_ == id) sink.hover(x, y);
    }
}

void TouchInput::up(int id) {
    auto it = fingers.find(id);
    if (it == fingers.end()) return;
    Finger f = it->second;
    fingers.erase(it);
    if (id == multiA || id == multiB) multiA = multiB = -1;
    if (id == drag_) {
        sink.drag(f.x, f.y, false);
        drag_ = -1;
    }
    if (id == stick) {
        stick = -1;
        setKey(Key::FORWARD, false);
        setKey(Key::BACK, false);
        setKey(Key::LEFT, false);
        setKey(Key::RIGHT, false);
        // Like a sprint lock: release on the runner above the stick to keep running.
        if (runArmed) {
            pulse(Key::AUTORUN);
            autoRun = true;
        }
        runReach = runArmed = false;
        runTargetSince = -1;
    } else if (id == camera_) {
        camera_ = -1;
        setCamera(false);
    }
    if ((f.zone == Zone::UI || f.zone == Zone::CAMERA || f.zone == Zone::WHEEL) && !f.dragged && !f.consumed) {
        // WoW captures the mouse during mouselook. Drop the grab before an absolute UI tap.
        setCamera(false);
        if (f.held) sink.contextClick(f.x, f.y);
        else sink.click(f.x, f.y);
    }
    if (!f.consumed && !f.dragged) {
        if (f.zone == Zone::TARGET) pulse(Key::TARGET);
        if (f.zone == Zone::MORE) pulse(Key::MORE);
        if (f.zone == Zone::PLAY) pulse(Key::PLAY);
        if (f.zone == Zone::MENUS) pulse(Key::MENUS);
        if (f.zone == Zone::KEYBOARD) pulse(Key::KEYBOARD);
        if (f.zone == Zone::INSPECT) pulse(Key::INSPECT);
        // The handle can be dragged aside. Only a still press expands it.
        if (f.zone == Zone::HANDLE) pulse(Key::HANDLE);
    }
    refreshKeys();
}

void TouchInput::refreshKeys() {
    for (int i = (int)Key::JUMP; i < (int)Key::COUNT; i++) {
        Key key = (Key)i;
        // Target is a tap or hold action. Never cycle a living enemy before a corpse hold.
        if (key == Key::TARGET || key == Key::CORPSE || key == Key::MORE || key == Key::PLAY || key == Key::MENUS
            || key == Key::HANDLE || key == Key::KEYBOARD || key == Key::INSPECT || key == Key::AUTORUN
            || key == Key::RING_NEXT || key == Key::RING_PREV) continue;
        bool held = false;
        for (auto& entry : fingers) if (std::strcmp(ZoneName(entry.second.zone), KeyName(key)) == 0) held = true;
        setKey(key, held);
    }
}

void TouchInput::pulse(Key key) {
    sink.key(key, true);
    sink.key(key, false);
}

void TouchInput::setKey(Key key, bool down) {
    if (keys[(int)key] == down) return;
    keys[(int)key] = down;
    // WoW stops auto run on forward or backward movement, never on strafing.
    if (down && (key == Key::FORWARD || key == Key::BACK)) autoRun = false;
    sink.key(key, down);
}

void TouchInput::setCamera(bool down) {
    if (cameraDown == down) return;
    cameraDown = down;
    sink.camera(down);
}

void TouchInput::cancel() {
    if (drag_ != -1) {
        Finger* f = finger(drag_);
        if (f) sink.drag(f->x, f->y, false);
    }
    fingers.clear();
    stick = camera_ = drag_ = multiA = multiB = -1;
    runReach = runArmed = false;
    runTargetSince = -1;
    setCamera(false);
    for (int i = 0; i < (int)Key::COUNT; i++) setKey((Key)i, false);
}

}  // namespace touch
