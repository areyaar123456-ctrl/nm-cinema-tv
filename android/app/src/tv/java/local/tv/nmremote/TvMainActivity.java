package local.tv.nmremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import java.util.concurrent.*;
import static local.tv.nmremote.Catalog.*;
import static local.tv.nmremote.Ui.*;

public final class TvMainActivity extends Activity {
    private Ui u;
    private Viewing viewing;
    private final Service service = TvUi.service();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);

    private List<Integer> providers = new ArrayList<>(Arrays.asList(0, 1, 2));
    private final Map<String, Page> cache = new HashMap<>();
    private final Map<String, Detail> heroDetailCache = new HashMap<>();
    private int selectedProvider = 0;
    private int selectedSection = 0; // 0=Home, 1=Movies, 2=Series
    private int heroIndex = 0;
    private int requestSeq = 0;
    private boolean openingStream = false;

    private LinearLayout rail;
    private final List<View> railButtons = new ArrayList<>();
    private ScrollView contentScroll;
    private LinearLayout contentColumn;
    private LinearLayout providerBar;
    private FrameLayout heroHost;
    private LinearLayout shelvesBox;
    private FrameLayout loadingOverlay;
    private TextView loadingText;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        u = new Ui(this);
        viewing = new Viewing(this);
        TvUi.immersive(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setClipChildren(true);
        root.setClipToPadding(true);

        LinearLayout shell = u.stack(true);
        shell.setClipChildren(true);
        shell.setClipToPadding(true);
        buildRail();
        rail.setElevation(u.d(24));
        shell.addView(rail, u.d(84), M);

        FrameLayout contentClip = new FrameLayout(this);
        contentClip.setBackgroundColor(BG);
        contentClip.setClipChildren(true);
        contentClip.setClipToPadding(true);

        contentScroll = new ScrollView(this);
        contentScroll.setVerticalScrollBarEnabled(false);
        contentScroll.setFillViewport(true);
        contentScroll.setClipChildren(true);
        contentScroll.setClipToPadding(true);

        contentColumn = u.stack(false);
        contentColumn.setClipChildren(true);
        contentColumn.setClipToPadding(false);
        u.pad(contentColumn, 20, 18, 28, 36);

        providerBar = u.stack(true);
        TvUi.unclip(providerBar);
        contentColumn.addView(providerBar, M, W);
        u.space(contentColumn, 14);

        heroHost = new FrameLayout(this);
        heroHost.setClipChildren(true);
        heroHost.setClipToPadding(false);
        contentColumn.addView(heroHost, M, u.d(282));
        u.space(contentColumn, 22);

        shelvesBox = u.stack(false);
        shelvesBox.setClipChildren(true);
        shelvesBox.setClipToPadding(false);
        contentColumn.addView(shelvesBox, M, W);

        contentScroll.addView(contentColumn, M, W);
        contentClip.addView(contentScroll, M, M);
        shell.addView(contentClip, new LinearLayout.LayoutParams(0, M, 1));
        root.addView(shell, M, M);

        buildLoadingOverlay();
        root.addView(loadingOverlay, M, M);

        setContentView(root);
        renderProviders();
        updateRailHighlight();
        discoverProviders();
        loadCurrent(false);
    }

    private String lastViewingSig = "";

    private String viewingSignature() {
        StringBuilder sb = new StringBuilder();
        for (Viewing.Mark m : viewing.unfinished()) {
            sb.append(Viewing.key(m.media())).append(':').append(m.position()).append(';');
        }
        sb.append('|').append(viewing.hidden.size()).append(':').append(viewing.hidden.hashCode());
        return sb.toString();
    }

    @Override protected void onResume() {
        super.onResume();
        TvUi.immersive(this);
        viewing = new Viewing(this);
        String sig = viewingSignature();
        if (!sig.equals(lastViewingSig)) {
            lastViewingSig = sig;
            Page cached = cache.get(cacheKey(selectedProvider, selectedSection));
            if (cached != null) renderShelves(cached);
        }
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) TvUi.immersive(this);
    }

    private void buildLoadingOverlay() {
        loadingOverlay = new FrameLayout(this);
        loadingOverlay.setBackgroundColor(0xAA000000);
        loadingOverlay.setVisibility(View.GONE);
        loadingOverlay.setClickable(true);
        loadingOverlay.setFocusable(true);
        loadingOverlay.setElevation(u.d(40));
        LinearLayout card = u.stack(false);
        card.setGravity(Gravity.CENTER);
        card.setBackground(u.roundStroke(PLATE, LINE, 1f, 14));
        u.pad(card, 32, 24);
        ProgressBar spin = new ProgressBar(this);
        spin.getIndeterminateDrawable().setTint(HOT);
        card.addView(spin, u.d(42), u.d(42));
        u.space(card, 12);
        loadingText = u.label("Starting stream…", 14, WHITE, true);
        card.addView(loadingText, W, W);
        u.layer(loadingOverlay, card, W, W, Gravity.CENTER);
    }

    private void buildRail() {
        rail = u.stack(false);
        rail.setGravity(Gravity.CENTER_HORIZONTAL);
        rail.setBackground(u.roundStroke(0xFF08080C, 0x22FFFFFF, 0.8f, 0));
        u.pad(rail, 8, 18, 8, 18);

        TextView brand = u.label("N", 20, WHITE, true);
        brand.setGravity(Gravity.CENTER);
        brand.setBackground(u.round(HOT, 9));
        rail.addView(brand, u.d(40), u.d(40));
        u.space(rail, 26);

        railButtons.clear();
        railButtons.add(addRailItem(R.drawable.ic_search, "Search", -1,
            () -> startActivity(new Intent(this, TvSearchActivity.class))));
        u.space(rail, 8);
        railButtons.add(addRailItem(R.drawable.ic_home, "Home", 0, () -> switchSection(0)));
        u.space(rail, 8);
        railButtons.add(addRailItem(R.drawable.ic_movie, "Movies", 1, () -> switchSection(1)));
        u.space(rail, 8);
        railButtons.add(addRailItem(R.drawable.ic_series, "Series", 2, () -> switchSection(2)));

        View spacer = new View(this);
        rail.addView(spacer, new LinearLayout.LayoutParams(1, 0, 1));

        railButtons.add(addRailItem(R.drawable.ic_replay, "Reset", -2, this::confirmReset));
    }

    private View addRailItem(int iconRes, String title, int sectionTag, Runnable action) {
        LinearLayout box = u.stack(false);
        box.setGravity(Gravity.CENTER);
        box.setTag(sectionTag);
        box.setFocusable(true);
        box.setMinimumHeight(u.d(56));
        u.pad(box, 4, 8);

        ImageView ic = u.icon(iconRes, MUTED);
        ic.setTag("icon");
        box.addView(ic, u.d(22), u.d(22));
        u.space(box, 4);
        TextView lbl = u.label(title, 9, MUTED, true);
        lbl.setTag("label");
        box.addView(lbl, W, W);

        box.setOnFocusChangeListener((v, hasFocus) -> {
            updateRailHighlight();
            v.animate().scaleX(hasFocus ? 1.07f : 1f).scaleY(hasFocus ? 1.07f : 1f).setDuration(110).start();
        });
        box.setOnClickListener(v -> action.run());
        rail.addView(box, u.d(68), W);
        return box;
    }

    private void updateRailHighlight() {
        for (View v : railButtons) {
            int tag = (Integer) v.getTag();
            boolean active = tag == selectedSection;
            boolean focused = v.hasFocus();
            ImageView ic = v.findViewWithTag("icon");
            TextView lbl = v.findViewWithTag("label");
            if (focused) {
                v.setBackground(u.roundStroke(WHITE, HOT, 2f, 12));
                if (ic != null) ic.setColorFilter(BLACK);
                if (lbl != null) lbl.setTextColor(BLACK);
            } else if (active) {
                v.setBackground(u.roundStroke(0x28E50914, HOT, 1.4f, 12));
                if (ic != null) ic.setColorFilter(WHITE);
                if (lbl != null) lbl.setTextColor(WHITE);
            } else {
                v.setBackground(null);
                if (ic != null) ic.setColorFilter(MUTED);
                if (lbl != null) lbl.setTextColor(MUTED);
            }
        }
    }

    private void renderProviders() {
        providerBar.removeAllViews();
        TextView heading = u.label(selectedSection == 0 ? "NM Cinema TV" : selectedSection == 1 ? "Movies" : "Series",
            18, WHITE, true);
        providerBar.addView(heading, W, W);
        u.space(providerBar, 22);
        for (int i = 0; i < providers.size(); i++) {
            final int p = providers.get(i);
            TextView chip = TvUi.providerChip(u, p, p == selectedProvider, () -> {
                if (selectedProvider == p) return;
                selectedProvider = p;
                heroIndex = 0;
                renderProviders();
                loadCurrent(false);
            });
            providerBar.addView(chip, W, W);
            u.space(providerBar, 10);
        }
    }

    private void switchSection(int section) {
        if (selectedSection == section) {
            loadCurrent(true);
            return;
        }
        selectedSection = section;
        heroIndex = 0;
        contentScroll.scrollTo(0, 0);
        updateRailHighlight();
        renderProviders();
        loadCurrent(false);
    }

    private String cacheKey(int provider, int section) {
        return provider + ":" + section;
    }

    private void discoverProviders() {
        pool.execute(() -> {
            try {
                List<Integer> found = service.providers();
                handler.post(() -> {
                    if (isDestroyed() || found.isEmpty() || found.equals(providers)) return;
                    providers = found;
                    renderProviders();
                });
            } catch (Exception ignored) {}
        });
    }

    private void loadCurrent(boolean force) {
        String key = cacheKey(selectedProvider, selectedSection);
        Page cached = cache.get(key);
        if (cached != null && !force) {
            renderPage(cached, false);
            return;
        }
        heroHost.removeAllViews();
        shelvesBox.removeAllViews();
        FrameLayout spinBox = new FrameLayout(this);
        ProgressBar spin = new ProgressBar(this);
        spin.getIndeterminateDrawable().setTint(HOT);
        u.layer(spinBox, spin, u.d(42), u.d(42), Gravity.CENTER);
        heroHost.addView(spinBox, M, M);

        final int seq = ++requestSeq;
        final int p = selectedProvider;
        final int s = selectedSection;
        pool.execute(() -> {
            try {
                Page page = service.home(p, s);
                handler.post(() -> {
                    if (isDestroyed() || seq != requestSeq) return;
                    cache.put(key, page);
                    renderPage(page, true);
                });
            } catch (Exception ex) {
                handler.post(() -> {
                    if (isDestroyed() || seq != requestSeq) return;
                    showError(ex instanceof Service.Notice ? ex.getMessage()
                        : "Couldn’t load catalog. Check your internet connection.");
                });
            }
        });
    }

    private void showError(String msg) {
        heroHost.removeAllViews();
        shelvesBox.removeAllViews();
        LinearLayout box = u.stack(false);
        box.setGravity(Gravity.CENTER);
        box.setBackground(u.roundStroke(SURFACE, LINE, 1f, 14));
        u.pad(box, 28, 28);
        TextView txt = u.label(msg, 15, DIM, false);
        txt.setGravity(Gravity.CENTER);
        box.addView(txt, W, W);
        u.space(box, 16);
        TextView retry = TvUi.tvButton(u, "Try again", R.drawable.ic_replay, WHITE, WHITE, BLACK,
            HOT, WHITE, WHITE, 8, () -> loadCurrent(true));
        box.addView(retry, W, W);
        heroHost.addView(box, M, M);
        retry.requestFocus();
    }

    private void renderPage(Page page, boolean focusPlay) {
        lastViewingSig = viewingSignature();
        renderHero(page, focusPlay ? 0 : -1);
        renderShelves(page);
    }

    private void renderHero(Page page, int focusTarget) {
        heroHost.removeAllViews();
        List<Item> featured = page.featured();
        if (featured.isEmpty()) return;
        if (heroIndex >= featured.size()) heroIndex = 0;
        final Item item = featured.get(heroIndex);
        final Detail extra = heroDetailCache.get(Viewing.key(item));

        String shownTitle = (extra != null && !extra.item().title().isEmpty())
            ? extra.item().title() : (item.title().isEmpty() ? "Featured" : item.title());
        String shownDesc = (extra != null && !extra.item().summary().isEmpty())
            ? extra.item().summary() : item.summary();
        String shownMeta = (extra != null && !extra.item().meta().isEmpty())
            ? extra.item().meta() : item.meta();
        String shownArt = !item.art().isEmpty() ? item.art()
            : (extra != null ? extra.item().art() : "");

        FrameLayout banner = new FrameLayout(this);
        banner.setBackground(u.roundStroke(SURFACE, 0x22FFFFFF, 1f, 14));
        banner.setClipToOutline(true);

        ImageView art = TvUi.tvCover(u, 14);
        art.setBackground(null);
        banner.addView(art, M, M);
        TvUi.loadArtIfChanged(u, art, shownArt, true);

        banner.addView(TvUi.scrimLeft(u), M, M);
        banner.addView(TvUi.scrimBottom(u), M, M);

        LinearLayout info = u.stack(false);
        u.pad(info, 28, 22, 28, 22);
        TvUi.unclip(info);

        LinearLayout badges = u.stack(true);
        badges.addView(TvUi.providerPill(u, item.provider()), W, W);
        if (extra != null && !extra.rating().isEmpty()) {
            u.space(badges, 8);
            badges.addView(u.badge("★ " + extra.rating(), 0xEE1E1A0E, GOLD), W, W);
        }
        if (!shownMeta.isEmpty()) {
            u.space(badges, 10);
            TextView meta = u.label(shownMeta, 12, DIM, true);
            meta.setMaxLines(1);
            badges.addView(meta, W, W);
        }
        info.addView(badges, W, W);
        u.space(info, 10);

        TextView title = u.label(shownTitle, 28, WHITE, true);
        title.setMaxLines(2);
        title.setShadowLayer(12, 0, 3, 0xCC000000);
        info.addView(title, u.d(480), W);

        if (!shownDesc.isEmpty()) {
            u.space(info, 8);
            TextView desc = u.label(shownDesc, 12, DIM, false);
            desc.setMaxLines(2);
            desc.setLineSpacing(u.d(2), 1f);
            info.addView(desc, u.d(460), W);
        }

        u.space(info, 16);
        LinearLayout actions = u.stack(true);
        TvUi.unclip(actions);
        TextView playBtn = TvUi.tvButton(u, "Play", R.drawable.ic_play,
            WHITE, WHITE, BLACK, WHITE, HOT, BLACK, 8, () -> startPlayback(item));
        actions.addView(playBtn, u.d(128), W);
        u.space(actions, 10);
        TextView detailsBtn = TvUi.tvButton(u, "Details", R.drawable.ic_info,
            0xCC1C1C24, 0x55FFFFFF, WHITE, WHITE, HOT, BLACK, 8, () -> TvUi.openDetails(this, item));
        actions.addView(detailsBtn, u.d(134), W);

        TextView prevBtn = null, nextBtn = null;
        if (featured.size() > 1) {
            u.space(actions, 18);
            prevBtn = TvUi.tvButton(u, "‹", 0, 0x9916161C, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 20, () -> {
                heroIndex = (heroIndex - 1 + featured.size()) % featured.size();
                renderHero(page, 1);
            });
            prevBtn.setMinWidth(u.d(40));
            u.pad(prevBtn, 10, 6);
            actions.addView(prevBtn, u.d(42), u.d(40));
            u.space(actions, 6);
            nextBtn = TvUi.tvButton(u, "›", 0, 0x9916161C, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 20, () -> {
                heroIndex = (heroIndex + 1) % featured.size();
                renderHero(page, 2);
            });
            nextBtn.setMinWidth(u.d(40));
            u.pad(nextBtn, 10, 6);
            actions.addView(nextBtn, u.d(42), u.d(40));
            u.space(actions, 10);
            TextView counter = u.label((heroIndex + 1) + " / " + featured.size(), 11, MUTED, true);
            actions.addView(counter, W, W);
        }
        info.addView(actions, W, W);
        u.layer(banner, info, M, W, Gravity.BOTTOM | Gravity.START);
        heroHost.addView(banner, M, M);

        if (focusTarget == 0) playBtn.requestFocus();
        else if (focusTarget == 1 && prevBtn != null) prevBtn.requestFocus();
        else if (focusTarget == 2 && nextBtn != null) nextBtn.requestFocus();

        if (extra == null && (item.title().isEmpty() || item.summary().isEmpty() || item.meta().isEmpty())) {
            String dKey = Viewing.key(item);
            pool.execute(() -> {
                try {
                    Detail d = service.details(item);
                    handler.post(() -> {
                        if (isDestroyed()) return;
                        heroDetailCache.put(dKey, d);
                        Page current = cache.get(cacheKey(selectedProvider, selectedSection));
                        if (current != null && !current.featured().isEmpty()
                            && heroIndex < current.featured().size()
                            && Viewing.key(current.featured().get(heroIndex)).equals(dKey)
                            && !heroHost.hasFocus()) {
                            renderHero(current, -1);
                        }
                    });
                } catch (Exception ignored) {}
            });
        }
    }

    private void renderShelves(Page page) {
        shelvesBox.removeAllViews();
        if (selectedSection == 0) {
            List<Viewing.Mark> cont = viewing.unfinished();
            if (!cont.isEmpty()) addContinueShelf(cont);
        }
        for (Row row : page.shelves()) {
            List<Item> items = new ArrayList<>();
            for (Item it : row.items()) {
                if (selectedSection != 0 || !viewing.hidden.contains(Viewing.key(it))) items.add(it);
            }
            if (!items.isEmpty()) addMediaShelf(row.title().isEmpty() ? "Explore" : row.title(), items);
        }
    }

    private void addContinueShelf(List<Viewing.Mark> marks) {
        TextView title = u.label("Continue watching", 16, WHITE, true);
        shelvesBox.addView(title, M, W);
        u.space(shelvesBox, 10);

        RecyclerView rv = horizontalList();
        rv.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return marks.size(); }
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                FrameLayout holder = new FrameLayout(TvMainActivity.this);
                TvUi.unclip(holder);
                holder.setLayoutParams(new RecyclerView.LayoutParams(u.d(232), W));
                u.pad(holder, 0, 6, 14, 10);

                LinearLayout card = u.stack(false);
                card.setTag("card");
                TvUi.unclip(card);
                FrameLayout media = new FrameLayout(TvMainActivity.this);
                ImageView art = TvUi.tvCover(u, 10);
                art.setTag("art");
                media.addView(art, u.d(218), u.d(122));

                ImageView playIcon = u.icon(R.drawable.ic_play, WHITE);
                playIcon.setBackground(u.roundStroke(0xAA000000, 0xCCFFFFFF, 1.4f, 22));
                u.pad(playIcon, 10, 10);
                u.layer(media, playIcon, u.d(38), u.d(38), Gravity.CENTER);

                FrameLayout stripBox = new FrameLayout(TvMainActivity.this);
                stripBox.setTag("strip");
                u.layer(media, stripBox, M, u.d(4), Gravity.BOTTOM);

                View ring = new View(TvMainActivity.this);
                ring.setTag("ring");
                media.addView(ring, u.d(218), u.d(122));

                card.addView(media, u.d(218), u.d(122));
                u.space(card, 6);
                TextView name = u.label("", 12, WHITE, true);
                name.setMaxLines(1);
                name.setTag("name");
                card.addView(name, u.d(218), W);
                TextView sub = u.label("", 10, MUTED, false);
                sub.setMaxLines(1);
                sub.setTag("sub");
                card.addView(sub, u.d(218), W);

                holder.addView(card, W, W);
                return new RecyclerView.ViewHolder(holder) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
                Viewing.Mark m = marks.get(pos);
                LinearLayout card = h.itemView.findViewWithTag("card");
                ImageView art = card.findViewWithTag("art");
                View ring = card.findViewWithTag("ring");
                FrameLayout stripBox = card.findViewWithTag("strip");
                TextView name = card.findViewWithTag("name");
                TextView sub = card.findViewWithTag("sub");
                TvUi.loadArtIfChanged(u, art, m.parent().art(), false);
                stripBox.removeAllViews();
                stripBox.addView(u.progressStrip(m.percent()), M, M);
                name.setText(m.media().title().isEmpty() ? m.parent().title() : m.media().title());
                sub.setText(m.remaining());
                TvUi.focusCard(u, card, ring, 1.07f, 10, WHITE, () -> startPlayback(m.media(), m.parent(), m.season()));
                card.setOnKeyListener((v, code, ev) -> {
                    if (ev.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_MENU) {
                        new AlertDialog.Builder(TvMainActivity.this)
                            .setTitle("Remove from Continue watching?")
                            .setPositiveButton("Remove", (d, i) -> {
                                viewing.removeSeries(m.parent());
                                lastViewingSig = viewingSignature();
                                Page p = cache.get(cacheKey(selectedProvider, selectedSection));
                                if (p != null) renderShelves(p);
                            })
                            .setNegativeButton("Cancel", null)
                            .show();
                        return true;
                    }
                    return false;
                });
            }
        });
        shelvesBox.addView(rv, M, W);
        u.space(shelvesBox, 18);
    }

    private void addMediaShelf(String heading, List<Item> items) {
        String lower = heading.toLowerCase(Locale.ROOT);
        boolean ranked = lower.contains("top 10") || lower.contains("top ten") || lower.contains("trending");
        boolean vertical = Catalog.isVerticalArt(items.get(0).art());
        int cardW = u.d(vertical ? 132 : 206);
        int cardH = u.d(vertical ? 196 : 116);

        TextView title = u.label(heading, 16, WHITE, true);
        shelvesBox.addView(title, M, W);
        u.space(shelvesBox, 6);

        RecyclerView rv = horizontalList();
        rv.setAdapter(new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return items.size(); }
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                FrameLayout slot = new FrameLayout(TvMainActivity.this);
                TvUi.unclip(slot);
                int slotW = cardW + u.d(ranked ? 44 : 12);
                slot.setLayoutParams(new RecyclerView.LayoutParams(slotW, W));
                u.pad(slot, 2, 10, 12, 12);

                LinearLayout rowBox = u.stack(true);
                rowBox.setGravity(Gravity.BOTTOM);
                TvUi.unclip(rowBox);

                TextView rank = u.label("", 44, 0xFF1A1A24, true);
                rank.setShadowLayer(4, 0, 0, 0xCCFFFFFF);
                rank.setTag("rank");
                rank.setVisibility(View.GONE);
                rowBox.addView(rank, W, W);

                LinearLayout card = u.stack(false);
                card.setTag("card");
                TvUi.unclip(card);
                FrameLayout imgBox = new FrameLayout(TvMainActivity.this);
                ImageView art = TvUi.tvCover(u, 9);
                art.setTag("art");
                imgBox.addView(art, cardW, cardH);

                View ring = new View(TvMainActivity.this);
                ring.setTag("ring");
                imgBox.addView(ring, cardW, cardH);

                card.addView(imgBox, cardW, cardH);
                u.space(card, 5);
                TextView name = u.label("", 11, WHITE, true);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                name.setTag("name");
                card.addView(name, cardW, W);

                rowBox.addView(card, W, W);
                slot.addView(rowBox, W, W);
                return new RecyclerView.ViewHolder(slot) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
                Item item = items.get(pos);
                TextView rank = h.itemView.findViewWithTag("rank");
                LinearLayout card = h.itemView.findViewWithTag("card");
                ImageView art = card.findViewWithTag("art");
                View ring = card.findViewWithTag("ring");
                TextView name = card.findViewWithTag("name");

                if (ranked && pos < 10) {
                    rank.setVisibility(View.VISIBLE);
                    rank.setText(String.valueOf(pos + 1));
                    u.pad(rank, 0, 0, 6, item.title().isEmpty() ? 2 : 14);
                } else {
                    rank.setVisibility(View.GONE);
                }
                TvUi.loadArtIfChanged(u, art, item.art(), false);
                name.setText(item.title());
                name.setVisibility(item.title().isEmpty() ? View.GONE : View.VISIBLE);
                TvUi.focusCard(u, card, ring, 1.07f, 9, WHITE, () -> TvUi.openDetails(TvMainActivity.this, item));
                card.setOnKeyListener((v, code, ev) -> {
                    if (ev.getAction() == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_MENU) {
                        showItemMenu(item);
                        return true;
                    }
                    return false;
                });
            }
        });
        shelvesBox.addView(rv, M, W);
        u.space(shelvesBox, 14);
    }

    private RecyclerView horizontalList() {
        RecyclerView rv = new RecyclerView(this);
        rv.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        rv.setItemAnimator(null);
        rv.setNestedScrollingEnabled(false);
        rv.setClipChildren(true);
        rv.setClipToPadding(false);
        u.pad(rv, 8, 10, 24, 12);
        return rv;
    }

    private void showItemMenu(Item item) {
        boolean liked = viewing.likes(item);
        String[] opts = {liked ? "Remove from My List" : "Add to My List", "Hide from Home"};
        new AlertDialog.Builder(this)
            .setTitle(item.title().isEmpty() ? "Options" : item.title())
            .setItems(opts, (d, idx) -> {
                if (idx == 0) {
                    viewing.feedback(item, true);
                    Toast.makeText(this, liked ? "Removed from My List" : "Saved to My List", Toast.LENGTH_SHORT).show();
                } else {
                    viewing.feedback(item, false);
                    lastViewingSig = viewingSignature();
                    Page p = cache.get(cacheKey(selectedProvider, selectedSection));
                    if (p != null) renderShelves(p);
                }
            }).show();
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
            .setTitle("Reset watch history?")
            .setMessage("Remove watch progress, My List likes, and hidden titles from this Fire Stick / TV?")
            .setPositiveButton("Reset", (d, i) -> {
                viewing.clear();
                lastViewingSig = viewingSignature();
                Page p = cache.get(cacheKey(selectedProvider, selectedSection));
                if (p != null) renderShelves(p);
                Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show();
            })
            .setNegativeButton("Cancel", null)
            .show();
    }

    private void startPlayback(Item item) {
        startPlayback(item, item, Collections.emptyList());
    }

    private void startPlayback(Item item, Item parent, List<Item> season) {
        if (openingStream) return;
        openingStream = true;
        loadingText.setText("Starting stream…");
        loadingOverlay.setVisibility(View.VISIBLE);
        pool.execute(() -> {
            try {
                Video video = service.video(item);
                handler.post(() -> {
                    openingStream = false;
                    loadingOverlay.setVisibility(View.GONE);
                    if (isDestroyed()) return;
                    TvPlayerActivity.next = new Playback(video, item, parent, season, service);
                    startActivity(new Intent(this, TvPlayerActivity.class));
                });
            } catch (Exception ex) {
                handler.post(() -> {
                    openingStream = false;
                    loadingOverlay.setVisibility(View.GONE);
                    if (isDestroyed()) return;
                    new AlertDialog.Builder(this)
                        .setTitle("Playback unavailable")
                        .setMessage(ex instanceof Service.Notice ? ex.getMessage() : "Check your connection and try again.")
                        .setPositiveButton("Retry", (d, i) -> startPlayback(item, parent, season))
                        .setNegativeButton("Close", null)
                        .show();
                });
            }
        });
    }

    @Override public void onBackPressed() {
        if (!rail.hasFocus() && !railButtons.isEmpty()) {
            railButtons.get(Math.min(1 + selectedSection, railButtons.size() - 1)).requestFocus();
            return;
        }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        if (u != null) u.close();
        super.onDestroy();
    }
}
