package com.wehavephones.mobile;

import java.util.HashMap;
import java.util.Map;

/** Pointer ownership for simultaneous movement, camera and direct UI taps. No Android dependencies. */
public final class MobileTouchInput {
    public enum Key { FORWARD, BACK, LEFT, RIGHT, JUMP, TARGET, INTERACT, BAGS, MAP, ESCAPE, BAR, MORE, CORPSE, PLAY, MENUS, HANDLE, KEYBOARD, INSPECT, AUTORUN, RING_NEXT, RING_PREV }
    public enum Zone { STICK, CAMERA, UI, JUMP, TARGET, INTERACT, BAGS, MAP, ESCAPE, BAR, MORE, PLAY, MENUS, HANDLE, KEYBOARD, INSPECT, WHEEL }
    public interface Sink {
        void key(Key key, boolean down);
        void click(float x, float y);
        void camera(boolean down);
        void moveCamera(float dx, float dy);
        void contextClick(float x, float y);
        void drag(float x, float y, boolean down);
        void hover(float x, float y);
        void scroll(float x, float y, int clicks);
    }

    /** A pending long press, for drawing its progress around the finger or the Target key. */
    public static final class Hold {
        public final Zone zone;
        public final float x, y, progress;
        Hold(Zone zone, float x, float y, float progress) { this.zone = zone; this.x = x; this.y = y; this.progress = progress; }
    }

    private static final class Finger {
        final Zone zone;
        final float startX, startY;
        float x, y;
        boolean dragged;
        boolean consumed;
        /** The wheel angle where the swipe started. */
        float angle;
        boolean swiping, stepped;
        final long downAt;
        Finger(Zone zone, float x, float y, long now) {
            this.zone = zone;
            downAt = now;
            this.x = startX = x;
            this.y = startY = y;
        }
    }
    private final Map<Integer, Finger> fingers = new HashMap<>();
    private final Sink sink;
    private final float slop;
    private int stick = -1, camera = -1;
    private boolean cameraDown;
    private boolean uiMode;
    private boolean inspectMode;
    private int drag = -1, multiA = -1, multiB = -1;
    private float multiDistance, multiY;
    private static final int MULTI_PENDING = 0, MULTI_PINCH = 1, MULTI_SCROLL = 2, MULTI_MIXED = 3;
    private int multiMode;
    private boolean runReach, runArmed, autoRun;
    private float runLockOffset = RUN_LOCK_OFFSET;
    /** The latest time seen, so lifting the stick finger can tell a tap from a hold. */
    private long time;
    public static final long HOLD_MS = 550;
    /**
     * Auto run target above the stick, in stick radii. It comes down to the minimum when a large or
     * high stick leaves less room. Release anywhere around or above it to lock running.
     */
    public static final float RUN_LOCK_OFFSET = 3.6f, RUN_LOCK_MIN_OFFSET = 2.4f, RUN_LOCK_RADIUS = .45f;
    /** The lock starts this far below the target, but never closer to the stick than the floor. */
    private static final float RUN_LOCK_REACH = .9f, RUN_LOCK_FLOOR = 2, RUN_LOCK_SIDE = 1.5f;
    /** Cardinal dead zone half-angle in degrees, keeping straight pushes from misfiring diagonals. */
    public static final int MIN_CARDINAL_TOLERANCE = 0, DEFAULT_CARDINAL_TOLERANCE = 10, MAX_CARDINAL_TOLERANCE = 30;
    private int cardinalTolerance = DEFAULT_CARDINAL_TOLERANCE;
    private float cardinalSlope = slopeForDegrees(DEFAULT_CARDINAL_TOLERANCE);
    /**
     * Degrees of travel around the wheel's hub before a swipe changes ring. Toward the top is the
     * next ring. One swipe changes one ring, however far it goes.
     */
    public static final float RING_STEP = 40;
    private float wheelX, wheelY, wheelMin, wheelAspect = 1;
    private final boolean[] keys = new boolean[Key.values().length];

    public MobileTouchInput(Sink sink, float slop) { this.sink = sink; this.slop = slop; }

    private static float slopeForDegrees(int degrees) {
        return (float) Math.tan(Math.toRadians(degrees));
    }

    /** Half-angle around each cardinal direction kept free of diagonal strafing, in degrees. */
    public void setCardinalTolerance(int degrees) {
        cardinalTolerance = Math.max(MIN_CARDINAL_TOLERANCE, Math.min(MAX_CARDINAL_TOLERANCE, degrees));
        cardinalSlope = slopeForDegrees(cardinalTolerance);
    }

    public int getCardinalTolerance() { return cardinalTolerance; }

    /** The wheel's hub, and the distance from it inside which a swipe has no steady angle. */
    public void setWheel(float x, float y, float minimum, float aspect) {
        wheelX = x;
        wheelY = y;
        wheelMin = minimum;
        wheelAspect = aspect;
    }

    private double wheelDistance(float x, float y) {
        return Math.hypot((x - wheelX) / wheelAspect, y - wheelY);
    }

    /** Counterclockwise degrees around the hub, as drawn on screen. */
    private float wheelAngle(float x, float y) {
        return (float) Math.toDegrees(Math.atan2(wheelY - y, (x - wheelX) / wheelAspect));
    }

    /**
     * Camera swipe rectangles as {left, top, right, bottom} fractions of the guest view.
     * Wide camera swipes with room reserved for the enlarged bars at every UI preset.
     */
    public static float[][] cameraRects(float width, float height) {
        float layoutWidth = Math.min(width * .80f, height * 16 / 9);
        float left = (width - layoutWidth) / 2 / width, scale = layoutWidth / width;
        float[][] rects;
        if (MobileTouchLayout.isCompact(width / height)) {
            // The 4x3 action grid leaves a tall camera strip beside it.
            rects = new float[][]{{.38f, .31f, .90f, width / height < 1.25f ? .45f : .50f}, {.32f, .52f, .54f, .72f}};
        } else rects = new float[][]{{.38f, .31f, .66f, .72f}, {.66f, .31f, .90f, .60f}};
        for (float[] rect : rects) {
            rect[0] = left + rect[0] * scale;
            rect[2] = left + rect[2] * scale;
        }
        return rects;
    }

    public static boolean isCameraArea(float x, float y, float width, float height) {
        float fx = x / width, fy = y / height;
        for (float[] rect : cameraRects(width, height)) {
            if (fx > rect[0] && fx < rect[2] && fy > rect[1] && fy < rect[3]) return true;
        }
        return false;
    }

    public void down(int id, Zone zone, float x, float y, long now) {
        if (fingers.containsKey(id)) return;
        if (uiMode && zone == Zone.CAMERA) zone = Zone.UI;
        // A second thumb in the stick must never click or drag the game underneath it.
        if (zone == Zone.STICK && stick != -1) {
            Finger ignored = new Finger(zone, x, y, now);
            ignored.consumed = true;
            fingers.put(id, ignored);
            return;
        }
        fingers.put(id, new Finger(zone, x, y, now));
        if (zone == Zone.WHEEL) fingers.get(id).angle = wheelAngle(x, y);
        if (inspectMode && (zone == Zone.UI || zone == Zone.CAMERA)) {
            fingers.get(id).consumed = true;
            setCamera(false);
            sink.hover(x, y);
            return;
        }
        if (drag != -1 && (zone == Zone.UI || zone == Zone.CAMERA)) fingers.get(id).consumed = true;
        if (zone == Zone.STICK) stick = id;
        else if (zone == Zone.CAMERA && camera == -1) camera = id;
        if (multiA == -1 && drag == -1 && (zone == Zone.CAMERA || zone == Zone.UI)) {
            for (Map.Entry<Integer, Finger> entry : fingers.entrySet()) {
                Finger other = entry.getValue();
                if (entry.getKey() == id || other.consumed) continue;
                boolean mixed = other.zone != zone;
                // A fresh pinch can span the camera boundary. Keep a tap beside an
                // active camera drag independent so it can still cast a spell.
                if (mixed && (uiMode || other.dragged || (other.zone != Zone.CAMERA && other.zone != Zone.UI))) continue;
                multiA = entry.getKey();
                multiB = id;
                multiDistance = (float)Math.hypot(other.x - x, other.y - y);
                multiY = (other.y + y) / 2;
                multiMode = mixed ? MULTI_MIXED : MULTI_PENDING;
                if (!mixed) {
                    other.consumed = fingers.get(id).consumed = true;
                    setCamera(false);
                }
                break;
            }
        }
        refreshKeys();
    }

    public void advanceTime(long now) {
        time = now;
        if (drag != -1 || multiA != -1) return;
        for (Finger finger : fingers.values()) {
            if (finger.zone == Zone.TARGET && !finger.dragged && !finger.consumed && now - finger.downAt >= HOLD_MS) {
                finger.consumed = true;
                setCamera(false);
                pulse(Key.CORPSE);
            } else if ((finger.zone == Zone.UI || finger.zone == Zone.CAMERA || finger.zone == Zone.WHEEL) && !finger.dragged
                    && !finger.consumed && now - finger.downAt >= HOLD_MS) {
                finger.consumed = true;
                setCamera(false);
                sink.contextClick(finger.x, finger.y);
            }
        }
    }

    /** The long press closest to firing, or null. Taps shorter than {@code delay} show nothing. */
    public Hold pendingHold(long now, long delay) {
        if (drag != -1 || multiA != -1) return null;
        Hold best = null;
        for (Finger finger : fingers.values()) {
            boolean holdable = finger.zone == Zone.TARGET || finger.zone == Zone.UI || finger.zone == Zone.CAMERA
                    || finger.zone == Zone.WHEEL;
            if (!holdable || finger.dragged || finger.consumed || now - finger.downAt < delay) continue;
            float progress = Math.min(1, (now - finger.downAt) / (float) HOLD_MS);
            if (best == null || progress > best.progress) best = new Hold(finger.zone, finger.x, finger.y, progress);
        }
        return best;
    }

    /** Whether a finger is still pressing a native button, for its pressed appearance. */
    public boolean isPressed(Zone zone) {
        for (Finger finger : fingers.values()) if (finger.zone == zone && !finger.consumed && !finger.dragged) return true;
        return false;
    }

    public boolean isUiMode() { return uiMode; }
    public void setUiMode(boolean enabled) { cancel(); uiMode = enabled; inspectMode = false; }
    public boolean isInspectMode() { return inspectMode; }
    public void setInspectMode(boolean enabled) { cancel(); inspectMode = enabled; if (enabled) uiMode = true; }
    /** The stick finger has pushed up far enough to show the auto run target. */
    public boolean isRunLockShown() { return runReach || runArmed; }
    /** Releasing now locks auto run. */
    public boolean isRunLockArmed() { return runArmed; }
    /** Fits the target into {@code room}, the space above the stick's center in stick radii. */
    public void setRunLockRoom(float room) {
        runLockOffset = Math.max(RUN_LOCK_MIN_OFFSET, Math.min(RUN_LOCK_OFFSET, room - RUN_LOCK_RADIUS));
    }
    public float getRunLockOffset() { return runLockOffset; }
    /** Auto run started here and no forward or backward input has cancelled it since. */
    public boolean isAutoRunning() { return autoRun; }
    /** Auto run was toggled from a menu. WoW ends it on forward or backward movement. */
    public void toggleAutoRun() { autoRun = !autoRun; }

    /** Supply both paired positions before interpreting one Android move event. */
    public void updateMultiPosition(int id, float x, float y) {
        if (id != multiA && id != multiB) return;
        Finger finger = fingers.get(id);
        if (finger != null) { finger.x = x; finger.y = y; }
    }

    public void move(int id, float x, float y, float stickX, float stickY, float radius, long now) {
        Finger finger = fingers.get(id);
        if (finger == null) return;
        float dx = x - finger.x, dy = y - finger.y;
        finger.x = x;
        finger.y = y;
        if (Math.hypot(x - finger.startX, y - finger.startY) > slop) finger.dragged = true;
        if (id == multiA || id == multiB) {
            Finger a = fingers.get(multiA), b = fingers.get(multiB);
            if (a == null || b == null) return;
            float distance = (float)Math.hypot(a.x - b.x, a.y - b.y);
            float centerY = (a.y + b.y) / 2;
            if (multiMode == MULTI_MIXED) {
                if (Math.abs(distance - multiDistance) >= slop * 4 && movesInOppositeDirections(a, b)) {
                    multiMode = MULTI_PINCH;
                    a.consumed = b.consumed = true;
                    setCamera(false);
                } else {
                    double travelA = Math.hypot(a.x - a.startX, a.y - a.startY);
                    double travelB = Math.hypot(b.x - b.startX, b.y - b.startY);
                    if (Math.max(travelA, travelB) >= slop * 4) {
                        // The pair resolved to a drag. Apply the camera finger's buffered
                        // movement and keep a stationary second finger available for a tap.
                        Finger turn = fingers.get(camera);
                        a.dragged |= travelA > slop;
                        b.dragged |= travelB > slop;
                        multiA = multiB = -1;
                        if (turn != null && turn.dragged) {
                            setCamera(true);
                            sink.moveCamera(turn.x - turn.startX, turn.y - turn.startY);
                        }
                    }
                    return;
                }
            } else if (multiMode == MULTI_PENDING) {
                // Over the UI, a staggered scroll can also change the distance between
                // fingers. In Play, require them to move in opposite directions to pinch there.
                boolean cameraPair = a.zone == Zone.CAMERA;
                if (!uiMode && Math.abs(distance - multiDistance) > slop * 3
                        && (cameraPair || movesInOppositeDirections(a, b))) multiMode = MULTI_PINCH;
                else if (Math.abs(centerY - multiY) > slop * (cameraPair ? 3 : 1)) multiMode = MULTI_SCROLL;
            }
            float delta = multiMode == MULTI_PINCH ? distance - multiDistance : centerY - multiY;
            int clicks = multiMode == MULTI_PENDING ? 0 : (int)(delta / (slop * 4));
            if (clicks != 0) {
                sink.scroll((a.x + b.x) / 2, centerY, Math.max(-4, Math.min(4, clicks)));
                if (multiMode == MULTI_PINCH) multiDistance = distance;
                else multiY = centerY;
            }
            return;
        }
        if (id == stick) {
            time = now;
            float dxStick = x - stickX, dyStick = y - stickY, dead = radius * .24f;
            float xThreshold = Math.max(dead, Math.abs(dyStick) * cardinalSlope);
            float yThreshold = Math.max(dead, Math.abs(dxStick) * cardinalSlope);
            setKey(Key.LEFT, dxStick < -xThreshold);
            setKey(Key.RIGHT, dxStick > xThreshold);
            setKey(Key.FORWARD, dyStick < -yThreshold);
            setKey(Key.BACK, dyStick > yThreshold);
            float up = (stickY - y) / radius;
            boolean above = Math.abs(x - stickX) <= radius * RUN_LOCK_SIDE;
            runReach = above && up > .9f;
            runArmed = above && up >= Math.max(RUN_LOCK_FLOOR, runLockOffset - RUN_LOCK_REACH);
        } else if (finger.zone == Zone.WHEEL) {
            // A swipe around the hub changes ring. It never clicks, drags or turns the camera.
            // A finger whose hold already fired stays on its slot.
            if (!finger.dragged || finger.stepped || (finger.consumed && !finger.swiping)) return;
            if (wheelDistance(x, y) < wheelMin) return;
            float angle = wheelAngle(x, y);
            if (!finger.swiping) {
                finger.swiping = finger.consumed = true;
                // A swipe that starts on the hub counts from where it leaves the hub.
                if (wheelDistance(finger.startX, finger.startY) < wheelMin) finger.angle = angle;
            }
            float delta = finger.angle - angle;
            if (delta > 180) delta -= 360;
            if (delta < -180) delta += 360;
            if (Math.abs(delta) >= RING_STEP) {
                finger.stepped = true;
                pulse(delta > 0 ? Key.RING_NEXT : Key.RING_PREV);
            }
        } else if (inspectMode && finger.zone == Zone.UI) sink.hover(x, y);
        else if (finger.consumed) return;
        else if (id == camera && finger.dragged && (dx != 0 || dy != 0)) {
            setCamera(true);
            sink.moveCamera(dx, dy);
        } else if (!uiMode && finger.zone == Zone.UI && finger.dragged) {
            // Play has no UI drags. A left drag over the world turns only the camera, and
            // WoW then swings it back behind the character on the next step. Every Play drag
            // turns the camera and the character together, as the camera area does.
            if (camera == -1) camera = id;
            if (camera == id && (dx != 0 || dy != 0)) {
                setCamera(true);
                sink.moveCamera(dx, dy);
            }
        } else if (finger.zone == Zone.UI && finger.dragged) {
            if (drag == -1) {
                drag = id;
                setCamera(false);
                sink.drag(finger.startX, finger.startY, true);
            }
            if (drag == id) sink.hover(x, y);
        }
    }

    private boolean movesInOppositeDirections(Finger a, Finger b) {
        float axisX = b.startX - a.startX, axisY = b.startY - a.startY;
        float minimum = slop * multiDistance;
        float alongA = (a.x - a.startX) * axisX + (a.y - a.startY) * axisY;
        float alongB = (b.x - b.startX) * axisX + (b.y - b.startY) * axisY;
        return (alongA > minimum && alongB < -minimum) || (alongA < -minimum && alongB > minimum);
    }

    public void up(int id) {
        Finger finger = fingers.remove(id);
        if (finger == null) return;
        if (id == multiA || id == multiB) {
            multiA = multiB = -1;
        }
        if (id == drag) {
            sink.drag(finger.x, finger.y, false);
            drag = -1;
        }
        if (id == stick) {
            stick = -1;
            setKey(Key.FORWARD, false);
            setKey(Key.BACK, false);
            setKey(Key.LEFT, false);
            setKey(Key.RIGHT, false);
            // Like a sprint lock: release at the runner above the stick to keep running. Tap the stick to stop.
            boolean tapped = !finger.dragged && time - finger.downAt < HOLD_MS;
            if (runArmed) {
                pulse(Key.AUTORUN);
                autoRun = true;
            } else if (autoRun && tapped) {
                pulse(Key.AUTORUN);
                autoRun = false;
            }
            runReach = runArmed = false;
        } else if (id == camera) {
            camera = -1;
            setCamera(false);
        }
        if ((finger.zone == Zone.UI || finger.zone == Zone.CAMERA || finger.zone == Zone.WHEEL) && !finger.dragged && !finger.consumed) {
            // WoW captures the mouse during right-drag. Drop the grab before an absolute UI tap.
            setCamera(false);
            sink.click(finger.x, finger.y);
            // A held camera finger re-arms only on its next movement.
        }
        if (!finger.consumed && !finger.dragged) {
            if (finger.zone == Zone.TARGET) pulse(Key.TARGET);
            if (finger.zone == Zone.MORE) pulse(Key.MORE);
            if (finger.zone == Zone.PLAY) pulse(Key.PLAY);
            if (finger.zone == Zone.MENUS) pulse(Key.MENUS);
            if (finger.zone == Zone.KEYBOARD) pulse(Key.KEYBOARD);
            if (finger.zone == Zone.INSPECT) pulse(Key.INSPECT);
            // The handle can be dragged aside. Only a still press expands it.
            if (finger.zone == Zone.HANDLE) pulse(Key.HANDLE);
        }
        refreshKeys();
    }

    private void refreshKeys() {
        for (int i = Key.JUMP.ordinal(); i < Key.values().length; i++) {
            Key key = Key.values()[i];
            // Target is a tap or hold action. Never cycle a living enemy before a corpse hold.
            if (key == Key.TARGET || key == Key.CORPSE || key == Key.MORE || key == Key.PLAY || key == Key.MENUS
                    || key == Key.HANDLE || key == Key.KEYBOARD || key == Key.INSPECT || key == Key.AUTORUN
                    || key == Key.RING_NEXT || key == Key.RING_PREV) continue;
            boolean held = false;
            for (Finger finger : fingers.values()) if (finger.zone.name().equals(key.name())) held = true;
            setKey(key, held);
        }
    }

    private void pulse(Key key) {
        sink.key(key, true);
        sink.key(key, false);
    }

    private void setKey(Key key, boolean down) {
        if (keys[key.ordinal()] == down) return;
        keys[key.ordinal()] = down;
        // WoW stops auto run on forward or backward movement, never on strafing.
        if (down && (key == Key.FORWARD || key == Key.BACK)) autoRun = false;
        sink.key(key, down);
    }

    private void setCamera(boolean down) {
        if (cameraDown == down) return;
        cameraDown = down;
        sink.camera(down);
    }

    public void cancel() {
        if (drag != -1) {
            Finger finger = fingers.get(drag);
            if (finger != null) sink.drag(finger.x, finger.y, false);
        }
        fingers.clear();
        stick = camera = drag = multiA = multiB = -1;
        runReach = runArmed = false;
        setCamera(false);
        for (Key key : Key.values()) setKey(key, false);
    }
}
