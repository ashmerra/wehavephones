package com.parswow.mobile.license;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Locale;
import java.util.UUID;

/**
 * One activation per device, no expiry. The device ID is derived from the Android ID, so it stays the
 * same after a reinstall. The admin signs "PREFIX|DEVICE-ID" and gives the player the resulting code; the
 * app verifies it against the built-in public key every time it starts.
 */
public final class LicenseManager {
    private static final String PREFS = "pars_license";
    private static final String KEY_CODE = "activation_code";
    private static final String KEY_FALLBACK = "fallback_id";
    /** Base32 without 0/1/I/O so codes survive being read aloud or retyped. */
    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private static volatile Boolean activatedCache;
    private static volatile String deviceIdCache;

    private LicenseManager() {}

    /** True when this device holds a code the admin signed for exactly this device ID. */
    public static boolean isActivated(Context context) {
        Boolean cached = activatedCache;
        if (cached != null && cached) return true;
        Context app = context.getApplicationContext();
        String code = prefs(app).getString(KEY_CODE, "");
        boolean valid = code != null && !code.isEmpty() && verify(deviceId(app), code);
        activatedCache = valid;
        return valid;
    }

    /** Checks the code and keeps it when valid. */
    public static boolean activate(Context context, String code) {
        Context app = context.getApplicationContext();
        String normalized = normalizeCode(code);
        if (!verify(deviceId(app), normalized)) return false;
        prefs(app).edit().putString(KEY_CODE, normalized).apply();
        activatedCache = true;
        return true;
    }

    /** False while {@link LicenseConfig#PUBLIC_KEY_B64} is empty: nothing can be activated then. */
    public static boolean isConfigured() {
        return !LicenseConfig.PUBLIC_KEY_B64.trim().isEmpty();
    }

    /** The ID the player sends to the admin, for example {@code PW-K7QM-2XD9-HT4R-8WBN}. */
    public static String deviceId(Context context) {
        String cached = deviceIdCache;
        if (cached != null) return cached;
        Context app = context.getApplicationContext();
        String seed = null;
        try {
            seed = Settings.Secure.getString(app.getContentResolver(), Settings.Secure.ANDROID_ID);
        }
        catch (Exception ignored) { /* falls back below */ }
        if (seed == null || seed.isEmpty() || seed.equals("9774d56d682e549c")) {
            SharedPreferences preferences = prefs(app);
            seed = preferences.getString(KEY_FALLBACK, null);
            if (seed == null) {
                seed = UUID.randomUUID().toString();
                preferences.edit().putString(KEY_FALLBACK, seed).apply();
            }
        }
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(("PARSWOW-DEVICE-V1|" + seed).getBytes(StandardCharsets.UTF_8));
            String body = base32(hash, 10); // 80 bits -> 16 characters
            StringBuilder id = new StringBuilder(LicenseConfig.DEVICE_ID_PREFIX);
            for (int i = 0; i < body.length(); i += 4) id.append('-').append(body, i, i + 4);
            deviceIdCache = id.toString();
        }
        catch (Exception e) {
            throw new IllegalStateException(e);
        }
        return deviceIdCache;
    }

    // ---- verification ----------------------------------------------------------------------

    private static boolean verify(String deviceId, String code) {
        if (!isConfigured()) return false;
        try {
            byte[] raw = base32Decode(code);
            if (raw == null || raw.length != 64) return false;
            PublicKey key = KeyFactory.getInstance("EC").generatePublic(
                    new X509EncodedKeySpec(android.util.Base64.decode(LicenseConfig.PUBLIC_KEY_B64.trim(), android.util.Base64.DEFAULT)));
            Signature signature = Signature.getInstance("SHA256withECDSA");
            signature.initVerify(key);
            signature.update((LicenseConfig.MESSAGE_PREFIX + deviceId).getBytes(StandardCharsets.UTF_8));
            return signature.verify(rawToDer(raw));
        }
        catch (Exception e) {
            return false;
        }
    }

    /** The admin tool signs in the raw r||s form (64 bytes); Java wants DER. */
    private static byte[] rawToDer(byte[] raw) {
        byte[] r = new BigInteger(1, java.util.Arrays.copyOfRange(raw, 0, 32)).toByteArray();
        byte[] s = new BigInteger(1, java.util.Arrays.copyOfRange(raw, 32, 64)).toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x30);
        out.write(2 + r.length + 2 + s.length);
        out.write(0x02);
        out.write(r.length);
        out.write(r, 0, r.length);
        out.write(0x02);
        out.write(s.length);
        out.write(s, 0, s.length);
        return out.toByteArray();
    }

    /** Removes spaces, line breaks and dashes the player's chat app may have added. */
    public static String normalizeCode(String code) {
        if (code == null) return "";
        return code.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
    }

    private static String base32(byte[] data, int length) {
        StringBuilder out = new StringBuilder();
        int buffer = 0, bits = 0;
        for (int i = 0; i < length; i++) {
            buffer = (buffer << 8) | (data[i] & 0xFF);
            bits += 8;
            while (bits >= 5) {
                out.append(ALPHABET.charAt((buffer >> (bits - 5)) & 31));
                bits -= 5;
            }
        }
        if (bits > 0) out.append(ALPHABET.charAt((buffer << (5 - bits)) & 31));
        return out.toString();
    }

    private static byte[] base32Decode(String text) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buffer = 0, bits = 0;
        for (int i = 0; i < text.length(); i++) {
            int value = ALPHABET.indexOf(text.charAt(i));
            if (value < 0) return null;
            buffer = (buffer << 5) | value;
            bits += 5;
            if (bits >= 8) {
                out.write((buffer >> (bits - 8)) & 0xFF);
                bits -= 8;
            }
        }
        return out.toByteArray();
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
