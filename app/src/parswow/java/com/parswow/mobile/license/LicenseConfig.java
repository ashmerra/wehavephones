package com.parswow.mobile.license;

/**
 * Pars-WoW license settings, compiled into the app.
 *
 * <p>Activation codes are ECDSA P-256 signatures that only the server admin can create (with the
 * private key kept by the admin, see {@code tools/license-admin/license-admin.html}). The app holds only the
 * PUBLIC key, so a code can be checked offline but cannot be forged from the APK.
 *
 * <p>SETUP (once): open {@code tools/license-admin/license-admin.html}, press "Generate key pair", keep the
 * private key file safe, and paste the public key shown there into {@link #PUBLIC_KEY_B64}.
 */
public final class LicenseConfig {
    private LicenseConfig() {}

    /** X.509 / SubjectPublicKeyInfo of the admin's P-256 public key, Base64 (no line breaks). */
    public static final String PUBLIC_KEY_B64 = "";

    /** What the admin signs is this prefix plus the device ID. Must match license-admin.html. */
    public static final String MESSAGE_PREFIX = "PARSWOW-LICENSE-V1|";

    /** Prefix of the device ID shown to the player. */
    public static final String DEVICE_ID_PREFIX = "PW";

    /** Telegram / WhatsApp / site where players reach the admin. Shown on the activation screen. */
    public static final String SUPPORT_CONTACT = "pars-wow.ir";
}
