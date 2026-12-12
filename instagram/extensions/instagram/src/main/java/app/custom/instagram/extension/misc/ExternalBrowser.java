package app.custom.instagram.extension.misc;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import java.util.Locale;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Redirects web links tapped in Instagram to the system's external browser.
 */
@SuppressWarnings("unused")
public final class ExternalBrowser {
    private static final String KEY_EXTERNAL_BROWSER = "external_browser";
    private static final String IAB_CONTEXT = "EXTRA_IAB_CONTEXT";
    private static final String ADS_CONTEXT = "com.facebook.browser.iabcontext.IABAdsContext";
    private static final String[] INTERNAL_HOSTS = {
            "instagram.com", "instagr.am", "ig.me",
            "facebook.com", "fb.com", "fb.me", "fb.watch",
            "messenger.com", "meta.com", "threads.net", "threads.com"
    };

    private ExternalBrowser() {
    }

    public static boolean redirect(Activity activity, Intent intent) {
        if (activity == null || intent == null || !enabled()) return false;

        Uri uri = intent.getData();
        if (!isWebLink(uri) || isAd(activity, intent)) return false;

        Uri target = LinkCleaner.unwrapShims(uri);
        if (isOn(target.getHost(), INTERNAL_HOSTS)) return false;

        target = Uri.parse(LinkCleaner.withoutClickId(target.toString()));
        if (!isWebLink(target)) return false;

        try {
            Intent view = new Intent(Intent.ACTION_VIEW, target);
            view.addCategory(Intent.CATEGORY_BROWSABLE);
            view.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(view);
        } catch (Throwable ignored) {
            return false;
        }

        activity.finish();
        return true;
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_EXTERNAL_BROWSER, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isWebLink(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme();
        String host = uri.getHost();
        return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                && host != null && !host.isEmpty();
    }

    @SuppressWarnings("deprecation")
    private static boolean isAd(Activity activity, Intent intent) {
        try {
            Object ctx = intent.getParcelableExtra(IAB_CONTEXT);
            if (ctx == null && activity.getIntent() != null && activity.getIntent() != intent) {
                ctx = activity.getIntent().getParcelableExtra(IAB_CONTEXT);
            }
            for (Class<?> t = ctx == null ? null : ctx.getClass(); t != null; t = t.getSuperclass()) {
                if (ADS_CONTEXT.equals(t.getName())) return true;
            }
            return false;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static boolean isOn(String host, String[] domains) {
        if (host == null) return false;
        String lower = host.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".")) lower = lower.substring(0, lower.length() - 1);
        for (String d : domains) {
            if (lower.equals(d) || lower.endsWith("." + d)) return true;
        }
        return false;
    }
}
