package app.custom.instagram.extension.direct;

import android.view.Window;
import android.view.WindowManager;

/**
 * Permanently strips FLAG_SECURE from Window.setFlags / Window.addFlags calls.
 */
@SuppressWarnings("unused")
public final class ScreenshotBlock {
    private static final int FLAG_SECURE = WindowManager.LayoutParams.FLAG_SECURE;

    private ScreenshotBlock() {
    }

    public static void setFlags(Window window, int flags, int mask) {
        if (window == null) return;
        window.setFlags(flags & ~FLAG_SECURE, mask);
    }

    public static void addFlags(Window window, int flags) {
        if (window == null) return;
        window.addFlags(flags & ~FLAG_SECURE);
    }
}
