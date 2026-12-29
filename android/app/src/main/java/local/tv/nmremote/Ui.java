package local.tv.nmremote;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.text.TextUtils;
import android.util.LruCache;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import androidx.core.view.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import static android.view.ViewGroup.LayoutParams.*;

final class Ui {
    static final int BG = 0xFF000000, SURFACE = 0xFF0E0E12, PLATE = 0xFF16161C,
        CARD_HI = 0xFF22222B, LINE = 0xFF2A2A35, DIM = 0xFFB3B3C2, MUTED = 0xFF828294,
        WHITE = 0xFFFFFFFF, BLACK = 0xFF000000, HOT = 0xFFE50914, PINK = 0xFFFF3B47,
        GOLD = 0xFFF5C518, M = MATCH_PARENT, W = WRAP_CONTENT;

    final Activity ctx;
    final Typeface body, display;
    final float density;
    final int width, height;
    private final ExecutorService loaders = Executors.newFixedThreadPool(6);
    private static int imageCacheSize() {
        long maxBytes = Runtime.getRuntime().maxMemory();
        return (int) Math.min(20L * 1024 * 1024, Math.max(6L * 1024 * 1024, maxBytes / 8));
    }
    private final LruCache<String, Bitmap> cache = new LruCache<>(imageCacheSize()) {
        protected int sizeOf(String key, Bitmap bmp) { return bmp.getAllocationByteCount(); }
    };

    Ui(Activity ctx) {
        this.ctx = ctx;
        density = ctx.getResources().getDisplayMetrics().density;
        width = ctx.getResources().getConfiguration().screenWidthDp;
        height = ctx.getResources().getConfiguration().screenHeightDp;
        body = Typeface.createFromAsset(ctx.getAssets(), "Body.ttf");
        display = Typeface.createFromAsset(ctx.getAssets(), "Display.ttf");
    }

    int d(float n) { return Math.round(n * density); }
    void pad(View v, int x, int y) { v.setPadding(d(x), d(y), d(x), d(y)); }
    void pad(View v, int l, int t, int r, int b) { v.setPadding(d(l), d(t), d(r), d(b)); }

    void insets(View v, boolean player) {
        ViewCompat.setOnApplyWindowInsetsListener(v, (view, window) -> {
            int types = WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout();
            androidx.core.graphics.Insets i = player
                ? window.getInsetsIgnoringVisibility(WindowInsetsCompat.Type.displayCutout())
                : window.getInsets(types | WindowInsetsCompat.Type.ime());
            view.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    void keyboard(View v, boolean show) {
        InputMethodManager manager = ctx.getSystemService(InputMethodManager.class);
        if (manager == null) return;
        if (show) { v.requestFocus(); v.post(() -> manager.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)); }
        else manager.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    LinearLayout stack(boolean horizontal) {
        LinearLayout l = new LinearLayout(ctx);
        l.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (horizontal) l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    void space(LinearLayout l, int size) { l.addView(new Space(ctx), d(size), d(size)); }

    void flex(LinearLayout parent, View child) {
        boolean h = parent.getOrientation() == LinearLayout.HORIZONTAL;
        parent.addView(child, new LinearLayout.LayoutParams(h ? 0 : M, h ? W : 0, 1));
    }

    void layer(FrameLayout p, View v, int w, int h, int gravity) {
        p.addView(v, new FrameLayout.LayoutParams(w, h, gravity));
    }

    GradientDrawable round(int color, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(d(radius));
        return bg;
    }

    GradientDrawable roundStroke(int fill, int stroke, float strokeDp, int radius) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(fill);
        bg.setCornerRadius(d(radius));
        bg.setStroke(Math.max(1, d(strokeDp)), stroke);
        return bg;
    }

    void click(View v, Runnable action) {
        v.setFocusable(true);
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x36FFFFFF), null, round(WHITE, 10)));
        v.setOnClickListener(a -> action.run());
    }

    TextView label(String s, int size, int color, boolean bold) {
        TextView v = new TextView(ctx);
        v.setText(s);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(bold ? display : body);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setIncludeFontPadding(false);
        return v;
    }

    TextView badge(String s, int bg, int fg) {
        TextView v = label(s, 10, fg, true);
        v.setLetterSpacing(0.06f);
        v.setBackground(roundStroke(bg, 0x26FFFFFF, 0.7f, 5));
        pad(v, 7, 3);
        v.setMaxLines(1);
        return v;
    }

    TextView button(String s, int icon, boolean active, Runnable action) {
        TextView v = label(s, 14, WHITE, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(active
            ? round(HOT, 10)
            : roundStroke(PLATE, LINE, 0.8f, 10));
        v.setMinHeight(d(48));
        pad(v, 14, 10);
        if (icon != 0) {
            Drawable dr = ctx.getDrawable(icon).mutate();
            dr.setTint(WHITE);
            dr.setBounds(0, 0, d(18), d(18));
            v.setCompoundDrawables(dr, null, null, null);
            v.setCompoundDrawablePadding(d(7));
        }
        click(v, action);
        return v;
    }

    TextView whiteButton(String s, int icon, Runnable action) {
        TextView v = label(s, 15, BLACK, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(round(WHITE, 8));
        v.setMinHeight(d(48));
        pad(v, 16, 10);
        if (icon != 0) {
            Drawable dr = ctx.getDrawable(icon).mutate();
            dr.setTint(BLACK);
            dr.setBounds(0, 0, d(20), d(20));
            v.setCompoundDrawables(dr, null, null, null);
            v.setCompoundDrawablePadding(d(7));
        }
        v.setFocusable(true);
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x30000000), null, round(WHITE, 8)));
        v.setOnClickListener(a -> action.run());
        return v;
    }

    TextView glassButton(String s, int icon, Runnable action) {
        TextView v = label(s, 15, WHITE, true);
        v.setGravity(Gravity.CENTER);
        v.setBackground(roundStroke(0x991C1C24, 0x3DFFFFFF, 0.9f, 8));
        v.setMinHeight(d(48));
        pad(v, 14, 10);
        if (icon != 0) {
            Drawable dr = ctx.getDrawable(icon).mutate();
            dr.setTint(WHITE);
            dr.setBounds(0, 0, d(19), d(19));
            v.setCompoundDrawables(dr, null, null, null);
            v.setCompoundDrawablePadding(d(7));
        }
        click(v, action);
        return v;
    }

    ImageView icon(int res, int color) {
        ImageView image = new ImageView(ctx);
        image.setImageResource(res);
        image.setColorFilter(color);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        return image;
    }

    ImageView control(int res, String description, Runnable action) {
        ImageView v = icon(res, WHITE);
        v.setContentDescription(description);
        pad(v, 12, 12);
        click(v, action);
        return v;
    }

    View fade() {
        View view = new View(ctx);
        view.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0x00000000, 0x18000000, 0x6E000000, 0xD9000000, BG}));
        return view;
    }

    View topFade() {
        View view = new View(ctx);
        view.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xCC000000, 0x66000000, 0x00000000}));
        return view;
    }

    View progressStrip(int percent) {
        FrameLayout track = new FrameLayout(ctx);
        track.setBackgroundColor(0x59FFFFFF);
        View fill = new View(ctx);
        fill.setBackgroundColor(HOT);
        track.addView(fill, new FrameLayout.LayoutParams(0, M));
        track.post(() -> {
            int w = track.getWidth();
            if (w > 0) {
                ViewGroup.LayoutParams lp = fill.getLayoutParams();
                lp.width = Math.max(d(4), Math.round(w * Math.min(100, Math.max(0, percent)) / 100f));
                fill.setLayoutParams(lp);
            }
        });
        return track;
    }

    ImageView cover(int radius) {
        ImageView v = new ImageView(ctx);
        v.setScaleType(ImageView.ScaleType.CENTER_CROP);
        v.setBackground(roundStroke(PLATE, 0x18FFFFFF, 0.7f, radius));
        v.setClipToOutline(true);
        v.setImageResource(R.drawable.dusk);
        return v;
    }

    void art(ImageView v, String url, boolean large) {
        v.setTag(url);
        v.setImageResource(R.drawable.dusk);
        if (url.isEmpty()) return;
        String key = (large ? "big" : "card") + url;
        Bitmap ready = cache.get(key);
        if (ready != null) { v.setImageBitmap(ready); return; }
        if (loaders.isShutdown()) return;
        loaders.execute(() -> {
            if (!url.equals(v.getTag())) return;
            try {
                Bitmap result = cache.get(key);
                if (result == null) {
                    byte[] data = Service.fetch(url, Collections.emptyMap(), 7500, 3 * 1024 * 1024);
                    BitmapFactory.Options opt = new BitmapFactory.Options();
                    opt.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, opt);
                    if (opt.outWidth < 1 || opt.outHeight < 1 || opt.outWidth > 4096 || opt.outHeight > 4096) return;
                    opt.inJustDecodeBounds = false;
                    opt.inSampleSize = 1;
                    while (Math.max(opt.outWidth, opt.outHeight) / opt.inSampleSize > (large ? 1280 : 512)) opt.inSampleSize *= 2;
                    result = BitmapFactory.decodeByteArray(data, 0, data.length, opt);
                    if (result == null) return;
                    cache.put(key, result);
                }
                Bitmap bmp = result;
                ctx.runOnUiThread(() -> {
                    if (!ctx.isDestroyed() && url.equals(v.getTag())) {
                        v.setImageBitmap(bmp);
                        v.setAlpha(0.35f);
                        v.animate().alpha(1f).setDuration(220).start();
                    }
                });
            } catch (OutOfMemoryError oom) {
                cache.evictAll();
            } catch (IOException | RuntimeException ignored) { /* Keep bundled dusk artwork. */ }
        });
    }

    void close() { loaders.shutdownNow(); cache.evictAll(); }
}
