package app.custom.instagram.extension.download;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Runtime hooks for Save Chat Photos & Videos (controlled by Customization > Download > Save Chat Photos & Videos).
 */
@SuppressWarnings("unused")
public final class DmMediaSave {
    private static final String KEY_DOWNLOAD_CHAT_MEDIA = "download_chat_media";

    private DmMediaSave() {
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_DOWNLOAD_CHAT_MEDIA, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean offer(int allowed, Object message) {
        if (allowed != 0) return true;
        if (message == null || !enabled()) return false;
        try {
            if (!hasPlainMedia(message)) return false;
            return visualMedia(message) == null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean hasPlainMedia(Object message) {
        return false;
    }

    public static Object visualMedia(Object message) {
        return null;
    }
}
