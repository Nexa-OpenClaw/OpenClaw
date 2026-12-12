package app.custom.instagram.extension.misc;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Suppresses Instagram's "this version of Instagram has expired" lockout screen.
 */
@SuppressWarnings("unused")
public final class BuildExpiry {
    private static final String KEY_REMOVE_EXPIRED = "remove_build_expired";

    private BuildExpiry() {
    }

    public static boolean suppress() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_REMOVE_EXPIRED, true);
        } catch (Throwable ignored) {
            return false;
        }
    }
}
