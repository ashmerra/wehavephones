# Mobile touch controls

Settings → **Mobile touch controls (experimental)** is an opt-in alternative
to the controller layout. It is off by default. Close the game before changing
it, then launch again.

The touch controls separate what you are doing into clear modes. **Play** is
for moving, looking and fighting. **Menus** is for windows, bags, vendors and
anything else you tap, drag and scroll. A small **Controls** tab keeps the
whole screen free at login and character selection. The native keys, the
touch menu and the in-game touch keys use the app's own look: navy raised
keys, blue for whatever is current, silver labels and the Phosphor icon set
used across WeHavePhones.

## Modes

New sessions start with the **Controls** tab, which shows the WeHavePhones
phone and an arrow. Drag it aside if it covers something, and tap it to open
the toolbar in Play, also after **Hide controls**. Tap **Menus** on the
toolbar's switch when you need windows.

The toolbar ends with one switch: **Play | Menus**. The current mode is the
blue half. Tapping the other half switches. Each mode hint appears only
once per game session.

| Mode | On screen | Touches |
| --- | --- | --- |
| Play | Esc, Map, Bags, Menu and the switch. The stick on the left. Target, Use and Jump on the right | Stick to move. Drag the world to look. Pinch to zoom. Tap the game to click. Hold to right-click |
| Menus | Esc, Keyboard, Inspect, Menu and the switch. A blue Menus badge beside the toolbar | Tap to click. Hold to right-click. Drag items and windows. Two fingers scroll |
| Inspect, part of Menus | The Inspect key turns blue and the badge turns silver and reads Inspect | Touch or slide over anything to read its tooltip without clicking |

Play hides the mouse pointer, because fingers aim directly and the pointer
would only mark the last tap. Menus, Inspect and the Controls tab show it.

Use keeps the current mode, including when looting a corpse. Tap Menus when
you need to drag or scroll an interaction window. Keyboard and every window
opened from the touch menu except Map and Bags switch to Menus by themselves.
Map and Bags keep the current mode, so you can keep moving with them open.
Tap Menus to drag items or to drag or zoom the map.
The first use of each mode in a session shows a short hint: over the world
in Play, and at the bottom in Menus so it never covers a window.

The **touch guide** dims the game, outlines every control and the camera
area, and says what each one does. It appears the first time each mode is
used, and again from **Menu → Touch controls → Touch guide**. Any tap closes
it without reaching the game.

## Feedback

Instructional banners, including auto run and Dive, appear once per game
session. The touch guide remains available from the menu.

- Keys sink onto their lip and turn blue while pressed.
- Holding the game shows a ring that fills around the finger. When it
  completes, the hold becomes a right-click. A quick tap leaves a ripple
  instead. Both stay visible around the finger, which would hide WoW's own
  feedback.
- Target carries a small skull. Holding Target fills a ring around the key
  and then selects a nearby corpse.
- Jump turns blue and shows a down arrow while it is switched to Dive.
- An armed Shift, Ctrl or Alt turns the Menu key blue and shows its name.
- The phone vibrates when the auto run target turns blue. It gives a lighter
  tick when you change the wheel's ring or pick up a control in **Move
  controls**. Presses, taps and holds stay silent. **Menu → Touch controls → Haptic feedback** turns
  vibration off. It is on by default. Android's own touch vibration setting
  must be on too.

## Moving and auto run

In Play every drag on the game turns the camera and the character together,
including drags that start on a hotbar, the quest tracker or the empty space
beside the camera area. Running then keeps the view where you left it. A drag
in Menus is a normal mouse drag. Over the world it turns only the camera, so
WoW swings the camera back behind the character on the next step, as it does
on a PC.

The stick has eight equal directions, chosen by the angle of your thumb.
Straight up, down, left and right each reach 22.5 degrees to either side, and
the four diagonals cover the rest. How far you push does not change the
direction.

Push the stick past its ring toward the top and a runner appears high above
it. Slide up toward the runner until it turns blue, then let go to lock auto
run. There is no wait, and your thumb can stop a little short of the runner,
beside it or above it. Slide back down before letting go to cancel. The knob
then shows the runner. Strafe with the stick or drag the world to steer. Tap
the stick to stop. Pushing forward or backward also ends auto run, as it does
in WoW. **Menu → Movement → Auto run** toggles it as well. The runner sits
lower when a large or high stick leaves less room above it.

The stick stays where you placed it. **Menu → Touch controls → Floating stick**
expands the area where you can start a touch. With the default placement, you
can start at stick height up to one-third of the way across the screen.
The stick centers itself where your thumb lands and returns to its resting
position when you let go. The wider area catches touches that would otherwise
go to the camera or chat beside the stick. The setting is off by default.

**Menu → Touch controls → Floating stick area** sets how far that area reaches,
from 0% to 150%. At 0% only the stick itself catches your thumb, so taps on
chat links and bags beside it reach the game. The menu turns see-through while
you change it and shows the new area. The slider is greyed out while Floating
stick is off.

Hold Jump to swim up. **Menu → Movement → Dive key** turns Jump into Dive for
swimming down.

## Touch menu

**Menu** opens a full-screen menu in the app's rail and LCD style. While it is
open the game keeps running behind it. Close it with Close, the back gesture,
or by choosing an entry. It opens on Windows while playing and on Typing and
items in Menus.

| Section | Entries |
| --- | --- |
| Windows | Character, Spellbook, Talents, Legacy on Forever, Quest log, Map, Bags, Social, Guild, Skills, Reputation, Honor, Group finder, Pet spells, Macros, Game menu, Help |
| Targeting | Self, Party 1–4, Next friend, Assist, Previous enemy, Nearby corpse, Enemy nameplates |
| Movement | Auto run, Follow target, Walk or run, Sit or stand, Dive key |
| Typing and items | Chat, Reply, Keyboard, Inspect, Shift, Ctrl, Alt, No modifier |
| Touch controls | Touch camera sensitivity, Floating stick area, Interface size 75%, 90%, 110%, 125%, 150% or 175%, Move controls, Touch guide, Hide controls, Undo hotbar edit, Next action page, Action wheel, Floating stick, Shift key, Haptic feedback, Extra action bar |

**Touch camera sensitivity** adjusts Play-mode camera swipes from 50% to 200%.
The app saves the slider on this device. WoW applies its own Mouse Look
Speed to the resulting movement. **Reset to 100%** restores the app's default.

Entries use WoW's own key bindings as session-only overrides. Windows with no
stock binding, such as Macros and Help, and the size and Undo entries use
hidden buttons in the touch addon. The chords use Ctrl or Shift with function
keys. None uses Alt, because Windows reads Alt with F4 as closing the game.

The interface size is one app setting for every character. It applies at
once in game and is written to the addon before each launch. A size chosen
during combat applies when combat ends. 150% is the default.

The native controls follow the interface size at half its rate: the stick,
the toolbar, Target, Use and Jump, the action wheel and the stances beside it.
At 75% the interface is half its default size and the controls are three
quarters of theirs, so they stay easy to tap. At 175% the controls are 8%
larger. At their default positions, Target, Use and Jump keep their bottom
right corner, and the stick keeps its center, at every size. The standard hotbar
is part of the interface, so its buttons shrink at the full rate. A size chosen
during combat changes the native controls at once and the wheel when combat ends.

Choose **Menu → Touch controls → Move controls** to drag the native buttons
and movement stick in the current mode. The Play/Menus switch moves as one
control. Tap a control without dragging it to hide it. Hidden controls stay
faded with a crossed-out badge while you edit, so another tap shows them again.
The Menu key cannot be hidden, because it opens this editor. Tap **Done** to
resume play. Hidden keys and the hidden stick leave their space to the camera.
The app remembers positions and hidden controls between sessions, and controls
shared by Play and Menus share both. **Reset layout** restores the default
placement in both modes and shows every hidden control, including the action
wheel. Use the interface-size toggles to resize the controls.

## Screen layout

By default, the native toolbar and the touch addon share regions, measured in
fractions of the game's height at the default interface size. The toolbar band
and the wheel follow the control size. The stock HUD stays clear of the native keys,
apart from compact chat, which shares the movement corner.

- **Wide games** (aspect ratio 1.59 or more, which includes 16:10 and every
  phone): the toolbar is a row in the upper right, just left of a minimap
  square of 0.30 game heights. It stays within the top 0.14 of the game.
  The minimap fits its square. Buffs and debuffs start below that band.
  Top-center widgets such as battleground scores start right below the toolbar
  itself, so they move up when the toolbar sits in a black bar above the game.
  A toolbar moved with Move controls keeps the whole band free. Player and
  target frames keep their own anchors and shrink toward them only if the
  target frame would reach the toolbar.
- **Narrower games** (tablets and foldables): the toolbar is a column in the
  right rail above Target, Use and Jump, using two columns when the rail is
  wide enough. The minimap moves out of the rail. Buffs and debuffs sit under
  it, clear of Target, Use and Jump. Player and target frames fit left of the
  minimap.
- If keys would be smaller than 40 dp, Map and Bags, or Keyboard and Inspect,
  move into the touch menu. Esc, Menu and the switch always remain.

On wide Retail, Forever, Classic Era, BC Anniversary and MoP Classic screens, eight
stock action buttons form a four-column, two-row grid at the bottom right.
Four more sit near the bottom middle.
Tablet shapes use a four-column, three-row grid. Square shapes use three
columns and four rows. Both put the page switcher at the lower left. Class,
pet and possession controls have a separate footer. The XP bar stays below
them. Forever's swing timers keep their place above the action bar at about
half their size or less.

The player's casting bar sits just above the space reserved for the extra action
bar, even when that bar is hidden.

The layout reserves space for native thumb controls and caps its width on
ultrawide screens. Camera gestures follow the actual guest viewport,
including letterboxing and stretching. The stock party frames form a row
above chat and movement, retaining their own targeting, pet and aura
behavior.

Chat shows four rows at the bottom left, partly behind the movement stick.
Its stock utility buttons shrink to fit beside them. The small arrows icon
above chat stays clear of the stick's touch area and the action-page buttons.
Tap it to move chat to the center and open a wider, taller view for reading.
The icon then points inward.
Tap it again to return chat to the bottom left. The start of combat does the
same, except that a message being typed stays open with its text. Chat then
returns to the bottom left once the message is sent. Compact chat's tabs ignore touches, so a press or drag beside the stick
cannot switch tabs or pull a tab out into its own window. Expanded chat's tabs
work as usual. Stock
chat retains its touch anchor during combat. Protected replacement chat frames
defer their layout until combat ends. Hotbar tooltips appear only in Inspect,
so casting leaves the screen clear. Inspect hotbar tooltips appear over chat.
World and other default tooltips open below the target frame, its auras and
target of target, clear of chat, the stick and the keys on the right.

The stock quest tracker sits in the upper left, under the player frame and
anything below it such as the pet frame, class bars or party frames, and above
the movement stick. It keeps to the player frame's width, so the target frame's
auras stay clear. On Retail and Forever it gets that whole space, so the quests
it lists stay visible when a target frame appears. There it also leaves WoW's
right-hand frame column, as a tracker dragged in Edit Mode does, so combat and
new target frames no longer pull it to the right. A tracker moved in Edit Mode
stays where the player put it, in combat and after touch is turned off.
Resetting it in Edit Mode returns it to the touch layout. The touch layout never moves
it in combat, because that can break Blizzard's own windows. If WoW moves or
hides it in combat anyway, it returns when combat ends.
Addon trackers keep their own position, size and visibility.
A new row of buffs moves the debuffs down, in combat as well.

Typing in chat, from **Menu → Typing and items → Chat** or **Reply** or from
WoW itself, expands chat before typing and raises the input to just below the
toolbar. The centered message area shortens to fit below the input and
above the Android keyboard. Chat focus also switches to Menus and parks the
pointer near the raised input, keeping the renderer from panning the game.
After typing, chat stays expanded for reading. Chat starts compact. If the
chat box opens while the world loads, or the Enter that entered the world
opens it, chat returns to compact when that box closes. Collapsing chat ends text focus
and returns the input to its stock anchor beside the compact chat frame.
**Keyboard** leaves the pointer where you last tapped, which is normally the
text field you want to type in.

The Android keyboard also opens by itself whenever a WoW text field gets focus,
such as chat opened with Enter, a whisper reply, a search box or a character
name. It closes again when the field loses focus, for example after a chat
message is sent or Escape closes the box. With a hardware keyboard the field
still connects to Android's input method, so the language key and Korean,
Chinese or Japanese typing work in chat, but the on-screen keyboard stays
hidden. The session menu's **Keyboard** still opens it. A field that takes
focus without a tap just before it is chat that WoW opened itself, so it gets
the same Menus switch and pointer position as the touch menu's Chat. After a
tap the pointer stays on the tapped field, but the game does not move for that
spot. Tapping the input of expanded chat raises it below the toolbar, away from
where you tapped.

While the Android keyboard is up, the game holds still as long as the pointer
stays in the part shown above the keyboard. A lower pointer moves the game up
only as far as it needs, never far enough to leave empty space between the game
and the keyboard. The game drops back once the pointer goes above the shown
part. Touches keep the position that was on screen when they began, so a tap
lands where it was shown.

Enemy nameplates are on in touch mode. They are steadier tap targets than
moving creature models. **Menu → Targeting → Enemy nameplates** toggles them.

## Windows and inspection

Stock windows and visible bags fit together below the toolbar. Large stock
windows fit the available workspace using their actual effective scale. This
includes frames such as the world map that ignore their parent's scale.
Side tabs drawn past a window's edge, such as those on Forever's Character and
Social windows, stay clear of the next window or bag.
On Retail and Forever the loot window opens in the middle of the screen, in
combat too. A loot window moved in Edit Mode keeps that place instead.

The inventory strip offers **Pack**, **Bag 1–4**, **All** and Classic's
**Keys**, plus bank bag pages while the bank is open. Keys appears once the
keyring holds a key. Forever has both the reagent bag and the keyring. The open page is
highlighted in blue. All reopens the complete player inventory after viewing
one bag. A single bag gives its item controls more room. A picked-up item
stays on the cursor when changing pages, ready for a normal placement click.
Bag paging is available out of combat. Opening, using and moving items still
uses the game's stock container buttons and rules.

Retail's separate bags also have a **Reagents** page. Combined inventory keeps
its stock combined view, fitted alongside any other open window. Retail's
bank uses its own tabs. **Skills** in the touch menu opens Retail's profession
book. The spellbook and profession windows fit below the native toolbar.

On Retail and Forever the layout moves, hides and restores Edit Mode frames
with their Base methods (`SetPointBase`, `HideBase` and similar). Calling the
Edit Mode versions from an addon taints the main action bar, and Blizzard's
own action bar layout is then blocked in combat.

The touch layout is the default, and Edit Mode overrides it. A frame moved in
Edit Mode keeps that place at its own size, also after touch is turned off.
Where the game exposes them in Edit Mode, this covers the player and target
frames, party frames, the stance, pet, possession and totem bars, the
experience and reputation bars, the casting bar, swing timers, the minimap, buffs and
debuffs, chat, the quest tracker, tooltips and the loot window.
Resetting a frame in Edit Mode returns it to the touch layout. Frames the
touch layout hides, such as the micro menu, the bags bar and the stock action
bars, stay hidden.

Touch mode enables stock equipment comparison tooltips and restores the
prior preference on opt-out. Inspect never uses, equips, casts or drags.

## Editing actions

Hold a hotbar slot for about half a second. Releasing the hold does not cast
its spell. A picker opens with **Spells**, **Items** and **Macros**. Tap a choice
to place it in that slot. Passive and unlearned spells are excluded. Spells
retain their rank. Items lists equipped trinkets with a use effect first, then
the player's bags. A trinket on a bar activates it. Macros include account
and character macros.

Retail uses its current spellbook API. The picker excludes future spells,
inactive specializations and passive spells, and includes the reagent bag
in Items. Classic keeps its ranked spellbook behavior. MoP also excludes
hidden and inactive specialization tabs.

**Clear slot** removes its action. **Undo** restores the last edited slot.
**Cancel** leaves the slot unchanged. The picker refuses to open while an item
is already on the cursor and closes when combat starts. All edit callbacks
check combat again before changing anything.

Only 12 actions are visible at once. The secure switcher cycles all six
normal action pages in combat. Six dots under the page number show which page
is in use. It never copies or erases actions. Each chevron picks its page
itself, and **Next action page** presses the right chevron. Blizzard's own
paging skips the pages of enabled stock bars, and the touch layout must not
change Blizzard's list of viewable pages: the Spellbook reads that list, and
casting from it would then be blocked.
The primary buttons retain WoW's stance behavior and assignments. The two
extra bottom bars hide for touch mode and restore on opt-out.

## Action wheel

**Menu → Touch controls → Action wheel** replaces the stock action grid with
a wheel at the lower right. It is on by default. Turn it off to
use the standard action bars. The choice
is kept for the next launch. Tablet shapes have the wheel too. Below a 5:4
aspect ratio, as on nearly square foldables, it shrinks with the game's width
so it stays clear of the stick and of Target, Use and Jump.

In the world, open **Menu → Touch controls → Move controls** and drag the
outlined wheel by any slot or its center key. All four rings and their swipe
area share the new position. Tap the wheel without dragging it to hide it,
which turns **Action wheel** off and returns the stock action grid. Tap it
again to show it. **Reset layout** puts the wheel back in the lower right and
turns it on. The interface-size toggles still size the wheel. WoW applies
wheel moves made in combat once combat ends.

The wheel has nine slots in two arcs around a hub. Four rings of nine slots
use WoW's Action Bars 6 to 8 (slots 145 to 180). Those slots belong to the
character like any other, but a PC shows them only when those bars are turned
on. The phone and a PC on the same account can therefore keep different bar
setups. While the wheel is on, Action Bars 6 to 8 are hidden in touch mode
because they would repeat it.

- Swipe around the hub, toward the top, for the next ring. Swipe the other way
  for the previous one. One swipe changes one ring, after about 40 degrees around
  the hub. Swipes work in combat, and they never click or turn the camera.
- Tap the hub for the next ring. The hub looks like the toolbar keys and shows
  the ring number. The ring in use is kept for the next login.
- Tap a slot to use it. Hold a slot to change it with the same picker as the
  hotbar.
- Ring 1 changes with the stance or form, as the stock main bar does. In a
  stance or form that has its own main bar page, such as Defensive Stance, Cat
  Form or Stealth, Ring 1 shows its own nine slots for that stance. They are
  kept on Action Bars 3 to 5, so a PC main bar keeps its own stance actions.
  The first three stance pages take the first nine slots of Action Bars 3, 4
  and 5. A fourth page, such as a druid's Moonkin Form, takes the last three
  slots of each. A PC that shows Action Bars 3 to 5 shows these actions there.
  Rings 2 to 4 stay the same in every stance, and the wheel stays on the ring
  in use. Combat and abilities never change ring.
- Vehicles, possession and override bars bring the stock main bar back until
  they end.
- Stances and forms move to the lower right corner, beside the hub and below
  Jump. Up to three sit in one row and more take two rows, so a druid's forms
  fit too. Pet controls stay in the footer. A game wider than 2.4:1 keeps stances
  in the footer, because Jump covers that corner there.

New rings start empty. A slot keeps whatever the character already had in
that Action Bar 6 to 8 slot.

**Menu → Touch controls → Extra action bar** adds WoW's Action Bar 2 (slots
61 to 72) at the bottom middle, between compact chat and the wheel. It is off
by default and only works with the wheel, so the option is greyed out while
the wheel is off. The bar stays below the camera area and takes one, two or
three rows, whichever gives the largest buttons. A nearly square game, or a
wheel moved toward the middle, can leave no room for it. The bar then stays
hidden and a notice says so. Hold a slot to change it with the same picker as
the wheel. The bar hides with the wheel for vehicles and possession, and its
changes made in combat apply once combat ends. A PC shows these actions on
Action Bar 2 when that bar is turned on there.

## Inputs for WoW

| Input | Touch control |
| --- | --- |
| Left click, select a unit, cast, place a ground spell | Tap the game UI |
| Right click, interact, use or equip an item, open a context menu | Hold until the ring fills |
| Read a tooltip or compare equipment without using it | Menus → Inspect |
| Change a hotbar action | Hold the slot, then use the picker |
| Movement | Left stick, including diagonal movement and strafing |
| Auto run | Slide the stick up until the runner turns blue and let go. Tap the stick to stop. Also in Menu → Movement |
| Camera turn | Drag anywhere in the game in Play, away from the native keys and the stick |
| Camera zoom | In Play, bring two fingers together to zoom out or spread them to zoom in |
| Drag a window, slider, spellbook entry or bag item | Menus, then drag |
| Scroll a list | Two fingers in Menus, at any distance apart. Over windows and chat they always scroll |
| Scroll chat while playing | Two fingers close together on chat, also where chat lies under the stick |
| Jump, nearest enemy, interact with the selected target | Jump, Target and Use |
| Select a nearby corpse for looting | Face it, hold Target, then tap Use |
| Previous enemy, follow, sit or stand, walk or run | Menu → Targeting or Movement |
| Select yourself or a party member, cycle friends, assist | Menu → Targeting, or tap the stock unit frame |
| Ascend in water | Hold Jump |
| Descend in water | Menu → Movement → Dive key, then hold Dive |
| Open chat, reply, enter names, search or type text | Menu → Chat or Reply, or Keyboard |
| Split stacks, insert links, preview or self-cast | Menu → Shift, Ctrl or Alt, then tap or hold |
| Cancel a ground spell, clear the target or close a window | Esc |
| Change the action page | Tap the chevrons, or Menu → Next action page |
| Open any game window | Menu → Windows |

A one-shot modifier turns the Menu key blue with Shift, Ctrl or Alt until
consumed. It applies to one tap, hold or drag, then releases. Held mouse
buttons and modifiers also release on cancellation or loss of window focus.
Cancelling a menu touch cannot open a popup afterward.

**Menu → Touch controls → Shift key** adds a Shift key beside the toolbar in Play
and Menus. It is off by default. Tap it and it turns blue, and Shift applies to
the next tap, hold or drag. Tap it again to let go of Shift. To link an item,
open chat with **Menu → Chat**, tap Shift and tap the item. Move controls moves
the key like the others. In the editor it stays faded while it is off, and a tap
turns it on. **Reset layout** turns it off.

A short Target tap cycles living enemies. Holding Target for half a second
selects the dead unit highlighted by WoW's nearby interact system. Walk within
interaction range and face the corpse, then hold Target and tap Use to loot.
Menu → Targeting → Nearby corpse provides the same selection. The hold never
cycles a living enemy first. Without an eligible corpse, the current target
is kept. Direct corpse taps and long presses remain available.

Touch mode enables the native interact key for mouse input, widens its front
cone and shows the interaction icon. It preserves the player's auto-loot
preference and never scans or automatically loots world objects. It sets these
preferences, loot under mouse, equipment comparison and enemy nameplates once.
A value the player changes later, in the options or with `/console`, stays,
also after opting out.

Movement, camera and spell taps have independent pointer ownership. A camera
drag holds a key that the touch addon binds to WoW's mouselook. It turns the
camera and the character like a held right mouse button, but it never presses
one, so a short drag never right-clicks an NPC in the middle of the screen and
opens its dialog. Tapping a spell releases an active camera grab so WoW can
receive an absolute click.
Moving the camera finger again resumes looking. A camera drag starts with the
pointer in the middle of the screen, so it can move every way, and WoW returns
it there when the drag ends. A blank frame keeps it off the world there for a moment without blocking taps,
then it rests on another one in the top-left corner. Lifting the finger near an NPC shows no tooltip, and nothing
walking through the middle of the screen later shows one or takes a click. A pinch or scroll never
produces a leftover click when its fingers lift.

A drag in Menus holds the left button and moves the pointer by as much as the
finger moves. On windows and items that keeps it under the finger. When a
camera drag comes near an edge of the screen, WoW moves the pointer to the
middle and goes on from there, so the pointer must not be put back under the
finger.

The existing session side menu provides Exit.

## Preservation and compatibility

Touch mode suppresses the standard virtual gamepad, including a manually
selected input profile. It temporarily disables ConsolePort and the
controller setup addon. Their saved settings and the player's bindings
remain intact.

Turning touch mode off restores only the controller folders it disabled.
Already disabled modules stay disabled. The companion addon remains so each
character can restore saved CVars (including nameplates), root scale, extra
bars, chat, class and party controls, the minimap, unit frames, auras,
top-center widgets, shortcuts and trackers on its next login. Temporary binding
overrides are never saved. Intentional hotbar edits remain ordinary WoW
changes.

Retail, Forever, Classic Era, BC Anniversary and MoP Classic receive the touch
layout. Forever runs on the Retail interface, so it gets the Retail layout,
including its spellbook, reagent bag, tracker and **Skills** behavior.
Other editions receive the native modes and gestures but retain their stock
hotbars. Third-party bar replacements, raid-style unit frames, party roster changes in combat, simultaneous class
mechanics and extended combat need separate validation. Unknown addon panels
can use Menus and the movable Controls tab. Addons that move the minimap,
buffs or unit frames themselves can be moved again by the touch layout. Long trackers can become small
in narrow viewports. Open the full quest log for detailed reading.

The implementation follows Blizzard's
[1.15.9 UI source](https://github.com/Gethe/wow-ui-source/tree/1.15.9).
Run `scripts/test-wehavephones-touch.sh` for gesture ownership, inspection,
cancellation, paging, Undo, inventory navigation, restoration and combat
guards, auto run, hold feedback and the menu bindings. It exports actual Lua
frame rectangles (actions, pager, class and party controls, the minimap, unit
frames, auras and top-center widgets) and checks them against the native
keys, the stick and camera hit regions. It also checks that the toolbar stays
inside the regions the addon keeps free. Coverage includes eleven aspect
ratios, six UI sizes, four Android densities, safe-area insets and
letterboxing, plus 1,353 stock window and inventory combinations per Classic
client fixture.
The fixtures cover Era, BC Anniversary and MoP Classic, with Retail and Forever regression
checks in each run. The suite uses the host JDK, Python
and a Lua 5.2 or 5.4 shared library.
