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
 * (realmlist, Config.wtf) and {@code Pars-WoW.exe} runs under the container's FEX/Wine
 * runtime. The client folder can be on any drive: see {@link ClientLocator}.
 */
public final class PrivateClient {
    public static final String EXE_32 = "Wow.exe";
    public static final String EXE_64 = "Wow-64.exe";
    /** The server's own client: the one Play starts. */
    public static final String EXE_PARS = ClientLocator.EXE;
    /** Written into realmlist.wtf and Config.wtf on every launch. */
    public static final String REALMLIST = "81.12.50.225";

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

    /** The folder found by {@link ClientLocator}, else the old default C:\\<clientFolder>. */
    public static File hostRoot(Container container, ServerConfig config) {
        File located = ClientLocator.currentHost();
        if (located != null) return located;
        return new File(WeHavePhonesPaths.driveC(container), config.clientFolder);
    }

    public static String guestRoot(ServerConfig config) {
        String located = ClientLocator.currentGuest();
        if (located != null) return located;
        return "C:\\" + config.clientFolder;
    }

    /** Entry of {@code dir} whose name matches ignoring case (Android file systems are case sensitive). */
    public static File child(File dir, String name) {
        String[] names = dir != null ? dir.list() : null;
        if (names == null) return null;
        for (String entry : names) if (entry.equalsIgnoreCase(name)) return new File(dir, entry);
        return null;
    }

    public static boolean has32(File root) {
        return findExe(root, EXE_32) != null;
    }

    public static boolean has64(File root) {
        return findExe(root, EXE_64) != null;
    }

    public static boolean hasPars(File root) {
        return findExe(root, EXE_PARS) != null;
    }

    /** A usable client is the Pars-WoW one: its Data folder and Pars-WoW.exe. */
    public static boolean isInstalled(File root) {
        if (root == null) return false;
        File data = child(root, "Data");
        return data != null && data.isDirectory() && hasPars(root);
    }

    public static boolean isInstalled(Context context) {
        ClientLocator.restore(context);
        Container container = WeHavePhonesContainers.resolve(context);
        return container != null && isInstalled(hostRoot(container, ServerConfig.get(context)));
    }

    /**
     * The executable name to start (exact file name on disk), or "" when none fits.
     * With X64 chosen but only the 32-bit exe present (or the reverse) the other one
     * is used, so Play never fails only because of the preference.
     */
    public static String pickExecutable(File root, Arch preference) {
        String pars = findExe(root, EXE_PARS);
        if (pars != null) return pars;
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
        File data = child(root, "Data");
        String[] names = data != null ? data.list() : null;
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
     * Points the client at the server. Every existing {@code realmlist.wtf} (client root,
     * Data, Data/<locale>) is set to the realmlist, one is created when none exists, and
     * {@code WTF/Config.wtf} gets the realm, the account name prefilled, the graphics API,
     * the window size and the EULA/TOS prompts already accepted. File names are matched
     * ignoring case (config.wtf, Config.wtf, REALMLIST.WTF ...). Other Config.wtf
     * settings are kept.
     *
     * @param screenSize "1024x576" style size from Settings
     */
    public static void prepare(File root, String locale, String realmlist, String account,
            String gxApi, String screenSize) throws IOException {
        if (!realmlist.matches("[A-Za-z0-9.:_-]{1,253}")) throw new IOException("Invalid realmlist");
        final String realmFile = "set realmlist " + realmlist + "\r\n";
        File data = child(root, "Data");
        File localeDir = data != null ? child(data, locale) : null;
        boolean wrote = false;
        for (File dir : new File[] {root, data, localeDir}) {
            if (dir == null || !dir.isDirectory()) continue;
            File existingRealm = child(dir, "realmlist.wtf");
            if (existingRealm == null || !existingRealm.isFile()) continue;
            String text = new String(Files.readAllBytes(existingRealm.toPath()), StandardCharsets.UTF_8);
            if (!text.equals(realmFile)) writeAtomically(existingRealm, realmFile);
            wrote = true;
        }
        if (!wrote) {
            File dir = localeDir != null && localeDir.isDirectory() ? localeDir : data;
            if (dir != null && dir.isDirectory()) writeAtomically(new File(dir, "realmlist.wtf"), realmFile);
        }

        File wtf = child(root, "WTF");
        if (wtf == null) wtf = new File(root, "WTF");
        File config = child(wtf, "config.wtf");
        if (config == null) config = new File(wtf, "Config.wtf");
        String original = config.isFile() ? new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8) : "";
        // Drop any old realmlist line whatever its letter case, so only one remains.
        String existing = original.replaceAll("(?im)^[ \\t]*SET[ \\t]+realmlist[ \\t]+[^\\r\\n]*(\\r?\\n)?", "");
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
        if (!updated.equals(original)) writeAtomically(config, updated);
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
