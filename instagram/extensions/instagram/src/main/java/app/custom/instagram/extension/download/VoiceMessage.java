package app.custom.instagram.extension.download;

import android.content.Context;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Runtime hooks for Download Voice Messages (controlled by Customization > Download > Download Voice Messages).
 */
@SuppressWarnings("unused")
public final class VoiceMessage {
    private static final String KEY_DOWNLOAD_VOICE = "download_voice";
    private static final String PERMANENT = "permanent";

    private VoiceMessage() {
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_DOWNLOAD_VOICE, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean offer(int allowed, Object message) {
        if (allowed != 0) return true;
        if (message == null || !enabled()) return false;
        try {
            String address = audio(message);
            if (address == null || address.isEmpty()) return false;
            String mode = viewMode(message);
            return PERMANENT.equals(mode);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean save(Context context, Object message) {
        if (message == null) return false;
        String address;
        try {
            address = audio(message);
        } catch (Throwable ignored) {
            return false;
        }
        if (address == null || address.isEmpty()) return false;
        if (!enabled()) return true;
        String mode = viewMode(message);
        if (!PERMANENT.equals(mode)) return true;
        Context ctx = context != null ? context : ExtensionContext.getContext();
        if (ctx != null) {
            MediaDownloader.downloadAudio(ctx, address, null);
        }
        return true;
    }

    public static String audio(Object message) {
        return null;
    }

    public static String viewMode(Object message) {
        return null;
    }
}
