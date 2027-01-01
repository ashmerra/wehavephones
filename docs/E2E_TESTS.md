# End-to-end game tests

`scripts/e2e-wehavephones.py` boots each installed game on a real phone, logs
in the way a player does, enters the world and checks that the character
responds. It also starts the addon managers from **Addon apps** and checks
that they load. It drives the Dev build (`com.wehavephones.dev`) over adb.

```bash
scripts/e2e-wehavephones.py list                      # scenarios and groups
scripts/e2e-wehavephones.py run --serial <adb serial>  # versions + touch
scripts/e2e-wehavephones.py run forever-touch classic-era
scripts/e2e-wehavephones.py run wheel --touch-scale 0.75  # action wheel at 75%
scripts/e2e-wehavephones.py run apps                  # WowUp and CurseForge
scripts/e2e-wehavephones.py run release-dev           # Retail and Forever, before a release
scripts/e2e-wehavephones.py restore                   # after an interrupted run
scripts/e2e-wehavephones.py selftest                  # host check, no phone
```

Run `selftest` after changing the runner. It checks the marker reader, the
Enter World detector and the settings round trip on synthetic data.

## Release validation

Releases are validated on Retail and Forever. Test both in the standard Dev
build, then test Forever again in the actual signed release candidate. Retail
does not need to be installed in the release app. The other WoW versions are
not tested for a release unless the maintainer asks for them. Say so in the
release notes.

1. Install the standard Dev build with `scripts/deploy-wehavephones.sh --serial
   <serial>`. Do not use the private login module for release E2E tests.
2. Run `scripts/e2e-wehavephones.py run release-dev --serial <serial>`. This
   selects the default, touch and action wheel scenarios for Retail and
   Forever. Confirm all six passed. A skipped game is not validation.
3. Build and install the signed candidate with `scripts/deploy-wehavephones.sh
   --release --serial <serial>`. This updates `com.wehavephones` in place and
   preserves its data. Check for a live session before deployment and ask
   before replacing one. Do not uninstall or clear data.
4. Test Forever through the RC's own **Play** and Battle.net's saved sign-in.
   Enter the world and check jumping with default controls. Then check touch
   world entry, jumping, stick movement and camera turning. With the action
   wheel enabled, check both swipe directions, hub taps and slot activation.
   Use the RC's UI to change settings and restore the player's choices after
   the checks. Save screenshots and compare Android's crash buffer before and
   after testing. Keep the candidate APK and its checksum together.

The automated runner requires `run-as` access to private app files and the
debug-only touch layout. It cannot run against the production release package.
Perform the Forever RC checks through the UI without enabling debugging or
changing the APK. Record them separately from automated Dev results. Use the
same signed APK for validation and publication. Rebuilds require a new RC check.

Keep release evidence under `out/investigations/` and E2E results under
`out/e2e/`. Record the source revision, APK checksum, device, game versions,
passes, skips and failures. If the maintainer explicitly confirms the Dev
checks are already done for a release, retain that confirmation and run only
the remaining Forever RC checks. Do not describe the confirmation as a new
automated run.

## Before a run

- Install the current Dev build with `scripts/deploy-wehavephones.sh`.
- Sign in to Battle.net once in the app. The tests use that saved sign-in
  through the app's own **Play** and never type credentials.
- Pick a character in each game once. The tests enter the world with the
  character selected at character select. If a game opens on a realm without
  your characters, it shows character creation and the test fails. Choose
  your realm and character in that game once and run it again.
- The tests act on that character. It jumps and runs a few steps, and the
  wheel scenarios click one action slot, which casts or uses what is on it.
  Leave the character in a safe place first.
- If WoW asks about out-of-date addons at character select, choose Load Anyway
  once. The dialog swallows the Enter press and comes back after a game patch
  until ConsolePort lists the new version.
- Close the game everywhere else. The Dev and release apps can share one
  Battle.net account, but only one of them can be in the game at a time.
- Keep the phone unlocked, awake and preferably charging. A Battle.net
  security challenge or a pending game update needs the player.

## Scenarios

| Scenario | Game | Settings | Checks |
| --- | --- | --- | --- |
| `classic-era` | Classic Era | App defaults | Enter world, jump with Space |
| `anniversary` | Anniversary (TBC) | App defaults | Enter world, jump with Space |
| `mop` | MoP Classic | App defaults | Enter world, jump with Space |
| `titan` | Wrath / Titan | App defaults | Enter world, jump with Space |
| `retail` | Retail | App defaults | Enter world, jump with Space |
| `forever` | Forever | App defaults | Enter world, jump with Space |
| `classic-era-touch`, `anniversary-touch`, `mop-touch`, `titan-touch`, `retail-touch`, `forever-touch` | Each game above | Mobile touch controls on | Tap Enter World, switch to Play, jump with the Jump key, move with the stick, turn with a camera drag |
| `classic-era-wheel`, `anniversary-wheel`, `mop-wheel`, `titan-wheel`, `retail-wheel`, `forever-wheel` | Each game above | Touch controls and the action wheel on | Tap Enter World, jump with the Jump key, check the wheel is shown, swipe to the next and previous ring, tap the hub for the next ring, tap a slot, move with the stick |
| `classic-era-gamepad` | Classic Era | App defaults | Enter world, jump with the on-screen gamepad's A |
| `forever-mouse` | Forever | App defaults | Enter world, jump with Space, then with a virtual Bluetooth mouse: the game captures it, the side menu releases it and closing the menu captures it again, and a right-button drag of about three screen widths keeps turning the character |

| `wowup` | WowUp | App defaults | Logs `Tray created true`, `Checking for addon updates` and `[scan] wowup scan of` |
| `curseforge` | CurseForge | App defaults | Logs `Connected to Mods Agent` and `Scan complete for game 1`, then stays open 30 s |

Groups: `versions` (one per game line), `touch` (the same games with touch
controls), `wheel` (the same games with the action wheel), `extra`, `apps` (`wowup` and `curseforge`), `default` (`versions`,
`touch` and `apps`) and `all`. A game that is not installed is skipped.
`release-dev` selects the default, touch and wheel scenarios of Retail and
Forever.
`--touch-scale` runs the touch and wheel scenarios at one interface size,
from 0.75 to 1.75. Without it they use the app's default size.

"App defaults" means the settings a new install starts with. The runner
removes the player's touch controls, performance overlay, runtime profile,
game resolution, Save memory, voice chat, action wheel, camera sensitivity,
floating stick, Shift key, extra bar, haptics and graphics driver choices for
the run. It keeps the game choice, game account, region, setup state and touch
guide flags.

## How a scenario runs

1. The runner stops any session, saves the settings it will change to
   `out/e2e/settings-backup.json` and writes the scenario's settings.
2. It copies the test addon `tests/e2e/WeHavePhonesE2E` into the game, with a
   `.toc` for the interface version in the client's `.build.info`.
3. It taps **Play** and follows `launch-last.json` until the game runs. When
   Battle.net hangs or does not start the game, it stops the session and
   tries Play once more.
4. It waits for character select, then presses Enter (or taps Enter World with
   touch controls on). Character select shows either the red Enter World button
   at the bottom center or, on Forever with the on-screen gamepad, the flat
   button hint bar there.
5. It runs the checks and saves screenshots and the new crash log entries.
6. It stops the session and removes the addon. At the end it restores the
   saved settings, also after a failure.

## How an addon app scenario runs

1. The runner stops any session and notes the app's newest exit record and
   how far the manager's log has grown.
2. It opens **Add-ons**, then **Addon apps**, and taps the manager's button by
   its view id. The button may download or update the manager first. That is
   part of the test, and the time limit grows by 15 minutes for it.
3. It reads what the manager logged since the tap: WowUp's
   `AppData/Roaming/WowUp/logs/main.log`, or the new folders under
   CurseForge's `AppData/Roaming/CurseForge/logs`. The ready lines must appear
   in order. WowUp's mean it got past its tray icon, opened its addon list and
   read the game's addon folders. CurseForge's mean its .NET mods agent
   answered and the WoW library scan behind "Forging your library" finished.
4. CurseForge's session must then stay open for 30 s. WowUp has no hold. It
   looks up the addons on the addon sites after the folder scan and does not
   log the end of it. On the Galaxy S23 (8 GB) Android closes the app for low
   memory during those lookups, at about 1.3 GB across WowUp's 10 processes,
   so the test stops at the folder scan, the furthest WowUp reliably gets on
   that phone.
5. A new exit record fails the scenario with Android's reason, such as
   `LOW_MEMORY`, so a closed app is not mistaken for a slow one. The runner
   saves `app.png` (or `failure.png`), `app.log`, `logcat.txt` and new crash
   entries, then stops the session.

## Reading the game

The test addon draws a strip of squares near the top of the screen:

```
magenta | in world | jumped | moved | turned | wheel | ring | slot | clean | facing | cursor x | cursor y | cyan
```

In world, moved and turned are black until their event happens and then stay
green. Moved uses `GetUnitSpeed` and turned uses `GetPlayerFacing`. Turned is
yellow when the client does not report a usable facing. Retail on its starter
island reports one that never changes. When turned stays black or yellow, the
runner compares the upper right game area before and after the camera drag and
accepts a clear change of view. The result line says when it did.

Jumped is a pulse. It is green for five seconds after `IsFalling()` turns
true, yellow for five seconds after the JUMP binding ran
(`JumpOrAscendStart`) without the character leaving the ground, and black
otherwise. The runner waits for black, presses jump and looks for green, so a
fall while the world streams in never counts as a jump.

Wheel is green while the touch action wheel is on screen. Ring is a pulse
like jumped: green for five seconds after a change to the next ring, yellow
after one to the previous ring. Slot is green for five seconds after a wheel
slot was clicked. Clean is green until the touch addon raises a Lua error or
WoW blocks one of its protected actions. It then turns black and the first
message appears under the strip. A touch or wheel scenario fails when clean
is black at the end of its checks. Errors from other addons do not count.

Facing is grey, from black at 0 to white just below a full turn, so the
runner can measure a turn in radians. It is red when the client hides the
facing. Cursor x and y are grey from black at the left or top edge to white
at the right or bottom edge, so the runner can steer a mouse cursor.

For its first eight seconds in the world the addon also closes the chat box,
so a late Enter press cannot swallow the jump key. The magenta and cyan ends
let the runner find the strip at any resolution.

On Retail the addon makes WoW's tutorial tips see-through to touches, because
one can lie over the action wheel. It does not close them, so the player still
sees them later.

## The external mouse scenario

`forever-mouse` adds a Bluetooth mouse with Android's `hid` tool (uhid), fed
from the runner over adb. Android lists it as an external mouse, so the app
handles it like a player's own. The runner reads `dumpsys input` for the
window that holds pointer capture. It must be the game's
`XServerDisplayActivity` after the first movement, none while the side menu
(Back) is open, and the game again after the menu closes and the mouse moves.

It then steers the game cursor to open world in the upper middle of the
screen, 40% from the left and 30% from the top, using the cursor squares.
It holds the right button and moves right in 30 steps of 200 counts, about
three screen widths on the Galaxy S23. WoW does not turn when the button goes
down on a frame or on the screen edge. If the first step does not turn, the
runner tries a second spot, 30% from the left and 45% from the top. The facing
square is read after each step. Every step must turn the same way, and the
last third of the steps must turn at least half as much as the first third.
Without capture, Android's cursor stops at the screen edge and the later steps
turn nothing. The mouse is removed when the check ends, also after a failure.

Debuggable builds write the touch controls' mode, key bounds and the action
wheel's hub to `files/wehavephones/touch-layout.json`, so touch checks press
the real keys and swipe around the real hub without fixed coordinates. Release builds never write it.

## Results

Each run writes `out/e2e/<time>/` with a folder per scenario: `charselect.png`,
`world.png`, `checks.png` (or `failure.png` and `timeout.png`),
`launch-last.json`, `logcat.txt` and `crash.txt` when the crash buffer gained
entries. `summary.json` lists the results. The exit status is 0 when every
scenario passed or was skipped and 1 when one failed.

The on-screen gamepad's A position is set for the 2340x1080 Galaxy S23 and
scaled to other screens. Override it with `WEHAVEPHONES_E2E_GAMEPAD_A=x,y`.
`WEHAVEPHONES_E2E_WOW_DIR` names another World of Warcraft folder inside the
app's data.
