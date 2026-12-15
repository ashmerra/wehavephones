package com.parswow.mobile.security;

import android.content.Context;

import com.parswow.container.Container;
import com.parswow.mobile.ClientLocator;
import com.parswow.mobile.ParsWowContainers;
import com.parswow.mobile.PrivateClient;
import com.parswow.mobile.ServerConfig;
import com.parswow.mobile.license.LicenseManager;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides whether the game may be played: the app is genuine and activated, the client is the Pars-WoW
 * client, and every realmlist points at the Pars-WoW server. Does file IO: never call it on the main thread.
 */
public final class IntegrityGuard {
    public enum Problem { NONE, LICENSE, ENVIRONMENT, CLIENT_MISSING, CLIENT_FILES, REALMLIST }

    public static final class Result {
        public final Problem problem;
        public final String detail;

        Result(Problem problem, String detail) {
            this.problem = problem;
            this.detail = detail;
        }

        public boolean ok() { return problem == Problem.NONE; }
        /** Client files were checked and are fine (the realmlist is not necessarily). */
        public boolean clientOk() { return problem == Problem.NONE || problem == Problem.REALMLIST; }
    }

    private static final Pattern CONFIG_REALM = Pattern.compile("(?im)^[ \\t]*SET[ \\t]+realmlist[ \\t]+\"?([^\"\\r\\n]*)\"?[ \\t]*$");
    private static String hashedKey, hashedValue;

    private IntegrityGuard() {}

    public static Result check(Context context) {
        Context app = context.getApplicationContext();
        if (!LicenseManager.isActivated(app)) return new Result(Problem.LICENSE, "not activated");
        String env = AppIntegrity.problem(app);
        if (env != null) return new Result(Problem.ENVIRONMENT, env);

        File root = clientRoot(app);
        if (root == null || !PrivateClient.isInstalled(root)) return new Result(Problem.CLIENT_MISSING, "no client");
        String files = clientFilesProblem(root);
        if (files != null) return new Result(Problem.CLIENT_FILES, files);
        String realm = realmlistProblem(root);
        if (realm != null) return new Result(Problem.REALMLIST, realm);
        return new Result(Problem.NONE, "");
    }

    /** Rewrites every realmlist to the Pars-WoW server, then checks everything again. */
    public static Result repair(Context context) {
        Context app = context.getApplicationContext();
        File root = clientRoot(app);
        if (root != null && PrivateClient.isInstalled(root)) {
            try {
                ServerConfig config = ServerConfig.get(app);
                PrivateClient.prepare(root, PrivateClient.detectLocale(root), ServerConfig.REALMLIST, null, config.gxApi, null);
            }
            catch (IOException ignored) { /* the check below reports what is still wrong */ }
        }
        return check(app);
    }

    private static File clientRoot(Context context) {
        ClientLocator.restore(context);
        Container container = ParsWowContainers.resolve(context);
        if (container == null) return null;
        return PrivateClient.hostRoot(container, ServerConfig.get(context));
    }

    // ---- client ------------------------------------------------------------------------------

    private static String clientFilesProblem(File root) {
        String required = ServerConfig.REQUIRED_CLIENT_FILE;
        if (required != null && !required.trim().isEmpty()) {
            File file = root;
            for (String part : required.replace('\\', '/').split("/")) {
                if (part.isEmpty()) continue;
                file = PrivateClient.child(file, part);
                if (file == null) return "missing " + required;
            }
        }
        String wanted = ServerConfig.CLIENT_EXE_SHA256.replace(":", "").trim().toLowerCase(Locale.ROOT);
        if (!wanted.isEmpty()) {
            File exe = PrivateClient.child(root, PrivateClient.EXE_PARS);
            if (exe == null || !exe.isFile()) return "no exe";
            if (!exeHashMatches(exe, wanted)) return "exe hash";
        }
        return null;
    }

    private static synchronized boolean exeHashMatches(File exe, String wanted) {
        String key = exe.getAbsolutePath() + "|" + exe.length() + "|" + exe.lastModified() + "|" + wanted;
        if (key.equals(hashedKey)) return "ok".equals(hashedValue);
        boolean match = false;
        try (FileInputStream in = new FileInputStream(exe)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[1 << 16];
            int read;
            while ((read = in.read(buffer)) > 0) digest.update(buffer, 0, read);
            StringBuilder hex = new StringBuilder();
            for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
            match = hex.toString().equals(wanted);
        }
        catch (Exception ignored) { /* unreadable counts as a mismatch */ }
        hashedKey = key;
        hashedValue = match ? "ok" : "bad";
        return match;
    }

    // ---- realmlist ---------------------------------------------------------------------------

    private static String realmlistProblem(File root) {
        File data = PrivateClient.child(root, "Data");
        String locale = PrivateClient.detectLocale(root);
        File localeDir = data != null ? PrivateClient.child(data, locale) : null;
        int found = 0;
        for (File dir : new File[] {root, data, localeDir}) {
            if (dir == null || !dir.isDirectory()) continue;
            File file = PrivateClient.child(dir, "realmlist.wtf");
            if (file == null || !file.isFile()) continue;
            found++;
            if (!realmlistFileOk(file)) return "realmlist.wtf differs: " + file.getName();
        }
        if (found == 0) return "no realmlist.wtf";

        File wtf = PrivateClient.child(root, "WTF");
        File config = wtf != null ? PrivateClient.child(wtf, "config.wtf") : null;
        if (config != null && config.isFile()) {
            try {
                String text = new String(Files.readAllBytes(config.toPath()), StandardCharsets.UTF_8);
                Matcher matcher = CONFIG_REALM.matcher(text);
                while (matcher.find()) {
                    if (!matcher.group(1).trim().equalsIgnoreCase(ServerConfig.REALMLIST)) return "Config.wtf realmlist differs";
                }
            }
            catch (IOException e) {
                return "Config.wtf unreadable";
            }
        }
        return null;
    }

    private static boolean realmlistFileOk(File file) {
        try {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Pattern line = Pattern.compile("(?i)set\\s+realmlist\\s+\"?" + Pattern.quote(ServerConfig.REALMLIST) + "\"?");
            int lines = 0;
            for (String raw : text.split("\\r?\\n")) {
                String trimmed = raw.trim();
                if (trimmed.isEmpty()) continue;
                if (!line.matcher(trimmed).matches()) return false;
                lines++;
            }
            return lines > 0;
        }
        catch (IOException e) {
            return false;
        }
    }
}
