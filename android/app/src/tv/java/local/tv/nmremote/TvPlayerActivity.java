package local.tv.nmremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.media3.common.*;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.ui.AspectRatioFrameLayout;
import androidx.media3.ui.CaptionStyleCompat;
import androidx.media3.ui.DefaultTrackNameProvider;
import androidx.media3.ui.PlayerView;
import androidx.media3.ui.SubtitleView;
import java.util.*;
import java.util.concurrent.*;
import static local.tv.nmremote.Catalog.*;
import static local.tv.nmremote.Ui.*;

@UnstableApi
public final class TvPlayerActivity extends Activity {
    static Playback next;

    private Playback current;
    private Ui u;
    private Viewing viewing;
    private SharedPreferences prefs;
    private ExoPlayer player;
    private PlayerView playerView;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService network = Executors.newSingleThreadExecutor();

    private long position;
    private int generation, retries, ticks, nextCountdown = 0;
    private boolean playing = true, started, resolving, hasPlayed, hudVisible = true, scrubbing = false;
    private TrackSelectionParameters savedTracks;
    private AlertDialog dialog;

    private FrameLayout hudOverlay;
    private TextView topTitle, topSubtitle, posLabel, durLabel, noticeLabel;
    private ProgressBar spinner;
    private SeekBar seekBar;
    private TextView playPauseBtn, audioBtn, ccBtn, fitBtn, speedBtn, epBtn, nextBtn;
    private LinearLayout upNextBanner;
    private TextView upNextText, upNextPlayBtn;

    private final Runnable stable = () -> retries = 0;
    private final Runnable hideHud = () -> {
        if (player != null && player.isPlaying() && !scrubbing && upNextBanner.getVisibility() != View.VISIBLE) {
            setHudVisible(false);
        }
    };
    private final Runnable clearNotice = () -> {
        if (noticeLabel != null) noticeLabel.setVisibility(View.GONE);
    };
    private final Runnable countdownTick = new Runnable() {
        @Override public void run() {
            if (!started || upNextBanner.getVisibility() != View.VISIBLE) return;
            if (nextCountdown <= 0) {
                upNextBanner.setVisibility(View.GONE);
                nextEpisode();
                return;
            }
            Item following = current.following();
            String name = (following == null || following.title().isEmpty()) ? "Next episode" : following.title();
            upNextText.setText("Up next in " + nextCountdown + "s  ·  " + name);
            nextCountdown--;
            handler.postDelayed(this, 1000);
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!started) return;
            if (player != null) {
                renderHud();
                if (++ticks % 20 == 0 && player.isPlaying()) save();
            }
            handler.postDelayed(this, 500);
        }
    };

    static MediaItem buildMediaItem(Video video, String title) {
        MediaItem.Builder item = new MediaItem.Builder().setUri(video.url())
            .setMediaMetadata(new MediaMetadata.Builder().setTitle(title).build());
        String path = "";
        try {
            String raw = java.net.URI.create(video.url()).getPath();
            if (raw != null) path = raw.toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException ignored) {}
        if (!path.endsWith(".mp4") && !path.endsWith(".webm")) item.setMimeType(MimeTypes.APPLICATION_M3U8);
        return item.build();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        current = next;
        next = null;
        if (current == null) { finish(); return; }
        u = new Ui(this);
        viewing = new Viewing(this);
        prefs = getSharedPreferences("tv_player_choices", MODE_PRIVATE);
        position = viewing.resume(current.media());
        TvUi.immersive(this);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        playerView = new PlayerView(this);
        playerView.setUseController(false);
        playerView.setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER);
        root.addView(playerView, M, M);

        spinner = new ProgressBar(this);
        spinner.getIndeterminateDrawable().setTint(HOT);
        spinner.setVisibility(View.GONE);
        u.layer(root, spinner, u.d(52), u.d(52), Gravity.CENTER);

        noticeLabel = u.label("", 15, WHITE, true);
        noticeLabel.setBackground(u.roundStroke(0xDD14141A, 0x33FFFFFF, 1f, 22));
        u.pad(noticeLabel, 20, 10);
        noticeLabel.setVisibility(View.GONE);
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(W, W, Gravity.CENTER);
        np.topMargin = u.d(72);
        root.addView(noticeLabel, np);

        buildHud();
        root.addView(hudOverlay, M, M);

        buildUpNextBanner();
        FrameLayout.LayoutParams unp = new FrameLayout.LayoutParams(W, W, Gravity.BOTTOM | Gravity.END);
        unp.rightMargin = u.d(36);
        unp.bottomMargin = u.d(128);
        root.addView(upNextBanner, unp);

        setContentView(root);
        applyCaptionStyle();
        updateInfo();
        if (position > 0) showNotice("Resuming at " + Playback.time(position));
    }

    private void buildHud() {
        hudOverlay = new FrameLayout(this);
        TvUi.unclip(hudOverlay);

        LinearLayout topBar = u.stack(false);
        topBar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
            new int[]{0xDD000000, 0x88000000, 0x00000000}));
        u.pad(topBar, 38, 26, 38, 36);
        topTitle = u.label("", 22, WHITE, true);
        topTitle.setMaxLines(1);
        topBar.addView(topTitle, M, W);
        topSubtitle = u.label("", 13, DIM, false);
        topSubtitle.setMaxLines(1);
        topBar.addView(topSubtitle, M, W);
        u.layer(hudOverlay, topBar, M, W, Gravity.TOP);

        LinearLayout bot = u.stack(false);
        bot.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
            new int[]{0xEE000000, 0xAA000000, 0x00000000}));
        u.pad(bot, 38, 42, 38, 26);
        TvUi.unclip(bot);

        LinearLayout scrubRow = u.stack(true);
        posLabel = u.label("0:00", 12, WHITE, true);
        scrubRow.addView(posLabel, u.d(64), W);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setProgressTintList(ColorStateList.valueOf(HOT));
        seekBar.setThumbTintList(ColorStateList.valueOf(WHITE));
        seekBar.setProgressBackgroundTintList(ColorStateList.valueOf(0x55FFFFFF));
        seekBar.setFocusable(true);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar s) { scrubbing = true; handler.removeCallbacks(hideHud); }
            @Override public void onStopTrackingTouch(SeekBar s) {
                scrubbing = false;
                if (player != null && player.getDuration() > 0) {
                    player.seekTo(player.getDuration() * s.getProgress() / 1000L);
                }
                scheduleHide();
            }
            @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                if (fromUser && player != null && player.getDuration() > 0) {
                    posLabel.setText(Playback.time(player.getDuration() * progress / 1000L));
                }
            }
        });
        scrubRow.addView(seekBar, new LinearLayout.LayoutParams(0, W, 1));
        u.space(scrubRow, 10);
        durLabel = u.label("0:00", 12, DIM, true);
        durLabel.setGravity(Gravity.END);
        scrubRow.addView(durLabel, u.d(64), W);
        bot.addView(scrubRow, M, W);
        u.space(bot, 14);

        LinearLayout controls = u.stack(true);
        TvUi.unclip(controls);

        TextView rewBtn = TvUi.tvButton(u, "−10s", R.drawable.ic_rewind,
            0xCC1C1C24, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 8, () -> seekBy(-10_000));
        controls.addView(rewBtn, W, W);
        u.space(controls, 8);

        playPauseBtn = TvUi.tvButton(u, "Pause", R.drawable.ic_pause,
            WHITE, WHITE, BLACK, WHITE, HOT, BLACK, 8, this::togglePlayPause);
        controls.addView(playPauseBtn, u.d(122), W);
        u.space(controls, 8);

        TextView ffBtn = TvUi.tvButton(u, "+10s", R.drawable.ic_forward,
            0xCC1C1C24, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 8, () -> seekBy(10_000));
        controls.addView(ffBtn, W, W);

        View spacer = new View(this);
        controls.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1));

        audioBtn = TvUi.tvButton(u, "Audio", R.drawable.ic_audio,
            0xCC1C1C24, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 8, () -> chooseTrack(C.TRACK_TYPE_AUDIO));
        controls.addView(audioBtn, W, W);
        u.space(controls, 8);

        ccBtn = TvUi.tvButton(u, "CC", R.drawable.ic_cc,
            0xCC1C1C24, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 8, () -> chooseTrack(C.TRACK_TYPE_TEXT));
        controls.addView(ccBtn, W, W);
        u.space(controls, 8);

        fitBtn = TvUi.tvButton(u, "Fit", R.drawable.ic_fit,
            0xCC1C1C24, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 8, this::toggleResize);
        controls.addView(fitBtn, W, W);
        u.space(controls, 8);

        speedBtn = TvUi.tvButton(u, "1×", R.drawable.ic_tune,
            0xCC1C1C24, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 8, this::showSpeeds);
        controls.addView(speedBtn, W, W);
        u.space(controls, 8);

        epBtn = TvUi.tvButton(u, "Episodes", R.drawable.ic_list,
            0xCC1C1C24, 0x33FFFFFF, WHITE, WHITE, HOT, BLACK, 8, this::showEpisodes);
        controls.addView(epBtn, W, W);
        u.space(controls, 8);

        nextBtn = TvUi.tvButton(u, "Next", R.drawable.ic_next,
            HOT, HOT, WHITE, WHITE, HOT, BLACK, 8, this::nextEpisode);
        controls.addView(nextBtn, W, W);

        bot.addView(controls, M, W);
        u.layer(hudOverlay, bot, M, W, Gravity.BOTTOM);
    }

    private void buildUpNextBanner() {
        upNextBanner = u.stack(false);
        upNextBanner.setBackground(u.roundStroke(0xF014141C, HOT, 1.8f, 14));
        u.pad(upNextBanner, 20, 16);
        upNextBanner.setVisibility(View.GONE);
        TvUi.unclip(upNextBanner);

        upNextText = u.label("Up next…", 14, WHITE, true);
        upNextBanner.addView(upNextText, W, W);
        u.space(upNextBanner, 12);

        LinearLayout row = u.stack(true);
        upNextPlayBtn = TvUi.tvButton(u, "Play Now", R.drawable.ic_play,
            WHITE, WHITE, BLACK, HOT, WHITE, WHITE, 8, () -> {
                cancelCountdown();
                nextEpisode();
            });
        row.addView(upNextPlayBtn, W, W);
        u.space(row, 10);
        TextView cancel = TvUi.tvButton(u, "Cancel", R.drawable.ic_close,
            PLATE, LINE, WHITE, WHITE, HOT, BLACK, 8, this::cancelCountdown);
        row.addView(cancel, W, W);
        upNextBanner.addView(row, W, W);
    }

    private void startCountdown() {
        if (current.following() == null) return;
        nextCountdown = 8;
        upNextBanner.setVisibility(View.VISIBLE);
        handler.removeCallbacks(countdownTick);
        handler.post(countdownTick);
        if (upNextPlayBtn != null) upNextPlayBtn.requestFocus();
    }

    private void cancelCountdown() {
        handler.removeCallbacks(countdownTick);
        upNextBanner.setVisibility(View.GONE);
        if (playPauseBtn != null) playPauseBtn.requestFocus();
    }

    private String title() {
        if (!current.video().name().isEmpty()) return current.video().name();
        if (!current.media().title().isEmpty()) return current.media().title();
        return "Now playing";
    }

    private void updateInfo() {
        topTitle.setText(title());
        String sub = (!current.parent().id().equals(current.media().id()) && !current.parent().title().isEmpty())
            ? current.parent().title() : "";
        topSubtitle.setText(sub);
        topSubtitle.setVisibility(sub.isEmpty() ? View.GONE : View.VISIBLE);
        epBtn.setVisibility(current.season().size() > 1 ? View.VISIBLE : View.GONE);
        nextBtn.setVisibility(current.following() != null ? View.VISIBLE : View.GONE);
        float sp = prefs.getFloat("speed", 1f);
        speedBtn.setText((sp == (int) sp ? (int) sp : sp) + "×");
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) TvUi.immersive(this);
    }

    @Override protected void onStart() {
        super.onStart();
        if (current == null) return;
        started = true;
        prepare();
        handler.post(tick);
        setHudVisible(true);
        playPauseBtn.requestFocus();
    }

    private void prepare() {
        if (!started) return;
        Video video = current.video();
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setUserAgent(Service.UA).setAllowCrossProtocolRedirects(false)
            .setConnectTimeoutMs(9000).setReadTimeoutMs(15000);
        if (!video.referrer().isEmpty()) {
            http.setDefaultRequestProperties(Collections.singletonMap("Referer", video.referrer()));
        }
        player = new ExoPlayer.Builder(this, new DefaultRenderersFactory(this).setEnableDecoderFallback(true))
            .setMediaSourceFactory(new DefaultMediaSourceFactory(http))
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000).build();
        player.setAudioAttributes(new AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true);
        player.setHandleAudioBecomingNoisy(true);
        player.setPlaybackSpeed(prefs.getFloat("speed", 1f));
        if (savedTracks != null) {
            player.setTrackSelectionParameters(savedTracks);
        } else {
            TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon();
            if (prefs.contains("audio")) b.setPreferredAudioLanguage(prefs.getString("audio", null));
            if (prefs.contains("text")) b.setPreferredTextLanguage(prefs.getString("text", null));
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, prefs.getBoolean("cc_off", false));
            player.setTrackSelectionParameters(b.build());
        }
        player.addListener(new Player.Listener() {
            @Override public void onIsPlayingChanged(boolean active) {
                handler.removeCallbacks(stable);
                if (active) { hasPlayed = true; handler.postDelayed(stable, 20_000); }
                scheduleHide();
            }
            @Override public void onPlayWhenReadyChanged(boolean play, int reason) {
                playing = play;
                if (!play) { save(); setHudVisible(true); }
                renderHud();
            }
            @Override public void onPlaybackStateChanged(int state) {
                if (player == null) return;
                spinner.setVisibility(state == Player.STATE_BUFFERING ? View.VISIBLE : View.GONE);
                if (state == Player.STATE_ENDED) {
                    save();
                    setHudVisible(true);
                    if (current.following() != null) startCountdown();
                }
            }
            @Override public void onTracksChanged(Tracks tracks) { updateAudioLabel(tracks); }
            @Override public void onEvents(Player source, Player.Events events) {
                playerView.setKeepScreenOn(source.getPlayWhenReady() &&
                    (source.getPlaybackState() == Player.STATE_READY || source.getPlaybackState() == Player.STATE_BUFFERING));
                renderHud();
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (!started || player == null || isFinishing()) return;
                handleError(error);
            }
        });
        playerView.setPlayer(player);
        player.setMediaItem(buildMediaItem(video, title()), position);
        player.setPlayWhenReady(playing);
        player.prepare();
    }

    private void renderHud() {
        if (isDestroyed() || player == null) return;
        boolean p = player.getPlayWhenReady();
        playPauseBtn.setText(p ? "Pause" : "Play");
        android.graphics.drawable.Drawable dr = getDrawable(p ? R.drawable.ic_pause : R.drawable.ic_play).mutate();
        dr.setTint(BLACK);
        dr.setBounds(0, 0, u.d(18), u.d(18));
        playPauseBtn.setCompoundDrawables(dr, null, null, null);
        long dur = player.getDuration();
        long pos = player.getCurrentPosition();
        if (!scrubbing) {
            posLabel.setText(Playback.time(pos));
            durLabel.setText(dur > 0 ? Playback.time(dur) : "LIVE");
            seekBar.setProgress(dur > 0 ? (int) Math.min(1000, pos * 1000L / dur) : 0);
        }
    }

    private void setHudVisible(boolean show) {
        hudVisible = show;
        hudOverlay.animate().cancel();
        hudOverlay.animate().alpha(show ? 1f : 0f).setDuration(180).withEndAction(() -> {
            if (!hudVisible) hudOverlay.setVisibility(View.INVISIBLE);
        }).start();
        if (show) {
            hudOverlay.setVisibility(View.VISIBLE);
            scheduleHide();
        } else {
            handler.removeCallbacks(hideHud);
        }
    }

    private void scheduleHide() {
        handler.removeCallbacks(hideHud);
        if (hudVisible && player != null && player.isPlaying() && !scrubbing) {
            handler.postDelayed(hideHud, 4500);
        }
    }

    private void showNotice(String msg) {
        noticeLabel.setText(msg);
        noticeLabel.setVisibility(View.VISIBLE);
        handler.removeCallbacks(clearNotice);
        handler.postDelayed(clearNotice, 1600);
    }

    private void togglePlayPause() {
        if (player == null) return;
        if (player.getPlayWhenReady()) {
            player.pause();
            showNotice("Paused");
            setHudVisible(true);
        } else {
            if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0);
            player.play();
            showNotice("Playing");
            scheduleHide();
        }
    }

    private void seekBy(long deltaMs) {
        if (player == null) return;
        long target = Playback.seek(player.getCurrentPosition(), deltaMs, player.getDuration());
        player.seekTo(target);
        renderHud();
        showNotice((deltaMs < 0 ? "« 10s  ·  " : "» 10s  ·  ") + Playback.time(target));
        scheduleHide();
    }

    private void toggleResize() {
        boolean fit = playerView.getResizeMode() != AspectRatioFrameLayout.RESIZE_MODE_FIT;
        playerView.setResizeMode(fit ? AspectRatioFrameLayout.RESIZE_MODE_FIT : AspectRatioFrameLayout.RESIZE_MODE_ZOOM);
        fitBtn.setText(fit ? "Fit" : "Zoom");
        showNotice(fit ? "Fit to screen" : "Zoom fill");
        scheduleHide();
    }

    private void showSpeeds() {
        float[] rates = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        String[] names = {"0.5×", "0.75×", "Normal · 1×", "1.25×", "1.5×", "1.75×", "2×"};
        int selected = Math.max(0, Arrays.binarySearch(rates, prefs.getFloat("speed", 1f)));
        showDialog(new AlertDialog.Builder(this).setTitle("Playback speed").setSingleChoiceItems(names, selected, (d, n) -> {
            if (player != null) player.setPlaybackSpeed(rates[n]);
            prefs.edit().putFloat("speed", rates[n]).apply();
            float sp = rates[n];
            speedBtn.setText((sp == (int) sp ? (int) sp : sp) + "×");
            d.dismiss();
            scheduleHide();
        }));
    }

    private void showEpisodes() {
        List<Item> season = current.season();
        if (season.size() < 2) { showNotice("No other episodes"); return; }
        String[] labels = new String[season.size()];
        int curIdx = -1;
        for (int i = 0; i < season.size(); i++) {
            Item ep = season.get(i);
            String name = ep.title().isEmpty() ? "Episode " + (i + 1) : (i + 1) + ". " + ep.title();
            if (Viewing.key(ep).equals(Viewing.key(current.media()))) { curIdx = i; name = "▸  " + name; }
            labels[i] = name;
        }
        final int selectedIndex = curIdx;
        showDialog(new AlertDialog.Builder(this).setTitle("Episodes (" + season.size() + ")")
            .setSingleChoiceItems(labels, selectedIndex, (d, idx) -> {
                d.dismiss();
                if (idx != selectedIndex) resolve(season.get(idx), true);
            }).setNegativeButton("Close", null));
    }

    private void chooseTrack(int type) {
        if (player == null) return;
        boolean subtitles = type == C.TRACK_TYPE_TEXT;
        List<String> names = new ArrayList<>();
        List<TrackSelectionOverride> options = new ArrayList<>();
        List<String> languages = new ArrayList<>();
        names.add(subtitles ? "Off" : "Automatic");
        options.add(null);
        languages.add(null);
        DefaultTrackNameProvider labels = new DefaultTrackNameProvider(getResources());
        int selected = 0;
        for (Tracks.Group group : player.getCurrentTracks().getGroups()) {
            if (group.getType() != type) continue;
            for (int i = 0; i < group.length; i++) {
                if (!group.isTrackSupported(i)) continue;
                Format f = group.getTrackFormat(i);
                String name = type == C.TRACK_TYPE_VIDEO && f.height > 0 ? f.height + "p" : labels.getTrackName(f);
                if (names.contains(name)) name += " (" + options.size() + ")";
                if (group.isTrackSelected(i) && (subtitles ||
                    player.getTrackSelectionParameters().overrides.containsKey(group.getMediaTrackGroup()))) {
                    selected = names.size();
                }
                names.add(name);
                languages.add(f.language);
                options.add(new TrackSelectionOverride(group.getMediaTrackGroup(), i));
            }
        }
        if (names.size() == 1) { showNotice("No compatible tracks"); return; }
        String heading = subtitles ? "Subtitles" : "Audio / Dubs";
        showDialog(new AlertDialog.Builder(this).setTitle(heading)
            .setSingleChoiceItems(names.toArray(new String[0]), selected, (d, idx) -> {
                d.dismiss();
                if (player == null) return;
                TrackSelectionParameters.Builder b = player.getTrackSelectionParameters().buildUpon()
                    .clearOverridesOfType(type).setTrackTypeDisabled(type, idx == 0 && subtitles);
                if (idx > 0) b.setOverrideForType(options.get(idx));
                String lang = languages.get(idx);
                if (subtitles) {
                    prefs.edit().putBoolean("cc_off", idx == 0).putString("text", lang).apply();
                    b.setPreferredTextLanguage(lang);
                } else {
                    prefs.edit().putString("audio", lang).apply();
                    b.setPreferredAudioLanguage(lang);
                }
                player.setTrackSelectionParameters(b.build());
                showNotice(heading + "  ·  " + names.get(idx));
                scheduleHide();
            }));
    }

    private void updateAudioLabel(Tracks all) {
        if (audioBtn == null || all == null) return;
        for (Tracks.Group g : all.getGroups()) {
            if (g.getType() != C.TRACK_TYPE_AUDIO) continue;
            for (int i = 0; i < g.length; i++) {
                if (!g.isTrackSelected(i)) continue;
                String lang = g.getTrackFormat(i).language;
                if (lang != null && !lang.isEmpty()) {
                    String code = lang.toUpperCase(Locale.ROOT);
                    if (code.length() > 3) code = code.substring(0, 3);
                    audioBtn.setText("Audio · " + code);
                    return;
                }
            }
        }
        audioBtn.setText("Audio");
    }

    private void applyCaptionStyle() {
        SubtitleView captions = playerView.getSubtitleView();
        if (captions == null) return;
        captions.setApplyEmbeddedFontSizes(false);
        captions.setFractionalTextSize(0.055f);
        captions.setStyle(new CaptionStyleCompat(Color.WHITE, 0x99000000, Color.TRANSPARENT,
            CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, u.body));
    }

    private void nextEpisode() {
        Item following = current.following();
        if (following != null && !resolving && player != null) resolve(following, true);
    }

    private void previousEpisode() {
        List<Item> season = current.season();
        for (int i = 1; i < season.size(); i++) {
            if (Viewing.key(season.get(i)).equals(Viewing.key(current.media()))) {
                resolve(season.get(i - 1), true);
                return;
            }
        }
    }

    private void resolve(Item target, boolean advance) {
        if (resolving || !started) return;
        resolving = true;
        cancelCountdown();
        int req = ++generation;
        Playback before = current;
        if (advance && player != null) player.pause();
        spinner.setVisibility(View.VISIBLE);
        showNotice(advance ? "Opening episode…" : "Refreshing stream…");
        network.execute(() -> {
            try {
                Playback result = before.resolve(target);
                handler.post(() -> {
                    if (req != generation || !started) return;
                    resolving = false;
                    release();
                    savedTracks = null;
                    current = result;
                    if (advance) { retries = 0; position = viewing.resume(target); playing = true; }
                    updateInfo();
                    prepare();
                    setHudVisible(true);
                    playPauseBtn.requestFocus();
                });
            } catch (Exception ex) {
                handler.post(() -> {
                    if (req != generation || !started) return;
                    resolving = false;
                    spinner.setVisibility(View.GONE);
                    showErrorDialog(advance ? "Couldn’t open episode" : "Can’t reconnect",
                        ex instanceof Service.Notice ? ex.getMessage() : "Check your connection and try again.",
                        () -> resolve(target, advance));
                });
            }
        });
    }

    private void handleError(PlaybackException failure) {
        int code = failure.errorCode;
        boolean http = code == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS;
        boolean transientErr = http || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT
            || code == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED
            || code == PlaybackException.ERROR_CODE_IO_UNSPECIFIED;
        if (transientErr && retries < 2) {
            int wait = ++retries * 1400;
            int req = ++generation;
            showNotice("Reconnecting  ·  " + retries + " / 2");
            handler.postDelayed(() -> {
                if (req != generation || !started || player == null || player.getPlayerError() == null) return;
                if (http || retries == 2) resolve(current.media(), false);
                else player.prepare();
            }, wait);
            return;
        }
        showErrorDialog("Playback interrupted",
            transientErr ? "Check your connection. Retry will grab a fresh link and keep your place."
                : "This stream format may be unsupported on this device. Retry to reload.",
            () -> { retries = 0; resolve(current.media(), false); });
    }

    private void showErrorDialog(String title, String msg, Runnable retry) {
        spinner.setVisibility(View.GONE);
        setHudVisible(true);
        showDialog(new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
            .setPositiveButton("Retry", (d, i) -> retry.run())
            .setNegativeButton("Back", (d, i) -> finish())
            .setOnCancelListener(d -> finish()));
    }

    private void showDialog(AlertDialog.Builder builder) {
        if (!started || isFinishing()) return;
        if (dialog != null) dialog.dismiss();
        dialog = builder.show();
    }

    private void save() {
        if (player == null || !hasPlayed) return;
        long dur = player.getDuration();
        long ms = player.getCurrentPosition();
        if (dur <= 0 || player.isCurrentMediaItemLive()) return;
        Item target = current.media();
        Item media = new Item(target.provider(), target.id(), title(), current.parent().art(), "", "");
        viewing.record(media, current.parent(), ms, dur, player.getPlaybackState() == Player.STATE_ENDED, current.season());
    }

    private void release() {
        handler.removeCallbacks(stable);
        if (player == null) return;
        save();
        if (player.getPlaybackState() != Player.STATE_IDLE || player.getCurrentPosition() > 0) {
            position = player.getCurrentPosition();
        }
        playing = player.getPlayWhenReady();
        savedTracks = player.getTrackSelectionParameters();
        playerView.setPlayer(null);
        playerView.setKeepScreenOn(false);
        player.release();
        player = null;
        hasPlayed = false;
    }

    @Override public boolean dispatchKeyEvent(KeyEvent ev) {
        if (player != null && ev.getAction() == KeyEvent.ACTION_DOWN) {
            int code = ev.getKeyCode();
            switch (code) {
                case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> { togglePlayPause(); return true; }
                case KeyEvent.KEYCODE_MEDIA_PLAY -> { player.play(); showNotice("Playing"); scheduleHide(); return true; }
                case KeyEvent.KEYCODE_MEDIA_PAUSE -> { player.pause(); showNotice("Paused"); setHudVisible(true); return true; }
                case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { seekBy(10_000); return true; }
                case KeyEvent.KEYCODE_MEDIA_REWIND -> { seekBy(-10_000); return true; }
                case KeyEvent.KEYCODE_MEDIA_NEXT -> { nextEpisode(); return true; }
                case KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { previousEpisode(); return true; }
                case KeyEvent.KEYCODE_MENU -> {
                    if (current.season().size() > 1) showEpisodes();
                    else chooseTrack(C.TRACK_TYPE_AUDIO);
                    return true;
                }
            }
            if (code == KeyEvent.KEYCODE_BACK) {
                if (upNextBanner.getVisibility() == View.VISIBLE) { cancelCountdown(); return true; }
                if (hudVisible && player.isPlaying()) { setHudVisible(false); return true; }
                save();
                finish();
                return true;
            }
            if (upNextBanner.getVisibility() == View.VISIBLE) {
                return super.dispatchKeyEvent(ev);
            }
            if (!hudVisible) {
                switch (code) {
                    case KeyEvent.KEYCODE_DPAD_LEFT -> { seekBy(-10_000); return true; }
                    case KeyEvent.KEYCODE_DPAD_RIGHT -> { seekBy(10_000); return true; }
                    case KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        togglePlayPause();
                        setHudVisible(true);
                        playPauseBtn.requestFocus();
                        return true;
                    }
                    case KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                        setHudVisible(true);
                        playPauseBtn.requestFocus();
                        return true;
                    }
                }
            } else {
                scheduleHide();
            }
        }
        return super.dispatchKeyEvent(ev);
    }

    @Override protected void onPause() {
        save();
        super.onPause();
    }

    @Override protected void onStop() {
        started = false;
        generation++;
        resolving = false;
        handler.removeCallbacksAndMessages(null);
        if (dialog != null) dialog.dismiss();
        release();
        super.onStop();
    }

    @Override protected void onDestroy() {
        network.shutdownNow();
        if (u != null) u.close();
        super.onDestroy();
    }
}
