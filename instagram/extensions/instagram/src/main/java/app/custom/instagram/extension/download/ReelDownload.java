package app.custom.instagram.extension.download;

import android.app.Activity;
import android.content.Context;

import java.util.List;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Runtime hooks for Download Reels (controlled by Customization > Download > Download Reels).
 */
@SuppressWarnings("unused")
public final class ReelDownload {
    private static final String KEY_DOWNLOAD_REELS = "download_reels";

    private ReelDownload() {
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_DOWNLOAD_REELS, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean isEnabled() {
        return enabled();
    }

    public static boolean offer(int allowed) {
        return enabled() || allowed != 0;
    }

    public static boolean withhold(int held) {
        return !enabled() && held != 0;
    }

    public static boolean offerRow(int allowed, Object media) {
        return offer(allowed);
    }

    public static boolean withholdRow(int held) {
        return withhold(held);
    }

    @SuppressWarnings("unchecked")
    public static void addTo(List<?> list, Object downloadOption) {
        if (!enabled() || list == null || downloadOption == null) return;
        if (!list.contains(downloadOption)) {
            ((List<Object>) list).add(downloadOption);
        }
    }

    public static boolean saveFromShare(Object media) {
        return save(null, media, null);
    }

    public static boolean save(Object option, Object media, Activity activity) {
        if (!enabled() || media == null) return false;
        Context ctx = activity != null ? activity : ExtensionContext.getContext();
        if (ctx == null) return false;
        String videoUrl = InstagramMedia.bestVideoUrl(media);
        String username = InstagramMedia.ownerUsername(media);
        if (videoUrl != null) {
            MediaDownloader.download(ctx, videoUrl, username, true, "mp4");
            return true;
        }
        String imageUrl = InstagramMedia.bestImageUrl(media);
        if (imageUrl != null) {
            MediaDownloader.download(ctx, imageUrl, username, false, "jpg");
            return true;
        }
        return false;
    }
}
