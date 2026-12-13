package com.wehavephones.mobile;

import android.content.Context;

import com.wehavephones.core.FileUtils;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Everything that belongs to the private server, in one place: website, login
 * API, realmlist and where the 4.3.4 client lives inside the container.
 *
 * <p>Edit {@code assets/wehavephones/server-config.json} before building. For
 * testing without a rebuild, put a file of the same name in
 * {@code files/wehavephones/server-config.json}; keys in it replace the bundled ones.
 */
public final class ServerConfig {
    public static final String ASSET_PATH = "wehavephones/server-config.json";
    public static final String OVERRIDE_FILE_NAME = "server-config.json";

    public final String serverName;
    public final String siteUrl;
    public final String loginEndpoint;
    public final String registerUrl;
    public final String forgotPasswordUrl;
    public final String realmlist;
    /** Folder name used both in Download/ (import source) and as C:\<folder> inside the container. */
    public final String clientFolder;
    public final int expectedBuild;
    /** Graphics API written to Config.wtf: d3d9 (default, runs on DXVK), d3d11 or opengl. */
    public final String gxApi;
    public final boolean autoLoginGame;
    public final int autoLoginDelaySeconds;

    private static volatile ServerConfig cached;

    private ServerConfig(JSONObject json) {
        serverName = json.optString("serverName", "WoW Server").trim();
        siteUrl = stripTrailingSlash(json.optString("siteUrl", "").trim());
        loginEndpoint = normalizePath(json.optString("loginEndpoint", "/api/app/login").trim());
        registerUrl = json.optString("registerUrl", "").trim();
        forgotPasswordUrl = json.optString("forgotPasswordUrl", "").trim();
        realmlist = json.optString("realmlist", "").trim();
        String folder = json.optString("clientFolder", "WoW434").trim();
        clientFolder = folder.matches("[A-Za-z0-9._-]+") ? folder : "WoW434";
        expectedBuild = json.optInt("expectedBuild", 15595);
        String api = json.optString("gxApi", "d3d9").trim().toLowerCase(java.util.Locale.ROOT);
        gxApi = api.equals("d3d11") || api.equals("opengl") ? api : "d3d9";
        autoLoginGame = json.optBoolean("autoLoginGame", true);
        autoLoginDelaySeconds = Math.max(5, Math.min(120, json.optInt("autoLoginDelaySeconds", 25)));
    }

    public static ServerConfig get(Context context) {
        ServerConfig config = cached;
        if (config != null) return config;
        synchronized (ServerConfig.class) {
            if (cached == null) cached = load(context.getApplicationContext());
            return cached;
        }
    }

    /** Re-reads the files (after the override file changed). */
    public static void reload() {
        cached = null;
    }

    public String loginUrl() {
        return siteUrl + loginEndpoint;
    }

    /** True once siteUrl and realmlist were changed from the template's placeholders. */
    public boolean isConfigured() {
        return !siteUrl.isEmpty() && !siteUrl.contains("example.com")
                && !realmlist.isEmpty() && !realmlist.contains("example.com");
    }

    private static ServerConfig load(Context context) {
        JSONObject merged = new JSONObject();
        try (InputStream input = context.getAssets().open(ASSET_PATH)) {
            merged = new JSONObject(new String(readAll(input), StandardCharsets.UTF_8));
        }
        catch (Exception ignored) { /* falls back to the defaults above */ }
        File override = new File(WeHavePhonesPaths.wehavephonesDir(context), OVERRIDE_FILE_NAME);
        if (override.isFile()) {
            try {
                String text = FileUtils.readString(override);
                if (text != null) {
                    JSONObject extra = new JSONObject(text);
                    java.util.Iterator<String> keys = extra.keys();
                    while (keys.hasNext()) {
                        String key = keys.next();
                        merged.put(key, extra.get(key));
                    }
                }
            }
            catch (Exception ignored) { /* a broken override file is ignored */ }
        }
        return new ServerConfig(merged);
    }

    private static byte[] readAll(InputStream input) throws java.io.IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int count;
        while ((count = input.read(buffer)) > 0) output.write(buffer, 0, count);
        return output.toByteArray();
    }

    private static String stripTrailingSlash(String value) {
        while (value.endsWith("/")) value = value.substring(0, value.length() - 1);
        return value;
    }

    private static String normalizePath(String path) {
        if (path.isEmpty()) return "/api/app/login";
        return path.startsWith("/") ? path : "/" + path;
    }
}
