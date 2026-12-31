import com.wehavephones.mobile.MobileTouchInput;
import com.wehavephones.mobile.MobileTouchInput.Key;
import com.wehavephones.mobile.MobileTouchInput.Zone;
import com.wehavephones.mobile.MobileTouchLayout;
import com.wehavephones.mobile.addons.required.MobileTouchSetup;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class TouchSelfTest {
    private static int checks;
    private static void check(boolean result, String message) {
        if (!result) throw new AssertionError(message);
        checks++;
    }
    private static final class Sink implements MobileTouchInput.Sink {
        final Set<Key> held = new HashSet<>();
        final List<String> events = new ArrayList<>();
        boolean camera;
        boolean dragging;
        int contexts, scrolls, hovers;
        int clicks;
        public void key(Key key, boolean down) {
            if (key == Key.CORPSE && down) check(!camera, "corpse targeting releases the camera grab");
            if (down) held.add(key); else held.remove(key);
            events.add(key + ":" + down);
        }
        public void click(float x, float y) { check(!camera, "UI click releases camera grab first"); clicks++; events.add("click"); }
        public void camera(boolean down) { camera = down; events.add("camera:" + down); }
        public void moveCamera(float dx, float dy) { check(camera, "camera movement holds right button"); }
        public void contextClick(float x, float y) { check(!camera, "hold releases camera before context click"); contexts++; }
        public void drag(float x, float y, boolean down) { check(!camera, "UI drag releases camera grab"); dragging = down; }
        public void hover(float x, float y) { hovers++; }
        float scrollX, scrollY;
        public void scroll(float x, float y, int clicks) { scrolls += clicks; scrollX = x; scrollY = y; }
    }
    public static void main(String[] args) throws Exception {
        check(MobileTouchInput.isCameraArea(370, 690, 1000, 1000), "compact camera strip reaches the lower middle");
        check(MobileTouchInput.isCameraArea(500, 400, 1000, 1000), "compact camera starts above the actions");
        check(MobileTouchInput.isCameraArea(800, 400, 1000, 1000), "compact camera reaches across the upper world view");
        check(!MobileTouchInput.isCameraArea(800, 660, 1000, 1000), "enlarged right actions stay directly tappable");
        check(!MobileTouchInput.isCameraArea(500, 800, 1000, 1000), "middle actions and paging stay directly tappable");
        check(!MobileTouchInput.isCameraArea(250, 600, 1000, 1000), "camera never covers the joystick");
        for (float aspect : new float[]{1, 6f / 5, 5f / 4, 4f / 3, 3f / 2, 16f / 10, 16f / 9, 2, 19.5f / 9, 21f / 9, 32f / 9}) {
            float height = 1080, width = height * aspect, layoutWidth = Math.min(width * .80f, height * 16 / 9);
            float left = (width - layoutWidth) / 2;
            check(MobileTouchInput.isCameraArea(left + layoutWidth * (aspect < 1.59f ? .34f : .5f), height * .69f, width, height),
                    "wider games preserve camera swipes in the lower middle");
            check(MobileTouchInput.isCameraArea(left + layoutWidth * .8f, height * (aspect < 1.59f ? .4f : .59f), width, height),
                    "wider games preserve camera swipes above the right actions");
            check(!MobileTouchInput.isCameraArea(left + layoutWidth * .67f, height * .66f, width, height),
                    "centered right actions stay directly tappable in wider games");
            check(!MobileTouchInput.isCameraArea(left + layoutWidth * .5f, height * .8f, width, height),
                    "centered middle actions stay directly tappable in wider games");
        }
        Sink sink = new Sink();
        MobileTouchInput input = new MobileTouchInput(sink, 8);
        input.down(4, Zone.STICK, 100, 100, 0);
        input.move(4, 150, 40, 100, 100, 60, 0);
        check(sink.held.contains(Key.FORWARD) && sink.held.contains(Key.RIGHT), "stick moves diagonally");
        input.down(19, Zone.CAMERA, 600, 250, 0);
        input.move(19, 630, 250, 100, 100, 60, 0);
        check(sink.camera, "second finger turns camera while moving");
        input.down(8, Zone.UI, 500, 650, 0);
        input.up(8);
        check(sink.clicks == 1 && sink.held.contains(Key.FORWARD), "third finger taps spell while moving");
        input.move(19, 630, 250, 100, 100, 60, 0);
        check(!sink.camera, "stationary camera finger does not re-arm when another finger moves");
        input.move(19, 645, 250, 100, 100, 60, 0);
        check(sink.camera, "camera re-arms after spell tap");
        input.up(4);
        check(sink.held.isEmpty() && sink.camera, "lifting stick releases movement only");
        input.up(19);
        check(!sink.camera && sink.clicks == 1, "camera drag does not click on release");
        input.down(2, Zone.CAMERA, 600, 250, 0);
        input.up(2);
        check(sink.clicks == 2, "camera region remains directly tappable");
        input.down(11, Zone.JUMP, 800, 600, 0);
        input.down(21, Zone.JUMP, 800, 600, 0);
        input.up(11);
        check(sink.held.contains(Key.JUMP), "duplicate utility touches do not release another finger");
        input.down(0, Zone.UI, 400, 400, 0);
        input.move(0, 450, 400, 100, 100, 60, 0);
        check(sink.camera && !sink.dragging,
                "a Play drag beside the camera area turns camera and character instead of the camera alone");
        input.up(0);
        check(sink.clicks == 2 && !sink.camera, "a Play drag never casts an accidental spell and releases the camera");
        input.down(19, Zone.CAMERA, 600, 250, 0);
        input.down(0, Zone.UI, 400, 400, 0);
        input.move(19, 630, 250, 100, 100, 60, 0);
        input.move(0, 450, 400, 100, 100, 60, 0);
        input.up(0);
        check(sink.camera && !sink.dragging, "a second Play drag leaves the camera finger in charge");
        input.up(19);
        input.cancel();
        check(sink.held.isEmpty() && !sink.camera, "cancel releases every key and mouse button");
        input.down(25, Zone.UI, 400, 400, 100);
        input.advanceTime(649);
        check(sink.contexts == 0, "short hold does not edit or right-click");
        input.advanceTime(650);
        input.advanceTime(900);
        input.up(25);
        check(sink.contexts == 1 && sink.clicks == 2, "long hold right-clicks once and never casts on release");
        input.down(2, Zone.CAMERA, 600, 250, 1000);
        input.down(3, Zone.CAMERA, 700, 250, 1000);
        input.move(3, 800, 250, 100, 100, 60, 0);
        check(sink.scrolls > 0 && !sink.camera, "two camera fingers pinch to zoom without a right drag");
        input.up(3);
        input.up(2);
        check(sink.clicks == 2, "lifting pinch fingers never clicks the game");
        input.setUiMode(true);
        input.down(8, Zone.CAMERA, 600, 250, 2000);
        input.move(8, 650, 250, 100, 100, 60, 0);
        check(sink.dragging && !sink.camera, "window mode drags UI under the camera area");
        input.down(9, Zone.UI, 500, 600, 2100);
        input.up(9);
        check(sink.clicks == 2, "another finger cannot click through a held UI drag");
        input.cancel();
        check(!sink.dragging, "focus cancellation releases a UI drag");
        int beforeScroll = sink.scrolls;
        input.down(1, Zone.UI, 600, 200, 3000);
        input.down(2, Zone.UI, 700, 200, 3000);
        input.updateMultiPosition(1, 600, 300);
        input.updateMultiPosition(2, 700, 300);
        input.move(1, 600, 300, 100, 100, 60, 0);
        input.move(2, 700, 300, 100, 100, 60, 0);
        check(sink.scrolls != beforeScroll && !sink.dragging, "two-finger movement scrolls windows without dragging items");
        MobileTouchInput pair = new MobileTouchInput(sink, 8);
        for (boolean menus : new boolean[]{true, false}) {
            pair.setUiMode(menus);
            beforeScroll = sink.scrolls;
            pair.down(40, Zone.UI, 600, 400, 3200);
            pair.down(41, Zone.UI, 630, 400, 3200);
            for (int y = 392; y >= 200; y -= 8) {
                float trailing = Math.min(400, y + 64);
                pair.updateMultiPosition(40, 600, y);
                pair.updateMultiPosition(41, 630, trailing);
                pair.move(40, 600, y, 100, 100, 60, 0);
                pair.move(41, 630, trailing, 100, 100, 60, 0);
            }
            pair.up(40);
            pair.up(41);
            check(sink.scrolls < beforeScroll, "close fingers scroll a window up even when one trails the other in "
                    + (menus ? "Menus" : "Play"));
        }
        beforeScroll = sink.scrolls;
        pair.down(42, Zone.CAMERA, 600, 250, 3300);
        pair.down(43, Zone.CAMERA, 660, 250, 3300);
        pair.move(43, 740, 250, 100, 100, 60, 0);
        pair.up(43);
        pair.up(42);
        check(sink.scrolls > beforeScroll, "close camera fingers still pinch to zoom");
        beforeScroll = sink.scrolls;
        pair.down(44, Zone.CAMERA, 500, 250, 3400);
        pair.down(45, Zone.CAMERA, 700, 250, 3400);
        pair.move(45, 900, 250, 100, 100, 60, 0);
        pair.up(45);
        pair.up(44);
        check(sink.scrolls > beforeScroll, "wide camera fingers still pinch to zoom");
        beforeScroll = sink.scrolls;
        pair.down(46, Zone.CAMERA, 500, 250, 3500);
        pair.down(47, Zone.CAMERA, 700, 250, 3500);
        pair.updateMultiPosition(46, 500, 350);
        pair.updateMultiPosition(47, 700, 350);
        pair.move(46, 500, 350, 100, 100, 60, 0);
        pair.move(47, 700, 350, 100, 100, 60, 0);
        pair.up(47);
        pair.up(46);
        check(sink.scrolls > beforeScroll, "wide camera fingers moving together scroll");
        for (Zone leftZone : new Zone[]{Zone.CAMERA, Zone.UI}) {
            for (Zone rightZone : new Zone[]{Zone.CAMERA, Zone.UI}) {
                pair.setUiMode(false);
                beforeScroll = sink.scrolls;
                int beforeClicks = sink.clicks;
                sink.events.clear();
                pair.down(48, leftZone, 450, 250, 3600);
                pair.down(49, rightZone, 750, 250, 3600);
                pair.updateMultiPosition(48, 462, 250);
                pair.updateMultiPosition(49, 738, 250);
                pair.move(48, 462, 250, 100, 100, 60, 3608);
                pair.move(49, 738, 250, 100, 100, 60, 3608);
                pair.updateMultiPosition(48, 490, 250);
                pair.updateMultiPosition(49, 710, 250);
                pair.move(48, 490, 250, 100, 100, 60, 3616);
                pair.move(49, 710, 250, 100, 100, 60, 3616);
                check(sink.scrolls < beforeScroll && !sink.events.contains("camera:true"), "fresh Play pinch zooms out without turning from "
                        + leftZone + " and " + rightZone);
                pair.up(48);
                pair.up(49);
                check(sink.clicks == beforeClicks, "lifting a Play pinch never clicks");
            }
        }
        int beforeTap = sink.clicks;
        pair.down(48, Zone.CAMERA, 450, 250, 3700);
        pair.down(49, Zone.UI, 750, 250, 3700);
        pair.updateMultiPosition(48, 490, 250);
        pair.updateMultiPosition(49, 750, 250);
        pair.move(48, 490, 250, 100, 100, 60, 3716);
        pair.move(49, 750, 250, 100, 100, 60, 3716);
        check(sink.camera, "a drag resolves a mixed pair when the other finger stays still");
        pair.up(49);
        check(sink.clicks == beforeTap + 1, "the stationary finger can still tap a spell");
        pair.up(48);
        input.setUiMode(false);
        sink.events.clear();
        input.down(30, Zone.TARGET, 900, 600, 4000);
        check(!sink.events.contains("TARGET:true"), "Target waits for tap or hold instead of selecting an enemy immediately");
        input.up(30);
        check(sink.events.contains("TARGET:true") && sink.held.isEmpty(), "short Target tap cycles once and releases its key");
        sink.events.clear();
        input.down(19, Zone.CAMERA, 600, 250, 5000);
        input.move(19, 640, 250, 100, 100, 60, 0);
        input.down(30, Zone.TARGET, 900, 600, 5000);
        input.advanceTime(5549);
        check(!sink.events.contains("CORPSE:true"), "corpse selection waits for the hold threshold");
        input.advanceTime(5550);
        input.advanceTime(5800);
        input.up(30);
        input.up(19);
        check(sink.events.stream().filter("CORPSE:true"::equals).count() == 1, "holding Target selects a corpse once");
        check(!sink.events.contains("TARGET:true") && sink.held.isEmpty(), "a corpse hold never cycles a living enemy on press or release");
        sink.events.clear();
        input.down(30, Zone.TARGET, 900, 600, 6000);
        input.cancel();
        input.up(30);
        check(!sink.events.contains("TARGET:true") && !sink.events.contains("CORPSE:true"), "cancelling a pending Target press selects nothing");
        for (Zone zone : new Zone[]{Zone.MORE, Zone.PLAY, Zone.MENUS, Zone.HANDLE, Zone.KEYBOARD, Zone.INSPECT}) {
            sink.events.clear();
            input.down(32, zone, 400, 40, 7000);
            input.cancel();
            check(sink.events.isEmpty(), "focus loss and rotation cannot open " + zone);
            input.down(32, zone, 400, 40, 7000);
            input.up(32);
            check(sink.events.size() == 2, zone + " runs once on release");
        }
        sink.events.clear();
        input.down(32, Zone.TARGET, 900, 600, 7000);
        input.move(32, 400, 600, 100, 100, 60, 0);
        input.advanceTime(8000);
        input.up(32);
        check(sink.events.isEmpty(), "sliding off Target cancels both tap and corpse hold");
        int beforeClick = sink.clicks, beforeContext = sink.contexts, beforeHover = sink.hovers;
        input.down(32, Zone.STICK, 100, 100, 7000);
        input.down(33, Zone.STICK, 100, 100, 7000);
        input.advanceTime(8000);
        input.up(33);
        input.up(32);
        check(sink.clicks == beforeClick && sink.contexts == beforeContext, "a duplicate stick touch never interacts with the world");
        input.setInspectMode(true);
        input.down(32, Zone.CAMERA, 700, 400, 7000);
        input.move(32, 750, 400, 100, 100, 60, 0);
        input.advanceTime(8000);
        input.up(32);
        check(input.isUiMode() && input.isInspectMode() && sink.hovers > beforeHover, "Inspect follows the finger over window content");
        check(sink.clicks == beforeClick && sink.contexts == beforeContext && !sink.dragging && !sink.camera,
                "inspection cannot cast, equip, use, right-click or drag");
        input.setUiMode(false);
        check(!input.isInspectMode(), "Play exits inspection");
        checkStickDirections();
        checkStickScroll();
        checkAutoRunAndFeedback();
        checkStickReach();
        checkLayouts();
        checkToolbarBottom();
        checkMovedBounds();
        checkWheel();
        if (args.length > 0) checkAddonGeometry(Path.of(args[0]));
        Path root = Files.createTempDirectory("wehavephones-touch-fixture");
        try {
            byte[] script = "-- fixture\n".getBytes(StandardCharsets.UTF_8);
            MobileTouchSetup.prepare(root.toFile(), false, 11509, script);
            check(!Files.exists(root.resolve("Interface")), "default off leaves install untouched");
            Path addons = root.resolve("Interface/AddOns");
            Files.createDirectories(addons.resolve("ConsolePort"));
            Files.createDirectories(addons.resolve("ConsolePort_Bar"));
            Files.createDirectories(addons.resolve("ConsolePort_Cursor.disabled"));
            Files.createDirectories(addons.resolve("WeHavePhonesControllerSetup"));
            Files.createDirectories(addons.resolve("UserAddon"));
            Path config = root.resolve("WTF/Config.wtf");
            Files.createDirectories(config.getParent());
            Files.writeString(config, "SET portal \"us\"\r\nSET InputDeviceInterfaceStyle \"1\"\r\n");
            MobileTouchSetup.prepare(root.toFile(), true, 11509, script);
            String touchConfig = Files.readString(config);
            check(touchConfig.contains("SET GamePadEnable \"0\"\r\n") && touchConfig.contains("SET InputDeviceInterfaceStyle \"0\"\r\n")
                    && !touchConfig.contains("InputDeviceInterfaceStyle \"1\"") && touchConfig.contains("SET portal \"us\""),
                    "touch starts the game with the controller and gamepad UI off");
            check(Files.isDirectory(addons.resolve("ConsolePort.disabled")) && !Files.exists(addons.resolve("ConsolePort")), "touch disables core");
            check(Files.isDirectory(addons.resolve("ConsolePort_Bar.disabled")), "touch disables suite");
            check(Files.isDirectory(addons.resolve("WeHavePhonesControllerSetup.disabled")), "touch disables controller setup");
            check(Files.isDirectory(addons.resolve("UserAddon")), "unrelated addons preserved");
            Path mode = addons.resolve("WeHavePhonesTouch/Mode.lua");
            check(Files.readString(mode).contains("true"), "generated addon enabled");
            check(Files.readString(mode).contains("addon.scale = 1.50"), "the app-wide interface size reaches the addon");
            MobileTouchSetup.prepare(root.toFile(), true, 1.75f, 11509, script);
            check(Files.readString(mode).contains("addon.scale = 1.75"), "a chosen interface size is written for the next login");
            for (float size : MobileTouchSetup.SCALES) {
                MobileTouchSetup.prepare(root.toFile(), true, size, 11509, script);
                check(Files.readString(mode).contains(String.format(java.util.Locale.US, "addon.scale = %.2f\n", size)),
                        "every offered interface size reaches the addon unchanged");
            }
            check(MobileTouchSetup.SCALES[0] == .75f && MobileTouchSetup.SCALES.length == 6, "the menu offers sizes from 75% to 175%");
            MobileTouchSetup.prepare(root.toFile(), true, 3f, 11509, script);
            check(Files.readString(mode).contains("addon.scale = 1.50"), "unknown sizes fall back to the default");
            MobileTouchSetup.prepare(root.toFile(), true, 1.5f, true, true, .48f, .62f, 1234, 11509, script);
            String positionedMode = Files.readString(mode);
            check(positionedMode.contains("addon.wheelLaunch = 1234\n") && positionedMode.contains("addon.wheelX = 0.48\n")
                    && positionedMode.contains("addon.wheelY = 0.62\n"), "a new launch sends the saved wheel position");
            check(positionedMode.contains("addon.extraBar = true\n"), "a launch sends the extra action bar choice");
            float[] bottoms = {0, .05f, .1f, .11f, .12f, .13f};
            MobileTouchSetup.prepare(root.toFile(), true, 1.5f, true, false, Float.NaN, Float.NaN, bottoms, 1234, 11509, script);
            check(Files.readString(mode).contains("addon.toolbarBottom = {[75] = 0.0000, [90] = 0.0500, [110] = 0.1000, "
                    + "[125] = 0.1100, [150] = 0.1200, [175] = 0.1300, }\n"), "a launch sends where the toolbar ends at every size");
            bottoms[2] = Float.NaN;
            MobileTouchSetup.prepare(root.toFile(), true, 1.5f, true, false, Float.NaN, Float.NaN, bottoms, 1234, 11509, script);
            check(!Files.readString(mode).contains("toolbarBottom"), "a toolbar column keeps the addon's own band");
            MobileTouchSetup.prepare(root.toFile(), true, 11509, script);
            check(!Files.readString(mode).contains("addon.wheelX"), "the default wheel position clears any previous override");
            check(Files.readString(mode).contains("addon.extraBar = false\n"), "the extra action bar is off by default");
            check(Files.readString(config).equals(touchConfig), "repeated touch launches keep the first saved controller settings");
            MobileTouchSetup.prepare(root.toFile(), false, 11509, script);
            check(Files.isDirectory(addons.resolve("ConsolePort")) && Files.isDirectory(addons.resolve("ConsolePort_Bar")), "opt-out restores owned folders");
            String restoredConfig = Files.readString(config);
            check(restoredConfig.contains("SET InputDeviceInterfaceStyle \"1\"") && !restoredConfig.contains("GamePadEnable")
                    && !Files.exists(root.resolve(MobileTouchSetup.CVARS)), "opt-out restores the gamepad UI and removes added settings");
            check(Files.isDirectory(addons.resolve("ConsolePort_Cursor.disabled")), "user-disabled module remains disabled");
            check(Files.readString(mode).contains("false"), "addon stays to restore each character's settings");
            MobileTouchSetup.prepare(root.toFile(), false, 11509, script);
            check(!Files.exists(root.resolve("WTF/.wehavephones-touch-consoleport")), "repeated opt-out is safe");
            Files.createDirectories(addons.resolve("ConsolePort.disabled"));
            boolean refused = false;
            try { MobileTouchSetup.prepare(root.toFile(), true, 11509, script); }
            catch (java.io.IOException expected) { refused = true; }
            check(refused && Files.isDirectory(addons.resolve("ConsolePort")), "conflicts never overwrite an existing folder");
        } finally {
            try (java.util.stream.Stream<Path> paths = Files.walk(root)) {
                for (Path path : (Iterable<Path>) paths.sorted(java.util.Comparator.reverseOrder())::iterator) Files.delete(path);
            }
        }
        System.out.println("TouchSelfTest PASS (" + checks + " checks)");
    }

    /** Pushes the stick to an angle, counterclockwise from right, and returns the held directions. */
    private static String push(MobileTouchInput input, Sink sink, double angle, float distance) {
        input.move(1, 200 + (float) Math.cos(Math.toRadians(angle)) * distance,
                300 - (float) Math.sin(Math.toRadians(angle)) * distance, 200, 300, 60, 0);
        StringBuilder held = new StringBuilder();
        for (Key key : new Key[]{Key.FORWARD, Key.BACK, Key.LEFT, Key.RIGHT}) if (sink.held.contains(key)) held.append(key.name().charAt(0));
        return held.toString();
    }

    /** Two fingers land {@code gap} pixels and {@code late} ms apart, then both move down. */
    private static MobileTouchInput land(Sink sink, Zone first, Zone second, float gap, long late) {
        MobileTouchInput input = new MobileTouchInput(sink, 8);
        input.down(1, first, 100, 300, 1000);
        input.down(2, second, 100 + gap, 300, 1000 + late);
        for (int y = 304; y <= 400; y += 4) {
            input.updateMultiPosition(1, 100, y);
            input.updateMultiPosition(2, 100 + gap, y);
            input.move(1, 100, y, 100, 300, 60, 1000 + late + y);
            input.move(2, 100 + gap, y, 100, 300, 60, 1000 + late + y);
        }
        return input;
    }

    private static void checkStickScroll() {
        Zone[][] pairs = {{Zone.STICK, Zone.STICK}, {Zone.STICK, Zone.UI}, {Zone.UI, Zone.STICK}, {Zone.STICK, Zone.CAMERA}, {Zone.CAMERA, Zone.STICK}};
        for (Zone[] zones : pairs) {
            for (long late : new long[]{0, 30, 150}) {
                String name = zones[0] + " and " + zones[1] + " " + late + " ms apart";
                Sink sink = new Sink();
                MobileTouchInput input = land(sink, zones[0], zones[1], 50, late);
                check(sink.scrolls > 0 && !input.isStickHeld(), "fingers together on the stick scroll: " + name);
                check(sink.scrollX == 125 && sink.scrollY == 300, "the scroll stays where the fingers landed: " + name);
                input.up(1);
                input.up(2);
                check(sink.events.isEmpty() && sink.clicks == 0, "scrolling over the stick never moves, turns or clicks: " + name);
                input.down(3, Zone.STICK, 100, 300, 3000);
                input.move(3, 100, 250, 100, 300, 60, 3050);
                check(sink.held.contains(Key.FORWARD), "the stick works after a scroll: " + name);
            }
        }
        Sink late = new Sink();
        check(land(late, Zone.STICK, Zone.STICK, 50, 200).isStickHeld() && late.scrolls == 0 && late.held.contains(Key.BACK),
                "a later finger leaves the stick alone");
        Sink far = new Sink();
        check(land(far, Zone.STICK, Zone.UI, 400, 0).isStickHeld() && far.scrolls == 0, "two thumbs landing apart move and act");
        Sink moving = new Sink();
        MobileTouchInput input = new MobileTouchInput(moving, 8);
        input.down(1, Zone.STICK, 100, 300, 1000);
        input.move(1, 100, 250, 100, 300, 60, 1040);
        input.down(2, Zone.STICK, 150, 300, 1080);
        input.move(2, 150, 400, 100, 300, 60, 1120);
        check(moving.held.contains(Key.FORWARD) && moving.scrolls == 0, "a finger beside a pushed stick never scrolls");
        // One finger of a close pair on the camera area trails the other.
        Sink trail = new Sink();
        MobileTouchInput camera = new MobileTouchInput(trail, 8);
        camera.down(1, Zone.CAMERA, 600, 300, 1000);
        camera.down(2, Zone.CAMERA, 612, 340, 1000);
        camera.updateMultiPosition(2, 612, 352);
        camera.move(2, 612, 352, 100, 100, 60, 1010);
        camera.updateMultiPosition(1, 600, 310);
        camera.updateMultiPosition(2, 612, 378);
        camera.move(1, 600, 310, 100, 100, 60, 1020);
        camera.move(2, 612, 378, 100, 100, 60, 1020);
        for (int y = 315; y <= 420; y += 5) {
            camera.updateMultiPosition(1, 600, y);
            camera.updateMultiPosition(2, 612, y + 60);
            camera.move(1, 600, y, 100, 100, 60, 1030);
        }
        check(trail.scrolls >= 2, "a close scroll whose upper finger trails is not a pinch, got " + trail.scrolls);
    }

    private static void checkStickDirections() {
        Sink sink = new Sink();
        MobileTouchInput input = new MobileTouchInput(sink, 8);
        String[] directions = {"R", "FR", "F", "FL", "L", "BL", "B", "BR"};
        for (float distance : new float[]{20, 60, 200}) {
            for (int angle = 0; angle < 360; angle++) {
                double border = Math.abs((angle + 22.5) % 45);
                if (Math.min(border, 45 - border) < .1) continue;
                input.down(1, Zone.STICK, 200, 300, 0);
                String expected = directions[(int) Math.round(angle / 45.0) % 8];
                check(push(input, sink, angle, distance).equals(expected),
                        angle + " degrees at " + distance + " px moves " + expected + " at any push length");
                input.up(1);
                check(sink.held.isEmpty(), "lifting the thumb stops every direction");
            }
        }
        input.down(1, Zone.STICK, 200, 300, 0);
        check(push(input, sink, 90, 14).isEmpty(), "the center of the stick does not move the character");
        check(push(input, sink, 90, 60).equals("F"), "straight up runs forward");
        check(push(input, sink, 66, 60).equals("F"), "a thumb just past a border keeps its direction");
        check(push(input, sink, 63, 60).equals("FR"), "a clear push past the border turns into the diagonal");
        check(push(input, sink, 69, 60).equals("FR"), "the diagonal holds just past the same border");
        check(push(input, sink, 72, 60).equals("F"), "a clear push back returns to forward");
        check(push(input, sink, 180, 60).equals("L"), "the stick turns left");
        check(push(input, sink, -178, 60).equals("L"), "left holds across the angle wrap");
        check(push(input, sink, 0, 60).equals("R"), "the stick turns right");
        check(push(input, sink, -24, 60).equals("R"), "right holds just past its lower border");
        check(push(input, sink, 0, 5).isEmpty(), "returning to the center stops");
        input.cancel();
        input.down(1, Zone.STICK, 200, 300, 0);
        check(push(input, sink, 66, 60).equals("FR"), "a new touch never keeps the last direction");
        input.up(1);
    }

    private static void checkAutoRunAndFeedback() {
        Sink sink = new Sink();
        MobileTouchInput input = new MobileTouchInput(sink, 8);
        float radius = 60, lockY = 300 - radius * MobileTouchInput.RUN_LOCK_OFFSET;
        input.down(1, Zone.STICK, 200, 300, 0);
        input.move(1, 200, 270, 200, 300, radius, 0);
        check(!input.isRunLockShown(), "a short forward push does not offer auto run");
        input.move(1, 200, 300 - radius * 1.8f, 200, 300, radius, 0);
        check(input.isRunLockShown() && !input.isRunLockArmed() && sink.held.contains(Key.FORWARD),
                "a full forward push shows the runner without arming auto run");
        input.move(1, 205, lockY, 200, 300, radius, 0);
        check(input.isRunLockArmed() && sink.held.contains(Key.FORWARD), "reaching the runner arms auto run at once");
        input.up(1);
        int released = sink.events.indexOf("FORWARD:false"), locked = sink.events.indexOf("AUTORUN:true");
        check(released >= 0 && locked > released && sink.events.contains("AUTORUN:false") && sink.held.isEmpty(),
                "releasing on the runner lets go of forward, then toggles auto run once");
        check(input.isAutoRunning() && !input.isRunLockShown(), "auto run stays on after the thumb lifts");
        input.down(2, Zone.STICK, 200, 300, 100);
        input.move(2, 140, 300, 200, 300, radius, 0);
        input.up(2);
        check(input.isAutoRunning(), "strafing steers without ending auto run");
        input.down(3, Zone.STICK, 200, 300, 200);
        input.move(3, 200, 350, 200, 300, radius, 0);
        input.up(3);
        check(!input.isAutoRunning(), "moving backward ends auto run, as it does in WoW");
        sink.events.clear();
        input.down(7, Zone.STICK, 200, 300, 0);
        input.move(7, 200, 300 - radius * 1.8f, 200, 300, radius, 0);
        input.advanceTime(1000);
        input.up(7);
        check(!sink.events.contains("AUTORUN:true"), "a long forward push remains ordinary movement");
        input.down(8, Zone.STICK, 200, 300, 0);
        input.move(8, 200 + radius, lockY + radius * .8f, 200, 300, radius, 0);
        check(input.isRunLockArmed(), "stopping short of the runner and beside it still arms");
        input.move(8, 200, lockY - radius, 200, 300, radius, 0);
        check(input.isRunLockArmed(), "sliding past the runner stays armed");
        input.move(8, 200 + radius * 2, lockY, 200, 300, radius, 0);
        check(!input.isRunLockArmed(), "far to the side is ordinary movement");
        input.up(8);
        input.down(4, Zone.STICK, 200, 300, 300);
        input.move(4, 200, lockY, 200, 300, radius, 300);
        input.move(4, 200, 280, 200, 300, radius, 400);
        input.up(4);
        check(!sink.events.contains("AUTORUN:true") && !input.isAutoRunning(), "sliding back down cancels the lock");
        input.toggleAutoRun();
        input.down(9, Zone.STICK, 200, 300, 1000);
        input.advanceTime(1000 + MobileTouchInput.HOLD_MS);
        input.up(9);
        check(input.isAutoRunning() && !sink.events.contains("AUTORUN:true"), "resting a thumb on the stick keeps auto run");
        input.down(9, Zone.STICK, 200, 300, 2000);
        input.advanceTime(2080);
        input.up(9);
        check(!input.isAutoRunning() && java.util.Collections.frequency(sink.events, "AUTORUN:true") == 1,
                "tapping the stick stops auto run");
        input.down(9, Zone.STICK, 200, 300, 3000);
        input.advanceTime(3080);
        input.up(9);
        check(!input.isAutoRunning() && java.util.Collections.frequency(sink.events, "AUTORUN:true") == 1,
                "tapping the stick never starts auto run");
        sink.events.clear();
        input.setRunLockRoom(3);
        check(Math.abs(input.getRunLockOffset() - (3 - MobileTouchInput.RUN_LOCK_RADIUS)) < .001f, "the runner stays on screen above a large stick");
        input.setRunLockRoom(1);
        check(input.getRunLockOffset() == MobileTouchInput.RUN_LOCK_MIN_OFFSET, "the runner never sits on the stick");
        input.setRunLockRoom(10);
        check(input.getRunLockOffset() == MobileTouchInput.RUN_LOCK_OFFSET, "the runner stays within thumb reach");
        input.down(5, Zone.STICK, 200, 300, 400);
        input.move(5, 200, lockY, 200, 300, radius, 0);
        input.cancel();
        check(!input.isRunLockShown() && !sink.events.contains("AUTORUN:true"), "cancellation never locks auto run");
        input.toggleAutoRun();
        check(input.isAutoRunning(), "the menu toggle tracks auto run");
        input.toggleAutoRun();

        check(input.pendingHold(0, 120) == null, "no hold indicator without a finger");
        input.down(6, Zone.UI, 500, 400, 1000);
        check(input.pendingHold(1100, 120) == null, "quick taps never flash a hold indicator");
        MobileTouchInput.Hold hold = input.pendingHold(1275, 120);
        check(hold != null && hold.zone == Zone.UI && Math.abs(hold.progress - .5f) < .01f && hold.x == 500,
                "a held finger shows right-click progress where it touches");
        input.move(6, 540, 400, 200, 300, radius, 0);
        check(input.pendingHold(1300, 120) == null, "dragging cancels the hold indicator");
        input.up(6);
        input.down(7, Zone.TARGET, 900, 500, 2000);
        check(input.isPressed(Zone.TARGET) && !input.isPressed(Zone.JUMP), "pressed keys are reported for feedback");
        hold = input.pendingHold(2400, 120);
        check(hold != null && hold.zone == Zone.TARGET, "the Target key shows its corpse hold progress");
        input.advanceTime(2600);
        check(!input.isPressed(Zone.TARGET) && input.pendingHold(2600, 120) == null, "a completed hold ends its indicator");
        input.up(7);

        for (float aspect : new float[]{1, 4f / 3, 16f / 9, 19.5f / 9}) {
            float height = 1000, width = height * aspect;
            for (float[] rect : MobileTouchInput.cameraRects(width, height)) {
                check(MobileTouchInput.isCameraArea((rect[0] + rect[2]) / 2 * width, (rect[1] + rect[3]) / 2 * height, width, height),
                        "drawn camera areas match their gestures");
                check(rect[0] >= 0 && rect[2] <= 1 && rect[1] >= 0 && rect[3] <= 1, "camera areas stay inside the game");
            }
        }
    }

    private static void checkStickReach() {
        // Floating stick activation area scales smoothly and never shrinks below the fixed stick hitbox.
        float r = 70, homeX = 200, width = 2400;
        float defaultRight = MobileTouchLayout.floatingStickReach(r, homeX, width, true, 100);
        check(Math.abs(defaultRight - 600f) < .01f, "100% floating stick right reach matches left third of screen");
        float halfRight = MobileTouchLayout.floatingStickReach(r, homeX, width, true, 50);
        check(Math.abs(halfRight - 342f) < .01f, "50% floating stick right reach halves the room beside the stick");
        float minLeft = MobileTouchLayout.floatingStickReach(r, homeX, width, false, 0);
        check(Math.abs(minLeft - r * MobileTouchLayout.STICK_BASE_REACH) < .01f,
                "the smallest floating stick area is the stick itself");
        check(MobileTouchLayout.floatingStickReach(r, homeX, width, true, 0) == minLeft,
                "the smallest floating stick area is the same on both sides");
        for (int area = 1; area <= MobileTouchLayout.MAX_FLOATING_STICK_AREA; area++) {
            for (boolean right : new boolean[]{false, true}) {
                check(MobileTouchLayout.floatingStickReach(r, homeX, width, right, area)
                        > MobileTouchLayout.floatingStickReach(r, homeX, width, right, area - 1), "every step changes the floating stick area");
            }
        }
        float clampedLow = MobileTouchLayout.floatingStickReach(r, homeX, width, true, -20);
        float atMin = MobileTouchLayout.floatingStickReach(r, homeX, width, true, MobileTouchLayout.MIN_FLOATING_STICK_AREA);
        check(Math.abs(clampedLow - atMin) < .01f, "floating stick area clamps below minimum");
        float clampedHigh = MobileTouchLayout.floatingStickReach(r, homeX, width, true, 500);
        float atMax = MobileTouchLayout.floatingStickReach(r, homeX, width, true, MobileTouchLayout.MAX_FLOATING_STICK_AREA);
        check(Math.abs(clampedHigh - atMax) < .01f && atMax > defaultRight, "floating stick area clamps above maximum");
    }

    private static void checkLayouts() {
        int compactColumns = 0, overflowed = 0;
        for (int height : new int[]{480, 600, 720, 1080, 1440, 2160}) {
            for (float aspect : new float[]{1, 6f / 5, 5f / 4, 4f / 3, 3f / 2, 16f / 10, 16f / 9, 2, 19.5f / 9, 21f / 9, 32f / 9}) {
                for (float density : new float[]{1, 1.5f, 2.75f, 4}) {
                    float width = height * aspect, inset = height * .035f;
                    // Native-shaped games, and 16:9 or 4:3 games letterboxed inside a wider phone.
                    for (float guest : new float[]{aspect, 16f / 9, 4f / 3}) {
                        if (guest > aspect) continue;
                        MobileTouchLayout.Bounds viewport = MobileTouchLayout.viewport(width, height, height * guest, height, false);
                        MobileTouchLayout play = null;
                        for (float size : MobileTouchSetup.SCALES) for (boolean windows : new boolean[]{false, true}) {
                            if (!windows) play = null;
                            MobileTouchLayout layout = new MobileTouchLayout(width, height, density, inset, 0, inset, inset, viewport, windows,
                                    MobileTouchLayout.controlScale(size));
                            checkLayout(layout, width, height, density, inset, viewport, windows);
                            if (play == null) play = layout;
                            else for (int key : new int[]{MobileTouchLayout.PLAY, MobileTouchLayout.MENUS, MobileTouchLayout.ESCAPE, MobileTouchLayout.MORE}) {
                                if (layout.column) check(layout.buttons[key].bottom <= play.buttons[MobileTouchLayout.TARGET].top + .01f,
                                        "the Menus column stays above where Target, Use and Jump return");
                                check(play.buttons[key].left == layout.buttons[key].left && play.buttons[key].top == layout.buttons[key].top,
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
        // The S23+ at its native resolution, 16:9 and 4:3 games, and common tablets and foldables keep every key.
        float[][] devices = {{2340, 1080, 2.625f, 2340, 1080}, {2340, 1080, 2.625f, 1920, 1080}, {2340, 1080, 2.625f, 1440, 1080},
                {2340, 1080, 2.8125f, 2340, 1080}, {2340, 1080, 2.8125f, 1920, 1080},
                {2400, 1080, 2.75f, 2400, 1080}, {2560, 1600, 2, 2560, 1600}, {2048, 1536, 2, 2048, 1536},
                {2208, 1840, 2.6f, 2208, 1840}, {2176, 1812, 2.34f, 2176, 1812}, {1920, 1200, 1.5f, 1920, 1200}};
        for (float[] device : devices) {
            MobileTouchLayout.Bounds viewport = MobileTouchLayout.viewport(device[0], device[1], device[3], device[4], false);
            MobileTouchLayout layout = new MobileTouchLayout(device[0], device[1], device[2], 0, 0, 0, 0, viewport, false);
            check(!layout.overflow && layout.side >= 40 * device[2] - .01f,
                    "phones, tablets and foldables keep Map and Bags on full-size keys");
            for (float size : MobileTouchSetup.SCALES) {
                float controls = MobileTouchLayout.controlScale(size);
                MobileTouchLayout sized = new MobileTouchLayout(device[0], device[1], device[2], 0, 0, 0, 0, viewport, false, controls);
                check(!sized.overflow && sized.side >= 40 * device[2] * Math.min(1, controls) - .01f && sized.side >= 30 * device[2] - .01f,
                        "every interface size keeps Map and Bags, on keys of at least 30 dp");
                MobileTouchLayout.Bounds jump = sized.buttons[MobileTouchLayout.JUMP], full = layout.buttons[MobileTouchLayout.JUMP];
                check(Math.abs(jump.bottom - full.bottom) < .5f && Math.abs(jump.right - full.right) < .01f,
                        "Target, Use and Jump keep their bottom right corner at every size");
                check(Math.abs(sized.radius - layout.radius * controls) < .01f && Math.abs(sized.stickY - layout.stickY) < .01f,
                        "the stick scales around the same center height");
            }
        }
        MobileTouchLayout.Bounds viewport = MobileTouchLayout.viewport(2340, 1080, 1280, 720, false);
        check(Math.abs(viewport.left - 210) < .01f && viewport.top == 0 && viewport.width() == 1920,
                "16:9 guest letterboxing matches the renderer on the S23");
        check(!viewport.contains(100, 500) && viewport.contains(1000, 500), "letterbox taps cannot reach guest windows");
        viewport = MobileTouchLayout.viewport(1600, 1200, 1920, 1080, false);
        check(Math.abs(viewport.top - 150) < .01f && viewport.left == 0, "4:3 hosts letterbox the vertical axis correctly");
        viewport = MobileTouchLayout.viewport(1600, 1200, 1920, 1080, true);
        check(viewport.width() == 1600 && viewport.height() == 1200, "stretched guests use independent axis scaling");
    }

    private static void checkToolbarBottom() {
        for (float size : MobileTouchSetup.SCALES) {
            float controls = MobileTouchLayout.controlScale(size);
            // The S23+, where the toolbar all but fills the band.
            float phone = MobileTouchLayout.toolbarBottom(2340, 1080, 2.8125f, 0, 0, 0, 0, 2340, 1080, controls);
            check(phone <= MobileTouchLayout.TOOLBAR_BAND * controls + .0001f && phone > MobileTouchLayout.TOOLBAR_BAND * controls - .03f,
                    "scores barely move on phones");
            // A 16:9 game on a 4:3 tablet has black bars that hold the toolbar.
            float barred = MobileTouchLayout.toolbarBottom(2048, 1536, 2, 0, 0, 0, 0, 1920, 1080, controls);
            check(barred >= 0 && barred < .02f, "scores start at the top when the toolbar sits in the black bar");
            float wide = MobileTouchLayout.toolbarBottom(2560, 1600, 2, 0, 0, 0, 0, 1920, 1080, controls);
            check(wide > 0 && wide < MobileTouchLayout.TOOLBAR_BAND * controls * .7f, "a black bar that holds part of the toolbar counts");
            check(Float.isNaN(MobileTouchLayout.toolbarBottom(2048, 1536, 2, 0, 0, 0, 0, 2048, 1536, controls)),
                    "a toolbar column has no row to clear");
        }
    }

    private static void checkMovedBounds() {
        check(!MobileTouchLayout.canHide(MobileTouchLayout.MORE) && !MobileTouchLayout.canHide(MobileTouchLayout.HANDLE),
                "the editor never hides the Menu key or the Controls tab");
        check(MobileTouchLayout.canHide(MobileTouchLayout.JUMP) && MobileTouchLayout.canHide(MobileTouchLayout.PLAY)
                && MobileTouchLayout.canHide(MobileTouchLayout.COUNT), "other keys and the stick can be hidden");
        MobileTouchLayout.Bounds screen = MobileTouchLayout.viewport(2340, 1080, 2340, 1080, true);
        MobileTouchLayout.Bounds safe = MobileTouchLayout.viewport(2340, 1080, 1920, 1080, false);
        for (float size : MobileTouchSetup.SCALES) {
            MobileTouchLayout layout = new MobileTouchLayout(2340, 1080, 2.75f, 100, 50, 100, 50, screen, false,
                    MobileTouchLayout.controlScale(size));
            MobileTouchLayout.Bounds jump = layout.buttons[MobileTouchLayout.JUMP];
            MobileTouchLayout.Bounds moved = jump.centeredInside(420, 400, safe);
            check(Math.abs(moved.width() - jump.width()) < .01f && Math.abs(moved.height() - jump.height()) < .01f,
                    "moving preserves the button dimensions at every interface size");
            check(Math.abs(moved.left + moved.width() / 2 - 420) < .01f &&
                    Math.abs(moved.top + moved.height() / 2 - 400) < .01f,
                    "scaling around a custom center preserves its position");
            MobileTouchLayout.Bounds corner = jump.centeredInside(0, 1080, safe);
            check(Math.abs(corner.left - safe.left) < .01f && Math.abs(corner.bottom - safe.bottom) < .01f,
                    "moving to a corner keeps the whole hit target inside the safe area");
        }
    }

    private static void checkLayout(MobileTouchLayout layout, float width, float height, float density, float inset,
                                    MobileTouchLayout.Bounds viewport, boolean windows) {
        int count = 0;
        for (int i = 0; i < layout.buttons.length; i++) {
            MobileTouchLayout.Bounds a = layout.buttons[i];
            if (a == null) continue;
            if (i != MobileTouchLayout.SHIFT) count++;
            check(a.left >= inset - .01f && a.right <= width - inset + .01f && a.top >= 0 && a.bottom <= height - inset,
                    "every control stays inside cutout and navigation safe bounds");
            check(a.contains((a.left+a.right)/2, (a.top+a.bottom)/2), "visible controls own their hit targets");
            for (int j = i + 1; j < layout.buttons.length; j++) {
                MobileTouchLayout.Bounds b = layout.buttons[j];
                if (b != null) check(a.right <= b.left + .01f || b.right <= a.left + .01f || a.bottom <= b.top + .01f || b.bottom <= a.top + .01f,
                        "native controls never overlap one another");
            }
        }
        check(layout.buttons[MobileTouchLayout.SHIFT] != null, "both modes have a place for the Shift key");
        int toolbar = layout.overflow ? 4 : 6;
        check(count == toolbar + (windows ? 0 : 3), "Menus removes the movement and combat controls");
        check(layout.buttons[MobileTouchLayout.HANDLE] == null, "the collapsed handle is separate from the toolbar");
        check(layout.overflow == (layout.buttons[MobileTouchLayout.MORE] != null && layout.buttons[windows ? MobileTouchLayout.KEYBOARD : MobileTouchLayout.MAP] == null),
                "only overflowed keys leave the toolbar, and the menu always remains");
        float vpH = viewport.height(), aspect = viewport.width() / vpH;
        check(layout.column == MobileTouchLayout.isCompact(aspect), "the toolbar follows the addon's layout family");
        for (int key : new int[]{MobileTouchLayout.ESCAPE, MobileTouchLayout.MAP, MobileTouchLayout.BAGS, MobileTouchLayout.MORE,
                MobileTouchLayout.PLAY, MobileTouchLayout.MENUS, MobileTouchLayout.KEYBOARD, MobileTouchLayout.INSPECT}) {
            MobileTouchLayout.Bounds b = layout.buttons[key];
            if (b == null) continue;
            if (!layout.column) {
                check(b.right <= viewport.right - (MobileTouchLayout.MINIMAP_RESERVE + MobileTouchLayout.ZONE_GAP) * vpH + .01f,
                        "the toolbar leaves the minimap square free");
                check(b.left >= viewport.right - (MobileTouchLayout.MINIMAP_RESERVE + MobileTouchLayout.ZONE_GAP
                        + MobileTouchLayout.toolbarZone(aspect)) * vpH - .01f, "the toolbar stays right of the unit frames");
                if (viewport.top == 0) check(b.bottom <= viewport.top + MobileTouchLayout.TOOLBAR_BAND * layout.controls * vpH + .01f,
                        "the toolbar stays inside the band the addon keeps free");
            } else {
                float layoutWidth = Math.min(viewport.width() * .8f, vpH * 16 / 9);
                check(b.left >= viewport.left + (viewport.width() + layoutWidth) / 2 - .01f, "the toolbar column stays in the right rail");
                MobileTouchLayout.Bounds target = layout.buttons[MobileTouchLayout.TARGET];
                if (target != null) check(b.bottom <= target.top + .01f, "the column stays above Target, Use and Jump");
            }
        }
        check(layout.stickX - layout.radius * 1.2f >= inset && layout.stickY + layout.radius * 1.2f < height - inset,
                "the entire stick hit region stays reachable");
        for (float edge : new float[]{-1000, .5f, 1000}) {
            MobileTouchLayout.Bounds handle = MobileTouchLayout.handle(width, height, density,
                    width * edge, height * edge, inset, 0, inset, inset);
            check(handle.left >= inset && handle.right <= width - inset + .01f
                            && handle.top >= 0 && handle.bottom <= height - inset + .01f,
                    "the movable Controls handle cannot be lost beyond safe screen edges");
        }
    }

    private static int count(Sink sink, String event) {
        int n = 0;
        for (String e : sink.events) if (e.equals(event)) n++;
        return n;
    }

    private static void checkWheel() {
        // The S23+ in Play: the wheel sits left of Target, Use and Jump.
        MobileTouchLayout.Bounds viewport = MobileTouchLayout.viewport(2340, 1080, 2340, 1080, false);
        MobileTouchLayout layout = new MobileTouchLayout(2340, 1080, 2.625f, 0, 0, 0, 0, viewport, false);
        MobileTouchLayout.Wheel wheel = new MobileTouchLayout.Wheel(viewport, 2340f / 1080, 1, Float.NaN, Float.NaN);
        check(wheel.contains(wheel.x - 300, wheel.y - 200),
                "wide games have an action wheel");
        check(!wheel.contains(wheel.x + 200, wheel.y) && !wheel.contains(wheel.x - 50, wheel.y + 120),
                "the wheel takes no touches right of its slots or below its hub");
        for (MobileTouchLayout.Bounds button : layout.buttons) {
            if (button == null) continue;
            for (float fx : new float[]{0, .5f, 1}) for (float fy : new float[]{0, .5f, 1}) {
                check(!wheel.contains(button.left + button.width() * fx, button.top + button.height() * fy),
                        "native keys never fall inside the wheel");
            }
        }
        // Tablet shapes have the wheel too, in place of the taller grid: clear of every key, the
        // stick and the camera swipe areas, and on-screen, at every interface size.
        float[][] tablets = {{2360, 1640, 2}, {2388, 1668, 2}, {2732, 2048, 2}, {2048, 1536, 2}, {2560, 1600, 2},
                {1920, 1200, 1.5f}, {2208, 1840, 2.6f}, {2176, 1812, 2.34f}, {2160, 1856, 2.6f}, {1800, 1800, 2.4f},
                {1280, 1024, 1}, {1600, 1200, 4}};
        for (float[] tablet : tablets) {
            float width = tablet[0], height = tablet[1], density = tablet[2];
            for (float inset : new float[]{0, height * .035f}) {
                MobileTouchLayout.Bounds view = MobileTouchLayout.viewport(width, height, width, height, true);
                for (float size : MobileTouchSetup.SCALES) {
                    float controls = MobileTouchLayout.controlScale(size);
                    MobileTouchLayout play = new MobileTouchLayout(width, height, density, inset, inset, inset, inset, view, false, controls);
                    MobileTouchLayout.Wheel tabletWheel = new MobileTouchLayout.Wheel(view, width / height, controls, Float.NaN, Float.NaN);
                    MobileTouchLayout.Bounds reach = tabletWheel.bounds();
                    check(reach.left >= view.left - .01f && reach.top >= view.top - .01f && reach.right <= view.right + .01f
                            && reach.bottom <= view.bottom + .01f, "the tablet wheel's swipe area stays on-screen");
                    for (MobileTouchLayout.Bounds button : play.buttons) {
                        if (button == null) continue;
                        for (float fx = 0; fx <= 1; fx += .25f) for (float fy = 0; fy <= 1; fy += .25f) {
                            check(!tabletWheel.contains(button.left + button.width() * fx, button.top + button.height() * fy),
                                    "keys never fall inside the tablet wheel at " + width + "x" + height + ", size " + size);
                        }
                    }
                    for (int degrees = 0; degrees < 360; degrees += 10) {
                        double a = Math.toRadians(degrees);
                        check(!tabletWheel.contains(play.stickX + play.radius * 1.2f * (float) Math.cos(a),
                                        play.stickY + play.radius * 1.2f * (float) Math.sin(a)),
                                "the tablet wheel stays clear of the stick at " + width + "x" + height + ", size " + size);
                    }
                    // The wheel takes touches before the camera. Each camera area keeps its middle for swipes.
                    for (float[] rect : MobileTouchInput.cameraRects(view.width(), view.height())) {
                        check(!tabletWheel.contains(view.left + (rect[0] + rect[2]) / 2 * view.width(),
                                        view.top + (rect[1] + rect[3]) / 2 * view.height()),
                                "camera swipes keep room beside the tablet wheel at " + width + "x" + height + ", size " + size);
                    }
                    for (int i = 0; i < MobileTouchLayout.WHEEL_ANGLES.length; i++) {
                        double a = Math.toRadians(MobileTouchLayout.WHEEL_ANGLES[i]);
                        float r = i < 4 ? MobileTouchLayout.WHEEL_INNER : MobileTouchLayout.WHEEL_OUTER;
                        float cx = tabletWheel.x + r * tabletWheel.unitX * (float) Math.cos(a);
                        float cy = tabletWheel.y - r * tabletWheel.unitY * (float) Math.sin(a);
                        float halfX = MobileTouchLayout.WHEEL_SLOT * tabletWheel.unitX / 2, halfY = MobileTouchLayout.WHEEL_SLOT * tabletWheel.unitY / 2;
                        check(tabletWheel.contains(cx, cy), "every tablet wheel slot is a wheel touch");
                        for (float fx : new float[]{-1, 0, 1}) for (float fy : new float[]{-1, 0, 1}) {
                            float sx = cx + fx * halfX, sy = cy + fy * halfY;
                            for (MobileTouchLayout.Bounds button : play.buttons) {
                                if (button != null) check(!button.contains(sx, sy), "tablet wheel slots never cover a key");
                            }
                        }
                    }
                }
            }
        }
        MobileTouchLayout.Wheel moved = new MobileTouchLayout.Wheel(viewport, 16f / 9, 1, .48f, .62f);
        check(Math.abs(moved.x - .48f * viewport.width()) < .01f && Math.abs(moved.y - .62f * viewport.height()) < .01f,
                "a moved wheel uses viewport-relative coordinates under fullscreen stretching");
        check(moved.contains(moved.x - .32f * moved.unitX, moved.y)
                        && !moved.contains(wheel.x - .32f * wheel.unitX, wheel.y),
                "the swipe area travels with the wheel");
        for (float size : MobileTouchSetup.SCALES) {
            MobileTouchLayout.Wheel edge = new MobileTouchLayout.Wheel(viewport, 16f / 9, MobileTouchLayout.controlScale(size), 0, 0);
            check(Math.abs(edge.bounds().left - viewport.left) < .01f && Math.abs(edge.bounds().top - viewport.top) < .01f,
                    "moving the wheel to an edge keeps its reach on-screen at every scale");
        }
        float hx = moved.x, hy = moved.y, unit = moved.unitY, r = MobileTouchLayout.WHEEL_OUTER * unit;
        float rx = MobileTouchLayout.WHEEL_OUTER * moved.unitX;
        Sink sink = new Sink();
        MobileTouchInput input = new MobileTouchInput(sink, 8);
        input.setWheel(hx, hy, MobileTouchLayout.WHEEL_DEAD * unit, moved.unitX / unit);
        // A tap on a slot casts it, and a hold edits it.
        input.down(1, Zone.WHEEL, hx - rx, hy, 0);
        input.up(1);
        check(sink.clicks == 1 && !sink.camera, "a tap on a wheel slot clicks it");
        input.down(1, Zone.WHEEL, hx - rx, hy, 100);
        input.advanceTime(700);
        input.up(1);
        check(sink.contexts == 1 && sink.clicks == 1, "a hold on a wheel slot opens the editor without casting");
        // A swipe from the left end of the arc toward the top changes one ring, however far it goes.
        input.down(2, Zone.WHEEL, hx - rx, hy, 1000);
        for (int degrees = 180; degrees >= 90; degrees -= 3) {
            double a = Math.toRadians(degrees);
            input.move(2, hx + rx * (float) Math.cos(a), hy - r * (float) Math.sin(a), 0, 0, 1, 1000);
        }
        input.up(2);
        check(count(sink, "RING_NEXT:true") == 1 && count(sink, "RING_PREV:true") == 0,
                "a long swipe up the arc steps forward exactly one ring");
        input.down(7, Zone.WHEEL, hx - rx, hy, 1500);
        for (int degrees = 180; degrees >= 180 - MobileTouchInput.RING_STEP + 4; degrees -= 3) {
            double a = Math.toRadians(degrees);
            input.move(7, hx + rx * (float) Math.cos(a), hy - r * (float) Math.sin(a), 0, 0, 1, 1500);
        }
        input.up(7);
        check(count(sink, "RING_NEXT:true") == 1 && sink.clicks == 1, "a short swipe changes nothing and does not click");
        check(sink.clicks == 1 && sink.contexts == 1 && !sink.camera && !sink.dragging,
                "a wheel swipe never clicks, drags or turns the camera");
        input.down(3, Zone.WHEEL, hx, hy - r, 2000);
        input.move(3, hx - rx * .7f, hy - r * .7f, 0, 0, 1, 2000);
        input.up(3);
        check(count(sink, "RING_PREV:true") == 1, "a swipe down the arc steps back");
        // A straight drag from the hub outward is no swipe around it.
        input.down(4, Zone.WHEEL, hx, hy, 3000);
        input.move(4, hx - rx, hy - r * .1f, 0, 0, 1, 3000);
        input.up(4);
        check(count(sink, "RING_NEXT:true") == 1 && count(sink, "RING_PREV:true") == 1 && sink.clicks == 1,
                "a drag out of the hub changes nothing and does not click");
        // The camera finger keeps turning while the other thumb swipes the wheel.
        input.down(5, Zone.CAMERA, 1200, 400, 4000);
        input.move(5, 1240, 400, 0, 0, 1, 4000);
        input.down(6, Zone.WHEEL, hx - rx, hy, 4000);
        input.move(6, hx - rx * .7f, hy - r * .7f, 0, 0, 1, 4000);
        input.move(5, 1260, 400, 0, 0, 1, 4000);
        check(sink.camera && count(sink, "RING_NEXT:true") == 2, "wheel swipes and camera turns work together");
        input.up(6);
        input.up(5);
        check(!sink.camera, "lifting the camera finger releases it");
    }

    private static void checkAddonGeometry(Path path) throws Exception {
        for (String line : Files.readAllLines(path)) {
            String[] fields = line.split("\t");
            float rootWidth = Float.parseFloat(fields[0]), rootHeight = Float.parseFloat(fields[1]);
            float x = Float.parseFloat(fields[2]), y = Float.parseFloat(fields[3]);
            float w = Float.parseFloat(fields[4]), h = Float.parseFloat(fields[5]);
            // The addon's interface size sets the native control size it must stay clear of.
            float controls = MobileTouchLayout.controlScale(Float.parseFloat(fields[7]));
            for (float density : new float[]{1, 1.5f, 2.75f, 4}) {
                for (boolean letterboxed : new boolean[]{false, true}) {
                    float height = 1080, width = letterboxed ? 2340 : height * rootWidth / rootHeight;
                    float inset = height * .035f;
                    MobileTouchLayout.Bounds viewport = MobileTouchLayout.viewport(width, height, rootWidth, rootHeight, !letterboxed);
                    MobileTouchLayout nativeLayout = new MobileTouchLayout(width, height, density, inset, inset, inset, inset, viewport, false, controls);
                    float left = viewport.left + x / rootWidth * viewport.width();
                    float right = left + w / rootWidth * viewport.width();
                    float top = viewport.bottom - (y + h) / rootHeight * viewport.height();
                    float bottom = top + h / rootHeight * viewport.height();
                    for (int key = 0; key < nativeLayout.buttons.length; key++) {
                        MobileTouchLayout.Bounds button = nativeLayout.buttons[key];
                        // The Shift key is off by default and movable. The game does not make room for it.
                        if (key == MobileTouchLayout.SHIFT) continue;
                        if (button != null) check(right <= button.left + .1f || button.right <= left + .1f
                                        || bottom <= button.top + .1f || button.bottom <= top + .1f,
                                "actual Lua " + fields[6] + " geometry stays clear of native control hit regions at "
                                        + rootWidth + "x" + rootHeight + ", interface size " + fields[7] + ", density " + density
                                        + ", letterboxed " + letterboxed);
                    }
                    float closestX = Math.max(left, Math.min(right, nativeLayout.stickX));
                    float closestY = Math.max(top, Math.min(bottom, nativeLayout.stickY));
                    check(Math.hypot(closestX - nativeLayout.stickX, closestY - nativeLayout.stickY) >= nativeLayout.radius * 1.2f - .1f,
                            "actual Lua " + fields[6] + " geometry stays clear of the entire stick hit region at "
                                    + rootWidth + "x" + rootHeight + ", density " + density + ", letterboxed " + letterboxed);
                    // Wheel slots must be wheel touches, so a swipe over them changes ring.
                    if (fields[6].equals("wheel")) {
                        MobileTouchLayout.Wheel wheel = new MobileTouchLayout.Wheel(viewport, rootWidth / rootHeight,
                                controls, Float.NaN, Float.NaN);
                        for (float fx : new float[]{.01f, .5f, .99f}) for (float fy : new float[]{.01f, .5f, .99f}) {
                            check(wheel.contains(left + (right-left)*fx, top + (bottom-top)*fy),
                                    "actual Lua wheel geometry lies inside the native wheel at " + rootWidth + "x" + rootHeight
                                            + ", letterboxed " + letterboxed);
                        }
                    }
                    // Unit frames, auras and the minimap may sit over the world. Controls stay outside the camera area.
                    boolean control = fields[6].equals("action") || fields[6].equals("pager") || fields[6].equals("class")
                            || fields[6].equals("party");
                    // The lifted chat key can meet the lower camera strip. A short tap still clicks it.
                    if (fields[6].equals("chat-size")) {
                        Sink sink = new Sink();
                        MobileTouchInput input = new MobileTouchInput(sink, 8);
                        float centerX = (left + right) / 2, centerY = (top + bottom) / 2;
                        float guestX = (centerX - viewport.left) / viewport.width() * rootWidth;
                        float guestY = (centerY - viewport.top) / viewport.height() * rootHeight;
                        Zone zone = MobileTouchInput.isCameraArea(guestX, guestY, rootWidth, rootHeight) ? Zone.CAMERA : Zone.UI;
                        input.down(0, zone, centerX, centerY, 0);
                        input.up(0);
                        check(sink.clicks == 1 && !sink.camera, "the chat expand target receives a tap in Play");
                    }
                    if (control) for (float fx : new float[]{.01f, .5f, .99f}) for (float fy : new float[]{.01f, .5f, .99f}) {
                        float sampleX = (left + (right-left)*fx - viewport.left) / viewport.width() * rootWidth;
                        float sampleY = (top + (bottom-top)*fy - viewport.top) / viewport.height() * rootHeight;
                        check(!MobileTouchInput.isCameraArea(sampleX, sampleY, rootWidth, rootHeight),
                                "actual Lua " + fields[6] + " geometry stays outside the camera area");
                    }
                }
            }
        }
    }
}
