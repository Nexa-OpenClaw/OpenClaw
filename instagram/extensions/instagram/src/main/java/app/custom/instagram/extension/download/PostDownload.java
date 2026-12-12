package app.custom.instagram.extension.download;

import android.app.Activity;

import java.util.ArrayList;
import java.util.List;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Runtime hooks for Download Posts (controlled by Customization > Download > Download Posts).
 * Supports single photos, videos, and carousel pages.
 */
@SuppressWarnings("unused")
public final class PostDownload {
    private static final String KEY_DOWNLOAD_POSTS = "download_posts";

    private PostDownload() {
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_DOWNLOAD_POSTS, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object activePage(Object media, Object feedState) {
        if (media == null) return null;
        List<?> pages = InstagramMedia.carouselMedia(media);
        if (pages == null || pages.isEmpty()) return media;
        int index = feedState != null ? InstagramMedia.carouselIndex(feedState) : 0;
        if (index < 0 || index >= pages.size()) index = 0;
        Object page = pages.get(index);
        return page != null ? page : media;
    }

    private static boolean hasDownloadableMedia(Object menu) {
        if (menu == null) return false;
        Object media = InstagramMedia.feedMenuMedia(menu);
        if (media == null) return false;
        Object state = InstagramMedia.feedMenuItemState(menu);
        Object target = activePage(media, state);
        return InstagramMedia.bestVideoUrl(target) != null
                || InstagramMedia.bestImageUrl(target) != null;
    }

    public static void offer(Object menu, ArrayList<?> rows) {
        if (!enabled() || menu == null || rows == null) return;
        if (hasDownloadableMedia(menu)) {
            InstagramMedia.addDownloadRow(menu, rows);
        }
    }

    @SuppressWarnings("unchecked")
    public static List<?> allow(List<?> kept, Object downloadOption) {
        if (!enabled() || kept == null || downloadOption == null) return kept;
        if (kept.contains(downloadOption)) return kept;
        List<Object> out = new ArrayList<>(kept.size() + 1);
        out.add(downloadOption);
        out.addAll(kept);
        return out;
    }

    public static int ownPost(int allowed, Object menu) {
        if (enabled() && hasDownloadableMedia(menu)) return 1;
        return allowed;
    }

    public static int ownPostRow(int shareSheetFlag, Object menu) {
        if (enabled() && hasDownloadableMedia(menu)) return 0;
        return shareSheetFlag;
    }

    public static boolean save(Object media, Object feedState, Activity activity) {
        if (!enabled() || media == null || activity == null) return false;
        Object target = activePage(media, feedState);
        String username = InstagramMedia.ownerUsername(target);
        if (username == null) username = InstagramMedia.ownerUsername(media);

        String videoUrl = InstagramMedia.bestVideoUrl(target);
        if (videoUrl != null) {
            MediaDownloader.download(activity, videoUrl, username, true, "mp4");
            return true;
        }
        String imageUrl = InstagramMedia.bestImageUrl(target);
        if (imageUrl != null) {
            MediaDownloader.download(activity, imageUrl, username, false, "jpg");
            return true;
        }
        return false;
    }
}
