package app.custom.instagram.extension.comment;

/**
 * Native bridges for Save Comment Photo, populated by SaveCommentPhotoPatch.
 */
@SuppressWarnings("unused")
public final class CommentPhotoNative {
    private CommentPhotoNative() {
    }

    public static int selected(Object comment) { return 0; }
    public static Object raw(Object selected) { return null; }
    public static Object author(Object raw) { return null; }
    public static Object info(Object raw) { return null; }
    public static Object media(Object info) { return null; }
    public static Object kind(Object media) { return null; }
    public static Object videoVersions(Object media) { return null; }
    public static Object videoDuration(Object media) { return null; }
    public static int photoKind() { return 0; }
    public static Object newRow(Object callback) { return null; }
    public static Object callback(Object row) { return null; }
}
