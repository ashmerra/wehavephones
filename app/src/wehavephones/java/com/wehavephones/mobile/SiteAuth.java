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
 * Pars-WoW account access through the same API the website and the WPF launcher use
 * ({@link ServerConfig#API_BASE}): login, register and forgot-password. Responses use the
 * API's {@code ApiResponse} envelope; {@code data.account.username} is the game account.
 *
 * <p>The session token and, only when the player ticks "remember", the password are kept
 * encrypted with {@link SecretStore}. Call these from a worker thread.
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

    /** Blocking. Signs in on the Pars-WoW API (POST /api/auth/login) and stores the session. */
    public static Result login(Context context, String username, String password, boolean remember) {
        username = username == null ? "" : username.trim();
        if (username.isEmpty() || password == null || password.isEmpty()) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_fill_fields));
        }
        try {
            JSONObject body = new JSONObject().put("username", username).put("password", password);
            return finishAuth(context, post(context, "/api/auth/login", body), username, password, remember);
        }
        catch (Exception e) {
            return networkFailure(context, e);
        }
    }

    /** Blocking. Creates the account (POST /api/auth/register); the API signs the new account in. */
    public static Result register(Context context, String username, String email, String password,
            String phone, String invitedBy, boolean remember) {
        username = username == null ? "" : username.trim();
        email = email == null ? "" : email.trim();
        phone = phone == null ? "" : phone.trim();
        invitedBy = invitedBy == null ? "" : invitedBy.trim();
        // The same rules as the website's register page.
        if (!username.matches("[A-Za-z0-9]{3,16}")) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_bad_username));
        if (!email.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+")) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_bad_email));
        if (password == null || password.length() < 8 || password.length() > 16 || !password.matches(".*[a-z].*")
                || !password.matches(".*[A-Z].*") || !password.matches(".*[0-9].*") || !password.matches(".*[^A-Za-z0-9].*")) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_bad_password));
        }
        if (!phone.matches("09\\d{9}")) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_bad_phone));
        try {
            JSONObject body = new JSONObject().put("username", username).put("email", email)
                    .put("password", password).put("phone", phone);
            if (!invitedBy.isEmpty()) body.put("invitedBy", invitedBy);
            Response response = post(context, "/api/auth/register", body);
            String code = response.json != null ? response.json.optString("code", "") : "";
            if (!response.ok()) {
                if (code.matches("(?i).*(USERNAME|USER_EXISTS|DUPLICATE).*")) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_username_taken));
                if (code.equals("EMAIL_TAKEN")) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_email_taken));
                if (code.equals("PHONE_TAKEN")) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_phone_taken));
                if (code.equals("REFERRER_NOT_FOUND")) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_reg_referrer));
            }
            return finishAuth(context, response, username, password, remember);
        }
        catch (Exception e) {
            return networkFailure(context, e);
        }
    }

    /** Blocking. Asks the API to send the password reset mail (POST /api/auth/forgot-password). */
    public static Result forgotPassword(Context context, String username, String email) {
        username = username == null ? "" : username.trim();
        email = email == null ? "" : email.trim();
        if (username.isEmpty() || email.isEmpty()) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_fill_fields));
        try {
            Response response = post(context, "/api/auth/forgot-password",
                    new JSONObject().put("username", username).put("email", email));
            if (response.ok()) return new Result(true, username, "", "", message(response.json, context.getString(com.wehavephones.R.string.wehavephones_forgot_sent)));
            return Result.failure(message(response.json, context.getString(com.wehavephones.R.string.wehavephones_site_bad_response, response.status)));
        }
        catch (Exception e) {
            return networkFailure(context, e);
        }
    }

    /** The API's ApiResponse envelope: {success, statusCode, code, message, data, errors}. */
    private static final class Response {
        final int status;
        final JSONObject json;

        Response(int status, JSONObject json) {
            this.status = status;
            this.json = json;
        }

        boolean ok() {
            return status >= 200 && status < 300 && json != null && json.optBoolean("success", false);
        }
    }

    private static Response post(Context context, String path, JSONObject body) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection)new URL(ServerConfig.get(context).url(path)).openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("User-Agent", "ParsWoW-Mobile/" + com.wehavephones.BuildConfig.VERSION_NAME);
            try (OutputStream output = connection.getOutputStream()) {
                output.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int status = connection.getResponseCode();
            String text = readBody(status >= 400 ? connection.getErrorStream() : connection.getInputStream());
            return new Response(status, parse(text));
        }
        finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static Result finishAuth(Context context, Response response, String typedUsername,
            String password, boolean remember) throws Exception {
        if (!response.ok()) {
            if (response.status == 401 || response.status == 403 || response.json != null) {
                String fallback = response.status == 401 || response.status == 403 || response.status == 400
                        ? context.getString(com.wehavephones.R.string.wehavephones_site_bad_credentials)
                        : context.getString(com.wehavephones.R.string.wehavephones_site_bad_response, response.status);
                return Result.failure(message(response.json, fallback));
            }
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_bad_response, response.status));
        }
        JSONObject data = response.json.optJSONObject("data");
        JSONObject account = data != null ? data.optJSONObject("account") : null;
        String name = account != null ? account.optString("username", "").trim() : "";
        if (!name.matches("[A-Za-z0-9]{3,16}")) name = typedUsername;
        String token = data != null ? data.optString("accessToken", "") : "";
        if (token.isEmpty()) {
            return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_bad_response, response.status));
        }
        // The realmlist is never taken from the server: it is fixed in the app (ServerConfig.REALMLIST).
        store(context, typedUsername, name, token, "", remember ? password : null);
        return new Result(true, name, token, "", "");
    }

    private static Result networkFailure(Context context, Exception e) {
        if (e instanceof java.net.UnknownHostException) return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_offline));
        return Result.failure(context.getString(com.wehavephones.R.string.wehavephones_site_network_error, String.valueOf(e.getMessage() != null ? e.getMessage() : e)));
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
