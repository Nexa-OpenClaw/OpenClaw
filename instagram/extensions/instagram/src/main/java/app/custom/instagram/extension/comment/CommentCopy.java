package app.custom.instagram.extension.comment;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import app.custom.instagram.extension.settings.ExtensionContext;
import kotlin.jvm.functions.Function0;

/**
 * Adds a "Copy" action to the comment long-press menu to copy comment text in one tap.
 */
@SuppressWarnings("unused")
public final class CommentCopy {
    private static final String KEY_COPY_COMMENT = "copy_comment";

    private CommentCopy() {
    }

    public static List<?> rows(List<?> rows, Object comment, Context context) {
        try {
            if (rows == null || context == null || comment == null || !enabled()) return rows;
            String text = CommentMenuNative.originalText(comment);
            int owned = 0;
            CopyAction existing = null;
            for (Object row : rows) {
                Object cb = CommentMenuNative.callback(row);
                if (cb instanceof CopyAction) {
                    owned++;
                    existing = (CopyAction) cb;
                }
            }
            if (text == null || text.isEmpty()) {
                if (owned == 0) return rows;
                List<Object> cleaned = new ArrayList<>(rows.size() - owned);
                for (Object row : rows) {
                    if (!(CommentMenuNative.callback(row) instanceof CopyAction)) cleaned.add(row);
                }
                return cleaned;
            }
            if (owned == 1 && text.equals(existing.text)) return rows;
            Object copyRow = CommentMenuNative.newRow(new CopyAction(text, context));
            if (copyRow == null) return rows;
            List<Object> augmented = new ArrayList<>(rows.size() + 1);
            for (Object row : rows) {
                if (!(CommentMenuNative.callback(row) instanceof CopyAction)) augmented.add(row);
            }
            augmented.add(copyRow);
            return augmented;
        } catch (Throwable ignored) {
            return rows;
        }
    }

    private static boolean enabled() {
        try {
            return ExtensionContext.getContext() != null
                    && ExtensionContext.getBoolean(KEY_COPY_COMMENT, true);
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static final class CopyAction implements Function0<Object> {
        final String text;
        final Context context;

        CopyAction(String text, Context context) {
            this.text = text;
            this.context = context;
        }

        @Override
        public Object invoke() {
            try {
                if (!enabled()) return null;
                ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(ClipData.newPlainText("Comment", text));
                    Toast.makeText(context.getApplicationContext(), "Comment copied", Toast.LENGTH_SHORT).show();
                }
            } catch (Throwable ignored) {
                Toast.makeText(context.getApplicationContext(), "Couldn't copy comment", Toast.LENGTH_SHORT).show();
            }
            return null;
        }
    }
}
