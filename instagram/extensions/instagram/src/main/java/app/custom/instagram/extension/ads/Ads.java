package app.custom.instagram.extension.ads;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import app.custom.instagram.extension.settings.ExtensionContext;

/**
 * Runtime hook target for the "Hide ads" patch (controlled by "Block Ads" in Customization).
 */
@SuppressWarnings("unused")
public final class Ads {
    private static final String KEY_BLOCK_ADS = "block_ads";
    private static final String KEY_HIDE_THREADS = "hide_threads";
    private static final Set<String> AD_UNITS = Collections.unmodifiableSet(
            new HashSet<>(Arrays.asList("INTENT_AWARE_AD_PIVOT", "STAND_ALONE_MULTI_AD_PIVOT")));
    private static final Set<String> THREADS_UNITS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "THREADS_IN_FEED_UNIT", "TIFU_IN_EXPLORE", "EOF_TIFU", "KICKSTART_FEED_UNIT",
            "COMMUNITIES_IN_FEED_UNIT", "SMSL_IN_FEED_UNIT", "LIVE_CHAT_IN_FEED_UNIT",
            "SPORT_GAME_IN_FEED_UNIT", "THREADS_IN_FEED_UNIT_MUSE", "VERTICALS_IN_FEED_UNIT"
    )));
    private static final ConcurrentHashMap<Class<?>, Field[]> ENUM_FIELDS_CACHE = new ConcurrentHashMap<>();

    private Ads() {
    }

    /** True while Block Ads is enabled. */
    public static boolean hide() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_BLOCK_ADS, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Filters parsed feed items for ad pivot units, sponsored posts, and Threads promo units. */
    public static Object feedItem(Object item) {
        if (item == null) return null;
        try {
            if (hideThreads() && hasEnumKind(item, THREADS_UNITS)) return null;
            if (!hide()) return item;
            if (hasEnumKind(item, AD_UNITS)) return null;
            if (sponsored(item) == 1) return null;
            return item;
        } catch (Throwable ignored) {
            return item;
        }
    }

    private static boolean hideThreads() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_HIDE_THREADS, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Turns off comment ads when Block Ads is enabled. */
    public static int commentAds(int wanted) {
        if (wanted == 0) return 0;
        try {
            return hide() ? 0 : wanted;
        } catch (Throwable ignored) {
            return wanted;
        }
    }

    /** Removes ad/shop cards above comments when Block Ads is enabled. */
    public static String commentCard(String card) {
        if (card == null) return null;
        try {
            return hide() ? null : card;
        } catch (Throwable ignored) {
            return card;
        }
    }

    /**
     * Populated at patch time to return 1 when the item's Media has ad details ("injected"), 0 otherwise.
     */
    public static int sponsored(Object item) {
        return 0;
    }

    private static boolean hasEnumKind(Object item, Set<String> kinds) throws IllegalAccessException {
        Field[] fields = enumFields(item.getClass());
        for (Field field : fields) {
            Object value = field.get(item);
            if (value instanceof Enum && kinds.contains(((Enum<?>) value).name())) {
                return true;
            }
        }
        return false;
    }

    private static Field[] enumFields(Class<?> owner) {
        Field[] cached = ENUM_FIELDS_CACHE.get(owner);
        if (cached != null) return cached;
        Field[] all = owner.getDeclaredFields();
        int count = 0;
        for (Field f : all) {
            if (!Modifier.isStatic(f.getModifiers()) && f.getType().isEnum()) {
                f.setAccessible(true);
                all[count++] = f;
            }
        }
        Field[] result = Arrays.copyOf(all, count);
        ENUM_FIELDS_CACHE.put(owner, result);
        return result;
    }
}
