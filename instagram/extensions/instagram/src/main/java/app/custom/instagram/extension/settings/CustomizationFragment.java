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
        addSwitchRow(list, theme,
                "hide_threads",
                true,
                "Hide Threads",
                "Remove Threads promo cards from your feed.");

        addSectionHeader(list, theme, "Privacy");
        addSwitchRow(list, theme,
                "ghost_mode_stories",
                false,
                "Ghost Mode",
                "Watch stories anonymously without appearing in the viewer list.");
        addSwitchRow(list, theme,
                "sanitize_links",
                true,
                "Sanitize Sharing Links",
                "Strip ?igsh= and other tracking parameters when copying or sharing links.");
        addSwitchRow(list, theme,
                "external_browser",
                true,
                "Open Links in External Browser",
                "Open web links in your default browser instead of Instagram's in-app browser.");

        addSectionHeader(list, theme, "Playback & Stories");
        addSwitchRow(list, theme,
                "keep_screen_on",
                true,
                "Keep Screen On While Playing Video",
                "Prevent screen timeout during reels and videos.");
        addSwitchRow(list, theme,
                "keep_story_playing_zoom",
                true,
                "Keep Stories Playing on Zoom",
                "Keep stories playing while you pinch-to-zoom on them.");

        addSectionHeader(list, theme, "Fixes");
        addSwitchRow(list, theme,
                "remove_build_expired",
                true,
                "Remove Build Expired Popup",
                "Stop Instagram's \"Update Instagram\" lockout popup.");

        addExpandableDownloadTree(list, theme);
        addExpandableCommentsTree(list, theme);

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
        toggle.setThumbDrawable(InstagramTheme.instagramThumb(context));
        toggle.setTrackDrawable(InstagramTheme.instagramTrack(context));
        toggle.setSwitchMinWidth(InstagramTheme.dp(context, InstagramTheme.INSTAGRAM_TRACK_WIDTH_DP));
        toggle.setSplitTrack(false);
        int onThumb = theme.dark ? 0xFF0C1014 : Color.WHITE;
        int offThumb = Color.WHITE;
        int onTrack = theme.title;
        int offTrack = theme.dark ? 0xFF6F7680 : 0xFF838993;
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(states, new int[]{onThumb, offThumb}));
        toggle.setTrackTintList(new ColorStateList(states, new int[]{onTrack, offTrack}));
        toggle.setOnCheckedChangeListener((btn, isChecked) ->
                ExtensionContext.setBoolean(context, key, isChecked));
        row.setOnClickListener(v -> toggle.toggle());

        row.addView(toggle);
        parent.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addExpandableDownloadTree(LinearLayout parent, InstagramTheme theme) {
        Context context = parent.getContext();

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(InstagramTheme.dp(context, 56));
        header.setPaddingRelative(
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 10),
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 10)
        );
        header.setBackground(InstagramTheme.rowRipple(theme));
        header.setClickable(true);
        header.setFocusable(true);

        ImageView icon = new ImageView(context);
        int iconSize = InstagramTheme.dp(context, 24);
        icon.setImageDrawable(new InstagramTheme.DownloadIcon(theme.title, InstagramTheme.dp(context, 2)));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconParams.setMarginEnd(InstagramTheme.dp(context, 16));
        header.addView(icon, iconParams);

        TextView title = new TextView(context);
        title.setText("Download");
        title.setTextColor(theme.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView arrow = new ImageView(context);
        arrow.setImageDrawable(new InstagramTheme.Chevron(theme.summary, InstagramTheme.dp(context, 2)));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(arrow, new LinearLayout.LayoutParams(
                InstagramTheme.dp(context, 16), InstagramTheme.dp(context, 24)));

        LinearLayout children = new LinearLayout(context);
        children.setOrientation(LinearLayout.VERTICAL);
        children.setPaddingRelative(InstagramTheme.dp(context, 24), 0, 0, 0);
        children.setVisibility(View.GONE);

        addSwitchRow(children, theme,
                "download_reels",
                true,
                "Download Reels",
                "Download any reel without watermark from its menu.");
        addSwitchRow(children, theme,
                "download_posts",
                true,
                "Download Posts",
                "Download photos, carousels, and videos from feed posts.");
        addSwitchRow(children, theme,
                "download_stories",
                true,
                "Download Stories",
                "Download photos and videos from anyone's story.");
        addSwitchRow(children, theme,
                "download_voice",
                true,
                "Download Voice Messages",
                "Save voice messages from chats.");
        addSwitchRow(children, theme,
                "download_chat_media",
                true,
                "Save Chat Photos & Videos",
                "Save photos and videos sent in DMs.");
        addSwitchRow(children, theme,
                "download_profile_pic",
                true,
                "Save Profile Picture",
                "Save full-size profile pictures.");

        header.setOnClickListener(v -> {
            boolean expanded = children.getVisibility() == View.VISIBLE;
            children.setVisibility(expanded ? View.GONE : View.VISIBLE);
            arrow.setRotation(expanded ? 0f : 90f);
        });

        parent.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(children, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private static void addExpandableCommentsTree(LinearLayout parent, InstagramTheme theme) {
        Context context = parent.getContext();

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(InstagramTheme.dp(context, 56));
        header.setPaddingRelative(
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 10),
                InstagramTheme.dp(context, 16),
                InstagramTheme.dp(context, 10)
        );
        header.setBackground(InstagramTheme.rowRipple(theme));
        header.setClickable(true);
        header.setFocusable(true);

        ImageView icon = new ImageView(context);
        int iconSize = InstagramTheme.dp(context, 24);
        icon.setImageDrawable(new InstagramTheme.CommentIcon(theme.title, InstagramTheme.dp(context, 2)));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(iconSize, iconSize);
        iconParams.setMarginEnd(InstagramTheme.dp(context, 16));
        header.addView(icon, iconParams);

        TextView title = new TextView(context);
        title.setText("Comments");
        title.setTextColor(theme.title);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        ImageView arrow = new ImageView(context);
        arrow.setImageDrawable(new InstagramTheme.Chevron(theme.summary, InstagramTheme.dp(context, 2)));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(arrow, new LinearLayout.LayoutParams(
                InstagramTheme.dp(context, 16), InstagramTheme.dp(context, 24)));

        LinearLayout children = new LinearLayout(context);
        children.setOrientation(LinearLayout.VERTICAL);
        children.setPaddingRelative(InstagramTheme.dp(context, 24), 0, 0, 0);
        children.setVisibility(View.GONE);

        addSwitchRow(children, theme,
                "copy_comment",
                true,
                "Copy Comment",
                "Copy full comment text in one tap when holding a comment.");
        addSwitchRow(children, theme,
                "download_comments",
                true,
                "Save Comment Photo",
                "Save photos, GIFs, and stickers from comments.");

        header.setOnClickListener(v -> {
            boolean expanded = children.getVisibility() == View.VISIBLE;
            children.setVisibility(expanded ? View.GONE : View.VISIBLE);
            arrow.setRotation(expanded ? 0f : 90f);
        });

        parent.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        parent.addView(children, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }
}
