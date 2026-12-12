package app.custom.instagram.extension.download;

import java.util.ArrayList;
import java.util.List;

/**
 * Media model bridges populated at patch time by DownloadReelsPatch.
 */
@SuppressWarnings("unused")
public final class InstagramMedia {
    private InstagramMedia() {
    }

    public static List<?> videoVersions(Object media) { return null; }
    public static String versionUrl(Object version) { return null; }
    public static Integer versionWidth(Object version) { return null; }
    public static Integer versionHeight(Object version) { return null; }

    public static Object imageVersions(Object media) { return null; }
    public static List<?> imageCandidates(Object info) { return null; }
    public static String candidateUrl(Object candidate) { return null; }
    public static int candidateWidth(Object candidate) { return 0; }
    public static int candidateHeight(Object candidate) { return 0; }

    public static Object owner(Object media) { return null; }
    public static String username(Object user) { return null; }
    public static List<?> carouselMedia(Object media) { return null; }
    public static Object feedMenuMedia(Object menu) { return null; }
    public static Object feedMenuItemState(Object menu) { return null; }
    public static int carouselIndex(Object state) { return 0; }
    public static void addDownloadRow(Object menu, ArrayList<?> rows) { }

    public static Object storyMedia(Object menu) { return null; }
    public static Object storyItemMedia(Object item) { return null; }

    public static Object profilePicture(Object user) { return null; }
    public static Object fullSizeProfilePicture(Object user) { return null; }
    public static String profilePictureUrl(Object info) { return null; }
    public static int profilePictureWidth(Object info) { return 0; }
    public static int profilePictureHeight(Object info) { return 0; }

    public static String bestVideoUrl(Object media) {
        if (media == null) return null;
        List<?> versions = videoVersions(media);
        if (versions == null || versions.isEmpty()) return null;
        String bestUrl = null;
        long bestArea = -1;
        for (Object v : versions) {
            if (v == null) continue;
            String url = versionUrl(v);
            if (url == null || url.isEmpty()) continue;
            Integer w = versionWidth(v);
            Integer h = versionHeight(v);
            long area = (w != null && h != null) ? (long) w * h : 0L;
            if (bestUrl == null || area > bestArea) {
                bestUrl = url;
                bestArea = area;
            }
        }
        return bestUrl;
    }

    public static String bestImageUrl(Object media) {
        if (media == null) return null;
        Object info = imageVersions(media);
        if (info == null) return null;
        List<?> candidates = imageCandidates(info);
        if (candidates == null || candidates.isEmpty()) return null;
        String bestUrl = null;
        long bestArea = -1;
        for (Object c : candidates) {
            if (c == null) continue;
            String url = candidateUrl(c);
            if (url == null || url.isEmpty()) continue;
            long area = (long) candidateWidth(c) * candidateHeight(c);
            if (bestUrl == null || area > bestArea) {
                bestUrl = url;
                bestArea = area;
            }
        }
        return bestUrl;
    }

    public static String ownerUsername(Object media) {
        if (media == null) return null;
        Object user = owner(media);
        return user != null ? username(user) : null;
    }

    public static String bestProfilePictureUrl(Object user) {
        if (user == null) return null;
        Object full = fullSizeProfilePicture(user);
        String fullUrl = full != null ? profilePictureUrl(full) : null;
        if (fullUrl != null && !fullUrl.isEmpty()) return fullUrl;
        Object shown = profilePicture(user);
        String shownUrl = shown != null ? candidateUrl(shown) : null;
        return (shownUrl != null && !shownUrl.isEmpty()) ? shownUrl : null;
    }
}
