package app.kiirb.extension.twitter.drive;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Google OAuth with the device flow ("enter this code at google.com/device"),
 * which needs no redirect URI and no Play services.
 */
final class DriveAuth {

    static final String SCOPE = "https://www.googleapis.com/auth/drive.file";
    private static final String DEVICE_CODE_URL = "https://oauth2.googleapis.com/device/code";
    private static final String TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final String REVOKE_URL = "https://oauth2.googleapis.com/revoke";

    /** The user is not signed in, or Google revoked the login. */
    static final class NotSignedInException extends IOException {
        NotSignedInException(String message) {
            super(message);
        }
    }

    static final class DeviceCode {
        final String deviceCode;
        final String userCode;
        final String verificationUrl;
        final long expiresAtMs;
        volatile int intervalSeconds;

        DeviceCode(JSONObject json) {
            deviceCode = json.optString("device_code");
            userCode = json.optString("user_code");
            verificationUrl = json.optString("verification_url", "https://www.google.com/device");
            expiresAtMs = System.currentTimeMillis() + json.optLong("expires_in", 1800) * 1000L;
            intervalSeconds = Math.max(5, json.optInt("interval", 5));
        }
    }

    private static String cachedAccessToken;
    private static long cachedAccessTokenExpiresAtMs;

    private DriveAuth() {
    }

    static boolean hasClientCredentials() {
        String id = DriveConfig.clientId();
        String secret = DriveConfig.clientSecret();
        return id != null && !id.isEmpty() && secret != null && !secret.isEmpty();
    }

    static DeviceCode startDeviceFlow() throws IOException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", DriveConfig.clientId());
        form.put("scope", SCOPE);
        return new DeviceCode(Http.postForm(DEVICE_CODE_URL, form));
    }

    /**
     * Polls once. Returns true once the user approved and the login is stored,
     * false while approval is pending. Throws if denied or expired.
     */
    static boolean pollDeviceFlow(Context context, DeviceCode code) throws IOException {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", DriveConfig.clientId());
        form.put("client_secret", DriveConfig.clientSecret());
        form.put("device_code", code.deviceCode);
        form.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
        try {
            JSONObject token = Http.postForm(TOKEN_URL, form);
            String refresh = token.optString("refresh_token", null);
            if (refresh == null) throw new IOException("Google returned no refresh token");
            DriveConfig.prefs(context).edit().putString(DriveConfig.KEY_REFRESH_TOKEN, refresh).apply();
            cacheAccessToken(token);
            return true;
        } catch (Http.HttpError e) {
            String error = e.oauthError();
            if ("authorization_pending".equals(error)) return false;
            if ("slow_down".equals(error)) {
                code.intervalSeconds += 5;
                return false;
            }
            if ("access_denied".equals(error)) throw new IOException("Sign-in was denied");
            if ("expired_token".equals(error)) throw new IOException("The code expired, try again");
            throw e;
        }
    }

    /** A valid access token, refreshed when needed. */
    static synchronized String accessToken(Context context) throws IOException {
        if (cachedAccessToken != null && System.currentTimeMillis() < cachedAccessTokenExpiresAtMs) {
            return cachedAccessToken;
        }
        String refresh = DriveConfig.refreshToken(context);
        if (refresh == null) throw new NotSignedInException("Not signed in to Google Drive");

        Map<String, String> form = new LinkedHashMap<>();
        form.put("client_id", DriveConfig.clientId());
        form.put("client_secret", DriveConfig.clientSecret());
        form.put("refresh_token", refresh);
        form.put("grant_type", "refresh_token");
        try {
            cacheAccessToken(Http.postForm(TOKEN_URL, form));
            return cachedAccessToken;
        } catch (Http.HttpError e) {
            if ("invalid_grant".equals(e.oauthError())) {
                clearLogin(context);
                throw new NotSignedInException("Google Drive login expired, sign in again");
            }
            throw e;
        }
    }

    static synchronized void invalidateAccessToken() {
        cachedAccessToken = null;
    }

    /** Revokes the login at Google (best effort) and forgets it locally. */
    static void signOut(Context context) {
        String refresh = DriveConfig.refreshToken(context);
        clearLogin(context);
        if (refresh == null) return;
        try {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("token", refresh);
            Http.postForm(REVOKE_URL, form);
        } catch (IOException ignored) {
            // Already forgotten locally.
        }
    }

    private static synchronized void clearLogin(Context context) {
        cachedAccessToken = null;
        DriveConfig.prefs(context).edit().remove(DriveConfig.KEY_REFRESH_TOKEN).apply();
    }

    private static synchronized void cacheAccessToken(JSONObject token) throws IOException {
        String access = token.optString("access_token", null);
        if (access == null) throw new IOException("Google returned no access token");
        cachedAccessToken = access;
        // Refresh a minute early.
        cachedAccessTokenExpiresAtMs = System.currentTimeMillis()
                + Math.max(60, token.optLong("expires_in", 3600) - 60) * 1000L;
    }
}
