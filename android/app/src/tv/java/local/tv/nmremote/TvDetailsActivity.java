package local.tv.nmremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import java.util.concurrent.*;
import static local.tv.nmremote.Catalog.*;
import static local.tv.nmremote.Ui.*;

public final class TvDetailsActivity extends Activity {
    private Ui u;
    private Viewing viewing;
    private final Service service = TvUi.service();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    private Item initialItem;
    private Detail detail;
    private int selectedSeason = 0;
    private final Map<Integer, List<Item>> seasonCache = new HashMap<>();
    private final List<Item> displayedEpisodes = new ArrayList<>();
    private boolean loadingEpisodes = false;
    private boolean openingStream = false;
    private int activeTab = 0;

    private FrameLayout root;
    private ScrollView scroll;
    private FrameLayout contentHost;
    private FrameLayout loadingOverlay;
    private TextView epCountLabel;
    private ProgressBar epSpin;
    private TextView epErrorLabel;
    private LinearLayout seasonRow;
    private LinearLayout tabRow;
    private RecyclerView episodeList;
    private RecyclerView suggestList;
    private RecyclerView.Adapter<RecyclerView.ViewHolder> episodeAdapter;
    private TextView likeBtn;
    private TextView playBtn;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        initialItem = TvUi.getItem(getIntent());
        if (initialItem == null) { finish(); return; }
        u = new Ui(this);
        viewing = new Viewing(this);
        TvUi.immersive(this);

        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        root.setClipChildren(true);
        root.setClipToPadding(true);

        scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.setClipChildren(true);
        scroll.setClipToPadding(true);

        contentHost = new FrameLayout(this);
        contentHost.setClipChildren(true);
        contentHost.setClipToPadding(false);
        scroll.addView(contentHost, M, W);
        root.addView(scroll, M, M);

        buildLoadingOverlay();
        root.addView(loadingOverlay, M, M);

        setContentView(root);
        showSpinner();
        loadDetails();
    }

    @Override protected void onResume() {
        super.onResume();
        TvUi.immersive(this);
        viewing = new Viewing(this);
        if (detail != null) {
            updatePlayLabel();
            if (episodeAdapter != null) episodeAdapter.notifyDataSetChanged();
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
        card.addView(u.label("Starting stream…", 14, WHITE, true), W, W);
        u.layer(loadingOverlay, card, W, W, Gravity.CENTER);
    }

    private void showSpinner() {
        contentHost.removeAllViews();
        FrameLayout box = new FrameLayout(this);
        ProgressBar spin = new ProgressBar(this);
        spin.getIndeterminateDrawable().setTint(HOT);
        u.layer(box, spin, u.d(44), u.d(44), Gravity.CENTER);
        contentHost.addView(box, M, u.d(420));
    }

    private void loadDetails() {
        pool.execute(() -> {
            try {
                Detail loaded = service.details(initialItem);
                handler.post(() -> {
                    if (isDestroyed()) return;
                    detail = loaded;
                    selectedSeason = loaded.selected();
                    boolean isSeries = !loaded.episodes().isEmpty() || !loaded.seasons().isEmpty();
                    activeTab = isSeries ? 0 : 1;
                    if (!loaded.episodes().isEmpty()) {
                        seasonCache.put(loaded.selected(), new ArrayList<>(loaded.episodes()));
                    }
                    render();
                    if (loaded.episodePage().hasMore()) {
                        Item season = loaded.seasons().size() > loaded.selected()
                            ? loaded.seasons().get(loaded.selected()) : loaded.item();
                        fetchAllPages(season, loaded.selected(), loaded.epPoster(), loaded.episodePage());
                    }
                });
            } catch (Exception ex) {
                handler.post(() -> {
                    if (isDestroyed()) return;
                    showError(ex instanceof Service.Notice ? ex.getMessage() : "Couldn’t load details.");
                });
            }
        });
    }

    private void showError(String msg) {
        contentHost.removeAllViews();
        LinearLayout box = u.stack(false);
        box.setGravity(Gravity.CENTER);
        u.pad(box, 36, 48);
        TextView txt = u.label(msg, 15, DIM, false);
        txt.setGravity(Gravity.CENTER);
        box.addView(txt, W, W);
        u.space(box, 18);
        LinearLayout btns = u.stack(true);
        TextView retry = TvUi.tvButton(u, "Try again", R.drawable.ic_replay, WHITE, WHITE, BLACK,
            HOT, WHITE, WHITE, 8, () -> { showSpinner(); loadDetails(); });
        btns.addView(retry, W, W);
        u.space(btns, 12);
        TextView back = TvUi.tvButton(u, "Back", R.drawable.ic_back, PLATE, LINE, WHITE,
            WHITE, HOT, BLACK, 8, this::finish);
        btns.addView(back, W, W);
        box.addView(btns, W, W);
        contentHost.addView(box, M, u.d(420));
        retry.requestFocus();
    }

    private void render() {
        contentHost.removeAllViews();
        Item info = detail.item();
        boolean isSeries = !detail.episodes().isEmpty() || !detail.seasons().isEmpty();

        LinearLayout page = u.stack(false);
        page.setClipChildren(true);
        page.setClipToPadding(false);

        FrameLayout hero = new FrameLayout(this);
        hero.setClipChildren(true);
        ImageView art = TvUi.tvCover(u, 0);
        art.setBackground(null);
        hero.addView(art, M, M);
        TvUi.loadArtIfChanged(u, art, info.art().isEmpty() ? initialItem.art() : info.art(), true);
        hero.addView(TvUi.scrimLeft(u), M, M);
        hero.addView(TvUi.scrimBottom(u), M, M);

        LinearLayout metaCol = u.stack(false);
        TvUi.unclip(metaCol);
        u.pad(metaCol, 36, 22, 36, 18);

        LinearLayout topRow = u.stack(true);
        TextView backBtn = TvUi.tvButton(u, "Back", R.drawable.ic_back, 0xCC16161C, 0x33FFFFFF, WHITE,
            WHITE, HOT, BLACK, 20, this::finish);
        u.pad(backBtn, 12, 6);
        topRow.addView(backBtn, W, u.d(36));
        u.space(topRow, 12);
        topRow.addView(TvUi.providerPill(u, info.provider()), W, W);
        if (!detail.rating().isEmpty()) {
            u.space(topRow, 8);
            topRow.addView(u.badge("★ " + detail.rating(), 0xEE1E1A0E, GOLD), W, W);
        }
        if (!info.meta().isEmpty()) {
            u.space(topRow, 10);
            topRow.addView(u.label(info.meta(), 12, DIM, true), W, W);
        }
        metaCol.addView(topRow, W, W);
        u.space(metaCol, 14);

        String shownTitle = info.title().isEmpty()
            ? (initialItem.title().isEmpty() ? "Title details" : initialItem.title()) : info.title();
        TextView titleView = u.label(shownTitle, 30, WHITE, true);
        titleView.setMaxLines(2);
        titleView.setShadowLayer(12, 0, 3, 0xCC000000);
        metaCol.addView(titleView, u.d(620), W);

        if (!detail.languages().isEmpty()) {
            u.space(metaCol, 10);
            LinearLayout langs = u.stack(true);
            ImageView wave = u.icon(R.drawable.ic_audio, PINK);
            langs.addView(wave, u.d(15), u.d(15));
            u.space(langs, 6);
            langs.addView(u.label("Audio:", 11, DIM, true), W, W);
            u.space(langs, 8);
            int maxLangs = Math.min(detail.languages().size(), 7);
            for (int i = 0; i < maxLangs; i++) {
                langs.addView(u.badge(detail.languages().get(i), 0xCC1C1C26, WHITE), W, W);
                u.space(langs, 6);
            }
            if (detail.languages().size() > maxLangs) {
                langs.addView(u.label("+" + (detail.languages().size() - maxLangs) + " more", 11, MUTED, true), W, W);
            }
            metaCol.addView(langs, W, W);
        }

        if (!info.summary().isEmpty()) {
            u.space(metaCol, 10);
            TextView synopsis = u.label(info.summary(), 13, DIM, false);
            synopsis.setMaxLines(3);
            synopsis.setLineSpacing(u.d(2), 1f);
            synopsis.setFocusable(true);
            synopsis.setBackground(null);
            synopsis.setOnFocusChangeListener((v, hf) -> synopsis.setTextColor(hf ? WHITE : DIM));
            synopsis.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle(shownTitle).setMessage(info.summary()).setPositiveButton("Close", null).show());
            metaCol.addView(synopsis, u.d(600), W);
        }

        if (!detail.genres().isEmpty() || !detail.cast().isEmpty() || !detail.director().isEmpty()) {
            u.space(metaCol, 8);
            StringBuilder extra = new StringBuilder();
            if (!detail.genres().isEmpty()) extra.append("Genres: ").append(detail.genres());
            if (!detail.cast().isEmpty()) {
                if (extra.length() > 0) extra.append("   ·   ");
                extra.append("Cast: ").append(detail.cast());
            }
            if (!detail.director().isEmpty()) {
                if (extra.length() > 0) extra.append("   ·   ");
                extra.append("Director: ").append(detail.director());
            }
            TextView credits = u.label(extra.toString(), 11, MUTED, false);
            credits.setMaxLines(2);
            metaCol.addView(credits, u.d(620), W);
        }

        u.space(metaCol, 16);
        LinearLayout actions = u.stack(true);
        TvUi.unclip(actions);

        playBtn = TvUi.tvButton(u, "Play", R.drawable.ic_play,
            WHITE, WHITE, BLACK, WHITE, HOT, BLACK, 8, this::onPlayPrimary);
        actions.addView(playBtn, W, W);
        u.space(actions, 12);

        boolean liked = viewing.likes(info);
        likeBtn = TvUi.tvButton(u, liked ? "Liked" : "My List",
            liked ? R.drawable.ic_heart_filled : R.drawable.ic_heart,
            0xCC1C1C24, 0x44FFFFFF, WHITE, WHITE, HOT, BLACK, 8, () -> {
                viewing.feedback(info, true);
                updateLikeButton();
            });
        actions.addView(likeBtn, W, W);
        if (isSeries) {
            u.space(actions, 12);
            actions.addView(u.badge(detail.seasons().size() + (detail.seasons().size() == 1 ? " SEASON" : " SEASONS"),
                0x9916161C, DIM), W, W);
        }
        if (!detail.languages().isEmpty()) {
            u.space(actions, 8);
            actions.addView(u.badge(detail.languages().size() + (detail.languages().size() == 1 ? " AUDIO" : " DUBS"),
                0x9916161C, DIM), W, W);
        }
        metaCol.addView(actions, W, W);
        u.layer(hero, metaCol, M, W, Gravity.BOTTOM | Gravity.START);
        page.addView(hero, M, u.d(330));

        LinearLayout body = u.stack(false);
        body.setClipChildren(true);
        body.setClipToPadding(false);
        u.pad(body, 36, 8, 36, 40);

        if (isSeries || !detail.suggestions().isEmpty()) {
            tabRow = u.stack(true);
            TvUi.unclip(tabRow);
            renderTabs(isSeries);
            body.addView(tabRow, M, W);
            u.space(body, 14);
        }

        if (isSeries) {
            seasonRow = u.stack(true);
            TvUi.unclip(seasonRow);
            android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
            hsv.setHorizontalScrollBarEnabled(false);
            hsv.setClipChildren(true);
            hsv.setClipToPadding(false);
            u.pad(hsv, 4, 6, 16, 6);
            hsv.addView(seasonRow, W, W);
            body.addView(hsv, M, W);
            u.space(body, 12);

            LinearLayout statusRow = u.stack(true);
            epCountLabel = u.label("", 12, MUTED, true);
            statusRow.addView(epCountLabel, W, W);
            u.space(statusRow, 10);
            epSpin = new ProgressBar(this);
            epSpin.getIndeterminateDrawable().setTint(HOT);
            epSpin.setVisibility(View.GONE);
            statusRow.addView(epSpin, u.d(18), u.d(18));
            body.addView(statusRow, M, W);

            epErrorLabel = u.label("", 12, PINK, false);
            epErrorLabel.setVisibility(View.GONE);
            body.addView(epErrorLabel, M, W);
            u.space(body, 8);

            episodeList = new RecyclerView(this);
            episodeList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.VERTICAL, false));
            episodeList.setNestedScrollingEnabled(false);
            episodeList.setItemAnimator(null);
            episodeList.setClipChildren(true);
            episodeList.setClipToPadding(false);
            u.pad(episodeList, 8, 8, 8, 12);
            episodeAdapter = buildEpisodeAdapter();
            episodeList.setAdapter(episodeAdapter);
            body.addView(episodeList, M, W);
        }

        if (!detail.suggestions().isEmpty()) {
            suggestList = new RecyclerView(this);
            suggestList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
            suggestList.setNestedScrollingEnabled(false);
            suggestList.setItemAnimator(null);
            suggestList.setClipChildren(true);
            suggestList.setClipToPadding(false);
            u.pad(suggestList, 8, 12, 24, 14);
            suggestList.setAdapter(buildSuggestionsAdapter(detail.suggestions()));
            body.addView(suggestList, M, W);
        }

        page.addView(body, M, W);
        contentHost.addView(page, M, W);

        updatePlayLabel();
        if (isSeries) {
            renderSeasons();
            refreshDisplayedEpisodes();
        }
        applyTabVisibility();
        playBtn.requestFocus();
    }

    private void updateLikeButton() {
        if (likeBtn == null || detail == null) return;
        boolean liked = viewing.likes(detail.item());
        likeBtn.setText(liked ? "Liked" : "My List");
        android.graphics.drawable.Drawable dr = getDrawable(liked ? R.drawable.ic_heart_filled : R.drawable.ic_heart).mutate();
        dr.setTint(likeBtn.hasFocus() ? BLACK : WHITE);
        dr.setBounds(0, 0, u.d(18), u.d(18));
        likeBtn.setCompoundDrawables(dr, null, null, null);
    }

    private void updatePlayLabel() {
        if (playBtn == null || detail == null) return;
        boolean isSeries = !detail.episodes().isEmpty() || !detail.seasons().isEmpty();
        if (!isSeries) {
            Viewing.Mark m = viewing.progress(detail.item());
            playBtn.setText(m != null ? "Resume  ·  " + Playback.time(m.position()) : "Play");
        } else {
            Viewing.Mark latest = findLatestUnfinished(detail.item());
            if (latest != null) {
                playBtn.setText("Resume  ·  " + (latest.media().title().isEmpty() ? "Episode" : latest.media().title()));
            } else {
                playBtn.setText("Play Episode 1");
            }
        }
    }

    private Viewing.Mark findLatestUnfinished(Item parent) {
        String pKey = Viewing.key(parent);
        for (Viewing.Mark m : viewing.recent) {
            if (!m.finished() && Viewing.key(m.parent()).equals(pKey)) return m;
        }
        return null;
    }

    private void onPlayPrimary() {
        if (detail == null) return;
        boolean isSeries = !detail.episodes().isEmpty() || !detail.seasons().isEmpty();
        if (!isSeries) {
            startPlayback(detail.item(), detail.item(), Collections.emptyList());
            return;
        }
        Viewing.Mark latest = findLatestUnfinished(detail.item());
        List<Item> season = new ArrayList<>(displayedEpisodes);
        if (latest != null) {
            startPlayback(latest.media(), detail.item(), season);
        } else if (!season.isEmpty()) {
            startPlayback(season.get(0), detail.item(), season);
        }
    }

    private void renderTabs(boolean isSeries) {
        tabRow.removeAllViews();
        if (isSeries) {
            TextView epTab = TvUi.tvButton(u, "Episodes", R.drawable.ic_list,
                activeTab == 0 ? HOT : PLATE, activeTab == 0 ? HOT : LINE, WHITE,
                WHITE, HOT, BLACK, 8, () -> { activeTab = 0; renderTabs(true); applyTabVisibility(); });
            tabRow.addView(epTab, W, W);
            u.space(tabRow, 10);
        }
        if (!detail.suggestions().isEmpty()) {
            TextView moreTab = TvUi.tvButton(u, "More Like This", R.drawable.ic_star,
                (activeTab == 1 || !isSeries) ? HOT : PLATE,
                (activeTab == 1 || !isSeries) ? HOT : LINE, WHITE,
                WHITE, HOT, BLACK, 8, () -> { activeTab = 1; renderTabs(isSeries); applyTabVisibility(); });
            tabRow.addView(moreTab, W, W);
        }
    }

    private void applyTabVisibility() {
        boolean showEps = detail != null && (!detail.episodes().isEmpty() || !detail.seasons().isEmpty()) && activeTab == 0;
        if (seasonRow != null) ((View) seasonRow.getParent()).setVisibility(showEps ? View.VISIBLE : View.GONE);
        if (epCountLabel != null) ((View) epCountLabel.getParent()).setVisibility(showEps ? View.VISIBLE : View.GONE);
        if (epErrorLabel != null && !showEps) epErrorLabel.setVisibility(View.GONE);
        if (episodeList != null) episodeList.setVisibility(showEps ? View.VISIBLE : View.GONE);
        if (suggestList != null) suggestList.setVisibility(showEps ? View.GONE : View.VISIBLE);
    }

    private void renderSeasons() {
        if (seasonRow == null) return;
        seasonRow.removeAllViews();
        List<Item> seasons = detail.seasons();
        for (int i = 0; i < seasons.size(); i++) {
            final int idx = i;
            Item s = seasons.get(i);
            String label = (s.title().isEmpty() || s.title().matches("\\d+"))
                ? "Season " + (s.title().isEmpty() ? (i + 1) : s.title()) : s.title();
            boolean active = idx == selectedSeason;
            TextView pill = TvUi.tvButton(u, label, 0,
                active ? WHITE : PLATE, active ? WHITE : LINE, active ? BLACK : WHITE,
                WHITE, HOT, BLACK, 20, () -> {
                    selectedSeason = idx;
                    renderSeasons();
                    loadSeason(idx);
                });
            seasonRow.addView(pill, W, W);
            u.space(seasonRow, 8);
        }
    }

    private void loadSeason(int index) {
        if (epErrorLabel != null) epErrorLabel.setVisibility(View.GONE);
        List<Item> cached = seasonCache.get(index);
        if (cached != null && !cached.isEmpty()) {
            refreshDisplayedEpisodes();
            if (index == detail.selected() && detail.episodePage().hasMore() && cached.size() <= detail.episodes().size()) {
                fetchAllPages(detail.seasons().get(index), index, detail.epPoster(), detail.episodePage());
            }
            return;
        }
        if (index < 0 || index >= detail.seasons().size()) return;
        refreshDisplayedEpisodes();
        fetchAllPages(detail.seasons().get(index), index, detail.epPoster(), EpisodePage.EMPTY);
    }

    private void fetchAllPages(Item season, int index, String epPoster, EpisodePage initial) {
        loadingEpisodes = true;
        refreshEpisodeStatus();
        pool.execute(() -> {
            try {
                List<Item> full = service.allEpisodes(season, epPoster, initial);
                handler.post(() -> {
                    loadingEpisodes = false;
                    if (isDestroyed()) return;
                    if (!full.isEmpty()) {
                        seasonCache.put(index, full);
                        if (selectedSeason == index) refreshDisplayedEpisodes();
                    } else if (selectedSeason == index && epErrorLabel != null) {
                        epErrorLabel.setText("No episodes available.");
                        epErrorLabel.setVisibility(View.VISIBLE);
                    }
                    refreshEpisodeStatus();
                });
            } catch (Exception ex) {
                handler.post(() -> {
                    loadingEpisodes = false;
                    if (isDestroyed()) return;
                    if (initial.episodes().isEmpty() && selectedSeason == index && epErrorLabel != null) {
                        epErrorLabel.setText(ex instanceof Service.Notice ? ex.getMessage() : "Couldn’t load episodes.");
                        epErrorLabel.setVisibility(View.VISIBLE);
                    }
                    refreshEpisodeStatus();
                });
            }
        });
    }

    private void refreshDisplayedEpisodes() {
        displayedEpisodes.clear();
        List<Item> cached = seasonCache.get(selectedSeason);
        if (cached != null) displayedEpisodes.addAll(cached);
        else if (detail != null && selectedSeason == detail.selected()) displayedEpisodes.addAll(detail.episodes());
        if (episodeAdapter != null) episodeAdapter.notifyDataSetChanged();
        refreshEpisodeStatus();
    }

    private void refreshEpisodeStatus() {
        if (epCountLabel == null || epSpin == null) return;
        int n = displayedEpisodes.size();
        if (n == 0 && loadingEpisodes) {
            epCountLabel.setText("Loading episodes…");
        } else {
            epCountLabel.setText(n + (n == 1 ? " episode" : " episodes") + (loadingEpisodes ? "  ·  loading more…" : ""));
        }
        epSpin.setVisibility(loadingEpisodes ? View.VISIBLE : View.GONE);
    }

    private RecyclerView.Adapter<RecyclerView.ViewHolder> buildEpisodeAdapter() {
        return new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return displayedEpisodes.size(); }
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                FrameLayout outer = new FrameLayout(TvDetailsActivity.this);
                TvUi.unclip(outer);
                outer.setLayoutParams(new RecyclerView.LayoutParams(M, W));
                u.pad(outer, 0, 4, 0, 6);

                FrameLayout cardFrame = new FrameLayout(TvDetailsActivity.this);
                cardFrame.setBackground(u.roundStroke(SURFACE, 0x1AFFFFFF, 0.9f, 12));
                TvUi.unclip(cardFrame);

                LinearLayout row = u.stack(true);
                u.pad(row, 12, 12, 16, 12);

                FrameLayout thumbBox = new FrameLayout(TvDetailsActivity.this);
                ImageView art = TvUi.tvCover(u, 8);
                art.setTag("art");
                thumbBox.addView(art, u.d(164), u.d(92));
                ImageView playIc = u.icon(R.drawable.ic_play, WHITE);
                playIc.setBackground(u.roundStroke(0xAA000000, 0xCCFFFFFF, 1.2f, 18));
                u.pad(playIc, 8, 8);
                u.layer(thumbBox, playIc, u.d(32), u.d(32), Gravity.CENTER);
                FrameLayout stripBox = new FrameLayout(TvDetailsActivity.this);
                stripBox.setTag("strip");
                u.layer(thumbBox, stripBox, M, u.d(3), Gravity.BOTTOM);
                row.addView(thumbBox, u.d(164), u.d(92));
                u.space(row, 16);

                LinearLayout textCol = u.stack(false);
                TextView title = u.label("", 14, WHITE, true);
                title.setMaxLines(1);
                title.setTag("title");
                textCol.addView(title, M, W);
                u.space(textCol, 3);
                TextView meta = u.label("", 11, MUTED, true);
                meta.setMaxLines(1);
                meta.setTag("meta");
                textCol.addView(meta, M, W);
                u.space(textCol, 5);
                TextView desc = u.label("", 12, DIM, false);
                desc.setMaxLines(2);
                desc.setEllipsize(TextUtils.TruncateAt.END);
                desc.setTag("desc");
                textCol.addView(desc, M, W);
                row.addView(textCol, new LinearLayout.LayoutParams(0, W, 1));

                cardFrame.addView(row, M, W);
                cardFrame.setTag("card");
                View ring = new View(TvDetailsActivity.this);
                ring.setTag("ring");
                cardFrame.addView(ring, M, M);

                outer.addView(cardFrame, M, W);
                return new RecyclerView.ViewHolder(outer) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
                Item ep = displayedEpisodes.get(pos);
                FrameLayout cardFrame = h.itemView.findViewWithTag("card");
                ImageView art = cardFrame.findViewWithTag("art");
                FrameLayout stripBox = cardFrame.findViewWithTag("strip");
                TextView title = cardFrame.findViewWithTag("title");
                TextView meta = cardFrame.findViewWithTag("meta");
                TextView desc = cardFrame.findViewWithTag("desc");
                View ring = cardFrame.findViewWithTag("ring");

                TvUi.loadArtIfChanged(u, art, ep.art().isEmpty() ? detail.item().art() : ep.art(), false);
                Viewing.Mark mark = viewing.progress(ep);
                stripBox.removeAllViews();
                if (mark != null) stripBox.addView(u.progressStrip(mark.percent()), M, M);

                title.setText(ep.title().isEmpty() ? "Episode " + (pos + 1) : (pos + 1) + ". " + ep.title());
                String mLine = ep.meta();
                if (mark != null) {
                    mLine = (mLine.isEmpty() ? "" : mLine + "  ·  ") + "Resume at " + Playback.time(mark.position());
                }
                meta.setText(mLine);
                meta.setVisibility(mLine.isEmpty() ? View.GONE : View.VISIBLE);
                desc.setText(ep.summary());
                desc.setVisibility(ep.summary().isEmpty() ? View.GONE : View.VISIBLE);

                TvUi.focusCard(u, cardFrame, ring, 1.02f, 12, HOT,
                    () -> startPlayback(ep, detail.item(), new ArrayList<>(displayedEpisodes)));
            }
        };
    }

    private RecyclerView.Adapter<RecyclerView.ViewHolder> buildSuggestionsAdapter(List<Item> items) {
        return new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return items.size(); }
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                FrameLayout slot = new FrameLayout(TvDetailsActivity.this);
                TvUi.unclip(slot);
                boolean vertical = Catalog.isVerticalArt(items.get(0).art());
                int cw = u.d(vertical ? 132 : 206);
                int ch = u.d(vertical ? 196 : 116);
                slot.setLayoutParams(new RecyclerView.LayoutParams(cw + u.d(14), W));
                u.pad(slot, 0, 8, 14, 12);

                LinearLayout card = u.stack(false);
                card.setTag("card");
                TvUi.unclip(card);
                FrameLayout box = new FrameLayout(TvDetailsActivity.this);
                ImageView art = TvUi.tvCover(u, 9);
                art.setTag("art");
                box.addView(art, cw, ch);
                View ring = new View(TvDetailsActivity.this);
                ring.setTag("ring");
                box.addView(ring, cw, ch);
                card.addView(box, cw, ch);
                u.space(card, 5);
                TextView name = u.label("", 11, WHITE, true);
                name.setMaxLines(1);
                name.setTag("name");
                card.addView(name, cw, W);
                slot.addView(card, W, W);
                return new RecyclerView.ViewHolder(slot) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
                Item sug = items.get(pos);
                LinearLayout card = h.itemView.findViewWithTag("card");
                ImageView art = card.findViewWithTag("art");
                View ring = card.findViewWithTag("ring");
                TextView name = card.findViewWithTag("name");
                TvUi.loadArtIfChanged(u, art, sug.art(), false);
                name.setText(sug.title());
                name.setVisibility(sug.title().isEmpty() ? View.GONE : View.VISIBLE);
                TvUi.focusCard(u, card, ring, 1.07f, 9, WHITE, () -> TvUi.openDetails(TvDetailsActivity.this, sug));
            }
        };
    }

    private void startPlayback(Item target, Item parent, List<Item> season) {
        if (openingStream) return;
        openingStream = true;
        loadingOverlay.setVisibility(View.VISIBLE);
        pool.execute(() -> {
            try {
                Video video = service.video(target);
                handler.post(() -> {
                    openingStream = false;
                    loadingOverlay.setVisibility(View.GONE);
                    if (isDestroyed()) return;
                    TvPlayerActivity.next = new Playback(video, target, parent, season, service);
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
                        .setPositiveButton("Retry", (d, i) -> startPlayback(target, parent, season))
                        .setNegativeButton("Close", null)
                        .show();
                });
            }
        });
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        if (u != null) u.close();
        super.onDestroy();
    }
}
