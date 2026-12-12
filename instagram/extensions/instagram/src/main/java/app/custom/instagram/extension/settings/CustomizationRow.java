package app.custom.instagram.extension.settings;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Attaches a native-styled "Customization" row to Instagram's MAIN_SETTINGS_SCREEN.
 */
@SuppressWarnings("unused")
public final class CustomizationRow {
    private static final String SCREEN_ID = "screen_id";
    private static final String MAIN_SETTINGS_SCREEN = "MAIN_SETTINGS_SCREEN";
    private static final String TAG = "instagram_customization_row";

    private CustomizationRow() {
    }

    @SuppressWarnings("deprecation")
    private static boolean isMainScreen(Bundle arguments) {
        if (arguments == null) return false;
        Object screen = arguments.getSerializable(SCREEN_ID);
        return screen instanceof Enum && MAIN_SETTINGS_SCREEN.equals(((Enum<?>) screen).name());
    }

    public static View withCustomizationRow(Bundle arguments, View screen) {
        if (screen == null || screen.getParent() != null || !isMainScreen(arguments)) {
            return screen;
        }
        Context context = screen.getContext();
        InstagramTheme theme = InstagramTheme.of(context);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setBackgroundColor(theme.background);
        column.addView(screen, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View divider = new View(context);
        divider.setBackgroundColor(theme.divider);
        column.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        column.addView(row(context, theme), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return column;
    }

    private static View row(Context context, InstagramTheme theme) {
        LinearLayout row = new LinearLayout(context);
        row.setTag(TAG);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(InstagramTheme.dp(context, 56));
        row.setPaddingRelative(
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 8),
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 8)
        );
        row.setBackground(InstagramTheme.rowRipple(theme));
        row.setClickable(true);
        row.setFocusable(true);

        ImageView icon = new ImageView(context);
        int iconSize = InstagramTheme.dp(context, 24);
        icon.setImageDrawable(new InstagramTheme.TuneIcon(theme.title, InstagramTheme.dp(context, 2)));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconParams.setMarginEnd(InstagramTheme.dp(context, 16));
        row.addView(icon, iconParams);

        TextView title = new TextView(context);
        title.setText("Customization");
        title.setTextColor(theme.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        row.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView chevron = new ImageView(context);
        chevron.setImageDrawable(new InstagramTheme.Chevron(theme.summary, InstagramTheme.dp(context, 2)));
        chevron.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        row.addView(chevron, new LinearLayout.LayoutParams(
                InstagramTheme.dp(context, 16), InstagramTheme.dp(context, 24)));

        row.setOnClickListener(v -> {
            Activity activity = activityOf(v.getContext());
            if (activity != null) {
                CustomizationFragment.show(activity);
            }
        });
        return row;
    }

    private static Activity activityOf(Context context) {
        while (context instanceof ContextWrapper) {
            if (context instanceof Activity) return (Activity) context;
            context = ((ContextWrapper) context).getBaseContext();
        }
        return null;
    }
}
