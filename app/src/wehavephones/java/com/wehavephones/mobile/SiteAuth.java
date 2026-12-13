package com.wehavephones.mobile;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Signs the player in on the server's website instead of Battle.net.
 *
 * <p>API contract (see docs/PRIVATE_SERVER.md): {@code POST <siteUrl><loginEndpoint>} with the JSON
 * body {@code {"username": "...", "password": "..."}} answers JSON
 * {@code {"success": true, "account": "GAMEACCOUNT", "token": "...", "realmlist": "optional", "message": "..."}}.
 * {@code account} defaults to the typed username. A failed login answers {@code success:false}
 * (or HTTP 401/403) with a {@code message}.
 *
 * <p>The session token and, only when the player ticks "remember", the password are kept
 * encrypted with {@link SecretStore}. Call {@link #login} from a worker thread.
 */
public final class SiteAuth {
    private static final String PREFERENCES = "wehavephones_site";
    private static final String KEY_USERNAME = "username";
    private static final String KEY_ACCOUNT = "account";
    private static final String KEY_REALMLIST = "realmlist";
    private static final String KEY_REMEMBER = "remember_password";
    private static final String SECRET_TOKEN = "site_token";
    private static final String SECRET_PASSWORD = "site_password";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;

    private SiteAuth() {}

    public static final class Result {
        public final boolean ok;
        public final String account;
        public final String token;
        public final String realmlist;
        public final String message;

        Result(boolean ok, String account, String token, String realmlist, String message) {
            this.ok = ok;
            this.account = account;
            this.token = token;
            this.realmlist = realmlist;
            this.message = message;
        }

        static Result failure(String message) {
            return new Result(false, "", "", "", message);
        }
    }

    /** A saved sign-in. */
    public static final class Session {
        public final String username;
        /** The game account name typed into WoW's login screen. */
        public final String account;
        /** Realmlist the server asked for, or empty to use the configured one. */
        public final String realmlist;

        Session(String username, String account, String realmlist) {
            this.username = username;
            this.account = account;
            this.realmlist = realmlist;
        }
    }

    public static Session saved(Context context) {
        SharedPreferences preferences = preferences(context);
        String username = preferences.getString(KEY_USERNAME, "");
        String account = preferences.getString(KEY_ACCOUNT, "");
        if (username.isEmpty() || account.isEmpty()) return null;
        String token = SecretStore.getSecret(context, SECRET_TOKEN);
        if (token == null) return null;
        return new Session(username, account, preferences.getString(KEY_REALMLIST, ""));
    }

    public static boolean isSignedIn(Context context) {
        return saved(context) != null;
    }

    /** The saved password for the in-game auto-login; null unless the player chose to remember it. */
    public static String savedPassword(Context context) {
        if (!preferences(context).getBoolean(KEY_REMEMBER, false)) return null;
        String password = SecretStore.getSecret(context, SECRET_PASSWORD);
        return password == null || password.isEmpty() ? null : password;
    }

    public static boolean remembersPassword(Context context) {
        return preferences(context).getBoolean(KEY_REMEMBER, false);
    }

    public static String lastUsername(Context context) {
        return preferences(context).getString(KEY_USERNAME, "");
    }

    public static void logout(Context context) {
        preferences(context).edit().remove(KEY_ACCOUNT).remove(KEY_REALMLIST).apply();
        try {
            SecretStore.putSecret(context, SECRET_TOKEN, "");
            SecretStore.putSecret(context, SECRET_PASSWORD, "");
        }
        catch (Exception ignored) { /* nothing sensitive is left readable: the account key is gone */ }
        preferences(context).edit().remove(KEY_REMEMBER).apply();
    }

    /** Blocking. Stores the session when the website accepts the login. */
    public static Result login(Context context, String username, String password, boolean remember) {
        ServerConfig config = ServerConfig.get(context);
        username = username == null ? "" : username.trim();
        if (username.isEmpty() || password == null || password.isEmpty()) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_fill_fields));
        }
        if (config.siteUrl.isEmpty()) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_not_configured));
        }
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection)new URL(config.loginUrl()).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "WeHavePhones/" + com.wehavephones.BuildConfig.VERSION_NAME);
            byte[] body = new JSONObject().put("username", username).put("password", password)
                    .toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body);
            }
            int status = connection.getResponseCode();
            String text = readBody(status >= 400 ? connection.getErrorStream() : connection.getInputStream());
            JSONObject json = parse(text);
            if (status == 401 || status == 403) {
                return Result.failure(message(json, context.getString(com.wehavephones.R.string.wehavephones_site_bad_credentials)));
            }
            if (status < 200 || status >= 300 || json == null) {
                return Result.failure(message(json, context.getString(com.wehavephones.R.string.wehavephones_site_bad_response, status)));
            }
            if (!json.optBoolean("success", false)) {
                return Result.failure(message(json, context.getString(com.wehavephones.R.string.wehavephones_site_bad_credentials)));
            }
            String account = json.optString("account", json.optString("username", username)).trim();
            if (account.isEmpty()) account = username;
            String token = json.optString("token", "ok");
            String realmlist = json.optString("realmlist", "").trim();
            if (!realmlist.matches("[A-Za-z0-9.:_-]{0,253}")) realmlist = "";
            store(context, username, account, token, realmlist, remember ? password : null);
            return new Result(true, account, token, realmlist, message(json, ""));
        }
        catch (java.net.UnknownHostException e) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_offline));
        }
        catch (java.io.IOException e) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_network_error, String.valueOf(e.getMessage())));
        }
        catch (Exception e) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_network_error, String.valueOf(e)));
        }
        finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static void store(Context context, String username, String account, String token,
            String realmlist, String passwordToRemember) throws Exception {
        SecretStore.putSecret(context, SECRET_TOKEN, token.isEmpty() ? "ok" : token);
        SecretStore.putSecret(context, SECRET_PASSWORD, passwordToRemember != null ? passwordToRemember : "");
        preferences(context).edit()
                .putString(KEY_USERNAME, username)
                .putString(KEY_ACCOUNT, account)
                .putString(KEY_REALMLIST, realmlist)
                .putBoolean(KEY_REMEMBER, passwordToRemember != null)
                .apply();
    }

    private static String message(JSONObject json, String fallback) {
        if (json == null) return fallback;
        String message = json.optString("message", "").trim();
        return message.isEmpty() ? fallback : message;
    }

    private static JSONObject parse(String text) {
        try {
            return text == null || text.trim().isEmpty() ? null : new JSONObject(text);
        }
        catch (Exception e) {
            return null;
        }
    }

    private static String readBody(InputStream input) throws java.io.IOException {
        if (input == null) return "";
        try (InputStream stream = input) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int count;
            while ((count = stream.read(buffer)) > 0 && output.size() < MAX_RESPONSE_BYTES) output.write(buffer, 0, count);
            return new String(output.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE);
    }
}
