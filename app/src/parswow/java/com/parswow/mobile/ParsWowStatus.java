package com.parswow.mobile;

import android.content.Context;

import com.parswow.container.Container;
import com.parswow.core.FileUtils;
import com.parswow.xenvironment.ImageFs;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public final class ParsWowStatus {
    public final boolean imageFsValid;
    public final int imageFsVersion;
    public final Container container;
    public final boolean containerReady;
    public final boolean bnetInstalled;
    public final String wineVersion;
    public final ArrayList<WowProduct> products;
    /** Installed games plus games Battle.net knows about but has not installed. */
    public final List<BattleNetGames.Game> games;
    public final ParsWowRuntimeProfiles profiles;
    public final ParsWowRuntimeProfiles.Profile profile;
    public final boolean profileApplied;

    private ParsWowStatus(boolean imageFsValid, int imageFsVersion, Container container,
            boolean bnetInstalled, List<BattleNetGames.Game> games,
            ParsWowRuntimeProfiles profiles, ParsWowRuntimeProfiles.Profile profile,
            boolean profileApplied) {
        this.imageFsValid = imageFsValid;
        this.imageFsVersion = imageFsVersion;
        this.container = container;
        this.containerReady = container != null;
        this.bnetInstalled = bnetInstalled;
        this.wineVersion = container != null ? container.getWineVersion() : "";
        this.games = games;
        this.products = new ArrayList<>();
        for (BattleNetGames.Game game : games) {
            if (game.product != null) products.add(game.product);
        }
        this.profiles = profiles;
        this.profile = profile;
        this.profileApplied = profileApplied;
    }

    public static ParsWowStatus load(Context context) {
        ImageFs imageFs = ImageFs.find(context);
        boolean imageFsValid = imageFs.isValid();
        int imageFsVersion = 0;
        if (imageFsValid) {
            try {
                imageFsVersion = imageFs.getVersion();
            }
            catch (Exception e) {
                imageFsValid = false;
            }
        }

        Container container = ParsWowContainers.resolve(context);
        boolean bnetInstalled = container != null && ParsWowPaths.isBnetInstalled(container);
        List<BattleNetGames.Game> games = container != null
                ? WowInstallationScanner.battleNetGames(container) : new ArrayList<BattleNetGames.Game>();

        ParsWowRuntimeProfiles profiles = ParsWowRuntimeProfiles.loadOrNull(context);
        ParsWowRuntimeProfiles.Profile profile = profiles != null ? profiles.getSelectedProfile(context) : null;
        boolean applied = container != null && profile != null && matches(container, profile);

        return new ParsWowStatus(imageFsValid, imageFsVersion, container, bnetInstalled, games, profiles, profile, applied);
    }

    public static boolean matches(Container container, ParsWowRuntimeProfiles.Profile profile) {
        if (container == null || profile == null) return false;
        if (!profile.wineVersion.isEmpty() && !profile.wineVersion.equals(container.getWineVersion())) return false;
        String envVars = container.getEnvVars();
        for (java.util.Map.Entry<String, String> entry : profile.env.entrySet()) {
            if (!envVars.contains(entry.getKey() + "=" + entry.getValue())) return false;
        }
        if (!profile.dxwrapper.isEmpty() && !profile.dxwrapper.equals(container.getDXWrapper())) return false;
        return true;
    }

    public static boolean bnetBatMatches(Context context, Container container, ParsWowRuntimeProfiles profiles, ParsWowRuntimeProfiles.Profile profile) {
        if (container == null || profiles == null || profile == null) return false;
        File file = ParsWowPaths.bnetBat(container);
        if (!file.isFile()) return false;
        String expected = profiles.buildBnetBat(profile);
        String actual = FileUtils.readString(file);
        return actual != null && actual.equals(expected);
    }
}
