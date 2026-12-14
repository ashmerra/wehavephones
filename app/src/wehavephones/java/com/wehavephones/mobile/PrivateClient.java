package com.wehavephones.mobile;

import android.content.Context;

import com.wehavephones.container.Container;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Locale;

/**
 * The Cataclysm 4.3.4 (build 15595) client of the private server. It lives in
 * {@code C:\<clientFolder>} of the container (default {@code C:\WoW434}) and is
 * started directly: there is no Battle.net, so the game files are prepared here
 * (realmlist, Config.wtf) and {@code Wow.exe} (32-bit) or {@code Wow-64.exe}
 * (64-bit) runs under the container's FEX/Wine runtime.
 */
public final class PrivateClient {
    public static final String EXE_32 = "Wow.exe";
    public static final String EXE_64 = "Wow-64.exe";

    /** Which executable Play starts. AUTO takes the 64-bit one when the client has it. */
    public enum Arch {
        AUTO("auto"), X86("32"), X64("64");

        public final String id;

        Arch(String id) { this.id = id; }

        public static Arch fromId(String id) {
            for (Arch arch : values()) if (arch.id.equals(id)) return arch;
            return AUTO;
        }
    }

    private PrivateClient() {}

    public static File hostRoot(Container container, ServerConfig config) {
        return new File(WeHavePhonesPaths.driveC(container), config.clientFolder);
    }

    public static String guestRoot(ServerConfig config) {
        return "C:\\" + config.clientFolder;
    }

    public static boolean has32(File root) {
        return findExe(root, EXE_32) != null;
    }

    public static boolean has64(File root) {
        return findExe(root, EXE_64) != null;
    }

    /** A usable client has its Data folder and at least one game executable. */
    public static boolean isInstalled(File root) {
        if (root == null || !new File(root, "Data").isDirectory() || !(has32(root) || has64(root))) return false;
        // Only the Pars-WoW client: it must carry the server's own marker file when one is configured.
        return ServerConfig.REQUIRED_CLIENT_FILE.isEmpty() || new File(root, ServerConfig.REQUIRED_CLIENT_FILE).exists();
    }

    public static boolean isInstalled(Context context) {
        Container container = WeHavePhonesContainers.resolve(context);
        return container != null && isInstalled(hostRoot(container, ServerConfig.get(context)));
    }

    /**
     * The executable name to start (exact file name on disk), or "" when none fits.
     * With X64 chosen but only the 32-bit exe present (or the reverse) the other one
     * is used, so Play never fails only because of the preference.
     */
    public static String pickExecutable(File root, Arch preference) {
        String x86 = findExe(root, EXE_32);
        String x64 = findExe(root, EXE_64);
        switch (preference) {
            case X86: return x86 != null ? x86 : x64 != null ? x64 : "";
            case X64: return x64 != null ? x64 : x86 != null ? x86 : "";
            default: return x64 != null ? x64 : x86 != null ? x86 : "";
        }
    }

    private static String findExe(File root, String wanted) {
        String[] names = root != null ? root.list() : null;
        if (names == null) return null;
        for (String name : names) if (name.equalsIgnoreCase(wanted)) return name;
        return null;
    }

    /** The client language: the Data/<locale> folder that holds the locale MPQs (enUS, ruRU, ...). */
    public static String detectLocale(File root) {
        File data = new File(root, "Data");
        String[] names = data.list();
        if (names == null) return "enUS";
        String found = null;
        for (String name : names) {
            if (!name.matches("[a-z]{2}[A-Z]{2}") || !new File(data, name).isDirectory()) continue;
            if (name.equals("enUS")) return name;
            if (found == null) found = name;
        }
        return found != null ? found : "enUS";
    }

    /**
     * Points the client at the server: {@code Data/<locale>/realmlist.wtf} and
     * {@code WTF/Config.wtf} (realm, account name prefilled, graphics API, window size,
     * EULA/TOS prompts already accepted). Other settings in Config.wtf are kept.
     *
     * @param screenSize "1024x576" style size from Settings
     */
    public static void prepare(File root, String locale, String realmlist, String account,
            String gxApi, String screenSize) throws IOException {
        if (!realmlist.matches("[A-Za-z0-9.:_-]{1,253}")) throw new IOException("Invalid realmlist");
        File localeDir = new File(new File(root, "Data"), locale);
        if (localeDir.isDirectory()) {
            writeAtomically(new File(localeDir, "realmlist.wtf"), "set realmlist " + realmlist + "\r\n");
        }
        File config = new File(root, "WTF/Config.wtf");
        String existing = config.isFile() ? new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8) : "";
        LinkedHashMap<String, String> settings = new LinkedHashMap<>();
        settings.put("realmList", realmlist);
        settings.put("locale", locale);
        if (account != null && account.matches("[A-Za-z0-9_.@-]{1,64}")) settings.put("accountName", account);
        settings.put("gxApi", gxApi.toLowerCase(Locale.ROOT));
        settings.put("gxWindow", "1");
        settings.put("gxMaximize", "1");
        if (screenSize != null && screenSize.matches("\\d{3,5}x\\d{3,5}")) {
            settings.put("gxResolution", screenSize);
            settings.put("gxWindowedResolution", screenSize);
        }
        settings.put("readEULA", "1");
        settings.put("readTOS", "1");
        settings.put("readTerminationWithoutNotice", "1");
        settings.put("readScanning", "1");
        String updated = MemoryTransforms.editConfigWtf(existing, settings);
        if (!updated.equals(existing)) writeAtomically(config, updated);
    }

    /** The batch that starts the game and keeps the Wine session alive until it exits. */
    public static String startBat(String guestRoot, String executable) {
        return "@echo off\r\n"
                + "rem WeHavePhones private-server launch (" + executable + ")\r\n"
                + "cd /d \"" + guestRoot + "\"\r\n"
                + "start \"\" /wait \"" + executable + "\"\r\n";
    }

    private static void writeAtomically(File target, String content) throws IOException {
        Files.createDirectories(target.getParentFile().toPath());
        File temporary = new File(target.getParentFile(), target.getName() + ".wehavephones-tmp");
        Files.write(temporary.toPath(), content.getBytes(StandardCharsets.UTF_8));
        try {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        }
        catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
