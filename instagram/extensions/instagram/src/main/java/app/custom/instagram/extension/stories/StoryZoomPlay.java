package app.custom.instagram.extension.stories;

import android.os.SystemClock;
import android.view.ViewConfiguration;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Keeps a story playing while pinching to zoom instead of pausing it.
 */
@SuppressWarnings("unused")
public final class StoryZoomPlay {
    private static final String KEY_ZOOM_PLAY = "keep_story_playing_zoom";
    private static final String HOLD = "long_pressed";
    private static final String TAP = "tapped";

    private static volatile boolean held;
    private static volatile long tappedAt = -1;
    private static volatile boolean pinchResume;
    private static volatile boolean pinched;

    private StoryZoomPlay() {
    }

    public static void paused(String reason) {
        if (HOLD.equals(reason)) {
            held = true;
            tappedAt = -1;
        } else if (TAP.equals(reason)) {
            tappedAt = SystemClock.uptimeMillis();
        }
    }

    public static void resumed() {
        held = false;
        tappedAt = -1;
    }

    public static void pinchResumed() {
        pinchResume = false;
        pinched = true;
    }

    public static int dragging(int isDragging) {
        if (!enabled()) return isDragging;
        if (pinchResume) return 0;
        if (pinched && tappedAt < 0) return 0;
        return isDragging;
    }

    public static boolean keepPlaying() {
        if (!enabled()) return false;
        if (held) return false;
        long tap = tappedAt;
        if (tap > 0 && SystemClock.uptimeMillis() - tap > ViewConfiguration.getLongPressTimeout()) {
            return false;
        }
        pinchResume = true;
        return true;
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_ZOOM_PLAY, true);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
