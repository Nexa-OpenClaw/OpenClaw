package app.custom.instagram.extension.download;

import android.content.Context;
import android.content.DialogInterface;

import java.lang.ref.WeakReference;
import java.util.Arrays;
import java.util.List;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Runtime hooks for Download Stories (controlled by Customization > Download > Download Stories).
 */
@SuppressWarnings("unused")
public final class StoryDownload {
    private static final String KEY_DOWNLOAD_STORIES = "download_stories";
    private static final String DOWNLOAD_LABEL = "Download";

    private static volatile WeakReference<Object> building = new WeakReference<>(null);

    private StoryDownload() {
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_DOWNLOAD_STORIES, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void building(Object menu) {
        building = new WeakReference<>(menu);
    }

    public static CharSequence[] labels(CharSequence[] items) {
        if (!enabled() || items == null) return items;
        for (CharSequence item : items) {
            if (DOWNLOAD_LABEL.contentEquals(item)) return items;
        }
        CharSequence[] out = Arrays.copyOf(items, items.length + 1);
        out[items.length] = DOWNLOAD_LABEL;
        return out;
    }

    @SuppressWarnings("unchecked")
    public static void labelList(List<?> items) {
        if (!enabled() || items == null) return;
        for (Object item : items) {
            if (item instanceof CharSequence && DOWNLOAD_LABEL.contentEquals((CharSequence) item)) {
                return;
            }
        }
        ((List<Object>) items).add(DOWNLOAD_LABEL);
    }

    public static boolean save(CharSequence label, Object menu) {
        if (!enabled() || label == null || !DOWNLOAD_LABEL.contentEquals(label)) return false;
        Object targetMenu = menu != null ? menu : building.get();
        if (targetMenu == null) return false;
        Object media = InstagramMedia.storyMedia(targetMenu);
        if (media == null) return false;
        Context ctx = ExtensionContext.getContext();
        if (ctx == null) return false;

        String username = InstagramMedia.ownerUsername(media);
        String videoUrl = InstagramMedia.bestVideoUrl(media);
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

    public static void menuClosed(Object dismissListener) {
        if (dismissListener instanceof DialogInterface.OnDismissListener) {
            try {
                ((DialogInterface.OnDismissListener) dismissListener).onDismiss(null);
            } catch (Throwable ignored) {
            }
        }
    }
}
