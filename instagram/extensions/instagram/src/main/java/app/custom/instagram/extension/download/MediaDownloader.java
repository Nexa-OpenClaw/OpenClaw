package app.custom.instagram.extension.download;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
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

/**
 * Clean media downloader with direct toast feedback:
 *   Start: "Downloading @username..."
 *   Done:  "Downloaded! @<location>"
 */
public final class MediaDownloader {
    private static final ExecutorService EXECUTOR = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private MediaDownloader() {
    }

    public static void download(Context context, String url, String username, boolean isVideo, String ext) {
        if (context == null || url == null || url.isEmpty()) return;
        final Context app = context.getApplicationContext();
        final String cleanUser = sanitizeUsername(username);
        final String startMsg = cleanUser != null
                ? "Downloading @" + cleanUser + "..."
                : "Downloading...";
        showToast(app, startMsg, Toast.LENGTH_SHORT);

        EXECUTOR.execute(() -> {
            try {
                String savedLocation = saveToGallery(app, url, cleanUser, isVideo, ext);
                showToast(app, "Downloaded! @" + savedLocation, Toast.LENGTH_LONG);
            } catch (Throwable t) {
                showToast(app, "Download failed", Toast.LENGTH_SHORT);
            }
        });
    }

    public static void downloadAudio(Context context, String url, String username) {
        if (context == null || url == null || url.isEmpty()) return;
        final Context app = context.getApplicationContext();
        final String cleanUser = sanitizeUsername(username);
        final String startMsg = cleanUser != null
                ? "Downloading @" + cleanUser + "..."
                : "Downloading...";
        showToast(app, startMsg, Toast.LENGTH_SHORT);

        EXECUTOR.execute(() -> {
            try {
                String savedLocation = saveAudioToMusic(app, url, cleanUser);
                showToast(app, "Downloaded! @" + savedLocation, Toast.LENGTH_LONG);
            } catch (Throwable t) {
                showToast(app, "Download failed", Toast.LENGTH_SHORT);
            }
        });
    }

    private static String saveAudioToMusic(Context context, String urlString, String username) throws Exception {
        String prefix = username != null ? username + "_" : "ig_voice_";
        String fileName = prefix + System.currentTimeMillis() + ".m4a";
        String folderName = Environment.DIRECTORY_MUSIC + "/Instagram";
        String mimeType = "audio/mp4";

        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(30_000);
        conn.setInstanceFollowRedirects(true);
        conn.connect();
        if (conn.getResponseCode() >= 400) {
            throw new IllegalStateException("HTTP " + conn.getResponseCode());
        }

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
                copy(in, out);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(itemUri, values, null, null);
            return folderName + "/" + fileName;
        } else {
            File baseDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC);
            File dir = new File(baseDir, "Instagram");
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, fileName);
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(dest)) {
                copy(in, out);
            }
            MediaScannerConnection.scanFile(context, new String[]{dest.getAbsolutePath()}, new String[]{mimeType}, null);
            return dest.getAbsolutePath();
        }
    }

    private static String saveToGallery(Context context, String urlString, String username, boolean isVideo, String ext) throws Exception {
        String safeExt = (ext != null && !ext.isEmpty()) ? ext : (isVideo ? "mp4" : "jpg");
        String prefix = username != null ? username + "_" : "ig_";
        String fileName = prefix + System.currentTimeMillis() + "." + safeExt;
        String folderName = (isVideo ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES) + "/Instagram";
        String mimeType = mimeFor(safeExt, isVideo);

        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(30_000);
        conn.setInstanceFollowRedirects(true);
        conn.connect();
        if (conn.getResponseCode() >= 400) {
            throw new IllegalStateException("HTTP " + conn.getResponseCode());
        }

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
                copy(in, out);
            }
            values.clear();
            values.put(MediaStore.MediaColumns.IS_PENDING, 0);
            resolver.update(itemUri, values, null, null);
            return folderName + "/" + fileName;
        } else {
            File baseDir = Environment.getExternalStoragePublicDirectory(
                    isVideo ? Environment.DIRECTORY_MOVIES : Environment.DIRECTORY_PICTURES);
            File dir = new File(baseDir, "Instagram");
            if (!dir.exists()) dir.mkdirs();
            File dest = new File(dir, fileName);
            try (InputStream in = conn.getInputStream();
                 OutputStream out = new FileOutputStream(dest)) {
                copy(in, out);
            }
            MediaScannerConnection.scanFile(context, new String[]{dest.getAbsolutePath()}, new String[]{mimeType}, null);
            return dest.getAbsolutePath();
        }
    }

    private static void copy(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[16 * 1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        out.flush();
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
