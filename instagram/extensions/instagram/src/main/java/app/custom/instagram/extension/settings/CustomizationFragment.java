package app.custom.instagram.extension.settings;

import android.app.Activity;
import android.app.Dialog;
import android.app.DialogFragment;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Native Instagram-styled Customization settings screen.
 * Feature toggles added here follow Instagram's flat Prism light/dark settings layout.
 */
@SuppressWarnings("deprecation")
public final class CustomizationFragment extends DialogFragment {
    private static final String TAG = "instagram_customization_dialog";

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        if (activity.getFragmentManager().findFragmentByTag(TAG) != null) return;
        new CustomizationFragment().show(activity.getFragmentManager(), TAG);
    }

    @Override
    public Dialog onCreateDialog(Bundle savedInstanceState) {
        Activity activity = getActivity();
        Dialog dialog = new Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar);
        Window window = dialog.getWindow();
        if (window != null) {
            InstagramTheme theme = InstagramTheme.of(activity);
            window.setStatusBarColor(theme.background);
            window.setNavigationBarColor(theme.background);
        }
        dialog.setContentView(buildContent(activity));
        return dialog;
    }

    private View buildContent(Context context) {
        InstagramTheme theme = InstagramTheme.of(context);

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(theme.background);
        root.setFitsSystemWindows(true);

        root.addView(headerBar(context, theme), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, InstagramTheme.dp(context, 56)));

        View divider = new View(context);
        divider.setBackgroundColor(theme.divider);
        root.addView(divider, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1));

        ScrollView scroll = new ScrollView(context);
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, InstagramTheme.dp(context, 8), 0, InstagramTheme.dp(context, 24));
        scroll.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        addSectionHeader(list, theme, "Ads");
        addSwitchRow(list, theme,
                "block_ads",
                true,
                "Block Ads",
                "Hide ads in feed, posts, reels, stories, and comments.");

        return root;
    }

    private View headerBar(Context context, InstagramTheme theme) {
        LinearLayout bar = new LinearLayout(context);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPaddingRelative(InstagramTheme.dp(context, 8), 0, InstagramTheme.dp(context, 16), 0);

        ImageView back = new ImageView(context);
        int backSize = InstagramTheme.dp(context, 40);
        int backPad = InstagramTheme.dp(context, 8);
        back.setPadding(backPad, backPad, backPad, backPad);
        back.setImageDrawable(new InstagramTheme.BackArrow(theme.title, InstagramTheme.dp(context, 2)));
        back.setBackground(InstagramTheme.rowRipple(theme));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> dismissAllowingStateLoss());
        LinearLayout.LayoutParams backParams = new LinearLayout.LayoutParams(backSize, backSize);
        backParams.setMarginEnd(InstagramTheme.dp(context, 12));
        bar.addView(back, backParams);

        TextView title = new TextView(context);
        title.setText("Customization");
        title.setTextColor(theme.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        bar.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        return bar;
    }

    private static void addSectionHeader(LinearLayout parent, InstagramTheme theme, String label) {
        TextView heading = new TextView(parent.getContext());
        heading.setText(label);
        heading.setTextColor(theme.summary);
        heading.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        heading.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        heading.setPaddingRelative(
                InstagramTheme.dp(parent.getContext(), 16),
                InstagramTheme.dp(parent.getContext(), 16),
                InstagramTheme.dp(parent.getContext(), 16),
                InstagramTheme.dp(parent.getContext(), 6)
        );
        parent.addView(heading, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addInfoRow(LinearLayout parent, InstagramTheme theme, String titleText, String summaryText) {
        Context context = parent.getContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPaddingRelative(
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 12),
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 12)
        );

        TextView title = new TextView(context);
        title.setText(titleText);
        title.setTextColor(theme.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        row.addView(title);

        if (summaryText != null && !summaryText.isEmpty()) {
            TextView summary = new TextView(context);
            summary.setText(summaryText);
            summary.setTextColor(theme.summary);
            summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sp.topMargin = InstagramTheme.dp(context, 2);
            row.addView(summary, sp);
        }

        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    @SuppressWarnings("unused")
    private static void addSwitchRow(
            LinearLayout parent,
            InstagramTheme theme,
            String key,
            boolean defaultValue,
            String titleText,
            String summaryText
    ) {
        Context context = parent.getContext();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(InstagramTheme.dp(context, 56));
        row.setPaddingRelative(
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 10),
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 10)
        );
        row.setBackground(InstagramTheme.rowRipple(theme));
        row.setClickable(true);
        row.setFocusable(true);

        LinearLayout textCol = new LinearLayout(context);
        textCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(context);
        title.setText(titleText);
        title.setTextColor(theme.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        textCol.addView(title);

        if (summaryText != null && !summaryText.isEmpty()) {
            TextView summary = new TextView(context);
            summary.setText(summaryText);
            summary.setTextColor(theme.summary);
            summary.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            sp.topMargin = InstagramTheme.dp(context, 2);
            textCol.addView(summary, sp);
        }
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textParams.setMarginEnd(InstagramTheme.dp(context, 12));
        row.addView(textCol, textParams);

        Switch toggle = new Switch(context);
        toggle.setChecked(ExtensionContext.getBoolean(key, defaultValue));
        toggle.setThumbTintList(ColorStateList.valueOf(theme.dark ? Color.BLACK : Color.WHITE));
        toggle.setTrackTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}},
                new int[]{theme.title, theme.dark ? 0xFF6F7680 : 0xFF838993}
        ));
        toggle.setOnCheckedChangeListener((btn, isChecked) ->
                ExtensionContext.setBoolean(context, key, isChecked));
        row.setOnClickListener(v -> toggle.toggle());

        row.addView(toggle);
        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
}
