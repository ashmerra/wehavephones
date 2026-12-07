// WeHavePhones Touch for Windows: the Android touch controls over World of Warcraft on a PC,
// for playing on a tablet through a game stream (Apollo or Sunshine with Moonlight or VoidLink)
// that passes the tablet's touches through as Windows touch input.
//
//   WeHavePhonesTouch.exe                 run in the tray and show the controls over the game
//   WeHavePhonesTouch.exe --prepare       install or refresh touch mode for every WoW install, then exit
//   WeHavePhonesTouch.exe --disable       turn touch mode off and restore the game's files, then exit
//
// Options: --wow <folder>, --config <file>, --game-class <class>, --test-layout <file>, --no-addon.
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <shellapi.h>
#include <shlobj.h>

#include <chrono>
#include <cstdio>
#include <fstream>
#include <memory>
#include <string>

#include "AddonSetup.h"
#include "Config.h"
#include "Injector.h"
#include "Overlay.h"
#include "Trace.h"
#include "resource.h"

using namespace touch;

namespace {

const UINT WM_TRAY = WM_APP + 10;
/** From --stream-start and --stream-end: wParam 1 when a stream starts, 0 when it ends. */
const UINT WM_STREAM = WM_APP + 11;
const wchar_t* const MESSAGES_CLASS = L"WeHavePhonesTouchMessages";
const UINT_PTR TRACK_TIMER = 1;
const int HOTKEY_TOGGLE = 1;
enum MenuId : UINT { MENU_SHOW = 100, MENU_TOUCH, MENU_PREPARE, MENU_SETTINGS, MENU_LOG, MENU_EXIT };

struct Options {
    bool prepareOnly = false, disable = false, addon = true, trace = false;
    // --stream-start and --stream-end: tell the running app, or start one, then exit.
    int streamSignal = 0;  // 1 start, 2 end
    // Started for a stream: touch mode follows the stream. --streaming: the stream is on.
    bool followStream = false, streaming = false;
    // Empty: any of GAME_CLASSES.
    std::wstring wow, config, gameClass, testLayout;
    // --snapshot <file.bmp> <width>x<height> <state>: draw the controls into a file and exit.
    std::wstring snapshot, snapshotSize = L"2388x1668", snapshotState = L"play";
};

struct App {
    Options options;
    std::unique_ptr<Config> config;
    Injector injector;
    std::unique_ptr<Overlay> overlay;
    HWND messages = nullptr;
    HWND game = nullptr;
    NOTIFYICONDATAW tray{};
    bool userHidden = false;
    bool gameWasRunning = false;
    // Following Apollo streams: touch mode only while a stream is on.
    bool follow = false, streaming = false;
    // Whether the running game started with touch mode in its files.
    bool gameHasTouch = false;
    std::string script;
} app;

fs::path logPath() { return app.config ? app.config->path().parent_path() / "touch.log" : fs::path(); }

void log(const std::string& line) {
    fs::path path = logPath();
    if (path.empty()) return;
    std::error_code error;
    fs::create_directories(path.parent_path(), error);
    if (fs::exists(path, error) && fs::file_size(path, error) > 512 * 1024) fs::remove(path, error);
    std::ofstream out(path, std::ios::app);
    SYSTEMTIME t;
    GetLocalTime(&t);
    char stamp[32];
    std::snprintf(stamp, sizeof stamp, "%04d-%02d-%02d %02d:%02d:%02d ", t.wYear, t.wMonth, t.wDay, t.wHour, t.wMinute, t.wSecond);
    out << stamp << line << "\n";
    std::fputs((line + "\n").c_str(), stdout);
}

std::string narrow(const std::wstring& text) {
    if (text.empty()) return {};
    int size = WideCharToMultiByte(CP_UTF8, 0, text.c_str(), (int)text.size(), nullptr, 0, nullptr, nullptr);
    std::string out(size, '\0');
    WideCharToMultiByte(CP_UTF8, 0, text.c_str(), (int)text.size(), out.data(), size, nullptr, nullptr);
    return out;
}

std::wstring widen(const std::string& text) {
    if (text.empty()) return {};
    int size = MultiByteToWideChar(CP_UTF8, 0, text.c_str(), (int)text.size(), nullptr, 0);
    std::wstring out(size, L'\0');
    MultiByteToWideChar(CP_UTF8, 0, text.c_str(), (int)text.size(), out.data(), size);
    return out;
}

bool loadScript() {
    HRSRC resource = FindResourceW(nullptr, MAKEINTRESOURCEW(IDR_TOUCH_LUA), RT_RCDATA);
    if (!resource) return false;
    HGLOBAL data = LoadResource(nullptr, resource);
    if (!data) return false;
    app.script.assign(static_cast<const char*>(LockResource(data)), SizeofResource(nullptr, resource));
    return !app.script.empty();
}

/**
 * Writes touch mode into every WoW install, with the current settings. Runs only while the
 * game is closed, like the Android app preparing the addon before each launch.
 */
fs::path wowRoot() { return app.options.wow.empty() ? AddonSetup::findWowRoot() : fs::path(app.options.wow); }

bool prepareAddon(bool enabled, std::wstring* problem = nullptr) {
    fs::path root = wowRoot();
    if (root.empty() || !fs::is_directory(root)) {
        log("World of Warcraft folder not found. Pass --wow <folder>.");
        if (problem) *problem = L"World of Warcraft wasn't found. Start the app with --wow and the game's folder.";
        return false;
    }
    if (AddonSetup::isWowRunning()) {
        log("WoW is running: touch mode files change after it closes.");
        if (problem) *problem = L"Close World of Warcraft first. Touch mode changes apply while the game is closed.";
        return false;
    }
    auto products = AddonSetup::scan(root);
    if (products.empty()) {
        log("No game installs under " + root.u8string());
        if (problem) *problem = L"No installed game was found in " + root.wstring();
        return false;
    }
    AddonOptions options;
    options.enabled = enabled;
    options.scale = app.config->scale();
    options.wheel = app.config->wheel();
    options.density = app.config->getFloat("density", 0);
    float x, y;
    if (app.config->wheelPosition(x, y)) {
        options.wheelX = x;
        options.wheelY = y;
    }
    options.launch = std::chrono::duration_cast<std::chrono::milliseconds>(
                         std::chrono::system_clock::now().time_since_epoch()).count();
    bool ok = true;
    for (auto& product : products) {
        try {
            AddonSetup::prepare(product.directory, options, product.interfaceVersion, app.script);
            log(std::string(enabled ? "Touch mode ready: " : "Touch mode off: ") + product.directory.u8string() + " (" +
                product.code + ", interface " + std::to_string(product.interfaceVersion) + ")");
        } catch (const std::exception& error) {
            ok = false;
            log("Touch mode failed for " + product.directory.u8string() + ": " + error.what());
            if (problem) *problem = widen(error.what());
        }
    }
    return ok;
}

/** Touch mode for the next launch: on, unless the app follows streams and none is on. */
bool wantTouch() { return app.config->touchEnabled() && (!app.follow || app.streaming); }

/** Whether any installed game has touch mode in its files, as the running game read them at launch. */
bool installedTouchOn() {
    if (!app.options.addon) return true;
    fs::path root = wowRoot();
    if (root.empty()) return false;
    for (auto& product : AddonSetup::scan(root)) {
        std::ifstream in(product.directory / "Interface/AddOns" / AddonSetup::FOLDER / "Mode.lua");
        std::string line;
        while (std::getline(in, line))
            if (line.find("addon.enabled = true") != std::string::npos) return true;
    }
    return false;
}

/**
 * Writes touch mode for the next launch while the game is closed. A stream that ended and left
 * the game's files restored has nothing more to do, so the app exits.
 */
void reconcile() {
    if (!app.options.addon) return;
    if (AddonSetup::isWowRunning()) {
        app.gameWasRunning = true;  // applies when the game closes
        return;
    }
    bool ok = prepareAddon(wantTouch());
    app.gameWasRunning = false;
    if (ok && app.follow && !app.streaming) {
        log("Stream over and the game's files are restored. Exiting.");
        DestroyWindow(app.messages);
    }
}

void setTip() {
    const wchar_t* tip = !app.follow ? L"WeHavePhones Touch"
                         : app.streaming ? L"WeHavePhones Touch: streaming"
                                         : L"WeHavePhones Touch: stream over, restoring the game when it closes";
    wcsncpy_s(app.tray.szTip, tip, _TRUNCATE);
    app.tray.uFlags = NIF_TIP;
    Shell_NotifyIconW(NIM_MODIFY, &app.tray);
}

// --- The game window ----------------------------------------------------------------------------

// The game window's class: current clients use "waApplication Window", older ones "GxWindowClass".
const wchar_t* const GAME_CLASSES[] = {L"waApplication Window", L"GxWindowClass"};

bool isGameClass(const wchar_t* name) {
    if (!app.options.gameClass.empty()) return app.options.gameClass == name;
    for (auto known : GAME_CLASSES)
        if (wcscmp(known, name) == 0) return true;
    return false;
}

HWND findGame() {
    HWND found = nullptr;
    // The first visible window of the game's class.
    EnumWindows([](HWND window, LPARAM param) -> BOOL {
        wchar_t name[128];
        if (!GetClassNameW(window, name, 128) || !isGameClass(name) || !IsWindowVisible(window)) return TRUE;
        *reinterpret_cast<HWND*>(param) = window;
        return FALSE;
    }, reinterpret_cast<LPARAM>(&found));
    return found;
}

bool gameInFront() {
    HWND front = GetForegroundWindow();
    return app.game && (front == app.game || (app.overlay && front == app.overlay->window()));
}

/** Follows the game window: the controls cover its client area while it is in front. */
void track() {
    HWND game = findGame();
    if (game != app.game) {
        if (game) {
            app.gameHasTouch = installedTouchOn();
            log(app.gameHasTouch ? "Game window found" : "Game window found, without touch mode");
        } else if (app.game) log("Game window closed");
        app.game = game;
    }
    bool running = game != nullptr;
    if (!running && app.gameWasRunning && app.options.addon) {
        // The next launch gets fresh settings, like the Android app preparing before each launch,
        // or the game's own files when touch mode is off. The process may still be closing, so
        // retry until it is gone.
        if (!AddonSetup::isWowRunning()) reconcile();
    } else if (running) app.gameWasRunning = true;
    if (!app.messages || !IsWindow(app.messages)) return;

    // A game started without touch mode has no touch bindings, so the controls stay away.
    bool touch = running && wantTouch() && app.gameHasTouch;
    if (touch != app.overlay->isShownForGame()) app.overlay->showForGame(touch);
    if (!touch) return;
    RECT client;
    bool visible = !app.userHidden && !IsIconic(game) && gameInFront() && GetClientRect(game, &client) && client.right > 0 &&
                   client.bottom > 0;
    static bool wasVisible = false;
    if (visible != wasVisible) {
        trace("controls %s (front: %p)", visible ? "shown" : "hidden", (void*)GetForegroundWindow());
        wasVisible = visible;
    }
    if (!visible) {
        app.overlay->place(RECT{}, false);
        return;
    }
    POINT origin{0, 0};
    ClientToScreen(game, &origin);
    OffsetRect(&client, origin.x, origin.y);
    app.overlay->place(client, true);
}

// --- Tray -----------------------------------------------------------------------------------------

/** The flip phone icon, rendered like the controls. */
HICON makeIcon(int size) {
    Canvas canvas;
    if (!canvas.init() || !canvas.resize(size, size) || !canvas.begin()) return LoadIcon(nullptr, IDI_APPLICATION);
    canvas.clear(0);
    canvas.icon(Icon::flip_phone, size / 2.f, size / 2.f, size * .96f, 0);
    canvas.end();
    BITMAPV5HEADER header{};
    header.bV5Size = sizeof header;
    header.bV5Width = size;
    header.bV5Height = -size;
    header.bV5Planes = 1;
    header.bV5BitCount = 32;
    header.bV5Compression = BI_BITFIELDS;
    header.bV5RedMask = 0x00FF0000;
    header.bV5GreenMask = 0x0000FF00;
    header.bV5BlueMask = 0x000000FF;
    header.bV5AlphaMask = 0xFF000000;
    void* bits = nullptr;
    HDC screen = GetDC(nullptr);
    HBITMAP color = CreateDIBSection(screen, reinterpret_cast<BITMAPINFO*>(&header), DIB_RGB_COLORS, &bits, nullptr, 0);
    ReleaseDC(nullptr, screen);
    if (!color) return LoadIcon(nullptr, IDI_APPLICATION);
    // Icons take straight alpha. Direct2D drew premultiplied pixels.
    auto* out = static_cast<uint32_t*>(bits);
    for (int i = 0; i < size * size; i++) {
        uint32_t p = canvas.pixels()[i], a = p >> 24;
        if (!a) {
            out[i] = 0;
            continue;
        }
        auto channel = [&](int shift) { return std::min<uint32_t>(255, ((p >> shift) & 0xFF) * 255 / a) << shift; };
        out[i] = (a << 24) | channel(16) | channel(8) | channel(0);
    }
    HBITMAP mask = CreateBitmap(size, size, 1, 1, nullptr);
    ICONINFO info{TRUE, 0, 0, mask, color};
    HICON icon = CreateIconIndirect(&info);
    DeleteObject(mask);
    DeleteObject(color);
    return icon ? icon : LoadIcon(nullptr, IDI_APPLICATION);
}

void balloon(const std::wstring& title, const std::wstring& text) {
    app.tray.uFlags = NIF_INFO;
    wcsncpy_s(app.tray.szInfoTitle, title.c_str(), _TRUNCATE);
    wcsncpy_s(app.tray.szInfo, text.c_str(), _TRUNCATE);
    app.tray.dwInfoFlags = NIIF_NONE;
    Shell_NotifyIconW(NIM_MODIFY, &app.tray);
}

void addTray() {
    app.tray.cbSize = sizeof app.tray;
    app.tray.hWnd = app.messages;
    app.tray.uID = 1;
    app.tray.uFlags = NIF_ICON | NIF_MESSAGE | NIF_TIP;
    app.tray.uCallbackMessage = WM_TRAY;
    app.tray.hIcon = makeIcon(GetSystemMetrics(SM_CXSMICON));
    wcscpy_s(app.tray.szTip, L"WeHavePhones Touch");
    Shell_NotifyIconW(NIM_ADD, &app.tray);
    app.tray.uVersion = NOTIFYICON_VERSION_4;
    Shell_NotifyIconW(NIM_SETVERSION, &app.tray);
}

void setTouchEnabled(bool enabled) {
    app.config->setBool("touch_enabled", enabled);
    if (!app.options.addon) return;
    std::wstring problem;
    if (prepareAddon(wantTouch(), &problem))
        balloon(enabled ? L"Touch mode on" : L"Touch mode off",
                enabled ? L"The touch controls appear when the game starts." : L"The game's own controls and files are restored.");
    else balloon(L"Touch mode", problem + L" It changes the next time the game is closed.");
    app.gameWasRunning = true;  // retry when the game closes
}

void showMenu() {
    HMENU menu = CreatePopupMenu();
    bool touch = app.config->touchEnabled();
    AppendMenuW(menu, MF_STRING | (touch ? 0 : MF_GRAYED) | (app.userHidden ? 0 : MF_CHECKED), MENU_SHOW,
                L"Show controls\tCtrl+Alt+T");
    AppendMenuW(menu, MF_STRING | (touch ? MF_CHECKED : 0), MENU_TOUCH, L"Touch mode");
    if (app.options.addon) AppendMenuW(menu, MF_STRING, MENU_PREPARE, L"Refresh the touch addon");
    AppendMenuW(menu, MF_SEPARATOR, 0, nullptr);
    AppendMenuW(menu, MF_STRING, MENU_SETTINGS, L"Open settings file");
    AppendMenuW(menu, MF_STRING, MENU_LOG, L"Open log");
    AppendMenuW(menu, MF_SEPARATOR, 0, nullptr);
    AppendMenuW(menu, MF_STRING, MENU_EXIT, L"Exit");
    POINT cursor;
    GetCursorPos(&cursor);
    SetForegroundWindow(app.messages);
    UINT choice = TrackPopupMenu(menu, TPM_RETURNCMD | TPM_RIGHTBUTTON | TPM_NONOTIFY, cursor.x, cursor.y, 0, app.messages, nullptr);
    DestroyMenu(menu);
    switch (choice) {
        case MENU_SHOW: app.userHidden = !app.userHidden; break;
        case MENU_TOUCH: setTouchEnabled(!touch); break;
        case MENU_PREPARE: {
            std::wstring problem;
            if (prepareAddon(wantTouch(), &problem)) balloon(L"Touch addon ready", L"Every installed game has the touch addon.");
            else balloon(L"Touch addon", problem);
            break;
        }
        case MENU_SETTINGS: {
            if (!fs::exists(app.config->path())) app.config->setBool("touch_enabled", app.config->touchEnabled());
            ShellExecuteW(nullptr, L"open", L"notepad.exe", app.config->path().wstring().c_str(), nullptr, SW_SHOWNORMAL);
            break;
        }
        case MENU_LOG: ShellExecuteW(nullptr, L"open", L"notepad.exe", logPath().wstring().c_str(), nullptr, SW_SHOWNORMAL); break;
        case MENU_EXIT: DestroyWindow(app.messages); break;
    }
    track();
}

LRESULT CALLBACK messageProc(HWND hwnd, UINT message, WPARAM wParam, LPARAM lParam) {
    static UINT taskbarCreated = RegisterWindowMessageW(L"TaskbarCreated");
    if (message == taskbarCreated && taskbarCreated) {
        addTray();
        return 0;
    }
    switch (message) {
        case WM_TIMER:
            if (wParam == TRACK_TIMER) track();
            return 0;
        case WM_STREAM:
            app.follow = true;
            app.streaming = wParam != 0;
            log(app.streaming ? "Stream started: touch mode on for the next launch"
                              : "Stream ended: touch mode off for the next launch");
            setTip();
            reconcile();
            if (IsWindow(hwnd)) track();
            return 0;
        case WM_HOTKEY:
            if (wParam == HOTKEY_TOGGLE) {
                app.userHidden = !app.userHidden;
                track();
            }
            return 0;
        case WM_TRAY:
            switch (LOWORD(lParam)) {
                case WM_CONTEXTMENU:
                case WM_RBUTTONUP:
                case NIN_SELECT:
                case NIN_KEYSELECT:
                    showMenu();
                    break;
            }
            return 0;
        case WM_DESTROY:
            KillTimer(hwnd, TRACK_TIMER);
            UnregisterHotKey(hwnd, HOTKEY_TOGGLE);
            Shell_NotifyIconW(NIM_DELETE, &app.tray);
            if (app.overlay) app.overlay->cancelTouches();
            PostQuitMessage(0);
            return 0;
    }
    return DefWindowProcW(hwnd, message, wParam, lParam);
}

Options parse(int argc, wchar_t** argv) {
    Options options;
    for (int i = 1; i < argc; i++) {
        std::wstring arg = argv[i];
        auto next = [&]() -> std::wstring { return i + 1 < argc ? argv[++i] : L""; };
        if (arg == L"--prepare") options.prepareOnly = true;
        else if (arg == L"--disable") options.disable = true;
        else if (arg == L"--no-addon") options.addon = false;
        else if (arg == L"--trace") options.trace = true;
        else if (arg == L"--stream-start") options.streamSignal = 1;
        else if (arg == L"--stream-end") options.streamSignal = 2;
        else if (arg == L"--follow-stream") options.followStream = true;
        else if (arg == L"--streaming") options.streaming = true;
        else if (arg == L"--wow") options.wow = next();
        else if (arg == L"--config") options.config = next();
        else if (arg == L"--game-class") options.gameClass = next();
        else if (arg == L"--test-layout") options.testLayout = next();
        else if (arg == L"--snapshot") {
            options.snapshot = next();
            options.snapshotSize = next();
            options.snapshotState = next();
        }
    }
    return options;
}

/** Tells the running app that a stream started or ended. */
bool postStream(bool on) {
    HWND running = FindWindowW(MESSAGES_CLASS, nullptr);
    return running && PostMessageW(running, WM_STREAM, on ? 1 : 0, 0);
}

/**
 * --stream-start and --stream-end, from Apollo's prep and state commands. Apollo waits for them
 * and aborts the launch when one fails, so they only pass the news on and always succeed. With
 * no app running, they start one that follows the stream.
 */
int signalStream(bool on) {
    if (postStream(on)) return 0;
    wchar_t self[MAX_PATH];
    GetModuleFileNameW(nullptr, self, MAX_PATH);
    std::wstring command = L"\"" + std::wstring(self) + L"\" --follow-stream";
    if (on) command += L" --streaming";
    if (!app.options.wow.empty()) command += L" --wow \"" + app.options.wow + L"\"";
    if (!app.options.config.empty()) command += L" --config \"" + app.options.config + L"\"";
    if (app.options.trace) command += L" --trace";
    STARTUPINFOW si{sizeof si};
    PROCESS_INFORMATION pi{};
    // Outside the caller's job where allowed, so nothing that waits on the command waits on the app.
    bool started = CreateProcessW(nullptr, command.data(), nullptr, nullptr, FALSE, DETACHED_PROCESS | CREATE_BREAKAWAY_FROM_JOB,
                                  nullptr, nullptr, &si, &pi) ||
                   CreateProcessW(nullptr, command.data(), nullptr, nullptr, FALSE, DETACHED_PROCESS, nullptr, nullptr, &si, &pi);
    if (started) {
        CloseHandle(pi.hThread);
        CloseHandle(pi.hProcess);
    } else log("Could not start the app for the stream: " + std::to_string(GetLastError()));
    return 0;
}

}  // namespace

int WINAPI wWinMain(HINSTANCE instance, HINSTANCE, PWSTR, int) {
    // Touch points, the game's client area and the cursor all in physical pixels.
    SetProcessDpiAwarenessContext(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    int argc = 0;
    wchar_t** argv = CommandLineToArgvW(GetCommandLineW(), &argc);
    app.options = parse(argc, argv);
    LocalFree(argv);
    bool cli = app.options.prepareOnly || app.options.disable;
    if (cli && AttachConsole(ATTACH_PARENT_PROCESS)) {
        FILE* stream;
        freopen_s(&stream, "CONOUT$", "w", stdout);
    }
    app.config = std::make_unique<Config>(app.options.config.empty() ? Config::defaultPath() : fs::path(app.options.config));
    if (!app.options.snapshot.empty()) {
        int w = 0, h = 0;
        swscanf_s(app.options.snapshotSize.c_str(), L"%dx%d", &w, &h);
        Overlay overlay(*app.config, app.injector);
        app.injector.allowed = [] { return false; };
        return w > 0 && h > 0 && overlay.snapshot(app.options.snapshot, w, h, narrow(app.options.snapshotState)) ? 0 : 1;
    }
    if (!loadScript()) {
        log("The touch addon is missing from this build.");
        return 2;
    }
    if (app.options.streamSignal) return signalStream(app.options.streamSignal == 1);
    if (cli) {
        bool enabled = !app.options.disable;
        if (!app.options.disable) app.config->setBool("touch_enabled", true);
        else app.config->setBool("touch_enabled", false);
        return prepareAddon(enabled) ? 0 : 1;
    }

    HANDLE single = CreateMutexW(nullptr, TRUE, L"Local\\WeHavePhonesTouch");
    if (GetLastError() == ERROR_ALREADY_EXISTS) {
        if (app.options.followStream) {
            // Another stream command started the app a moment ago. Pass the news on once its window exists.
            for (int i = 0; i < 50 && !postStream(app.options.streaming); i++) Sleep(100);
            return 0;
        }
        MessageBoxW(nullptr, L"WeHavePhones Touch is already running. Find it in the notification area.", L"WeHavePhones Touch",
                    MB_ICONINFORMATION);
        return 0;
    }

    // A touch can never type or click into another program.
    app.injector.allowed = [] { return gameInFront(); };
    app.overlay = std::make_unique<Overlay>(*app.config, app.injector);
    if (!app.options.testLayout.empty()) app.overlay->setTestLayoutPath(app.options.testLayout);
    if (!app.overlay->create(instance)) {
        log("Could not create the overlay window.");
        return 3;
    }

    WNDCLASSW wc{};
    wc.lpfnWndProc = messageProc;
    wc.hInstance = instance;
    wc.lpszClassName = MESSAGES_CLASS;
    RegisterClassW(&wc);
    app.messages = CreateWindowExW(0, wc.lpszClassName, L"WeHavePhones Touch", 0, 0, 0, 0, 0, nullptr, nullptr, instance, nullptr);
    addTray();
    if (!RegisterHotKey(app.messages, HOTKEY_TOGGLE, MOD_CONTROL | MOD_ALT | MOD_NOREPEAT, 'T'))
        log("Ctrl+Alt+T is taken by another program.");

    app.follow = app.options.followStream;
    app.streaming = app.options.streaming;
    setTip();
    log("Started" + std::string(app.follow ? app.streaming ? " for a stream" : " to restore the game after a stream" : "") +
        ". Settings: " + app.config->path().u8string());
    if (app.options.trace) {
        fs::path tracePath = logPath().parent_path() / "touch-trace.log";
        touch::startTrace(tracePath.wstring());
        log("Tracing touches to " + tracePath.u8string());
    }
    if (app.options.addon) {
        if (AddonSetup::isWowRunning()) {
            // Touch mode from an earlier run is already in place, or changes with the next launch.
            app.gameWasRunning = true;
        } else if (!app.follow) {
            std::wstring problem;
            if (app.config->touchEnabled() && !prepareAddon(true, &problem)) balloon(L"Touch addon", problem);
        } else reconcile();
    }
    if (!IsWindow(app.messages)) {
        // A stream that had already ended found nothing to restore.
        app.overlay.reset();
        if (single) CloseHandle(single);
        return 0;
    }
    track();
    SetTimer(app.messages, TRACK_TIMER, 100, nullptr);

    MSG msg;
    while (GetMessageW(&msg, nullptr, 0, 0) > 0) {
        TranslateMessage(&msg);
        DispatchMessageW(&msg);
    }
    app.overlay.reset();
    if (single) CloseHandle(single);
    return 0;
}
