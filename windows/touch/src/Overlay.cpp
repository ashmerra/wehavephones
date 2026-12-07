#include "Overlay.h"
#include "AddonSetup.h"
#include "Trace.h"

#include <initguid.h>
#include <propkey.h>
#include <propsys.h>
#include <shellapi.h>
#include <shobjidl.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <fstream>
#include <sstream>

#pragma comment(lib, "shell32.lib")
#pragma comment(lib, "ole32.lib")

namespace touch {

// The app's navy keys, blue primary keys and silver labels, kept translucent over the game.
static const uint32_t LIP = 0xCC06162D, KEY_TOP = 0xD9173F6B, KEY_BOTTOM = 0xD90A2448, KEY_EDGE = 0xCC6FA6DB,
                      ACTIVE_TOP = 0xF22272BA, ACTIVE_BOTTOM = 0xF21059AF, ACTIVE_EDGE = 0xFF75BDF4,
                      SILVER_LIGHT = 0xFFEFF4F8, SILVER = 0xFFBAC7D6, BLUE_LIGHT = 0xFF2C91E5, WHITE = 0xFFFFFFFF,
                      SHADE = 0x9906162D, PANEL = 0xF20B2344;
/** The almost invisible layer over the game that takes every touch. */
static const uint32_t CATCHER = 0x01000000;
static const long long BANNER_MS = 3400, RIPPLE_MS = 260, PULSE_MS = 380, HOLD_DELAY_MS = 120;
static const long long TAPPED_FIELD_MS = 1500, POINTER_REST_MS = 120;
/** How long the wheel's move chord waits for WoW to see the pointer at the new hub. */
static const UINT WHEEL_CHORD_DELAY_MS = 80;
// A drag replayed with the mouse: one step a frame, so WoW sees the press, then the movement.
static const UINT DRAG_REPLAY_FRAME_MS = 20;
static const int DRAG_REPLAY_STEPS = 8;
/** How long the camera's first moves wait for WoW to start mouselook, a few game frames. */
static const long long MOUSELOOK_SETTLE_MS = 40;
/** The longest the camera waits for WoW to take the pointer before it sends the finger's movement. */
static const long long MOUSELOOK_START_TIMEOUT_MS = 250;
/** Game pixel inside the touch addon's pointer rest frame in the top-left corner. */
static const int POINTER_REST = 2;
static const int STICK = TouchLayout::COUNT, WHEEL_CONTROL = STICK + 1, EDIT_DONE = WHEEL_CONTROL + 1,
                 EDIT_RESET = WHEEL_CONTROL + 2;
static const UINT_PTR ANIMATION_TIMER = 1, HOLE_TIMER = 2, RENDER_TIMER = 3;

/**
 * A held right button would turn the camera too, but WoW treats a short right drag as a right
 * click on whatever stands under the pointer. The touch addon binds this key to WoW's own
 * mouselook instead, which turns the camera and the character together without a mouse button.
 */
static const WORD MOUSELOOK_KEY = VK_F12;

static const Zone ZONES[] = {Zone::ESCAPE, Zone::MAP, Zone::BAGS, Zone::MORE, Zone::TARGET, Zone::INTERACT, Zone::JUMP,
                             Zone::PLAY, Zone::MENUS, Zone::KEYBOARD, Zone::INSPECT, Zone::HANDLE};
static const Icon ICONS[] = {Icon::x, Icon::map_trifold, Icon::backpack, Icon::squares_four, Icon::crosshair,
                             Icon::hand_grabbing, Icon::arrow_fat_line_up, Icon::sword, Icon::cursor_click,
                             Icon::keyboard, Icon::magnifying_glass, Icon::flip_phone};
static const wchar_t* LABELS[] = {L"Esc", L"Map", L"Bags", L"Menu", L"Target", L"Use", L"Jump", L"Play", L"Menus",
                                  L"Keyboard", L"Inspect", L"Controls"};

static uint32_t withAlpha(uint32_t argb, int alpha) {
    return (argb & 0x00FFFFFF) | ((uint32_t)std::max(0, std::min(255, alpha)) << 24);
}

static const char* controlName(int control) {
    static const char* names[] = {"escape", "map", "bags", "more", "target", "interact", "jump", "play", "menus",
                                  "keyboard", "inspect", "handle", "stick"};
    return names[control];
}

static std::string positionKey(int control) { return std::string("position_") + controlName(control); }
static std::string hiddenKey(int control) { return std::string("hidden_") + controlName(control); }

// --- Menu catalog, as MobileTouchMenu --------------------------------------------------------

struct CategoryDef { const wchar_t* title; const wchar_t* hint; Icon icon; };
static const CategoryDef CATEGORIES[] = {
    {L"Windows", L"Opening a window switches to Menus for tapping, dragging and scrolling.", Icon::app_window},
    {L"Targeting", L"These use WoW's own bindings and work in combat. You can also tap unit frames.", Icon::crosshair},
    {L"Movement", L"Slide the stick up to the runner. Hold until it turns blue, then release to auto run.",
     Icon::person_simple_run},
    {L"Typing and items", L"Shift, Ctrl and Alt apply to the next tap, hold or drag, for example to split a stack.",
     Icon::keyboard},
    {L"Touch controls", L"Interface size applies to every character. Hold a hotbar slot to change its action.",
     Icon::sliders_horizontal},
};

struct ActionDef { Category category; Icon icon; const wchar_t* label; };
static const ActionDef ACTIONS[] = {
    {Category::WINDOWS, Icon::user, L"Character"},
    {Category::WINDOWS, Icon::book_open, L"Spellbook"},
    {Category::WINDOWS, Icon::tree_structure, L"Talents"},
    {Category::WINDOWS, Icon::scroll, L"Quest log"},
    {Category::WINDOWS, Icon::map_trifold, L"Map"},
    {Category::WINDOWS, Icon::backpack, L"Bags"},
    {Category::WINDOWS, Icon::users_three, L"Social"},
    {Category::WINDOWS, Icon::shield_chevron, L"Guild"},
    {Category::WINDOWS, Icon::chart_bar, L"Skills"},
    {Category::WINDOWS, Icon::handshake, L"Reputation"},
    {Category::WINDOWS, Icon::flag_banner, L"Honor"},
    {Category::WINDOWS, Icon::eye, L"Group finder"},
    {Category::WINDOWS, Icon::paw_print, L"Pet spells"},
    {Category::WINDOWS, Icon::terminal_window, L"Macros"},
    {Category::WINDOWS, Icon::gear_six, L"Game menu"},
    {Category::WINDOWS, Icon::lifebuoy, L"Help"},
    {Category::TARGETING, Icon::user_circle, L"Self"},
    {Category::TARGETING, Icon::users, L"Party 1"},
    {Category::TARGETING, Icon::users, L"Party 2"},
    {Category::TARGETING, Icon::users, L"Party 3"},
    {Category::TARGETING, Icon::users, L"Party 4"},
    {Category::TARGETING, Icon::heart, L"Next friend"},
    {Category::TARGETING, Icon::user_switch, L"Assist"},
    {Category::TARGETING, Icon::arrow_counter_clockwise, L"Previous enemy"},
    {Category::TARGETING, Icon::skull, L"Nearby corpse"},
    {Category::TARGETING, Icon::tag, L"Enemy nameplates"},
    {Category::MOVEMENT, Icon::person_simple_run, L"Auto run"},
    {Category::MOVEMENT, Icon::footprints, L"Follow target"},
    {Category::MOVEMENT, Icon::person_simple_walk, L"Walk or run"},
    {Category::MOVEMENT, Icon::armchair, L"Sit or stand"},
    {Category::MOVEMENT, Icon::arrow_fat_line_down, L"Dive key"},
    {Category::TYPING, Icon::chat_circle_text, L"Chat"},
    {Category::TYPING, Icon::arrow_bend_up_left, L"Reply"},
    {Category::TYPING, Icon::keyboard, L"Keyboard"},
    {Category::TYPING, Icon::magnifying_glass, L"Inspect"},
    {Category::TYPING, Icon::arrow_fat_up, L"Shift"},
    {Category::TYPING, Icon::control, L"Ctrl"},
    {Category::TYPING, Icon::option, L"Alt"},
    {Category::TYPING, Icon::prohibit, L"No modifier"},
    {Category::TOUCH, Icon::text_aa, L"75%"},
    {Category::TOUCH, Icon::text_aa, L"90%"},
    {Category::TOUCH, Icon::text_aa, L"110%"},
    {Category::TOUCH, Icon::text_aa, L"125%"},
    {Category::TOUCH, Icon::text_aa, L"150%"},
    {Category::TOUCH, Icon::text_aa, L"175%"},
    {Category::TOUCH, Icon::hand_grabbing, L"Move controls"},
    {Category::TOUCH, Icon::hand_pointing, L"Touch guide"},
    {Category::TOUCH, Icon::arrows_in_simple, L"Hide controls"},
    {Category::TOUCH, Icon::arrow_counter_clockwise, L"Undo hotbar edit"},
    {Category::TOUCH, Icon::stack, L"Next action page"},
    {Category::TOUCH, Icon::squares_four, L"Action wheel"},
};
static_assert(sizeof(ACTIONS) / sizeof(ACTIONS[0]) == (size_t)Action::COUNT, "every action has a tile");

// --- Window ----------------------------------------------------------------------------------

Overlay::Overlay(Config& config, Injector& injector) : config(config), injector(injector) {
    input = std::make_unique<TouchInput>(*this, touchSlop);
    bannerAt = -BANNER_MS;
    rippleAt = -RIPPLE_MS;
    pulseAt = -PULSE_MS;
    pointerPlacedAt = -TAPPED_FIELD_MS;
    hasWheelPosition = config.wheelPosition(wheelPositionX, wheelPositionY);
    for (int i = 0; i <= STICK; i++) {
        std::string key = positionKey(i);
        float x = config.getFloat(key + "_x", -1), y = config.getFloat(key + "_y", -1);
        if (x >= 0 && x <= 1 && y >= 0 && y <= 1) {
            positionSet[i] = true;
            positionX[i] = x;
            positionY[i] = y;
        }
        hidden[i] = TouchLayout::canHide(i) && config.getBool(hiddenKey(i), false);
    }
    for (int i = 0; i < TouchLayout::COUNT; i++) labels[i] = LABELS[i];
}

Overlay::~Overlay() {
    if (hwnd) DestroyWindow(hwnd);
}

bool Overlay::create(HINSTANCE instance) {
    if (!canvas.init()) return false;
    WNDCLASSW wc{};
    wc.lpfnWndProc = StaticProc;
    wc.hInstance = instance;
    wc.lpszClassName = L"WeHavePhonesTouchOverlay";
    wc.hCursor = LoadCursor(nullptr, IDC_ARROW);
    RegisterClassW(&wc);
    hwnd = CreateWindowExW(WS_EX_LAYERED | WS_EX_TOPMOST | WS_EX_NOACTIVATE | WS_EX_TOOLWINDOW, wc.lpszClassName,
                           L"WeHavePhones Touch", WS_POPUP, 0, 0, 1, 1, nullptr, nullptr, instance, this);
    if (!hwnd) return false;
    // No touch circles, press-and-hold squares or flicks: the controls draw their own feedback.
    BOOL off = FALSE;
    for (FEEDBACK_TYPE type : {FEEDBACK_TOUCH_CONTACTVISUALIZATION, FEEDBACK_TOUCH_TAP, FEEDBACK_TOUCH_DOUBLETAP,
                               FEEDBACK_TOUCH_PRESSANDHOLD, FEEDBACK_TOUCH_RIGHTTAP, FEEDBACK_GESTURE_PRESSANDTAP,
                               FEEDBACK_PEN_BARRELVISUALIZATION, FEEDBACK_PEN_TAP, FEEDBACK_PEN_DOUBLETAP,
                               FEEDBACK_PEN_PRESSANDHOLD, FEEDBACK_PEN_RIGHTTAP})
        SetWindowFeedbackSetting(hwnd, type, 0, sizeof(off), &off);
    // Swipes in from the screen edges belong to the game, not to Windows.
    ComPtr<IPropertyStore> store;
    if (SUCCEEDED(SHGetPropertyStoreForWindow(hwnd, IID_PPV_ARGS(store.GetAddressOf())))) {
        PROPVARIANT value{};
        value.vt = VT_BOOL;
        value.boolVal = VARIANT_TRUE;
        store->SetValue(PKEY_EdgeGesture_DisableTouchWhenFullscreen, value);
    }
    return true;
}

LRESULT CALLBACK Overlay::StaticProc(HWND hwnd, UINT message, WPARAM wParam, LPARAM lParam) {
    if (message == WM_NCCREATE) {
        auto self = static_cast<Overlay*>(reinterpret_cast<CREATESTRUCTW*>(lParam)->lpCreateParams);
        SetWindowLongPtrW(hwnd, GWLP_USERDATA, reinterpret_cast<LONG_PTR>(self));
        self->hwnd = hwnd;
    }
    auto self = reinterpret_cast<Overlay*>(GetWindowLongPtrW(hwnd, GWLP_USERDATA));
    return self ? self->proc(message, wParam, lParam) : DefWindowProcW(hwnd, message, wParam, lParam);
}

LRESULT Overlay::proc(UINT message, WPARAM wParam, LPARAM lParam) {
    switch (message) {
        case WM_POINTERDOWN:
        case WM_POINTERUPDATE:
        case WM_POINTERUP:
        case WM_POINTERCAPTURECHANGED: {
            POINTER_INPUT_TYPE type = PT_POINTER;
            GetPointerType(GET_POINTERID_WPARAM(wParam), &type);
            if (type == PT_TOUCH || type == PT_PEN) {
                pointer(message, wParam);
                return 0;
            }
            break;
        }
        case WM_POINTERACTIVATE: return PA_NOACTIVATE;
        case WM_MOUSEACTIVATE: return MA_NOACTIVATE;
        case WM_CLOSE: {
            // taskkill and other polite closers send this to the visible window. Destroying only
            // the overlay left the app running without controls. Close the whole app instead.
            HWND app = FindWindowW(L"WeHavePhonesTouchMessages", nullptr);
            if (app) PostMessageW(app, WM_CLOSE, 0, 0);
            return 0;
        }
        case 0x02CC:  // WM_TABLET_QUERYSYSTEMGESTURESTATUS: no press-and-hold or flicks
            return 0x00000001 | 0x00000008 | 0x00000010 | 0x00010000;
        case WM_MOUSEMOVE:
        case WM_LBUTTONDOWN:
        case WM_RBUTTONDOWN:
        case WM_MOUSEWHEEL:
            if (message != WM_MOUSEMOVE || dragHeld)
                trace("overlay got mouse 0x%X at %d,%d%s", message, (short)LOWORD(lParam), (short)HIWORD(lParam),
                      dragHeld ? " during a drag" : "");
            // A real mouse found the overlay instead of the hole. Move the hole under the cursor,
            // so the next mouse input reaches the game.
            syncHole();
            return 0;
        case WM_TIMER: {
            if (wParam == ANIMATION_TIMER) {
                KillTimer(hwnd, ANIMATION_TIMER);
                if (animAreas.empty()) invalidate();
                for (auto& area : animAreas) invalidateArea(area);
                return 0;
            }
            if (wParam == RENDER_TIMER) {
                // Timer messages come after pending touch input, so a frame draws the latest state
                // once instead of once per touch update.
                KillTimer(hwnd, RENDER_TIMER);
                renderPending = false;
                render();
                return 0;
            }
            if (wParam == HOLE_TIMER) {
                syncHole();
                return 0;
            }
            auto it = tasks.find(wParam);
            KillTimer(hwnd, wParam);
            if (it != tasks.end()) {
                auto run = std::move(it->second.run);
                tasks.erase(it);
                if (holdCheck == wParam) holdCheck = 0;
                if (restPointerTask == wParam) restPointerTask = 0;
                if (closeHoleTask == wParam) closeHoleTask = 0;
                if (wheelChordTask == wParam) wheelChordTask = 0;
                run();
            }
            return 0;
        }
    }
    return DefWindowProcW(hwnd, message, wParam, lParam);
}

UINT_PTR Overlay::schedule(UINT ms, std::function<void()> run) {
    UINT_PTR id = nextTask++;
    tasks[id] = Task{std::move(run)};
    SetTimer(hwnd, id, std::max<UINT>(USER_TIMER_MINIMUM, ms), nullptr);
    return id;
}

void Overlay::unschedule(UINT_PTR& id) {
    if (!id) return;
    KillTimer(hwnd, id);
    tasks.erase(id);
    id = 0;
}

long long Overlay::now() const { return (long long)GetTickCount64(); }

void Overlay::invalidate() {
    fullDirty = true;
    requestRender();
}

void Overlay::invalidateArea(const RectF& area) {
    if (area.isEmpty()) return;
    dirtyAreas.push_back(area);
    requestRender();
}

void Overlay::requestRender() {
    if (renderPending || !hwnd) return;
    renderPending = true;
    SetTimer(hwnd, RENDER_TIMER, USER_TIMER_MINIMUM, nullptr);
}

RectF Overlay::stickArea() const {
    // The ring, the knob reaching past it, and the auto-run target above.
    float reach = radius * 1.5f;
    return RectF(stickX - reach, stickY - radius * (TouchInput::RUN_LOCK_OFFSET + TouchInput::RUN_LOCK_RADIUS) - dp(6), stickX + reach,
                 stickY + reach);
}

unsigned Overlay::pressedMask() const {
    unsigned mask = 0;
    for (int i = 0; i < TouchLayout::COUNT; i++) if (input->isPressed(ZONES[i])) mask |= 1u << i;
    return mask;
}

void Overlay::invalidateTouchState() {
    for (int i = 0; i < TouchLayout::COUNT; i++) {
        if (buttons[i].isEmpty()) continue;
        RectF area = buttons[i];
        // Target carries its corpse badge and hold ring beyond its edges.
        float grow = i == TouchLayout::TARGET ? area.width() * .2f + dp(8) : dp(4);
        area.inset(-grow, -grow);
        invalidateArea(area);
    }
    if (!input->isUiMode() && !toolbarCollapsed) invalidateArea(stickArea());
    for (auto& area : animAreas) invalidateArea(area);
}

void Overlay::postInvalidateOnAnimation() { SetTimer(hwnd, ANIMATION_TIMER, 15, nullptr); }

POINT Overlay::toScreen(float x, float y) const {
    return POINT{client.left + (LONG)std::lround(x), client.top + (LONG)std::lround(y)};
}

void Overlay::syncHole() {
    if (!visible) return;
    POINT cursor;
    if (!GetCursorPos(&cursor)) return;
    // The overlay placed the cursor here and manages the hole itself.
    if (cursor.x == placedCursor.x && cursor.y == placedCursor.y && !mouselook) return;
    // A real mouse, or the game during mouselook, moved the cursor: let the mouse reach the game.
    placedCursor = cursor;
    surface.moveHole(hwnd, canvas, cursor.x - client.left, cursor.y - client.top);
}

void Overlay::placeCursor(int x, int y) {
    unschedule(closeHoleTask);
    x = std::max(0, std::min(canvas.width() - 1, x));
    y = std::max(0, std::min(canvas.height() - 1, y));
    // Open the hole under the new cursor position first, so the input that follows reaches the game.
    surface.moveHole(hwnd, canvas, x, y);
    placedCursor = POINT{client.left + x, client.top + y};
    injector.moveTo(placedCursor.x, placedCursor.y);
}

/**
 * Closes the hole once the game has taken the synthesized input. A finger that lands exactly
 * where the last tap was, such as a second tap on the same spell, then reaches the overlay
 * instead of falling through to the game as a plain Windows touch.
 */
void Overlay::closeHoleSoon() {
    unschedule(closeHoleTask);
    closeHoleTask = schedule(100, [this] {
        if (mouselook || dragHeld) return;
        surface.moveHole(hwnd, canvas, -10000, -10000);
    });
}

void Overlay::render() {
    if (!visible || !layout) return;
    int width = canvas.width(), height = canvas.height();
    std::vector<RECT> areas;
    if (!fullDirty) {
        // Whole pixels with a margin for antialiasing, merged where they overlap.
        for (auto& area : dirtyAreas) {
            RECT r{std::max(0L, (LONG)std::floor(area.left) - 2), std::max(0L, (LONG)std::floor(area.top) - 2),
                   std::min((LONG)width, (LONG)std::ceil(area.right) + 2), std::min((LONG)height, (LONG)std::ceil(area.bottom) + 2)};
            if (r.right <= r.left || r.bottom <= r.top) continue;
            for (bool merged = true; merged;) {
                merged = false;
                for (size_t i = 0; i < areas.size(); i++) {
                    RECT overlap;
                    if (!IntersectRect(&overlap, &areas[i], &r)) continue;
                    UnionRect(&r, &areas[i], &r);
                    areas.erase(areas.begin() + i);
                    merged = true;
                    break;
                }
            }
            areas.push_back(r);
        }
        long long pixels = 0;
        for (auto& r : areas) pixels += (long long)(r.right - r.left) * (r.bottom - r.top);
        if (pixels * 5 > (long long)width * height * 2) fullDirty = true;
    }
    bool full = fullDirty;
    fullDirty = false;
    dirtyAreas.clear();
    if (full) {
        animAreas.clear();
        if (!canvas.begin()) return;
        canvas.clear(CATCHER);
        onDraw();
        canvas.end();
        surface.present(hwnd, canvas, POINT{client.left, client.top});
        return;
    }
    if (areas.empty()) return;
    RECT bounds = areas[0];
    for (auto& r : areas) {
        // Every pass records the same animated areas.
        animAreas.clear();
        if (!canvas.begin(&r)) return;
        canvas.clear(CATCHER);
        onDraw();
        canvas.end();
        UnionRect(&bounds, &bounds, &r);
    }
    surface.presentArea(hwnd, canvas, bounds);
}

void Overlay::place(const RECT& area, bool show) {
    if (!show) {
        conceal();
        return;
    }
    bool moved = !EqualRect(&area, &client);
    bool wasVisible = visible;
    client = area;
    if (moved || !layout) {
        canvas.resize(client.right - client.left, client.bottom - client.top);
        surface.resetHole();
        cancelTouches();
        refreshLayout();
    }
    if (!wasVisible) {
        visible = true;
        ShowWindow(hwnd, SW_SHOWNOACTIVATE);
        SetWindowPos(hwnd, HWND_TOPMOST, client.left, client.top, client.right - client.left, client.bottom - client.top,
                     SWP_NOACTIVATE);
        SetTimer(hwnd, HOLE_TIMER, 50, nullptr);
        fullDirty = true;
        render();
        // No hole until the overlay places the cursor or a real mouse moves.
        GetCursorPos(&placedCursor);
        writeTestLayout();
    } else if (moved) {
        SetWindowPos(hwnd, HWND_TOPMOST, client.left, client.top, client.right - client.left, client.bottom - client.top,
                     SWP_NOACTIVATE);
        fullDirty = true;
        render();
    }
}

void Overlay::conceal() {
    if (!visible) return;
    cancelTouches();
    if (menuOpen) dismissMenu();
    visible = false;
    KillTimer(hwnd, HOLE_TIMER);
    ShowWindow(hwnd, SW_HIDE);
    writeTestLayout();
}

bool Overlay::snapshot(const std::wstring& path, int width, int height, const std::string& state) {
    if (!canvas.init() || !canvas.resize(width, height)) return false;
    client = RECT{0, 0, width, height};
    shownForGame = true;
    bool menus = state == "collapsed" || state == "menus" || state == "guide-menus";
    toolbarCollapsed = state == "collapsed";
    input->setUiMode(menus);
    refreshLayout();
    guide = state.rfind("guide", 0) == 0;
    if (state == "editor") {
        editing = true;
        applyPositions();
    }
    if (state == "menu") {
        menuCategory = Category::WINDOWS;
        menuOpen = true;
        layoutMenu();
    }
    if (state == "banner") modeBanner();
    if (!canvas.begin()) return false;
    canvas.clear(0);
    onDraw();
    canvas.end();
    // Composite over a stand-in scene: sky above, ground below.
    std::vector<uint32_t> out((size_t)width * height);
    const uint32_t* bits = canvas.pixels();
    for (int y = 0; y < height; y++) {
        float f = (float)y / height;
        int r = f < .55f ? 90 + (int)(60 * f) : 70, g = f < .55f ? 130 + (int)(60 * f) : 100, b = f < .55f ? 170 + (int)(50 * f) : 60;
        for (int x = 0; x < width; x++) {
            uint32_t p = bits[(size_t)y * width + x], a = p >> 24;
            auto mix = [&](int shift, int under) { return std::min<uint32_t>(255, ((p >> shift) & 0xFF) + under * (255 - a) / 255); };
            out[(size_t)y * width + x] = 0xFF000000 | (mix(16, r) << 16) | (mix(8, g) << 8) | mix(0, b);
        }
    }
    BITMAPFILEHEADER file{0x4D42};
    BITMAPINFOHEADER info{sizeof info, width, -height, 1, 32, BI_RGB};
    DWORD size = (DWORD)out.size() * 4;
    file.bfOffBits = sizeof file + sizeof info;
    file.bfSize = file.bfOffBits + size;
    std::ofstream stream(path, std::ios::binary);
    stream.write(reinterpret_cast<const char*>(&file), sizeof file);
    stream.write(reinterpret_cast<const char*>(&info), sizeof info);
    stream.write(reinterpret_cast<const char*>(out.data()), size);
    return (bool)stream;
}

// --- Touches ---------------------------------------------------------------------------------

void Overlay::pointer(UINT message, WPARAM wParam) {
    UINT32 id = GET_POINTERID_WPARAM(wParam);
    if (message == WM_POINTERCAPTURECHANGED) {
        trace("pointer %u capture changed%s", id, pointers.count((int)id) ? ": cancel" : "");
        if (pointers.count((int)id)) onTouchEvent(TouchAction::CANCEL, (int)id, 0, 0);
        return;
    }
    POINTER_INFO info{};
    if (!GetPointerInfo(id, &info)) {
        trace("pointer %u: no info (%lu)", id, GetLastError());
        return;
    }
    float x = (float)(info.ptPixelLocation.x - client.left), y = (float)(info.ptPixelLocation.y - client.top);
    trace("pointer %u %s flags=0x%X at %.0f,%.0f%s", id,
          message == WM_POINTERDOWN ? "down" : message == WM_POINTERUP ? "up" : "update", (unsigned)info.pointerFlags, x, y,
          pointers.count((int)id) ? "" : " (not ours)");
    bool contact = (info.pointerFlags & POINTER_FLAG_INCONTACT) != 0;
    if (message == WM_POINTERDOWN) {
        if (!contact || pointers.count((int)id)) return;
        bool first = pointers.empty();
        pointers.insert((int)id);
        onTouchEvent(first ? TouchAction::DOWN : TouchAction::POINTER_DOWN, (int)id, x, y);
    } else if (message == WM_POINTERUPDATE) {
        // A pen hovering in range is no touch.
        if (!pointers.count((int)id)) return;
        if (info.pointerFlags & POINTER_FLAG_CANCELED) {
            onTouchEvent(TouchAction::CANCEL, (int)id, x, y);
            return;
        }
        onTouchEvent(TouchAction::MOVE, (int)id, x, y);
    } else if (message == WM_POINTERUP) {
        if (!pointers.count((int)id)) return;
        if (info.pointerFlags & POINTER_FLAG_CANCELED) {
            onTouchEvent(TouchAction::CANCEL, (int)id, x, y);
            return;
        }
        pointers.erase((int)id);
        onTouchEvent(pointers.empty() ? TouchAction::UP : TouchAction::POINTER_UP, (int)id, x, y);
    }
}

void Overlay::onTouchEvent(TouchAction action, int id, float x, float y) {
    if (action == TouchAction::CANCEL) {
        trace("cancel all touches (pointer %d)", id);
        pointers.clear();
        if (menuOpen) menuPointer = menuPressed = -1;
        cancelTouches();
        invalidate();
        return;
    }
    if (menuOpen) {
        menuTouch(action, id, x, y);
        return;
    }
    if (editing) {
        editTouch(action, id, x, y);
        return;
    }
    // The guide closes on the first touch. That gesture never reaches the game.
    if (guide && action == TouchAction::DOWN) {
        guide = false;
        swallowing = true;
        invalidate();
        writeTestLayout();
    }
    if (swallowing) {
        if (action == TouchAction::UP) swallowing = false;
        return;
    }
    switch (action) {
        case TouchAction::DOWN:
        case TouchAction::POINTER_DOWN: {
            if (handlePointer != -1) return;
            Zone z = zone(x, y);
            if (z == Zone::HANDLE) {
                handlePointer = id;
                handleLastX = x;
                handleLastY = y;
            }
            if (z == Zone::STICK && stickPointer == -1) stickPointer = id;
            input->down(id, z, x, y, now());
            unschedule(holdCheck);
            // A little past the hold time, so the timer never fires a tick early.
            holdCheck = schedule((UINT)TouchInput::HOLD_MS + 20, [this] {
                input->advanceTime(now());
                invalidateTouchState();
            });
            break;
        }
        case TouchAction::MOVE: {
            unsigned pressed = pressedMask();
            input->updateMultiPosition(id, x, y);
            input->move(id, x, y, stickX, stickY, radius, now());
            // A camera drag changes nothing on screen: draw only what did change.
            if (pressedMask() != pressed) invalidateTouchState();
            else for (auto& area : animAreas) invalidateArea(area);
            if (id == handlePointer) {
                invalidate();
                handleX += (x - handleLastX) / std::max(1.f, (float)canvas.width());
                handleY += (y - handleLastY) / std::max(1.f, (float)canvas.height());
                updateHandle();
                handleX = buttons[TouchLayout::HANDLE].left / std::max(1.f, (float)canvas.width());
                handleY = buttons[TouchLayout::HANDLE].top / std::max(1.f, (float)canvas.height());
                handleLastX = x;
                handleLastY = y;
            }
            if (id == stickPointer) {
                float distance = (float)std::hypot(x - stickX, y - stickY);
                float fraction = std::min(1.f, radius / std::max(1.f, distance));
                knobX = stickX + (x - stickX) * fraction;
                knobY = stickY + (y - stickY) * fraction;
                invalidateArea(stickArea());
            }
            return;
        }
        case TouchAction::UP:
        case TouchAction::POINTER_UP:
            if (id == stickPointer) input->move(id, x, y, stickX, stickY, radius, now());
            input->advanceTime(now());
            input->up(id);
            if (id == handlePointer) handlePointer = -1;
            if (id == stickPointer) {
                stickPointer = -1;
                knobX = stickX;
                knobY = stickY;
            }
            break;
        default:
            break;
    }
    // A touch went down or lifted: keys, the stick, holds and ripples may change.
    invalidateTouchState();
    invalidateArea(RectF(x - touchDp(56), y - touchDp(56), x + touchDp(56), y + touchDp(56)));
}

bool Overlay::editTouch(TouchAction action, int id, float x, float y) {
    if (action == TouchAction::DOWN) {
        editPointer = id;
        editDownX = x;
        editDownY = y;
        if (editDone.contains(x, y)) editTarget = EDIT_DONE;
        else if (editReset.contains(x, y)) editTarget = EDIT_RESET;
        else {
            editTarget = buttonAt(x, y);
            if (editTarget == TouchLayout::MENUS) editTarget = TouchLayout::PLAY;
            if (editTarget == -1 && !input->isUiMode() && hitsStick(x, y)) editTarget = STICK;
            if (editTarget == -1 && wheel && wheel->contains(x, y)) editTarget = WHEEL_CONTROL;
            if (editTarget == WHEEL_CONTROL) {
                grabX = x - wheel->x;
                grabY = y - wheel->y;
            } else if (editTarget != -1) {
                RectF bounds = controlBounds(editTarget);
                grabX = x - bounds.centerX();
                grabY = y - bounds.centerY();
            }
        }
    } else if (action == TouchAction::MOVE && editTarget >= 0 && editTarget <= WHEEL_CONTROL) {
        if (id == editPointer) dragControl(x, y);
    } else if ((action == TouchAction::UP || action == TouchAction::POINTER_UP) && id == editPointer) {
        if (editTarget == EDIT_DONE && editDone.contains(x, y)) {
            editing = false;
            swallowing = action == TouchAction::POINTER_UP;
            applyPositions();
        } else if (editTarget == EDIT_RESET && editReset.contains(x, y)) resetPositions();
        else if (editTarget >= 0 && editTarget <= WHEEL_CONTROL) {
            dragControl(x, y);
            if (movedControl) savePosition(editTarget);
            else toggleHidden(editTarget);
            layoutEditActions();
        }
        editPointer = editTarget = -1;
        movedControl = false;
        writeTestLayout();
    }
    invalidate();
    return true;
}

// --- Layout and placement, as MobileTouchControlsView -----------------------------------------

Bounds Overlay::viewport() const {
    // The overlay covers exactly the game's client area, so the game fills it.
    return TouchLayout::viewport((float)std::max(1, canvas.width()), (float)std::max(1, canvas.height()),
                                 (float)std::max(1, canvas.width()), (float)std::max(1, canvas.height()), true);
}

void Overlay::refreshLayout() {
    float width = (float)canvas.width(), height = (float)canvas.height();
    // Touch sizes are in Android dp. The controls treat the game's height as a landscape phone's,
    // where they match the game's interface. The menu and banners treat the game as streamed full
    // screen to a tablet about 1200 points wide, such as an iPad.
    float configured = config.getFloat("density", 0);
    density = configured > 0 ? configured : std::max(1.f, height / TouchLayout::PHONE_HEIGHT_DP);
    menuDensity = configured > 0 ? configured : std::max(1.f, std::min(4.f, width / 1200.f));
    touchSlop = 8 * density;
    if (input) {
        bool ui = input->isUiMode(), inspect = input->isInspectMode();
        input = std::make_unique<TouchInput>(*this, touchSlop);
        input->setUiMode(ui);
        if (inspect) input->setInspectMode(true);
    }
    lastViewport = viewport();
    layout.emplace(width, height, density, 0.f, 0.f, 0.f, 0.f, *lastViewport, input->isUiMode(),
                   TouchLayout::controlScale(config.scale(), true));
    safeArea = Bounds(0, 0, std::max(1.f, width), std::max(1.f, height));
    radius = layout->radius;
    applyPositions();
    labels[TouchLayout::JUMP] = diving ? L"Dive" : L"Jump";
    invalidate();
    writeTestLayout();
}

void Overlay::applyPositions() {
    updateWheel(hasWheelPosition, wheelPositionX, wheelPositionY);
    stickX = knobX = layout->stickX;
    stickY = knobY = layout->stickY;
    for (int i = 0; i < TouchLayout::COUNT; i++) {
        const auto& bounds = layout->buttons[i];
        if (!bounds || toolbarCollapsed) buttons[i].setEmpty();
        else buttons[i] = RectF(bounds->left, bounds->top, bounds->right, bounds->bottom);
    }
    if (toolbarCollapsed) {
        updateHandle();
        return;
    }
    for (int i = 0; i <= STICK; i++) {
        if (!positionSet[i] || i == TouchLayout::MENUS || i == TouchLayout::HANDLE) continue;
        if (i == STICK ? input->isUiMode() : buttons[i].isEmpty()) continue;
        placeControl(i, safeArea.left + safeArea.width() * positionX[i], safeArea.top + safeArea.height() * positionY[i]);
    }
    // The editor keeps hidden controls on screen, so a tap can show them again.
    if (editing) layoutEditActions();
    else for (int i = 0; i < TouchLayout::COUNT; i++) if (isHidden(i)) buttons[i].setEmpty();
}

static std::string jsonRect(float l, float t, float r, float b) {
    char buffer[128];
    std::snprintf(buffer, sizeof buffer, "[%.1f,%.1f,%.1f,%.1f]", l, t, r, b);
    return buffer;
}

void Overlay::writeTestLayout() {
    if (testLayoutPath.empty() || !layout) return;
    float ox = (float)client.left, oy = (float)client.top;
    std::ostringstream json;
    json << "{\"mode\":\"" << (toolbarCollapsed ? "collapsed" : input->isInspectMode() ? "inspect" : input->isUiMode() ? "menus" : "play")
         << "\",\"visible\":" << (visible ? "true" : "false") << ",\"guide\":" << (guide ? "true" : "false")
         << ",\"editing\":" << (editing ? "true" : "false") << ",\"menu\":" << (menuOpen ? "true" : "false");
    char buffer[160];
    std::snprintf(buffer, sizeof buffer, ",\"stick\":[%.1f,%.1f,%.1f]", ox + stickX, oy + stickY, radius);
    json << buffer;
    json << ",\"viewport\":" << jsonRect(ox, oy, ox + canvas.width(), oy + canvas.height());
    if (wheelEnabled()) {
        std::snprintf(buffer, sizeof buffer, ",\"wheel\":[%.1f,%.1f,%.1f]", ox + wheel->x, oy + wheel->y, wheel->unitY);
        json << buffer;
    }
    json << ",\"keys\":{";
    bool first = true;
    for (int i = 0; i < TouchLayout::COUNT; i++) {
        const RectF& r = buttons[i];
        if (r.isEmpty()) continue;
        json << (first ? "" : ",") << '"' << controlName(i) << "\":" << jsonRect(ox + r.left, oy + r.top, ox + r.right, oy + r.bottom);
        first = false;
    }
    json << "}";
    if (menuOpen) {
        json << ",\"menuItems\":{";
        first = true;
        for (auto& hit : menuHits) {
            std::string name = hit.kind == 0 ? "category" + std::to_string(hit.index)
                               : hit.kind == 1 ? "close" : "action" + std::to_string(hit.index);
            json << (first ? "" : ",") << '"' << name << "\":"
                 << jsonRect(ox + hit.rect.left, oy + hit.rect.top, ox + hit.rect.right, oy + hit.rect.bottom);
            first = false;
        }
        json << "}";
    }
    json << "}";
    std::wstring tmp = testLayoutPath + L".tmp";
    {
        std::ofstream out(tmp, std::ios::trunc | std::ios::binary);
        out << json.str();
    }
    MoveFileExW(tmp.c_str(), testLayoutPath.c_str(), MOVEFILE_REPLACE_EXISTING);
}

void Overlay::updateHandle() {
    Bounds handle = TouchLayout::handle((float)canvas.width(), (float)canvas.height(), density, handleX * canvas.width(),
                                        handleY * canvas.height(), 0, 0, 0, 0);
    buttons[TouchLayout::HANDLE] = RectF(handle.left, handle.top, handle.right, handle.bottom);
}

bool Overlay::isHidden(int control) const {
    if (control == WHEEL_CONTROL) return !config.wheel();
    return hidden[control == TouchLayout::MENUS ? TouchLayout::PLAY : control];
}

void Overlay::toggleHidden(int control) {
    if (!TouchLayout::canHide(control)) return;
    if (control == WHEEL_CONTROL) {
        setWheel(isHidden(WHEEL_CONTROL), false);
        return;
    }
    hidden[control] = !hidden[control];
    if (hidden[control]) config.setBool(hiddenKey(control), true);
    else config.remove(hiddenKey(control));
}

RectF Overlay::controlBounds(int control) const {
    if (control == WHEEL_CONTROL) {
        Bounds b = wheel->bounds();
        return RectF(b.left, b.top, b.right, b.bottom);
    }
    if (control == STICK) {
        float reach = radius * 1.2f;
        return RectF(stickX - reach, stickY - reach, stickX + reach, stickY + reach);
    }
    if (control == TouchLayout::PLAY) {
        RectF bounds = buttons[control];
        bounds.unite(buttons[TouchLayout::MENUS]);
        return bounds;
    }
    return buttons[control];
}

void Overlay::placeControl(int control, float x, float y) {
    if (control == WHEEL_CONTROL) {
        updateWheel(true, std::max(0.f, std::min(1.f, (x - lastViewport->left) / lastViewport->width())),
                    std::max(0.f, std::min(1.f, (y - lastViewport->top) / lastViewport->height())));
        return;
    }
    RectF bounds = controlBounds(control);
    Bounds area = safeArea;
    if (control == STICK) {
        // The auto-run target needs to stay reachable above the movement stick.
        float runRoom = radius * (TouchInput::RUN_LOCK_OFFSET + TouchInput::RUN_LOCK_RADIUS - 1.2f);
        area = Bounds(area.left, area.top + runRoom, area.right, area.bottom);
    }
    Bounds placed = Bounds(bounds.left, bounds.top, bounds.right, bounds.bottom).centeredInside(x, y, area);
    if (control == STICK) {
        stickX = knobX = placed.left + placed.width() / 2;
        stickY = knobY = placed.top + placed.height() / 2;
    } else {
        float dx = placed.left - bounds.left, dy = placed.top - bounds.top;
        buttons[control].offset(dx, dy);
        if (control == TouchLayout::PLAY) buttons[TouchLayout::MENUS].offset(dx, dy);
    }
}

void Overlay::savePosition(int control) {
    if (control == WHEEL_CONTROL) {
        hasWheelPosition = true;
        wheelPositionX = (wheel->x - lastViewport->left) / lastViewport->width();
        wheelPositionY = (wheel->y - lastViewport->top) / lastViewport->height();
        config.setFloat("wheel_x", wheelPositionX);
        config.setFloat("wheel_y", wheelPositionY);
        applyWheelPosition();
        return;
    }
    RectF bounds = controlBounds(control);
    positionSet[control] = true;
    positionX[control] = (bounds.centerX() - safeArea.left) / safeArea.width();
    positionY[control] = (bounds.centerY() - safeArea.top) / safeArea.height();
    config.setFloat(positionKey(control) + "_x", positionX[control]);
    config.setFloat(positionKey(control) + "_y", positionY[control]);
}

void Overlay::resetPositions() {
    for (int i = 0; i <= STICK; i++) {
        config.remove(positionKey(i) + "_x");
        config.remove(positionKey(i) + "_y");
        config.remove(hiddenKey(i));
        positionSet[i] = false;
        hidden[i] = false;
    }
    if (wheel && isHidden(WHEEL_CONTROL)) setWheel(true, false);
    if (hasWheelPosition) {
        hasWheelPosition = false;
        config.remove("wheel_x");
        config.remove("wheel_y");
        applyWheelPosition();
    }
    applyPositions();
}

void Overlay::updateWheel(bool hasPosition, float x, float y) {
    float gameAspect = (float)canvas.width() / std::max(1, canvas.height());
    wheel.emplace(*lastViewport, gameAspect, layout->controls, hasPosition ? x : NAN, hasPosition ? y : NAN,
                  TouchLayout::wheelSize((float)canvas.width(), (float)canvas.height(), density));
    input->setWheel(wheel->x, wheel->y, TouchLayout::WHEEL_DEAD * wheel->unitY, wheel->unitX / wheel->unitY);
}

bool Overlay::wheelEnabled() const { return wheel && config.wheel(); }

void Overlay::applyWheelPosition() {
    // The touch addon samples the pointer on the move chord. No mouse button is sent.
    if (!hasWheelPosition) {
        chord(VK_LCONTROL, VK_LSHIFT, VK_DELETE);
        return;
    }
    POINT p = toScreen(wheelPositionX * canvas.width(), wheelPositionY * canvas.height());
    placeCursor(p.x - client.left, p.y - client.top);
    // WoW keeps its own pointer position from the mouse moves it receives, and reads the move
    // chord with the position it last saw, often the pointer rest in the top-left corner. Send
    // the move through the input queue, and the chord once WoW has had a few frames to take it.
    injector.moveToQueued(p.x, p.y);
    unschedule(wheelChordTask);
    wheelChordTask = schedule(WHEEL_CHORD_DELAY_MS, [this, p] {
        POINT cursor{};
        // A touch since may have moved the pointer. Put it back for the chord.
        if (GetCursorPos(&cursor) && (cursor.x != p.x || cursor.y != p.y)) {
            placeCursor(p.x - client.left, p.y - client.top);
            injector.moveToQueued(p.x, p.y);
        }
        chord(VK_LCONTROL, VK_LSHIFT, VK_END);
        closeHoleSoon();
    });
}

void Overlay::layoutEditActions() {
    float center = safeArea.left + safeArea.width() / 2;
    float width = std::min(dp(116), safeArea.width() * .23f);
    float height = dp(44), gap = dp(4), margin = dp(8);
    float top = safeArea.bottom - margin - height;
    if (editActionsBlocked(center, width, height, gap, top)) {
        top = safeArea.top + (safeArea.height() - height) / 2;
        for (float y = safeArea.top + margin; y + height <= safeArea.bottom - margin; y += height / 4) {
            if (!editActionsBlocked(center, width, height, gap, y)) {
                top = y;
                break;
            }
        }
    }
    editReset = RectF(center - gap - width, top, center - gap, top + height);
    editDone = RectF(center + gap, top, center + gap + width, top + height);
}

bool Overlay::editActionsBlocked(float center, float width, float height, float gap, float top) const {
    RectF row(center - gap - width, top, center + gap + width, top + height);
    for (auto& button : buttons) if (RectF::intersects(row, button)) return true;
    return (!input->isUiMode() && RectF::intersects(row, controlBounds(STICK)))
           || (wheel && RectF::intersects(row, controlBounds(WHEEL_CONTROL)));
}

void Overlay::dragControl(float x, float y) {
    if (!movedControl && std::hypot(x - editDownX, y - editDownY) <= touchSlop) return;
    movedControl = true;
    placeControl(editTarget, x - grabX, y - grabY);
}

int Overlay::buttonAt(float x, float y) const {
    // Keep the menu reachable if another customized control covers its position.
    if (buttons[TouchLayout::MORE].contains(x, y)) return TouchLayout::MORE;
    for (int i = TouchLayout::COUNT - 1; i >= 0; i--) if (buttons[i].contains(x, y)) return i;
    return -1;
}

bool Overlay::hitsStick(float x, float y) const {
    return (editing || !hidden[STICK]) && std::hypot(x - stickX, y - stickY) <= radius * 1.2f;
}

Zone Overlay::zone(float x, float y) const {
    int key = buttonAt(x, y);
    if (key != -1) return ZONES[key];
    if (toolbarCollapsed || input->isUiMode()) return Zone::UI;
    if (hitsStick(x, y)) return Zone::STICK;
    if (wheelEnabled() && wheel->contains(x, y)) return Zone::WHEEL;
    Bounds vp = viewport();
    if (vp.contains(x, y) && TouchInput::isCameraArea(x - vp.left, y - vp.top, vp.width(), vp.height())) return Zone::CAMERA;
    return Zone::UI;
}

// --- Showing and modes -------------------------------------------------------------------------

void Overlay::showForGame(bool show) {
    if (show == shownForGame) return;
    cancelTouches();
    nextModifier = 0;
    guide = false;
    editing = false;
    shownForGame = show;
    // Login, realm selection and character creation need the whole screen.
    // Play explicitly returns to movement after entering the world.
    if (show) {
        sessionHints.clear();
        bannerAt = -BANNER_MS;
        input->setUiMode(true);
        chord(VK_LSHIFT, VK_F9);
        toolbarCollapsed = true;
        if (layout) refreshLayout();
        if (!guideSeen("menus")) banner(Icon::flip_phone, labels[TouchLayout::HANDLE], L"Tap to open the controls. Drag to move this tab aside.");
    } else {
        if (menuOpen) dismissMenu();
        conceal();
    }
    writeTestLayout();
}

void Overlay::notice(const std::wstring& title, const std::wstring& hint) {
    bannerIcon = Icon::flip_phone;
    bannerTitle = title;
    bannerHint = hint;
    bannerAt = now();
    invalidate();
}

void Overlay::banner(Icon icon, const std::wstring& title, const std::wstring& hint) {
    if (!hint.empty() && !sessionHints.insert(hint).second) return;
    bannerIcon = icon;
    bannerTitle = title;
    bannerHint = hint;
    bannerAt = now();
    invalidate();
}

void Overlay::modeBanner() {
    if (input->isInspectMode())
        banner(ICONS[TouchLayout::INSPECT], labels[TouchLayout::INSPECT], L"Touch or slide over anything to read it. Tap Inspect again to interact.");
    else if (input->isUiMode())
        banner(ICONS[TouchLayout::MENUS], labels[TouchLayout::MENUS], L"Tap to click \u00b7 Hold to right-click \u00b7 Drag items and windows \u00b7 Two fingers scroll");
    else
        banner(ICONS[TouchLayout::PLAY], labels[TouchLayout::PLAY], L"Stick to move \u00b7 Drag the world to look \u00b7 Pinch to zoom \u00b7 Hold to right-click");
}

bool Overlay::guideSeen(const char* mode) const { return config.getBool(std::string("guide_seen_") + mode, false); }
void Overlay::setGuideSeen(const char* mode) { config.setBool(std::string("guide_seen_") + mode, true); }

void Overlay::maybeShowGuide() {
    const char* mode = input->isUiMode() ? "menus" : "play";
    if (toolbarCollapsed || guideSeen(mode)) return;
    setGuideSeen(mode);
    showGuide();
}

void Overlay::showGuide() {
    cancelTouches();
    bannerAt = -BANNER_MS;
    guide = true;
    invalidate();
    writeTestLayout();
}

// --- Sink: input for WoW ---------------------------------------------------------------------

void Overlay::key(Key key, bool down) {
    switch (key) {
        case Key::MORE:
            if (!down) post([this] { showMenu(); });
            return;
        case Key::PLAY:
        case Key::MENUS:
        case Key::HANDLE:
        case Key::KEYBOARD:
        case Key::INSPECT:
            if (!down) post([this, key] {
                if (key == Key::HANDLE) {
                    toolbarCollapsed = false;
                    refreshLayout();
                    modeBanner();
                    maybeShowGuide();
                } else if (key == Key::PLAY) {
                    if (input->isUiMode()) setWindows(false);
                    else modeBanner();
                } else if (key == Key::MENUS) {
                    if (!input->isUiMode() || input->isInspectMode()) setWindows(true);
                    else modeBanner();
                } else if (key == Key::KEYBOARD) showKeyboard();
                else setInspect(!input->isInspectMode());
            });
            return;
        case Key::CORPSE:
            if (down) pulse(buttons[TouchLayout::TARGET].centerX(), buttons[TouchLayout::TARGET].centerY());
            break;
        case Key::RING_NEXT:
        case Key::RING_PREV:
            // Session bindings from the touch addon: Shift-F10 and Shift-F11 click its secure ring buttons.
            if (down) chord(VK_LSHIFT, key == Key::RING_NEXT ? VK_F10 : VK_F11);
            return;
        case Key::AUTORUN:
            if (!down) post([this] { banner(Icon::person_simple_run, L"Auto run", L"Strafe or drag the world to steer. Push forward or back to stop."); });
            break;
        default:
            break;
    }
    WORD code;
    switch (key) {
        case Key::FORWARD: code = 'W'; break;
        case Key::BACK: code = 'S'; break;
        case Key::LEFT: code = 'A'; break;
        case Key::RIGHT: code = 'D'; break;
        case Key::JUMP: code = diving ? VK_F11 : VK_SPACE; break;
        case Key::TARGET: code = VK_TAB; break;
        case Key::CORPSE: code = VK_F10; break;
        case Key::INTERACT: code = 'F'; break;
        case Key::BAGS: code = 'B'; break;
        case Key::MAP: code = 'M'; break;
        case Key::BAR: code = 'N'; break;
        case Key::AUTORUN: code = 'R'; break;
        default: code = VK_ESCAPE;
    }
    if (down) injector.keyDown(code);
    else injector.keyUp(code);
    // Use also loots corpses. Use, Map and Bags keep the current mode so
    // movement and camera controls stay available with those windows open.
}

bool Overlay::position(float x, float y) {
    Bounds vp = viewport();
    if (!vp.contains(x, y)) return false;
    placeCursor((int)x, (int)y);
    // WoW keeps its own pointer position from the mouse moves it receives. Send the move through
    // the input queue as well, ahead of any button that follows, as for the wheel position.
    injector.moveToQueued(placedCursor.x, placedCursor.y);
    pointerPlacedAt = now();
    return true;
}

void Overlay::click(float x, float y) {
    if (!position(x, y)) return;
    rippleX = x;
    rippleY = y;
    rippleAt = now();
    invalidateArea(RectF(x - touchDp(32), y - touchDp(32), x + touchDp(32), y + touchDp(32)));
    pressModifier();
    injector.button(0, true);
    injector.button(0, false);
    releaseModifier();
    closeHoleSoon();
}

void Overlay::hover(float x, float y) {
    if (dragPending) {
        RectF before = dragArea();
        dragX = x;
        dragY = y;
        RectF after = dragArea();
        invalidateArea(RectF(std::min(before.left, after.left), std::min(before.top, after.top),
                             std::max(before.right, after.right), std::max(before.bottom, after.bottom)));
    }
    // The pointer follows the finger, so the game highlights the slot or window under it.
    if (position(x, y)) closeHoleSoon();
}

RectF Overlay::dragArea() const {
    float margin = touchDp(24);
    return RectF(std::min(dragStartX, dragX) - margin, std::min(dragStartY, dragY) - margin,
                 std::max(dragStartX, dragX) + margin, std::max(dragStartY, dragY) + margin);
}

/**
 * A drag step sent like a real mouse: the distance from where the cursor really is to the target.
 * Measuring from the real cursor each time keeps the drag on target whatever the Windows pointer
 * speed and acceleration.
 */
void Overlay::dragTo(float x, float y) {
    Bounds vp = viewport();
    x = std::max(vp.left, std::min(vp.right - 1, x));
    y = std::max(vp.top, std::min(vp.bottom - 1, y));
    POINT cursor{};
    if (!GetCursorPos(&cursor)) return;
    POINT target{client.left + (int)x, client.top + (int)y};
    // A left drag on the world turns the camera, and WoW then takes the pointer and centers it.
    // Measured from there, a step jumped by the distance to the center and spun the camera. Once
    // WoW has moved the pointer, each step is the finger's own movement since the last one.
    bool taken = std::abs(cursor.x - dragLastTarget.x) > 3 || std::abs(cursor.y - dragLastTarget.y) > 3;
    POINT from = taken ? dragLastTarget : cursor;
    long dx = target.x - from.x, dy = target.y - from.y;
    dragLastTarget = target;
    // Open the hole where the cursor is going first, so no step lands on the overlay.
    int holeX = std::max(0, std::min(canvas.width() - 1, (int)(cursor.x + dx - client.left)));
    int holeY = std::max(0, std::min(canvas.height() - 1, (int)(cursor.y + dy - client.top)));
    surface.moveHole(hwnd, canvas, holeX, holeY);
    placedCursor = POINT{client.left + holeX, client.top + holeY};
    trace("drag move to %ld,%ld: %ld,%ld%s", target.x - client.left, target.y - client.top, dx, dy, taken ? " (game has the pointer)" : "");
    if (dx || dy) injector.moveRelative(dx, dy);
    pointerPlacedAt = now();
}

void Overlay::contextClick(float x, float y) {
    trace("hold: right click at %.0f,%.0f", x, y);
    if (!position(x, y)) return;
    pulse(x, y);
    pressModifier();
    injector.button(1, true);
    injector.button(1, false);
    releaseModifier();
    closeHoleSoon();
}

void Overlay::pulse(float x, float y) {
    pulseX = x;
    pulseY = y;
    pulseAt = now();
    invalidateArea(RectF(x - touchDp(56), y - touchDp(56), x + touchDp(56), y + touchDp(56)));
    postInvalidateOnAnimation();
}

/**
 * WoW ignores a mouse button pressed while a finger touches the screen. Windows sees the button go
 * down, but the touch is then the primary pointer, and WoW takes buttons only from that. An item
 * or window never moved under a finger, while the same drag sent after the finger lifted did.
 * So the finger only draws the drag, and the mouse replays it, from where it started to where the
 * finger lifted, once the touch is over. Taps already click after the finger lifts.
 */
void Overlay::drag(float x, float y, bool down) {
    trace("drag %s at %.0f,%.0f", down ? "down" : "up", x, y);
    if (down) {
        if (!viewport().contains(x, y)) return;
        unschedule(dragReplayTask);
        dragPending = true;
        dragStartX = dragX = x;
        dragStartY = dragY = y;
        invalidateArea(dragArea());
        return;
    }
    if (!dragPending) return;
    dragPending = false;
    invalidateArea(dragArea());
    dragEndX = x;
    dragEndY = y;
    dragReplayStep = 0;
    // Give Windows a moment to finish the touch before the mouse takes over.
    dragReplayTask = schedule(DRAG_REPLAY_FRAME_MS, [this] { replayDragStep(); });
}

void Overlay::replayDragStep() {
    dragReplayTask = 0;
    int step = dragReplayStep++;
    if (step == 0) {
        // Onto the item, alone in its frame, so WoW reads the press where it belongs.
        if (!position(dragStartX, dragStartY)) return;
        dragLastTarget = placedCursor;
        pressModifier();
        dragHeld = true;
        // Without acceleration each step lands where it is sent, as during a camera drag.
        injector.setSteadyMotion(true);
    } else if (step == 1) {
        trace("drag replay from %.0f,%.0f to %.0f,%.0f", dragStartX, dragStartY, dragEndX, dragEndY);
        injector.button(0, true);
    } else if (step < 2 + DRAG_REPLAY_STEPS) {
        // WoW starts a drag on a later frame than the press, and moves it frame by frame.
        float f = (step - 1) / (float)DRAG_REPLAY_STEPS;
        dragTo(dragStartX + (dragEndX - dragStartX) * f, dragStartY + (dragEndY - dragStartY) * f);
    } else {
        injector.button(0, false);
        injector.setSteadyMotion(false);
        dragHeld = false;
        releaseModifier();
        closeHoleSoon();
        return;
    }
    dragReplayTask = schedule(DRAG_REPLAY_FRAME_MS, [this] { replayDragStep(); });
}

void Overlay::scroll(float x, float y, int clicks) {
    trace("two-finger scroll %d", clicks);
    if (!position(x, y)) return;
    injector.wheel(clicks);
    closeHoleSoon();
}

void Overlay::camera(bool down) {
    trace("mouselook %s", down ? "on" : "off");
    unschedule(restPointerTask);
    mouselook = down;
    injector.setSteadyMotion(down);
    if (down) {
        // The pointer stays where it is. WoW centers it when mouselook starts and puts it back when
        // mouselook ends. Moving it here as well raced WoW: a move it read after the key counted as
        // a mouse movement, and the camera jumped.
        // WoW starts mouselook only with the pointer over its own window: open the hole under it.
        GetCursorPos(&mouselookStartCursor);
        surface.moveHole(hwnd, canvas, mouselookStartCursor.x - client.left, mouselookStartCursor.y - client.top);
        placedCursor = mouselookStartCursor;
        mouselookEngaged = false;
        injector.keyDown(MOUSELOOK_KEY);
        mouselookStartedAt = now();
        settleX = settleY = 0;
    } else {
        injector.keyUp(MOUSELOOK_KEY);
        cameraReleasedAt = now();
        restPointerTask = schedule((UINT)POINTER_REST_MS, [this] { restPointer(); });
    }
}

/**
 * A camera drag leaves the pointer in the middle of the world. Anything that walks under it
 * shows its tooltip, and a later click lands on it. The touch addon keeps a small blank frame in
 * the top-left corner for the pointer to rest on. A touch that placed the pointer since the drag
 * ended keeps it.
 */
void Overlay::restPointer() {
    if (pointerPlacedAt >= cameraReleasedAt || mouselook) return;
    placeCursor(POINTER_REST, POINTER_REST);
    closeHoleSoon();
}

void Overlay::moveCamera(float dx, float dy) {
    // The game turns by mouse counts. Android sends .65 guest pixels per touch pixel; the
    // camera_speed setting tunes it for the stream's resolution and WoW's mouse speed.
    float speed = .65f * config.getFloat("camera_speed", 1);
    // Moves sent before WoW starts mouselook only move the pointer it is about to center, and the
    // camera never turns for them. WoW takes about 185 ms on a stream, so a quick flick turned
    // nothing. The moves wait until WoW has moved the pointer away, or for a timeout when it was
    // already where WoW puts it, and go out together then.
    settleX += dx * speed;
    settleY += dy * speed;
    long long waited = now() - mouselookStartedAt;
    if (waited < MOUSELOOK_SETTLE_MS) return;
    if (!mouselookEngaged) {
        POINT cursor{};
        GetCursorPos(&cursor);
        bool taken = cursor.x != mouselookStartCursor.x || cursor.y != mouselookStartCursor.y;
        if (!taken && waited < MOUSELOOK_START_TIMEOUT_MS) return;
        mouselookEngaged = true;
        trace("mouselook began after %lld ms%s", waited, taken ? "" : " (timeout)");
    }
    long ix, iy;
    bool any = injector.takeMove(settleX, settleY, ix, iy);
    settleX = settleY = 0;
    if (!any) return;
    // WoW reads mouselook movement only while the pointer is over its own window, and it moves the
    // pointer back now and then. Open the hole where this move takes the pointer before sending it,
    // so no step lands on the overlay. Acceleration is off during a camera drag, so a move of n counts
    // moves the pointer n pixels.
    POINT cursor{};
    if (GetCursorPos(&cursor)) {
        int x = std::max(0, std::min(canvas.width() - 1, (int)(cursor.x + ix - client.left)));
        int y = std::max(0, std::min(canvas.height() - 1, (int)(cursor.y + iy - client.top)));
        surface.moveHole(hwnd, canvas, x, y);
        placedCursor = POINT{client.left + x, client.top + y};
    }
    trace("camera %.1f,%.1f sends %ld,%ld, cursor %ld,%ld", dx, dy, ix, iy, cursor.x, cursor.y);
    injector.moveRelative(ix, iy);
}

void Overlay::cancelTouches() {
    unschedule(holdCheck);
    if (input) input->cancel();
    // A cancelled touch replays no drag, and a replay under way stops with its button released.
    unschedule(dragReplayTask);
    if (dragPending) invalidateArea(dragArea());
    dragPending = false;
    releaseModifier();
    stickPointer = -1;
    handlePointer = -1;
    if (movedControl) applyPositions();
    editPointer = editTarget = -1;
    movedControl = false;
    knobX = stickX;
    knobY = stickY;
    pointers.clear();
    dragHeld = false;
    injector.releaseAll();
    invalidate();
}

// --- Menu actions ----------------------------------------------------------------------------

void Overlay::showMenu() {
    if (!visible) return;
    cancelTouches();
    guide = false;
    // Surface windows while playing, and typing and item modifiers while using windows.
    menuCategory = input->isUiMode() ? Category::TYPING : Category::WINDOWS;
    menuScroll = 0;
    menuOpen = true;
    layoutMenu();
    invalidate();
    writeTestLayout();
}

void Overlay::dismissMenu() {
    menuOpen = false;
    menuPointer = menuPressed = -1;
    invalidate();
    writeTestLayout();
}

bool Overlay::isActive(Action action) const {
    float scale = config.scale();
    switch (action) {
        case Action::SIZE_75: return scale == .75f;
        case Action::SIZE_90: return scale == .9f;
        case Action::SIZE_110: return scale == 1.1f;
        case Action::SIZE_125: return scale == 1.25f;
        case Action::SIZE_150: return scale == 1.5f;
        case Action::SIZE_175: return scale == 1.75f;
        case Action::WHEEL: return config.wheel();
        case Action::DIVE: return diving;
        case Action::SHIFT: return nextModifier == VK_LSHIFT;
        case Action::CTRL: return nextModifier == VK_LCONTROL;
        case Action::ALT: return nextModifier == VK_LMENU;
        case Action::INSPECT: return input->isInspectMode();
        case Action::AUTO_RUN: return input->isAutoRunning();
        default: return false;
    }
}

std::wstring Overlay::modeName() const {
    return labels[input->isInspectMode() ? TouchLayout::INSPECT : input->isUiMode() ? TouchLayout::MENUS : TouchLayout::PLAY];
}

void Overlay::runAction(Action action) {
    WORD ctrl = VK_LCONTROL, shift = VK_LSHIFT, alt = VK_LMENU;
    switch (action) {
        case Action::CHARACTER: chord(ctrl, shift, VK_F1); setWindows(true); break;
        case Action::SPELLBOOK: chord(ctrl, shift, VK_F2); setWindows(true); break;
        case Action::TALENTS: chord(ctrl, shift, VK_F3); setWindows(true); break;
        case Action::QUESTS: chord(ctrl, shift, VK_F4); setWindows(true); break;
        case Action::SOCIAL: chord(ctrl, shift, VK_F5); setWindows(true); break;
        case Action::GUILD: chord(ctrl, shift, VK_HOME); setWindows(true); break;
        case Action::SKILLS: chord(ctrl, shift, VK_F6); setWindows(true); break;
        case Action::REPUTATION: chord(ctrl, shift, VK_F7); setWindows(true); break;
        case Action::HONOR: chord(ctrl, shift, VK_F8); setWindows(true); break;
        case Action::GROUP_FINDER: chord(ctrl, shift, VK_INSERT); setWindows(true); break;
        case Action::PET_SPELLS: chord(ctrl, shift, VK_F9); setWindows(true); break;
        case Action::GAME_MENU: chord(ctrl, shift, VK_F10); setWindows(true); break;
        case Action::MACROS: chord(shift, VK_F1); setWindows(true); break;
        case Action::HELP: chord(shift, VK_F2); setWindows(true); break;
        case Action::MAP: tap('M'); break;
        case Action::BAGS: tap('B'); break;
        case Action::SELF: tap(VK_F1); break;
        case Action::PARTY1: tap(VK_F2); break;
        case Action::PARTY2: tap(VK_F3); break;
        case Action::PARTY3: tap(VK_F4); break;
        case Action::PARTY4: tap(VK_F5); break;
        case Action::FRIEND: tap(VK_F6); break;
        case Action::ASSIST: tap('G'); break;
        case Action::PREVIOUS: chord(shift, VK_TAB); break;
        case Action::CORPSE: tap(VK_F10); break;
        case Action::NAMEPLATES: chord(shift, VK_F7); break;
        case Action::AUTO_RUN:
            tap('R');
            input->toggleAutoRun();
            if (input->isAutoRunning())
                banner(Icon::person_simple_run, L"Auto run", L"Strafe or drag the world to steer. Push forward or back to stop.");
            break;
        case Action::FOLLOW: chord(ctrl, shift, VK_F11); break;
        case Action::WALK: tap(VK_F7); break;
        case Action::SIT: tap('X'); break;
        case Action::DIVE:
            diving = !diving;
            refreshLayout();
            if (diving) banner(Icon::arrow_fat_line_down, labels[TouchLayout::JUMP], L"Hold Dive to swim down. Switch back in Menu, Movement.");
            else banner(ICONS[TouchLayout::JUMP], labels[TouchLayout::JUMP], L"Hold Jump to swim up");
            break;
        case Action::CHAT: parkPointerForChat(); tap(VK_RETURN); schedule(150, [this] { showKeyboard(); }); break;
        case Action::REPLY: parkPointerForChat(); chord(ctrl, shift, VK_F12); schedule(150, [this] { showKeyboard(); }); break;
        case Action::KEYBOARD: showKeyboard(); break;
        case Action::INSPECT: setInspect(!input->isInspectMode()); break;
        case Action::SHIFT: armModifier(shift); break;
        case Action::CTRL: armModifier(ctrl); break;
        case Action::ALT: armModifier(alt); break;
        case Action::NO_MODIFIER:
            nextModifier = 0;
            banner(ICONS[TouchLayout::MORE], L"Modifier cleared", L"");
            break;
        // Each size has its own chord, matching the hidden buttons in the touch addon.
        // Ctrl-F9 and Ctrl-F10 are stance keys no class has. Shift-F10 and F11 change wheel rings.
        case Action::SIZE_75: setScale(.75f, ctrl, VK_F9); break;
        case Action::SIZE_90: setScale(.9f, ctrl, VK_F10); break;
        case Action::SIZE_110: setScale(1.1f, shift, VK_F12); break;
        case Action::SIZE_125: setScale(1.25f, shift, VK_F4); break;
        case Action::SIZE_150: setScale(1.5f, shift, VK_F5); break;
        case Action::SIZE_175: setScale(1.75f, shift, VK_F6); break;
        case Action::MOVE:
            if (!visible || toolbarCollapsed) break;
            cancelTouches();
            guide = false;
            bannerAt = -BANNER_MS;
            editing = true;
            refreshLayout();
            break;
        case Action::GUIDE: showGuide(); break;
        case Action::HIDE:
            setWindows(true);
            nextModifier = 0;
            toolbarCollapsed = true;
            refreshLayout();
            banner(Icon::flip_phone, labels[TouchLayout::HANDLE], L"Tap to open the controls. Drag to move this tab aside.");
            break;
        case Action::UNDO: chord(shift, VK_F3); break;
        case Action::PAGE: tap('N'); break;
        case Action::WHEEL: setWheel(!config.wheel(), true); break;
        default: break;
    }
    invalidate();
}

void Overlay::setWheel(bool on, bool announce) {
    config.setBool("wheel", on);
    // Ctrl-F11 shows the wheel and Ctrl-F12 returns the stock grid, after combat if needed.
    chord(VK_LCONTROL, on ? VK_F11 : VK_F12);
    if (!announce) return;
    banner(Icon::squares_four, on ? L"Action wheel on" : L"Action wheel off",
           on ? L"Swipe around the wheel to change ring. It uses Action Bars 6 to 8, so your PC bars stay as they are." : L"");
}

void Overlay::parkPointerForChat() {
    placeCursor(canvas.width() / 2, canvas.height() / 5);
    closeHoleSoon();
}

void Overlay::setScale(float scale, WORD modifier, WORD key) {
    config.setFloat("scale", scale);
    chord(modifier, key);
    cancelTouches();
    refreshLayout();
    banner(Icon::text_aa, L"Interface size " + std::to_wstring((int)std::lround(scale * 100)) + L"%", L"");
}

void Overlay::setWindows(bool enabled) {
    bool changed = enabled != input->isUiMode() || input->isInspectMode() || toolbarCollapsed;
    cancelTouches();
    input->setUiMode(enabled);
    chord(VK_LSHIFT, VK_F9);
    toolbarCollapsed = false;
    refreshLayout();
    if (changed) {
        modeBanner();
        maybeShowGuide();
    }
}

void Overlay::setInspect(bool enabled) {
    cancelTouches();
    if (enabled) {
        input->setInspectMode(true);
        chord(VK_LSHIFT, VK_F8);
        // Leave the last cast button so inspecting that same spell triggers a fresh hover.
        placeCursor(0, canvas.height() - 1);
        closeHoleSoon();
        nextModifier = 0;
        toolbarCollapsed = false;
        refreshLayout();
        modeBanner();
    } else setWindows(true);
}

/** Opens the Windows touch keyboard, which types into the game, or the On-Screen Keyboard. */
static void toggleTouchKeyboard() {
    // ITipInvocation, the interface behind the taskbar's touch keyboard button.
    static const CLSID CLSID_UIHostNoLaunch = {0x4CE576FA, 0x83DC, 0x4F88, {0x95, 0x1C, 0x9D, 0x07, 0x82, 0xB4, 0xE3, 0x76}};
    static const IID IID_ITipInvocation = {0x37C994E7, 0x432B, 0x4834, {0xA2, 0xF7, 0xDC, 0xE1, 0xF1, 0x3B, 0x83, 0x4B}};
    struct ITipInvocation : IUnknown { virtual HRESULT STDMETHODCALLTYPE Toggle(HWND wnd) = 0; };
    HRESULT init = CoInitializeEx(nullptr, COINIT_APARTMENTTHREADED);
    ITipInvocation* tip = nullptr;
    HRESULT result = CoCreateInstance(CLSID_UIHostNoLaunch, nullptr, CLSCTX_INPROC_HANDLER | CLSCTX_LOCAL_SERVER,
                                      IID_ITipInvocation, reinterpret_cast<void**>(&tip));
    if (FAILED(result)) {
        // The touch keyboard host starts on demand.
        ShellExecuteW(nullptr, L"open", L"C:\\Program Files\\Common Files\\microsoft shared\\ink\\TabTip.exe", nullptr, nullptr,
                      SW_SHOWNOACTIVATE);
        Sleep(250);
        result = CoCreateInstance(CLSID_UIHostNoLaunch, nullptr, CLSCTX_INPROC_HANDLER | CLSCTX_LOCAL_SERVER,
                                  IID_ITipInvocation, reinterpret_cast<void**>(&tip));
    }
    if (SUCCEEDED(result) && tip) {
        tip->Toggle(GetDesktopWindow());
        tip->Release();
    } else {
        ShellExecuteW(nullptr, L"open", L"osk.exe", nullptr, nullptr, SW_SHOWNOACTIVATE);
    }
    if (SUCCEEDED(init)) CoUninitialize();
}

void Overlay::showKeyboard() {
    setWindows(true);
    toggleTouchKeyboard();
}

void Overlay::pressModifier() {
    if (!nextModifier) return;
    heldModifier = nextModifier;
    nextModifier = 0;
    injector.keyDown(heldModifier);
    invalidate();
}

std::wstring Overlay::modifierName() const {
    return nextModifier == VK_LSHIFT ? L"Shift" : nextModifier == VK_LCONTROL ? L"Ctrl" : L"Alt";
}

void Overlay::armModifier(WORD vk) {
    nextModifier = vk;
    banner(ICONS[TouchLayout::MORE], L"Next tap: " + modifierName(), L"Applies to one tap, hold or drag, then lets go");
}

void Overlay::releaseModifier() {
    if (!heldModifier) return;
    injector.keyUp(heldModifier);
    heldModifier = 0;
}

// --- Drawing, as MobileTouchControlsView.onDraw ------------------------------------------------

void Overlay::onDraw() {
    if (editing) {
        drawEditor();
        if (menuOpen) drawMenu();
        return;
    }
    long long t = now();
    input->advanceTime(t);
    bool animating = input->isRunLockPending();
    bool menus = input->isUiMode();
    if (menus && !toolbarCollapsed) drawModeBadge();
    drawControls();
    // Keep animating from the first touch: a still finger sends no move events.
    Hold hold;
    bool holding = input->pendingHold(t, 0, hold);
    if (holding) animating = true;
    if (holding && hold.progress * TouchInput::HOLD_MS >= HOLD_DELAY_MS) {
        float cx = hold.x, cy = hold.y, r = touchDp(34);
        const RectF& target = buttons[TouchLayout::TARGET];
        if (hold.zone == Zone::TARGET && !target.isEmpty()) {
            cx = target.centerX();
            cy = target.centerY();
            r = target.width() * .62f;
        }
        canvas.strokeCircle(cx, cy, r, SHADE, touchDp(7));
        canvas.strokeArc(cx, cy, r, -90, 360 * hold.progress, BLUE_LIGHT, touchDp(4));
    }
    if (holding) {
        // The ring appears after a short delay, around the finger or the Target key.
        const RectF& target = buttons[TouchLayout::TARGET];
        float r = hold.zone == Zone::TARGET && !target.isEmpty() ? target.width() * .62f + touchDp(6) : touchDp(40);
        float cx = hold.zone == Zone::TARGET && !target.isEmpty() ? target.centerX() : hold.x;
        float cy = hold.zone == Zone::TARGET && !target.isEmpty() ? target.centerY() : hold.y;
        animAreas.push_back(RectF(cx - r, cy - r, cx + r, cy + r));
    }
    if (input->isRunLockPending()) animAreas.push_back(stickArea());
    if (dragPending) {
        // The drag the mouse replays once the finger lifts: from the item to the finger.
        canvas.line(dragStartX, dragStartY, dragX, dragY, SHADE, touchDp(6));
        canvas.line(dragStartX, dragStartY, dragX, dragY, BLUE_LIGHT, touchDp(3), touchDp(8), touchDp(6));
        canvas.strokeCircle(dragStartX, dragStartY, touchDp(14), BLUE_LIGHT, touchDp(3));
        canvas.fillCircle(dragX, dragY, touchDp(10), withAlpha(BLUE_LIGHT, 170));
    }
    if (t - pulseAt < PULSE_MS) {
        float f = (t - pulseAt) / (float)PULSE_MS;
        canvas.fillCircle(pulseX, pulseY, touchDp(30 + 22 * f), withAlpha(BLUE_LIGHT, (int)(150 * (1 - f))));
        animAreas.push_back(RectF(pulseX - touchDp(54), pulseY - touchDp(54), pulseX + touchDp(54), pulseY + touchDp(54)));
        animating = true;
    }
    if (t - rippleAt < RIPPLE_MS) {
        float f = (t - rippleAt) / (float)RIPPLE_MS;
        canvas.strokeCircle(rippleX, rippleY, touchDp(6 + 20 * f), withAlpha(SILVER_LIGHT, (int)(220 * (1 - f))), touchDp(3));
        animAreas.push_back(RectF(rippleX - touchDp(30), rippleY - touchDp(30), rippleX + touchDp(30), rippleY + touchDp(30)));
        animating = true;
    }
    if (t - bannerAt < BANNER_MS) {
        drawBanner(t - bannerAt);
        animating = true;
    }
    if (guide) drawGuide();
    if (menuOpen) drawMenu();
    if (animating) postInvalidateOnAnimation();
}

void Overlay::drawControls() {
    if (!input->isUiMode() && !toolbarCollapsed && (editing || !hidden[STICK])) drawEditable(STICK);
    for (int i = 0; i < TouchLayout::COUNT; i++) {
        if (buttons[i].isEmpty() || i == TouchLayout::MENUS || i == TouchLayout::MORE) continue;
        drawEditable(i);
    }
    if (!buttons[TouchLayout::MORE].isEmpty()) drawKey(TouchLayout::MORE);
}

void Overlay::drawControl(int control) {
    if (control == STICK) drawStick();
    else if (control == TouchLayout::PLAY) drawSwitch();
    else if (control == TouchLayout::HANDLE) drawHandle();
    else drawKey(control);
}

void Overlay::drawEditable(int control) {
    if (!editing || !isHidden(control)) {
        drawControl(control);
        return;
    }
    RectF bounds = controlBounds(control);
    canvas.pushOpacity(bounds, 90 / 255.f);
    drawControl(control);
    canvas.popOpacity();
    drawHiddenBadge(bounds);
}

void Overlay::drawHiddenBadge(const RectF& bounds) {
    float r = std::max(dp(9), std::min(bounds.width(), bounds.height()) * .16f);
    float cx = bounds.right - r * .8f, cy = bounds.top + r * .8f;
    canvas.fillCircle(cx, cy, r, PANEL);
    canvas.strokeCircle(cx, cy, r, ACTIVE_EDGE, dp(1.2f));
    canvas.icon(Icon::prohibit, cx, cy, r * 1.3f, SILVER_LIGHT);
}

void Overlay::drawEditor() {
    canvas.fillRect(RectF(0, 0, (float)canvas.width(), (float)canvas.height()), 0x6606162D);
    if (wheel) drawWheelEditor();
    drawControls();
    if (editTarget >= 0 && editTarget <= STICK) {
        drawEditable(editTarget);
        RectF bounds = controlBounds(editTarget);
        if (editTarget == STICK) canvas.strokeOval(bounds, ACTIVE_EDGE, dp(2));
        else canvas.strokeRoundRect(bounds, dp(9), ACTIVE_EDGE, dp(2));
    }
    drawEditAction(editReset, L"Reset layout", false, editTarget == EDIT_RESET);
    drawEditAction(editDone, L"Done", true, editTarget == EDIT_DONE);
    bool atTop = editDone.centerY() < canvas.height() / 2.f;
    pill(L"Drag to move a control. Tap to hide or show it", safeArea.left + safeArea.width() / 2,
         atTop ? editDone.bottom + dp(4) : editDone.top - dp(4), 0, atTop ? -1 : 1);
}

void Overlay::drawWheelEditor() {
    bool wheelHidden = isHidden(WHEEL_CONTROL);
    if (wheelHidden) canvas.pushOpacity(RectF(), 90 / 255.f);
    for (int i = 0; i < 9; i++) {
        double angle = TouchLayout::WHEEL_ANGLES[i] * 3.14159265358979 / 180;
        float r = i < 4 ? TouchLayout::WHEEL_INNER : TouchLayout::WHEEL_OUTER;
        RectF slot = wheelRect(wheel->x + (float)std::cos(angle) * r * wheel->unitX,
                               wheel->y - (float)std::sin(angle) * r * wheel->unitY, TouchLayout::WHEEL_SLOT);
        canvas.strokeRoundRect(slot, dp(8), ACTIVE_EDGE, dp(2));
    }
    RectF hub = wheelRect(wheel->x + TouchLayout::WHEEL_KEY_X * wheel->unitX, wheel->y + TouchLayout::WHEEL_KEY_Y * wheel->unitY,
                          TouchLayout::WHEEL_KEY);
    RectF face = drawFace(hub, editTarget == WHEEL_CONTROL, false);
    canvas.icon(ICONS[TouchLayout::MORE], face.centerX(), face.centerY(), std::min(face.width(), face.height()) * .5f, SILVER_LIGHT);
    if (wheelHidden) {
        canvas.popOpacity();
        drawHiddenBadge(hub);
    }
}

RectF Overlay::wheelRect(float x, float y, float size) const {
    float halfX = size * wheel->unitX / 2, halfY = size * wheel->unitY / 2;
    return RectF(x - halfX, y - halfY, x + halfX, y + halfY);
}

void Overlay::drawEditAction(const RectF& bounds, const std::wstring& label, bool primary, bool pressed) {
    RectF face = drawFace(bounds, primary, pressed);
    float size = dp(14);
    float width = canvas.measure(label, size, Weight::Medium);
    if (width > bounds.width() * .85f) size *= bounds.width() * .85f / width;
    FontMetrics m = canvas.metrics(size, Weight::Medium);
    canvas.text(label, face.centerX(), face.centerY() - (m.ascent + m.descent) / 2, size, Weight::Medium, SILVER_LIGHT, Align::Center);
}

bool Overlay::isActiveKey(int key) const {
    switch (key) {
        case TouchLayout::INSPECT: return input->isInspectMode();
        case TouchLayout::MORE: return nextModifier != 0;
        case TouchLayout::JUMP: return diving;
        default: return false;
    }
}

void Overlay::drawKey(int key) {
    const RectF& rect = buttons[key];
    bool active = isActiveKey(key), pressed = input->isPressed(ZONES[key]);
    RectF face = drawFace(rect, active, pressed);
    Icon icon = key == TouchLayout::JUMP && diving ? Icon::arrow_fat_line_down : ICONS[key];
    std::wstring label = key == TouchLayout::MORE && nextModifier ? modifierName() : labels[key];
    drawIconLabel(face, icon, label, active || pressed);
    if (key == TouchLayout::TARGET) {
        // Holding Target selects a nearby corpse. Show that second action on the key.
        float r = rect.width() * .17f, cx = face.right - r * .55f, cy = face.top + r * .55f;
        canvas.fillCircle(cx, cy, r, PANEL);
        canvas.strokeCircle(cx, cy, r, ACTIVE_EDGE, dp(1.2f));
        canvas.icon(Icon::skull, cx, cy, r * 1.25f, SILVER_LIGHT);
    }
}

RectF Overlay::drawFace(const RectF& rect, bool active, bool pressed) {
    float corner = std::min(dp(12), rect.width() * .24f), lip = dp(2.5f);
    canvas.fillRoundRect(rect, corner, LIP);
    float shift = pressed ? lip : 0;
    RectF face(rect.left, rect.top + shift, rect.right, rect.bottom - lip + shift);
    bool blue = active || pressed;
    canvas.fillRoundRectGradient(face, corner, blue ? ACTIVE_TOP : KEY_TOP, blue ? ACTIVE_BOTTOM : KEY_BOTTOM);
    canvas.strokeRoundRect(face, corner, blue ? ACTIVE_EDGE : KEY_EDGE, dp(1.2f));
    return face;
}

void Overlay::drawIconLabel(const RectF& area, Icon icon, const std::wstring& label, bool active) {
    float size = layout->textSize;
    float width = canvas.measure(label, size, Weight::Medium);
    if (width > area.width() * .9f) size = size * area.width() * .9f / width;
    float iconSize = std::min(area.width(), area.height()) * .42f, gap = area.height() * .05f;
    float top = area.centerY() - (iconSize + gap + size) / 2;
    canvas.icon(icon, area.centerX(), top + iconSize / 2, iconSize, icon == Icon::flip_phone ? 0 : active ? WHITE : SILVER_LIGHT);
    FontMetrics m = canvas.metrics(size, Weight::Medium);
    canvas.text(label, area.centerX(), top + iconSize + gap - m.ascent * .92f, size, Weight::Medium, active ? WHITE : SILVER,
                Align::Center);
}

void Overlay::drawSwitch() {
    const RectF& play = buttons[TouchLayout::PLAY];
    const RectF& menus = buttons[TouchLayout::MENUS];
    RectF whole(std::min(play.left, menus.left), std::min(play.top, menus.top), std::max(play.right, menus.right),
                std::max(play.bottom, menus.bottom));
    RectF outer = drawFace(whole, false, false);
    bool horizontal = menus.left >= play.right - 1;
    for (int key : {TouchLayout::PLAY, TouchLayout::MENUS}) {
        RectF segment = buttons[key];
        if (!segment.intersect(outer)) continue;
        bool current = (key == TouchLayout::MENUS) == input->isUiMode();
        bool pressed = !current && input->isPressed(ZONES[key]);
        if (current || pressed) {
            float inset = dp(3), corner = std::min(dp(10), segment.width() * .22f);
            RectF fill(segment.left + inset, segment.top + inset, segment.right - inset, segment.bottom - inset);
            canvas.fillRoundRectGradient(fill, corner, ACTIVE_TOP, ACTIVE_BOTTOM, pressed ? 140 / 255.f : 1);
            canvas.strokeRoundRect(fill, corner, ACTIVE_EDGE, dp(1.2f));
        }
        drawIconLabel(segment, ICONS[key], labels[key], current);
    }
    // A hairline between the halves keeps them readable as two choices.
    if (horizontal) canvas.line(menus.left, outer.top + outer.height() * .2f, menus.left, outer.bottom - outer.height() * .2f, KEY_EDGE, dp(1));
    else canvas.line(outer.left + outer.width() * .2f, menus.top, outer.right - outer.width() * .2f, menus.top, KEY_EDGE, dp(1));
}

void Overlay::drawHandle() {
    const RectF& rect = buttons[TouchLayout::HANDLE];
    RectF face = drawFace(rect, false, input->isPressed(Zone::HANDLE));
    float h = face.height(), iconSize = h * .7f;
    canvas.icon(Icon::flip_phone, face.left + h * .55f, face.centerY(), iconSize, 0);
    canvas.icon(Icon::caret_down, face.right - h * .42f, face.centerY(), h * .42f, SILVER_LIGHT);
    float size = std::min(dp(13), h * .34f);
    FontMetrics m = canvas.metrics(size, Weight::Medium);
    float labelX = (face.left + h * .95f + face.right - h * .7f) / 2;
    canvas.text(labels[TouchLayout::HANDLE], labelX, face.centerY() - (m.ascent + m.descent) / 2, size, Weight::Medium,
                SILVER_LIGHT, Align::Center);
}

void Overlay::drawStick() {
    canvas.fillCircle(stickX, stickY, radius, 0x59091628);
    canvas.strokeCircle(stickX, stickY, radius, input->isAutoRunning() ? BLUE_LIGHT : 0xB38CC4F7, dp(2));
    // Small arrows at the four edges, like the controller overlay's D-pad.
    float tip = radius * .9f, base = radius * .76f, half = radius * .08f;
    for (int i = 0; i < 4; i++) {
        float dx = i == 1 ? 1.f : i == 3 ? -1.f : 0.f, dy = i == 0 ? -1.f : i == 2 ? 1.f : 0.f;
        canvas.fillTriangle(stickX + dx * tip, stickY + dy * tip, stickX + dx * base - dy * half, stickY + dy * base + dx * half,
                            stickX + dx * base + dy * half, stickY + dy * base - dx * half, 0x80EFF4F8);
    }
    if (input->isRunLockShown()) {
        // Hold on the runner until it turns blue, then release to keep running.
        float cx = stickX, cy = stickY - radius * TouchInput::RUN_LOCK_OFFSET, r = radius * TouchInput::RUN_LOCK_RADIUS;
        bool armed = input->isRunLockArmed();
        canvas.line(cx, stickY - radius, cx, cy + r, 0x998CC4F7, dp(2), dp(4), dp(4));
        if (armed) canvas.fillCircleGradient(cx, cy, r, ACTIVE_TOP, ACTIVE_BOTTOM);
        else canvas.fillCircle(cx, cy, r, PANEL);
        canvas.strokeCircle(cx, cy, r, ACTIVE_EDGE, dp(2));
        canvas.icon(Icon::person_simple_run, cx, cy, r * 1.15f, WHITE);
    }
    float knob = radius * .38f;
    canvas.fillCircleGradient(knobX, knobY, knob, ACTIVE_TOP, ACTIVE_BOTTOM);
    canvas.strokeCircle(knobX, knobY, knob, ACTIVE_EDGE, dp(1.5f));
    if (input->isAutoRunning()) canvas.icon(Icon::person_simple_run, knobX, knobY, knob * 1.1f, WHITE);
}

void Overlay::drawModeBadge() {
    bool inspect = input->isInspectMode();
    int key = inspect ? TouchLayout::INSPECT : TouchLayout::MENUS;
    const std::wstring& label = labels[key];
    float h = std::min(dp(30), layout->side * .62f), pad = h * .38f, iconSize = h * .58f;
    float size = h * .46f;
    float w = pad * 2.4f + iconSize + canvas.measure(label, size, Weight::Medium);
    const Bounds& toolbar = layout->toolbar;
    float left, top;
    if (layout->column) {
        left = toolbar.right - w;
        top = toolbar.bottom + layout->side * TouchLayout::GAP;
    } else {
        left = toolbar.left - layout->side * TouchLayout::GAP - w;
        top = (toolbar.top + toolbar.bottom - h) / 2;
    }
    left = std::max(dp(4), left);
    RectF badge(left, top, left + w, top + h);
    uint32_t accent = inspect ? SILVER_LIGHT : BLUE_LIGHT;
    canvas.fillRoundRect(badge, h / 2, PANEL);
    canvas.strokeRoundRect(badge, h / 2, accent, dp(1.5f));
    canvas.icon(ICONS[key], left + pad + iconSize / 2, badge.centerY(), iconSize, accent);
    FontMetrics m = canvas.metrics(size, Weight::Medium);
    canvas.text(label, left + pad * 1.4f + iconSize, badge.centerY() - (m.ascent + m.descent) / 2, size, Weight::Medium,
                SILVER_LIGHT, Align::Left);
}

void Overlay::drawBanner(long long age) {
    MenuSize menuSize(*this);
    float alpha = std::min(1.f, std::min(age / 150.f, (BANNER_MS - age) / 400.f));
    Bounds vp = viewport();
    float titleSize = dp(15), hintSize = dp(12.5f), iconSize = dp(24), pad = dp(12);
    float titleWidth = canvas.measure(bannerTitle, titleSize, Weight::Bold);
    float maxText = vp.width() * .82f - iconSize - 3 * pad;
    float hintWidth = bannerHint.empty() ? 0 : canvas.measure(bannerHint, hintSize, Weight::Medium);
    if (hintWidth > maxText) {
        hintSize *= maxText / hintWidth;
        hintWidth = maxText;
    }
    float width = 3 * pad + iconSize + std::max(titleWidth, hintWidth);
    float height = pad * 1.6f + titleSize + (bannerHint.empty() ? 0 : hintSize * 1.35f);
    // Over the world while playing. In Menus, over the unused action bars so windows stay readable.
    float cx = vp.left + vp.width() / 2;
    float top = input->isUiMode() ? std::min(vp.bottom, (float)canvas.height()) - height - dp(14) : vp.top + vp.height() * .27f;
    RectF box(cx - width / 2, top, cx + width / 2, top + height);
    animAreas.push_back(RectF(box.left - dp(2), box.top - dp(2), box.right + dp(2), box.bottom + dp(2)));
    int a = (int)(255 * alpha);
    canvas.fillRoundRect(box, dp(14), withAlpha(PANEL, (int)(0xF2 * alpha)));
    canvas.strokeRoundRect(box, dp(14), withAlpha(ACTIVE_EDGE, a), dp(1.5f));
    canvas.icon(bannerIcon, box.left + pad + iconSize / 2, box.centerY(), iconSize, bannerIcon == Icon::flip_phone ? 0 : SILVER_LIGHT, alpha);
    float x = box.left + 2 * pad + iconSize, y = box.top + pad * .8f;
    canvas.text(bannerTitle, x, y - canvas.metrics(titleSize, Weight::Bold).ascent, titleSize, Weight::Bold, withAlpha(WHITE, a), Align::Left);
    if (!bannerHint.empty())
        canvas.text(bannerHint, x, y + titleSize * 1.15f - canvas.metrics(hintSize, Weight::Medium).ascent, hintSize, Weight::Medium,
                    withAlpha(SILVER, a), Align::Left);
}

void Overlay::drawGuide() {
    canvas.fillRect(RectF(0, 0, (float)canvas.width(), (float)canvas.height()), 0xB8071C39);
    bool menus = input->isUiMode();
    if (menus) drawModeBadge();
    for (int i = 0; i < TouchLayout::COUNT; i++) {
        if (buttons[i].isEmpty() || i == TouchLayout::HANDLE) continue;
        RectF outline = buttons[i];
        outline.inset(-dp(3), -dp(3));
        canvas.strokeRoundRect(outline, dp(12), BLUE_LIGHT, dp(2));
    }
    for (int i = 0; i < TouchLayout::COUNT; i++) {
        if (buttons[i].isEmpty() || i == TouchLayout::MENUS || i == TouchLayout::HANDLE) continue;
        if (i == TouchLayout::PLAY) drawSwitch();
        else drawKey(i);
    }
    Bounds vp = viewport();
    if (!menus) {
        auto rects = TouchInput::cameraRects(vp.width(), vp.height());
        for (auto& rect : rects) {
            RectF area(vp.left + rect[0] * vp.width(), vp.top + rect[1] * vp.height(), vp.left + rect[2] * vp.width(),
                       vp.top + rect[3] * vp.height());
            canvas.dashedRoundRect(area, dp(10), SILVER_LIGHT, dp(2), dp(8), dp(6));
        }
        auto& first = rects[0];
        pill(L"Drag to look \u00b7 Pinch to zoom", vp.left + (first[0] + first[2]) / 2 * vp.width(),
             vp.top + (first[1] + first[3]) / 2 * vp.height(), 0, 0);
        drawStick();
        canvas.strokeCircle(stickX, stickY, radius * 1.2f, BLUE_LIGHT, dp(2));
        pill(L"Move \u00b7 Hold on the runner, then release to auto run", stickX, stickY - radius * 1.2f - dp(8), 0, 1);
        const wchar_t* thumbs[] = {L"Tap: next enemy \u00b7 Hold: nearby corpse", L"Talk, loot or interact with your target",
                                   L"Hold to swim up"};
        for (int i = 0; i < 3; i++) {
            const RectF& key = buttons[TouchLayout::TARGET + i];
            if (!key.isEmpty()) pill(thumbs[i], key.left - dp(10), key.centerY(), 1, 0);
        }
    }
    std::vector<const wchar_t*> legend = menus
        ? std::vector<const wchar_t*>{L"Play: back to moving, looking and fighting", L"Keyboard: chat, names and search boxes",
                                      L"Inspect: read tooltips without clicking", L"Menu: every window, target choice and touch setting",
                                      L"Esc: cancel a spell, clear the target or close a window"}
        : std::vector<const wchar_t*>{L"Menus: tap, drag and scroll windows without moving",
                                      L"Menu: every window, target choice and touch setting",
                                      L"Map and Bags keep Play. Tap Menus to drag items",
                                      L"Esc: cancel a spell, clear the target or close a window"};
    // Toolbar notes stack beside the toolbar: below a top row, or left of a rail column.
    const Bounds& toolbar = layout->toolbar;
    float line = dp(30);
    for (size_t i = 0; i < legend.size(); i++) {
        if (layout->column) pill(legend[i], toolbar.left - dp(10), toolbar.top + line * (i + .5f), 1, 0);
        else pill(legend[i], toolbar.right, toolbar.bottom + dp(10) + line * i, 1, -1);
    }
    float cx = vp.left + vp.width() / 2;
    pill(menus ? L"Tap to click \u00b7 Hold to right-click \u00b7 Drag items and windows \u00b7 Two fingers to scroll"
               : L"Tap the game to click \u00b7 Hold to right-click \u00b7 Hold a hotbar slot to change it",
         cx, vp.top + vp.height() * (menus ? .5f : .8f), 0, 0);
    pill(L"Tap anywhere to continue", cx, canvas.height() - dp(12), 0, 1);
}

void Overlay::pill(const std::wstring& label, float x, float y, int alignX, int alignY) {
    float size = dp(12.5f), padX = dp(10), padY = dp(6);
    float maxWidth = canvas.width() * .6f, width = canvas.measure(label, size, Weight::Medium);
    if (width > maxWidth) {
        size *= maxWidth / width;
        width = maxWidth;
    }
    float w = width + 2 * padX, h = size + 2 * padY;
    float left = alignX == 0 ? x - w / 2 : x - w;
    float top = alignY == 0 ? y - h / 2 : alignY == 1 ? y - h : y;
    left = std::max(dp(4), std::min(canvas.width() - dp(4) - w, left));
    top = std::max(dp(4), std::min(canvas.height() - dp(4) - h, top));
    RectF box(left, top, left + w, top + h);
    canvas.fillRoundRect(box, h / 2, PANEL);
    canvas.strokeRoundRect(box, h / 2, ACTIVE_EDGE, dp(1.2f));
    canvas.text(label, left + padX, top + padY - canvas.metrics(size, Weight::Medium).ascent * .95f, size, Weight::Medium,
                SILVER_LIGHT, Align::Left);
}

// --- The touch menu, as MobileTouchMenu -----------------------------------------------------

void Overlay::layoutMenu() {
    MenuSize menuSize(*this);
    menuHits.clear();
    float W = (float)canvas.width(), H = (float)canvas.height();
    float railRight = dp(184);
    float y = dp(6) + dp(40) + dp(4) + dp(1) + dp(2);
    for (int i = 0; i < (int)Category::COUNT; i++) {
        y += dp(4);
        menuHits.push_back({0, i, RectF(dp(6), y, railRight - dp(6), y + dp(44))});
        y += dp(44);
    }
    menuHits.push_back({1, 0, RectF(dp(6), H - dp(6) - dp(44), railRight - dp(6), H - dp(6))});
    // The LCD screen and its grid.
    RectF content(railRight + dp(8), dp(8), W - dp(8), H - dp(8));
    RectF screen(content.left + dp(7), content.top + dp(7), content.right - dp(7), content.bottom - dp(9));
    RectF inner(screen.left + dp(14), screen.top + dp(10), screen.right - dp(14), screen.bottom - dp(6));
    float hintTop = inner.top + dp(26) * 1.3f + dp(6);
    float hintHeight = dp(12) * 2.8f;
    menuGrid = RectF(inner.left, hintTop + hintHeight + dp(8), inner.right, inner.bottom);
    float widthDp = W / density - 184 - 60;
    int columns = std::max(3, std::min(6, (int)(widthDp / 128)));
    float tileWidth = menuGrid.width() / columns;
    int index = 0;
    for (int a = 0; a < (int)Action::COUNT; a++) {
        if (ACTIONS[a].category != menuCategory) continue;
        int row = index / columns, column = index % columns;
        float left = menuGrid.left + column * tileWidth + dp(4);
        float top = menuGrid.top + row * dp(92) + dp(4) - menuScroll;
        menuHits.push_back({2, a, RectF(left, top, left + tileWidth - dp(8), top + dp(84))});
        index++;
    }
    int rows = (index + columns - 1) / columns;
    menuContent = rows * dp(92);
}

void Overlay::drawMenu() {
    MenuSize menuSize(*this);
    float W = (float)canvas.width(), H = (float)canvas.height();
    RectF all(0, 0, W, H);
    canvas.fillRoundRectGradient(all, 0, 0xFF153B66, 0xFF071C39);
    float railRight = dp(184);
    // Brand.
    canvas.icon(Icon::flip_phone, dp(6) + dp(4) + dp(15), dp(6) + dp(20), dp(30), 0);
    FontMetrics brand = canvas.metrics(dp(14), Weight::Black);
    canvas.text(L"WeHavePhones", dp(6) + dp(4) + dp(30) + dp(6), dp(6) + dp(20) - (brand.ascent + brand.descent) / 2, dp(14),
                Weight::Black, 0xFFE5EFF9, Align::Left);
    canvas.line(dp(20), dp(6) + dp(44), railRight - dp(20), dp(6) + dp(44), 0x66617C5C, dp(1));
    for (auto& hit : menuHits) {
        if (hit.kind == 2) continue;
        bool selected = hit.kind == 0 && hit.index == (int)menuCategory;
        bool pressed = menuPressed >= 0 && &hit == &menuHits[menuPressed];
        RectF face = drawFace(hit.rect, selected, pressed);
        Icon icon = hit.kind == 0 ? CATEGORIES[hit.index].icon : Icon::x;
        const wchar_t* label = hit.kind == 0 ? CATEGORIES[hit.index].title : L"Close";
        canvas.icon(icon, face.left + dp(12) + dp(11), face.centerY(), dp(22), 0xFFE5EFF9);
        FontMetrics m = canvas.metrics(dp(14), Weight::Medium);
        canvas.text(label, face.left + dp(12) + dp(22) + dp(10), face.centerY() - (m.ascent + m.descent) / 2, dp(14),
                    Weight::Medium, 0xFFE5EFF9, Align::Left);
    }
    // The LCD frame.
    RectF content(railRight + dp(8), dp(8), W - dp(8), H - dp(8));
    canvas.fillRoundRect(content, dp(20), 0xFF5D738B);
    RectF bezel(content.left + dp(1), content.top + dp(1), content.right - dp(1), content.bottom - dp(3));
    canvas.fillRoundRectGradient(bezel, dp(19), 0xFFE6EDF3, 0xFFAFBECD);
    canvas.strokeRoundRect(bezel, dp(19), 0xFFF0F5FA, dp(1));
    RectF screen(content.left + dp(7), content.top + dp(7), content.right - dp(7), content.bottom - dp(9));
    canvas.fillRoundRectGradient(screen, dp(13), 0xFFBCD0A6, 0xFFB0C799);
    RectF inner(screen.left + dp(14), screen.top + dp(10), screen.right - dp(14), screen.bottom - dp(6));
    // Header: the category and the current mode.
    const CategoryDef& category = CATEGORIES[(int)menuCategory];
    std::wstring mode = L"Now in " + modeName();
    float chipSize = dp(12), chipWidth = canvas.measure(mode, chipSize, Weight::Medium) + dp(20), chipHeight = chipSize + dp(14);
    float headerHeight = dp(26) * 1.3f;
    RectF chip(inner.right - chipWidth, inner.top + (headerHeight - chipHeight) / 2, inner.right,
               inner.top + (headerHeight + chipHeight) / 2);
    RectF chipFace = drawFace(chip, true, false);
    FontMetrics cm = canvas.metrics(chipSize, Weight::Medium);
    canvas.text(mode, chipFace.centerX(), chipFace.centerY() - (cm.ascent + cm.descent) / 2, chipSize, Weight::Medium, WHITE, Align::Center);
    FontMetrics tm = canvas.metrics(dp(26), Weight::Bold);
    canvas.text(category.title, inner.left, inner.top + headerHeight / 2 - (tm.ascent + tm.descent) / 2, dp(26), Weight::Bold,
                0xFF0B2842, Align::Left);
    float hintTop = inner.top + headerHeight + dp(6);
    canvas.textBox(category.hint, RectF(inner.left, hintTop, inner.right, hintTop + dp(12) * 2.8f), dp(12), Weight::Medium,
                   0xFF385447, Align::Left, false, 2);
    // Tiles, clipped to the grid.
    canvas.pushOpacity(menuGrid, 1);
    for (size_t i = 0; i < menuHits.size(); i++) {
        auto& hit = menuHits[i];
        if (hit.kind != 2) continue;
        Action action = (Action)hit.index;
        bool active = isActive(action), pressed = menuPressed == (int)i;
        uint32_t textColor = active ? WHITE : 0xFF0B2842;
        RectF rect = hit.rect;
        canvas.fillRoundRect(rect, dp(10), 0xFF06162D);
        RectF face(rect.left + dp(1), rect.top + dp(1) + (pressed ? dp(2) : 0), rect.right - dp(1), rect.bottom - dp(3) + (pressed ? dp(2) : 0));
        if (active || pressed) canvas.fillRoundRectGradient(face, dp(9), 0xFF2272BA, 0xFF1059AF);
        else canvas.fillRoundRectGradient(face, dp(9), 0xFFF0F4F8, 0xFFABBBCD);
        canvas.strokeRoundRect(face, dp(9), active || pressed ? 0xFF75BDF4 : 0xFF74889F, dp(1));
        if (active || pressed) textColor = WHITE;
        float iconSize = dp(28);
        std::wstring label = ACTIONS[hit.index].label;
        float labelSize = dp(14);
        RectF textArea(face.left + dp(6), 0, face.right - dp(6), 0);
        float lineHeight = labelSize * 1.35f;
        int lines = canvas.measure(label, labelSize, Weight::Medium) > textArea.width() ? 2 : 1;
        float block = iconSize + dp(4) + lineHeight * lines;
        float top = face.centerY() - block / 2;
        canvas.icon(ACTIONS[hit.index].icon, face.centerX(), top + iconSize / 2, iconSize, textColor);
        textArea.top = top + iconSize + dp(4);
        textArea.bottom = textArea.top + lineHeight * lines + dp(2);
        canvas.textBox(label, textArea, labelSize, Weight::Medium, textColor, Align::Center, false, 2);
    }
    canvas.popOpacity();
}

void Overlay::menuTouch(TouchAction action, int id, float x, float y) {
    if (action == TouchAction::DOWN) {
        menuPointer = id;
        menuDownX = x;
        menuDownY = y;
        menuDownScroll = menuScroll;
        menuMoved = false;
        menuPressed = -1;
        for (size_t i = 0; i < menuHits.size(); i++) {
            auto& hit = menuHits[i];
            if (hit.kind == 2 && !menuGrid.contains(x, y)) continue;
            if (hit.rect.contains(x, y)) menuPressed = (int)i;
        }
    } else if (action == TouchAction::MOVE && id == menuPointer) {
        if (!menuMoved && std::hypot(x - menuDownX, y - menuDownY) > touchSlop) {
            menuMoved = true;
            menuPressed = -1;
        }
        if (menuMoved && menuGrid.contains(menuDownX, menuDownY)) {
            float limit = std::max(0.f, menuContent - menuGrid.height());
            menuScroll = std::max(0.f, std::min(limit, menuDownScroll - (y - menuDownY)));
            layoutMenu();
        }
    } else if ((action == TouchAction::UP || action == TouchAction::POINTER_UP) && id == menuPointer) {
        int pressed = menuPressed;
        menuPointer = menuPressed = -1;
        if (pressed >= 0 && pressed < (int)menuHits.size() && menuHits[pressed].rect.contains(x, y) && !menuMoved) {
            MenuHit hit = menuHits[pressed];
            if (hit.kind == 0) {
                menuCategory = (Category)hit.index;
                menuScroll = 0;
                layoutMenu();
            } else if (hit.kind == 1) dismissMenu();
            else {
                dismissMenu();
                // Let the game settle before the bindings arrive, as the Android menu does.
                Action chosen = (Action)hit.index;
                schedule(180, [this, chosen] { runAction(chosen); });
            }
        }
        writeTestLayout();
    }
    invalidate();
}

}  // namespace touch
