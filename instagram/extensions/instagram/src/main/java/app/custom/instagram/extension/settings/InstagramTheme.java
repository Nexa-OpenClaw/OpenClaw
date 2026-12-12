package app.custom.instagram.extension.settings;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;

/**
 * Instagram Prism light/dark theme colors and native monochrome vector drawables.
 */
final class InstagramTheme {
    final boolean dark;
    final int background;
    final int title;
    final int summary;
    final int divider;
    final int accent;

    private InstagramTheme(boolean dark, int background, int title, int summary, int divider, int accent) {
        this.dark = dark;
        this.background = background;
        this.title = title;
        this.summary = summary;
        this.divider = divider;
        this.accent = accent;
    }

    static InstagramTheme of(Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean dark = night == Configuration.UI_MODE_NIGHT_YES;
        return new InstagramTheme(
                dark,
                themeColor(context, android.R.attr.colorBackground, dark ? 0xFF0C1014 : 0xFFFFFFFF),
                themeColor(context, android.R.attr.textColorPrimary, dark ? 0xFFF8F9F9 : 0xFF0C1014),
                themeColor(context, android.R.attr.textColorSecondary, dark ? 0xFFA2AAB4 : 0xFF6A717A),
                dark ? 0xFF2B3036 : 0xFFDBDFE4,
                dark ? 0xFF8593FF : 0xFF3849DA
        );
    }

    static RippleDrawable rowRipple(InstagramTheme theme) {
        int rippleColor = (theme.summary & 0x00FFFFFF) | 0x33000000;
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null, new ColorDrawable(0xFFFFFFFF));
    }

    static int dp(Context context, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }

    static final int INSTAGRAM_TRACK_WIDTH_DP = 52;
    private static final int INSTAGRAM_TRACK_HEIGHT_DP = 32;
    private static final int INSTAGRAM_HANDLE_DP = 24;
    private static final int INSTAGRAM_HANDLE_SIDE_DP = 2;

    /** Instagram's exact 24dp round switch handle. */
    static Drawable instagramThumb(Context context) {
        GradientDrawable handle = new GradientDrawable();
        handle.setShape(GradientDrawable.OVAL);
        handle.setColor(Color.WHITE);
        LayerDrawable thumb = new LayerDrawable(new Drawable[]{handle});
        int size = dp(context, INSTAGRAM_HANDLE_DP);
        thumb.setLayerSize(0, size, size);
        thumb.setLayerGravity(0, Gravity.CENTER);
        int side = dp(context, INSTAGRAM_HANDLE_SIDE_DP);
        thumb.setPadding(side, 0, side, 0);
        return thumb;
    }

    /** Instagram's exact 52x32dp pill switch track. */
    static Drawable instagramTrack(Context context) {
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(dp(context, INSTAGRAM_TRACK_HEIGHT_DP / 2));
        int width = dp(context, INSTAGRAM_TRACK_WIDTH_DP);
        pill.setSize(width, dp(context, INSTAGRAM_TRACK_HEIGHT_DP));
        pill.setColor(Color.WHITE);
        LayerDrawable track = new LayerDrawable(new Drawable[]{pill});
        int slid = dp(context, INSTAGRAM_HANDLE_DP) - 2 * dp(context, INSTAGRAM_HANDLE_SIDE_DP);
        int side = (width - 2 * slid) / 2;
        track.setPadding(side, 0, side, 0);
        return track;
    }

    private static int themeColor(Context context, int attr, int fallback) {
        TypedArray array = context.obtainStyledAttributes(new int[]{attr});
        try {
            return array.getColor(0, fallback);
        } finally {
            array.recycle();
        }
    }

    /** Monochrome 24dp sliders/tune icon matching Instagram's outline settings icons. */
    static final class TuneIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        TuneIcon(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float pad = w * 0.16f;
            float left = pad;
            float right = w - pad;

            float y1 = h * 0.32f;
            float k1 = w * 0.36f;
            float r = w * 0.08f;
            canvas.drawLine(left, y1, k1 - r, y1, paint);
            canvas.drawLine(k1 + r, y1, right, y1, paint);
            canvas.drawCircle(k1, y1, r, paint);

            float y2 = h * 0.68f;
            float k2 = w * 0.64f;
            canvas.drawLine(left, y2, k2 - r, y2, paint);
            canvas.drawLine(k2 + r, y2, right, y2, paint);
            canvas.drawCircle(k2, y2, r, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Subtle right-pointing chevron matching Instagram's settings rows. */
    static final class Chevron extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Chevron(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float cx = w * 0.45f;
            float cy = h * 0.5f;
            float arm = Math.min(w, h) * 0.22f;
            canvas.drawLine(cx - arm * 0.5f, cy - arm, cx + arm * 0.5f, cy, paint);
            canvas.drawLine(cx + arm * 0.5f, cy, cx - arm * 0.5f, cy + arm, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Back arrow for the Customization screen header. */
    static final class BackArrow extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        BackArrow(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float cy = h * 0.5f;
            float left = w * 0.22f;
            float right = w * 0.78f;
            float head = w * 0.24f;
            canvas.drawLine(left, cy, right, cy, paint);
            canvas.drawLine(left, cy, left + head, cy - head, paint);
            canvas.drawLine(left, cy, left + head, cy + head, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Monochrome 24dp download icon (down arrow into tray) matching Instagram's outline icons. */
    static final class DownloadIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        DownloadIcon(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float cx = w * 0.5f;
            float top = h * 0.18f;
            float tip = h * 0.64f;
            float head = w * 0.18f;
            canvas.drawLine(cx, top, cx, tip, paint);
            canvas.drawLine(cx, tip, cx - head, tip - head, paint);
            canvas.drawLine(cx, tip, cx + head, tip - head, paint);
            float trayLeft = w * 0.2f;
            float trayRight = w * 0.8f;
            float trayTop = h * 0.72f;
            float trayBottom = h * 0.84f;
            canvas.drawLine(trayLeft, trayTop, trayLeft, trayBottom, paint);
            canvas.drawLine(trayLeft, trayBottom, trayRight, trayBottom, paint);
            canvas.drawLine(trayRight, trayBottom, trayRight, trayTop, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Monochrome 24dp comment bubble icon matching Instagram's outline icons. */
    static final class CommentIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        CommentIcon(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float cx = w * 0.5f;
            float cy = h * 0.46f;
            float r = w * 0.32f;
            canvas.drawCircle(cx, cy, r, paint);
            float tailX = w * 0.28f;
            float tailY = h * 0.72f;
            canvas.drawLine(tailX, tailY, w * 0.22f, h * 0.84f, paint);
            canvas.drawLine(w * 0.22f, h * 0.84f, w * 0.40f, h * 0.76f, paint);
        }

        @Override
        public void setAlpha(int alpha) {
            paint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            paint.setColorFilter(colorFilter);
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Monochrome 24dp circle-slash icon for Ads & Feed. */
    static final class AdsBlockIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        AdsBlockIcon(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.34f;
            canvas.drawCircle(cx, cy, r, paint);
            float d = r * 0.707f;
            canvas.drawLine(cx - d, cy - d, cx + d, cy + d, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Monochrome 24dp padlock icon for Privacy. */
    static final class PrivacyIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PrivacyIcon(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float bodyL = w * 0.24f;
            float bodyR = w * 0.76f;
            float bodyT = h * 0.46f;
            float bodyB = h * 0.84f;
            float rad = w * 0.08f;
            canvas.drawRoundRect(bodyL, bodyT, bodyR, bodyB, rad, rad, paint);
            float shackleL = w * 0.34f;
            float shackleR = w * 0.66f;
            float shackleT = h * 0.18f;
            canvas.drawArc(shackleL, shackleT, shackleR, bodyT + (bodyT - shackleT) * 0.5f, 180f, 180f, false, paint);
            canvas.drawLine(shackleL, (shackleT + bodyT) * 0.5f, shackleL, bodyT, paint);
            canvas.drawLine(shackleR, (shackleT + bodyT) * 0.5f, shackleR, bodyT, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    /** Monochrome 24dp play-circle icon for Playback & Stories. */
    static final class PlayCircleIcon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        PlayCircleIcon(int color, float strokeWidth) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(strokeWidth);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width();
            float h = getBounds().height();
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.34f;
            canvas.drawCircle(cx, cy, r, paint);
            float left = w * 0.42f;
            float right = w * 0.66f;
            float top = h * 0.36f;
            float bottom = h * 0.64f;
            canvas.drawLine(left, top, right, cy, paint);
            canvas.drawLine(right, cy, left, bottom, paint);
            canvas.drawLine(left, bottom, left, top, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
