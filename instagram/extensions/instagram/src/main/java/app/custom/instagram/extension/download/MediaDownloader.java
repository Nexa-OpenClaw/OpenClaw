package app.custom.instagram.extension.download;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Media downloader using Android/Instagram-style system download notifications
 * (progress bar while downloading, tap-to-open completion notification, no cancel button).
 */
public final class MediaDownloader {
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final String CHANNEL_ID = "instagram_downloads";
    private static final AtomicInteger NEXT_NOTIF_ID = new AtomicInteger(42000);

    private MediaDownloader() {
    }

    public static void download(Context context, String url, String username, boolean isVideo, String ext) {
        if (context == null || url == null || url.isEmpty()) return;
        final Context app = context.getApplicationContext();
        final String cleanUser = sanitizeUsername(username);
        final int notifId = NEXT_NOTIF_ID.getAndIncrement();
        final String title = cleanUser != null ? "Downloading @" + cleanUser : "Downloading";

        showToast(app, title + "...", Toast.LENGTH_SHORT);
        notifyProgress(app, notifId, title, "Preparing...", 0, true);

        EXECUTOR.execute(() -> {
            try {
                SavedMedia saved = saveToGallery(app, notifId, title, url, cleanUser, isVideo, ext);
                notifyComplete(app, notifId,
                        cleanUser != null ? "Downloaded @" + cleanUser : "Download complete",
                        "Saved to " + saved.displayLocation,
                        saved.uri,
                        saved.mimeType);
            } catch (Throwable t) {
                notifyFailed(app, notifId, "Download failed");
                showToast(app, "Download failed", Toast.LENGTH_SHORT);
            }
        });
    }

    public static void downloadAudio(Context context, String url, String username) {
        if (context == null || url == null || url.isEmpty()) return;
        final Context app = context.getApplicationContext();
        final String cleanUser = sanitizeUsername(username);
        final int notifId = NEXT_NOTIF_ID.getAndIncrement();
        final String title = cleanUser != null ? "Downloading @" + cleanUser : "Downloading voice message";

        showToast(app, title + "...", Toast.LENGTH_SHORT);
        notifyProgress(app, notifId, title, "Preparing...", 0, true);

        EXECUTOR.execute(() -> {
            try {
                SavedMedia saved = saveAudioToMusic(app, notifId, title, url, cleanUser);
                notifyComplete(app, notifId,
                        "Download complete",
                        "Saved to " + saved.displayLocation,
                        saved.uri,
                        saved.mimeType);
            } catch (Throwable t) {
                notifyFailed(app, notifId, "Download failed");
                showToast(app, "Download failed", Toast.LENGTH_SHORT);
            }
        });
    }

    private static final class SavedMedia {
        final Uri uri;
        final String mimeType;
        final String displayLocation;

        SavedMedia(Uri uri, String mimeType, String displayLocation) {
            this.uri = uri;
            this.mimeType = mimeType;
            this.displayLocation = displayLocation;
        }
    }

    private static SavedMedia saveAudioToMusic(
            Context context, int notifId, String title, String urlString, String username
    ) throws Exception {
        String prefix = username != null ? username + "_" : "ig_voice_";
        String fileName = prefix + System.currentTimeMillis() + ".m4a";
        String folderName = Environment.DIRECTORY_MUSIC + "/Instagram";
        String mimeType = "audio/mp4";

        HttpURLConnection conn = openConnection(urlString);
        long total = conn.getContentLengthLong();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, folderName);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);

            Uri itemUri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values);
            if (itemUri == null) throw new IllegalStateException("MediaStore insert failed");

            try (InputStream in = conn.getInputStream();
                 OutputStream out = resolver.openOutputStream(itemUri)) {
                if (out == null) throw new IllegalStateException("MediaStore stream null");
                copyWithProgress(context, notifId, title, in, out, total);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(itemUri, values, null, null);
            return new SavedMedia(itemUri, mimeType, folderName);
        } else {
            File baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
            File dir = new File(baseDir, "Instagram");
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, fileName);
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(dest)) {
                copyWithProgress(context, notifId, title, in, out, total);
            }
            MediaScannerConnection.scanFile(context, new String[]{dest.getAbsolutePath()}, new String[]{mimeType}, null);
            return new SavedMedia(Uri.fromFile(dest), mimeType, folderName);
        }
    }

    private static SavedMedia saveToGallery(
            Context context, int notifId, String title, String urlString, String username, boolean isVideo, String ext
    ) throws Exception {
        String safeExt = (ext != null && !ext.isEmpty()) ? ext : (isVideo ? "mp4" : "jpg");
        String prefix = username != null ? username + "_" : "ig_";
        String fileName = prefix + System.currentTimeMillis() + "." + safeExt;
        String folderName = (isVideo ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/Instagram";
        String mimeType = mimeFor(safeExt, isVideo);

        HttpURLConnection conn = openConnection(urlString);
        long total = conn.getContentLengthLong();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentResolver resolver = context.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, mimeType);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, folderName);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);

            Uri collection = isVideo
                    ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                    : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
            Uri itemUri = resolver.insert(collection, values);
            if (itemUri == null) throw new IllegalStateException("MediaStore insert failed");

            try (InputStream in = conn.getInputStream();
                 OutputStream out = resolver.openOutputStream(itemUri)) {
                if (out == null) throw new IllegalStateException("MediaStore stream null");
                copyWithProgress(context, notifId, title, in, out, total);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(itemUri, values, null, null);
            return new SavedMedia(itemUri, mimeType, folderName);
        } else {
            File baseDir = Environment.getExternalStoragePublicDirectory(
                    isVideo ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES);
            File dir = new File(baseDir, "Instagram");
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, fileName);
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(dest)) {
                copyWithProgress(context, notifId, title, in, out, total);
            }
            MediaScannerConnection.scanFile(context, new String[]{dest.getAbsolutePath()}, new String[]{mimeType}, null);
            return new SavedMedia(Uri.fromFile(dest), mimeType, folderName);
        }
    }

    private static HttpURLConnection openConnection(String urlString) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(30_000);
        conn.setInstanceFollowRedirects(true);
        conn.connect();
        if (conn.getResponseCode() >= 400) {
            throw new IllegalStateException("HTTP " + conn.getResponseCode());
        }
        return conn;
    }

    private static void copyWithProgress(
            Context context, int notifId, String title, InputStream in, OutputStream out, long total
    ) throws Exception {
        byte[] buf = new byte[16 * 1024];
        long copied = 0;
        long lastNotify = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
            copied += n;
            long now = System.currentTimeMillis();
            if (now - lastNotify >= 250) {
                lastNotify = now;
                if (total > 0) {
                    int pct = (int) Math.min(100L, (copied * 100L) / total);
                    notifyProgress(context, notifId, title, pct + "%", pct, false);
                } else {
                    notifyProgress(context, notifId, title, "Downloading...", 0, true);
                }
            }
        }
        out.flush();
    }

    private static NotificationManager ensureChannel(Context context) {
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                NotificationChannel ch = new NotificationChannel(
                        CHANNEL_ID, "Downloads", NotificationManager.IMPORTANCE_LOW);
                ch.setSound(null, null);
                ch.enableVibration(false);
                nm.createNotificationChannel(ch);
            }
        }
        return nm;
    }

    @SuppressWarnings("deprecation")
    private static Notification.Builder newBuilder(Context context) {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(context, CHANNEL_ID)
                : new Notification.Builder(context);
    }

    private static void notifyProgress(Context context, int id, String title, String text, int pct, boolean indet) {
        try {
            NotificationManager nm = ensureChannel(context);
            if (nm == null) return;
            Notification.Builder b = newBuilder(context)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setProgress(100, pct, indet);
            nm.notify(id, b.build());
        } catch (Throwable ignored) {
        }
    }

    private static void notifyComplete(Context context, int id, String title, String text, Uri uri, String mimeType) {
        try {
            NotificationManager nm = ensureChannel(context);
            if (nm == null) return;
            Notification.Builder b = newBuilder(context)
                    .setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle(title)
                    .setContentText(text)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setProgress(0, 0, false);
            if (uri != null) {
                Intent view = new Intent(Intent.ACTION_VIEW);
                view.setDataAndType(uri, mimeType);
                view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        : PendingIntent.FLAG_UPDATE_CURRENT;
                b.setContentIntent(PendingIntent.getActivity(context, id, view, flags));
            }
            nm.notify(id, b.build());
        } catch (Throwable ignored) {
        }
    }

    private static void notifyFailed(Context context, int id, String title) {
        try {
            NotificationManager nm = ensureChannel(context);
            if (nm == null) return;
            Notification.Builder b = newBuilder(context)
                    .setSmallIcon(android.R.drawable.stat_notify_error)
                    .setContentTitle(title)
                    .setOngoing(false)
                    .setAutoCancel(true)
                    .setProgress(0, 0, false);
            nm.notify(id, b.build());
        } catch (Throwable ignored) {
        }
    }

    private static String sanitizeUsername(String username) {
        if (username == null) return null;
        String trimmed = username.trim();
        if (trimmed.startsWith("@")) trimmed = trimmed.substring(1);
        return trimmed.isEmpty() ? null : trimmed.replaceAll("[^A-Za-z0-9._]", "_");
    }

    private static String mimeFor(String ext, boolean isVideo) {
        String lower = ext.toLowerCase();
        if ("gif".equals(lower)) return "image/gif";
        if ("webp".equals(lower)) return "image/webp";
        if ("png".equals(lower)) return "image/png";
        return isVideo ? "video/mp4" : "image/jpeg";
    }

    private static void showToast(Context context, String text, int duration) {
        MAIN.post(() -> Toast.makeText(context, text, duration).show());
    }
}
