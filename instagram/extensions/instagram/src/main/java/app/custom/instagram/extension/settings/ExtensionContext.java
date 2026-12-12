package app.custom.instagram.extension.settings;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import app.custom.instagram.extension.media.ScreenKeepOn;

/**
 * Holds the Instagram application context and local SharedPreferences for Customization toggles.
 */
@SuppressWarnings("unused")
public final class ExtensionContext {
    private static final String PREFS_NAME = "instagram_customization";
    private static volatile Context appContext;

    private ExtensionContext() {
    }

    public static void setContext(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        appContext = app != null ? app : context;
        if (appContext instanceof Application) {
            ScreenKeepOn.registerCallbacks((Application) appContext);
        }
    }

    public static Context getContext() {
        return appContext;
    }

    private static SharedPreferences prefs(Context context) {
        Context target = context != null ? context : appContext;
        if (target == null) return null;
        return target.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static boolean getBoolean(String key, boolean defaultValue) {
        SharedPreferences p = prefs(appContext);
        return p != null ? p.getBoolean(key, defaultValue) : defaultValue;
    }

    public static void setBoolean(Context context, String key, boolean value) {
        SharedPreferences p = prefs(context);
        if (p != null) {
            p.edit().putBoolean(key, value).apply();
        }
    }
}
