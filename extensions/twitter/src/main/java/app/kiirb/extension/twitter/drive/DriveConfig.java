package app.kiirb.extension.twitter.drive;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Settings and OAuth client credentials for Save to Drive.
 */
@SuppressWarnings("unused")
public final class DriveConfig {

    static final String PREFS = "kirb_drive";
    static final String KEY_REFRESH_TOKEN = "refresh_token";
    static final String KEY_FOLDER_ID = "folder_id";
    static final String KEY_FOLDER_NAME = "folder_name";

    static final String DEFAULT_FOLDER_NAME = "X saves";

    private DriveConfig() {
    }

    /**
     * Replaced by SaveToDrivePatch with the OAuth client ID baked in at build time.
     */
    public static String clientId() {
        return null;
    }

    /**
     * Replaced by SaveToDrivePatch with the OAuth client secret baked in at build time.
     */
    public static String clientSecret() {
        return null;
    }

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String refreshToken(Context context) {
        return prefs(context).getString(KEY_REFRESH_TOKEN, null);
    }

    static String folderId(Context context) {
        return prefs(context).getString(KEY_FOLDER_ID, null);
    }

    static String folderName(Context context) {
        return prefs(context).getString(KEY_FOLDER_NAME, DEFAULT_FOLDER_NAME);
    }

    static boolean isSignedIn(Context context) {
        return refreshToken(context) != null;
    }

    /** Signed in and a target folder exists. */
    static boolean isReady(Context context) {
        return isSignedIn(context) && folderId(context) != null;
    }

    static void setFolder(Context context, String id, String name) {
        prefs(context).edit().putString(KEY_FOLDER_ID, id).putString(KEY_FOLDER_NAME, name).apply();
    }

    static void clearFolder(Context context) {
        prefs(context).edit().remove(KEY_FOLDER_ID).remove(KEY_FOLDER_NAME).apply();
    }
}
