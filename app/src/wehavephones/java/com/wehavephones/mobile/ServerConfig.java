package com.wehavephones.mobile;

import android.content.Context;

import com.wehavephones.core.FileUtils;

import org.json.JSONObject;

import java.io.File;

/**
 * Pars-WoW, and only Pars-WoW. The server identity (API, realmlist, client folder) is compiled
 * into the app on purpose: no file, no server answer and no setting can point this app at another
 * server. Only two harmless tuning values can be changed without a rebuild, through
 * {@code files/wehavephones/server-config.json} (keys {@code gxApi}, {@code autoLoginDelaySeconds}).
 */
public final class ServerConfig {
    public static final String OVERRIDE_FILE_NAME = "server-config.json";

    public static final String SERVER_NAME = "Pars-WoW";
    /** The same API the website (pars-wow.ir) and the WPF launcher use. */
    public static final String API_BASE = "https://api.pars-wow.ir";
    public static final String REALMLIST = "81.12.50.225";
    /** Folder name used in Download/ (import source) and as C:\ParsWoW inside the container. */
    public static final String CLIENT_FOLDER = "ParsWoW";
    /**
     * A file (relative to the client folder, for example "Data/patch-P.MPQ") that only the Pars-WoW
     * client has. Empty = any Cataclysm 4.3.4 client with Data and Wow.exe is accepted.
     */
    public static final String REQUIRED_CLIENT_FILE = "";
    public static final int BUILD = 15595;

    public final String serverName = SERVER_NAME;
    public final String siteUrl = API_BASE;
    public final String realmlist = REALMLIST;
    public final String clientFolder = CLIENT_FOLDER;
    public final int expectedBuild = BUILD;
    public final String gxApi;
    public final boolean autoLoginGame = true;
    public final int autoLoginDelaySeconds;

    private static volatile ServerConfig cached;

    private ServerConfig(String gxApi, int delaySeconds) {
        this.gxApi = gxApi;
        this.autoLoginDelaySeconds = delaySeconds;
    }

    public static ServerConfig get(Context context) {
        ServerConfig config = cached;
        if (config != null) return config;
        synchronized (ServerConfig.class) {
            if (cached == null) cached = load(context.getApplicationContext());
            return cached;
        }
    }

    public static void reload() {
        cached = null;
    }

    public String url(String path) {
        return API_BASE + path;
    }

    private static ServerConfig load(Context context) {
        String api = "d3d9";
        int delay = 25;
        File override = new File(WeHavePhonesPaths.wehavephonesDir(context), OVERRIDE_FILE_NAME);
        if (override.isFile()) {
            try {
                String text = FileUtils.readString(override);
                if (text != null) {
                    JSONObject json = new JSONObject(text);
                    String value = json.optString("gxApi", api).trim().toLowerCase(java.util.Locale.ROOT);
                    if (value.equals("d3d9") || value.equals("d3d11") || value.equals("opengl")) api = value;
                    delay = json.optInt("autoLoginDelaySeconds", delay);
                }
            }
            catch (Exception ignored) { /* a broken override file is ignored */ }
        }
        return new ServerConfig(api, Math.max(5, Math.min(120, delay)));
    }
}
