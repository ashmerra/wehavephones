package com.wehavephones.core;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Wine re-execs its loader by name. Keep those names pointing at the code installed by Android. */
public final class PackagedWine {
    private static final String VERSION = "proton-10.0-34-arm64ec";

    private PackagedWine() {}

    public static boolean applies(Context context, File root) {
        return context.getApplicationInfo().targetSdkVersion >= 29 && VERSION.equals(root.getName());
    }

    public static synchronized void prepare(Context context, File root) throws IOException {
        File apkLibs = new File(context.getApplicationInfo().nativeLibraryDir);
        File bin = new File(root, "bin");
        for (String program : new String[]{"wine", "wine-preloader", "wineserver"}) {
            File installed = new File(apkLibs, "libwhp_" + program + ".so");
            if (!installed.isFile() || !installed.canExecute()) {
                throw new IOException("Missing installed Wine executable: " + program);
            }
            Path link = new File(bin, program).toPath();
            if (Files.isSymbolicLink(link) && installed.toPath().equals(Files.readSymbolicLink(link))) continue;
            Path tmp = new File(bin, program + ".apk-link").toPath();
            Files.deleteIfExists(tmp);
            Files.createSymbolicLink(tmp, installed.toPath());
            // Keep the container's original executable available during the target-SDK migration.
            Path original = new File(bin, program + ".pre-apk").toPath();
            if (!Files.isSymbolicLink(link) && Files.isRegularFile(link) && !Files.exists(original)) {
                Files.move(link, original, StandardCopyOption.ATOMIC_MOVE);
            }
            Files.move(tmp, link, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
