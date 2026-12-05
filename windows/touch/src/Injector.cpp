#include "Injector.h"
#include "Trace.h"

#include <algorithm>
#include <cmath>
#include <vector>

namespace touch {

/** Marks input this app sends, so the overlay can tell it from a real mouse. */
static const ULONG_PTR SIGNATURE = 0x57485054;  // "WHPT"

static bool extended(WORD vk) {
    switch (vk) {
        case VK_INSERT: case VK_DELETE: case VK_HOME: case VK_END: case VK_PRIOR: case VK_NEXT:
        case VK_LEFT: case VK_RIGHT: case VK_UP: case VK_DOWN: case VK_RCONTROL: case VK_RMENU:
            return true;
        default:
            return false;
    }
}

bool Injector::send(INPUT* inputs, UINT count) {
    if (allowed && !allowed()) {
        if (tracing()) {
            wchar_t name[128] = L"";
            HWND front = GetForegroundWindow();
            GetClassNameW(front, name, 128);
            char narrow[128];
            WideCharToMultiByte(CP_UTF8, 0, name, -1, narrow, sizeof narrow, nullptr, nullptr);
            trace("input blocked: the game is not in front (front: %p %s)", (void*)front, narrow);
        }
        return false;
    }
    for (UINT i = 0; i < count; i++) {
        if (inputs[i].type == INPUT_MOUSE) inputs[i].mi.dwExtraInfo = SIGNATURE;
        else if (inputs[i].type == INPUT_KEYBOARD) inputs[i].ki.dwExtraInfo = SIGNATURE;
    }
    UINT sent = SendInput(count, inputs, sizeof(INPUT));
    if (sent != count) trace("SendInput sent %u of %u (%lu)", sent, count, GetLastError());
    return sent == count;
}

static INPUT keyInput(WORD vk, bool down) {
    INPUT input{};
    input.type = INPUT_KEYBOARD;
    input.ki.wVk = vk;
    // The scan code of this key in the current layout, so games that read scan codes see the same key.
    input.ki.wScan = (WORD)(MapVirtualKeyW(vk, MAPVK_VK_TO_VSC) & 0xFF);
    input.ki.dwFlags = (down ? 0 : KEYEVENTF_KEYUP) | (extended(vk) ? KEYEVENTF_EXTENDEDKEY : 0);
    return input;
}

void Injector::keyDown(WORD vk) {
    INPUT input = keyInput(vk, true);
    if (send(&input, 1)) heldKeys.insert(vk);
}

void Injector::keyUp(WORD vk) {
    // A release always goes out for a key we pressed, even if the game lost focus meanwhile.
    bool held = heldKeys.erase(vk) > 0;
    INPUT input = keyInput(vk, false);
    if (held) {
        input.ki.dwExtraInfo = SIGNATURE;
        SendInput(1, &input, sizeof(INPUT));
    } else send(&input, 1);
}

void Injector::tap(WORD vk) {
    keyDown(vk);
    keyUp(vk);
}

void Injector::chord(WORD modifier, WORD key) {
    keyDown(modifier);
    tap(key);
    keyUp(modifier);
}

void Injector::chord(WORD first, WORD second, WORD key) {
    keyDown(first);
    keyDown(second);
    tap(key);
    keyUp(second);
    keyUp(first);
}

void Injector::moveTo(int x, int y) {
    if (allowed && !allowed()) return;
    SetCursorPos(x, y);
}

void Injector::moveToQueued(int x, int y) {
    int left = GetSystemMetrics(SM_XVIRTUALSCREEN), top = GetSystemMetrics(SM_YVIRTUALSCREEN);
    int width = std::max(2, GetSystemMetrics(SM_CXVIRTUALSCREEN)), height = std::max(2, GetSystemMetrics(SM_CYVIRTUALSCREEN));
    INPUT input{};
    input.type = INPUT_MOUSE;
    // Absolute coordinates run from 0 to 65535 across the virtual desktop.
    input.mi.dx = (LONG)std::lround((x - left) * 65535.0 / (width - 1));
    input.mi.dy = (LONG)std::lround((y - top) * 65535.0 / (height - 1));
    input.mi.dwFlags = MOUSEEVENTF_MOVE | MOUSEEVENTF_ABSOLUTE | MOUSEEVENTF_VIRTUALDESK;
    send(&input, 1);
}

void Injector::moveBy(float dx, float dy) {
    long ix, iy;
    if (takeMove(dx, dy, ix, iy)) moveRelative(ix, iy);
}

bool Injector::takeMove(float dx, float dy, long& ix, long& iy) {
    carryX += dx;
    carryY += dy;
    ix = std::lround(carryX);
    iy = std::lround(carryY);
    if (ix == 0 && iy == 0) return false;
    carryX -= ix;
    carryY -= iy;
    return true;
}

void Injector::moveRelative(long dx, long dy) {
    INPUT input{};
    input.type = INPUT_MOUSE;
    input.mi.dx = dx;
    input.mi.dy = dy;
    input.mi.dwFlags = MOUSEEVENTF_MOVE;
    send(&input, 1);
}

void Injector::button(int which, bool down) {
    INPUT input{};
    input.type = INPUT_MOUSE;
    input.mi.dwFlags = which == 0 ? (down ? MOUSEEVENTF_LEFTDOWN : MOUSEEVENTF_LEFTUP)
                                  : (down ? MOUSEEVENTF_RIGHTDOWN : MOUSEEVENTF_RIGHTUP);
    if (down) {
        if (send(&input, 1)) heldButtons[which] = true;
    } else if (heldButtons[which]) {
        heldButtons[which] = false;
        input.mi.dwExtraInfo = SIGNATURE;
        SendInput(1, &input, sizeof(INPUT));
    }
}

void Injector::wheel(int clicks) {
    INPUT input{};
    input.type = INPUT_MOUSE;
    input.mi.dwFlags = MOUSEEVENTF_WHEEL;
    input.mi.mouseData = (DWORD)(clicks * WHEEL_DELTA);
    send(&input, 1);
}

void Injector::setSteadyMotion(bool steady) {
    if (steady && !accelerationOff) {
        int mouse[3];
        if (!SystemParametersInfoW(SPI_GETMOUSE, 0, mouse, 0) || !mouse[2]) return;
        int off[3] = {0, 0, 0};
        // No SPIF_UPDATEINIFILE: the setting is never written to the user's profile.
        if (SystemParametersInfoW(SPI_SETMOUSE, 0, off, 0)) {
            std::copy(mouse, mouse + 3, savedMouse);
            accelerationOff = true;
        }
    } else if (!steady && accelerationOff) {
        SystemParametersInfoW(SPI_SETMOUSE, 0, savedMouse, 0);
        accelerationOff = false;
    }
}

void Injector::releaseAll() {
    setSteadyMotion(false);
    for (int i = 0; i < 2; i++) if (heldButtons[i]) button(i, false);
    std::vector<WORD> keys(heldKeys.begin(), heldKeys.end());
    for (WORD vk : keys) keyUp(vk);
    carryX = carryY = 0;
}

}  // namespace touch
