// End-to-end check of the Windows overlay with real Windows touch input.
//
// Opens a stand-in game window, starts WeHavePhonesTouch.exe over it and injects touches through
// a synthetic touch device, the same API Apollo and Sunshine use for a tablet's touches. The
// stand-in records the keys and mouse input the overlay sends, which must match the Android
// bindings for the touch addon.
//   e2e.exe <path to WeHavePhonesTouch.exe>
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <filesystem>
#include <fstream>
#include <sstream>
#include <string>
#include <vector>

#include "../src/TouchInput.h"

namespace fs = std::filesystem;

static HWND game, other;
static int originX = 60, originY = 60, width = 1280, height = 720;
static std::vector<std::string> events;
static int failures;

static void check(bool result, const std::string& message) {
    std::printf("%s %s\n", result ? "  ok  " : "  FAIL", message.c_str());
    if (!result) failures++;
}

static LRESULT CALLBACK gameProc(HWND hwnd, UINT message, WPARAM wParam, LPARAM lParam) {
    char line[96];
    switch (message) {
        case WM_KEYDOWN:
        case WM_SYSKEYDOWN:
            if (!(lParam & (1 << 30))) {  // not a repeat
                std::snprintf(line, sizeof line, "down:%02X", (unsigned)wParam);
                events.push_back(line);
            }
            return 0;
        case WM_KEYUP:
        case WM_SYSKEYUP:
            std::snprintf(line, sizeof line, "up:%02X", (unsigned)wParam);
            events.push_back(line);
            return 0;
        case WM_LBUTTONDOWN:
        case WM_RBUTTONDOWN:
            std::snprintf(line, sizeof line, "%s:%d,%d", message == WM_LBUTTONDOWN ? "left" : "right", (short)LOWORD(lParam),
                          (short)HIWORD(lParam));
            events.push_back(line);
            return 0;
        case WM_LBUTTONUP:
            events.push_back("leftup");
            return 0;
        case WM_MOUSEWHEEL:
            events.push_back("wheel");
            return 0;
        case WM_POINTERDOWN:
            events.push_back("touch-reached-game");
            break;
        case WM_PAINT: {
            PAINTSTRUCT ps;
            HDC dc = BeginPaint(hwnd, &ps);
            HBRUSH sky = CreateSolidBrush(RGB(70, 110, 150));
            FillRect(dc, &ps.rcPaint, sky);
            DeleteObject(sky);
            EndPaint(hwnd, &ps);
            return 0;
        }
    }
    return DefWindowProcW(hwnd, message, wParam, lParam);
}

static void pump(DWORD ms) {
    DWORD end = GetTickCount() + ms;
    MSG msg;
    do {
        while (PeekMessageW(&msg, nullptr, 0, 0, PM_REMOVE)) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
        }
        Sleep(5);
    } while ((int)(end - GetTickCount()) > 0);
}

static bool has(const std::string& event) { return std::find(events.begin(), events.end(), event) != events.end(); }
static bool hasPrefix(const std::string& prefix) {
    for (auto& e : events) if (e.rfind(prefix, 0) == 0) return true;
    return false;
}
static std::string joined() {
    std::string out;
    for (auto& e : events) out += e + " ";
    return out;
}

// --- The overlay's test layout, in screen pixels -----------------------------------------------

static fs::path layoutFile;

static std::string layoutText() {
    std::ifstream in(layoutFile, std::ios::binary);
    std::ostringstream out;
    out << in.rdbuf();
    return out.str();
}

static bool numbers(const std::string& json, const std::string& name, float* out, int count) {
    size_t at = json.find("\"" + name + "\":[");
    if (at == std::string::npos) return false;
    const char* p = json.c_str() + json.find('[', at) + 1;
    for (int i = 0; i < count; i++) {
        char* end;
        out[i] = std::strtof(p, &end);
        if (end == p) return false;
        p = end + 1;
    }
    return true;
}

static std::string mode() {
    std::string json = layoutText();
    size_t at = json.find("\"mode\":\"");
    if (at == std::string::npos) return "";
    at += 8;
    return json.substr(at, json.find('"', at) - at);
}

static bool waitFor(const std::string& part, DWORD ms = 3000) {
    DWORD end = GetTickCount() + ms;
    while ((int)(end - GetTickCount()) > 0) {
        if (layoutText().find(part) != std::string::npos) return true;
        pump(20);
    }
    return false;
}

static bool center(const std::string& name, POINT& out) {
    float r[4];
    if (!numbers(layoutText(), name, r, 4)) return false;
    out = POINT{(LONG)((r[0] + r[2]) / 2), (LONG)((r[1] + r[3]) / 2)};
    return true;
}

/** Saves the game area as a bitmap when WHP_E2E_SHOTS names a folder, to look at the drawing. */
static void shot(const char* name) {
    char folder[MAX_PATH];
    if (!GetEnvironmentVariableA("WHP_E2E_SHOTS", folder, MAX_PATH)) return;
    pump(250);
    HDC screen = GetDC(nullptr), dc = CreateCompatibleDC(screen);
    BITMAPINFO info{};
    info.bmiHeader = {sizeof(BITMAPINFOHEADER), width, -height, 1, 32, BI_RGB};
    void* bits = nullptr;
    HBITMAP bitmap = CreateDIBSection(screen, &info, DIB_RGB_COLORS, &bits, nullptr, 0);
    HGDIOBJ old = SelectObject(dc, bitmap);
    BitBlt(dc, 0, 0, width, height, screen, originX, originY, SRCCOPY | CAPTUREBLT);
    SelectObject(dc, old);
    BITMAPFILEHEADER file{0x4D42};
    DWORD size = width * height * 4;
    file.bfOffBits = sizeof file + sizeof(BITMAPINFOHEADER);
    file.bfSize = file.bfOffBits + size;
    std::ofstream out(std::string(folder) + "\\" + name + ".bmp", std::ios::binary);
    out.write(reinterpret_cast<char*>(&file), sizeof file);
    out.write(reinterpret_cast<char*>(&info.bmiHeader), sizeof(BITMAPINFOHEADER));
    out.write(static_cast<char*>(bits), size);
    DeleteObject(bitmap);
    DeleteDC(dc);
    ReleaseDC(nullptr, screen);
}

// --- Touches --------------------------------------------------------------------------------------

static HSYNTHETICPOINTERDEVICE device;

/** Brings a window of this test to the front, even while another program holds the foreground. */
static bool bringToFront(HWND window) {
    HWND front = GetForegroundWindow();
    DWORD frontThread = GetWindowThreadProcessId(front, nullptr), self = GetCurrentThreadId();
    bool attached = front && frontThread != self && AttachThreadInput(self, frontThread, TRUE);
    BringWindowToTop(window);
    SetForegroundWindow(window);
    SetFocus(window);
    if (attached) AttachThreadInput(self, frontThread, FALSE);
    pump(300);
    return GetForegroundWindow() == window;
}

static void inject(int x, int y, POINTER_FLAGS flags) {
    // Touches land on whatever is on screen, so they go out only while this test's own window is in front.
    HWND front = GetForegroundWindow();
    if (front != game && (!other || front != other)) {
        std::printf("  test window lost the foreground: touch not sent\n");
        failures++;
        return;
    }
    POINTER_TYPE_INFO info{};
    info.type = PT_TOUCH;
    POINTER_TOUCH_INFO& t = info.touchInfo;
    t.pointerInfo.pointerType = PT_TOUCH;
    t.pointerInfo.pointerId = 0;
    t.pointerInfo.ptPixelLocation = {x, y};
    t.pointerInfo.pointerFlags = flags;
    t.touchMask = TOUCH_MASK_CONTACTAREA;
    t.rcContact = {x - 4, y - 4, x + 4, y + 4};
    if (!InjectSyntheticPointerInput(device, &info, 1)) std::printf("  touch injection failed: %lu\n", GetLastError());
}

static void down(POINT p) { inject(p.x, p.y, POINTER_FLAG_DOWN | POINTER_FLAG_INRANGE | POINTER_FLAG_INCONTACT); }
static void move(POINT p) { inject(p.x, p.y, POINTER_FLAG_UPDATE | POINTER_FLAG_INRANGE | POINTER_FLAG_INCONTACT); }
static void up(POINT p) { inject(p.x, p.y, POINTER_FLAG_UP); }

static void tap(POINT p, DWORD hold = 40) {
    down(p);
    // Windows cancels an injected contact that goes without updates, so a held finger repeats
    // its position, as Sunshine and Apollo do for a still finger on the tablet.
    for (DWORD held = 0; held < hold; held += 30) {
        pump(std::min<DWORD>(30, hold - held));
        move(p);
    }
    up(p);
    pump(250);
}

static void slide(POINT from, POINT to, int steps, DWORD hold = 0) {
    down(from);
    pump(30);
    for (int i = 1; i <= steps; i++) {
        move(POINT{from.x + (to.x - from.x) * i / steps, from.y + (to.y - from.y) * i / steps});
        pump(16);
    }
    pump(hold);
    up(to);
    pump(250);
}

int main(int argc, char** argv) {
    SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    if (argc < 2) {
        std::printf("usage: e2e <WeHavePhonesTouch.exe>\n");
        return 2;
    }
    width = std::min(width, GetSystemMetrics(SM_CXSCREEN) - 2 * originX);
    height = width * 9 / 16;

    HINSTANCE instance = GetModuleHandleW(nullptr);
    WNDCLASSW wc{};
    wc.lpfnWndProc = gameProc;
    wc.hInstance = instance;
    wc.lpszClassName = L"WHPTouchE2EGame";
    wc.hCursor = LoadCursor(nullptr, IDC_ARROW);
    RegisterClassW(&wc);
    game = CreateWindowExW(0, wc.lpszClassName, L"Stand-in game", WS_POPUP | WS_VISIBLE, originX, originY, width, height, nullptr,
                           nullptr, instance, nullptr);
    // Windows keeps the foreground with a program the user is typing in. Wait for a quiet moment.
    bool front = false;
    for (int attempt = 0; attempt < 60 && !(front = bringToFront(game)); attempt++) pump(200);
    if (!front) {
        std::printf("The stand-in game could not take the foreground. Leave the desktop alone and run again.\n");
        return 2;
    }
    check(true, "the stand-in game is in front");

    fs::path dir = fs::temp_directory_path() / ("wehavephones-touch-e2e-" + std::to_string(GetCurrentProcessId()));
    fs::create_directories(dir);
    fs::path config = dir / "touch-settings.ini";
    layoutFile = dir / "layout.json";
    { std::ofstream(config) << "guide_seen_menus=true\nguide_seen_play=true\ncamera_speed=1\n"; }
    std::wstring command = L"\"" + fs::path(argv[1]).wstring() + L"\" --no-addon --game-class WHPTouchE2EGame --config \"" +
                           config.wstring() + L"\" --test-layout \"" + layoutFile.wstring() + L"\"";
    STARTUPINFOW si{sizeof si};
    PROCESS_INFORMATION pi{};
    if (!CreateProcessW(nullptr, command.data(), nullptr, nullptr, FALSE, 0, nullptr, nullptr, &si, &pi)) {
        std::printf("could not start %s\n", argv[1]);
        return 2;
    }
    AllowSetForegroundWindow(pi.dwProcessId);
    device = CreateSyntheticPointerDevice(PT_TOUCH, 1, POINTER_FEEDBACK_NONE);
    if (!device) {
        std::printf("CreateSyntheticPointerDevice failed: %lu\n", GetLastError());
        TerminateProcess(pi.hProcess, 1);
        return 2;
    }

    std::printf("Starting the overlay\n");
    check(waitFor("\"visible\":true", 5000), "the controls cover the game while it is in front");
    float viewport[4];
    numbers(layoutText(), "viewport", viewport, 4);
    check(viewport[0] == originX && viewport[1] == originY && viewport[2] == originX + width && viewport[3] == originY + height,
          "the overlay matches the game's client area");
    pump(300);
    check(mode() == "collapsed", "the game starts with only the Controls tab, for login screens");
    shot("1-collapsed");
    check(has("down:78") && has("down:10"), "showing the controls switches the addon to Menus with Shift+F9");

    std::printf("Opening the controls\n");
    POINT p;
    check(center("handle", p), "the Controls tab is on screen");
    events.clear();
    tap(p);
    check(waitFor("\"mode\":\"menus\""), "tapping the Controls tab opens the Menus toolbar");
    shot("2-menus");
    check(!has("touch-reached-game"), "the tap went to the overlay, not the game");
    check(center("play", p), "the Play switch is on screen");
    events.clear();
    tap(p);
    check(waitFor("\"mode\":\"play\""), "tapping Play switches to Play");
    pump(3500);  // let the mode banner fade
    shot("3-play");
    check(has("down:10") && has("down:78") && has("up:78"), "Play sends the addon's Shift+F9 mode binding");

    std::printf("Movement\n");
    float stick[3];
    check(numbers(layoutText(), "stick", stick, 3), "the stick is on screen");
    POINT stickCenter{(LONG)stick[0], (LONG)stick[1]};
    events.clear();
    down(stickCenter);
    pump(30);
    for (int i = 1; i <= 6; i++) {
        move(POINT{stickCenter.x, stickCenter.y - (LONG)(stick[2] * i / 6)});
        pump(16);
    }
    pump(100);
    check(has("down:57") && !has("up:57"), "pushing the stick up holds W");
    up(POINT{stickCenter.x, stickCenter.y - (LONG)stick[2]});
    pump(150);
    check(has("up:57"), "lifting the thumb releases W");
    check(!hasPrefix("left:") && !hasPrefix("right:"), "the stick never clicks the world");

    std::printf("Taps and holds on the world\n");
    float wheel[3] = {-1e6f, -1e6f, 0};
    numbers(layoutText(), "wheel", wheel, 3);
    POINT world{-1, -1};
    for (float fy : {.30f, .35f, .25f, .40f}) for (float fx : {.5f, .45f, .55f, .4f, .6f}) {
        float x = width * fx, y = height * fy;
        bool camera = touch::TouchInput::isCameraArea(x, y, (float)width, (float)height);
        bool nearWheel = std::hypot(originX + x - wheel[0], originY + y - wheel[1]) < wheel[2] * .5f;
        if (camera && !nearWheel && world.x < 0) world = POINT{originX + (LONG)x, originY + (LONG)y};
    }
    check(world.x >= 0, "the world has a camera area to test");
    events.clear();
    tap(world);
    std::string expected = "left:" + std::to_string(world.x - originX) + "," + std::to_string(world.y - originY);
    check(has(expected), "a tap clicks the game where the finger touched (" + expected + ")");
    check(!has("touch-reached-game"), "the game sees mouse input only, never the touch itself");
    events.clear();
    tap(world);
    check(has(expected) && !has("touch-reached-game"), "a second tap on the same spot also goes through the controls");
    events.clear();
    tap(world, 800);
    check(hasPrefix("right:") && !hasPrefix("left:"), "a long hold right-clicks without a left click");

    std::printf("Camera\n");
    events.clear();
    slide(world, POINT{world.x + 160, world.y + 20}, 12);
    check(has("down:7B") && has("up:7B"), "dragging the world holds the addon's F12 mouselook binding, then lets go");
    check(!hasPrefix("left:") && !hasPrefix("right:"), "a camera drag never clicks");
    pump(250);
    POINT cursor;
    GetCursorPos(&cursor);
    check(cursor.x == originX + 2 && cursor.y == originY + 2, "after the drag the pointer rests in the addon's corner frame");

    std::printf("Keys\n");
    events.clear();
    check(center("jump", p), "Jump is on screen");
    tap(p);
    check(has("down:20") && has("up:20"), "Jump sends Space");
    events.clear();
    check(center("target", p), "Target is on screen");
    tap(p);
    check(has("down:09") && has("up:09"), "Target sends Tab");
    events.clear();
    tap(p, 800);
    check(has("down:79") && !has("down:09"), "holding Target sends F10 for a nearby corpse, never Tab");
    events.clear();
    check(center("interact", p), "Use is on screen");
    tap(p);
    check(has("down:46"), "Use sends F");

    pump(600);  // let ripples and pulses finish
    shot("4-after-touches");
    std::printf("Menu\n");
    check(center("more", p), "Menu is on screen");
    tap(p);
    check(waitFor("\"menu\":true"), "Menu opens the touch menu");
    shot("5-menu");
    check(center("action4", p), "the Map tile is in the Windows category");
    events.clear();
    tap(p);
    pump(300);
    check(waitFor("\"menu\":false") && has("down:4D"), "the Map tile closes the menu and sends M");

    std::printf("Safety\n");
    // Another program covering the game, so the touch on Jump lands on it.
    other = CreateWindowExW(WS_EX_TOPMOST, L"STATIC", L"Another program", WS_POPUP | WS_VISIBLE, originX, originY, width, height,
                                 nullptr, nullptr, instance, nullptr);
    check(bringToFront(other), "another program is in front");
    check(waitFor("\"visible\":false"), "the controls hide while another program is in front");
    events.clear();
    check(center("jump", p), "the hidden layout still knows where Jump was");
    tap(p);
    check(!has("down:20"), "no key reaches the game while another program is in front");
    DestroyWindow(other);
    other = nullptr;
    bringToFront(game);
    check(waitFor("\"visible\":true"), "the controls return with the game");

    HWND messages = FindWindowW(L"WeHavePhonesTouchMessages", nullptr);
    if (messages) PostMessageW(messages, WM_CLOSE, 0, 0);
    if (WaitForSingleObject(pi.hProcess, 3000) != WAIT_OBJECT_0) TerminateProcess(pi.hProcess, 1);
    CloseHandle(pi.hProcess);
    CloseHandle(pi.hThread);
    DestroySyntheticPointerDevice(device);
    DestroyWindow(game);
    std::error_code error;
    fs::remove_all(dir, error);
    if (failures) std::printf("E2E FAIL (%d)\nLast events: %s\n", failures, joined().c_str());
    else std::printf("E2E PASS\n");
    return failures ? 1 : 0;
}
