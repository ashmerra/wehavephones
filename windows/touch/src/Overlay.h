// The touch controls over the game window: a port of MobileTouchControlsView and MobileTouchMenu.
//
// Like the Android view, the overlay owns every touch over the game and turns them into WoW
// input: movement and Target, Use and Jump become the touch addon's session key bindings, taps
// and holds become mouse clicks at the touch point, and drags become mouselook. The overlay
// window never takes the keyboard focus, so the game stays the foreground window.
#pragma once
#include "Config.h"
#include "Graphics.h"
#include "Injector.h"
#include "TouchInput.h"
#include "TouchLayout.h"

#include <functional>
#include <map>
#include <memory>
#include <optional>
#include <set>
#include <string>

namespace touch {

enum class Category { WINDOWS, TARGETING, MOVEMENT, TYPING, TOUCH, COUNT };
enum class Action {
    CHARACTER, SPELLBOOK, TALENTS, QUESTS, MAP, BAGS, SOCIAL, GUILD, SKILLS, REPUTATION, HONOR, GROUP_FINDER, PET_SPELLS,
    MACROS, GAME_MENU, HELP,
    SELF, PARTY1, PARTY2, PARTY3, PARTY4, FRIEND, ASSIST, PREVIOUS, CORPSE, NAMEPLATES,
    AUTO_RUN, FOLLOW, WALK, SIT, DIVE,
    CHAT, REPLY, KEYBOARD, INSPECT, SHIFT, CTRL, ALT, NO_MODIFIER,
    SIZE_75, SIZE_90, SIZE_110, SIZE_125, SIZE_150, SIZE_175, MOVE, GUIDE, HIDE, UNDO, PAGE, WHEEL,
    COUNT
};

class Overlay : public Sink {
public:
    Overlay(Config& config, Injector& injector);
    ~Overlay() override;
    bool create(HINSTANCE instance);
    HWND window() const { return hwnd; }

    /** {@code show} is true while a game prepared for touch mode runs. */
    void showForGame(bool show);
    bool isShownForGame() const { return shownForGame; }
    /** Shows the controls over the game's client area, in screen pixels, or hides them for now. */
    void place(const RECT& client, bool visible);
    /** Hides the controls, for example while another program is in front. */
    void conceal();
    void cancelTouches();
    /** Writes the mode and control bounds in screen pixels to this file after every change, for tests. */
    void setTestLayoutPath(const std::wstring& path) { testLayoutPath = path; }
    /**
     * Draws one state of the controls over a stand-in scene into a bitmap file, without a window,
     * for checking the drawing: collapsed, menus, play, guide, menu, editor or banner.
     */
    bool snapshot(const std::wstring& path, int width, int height, const std::string& state);
    /** Shown once, for example when the addon could not be installed. */
    void notice(const std::wstring& title, const std::wstring& hint);

    // Sink
    void key(Key key, bool down) override;
    void click(float x, float y) override;
    void camera(bool down) override;
    void moveCamera(float dx, float dy) override;
    void contextClick(float x, float y) override;
    void drag(float x, float y, bool down) override;
    void hover(float x, float y) override;
    void scroll(float x, float y, int clicks) override;

private:
    struct Task { std::function<void()> run; };
    static LRESULT CALLBACK StaticProc(HWND, UINT, WPARAM, LPARAM);
    LRESULT proc(UINT message, WPARAM wParam, LPARAM lParam);

    // Scheduling, like View.post and postDelayed.
    UINT_PTR schedule(UINT ms, std::function<void()> run);
    void unschedule(UINT_PTR& id);
    void post(std::function<void()> run) { schedule(0, std::move(run)); }
    /** Draws everything again on the next frame. */
    void invalidate();
    /** Draws only this area again on the next frame. */
    void invalidateArea(const RectF& area);
    /** The keys, the stick and any running animation, after a touch went down, moved or lifted. */
    void invalidateTouchState();
    void requestRender();
    RectF stickArea() const;
    unsigned pressedMask() const;
    void postInvalidateOnAnimation();
    void render();
    /** Opens the hole under a cursor that something else moved, such as a real mouse. */
    void syncHole();
    /** Moves the cursor and the hole to a view pixel. */
    void placeCursor(int x, int y);
    /** Moves a held drag like a real mouse: relative steps from where the cursor really is. */
    void dragTo(float x, float y);
    /** One frame of a drag replayed with the mouse once the finger lifted. */
    void replayDragStep();
    /** The line from where a drag started to the finger, with room for its end circles. */
    RectF dragArea() const;
    void closeHoleSoon();

    // Touch events, with Android's MotionEvent actions.
    enum class TouchAction { DOWN, POINTER_DOWN, MOVE, UP, POINTER_UP, CANCEL };
    void pointer(UINT message, WPARAM wParam);
    void onTouchEvent(TouchAction action, int id, float x, float y);
    bool editTouch(TouchAction action, int id, float x, float y);
    void menuTouch(TouchAction action, int id, float x, float y);

    // View logic.
    float dp(float value) const { return value * density; }
    /** Touch feedback under a finger, in dp, which grows and shrinks with the controls. */
    float touchDp(float value) const { return dp(value) * (layout ? layout->controls : 1.f); }
    long long now() const;
    void refreshLayout();
    void applyPositions();
    void writeTestLayout();
    void updateHandle();
    bool isHidden(int control) const;
    void toggleHidden(int control);
    RectF controlBounds(int control) const;
    void placeControl(int control, float x, float y);
    void savePosition(int control);
    void resetPositions();
    void updateWheel(bool hasPosition, float x, float y);
    bool wheelEnabled() const;
    void applyWheelPosition();
    void layoutEditActions();
    bool editActionsBlocked(float center, float width, float height, float gap, float top) const;
    void dragControl(float x, float y);
    int buttonAt(float x, float y) const;
    bool hitsStick(float x, float y) const;
    Zone zone(float x, float y) const;
    Bounds viewport() const;
    bool position(float x, float y);
    void pulse(float x, float y);
    void chord(WORD modifier, WORD key) { injector.chord(modifier, key); }
    void chord(WORD first, WORD second, WORD key) { injector.chord(first, second, key); }
    void tap(WORD vk) { injector.tap(vk); }
    void showMenu();
    void runAction(Action action);
    bool isActive(Action action) const;
    std::wstring modeName() const;
    void setWheel(bool wheel, bool announce);
    void parkPointerForChat();
    void setScale(float scale, WORD modifier, WORD key);
    void setWindows(bool enabled);
    void setInspect(bool enabled);
    void showKeyboard();
    void pressModifier();
    void releaseModifier();
    void armModifier(WORD vk);
    std::wstring modifierName() const;
    void restPointer();
    void banner(Icon icon, const std::wstring& title, const std::wstring& hint);
    void modeBanner();
    void maybeShowGuide();
    void showGuide();
    bool guideSeen(const char* mode) const;
    void setGuideSeen(const char* mode);
    POINT toScreen(float x, float y) const;

    // Drawing.
    void onDraw();
    void drawControls();
    void drawControl(int control);
    void drawEditable(int control);
    void drawHiddenBadge(const RectF& bounds);
    void drawEditor();
    void drawWheelEditor();
    RectF wheelRect(float x, float y, float size) const;
    void drawEditAction(const RectF& bounds, const std::wstring& label, bool primary, bool pressed);
    bool isActiveKey(int key) const;
    void drawKey(int key);
    /** Draws a raised key and returns its face. */
    RectF drawFace(const RectF& rect, bool active, bool pressed);
    void drawIconLabel(const RectF& area, Icon icon, const std::wstring& label, bool active);
    void drawSwitch();
    void drawHandle();
    void drawStick();
    void drawModeBadge();
    void drawBanner(long long age);
    void drawGuide();
    void pill(const std::wstring& label, float x, float y, int alignX, int alignY);

    // The touch menu.
    struct MenuHit { int kind; int index; RectF rect; };  // kind 0 category, 1 close, 2 action
    void layoutMenu();
    void drawMenu();
    void dismissMenu();

    Config& config;
    Injector& injector;
    HWND hwnd = nullptr;
    Canvas canvas;
    LayeredSurface surface;
    std::unique_ptr<TouchInput> input;
    std::optional<TouchLayout> layout;
    std::optional<Wheel> wheel;
    std::optional<Bounds> lastViewport;
    Bounds safeArea;
    RECT client{0, 0, 0, 0};
    bool visible = false, shownForGame = false;
    // Touch sizes in Android dp per view pixel. The controls are laid out like a phone's, the
    // game's height as a phone's, so they keep their size next to the game's interface, which
    // also scales with the height. The menu and banners use menuDensity, from the game's width.
    float density = 1, menuDensity = 1;
    /** Switches dp() to the menu's density while the menu or a banner is laid out or drawn. */
    struct MenuSize {
        explicit MenuSize(Overlay& overlay) : overlay(overlay), saved(overlay.density) { overlay.density = overlay.menuDensity; }
        ~MenuSize() { overlay.density = saved; }
        Overlay& overlay;
        float saved;
    };
    float touchSlop = 8;

    RectF buttons[TouchLayout::COUNT];
    std::wstring labels[TouchLayout::COUNT];
    bool hasWheelPosition = false;
    float wheelPositionX = -1, wheelPositionY = -1;
    float stickX = 0, stickY = 0, radius = 0, knobX = 0, knobY = 0;
    int stickPointer = -1;
    WORD nextModifier = 0, heldModifier = 0;
    UINT_PTR holdCheck = 0, restPointerTask = 0;
    bool diving = false;
    bool toolbarCollapsed = false;
    int handlePointer = -1;
    float handleX = .03f, handleY = .43f, handleLastX = 0, handleLastY = 0;
    std::wstring bannerTitle, bannerHint;
    std::set<std::wstring> sessionHints;
    Icon bannerIcon = Icon::flip_phone;
    long long bannerAt, rippleAt, pulseAt;
    float rippleX = 0, rippleY = 0, pulseX = 0, pulseY = 0;
    long long pointerPlacedAt, cameraReleasedAt = 0, mouselookStartedAt = 0;
    float settleX = 0, settleY = 0;
    // Where the cursor was when mouselook was asked for. WoW moving it away means mouselook began.
    POINT mouselookStartCursor{};
    bool mouselookEngaged = false;
    // Where the replayed drag last sent the cursor.
    POINT dragLastTarget{};
    bool guide = false, swallowing = false;
    bool positionSet[TouchLayout::COUNT + 1] = {};
    float positionX[TouchLayout::COUNT + 1] = {}, positionY[TouchLayout::COUNT + 1] = {};
    bool hidden[TouchLayout::COUNT + 1] = {};
    RectF editDone, editReset;
    bool editing = false, movedControl = false;
    int editPointer = -1, editTarget = -1;
    float editDownX = 0, editDownY = 0, grabX = 0, grabY = 0;
    bool mouselook = false, dragHeld = false;
    // A Menus drag the finger is still making, and the replay that runs once it lifts.
    bool dragPending = false;
    float dragStartX = 0, dragStartY = 0, dragX = 0, dragY = 0, dragEndX = 0, dragEndY = 0;
    UINT_PTR dragReplayTask = 0;
    int dragReplayStep = 0;
    POINT placedCursor{-1, -1};
    UINT_PTR closeHoleTask = 0, wheelChordTask = 0;
    std::set<int> pointers;

    bool menuOpen = false;
    Category menuCategory = Category::WINDOWS;
    std::vector<MenuHit> menuHits;
    RectF menuGrid;
    float menuScroll = 0, menuContent = 0;
    int menuPointer = -1, menuPressed = -1;
    float menuDownX = 0, menuDownY = 0, menuDownScroll = 0;
    bool menuMoved = false;

    std::map<UINT_PTR, Task> tasks;
    UINT_PTR nextTask = 1000;
    bool renderPending = false, fullDirty = true;
    std::vector<RectF> dirtyAreas;
    /** Where the last frame drew something animated, which the next frame must draw again. */
    std::vector<RectF> animAreas;
    std::wstring testLayoutPath;
};

}  // namespace touch
