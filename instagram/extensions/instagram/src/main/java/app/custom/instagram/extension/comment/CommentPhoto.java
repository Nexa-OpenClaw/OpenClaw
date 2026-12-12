package app.custom.instagram.extension.comment;

import android.content.Context;

import java.util.ArrayList;
import java.util.List;

import app.custom.instagram.extension.download.InstagramMedia;
import app.custom.instagram.extension.download.MediaDownloader;
import app.custom.instagram.extension.settings.ExtensionContext;
import kotlin.jvm.functions.Function0;

/**
 * Adds a Save row to the comment menu when a comment has an attached photo.
 * Controlled by Settings > Customization > Comments > Save Comment Photo.
 */
@SuppressWarnings("unused")
public final class CommentPhoto {
    private static final String KEY_SAVE_COMMENT_PHOTO = "download_comments";

    private CommentPhoto() {
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_SAVE_COMMENT_PHOTO, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static List<?> rows(List<?> rows, Object comment, Context context) {
        if (!enabled() || rows == null || comment == null || context == null) return rows;
        try {
            if (CommentPhotoNative.selected(comment) == 0) return rows;
            Object raw = CommentPhotoNative.raw(comment);
            if (raw == null) return rows;
            Object info = CommentPhotoNative.info(raw);
            if (info == null) return rows;
            Object media = CommentPhotoNative.media(info);
            if (media == null) return rows;

            String imageUrl = InstagramMedia.bestImageUrl(media);
            if (imageUrl == null) return rows;

            Object author = CommentPhotoNative.author(raw);
            String username = author != null ? InstagramMedia.username(author) : null;

            List<Object> out = new ArrayList<>(rows.size() + 1);
            boolean added = false;
            for (Object row : rows) {
                if (!added && row != null && CommentPhotoNative.callback(row) != null) {
                    return rows;
                }
                out.add(row);
            }
            Object callback = (Function0<Object>) () -> {
                MediaDownloader.download(context, imageUrl, username, false, "jpg");
                return null;
            };
            Object saveRow = CommentPhotoNative.newRow(callback);
            if (saveRow == null) return rows;
            out.add(saveRow);
            return out;
        } catch (Throwable ignored) {
            return rows;
        }
    }
}
