package app.custom.instagram.extension.media;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Window;
import android.view.WindowManager;

import java.lang.ref.WeakReference;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Keeps the screen on (FLAG_KEEP_SCREEN_ON) while videos or reels are playing.
 */
@SuppressWarnings("unused")
public final class ScreenKeepOn {
    private static final String KEY_KEEP_SCREEN_ON = "keep_screen_on";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile WeakReference<Activity> currentActivity = new WeakReference<>(null);
    private static volatile boolean registered;

    private ScreenKeepOn() {
    }

    public static void registerCallbacks(Application app) {
        if (app == null || registered) return;
        registered = true;
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityCreated(Activity activity, Bundle savedInstanceState) {
            }

            @Override
            public void onActivityStarted(Activity activity) {
            }

            @Override
            public void onActivityResumed(Activity activity) {
                currentActivity = new WeakReference<>(activity);
            }

            @Override
            public void onActivityPaused(Activity activity) {
                if (currentActivity.get() == activity) {
                    clearFlag(activity);
                    currentActivity = new WeakReference<>(null);
                }
            }

            @Override
            public void onActivityStopped(Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(Activity activity, Bundle outState) {
            }

            @Override
            public void onActivityDestroyed(Activity activity) {
            }
        });
    }

    public static PowerManager.WakeLock newWakeLock(PowerManager pm, int levelAndFlags, String tag) {
        if (pm == null) return null;
        if (enabled() && tag != null && (tag.contains("VideoPlayer") || tag.contains("GrootPlayer"))) {
            Activity activity = currentActivity.get();
            if (activity != null) {
                MAIN.post(() -> {
                    Window w = activity.getWindow();
                    if (w != null) w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                });
            }
        }
        return pm.newWakeLock(levelAndFlags, tag);
    }

    private static void clearFlag(Activity activity) {
        if (activity == null) return;
        Window w = activity.getWindow();
        if (w != null) w.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_KEEP_SCREEN_ON, true);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
