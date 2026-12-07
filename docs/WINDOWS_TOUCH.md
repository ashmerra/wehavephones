# Touch controls on Windows, for game streaming

`windows/touch` puts the WeHavePhones touch controls over World of Warcraft on a Windows PC. It is meant for streaming the game to a tablet (for example an iPad with VoidLink Extreme or another Moonlight client) from Apollo or Sunshine. The stream sends the tablet's touches to the PC as Windows touch input. The overlay turns them into the same key bindings, clicks and mouselook as the Android app, and installs the same touch addon (`Touch.lua`).

It is a native port of the Android code:

| Windows | Android |
|---|---|
| `src/TouchInput.cpp` | `MobileTouchInput.java` (pointer ownership, holds, auto run, the wheel) |
| `src/TouchLayout.cpp` | `MobileTouchLayout.java` (geometry, kept in step with the addon) |
| `src/Overlay.cpp` | `MobileTouchControlsView.java` and `MobileTouchMenu.java` |
| `src/AddonSetup.cpp` | `MobileTouchSetup.java` (toc, `Mode.lua`, ConsolePort and CVar journals) |
| `tests/selftest.cpp` | `tools/wehavephones-touch-selftest/TouchSelfTest.java` |

Change both sides together.

## How it works

The overlay is a click-through-proof layered window exactly over the game's client area. It is almost invisible (alpha 1 of 255) wherever no control is drawn, so every finger lands on it, as on Android where the view owns all touches. The window never takes focus, so the game stays in front.

Input reaches the game through `SendInput`, and only while the game is the foreground window. Taps and holds move the cursor and click. A few transparent pixels follow the cursor so those clicks fall through to the game, and close again about 100 ms later so the next finger can't land on the game directly. Camera drags hold the addon's F12 mouselook binding and send relative mouse movement. WoW reads that movement only while the cursor is over its own window, so the hole moves to where each step takes the cursor before the step is sent. The hole opens under the cursor as the drag starts, which also lets WoW begin mouselook in about 50 ms instead of about 185. The finger's movement waits until WoW has taken the pointer (it moves the pointer away), or for 250 ms, and then goes out together, so quick flicks turn the camera too.

WoW ignores a mouse button pressed while a finger is on the screen: the touch is then Windows' primary pointer, and WoW takes buttons only from that, although the cursor still moves. Anything that presses a button therefore waits for the finger to lift, unlike on Android:
- **Drags in Menus:** while the finger is down, a line runs from the item to the finger and the pointer follows it, so the game highlights the slot below. When the finger lifts, the mouse replays the drag from start to end, one step a frame, so items and windows move. A drag that starts on the world turns the camera, as a left drag does; once WoW takes the pointer for that, each step is the finger's own movement.
- **Holds in Menus:** a hold right-clicks when the finger lifts in place, and turns into a drag if it moves. Right-clicking at the hold would also have used or equipped the item instead of letting it be dragged.

Every other action uses the addon's session bindings, the same keys as on Android.

## Setup

1. Build: run `windows\touch\build.cmd test`. It needs the Visual Studio C++ build tools ("Desktop development with C++"). The result is `windows\touch\build\WeHavePhonesTouch.exe`, a single file with the addon inside.
2. Start `WeHavePhonesTouch.exe` with the game closed. It finds the WoW folder from the Battle.net registry entries (or pass `--wow "D:\Games\World of Warcraft"`) and installs touch mode into every installed game, as the Android app does before a launch. It then waits in the notification area.
3. In WoW, use **Windowed (Fullscreen)**. Exclusive fullscreen can cover the overlay.
4. In Apollo or Sunshine, keep native pen and touch input on (the default). On the tablet, set the client's touch mode to pass touches through directly (multi-touch or touchscreen passthrough), not trackpad or mouse emulation.
5. Launch the game. The Controls tab appears at login. Tap it to open the controls.

When the game closes, the app refreshes the addon with the current settings for the next launch.

## Tray menu and hotkey

- **Show controls** (also **Ctrl+Alt+T**) hides or shows the controls for the session.
- **Touch mode** turns touch mode off and restores the game's own controller settings and folders (while the game is closed), or turns it back on.
- **Refresh the touch addon**, **Open settings file**, **Open log**, **Exit**.

## Settings

The settings live in `%APPDATA%\WeHavePhones\touch-settings.ini`, written by the app. The interface size chosen in the touch menu (`scale`) sizes the game's interface and the controls together. Below the default 150% the controls shrink as much as the interface does, so they stay in proportion with it on a tablet's big screen; on Android they shrink only half as much, to stay big enough for a thumb on a phone. Above 150% they grow as on Android.

A few settings are only set by hand:

- `density=2`: touch sizes in Android dp per game pixel. By default the controls treat the game's height as a landscape phone's (411 dp), so they are laid out as on a phone and keep their size next to the game's interface, which also scales with the height. The menu and banners default to the game's width divided by 1200, about right for a game streamed full screen to an iPad. A density set here applies to both. The keys are at most 48 dp, and if a density set here makes them smaller than the action wheel's slots, the wheel shrinks to match. The app gives the addon the density when it prepares the game, so a change reaches the wheel at the next launch.
- `camera_speed=1`: camera turn speed. Raise it if the camera turns too slowly for the stream's resolution.

## Command line

```
WeHavePhonesTouch.exe --prepare            install touch mode into every game, then exit
WeHavePhonesTouch.exe --disable            turn touch mode off and restore the game's files, then exit
  --wow <folder>       the World of Warcraft folder
  --config <file>      another settings file
  --no-addon           never change the game's files
  --game-class <name>  the game window's class (default: waApplication Window or GxWindowClass)
  --test-layout <file> write the mode and control bounds after each change, for tests
  --stream-start       a stream started: tell the running app, or start one that follows the stream
  --stream-end         the stream ended: touch mode off once the game is closed
  --trace              log every touch, camera step and blocked input to touch-trace.log, next to touch.log
  --snapshot <file.bmp> <width>x<height> <state>
                       draw collapsed, menus, play, guide-play, guide-menus, menu, editor or banner and exit
```

## Touch mode only while streaming

Touch mode is decided when the game starts, so a game started at the PC should not get it. With Apollo (or Sunshine) telling the app when a stream starts and ends, touch mode follows the stream:

- When a stream starts, the app starts in the notification area if it isn't running, and turns touch mode on for the next launch.
- When the stream ends, the controls go away and touch mode turns off. The game's own files and settings come back as soon as the game is closed, and then the app exits. That includes the interface size: the addon journals it and puts it back once a character is in the world, but the login and character screens read `Config.wtf` before that, so the app also writes the journaled size back there.
- A game that is already open keeps the mode it started with. The switch happens the next time it is closed.

In Apollo's web UI, open **Configuration > General** and add the same command to both **Command Preparations** and **State Commands** (`global_prep_cmd` and `global_state_cmd` in `sunshine.conf`), not elevated:

| | Command |
|---|---|
| Do | `"<path>\WeHavePhonesTouch.exe" --stream-start` |
| Undo | `"<path>\WeHavePhonesTouch.exe" --stream-end` |

Prep commands run when a streamed app starts and quits. State commands run when the tablet connects and disconnects while the app keeps running. Both commands return at once, so they never hold up a launch. Started by hand, without these commands, the app keeps touch mode on as before; the first stream command switches it to following the stream.

## Tests

- `build.cmd test` runs the self-test: the Android gesture, layout, wheel and addon setup checks, plus layouts for iPad and monitor shapes.
- `build.cmd e2e` opens a stand-in game window, starts the app over it and injects real Windows touches through a synthetic touch device, the API Apollo and Sunshine use. It checks the Controls tab, Play and Menus, the stick, taps, a second tap on the same spot, holds, mouselook, the pointer rest, Jump, Target and its corpse hold, Use, the menu, and that nothing reaches the game while another program is in front. It needs the desktop for a few seconds: keep the terminal that started it in front.

## Not ported

Haptics, the Android keyboard's view panning and the Wine text-focus hooks. The Keyboard button opens the Windows touch keyboard, or the On-Screen Keyboard if the touch keyboard is unavailable. Over a stream, the tablet client's own keyboard works too.
