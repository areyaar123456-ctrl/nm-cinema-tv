package local.tv.nmremote;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import java.util.*;
import java.util.concurrent.*;
import static local.tv.nmremote.Catalog.*;
import static local.tv.nmremote.Ui.*;

public final class TvSearchActivity extends Activity {
    private static final String[] QUICK = {"Attack on Titan", "Stranger Things", "The Boys", "Breaking Bad", "One Piece", "Loki"};

    private Ui u;
    private final Service service = TvUi.service();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);

    private List<Integer> providers = new ArrayList<>(Arrays.asList(0, 1, 2));
    private final Map<Integer, List<Item>> feeds = new HashMap<>();
    private final List<Item> merged = new ArrayList<>();
    private int filterProvider = -1;
    private int searchSeq = 0;
    private boolean searching = false;
    private int failedCount = 0;

    private EditText input;
    private LinearLayout filterRow;
    private LinearLayout quickRow;
    private TextView statusLabel;
    private ProgressBar spin;
    private RecyclerView grid;
    private RecyclerView.Adapter<RecyclerView.ViewHolder> adapter;
    private Runnable pendingDebounce;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        u = new Ui(this);
        TvUi.immersive(this);

        LinearLayout root = u.stack(false);
        root.setBackgroundColor(BG);
        u.pad(root, 32, 22, 32, 16);
        root.setClipChildren(true);
        root.setClipToPadding(true);

        LinearLayout top = u.stack(true);
        TvUi.unclip(top);
        TextView back = TvUi.tvButton(u, "Back", R.drawable.ic_back, PLATE, LINE, WHITE,
            WHITE, HOT, BLACK, 20, this::finish);
        top.addView(back, W, u.d(44));
        u.space(top, 14);

        LinearLayout fieldBox = u.stack(true);
        fieldBox.setBackground(u.roundStroke(PLATE, LINE, 1.3f, 12));
        u.pad(fieldBox, 16, 4, 12, 4);
        ImageView mag = u.icon(R.drawable.ic_search, MUTED);
        fieldBox.addView(mag, u.d(20), u.d(20));
        u.space(fieldBox, 12);
        input = new EditText(this);
        input.setHint("Search Netflix, Prime & Disney+  (supports Fire TV voice mic)");
        input.setHintTextColor(MUTED);
        input.setTextColor(WHITE);
        input.setTextSize(15);
        input.setTypeface(u.body);
        input.setSingleLine(true);
        input.setBackground(null);
        input.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        input.setOnFocusChangeListener((v, hf) -> fieldBox.setBackground(
            u.roundStroke(PLATE, hf ? HOT : LINE, hf ? 2.2f : 1.3f, 12)));
        input.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                u.keyboard(input, false);
                runSearch(input.getText().toString().trim());
                return true;
            }
            return false;
        });
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (pendingDebounce != null) handler.removeCallbacks(pendingDebounce);
                String q = s.toString().trim();
                if (q.isEmpty()) {
                    searchSeq++;
                    feeds.clear();
                    merged.clear();
                    searching = false;
                    failedCount = 0;
                    renderFilters();
                    updateStatus();
                    adapter.notifyDataSetChanged();
                    quickRow.setVisibility(View.VISIBLE);
                    return;
                }
                pendingDebounce = () -> runSearch(q);
                handler.postDelayed(pendingDebounce, 420);
            }
        });
        fieldBox.addView(input, new LinearLayout.LayoutParams(0, u.d(44), 1));

        TextView clear = TvUi.tvButton(u, "Clear", 0, 0x00000000, 0x00000000, MUTED,
            WHITE, HOT, BLACK, 8, () -> input.setText(""));
        u.pad(clear, 10, 4);
        clear.setMinHeight(u.d(34));
        fieldBox.addView(clear, W, u.d(34));
        top.addView(fieldBox, new LinearLayout.LayoutParams(0, u.d(52), 1));
        root.addView(top, M, W);
        u.space(root, 14);

        filterRow = u.stack(true);
        TvUi.unclip(filterRow);
        root.addView(filterRow, M, W);
        u.space(root, 12);

        quickRow = u.stack(true);
        TvUi.unclip(quickRow);
        TextView qLbl = u.label("Popular:", 12, MUTED, true);
        quickRow.addView(qLbl, W, W);
        u.space(quickRow, 10);
        for (String term : QUICK) {
            TextView pill = TvUi.tvButton(u, term, 0, SURFACE, LINE, DIM,
                WHITE, HOT, BLACK, 18, () -> {
                    input.setText(term);
                    input.setSelection(term.length());
                    runSearch(term);
                });
            u.pad(pill, 12, 6);
            pill.setMinHeight(u.d(34));
            quickRow.addView(pill, W, W);
            u.space(quickRow, 8);
        }
        root.addView(quickRow, M, W);
        u.space(root, 10);

        LinearLayout statusRow = u.stack(true);
        statusLabel = u.label("Search across Netflix, Prime Video & Disney+", 12, MUTED, true);
        statusRow.addView(statusLabel, W, W);
        u.space(statusRow, 10);
        spin = new ProgressBar(this);
        spin.getIndeterminateDrawable().setTint(HOT);
        spin.setVisibility(View.GONE);
        statusRow.addView(spin, u.d(18), u.d(18));
        root.addView(statusRow, M, W);
        u.space(root, 10);

        grid = new RecyclerView(this);
        grid.setLayoutManager(new GridLayoutManager(this, 4));
        grid.setItemAnimator(null);
        grid.setClipChildren(true);
        grid.setClipToPadding(false);
        u.pad(grid, 10, 12, 10, 24);
        adapter = buildAdapter();
        grid.setAdapter(adapter);
        root.addView(grid, new LinearLayout.LayoutParams(M, 0, 1));

        setContentView(root);
        renderFilters();
        discoverProviders();
        input.requestFocus();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) TvUi.immersive(this);
    }

    private void discoverProviders() {
        pool.execute(() -> {
            try {
                List<Integer> found = service.providers();
                handler.post(() -> {
                    if (isDestroyed() || found.isEmpty() || found.equals(providers)) return;
                    providers = found;
                    renderFilters();
                });
            } catch (Exception ignored) {}
        });
    }

    private void renderFilters() {
        filterRow.removeAllViews();
        int total = 0;
        for (List<Item> list : feeds.values()) total += list.size();
        String allTxt = total > 0 ? "All (" + total + ")" : "All";
        TextView allBtn = TvUi.tvButton(u, allTxt, 0,
            filterProvider == -1 ? WHITE : PLATE, filterProvider == -1 ? WHITE : LINE,
            filterProvider == -1 ? BLACK : WHITE, WHITE, HOT, BLACK, 18, () -> {
                filterProvider = -1;
                renderFilters();
                applyMerge();
            });
        u.pad(allBtn, 14, 6);
        allBtn.setMinHeight(u.d(34));
        filterRow.addView(allBtn, W, W);
        u.space(filterRow, 8);

        for (int p : providers) {
            final int providerId = p;
            int cnt = feeds.containsKey(p) ? feeds.get(p).size() : 0;
            String label = SHORT_NAMES[Math.max(0, Math.min(SHORT_NAMES.length - 1, p))];
            if (cnt > 0) label += " (" + cnt + ")";
            boolean active = filterProvider == p;
            TextView chip = TvUi.tvButton(u, label, 0,
                active ? WHITE : PLATE, active ? WHITE : LINE, active ? BLACK : WHITE,
                WHITE, HOT, BLACK, 18, () -> {
                    filterProvider = providerId;
                    renderFilters();
                    applyMerge();
                });
            u.pad(chip, 14, 6);
            chip.setMinHeight(u.d(34));
            filterRow.addView(chip, W, W);
            u.space(filterRow, 8);
        }
    }

    private void runSearch(String query) {
        if (query.isEmpty()) return;
        quickRow.setVisibility(View.GONE);
        final int seq = ++searchSeq;
        searching = true;
        failedCount = 0;
        updateStatus();

        final Map<Integer, List<Item>> nextFeeds = Collections.synchronizedMap(new HashMap<>());
        final int[] pending = {providers.size()};
        final int[] fails = {0};

        for (int p : providers) {
            final int pid = p;
            pool.execute(() -> {
                try {
                    List<Item> hits = service.find(query, pid);
                    nextFeeds.put(pid, hits);
                } catch (Exception ex) {
                    synchronized (fails) { fails[0]++; }
                } finally {
                    boolean done;
                    synchronized (pending) { done = --pending[0] == 0; }
                    if (done) {
                        handler.post(() -> {
                            if (isDestroyed() || seq != searchSeq) return;
                            feeds.clear();
                            feeds.putAll(nextFeeds);
                            failedCount = fails[0];
                            searching = false;
                            renderFilters();
                            applyMerge();
                        });
                    }
                }
            });
        }
    }

    private void applyMerge() {
        List<List<Item>> ordered = new ArrayList<>();
        for (int p : providers) {
            List<Item> list = feeds.get(p);
            if (list != null) ordered.add(list);
        }
        String q = input.getText().toString().trim();
        merged.clear();
        merged.addAll(Catalog.merge(ordered, filterProvider, q));
        adapter.notifyDataSetChanged();
        updateStatus();
    }

    private void updateStatus() {
        spin.setVisibility(searching ? View.VISIBLE : View.GONE);
        String q = input.getText().toString().trim();
        if (q.isEmpty()) {
            statusLabel.setText("Search across Netflix, Prime Video & Disney+");
        } else if (searching) {
            statusLabel.setText("Searching all services for \"" + q + "\"…");
        } else if (merged.isEmpty() && failedCount > 0) {
            statusLabel.setText("Services didn’t respond. Try again.");
        } else if (merged.isEmpty()) {
            statusLabel.setText("No matches found for \"" + q + "\".");
        } else {
            statusLabel.setText(merged.size() + (merged.size() == 1 ? " result" : " results")
                + (failedCount > 0 ? "  ·  some services offline" : ""));
        }
    }

    private RecyclerView.Adapter<RecyclerView.ViewHolder> buildAdapter() {
        return new RecyclerView.Adapter<RecyclerView.ViewHolder>() {
            @Override public int getItemCount() { return merged.size(); }
            @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
                FrameLayout slot = new FrameLayout(TvSearchActivity.this);
                TvUi.unclip(slot);
                slot.setLayoutParams(new RecyclerView.LayoutParams(M, W));
                u.pad(slot, 6, 8, 6, 12);

                LinearLayout card = u.stack(false);
                card.setTag("card");
                TvUi.unclip(card);

                FrameLayout box = new FrameLayout(TvSearchActivity.this);
                ImageView art = TvUi.tvCover(u, 10);
                art.setTag("art");
                box.addView(art, M, u.d(122));

                FrameLayout badgeSlot = new FrameLayout(TvSearchActivity.this);
                badgeSlot.setTag("badge");
                u.pad(badgeSlot, 8, 8, 0, 0);
                u.layer(box, badgeSlot, W, W, Gravity.TOP | Gravity.START);

                View ring = new View(TvSearchActivity.this);
                ring.setTag("ring");
                box.addView(ring, M, u.d(122));

                card.addView(box, M, u.d(122));
                u.space(card, 6);
                TextView title = u.label("", 12, WHITE, true);
                title.setMaxLines(1);
                title.setEllipsize(TextUtils.TruncateAt.END);
                title.setTag("title");
                card.addView(title, M, W);
                TextView sub = u.label("", 10, MUTED, false);
                sub.setMaxLines(1);
                sub.setTag("sub");
                card.addView(sub, M, W);

                slot.addView(card, M, W);
                return new RecyclerView.ViewHolder(slot) {};
            }
            @Override public void onBindViewHolder(RecyclerView.ViewHolder h, int pos) {
                Item item = merged.get(pos);
                LinearLayout card = h.itemView.findViewWithTag("card");
                ImageView art = card.findViewWithTag("art");
                FrameLayout badgeSlot = card.findViewWithTag("badge");
                View ring = card.findViewWithTag("ring");
                TextView title = card.findViewWithTag("title");
                TextView sub = card.findViewWithTag("sub");

                TvUi.loadArtIfChanged(u, art, item.art(), false);
                badgeSlot.removeAllViews();
                badgeSlot.addView(TvUi.providerPill(u, item.provider()), W, W);
                title.setText(item.title().isEmpty() ? "View details" : item.title());
                sub.setText(NAMES[Math.max(0, Math.min(NAMES.length - 1, item.provider()))]);
                TvUi.focusCard(u, card, ring, 1.06f, 10, WHITE, () -> TvUi.openDetails(TvSearchActivity.this, item));
            }
        };
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        if (u != null) u.close();
        super.onDestroy();
    }
}
