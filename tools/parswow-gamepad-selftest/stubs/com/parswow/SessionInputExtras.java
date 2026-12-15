package com.parswow;
import com.parswow.inputcontrols.GamepadState;
public class SessionInputExtras {
    public static short bridgeButtons;
    public static boolean holds;
    public static boolean holdsGamepad(XServerDisplayActivity activity) {
        return holds;
    }
    public static void onControllerInput(XServerDisplayActivity activity) {
        GamepadState state = activity.getWinHandler().getGamepadState();
        if (state != null) bridgeButtons = state.buttons;
    }
}
