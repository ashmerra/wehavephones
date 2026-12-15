package com.parswow.mobile;

import android.content.Context;

import com.parswow.container.Container;
import com.parswow.xenvironment.ImageFs;

public final class ParsWowInitialSetup {
    public static final String PREPARED_PROFILE = "parswowSetupProfile";

    private ParsWowInitialSetup() {}

    public static InitialSetupState load(Context context) {
        return load(context, ParsWowContainers.resolve(context), ParsWowConfig.isInitialSetupComplete(context));
    }

    /** Setup state of one container; completedBefore is false when setting up an extra container. */
    public static InitialSetupState load(Context context, Container container, boolean completedBefore) {
        boolean prepared = container != null && !container.getExtra(PREPARED_PROFILE).isEmpty();
        boolean shortcuts = container != null && ParsWowShortcuts.findWowShortcut(container) != null;
        // Private-server build: the launcher slot of the state is "prepared container with its game
        // shortcut"; there is no Battle.net to install.
        return new InitialSetupState(completedBefore,
                ImageFs.find(context).isValid(), container != null,
                prepared, shortcuts, prepared && shortcuts);
    }

    public static boolean isComplete(Context context) {
        if (ParsWowConfig.isInitialSetupComplete(context)) return true;
        if (!load(context).complete) return false;
        ParsWowConfig.setInitialSetupComplete(context);
        return true;
    }
}
