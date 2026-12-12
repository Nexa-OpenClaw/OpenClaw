package app.custom.instagram.extension.download;

import android.content.Context;
import android.view.View;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.List;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Runtime hooks for Save Profile Picture (controlled by Customization > Download > Save Profile Picture).
 */
@SuppressWarnings("unused")
public final class ProfilePicture {
    private static final String KEY_DOWNLOAD_PROFILE_PIC = "download_profile_pic";
    private static final String LABEL = "Save profile picture";

    private ProfilePicture() {
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_DOWNLOAD_PROFILE_PIC, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void offer(Object sheet, Object user, Context context) {
        if (!enabled() || sheet == null || user == null || context == null) return;
        String url = InstagramMedia.bestProfilePictureUrl(user);
        if (url == null) return;
        String username = InstagramMedia.username(user);
        addRow(sheet, context, v -> MediaDownloader.download(context, url, username, false, "jpg"), LABEL);
    }

    @SuppressWarnings("unchecked")
    public static void offerPopup(List<?> items, Object user, Context context) {
        if (!enabled() || items == null || items.isEmpty() || user == null || context == null) return;
        String url = InstagramMedia.bestProfilePictureUrl(user);
        if (url == null) return;
        String username = InstagramMedia.username(user);
        try {
            String layout = popupItemFields();
            if (layout == null || !layout.contains("|")) return;
            String[] parts = layout.split("\\|", 2);
            String className = parts[0];
            String[] fieldNames = parts[1].split(",");
            Class<?> itemClass = Class.forName(className, false, items.get(0).getClass().getClassLoader());
            Object template = null;
            for (Object item : items) {
                if (itemClass.isInstance(item)) {
                    template = item;
                    break;
                }
            }
            if (template == null) return;
            Constructor<?>[] ctors = itemClass.getDeclaredConstructors();
            if (ctors.length != 1) return;
            Constructor<?> ctor = ctors[0];
            ctor.setAccessible(true);
            Class<?>[] paramTypes = ctor.getParameterTypes();
            Object[] args = new Object[paramTypes.length];
            for (int i = 0; i < fieldNames.length && i < args.length; i++) {
                Field f = itemClass.getDeclaredField(fieldNames[i]);
                f.setAccessible(true);
                args[i] = f.get(template);
            }
            args[0] = LABEL;
            Class<?> callbackType = paramTypes[4];
            if (callbackType.isInterface()) {
                args[4] = Proxy.newProxyInstance(
                        callbackType.getClassLoader(),
                        new Class<?>[]{callbackType},
                        (proxy, method, methodArgs) -> {
                            MediaDownloader.download(context, url, username, false, "jpg");
                            return null;
                        }
                );
            }
            Object row = ctor.newInstance(args);
            ((List<Object>) items).add(row);
        } catch (Throwable ignored) {
        }
    }

    public static boolean addRow(Object sheet, Context context, View.OnClickListener listener, String label) {
        return false;
    }

    public static String popupItemFields() {
        return null;
    }
}
