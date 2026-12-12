package app.custom.instagram.extension.misc;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.IntentSender;
import android.net.Uri;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Strips Instagram tracking parameters (?igsh=..., ?igshid=..., ?stkn=..., utm_*, fbclid, etc.)
 * from copied and shared links locally.
 */
@SuppressWarnings("unused")
public final class LinkCleaner {
    private static final String KEY_SANITIZE = "sanitize_links";
    private static final Set<String> TRACKING = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "igsh", "igshid", "igsi", "stkn", "fbclid",
            "utm_source", "utm_medium", "utm_campaign", "utm_content", "utm_term", "utm_id"
    )));
    private static final Set<String> REAL_FOUR_LETTER_KEYS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "next", "lang", "page", "from", "type", "mode", "text", "code", "name", "user", "view"
    )));
    private static final Set<String> SHIM_HOSTS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "l.instagram.com", "l.facebook.com", "l.alpha.facebook.com", "lm.alpha.facebook.com"
    )));
    private static final String[] INSTAGRAM_HOSTS = {"instagram.com", "instagr.am", "ig.me"};
    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"'()\\[\\]]+");

    private LinkCleaner() {
    }

    public static void setPrimaryClip(ClipboardManager clipboard, ClipData clip) {
        if (clipboard == null) return;
        clipboard.setPrimaryClip(enabled() ? cleanClipData(clip) : clip);
    }

    @SuppressWarnings("deprecation")
    public static void setText(android.text.ClipboardManager clipboard, CharSequence text) {
        if (clipboard == null) return;
        clipboard.setText(enabled() && text != null ? cleanText(text.toString()) : text);
    }

    @SuppressWarnings("deprecation")
    public static void setText(ClipboardManager clipboard, CharSequence text) {
        if (clipboard == null) return;
        clipboard.setText(enabled() && text != null ? cleanText(text.toString()) : text);
    }

    public static Intent createChooser(Intent target, CharSequence title) {
        if (enabled() && target != null) cleanIntent(target);
        return Intent.createChooser(target, title);
    }

    public static Intent createChooser(Intent target, CharSequence title, IntentSender sender) {
        if (enabled() && target != null) cleanIntent(target);
        return Intent.createChooser(target, title, sender);
    }

    public static Uri unwrapShims(Uri uri) {
        Uri current = uri;
        for (int i = 0; i < 4 && current != null; i++) {
            String host = current.getHost();
            if (host == null || !SHIM_HOSTS.contains(host.toLowerCase(Locale.ROOT))) break;
            String inner = current.getQueryParameter("u");
            if (inner == null || inner.isEmpty()) break;
            Uri parsed = Uri.parse(inner);
            String scheme = parsed.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) break;
            current = parsed;
        }
        return current;
    }

    public static String withoutClickId(String url) {
        if (url == null || url.isEmpty()) return url;
        return stripKeys(url, false);
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_SANITIZE, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void cleanIntent(Intent intent) {
        if (!Intent.ACTION_SEND.equals(intent.getAction())) return;
        CharSequence text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (text != null) {
            String cleaned = cleanText(text.toString());
            if (!cleaned.equals(text.toString())) {
                intent.putExtra(Intent.EXTRA_TEXT, cleaned);
            }
        }
    }

    private static ClipData cleanClipData(ClipData clip) {
        if (clip == null || clip.getItemCount() == 0) return clip;
        boolean changed = false;
        ClipData.Item[] items = new ClipData.Item[clip.getItemCount()];
        for (int i = 0; i < clip.getItemCount(); i++) {
            ClipData.Item item = clip.getItemAt(i);
            CharSequence text = item.getText();
            if (text != null) {
                String cleaned = cleanText(text.toString());
                if (!cleaned.equals(text.toString())) {
                    items[i] = new ClipData.Item(cleaned, item.getHtmlText(), item.getIntent(), item.getUri());
                    changed = true;
                    continue;
                }
            }
            items[i] = item;
        }
        if (!changed) return clip;
        ClipData out = new ClipData(clip.getDescription(), items[0]);
        for (int i = 1; i < items.length; i++) {
            out.addItem(items[i]);
        }
        return out;
    }

    private static String cleanText(String text) {
        Matcher matcher = URL_PATTERN.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String raw = matcher.group();
            String trimmed = raw;
            String suffix = "";
            while (trimmed.length() > 1 && ".,!?;:".indexOf(trimmed.charAt(trimmed.length() - 1)) >= 0) {
                suffix = trimmed.charAt(trimmed.length() - 1) + suffix;
                trimmed = trimmed.substring(0, trimmed.length() - 1);
            }
            String cleaned = sanitizeUrl(trimmed) + suffix;
            matcher.appendReplacement(sb, Matcher.quoteReplacement(cleaned));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String sanitizeUrl(String url) {
        Uri uri = Uri.parse(url);
        String host = uri.getHost();
        if (host == null) return url;
        String lower = host.toLowerCase(Locale.ROOT);
        boolean isIg = false;
        for (String h : INSTAGRAM_HOSTS) {
            if (lower.equals(h) || lower.endsWith("." + h)) {
                isIg = true;
                break;
            }
        }
        return isIg ? stripKeys(url, true) : url;
    }

    private static String stripKeys(String url, boolean instagramAll) {
        int qIdx = url.indexOf('?');
        if (qIdx < 0) return url;
        int fragIdx = url.indexOf('#', qIdx);
        String base = url.substring(0, qIdx);
        String query = fragIdx >= 0 ? url.substring(qIdx + 1, fragIdx) : url.substring(qIdx + 1);
        String fragment = fragIdx >= 0 ? url.substring(fragIdx) : "";
        if (query.isEmpty()) return url;

        String[] pairs = query.split("&", -1);
        StringBuilder kept = new StringBuilder();
        for (String pair : pairs) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String rawKey = eq >= 0 ? pair.substring(0, eq) : pair;
            String key = rawKey.toLowerCase(Locale.ROOT);
            String val = eq >= 0 ? pair.substring(eq + 1) : "";
            boolean drop = instagramAll
                    ? (TRACKING.contains(key) || isRotatingShareId(key, val))
                    : "fbclid".equals(key);
            if (!drop) {
                if (kept.length() > 0) kept.append('&');
                kept.append(pair);
            }
        }
        if (kept.length() == 0) return base + fragment;
        return base + "?" + kept + fragment;
    }

    private static boolean isRotatingShareId(String key, String value) {
        if (key.length() != 4 || REAL_FOUR_LETTER_KEYS.contains(key)) return false;
        for (int i = 0; i < 4; i++) {
            char c = key.charAt(i);
            if (c < 'a' || c > 'z') return false;
        }
        return value.length() >= 12 && value.length() <= 24;
    }
}
