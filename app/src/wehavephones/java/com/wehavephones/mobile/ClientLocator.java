package com.wehavephones.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import com.wehavephones.container.Container;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Finds the Pars-WoW client on its own: it scans every drive of the Windows
 * environment (D:, E:, ... and finally C:) for a folder that holds
 * {@code Pars-WoW.exe} next to a {@code Data} folder, remembers where it is and
 * gives PrivateClient the host path (for editing files) and the guest path
 * (for starting the game inside Wine).
 */
public final class ClientLocator {
    public static final String EXE = "Pars-WoW.exe";

    private static final String PREFS = "wehavephones_client_location";
    private static final int MAX_DEPTH = 6;
    private static final int MAX_ENTRIES_PER_DRIVE = 200_000;
    private static final long MAX_MS_PER_DRIVE = 25_000L;

    public static final class Found {
        public final File hostDir;
        public final String guestDir;

        Found(File hostDir, String guestDir) {
            this.hostDir = hostDir;
            this.guestDir = guestDir;
        }
    }

    private static volatile Found current;

    private ClientLocator() {}

    /** The client folder on the phone, or null while none is known (or it was deleted). */
    public static File currentHost() {
        Found found = current;
        return found != null && found.hostDir.isDirectory() ? found.hostDir : null;
    }

    /** The same folder as Windows sees it, e.g. D:\ParsWoW, or null. */
    public static String currentGuest() {
        Found found = current;
        return found != null && found.hostDir.isDirectory() ? found.guestDir : null;
    }

    /** Loads the folder found by an earlier search, when it is still there. */
    public static void restore(Context context) {
        if (currentHost() != null) return;
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String host = prefs.getString("host", null);
        String guest = prefs.getString("guest", null);
        current = null;
        if (host == null || guest == null) return;
        File dir = new File(host);
        if (dir.isDirectory() && PrivateClient.isInstalled(dir)) current = new Found(dir, guest);
    }

    public static void forget(Context context) {
        current = null;
        context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
    }

    /**
     * Scans the drives (slow: call it from a background thread). Returns the client
     * folder, or null when no drive has one.
     */
    public static Found search(Context context, Container container) {
        Found found = null;
        for (Map.Entry<Character, File> drive : drives(container).entrySet()) {
            found = searchDrive(drive.getKey(), drive.getValue());
            if (found != null) break;
        }
        current = found;
        SharedPreferences.Editor editor = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit();
        if (found != null) editor.putString("host", found.hostDir.getAbsolutePath()).putString("guest", found.guestDir);
        else editor.clear();
        editor.apply();
        return found;
    }

    /** Drive letter to the folder on the phone it points at. C: comes last, Z: is skipped. */
    private static Map<Character, File> drives(Container container) {
        LinkedHashMap<Character, File> drives = new LinkedHashMap<>();
        File driveC = WeHavePhonesPaths.driveC(container);
        File wine = driveC != null ? driveC.getParentFile() : null;
        String[] names = wine != null ? new File(wine, "dosdevices").list() : null;
        if (names != null) {
            Arrays.sort(names);
            for (String name : names) {
                if (name.length() != 2 || name.charAt(1) != ':' || !Character.isLetter(name.charAt(0))) continue;
                char letter = Character.toUpperCase(name.charAt(0));
                if (letter == 'C' || letter == 'Z') continue;
                try {
                    File target = new File(wine, "dosdevices/" + name).getCanonicalFile();
                    if (target.isDirectory() && !"/".equals(target.getPath())) drives.put(letter, target);
                }
                catch (IOException ignored) { /* drive not reachable */ }
            }
        }
        if (driveC != null) drives.put('C', driveC);
        return drives;
    }

    private static Found searchDrive(char letter, File root) {
        final String rootPath = root.getAbsolutePath();
        final long deadline = System.currentTimeMillis() + MAX_MS_PER_DRIVE;
        int seen = 0;
        ArrayDeque<File> queue = new ArrayDeque<>();
        ArrayDeque<Integer> depths = new ArrayDeque<>();
        queue.add(root);
        depths.add(0);
        while (!queue.isEmpty()) {
            File dir = queue.poll();
            int depth = depths.poll();
            String[] names = dir.list();
            if (names == null) continue;
            seen += names.length;
            if (seen > MAX_ENTRIES_PER_DRIVE || System.currentTimeMillis() > deadline) return null;
            boolean hasExe = false, hasData = false;
            for (String name : names) {
                if (name.equalsIgnoreCase(EXE) && new File(dir, name).isFile()) hasExe = true;
                else if (name.equalsIgnoreCase("Data") && new File(dir, name).isDirectory()) hasData = true;
            }
            if (hasExe && hasData) return new Found(dir, guestPath(letter, rootPath, dir.getAbsolutePath()));
            if (depth >= MAX_DEPTH) continue;
            for (String name : names) {
                if (skip(name)) continue;
                File child = new File(dir, name);
                if (!child.isDirectory() || Files.isSymbolicLink(child.toPath())) continue;
                queue.add(child);
                depths.add(depth + 1);
            }
        }
        return null;
    }

    private static boolean skip(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.startsWith(".") || lower.equals("android") || lower.equals("windows")
                || lower.equals("$recycle.bin") || lower.equals("lost+found") || lower.equals("proc")
                || lower.equals("sys") || lower.equals("dev");
    }

    private static String guestPath(char letter, String rootPath, String dirPath) {
        String relative = dirPath.length() > rootPath.length() ? dirPath.substring(rootPath.length()) : "";
        relative = relative.replace('/', '\\');
        if (relative.startsWith("\\")) relative = relative.substring(1);
        return letter + ":\\" + relative;
    }
}
