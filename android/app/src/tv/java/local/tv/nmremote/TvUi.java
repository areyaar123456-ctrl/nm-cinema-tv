package local.tv.nmremote;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import static local.tv.nmremote.Catalog.*;
import static local.tv.nmremote.Ui.*;

final class TvUi {
    static final String EXTRA_PROVIDER = "tv_provider";
    static final String EXTRA_ID = "tv_id";
    static final String EXTRA_TITLE = "tv_title";
    static final String EXTRA_ART = "tv_art";
    static final String EXTRA_META = "tv_meta";
    static final String EXTRA_SUMMARY = "tv_summary";

    private static volatile Service sharedService;

    static Service service() {
        Service s = sharedService;
        if (s == null) {
            synchronized (TvUi.class) {
                if (sharedService == null) sharedService = new Service();
                s = sharedService;
            }
        }
        return s;
    }

    static void putItem(Intent intent, Item item) {
        intent.putExtra(EXTRA_PROVIDER, item.provider());
        intent.putExtra(EXTRA_ID, item.id());
        intent.putExtra(EXTRA_TITLE, item.title());
        intent.putExtra(EXTRA_ART, item.art());
        intent.putExtra(EXTRA_META, item.meta());
        intent.putExtra(EXTRA_SUMMARY, item.summary());
    }

    static Item getItem(Intent intent) {
        if (intent == null) return null;
        int provider = intent.getIntExtra(EXTRA_PROVIDER, 0);
        String id = intent.getStringExtra(EXTRA_ID);
        if (id == null || id.isEmpty() || provider < 0 || provider >= CODES.length) return null;
        String title = intent.getStringExtra(EXTRA_TITLE);
        String art = intent.getStringExtra(EXTRA_ART);
        String meta = intent.getStringExtra(EXTRA_META);
        String summary = intent.getStringExtra(EXTRA_SUMMARY);
        return new Item(provider, id,
            title == null ? "" : title,
            art == null ? "" : art,
            meta == null ? "" : meta,
            summary == null ? "" : summary);
    }

    static void openDetails(Activity ctx, Item item) {
        Intent intent = new Intent(ctx, TvDetailsActivity.class);
        putItem(intent, item);
        ctx.startActivity(intent);
    }

    static void immersive(Activity ctx) {
        View decor = ctx.getWindow().getDecorView();
        WindowCompat.setDecorFitsSystemWindows(ctx.getWindow(), false);
        WindowInsetsControllerCompat c = WindowCompat.getInsetsController(ctx.getWindow(), decor);
        c.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        c.hide(WindowInsetsCompat.Type.systemBars());
    }

    static void unclip(View view) {
        if (view instanceof ViewGroup vg) {
            vg.setClipChildren(false);
            vg.setClipToPadding(false);
        }
    }

    static View scrimLeft(Ui u) {
        View v = new View(u.ctx);
        v.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
            new int[]{0xFF000000, 0xEE000000, 0xB8000000, 0x44000000, 0x00000000}));
        return v;
    }

    static View scrimBottom(Ui u) {
        View v = new View(u.ctx);
        v.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x00000000, 0x22000000, 0x99000000, 0xFF000000}));
        return v;
    }

    static void focusCard(Ui u, View card, View ring, float scale, int radius, int focusStroke, Runnable onClick) {
        card.setFocusable(true);
        card.setFocusableInTouchMode(false);
        ring.setBackground(u.roundStroke(Color.TRANSPARENT, focusStroke, 2.8f, radius));
        ring.setVisibility(View.INVISIBLE);
        card.setOnFocusChangeListener((v, hasFocus) -> {
            ring.setVisibility(hasFocus ? View.VISIBLE : View.INVISIBLE);
            v.animate().cancel();
            View parent = v.getParent() instanceof View p ? p : null;
            if (hasFocus) {
                if (parent != null) parent.setTranslationZ(u.d(12));
                v.setElevation(u.d(12));
                v.setTranslationZ(u.d(12));
                v.animate().scaleX(scale).scaleY(scale).setDuration(140).start();
            } else {
                if (parent != null) parent.setTranslationZ(0);
                v.setElevation(0);
                v.setTranslationZ(0);
                v.animate().scaleX(1f).scaleY(1f).setDuration(130).start();
            }
        });
        card.setOnClickListener(v -> onClick.run());
    }

    static TextView tvButton(Ui u, String text, int iconRes, int normalBg, int normalStroke, int normalFg,
                             int focusBg, int focusStroke, int focusFg, int radius, Runnable onClick) {
        TextView v = u.label(text, 13, normalFg, true);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        v.setMinHeight(u.d(42));
        u.pad(v, 16, 9);
        v.setFocusable(true);
        v.setBackground(u.roundStroke(normalBg, normalStroke, 1.2f, radius));
        Drawable dr = iconRes != 0 ? u.ctx.getDrawable(iconRes).mutate() : null;
        if (dr != null) {
            dr.setTint(normalFg);
            dr.setBounds(0, 0, u.d(18), u.d(18));
            v.setCompoundDrawables(dr, null, null, null);
            v.setCompoundDrawablePadding(u.d(7));
        }
        v.setOnFocusChangeListener((view, hasFocus) -> {
            v.setBackground(u.roundStroke(hasFocus ? focusBg : normalBg,
                hasFocus ? focusStroke : normalStroke, hasFocus ? 2.4f : 1.2f, radius));
            v.setTextColor(hasFocus ? focusFg : normalFg);
            if (dr != null) dr.setTint(hasFocus ? focusFg : normalFg);
            view.animate().cancel();
            view.animate().scaleX(hasFocus ? 1.05f : 1f).scaleY(hasFocus ? 1.05f : 1f).setDuration(120).start();
            view.setElevation(hasFocus ? u.d(8) : 0);
        });
        v.setOnClickListener(view -> onClick.run());
        return v;
    }

    static TextView providerChip(Ui u, int provider, boolean active, Runnable onClick) {
        int color = BRAND_COLORS[Math.max(0, Math.min(BRAND_COLORS.length - 1, provider))];
        String name = SHORT_NAMES[Math.max(0, Math.min(SHORT_NAMES.length - 1, provider))];
        TextView v = u.label(name, 12, active ? BLACK : WHITE, true);
        v.setGravity(Gravity.CENTER);
        v.setSingleLine(true);
        u.pad(v, 14, 7);
        v.setFocusable(true);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(color);
        dot.setSize(u.d(8), u.d(8));
        dot.setBounds(0, 0, u.d(8), u.d(8));
        v.setCompoundDrawables(dot, null, null, null);
        v.setCompoundDrawablePadding(u.d(7));
        v.setBackground(active
            ? u.roundStroke(WHITE, WHITE, 1.5f, 20)
            : u.roundStroke(0xCC181820, 0x33FFFFFF, 1f, 20));
        v.setOnFocusChangeListener((view, hasFocus) -> {
            if (hasFocus) {
                v.setBackground(u.roundStroke(active ? WHITE : CARD_HI, HOT, 2.4f, 20));
                v.setTextColor(active ? BLACK : WHITE);
            } else {
                v.setBackground(active
                    ? u.roundStroke(WHITE, WHITE, 1.5f, 20)
                    : u.roundStroke(0xCC181820, 0x33FFFFFF, 1f, 20));
                v.setTextColor(active ? BLACK : WHITE);
            }
            view.animate().scaleX(hasFocus ? 1.06f : 1f).scaleY(hasFocus ? 1.06f : 1f).setDuration(120).start();
        });
        v.setOnClickListener(view -> onClick.run());
        return v;
    }

    static TextView providerPill(Ui u, int provider) {
        int color = BRAND_COLORS[Math.max(0, Math.min(BRAND_COLORS.length - 1, provider))];
        String name = SHORT_NAMES[Math.max(0, Math.min(SHORT_NAMES.length - 1, provider))].toUpperCase();
        TextView v = u.label(name, 9, WHITE, true);
        v.setLetterSpacing(0.06f);
        v.setBackground(u.round(color, 4));
        u.pad(v, 7, 3);
        v.setMaxLines(1);
        return v;
    }

    static ImageView tvCover(Ui u, int radius) {
        ImageView v = new ImageView(u.ctx);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setBackground(u.roundStroke(PLATE, 0x1AFFFFFF, 0.8f, radius));
        v.setClipToOutline(true);
        v.setImageResource(R.drawable.dusk);
        return v;
    }

    static void loadArtIfChanged(Ui u, ImageView v, String url, boolean large) {
        if (url == null) url = "";
        Object prev = v.getTag();
        if (url.equals(prev)) return;
        u.art(v, url, large);
    }

    static void styleDialogButtons(android.app.AlertDialog dialog) {
        if (dialog == null) return;
        int[] ids = {android.app.AlertDialog.BUTTON_POSITIVE,
            android.app.AlertDialog.BUTTON_NEGATIVE, android.app.AlertDialog.BUTTON_NEUTRAL};
        for (int id : ids) {
            android.widget.Button b = dialog.getButton(id);
            if (b != null) b.setTextColor(WHITE);
        }
    }
}
