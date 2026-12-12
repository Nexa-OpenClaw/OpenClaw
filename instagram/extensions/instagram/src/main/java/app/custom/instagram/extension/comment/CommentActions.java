package app.custom.instagram.extension.comment;

import android.content.Context;
import java.util.List;

/**
 * Common comment menu dispatcher.
 */
@SuppressWarnings("unused")
public final class CommentActions {
    private CommentActions() {
    }

    public static List<?> rows(List<?> rows, Object comment, Context context) {
        List<?> updated = CommentCopy.rows(rows, comment, context);
        return CommentPhoto.rows(updated, comment, context);
    }
}
