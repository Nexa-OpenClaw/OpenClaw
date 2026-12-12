package app.custom.instagram.extension.stories;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Story-only Ghost Mode: prevents media/seen/ requests from being sent when watching stories.
 * Does NOT affect Reels, DMs, Live, or anything else.
 */
@SuppressWarnings("unused")
public final class StoryGhost {
    private static final String KEY_GHOST_STORIES = "ghost_mode_stories";

    private StoryGhost() {
    }

    public static boolean hide() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_GHOST_STORIES, false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static Object toSend(Object store, Object batch) {
        return hide() ? null : batch;
    }
}
