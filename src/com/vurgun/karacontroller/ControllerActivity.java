package com.vurgun.karacontroller;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.Base64;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CarPlay-style Spotify remote. Shows and controls what's playing on another device via the
 * Spotify Web API (audio never plays on this device). Pages: Now Playing, Search, Library, synced
 * Lyrics (LRCLIB), Up Next and Devices — switched from a dock (left in landscape, bottom in portrait).
 * Login: OAuth Authorization Code + PKCE with the user's own Client ID; the redirect goes to a small
 * local server on port 8890 (see {@link #startServer}).
 */
public class ControllerActivity extends Activity {

    private static final int PORT = 8890;
    private static final String REDIRECT = "http://127.0.0.1:" + PORT + "/callback";
    private static final String SCOPES = "user-read-playback-state user-modify-playback-state user-read-currently-playing "
            + "playlist-read-private playlist-read-collaborative user-library-read user-library-modify "
            + "user-read-recently-played";
    /** Bump when SCOPES changes so older logins are asked to sign in once more. */
    private static final int SCOPE_VERSION = 3;
    private static final String API = "https://api.spotify.com/v1";
    private static final int GREEN = 0xFF1ED760;

    private static final int PAGE_NOW = 0, PAGE_LIBRARY = 1, PAGE_LYRICS = 2, PAGE_QUEUE = 3, PAGE_DEVICES = 4,
            PAGE_SEARCH = 5;
    private static final int PAGES = 6;
    /** Dock order (top to bottom / left to right). */
    private static final int[] DOCK_ORDER = {PAGE_NOW, PAGE_SEARCH, PAGE_LIBRARY, PAGE_LYRICS, PAGE_QUEUE, PAGE_DEVICES};

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService net = Executors.newSingleThreadExecutor();
    private final ExecutorService images = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> imageCache = new LruCache<String, Bitmap>(4 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private SharedPreferences prefs;
    private boolean land;

    // views
    private FrameLayout root, pages;
    private ImageView bgArt;
    private View loginView, appView;
    private TextView loginStatus, dockClock;
    private View[] pageViews = new View[PAGES];
    private DockButton[] dock = new DockButton[PAGES];
    // library
    private LinearLayout libraryList;
    private TextView libraryTitle;
    private View libraryBack;
    // display mode
    private FrameLayout display;
    private ImageView displayArt;
    private TextView displayTitle, displayArtist;
    private View displayBar;
    private AuroraView aurora;
    private Glyphs.GlyphView heartBtn;
    private boolean liked;
    private String likedFor, trackUri;
    private boolean plugged;
    // search / artist / album / sleep
    private boolean keepLibrary;
    private android.widget.EditText searchBox;
    private LinearLayout searchList;
    private String currentArtistId, currentAlbumId;
    private TextView sleepText;
    // now playing
    private ImageView art;
    private TextView titleText, artistText, albumText, posText, durText, deviceText, statusText;
    private Glyphs.GlyphView playGlyph, shuffleBtn, repeatBtn;
    private Seek seek;
    private Slider volume;
    // mini player (lyrics / queue / devices pages)
    private View mini;
    private ImageView miniArt;
    private TextView miniTitle, miniArtist;
    private Glyphs.GlyphView miniPlay;
    // lyrics
    private ScrollView lyricsScroll;
    private LinearLayout lyricsList;
    private TextView lyricsInfo;
    private final List<long[]> lyricTimes = new ArrayList<>();
    private final List<TextView> lyricViews = new ArrayList<>();
    private int activeLine = -1;
    private long userScrolledAt;
    private String lyricsFor;
    // queue / devices
    private LinearLayout queueList, deviceList;

    // playback state
    private int page = PAGE_NOW;
    private boolean visible, playing, shuffle;
    private String repeat = "off";
    private long progressMs, durationMs, stateAt;
    private int volumePct = 50;
    private String artUrl, trackId, trackName = "", artistName = "", albumName = "";
    private long ignoreVolumeUntil, ignoreStateUntil;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            refreshState();
            main.postDelayed(this, 2500);
        }
    };

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            drawProgress();
            updateLyricsHighlight();
            if (display.getVisibility() == View.VISIBLE) displayBar.invalidate();
            updateSleep();
            updateIdle();
            setT(dockClock, new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()));
            main.postDelayed(this, 300);
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = getSharedPreferences("spotify", MODE_PRIVATE);
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        land = m.widthPixels > m.heightPixels;
        if (state != null) page = state.getInt("page", PAGE_NOW);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        bgArt = new ImageView(this);
        bgArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(bgArt, new FrameLayout.LayoutParams(-1, -1));
        View shade = bgShade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x1A000000, 0x33000000, 0x80000000}));   // light: backdrop() already tones the cover
        root.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        buildLogin();
        buildApp();
        setContentView(root);
        applyTnFix();
        handleCallbackExtra(getIntent());
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putInt("page", page); }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        lastTouch = System.currentTimeMillis();
        if (idleOn) idleShownAt = lastTouch;   // woken up again: the keep-awake time starts over
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        Intent b = registerReceiver(power, new android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        plugged = b != null && b.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0;
        applyKeepScreen();
        showMode();
        if (loggedIn()) {
            main.removeCallbacks(poll);
            main.removeCallbacks(tick);
            main.post(poll);
            main.post(tick);
        }
    }

    @Override protected void onPause() {
        super.onPause();
        visible = false;
        main.removeCallbacks(poll);
        main.removeCallbacks(tick);
        try { unregisterReceiver(power); } catch (Exception ignored) { }
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); handleCallbackExtra(i); }

    /** Tablet volume keys control the volume of the device Spotify is playing on. */
    @Override public boolean onKeyDown(int keyCode, android.view.KeyEvent e) {
        if (loggedIn() && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) {
            volumePct = Math.max(0, Math.min(100, volumePct + (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP ? 5 : -5)));
            volume.refresh();
            ignoreVolumeUntil = System.currentTimeMillis() + 3000;
            main.removeCallbacks(sendVolume);
            main.postDelayed(sendVolume, 200);
            statusText.setTextColor(0xB3FFFFFF);
            statusText.setText(L.t("Ses: %" + volumePct, "Volume: " + volumePct + "%"));
            main.removeCallbacks(clearStatus);
            main.postDelayed(clearStatus, 1500);
            return true;
        }
        return super.onKeyDown(keyCode, e);
    }

    @Override public boolean onKeyUp(int keyCode, android.view.KeyEvent e) {
        if (loggedIn() && (keyCode == android.view.KeyEvent.KEYCODE_VOLUME_UP || keyCode == android.view.KeyEvent.KEYCODE_VOLUME_DOWN)) return true;
        return super.onKeyUp(keyCode, e);
    }

    private final Runnable clearStatus = new Runnable() {
        @Override public void run() { statusText.setText(""); statusText.setTextColor(0xFFFF9F0A); }
    };

    @Override public void onBackPressed() {
        if (openSheet != null && openSheet.getParent() != null) { root.removeView(openSheet); openSheet = null; return; }
        if (idleOn) { hideIdle(); return; }
        if (display != null && display.getVisibility() == View.VISIBLE) { showDisplay(false); return; }
        if (loggedIn() && page == PAGE_LIBRARY && libraryBack.getVisibility() == View.VISIBLE) { loadPlaylists(); return; }
        if (loggedIn() && page != PAGE_NOW) { showPage(PAGE_NOW); return; }
        super.onBackPressed();
        overridePendingTransition(0, 0);
    }

    private boolean loggedIn() {
        return prefs.getString("refresh", null) != null && prefs.getInt("scopeVersion", 1) >= SCOPE_VERSION;
    }

    private void showMode() {
        boolean in = loggedIn();
        loginView.setVisibility(in ? View.GONE : View.VISIBLE);
        appView.setVisibility(in ? View.VISIBLE : View.GONE);
        if (!in && idle != null) { idleOn = false; idle.animate().cancel(); idle.setVisibility(View.GONE); }
        if (in) showPage(page);
        else if (prefs.getString("refresh", null) != null) {
            loginStatus.setTextColor(0xFFAEAEB2);
            loginStatus.setText(L.t("Yeni özellikler (çalma listeleri, beğenme) için bir kez yeniden giriş gerekiyor.", "Please sign in once more to enable the new features."));
        }
    }

    // ================================================================ layout: dock + pages

    private void buildApp() {
        LinearLayout app = new LinearLayout(this);
        app.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);

        // Dock (CarPlay-style): clock + page buttons + home
        LinearLayout dockBar = new LinearLayout(this);
        dockBar.setOrientation(land ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        dockBar.setGravity(Gravity.CENTER);
        dockBar.setBackground(glass(26));
        dockBar.setElevation(dp(8));
        if (land) dockBar.setPadding(dp(6), dp(14), dp(6), dp(10));
        else dockBar.setPadding(dp(8), dp(6), dp(8), dp(6));

        dockClock = text("", 16, Color.WHITE, "sans-serif-medium");
        dockClock.setGravity(Gravity.CENTER);
        if (land) {
            dockBar.addView(dockClock, new LinearLayout.LayoutParams(-1, -2));
            dockBar.addView(new View(this), new LinearLayout.LayoutParams(1, dp(14)));
        }
        int[] glyphs = {Glyphs.PLAY, Glyphs.LIBRARY, Glyphs.LYRICS, Glyphs.LIST, Glyphs.SPEAKER, Glyphs.SEARCH};
        String[] labels = {L.t("Çalıyor", "Playing"), L.t("Kitaplık", "Library"), L.t("Sözler", "Lyrics"), L.t("Sıradaki", "Up Next"), L.t("Cihazlar", "Devices"), L.t("Ara", "Search")};
        for (final int p : DOCK_ORDER) {
            dock[p] = new DockButton(this, glyphs[p], labels[p]);
            dock[p].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showPage(p); }
            });
            LinearLayout.LayoutParams lp = land ? new LinearLayout.LayoutParams(dp(64), dp(56))
                    : new LinearLayout.LayoutParams(0, dp(56), 1f);
            if (land) lp.bottomMargin = dp(2);
            dockBar.addView(dock[p], lp);
        }
        if (land) dockBar.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1f));
        else {
            View sep = new View(this);
            sep.setBackgroundColor(0x26FFFFFF);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(Math.max(1, dp(1)), dp(28));
            sl.leftMargin = sl.rightMargin = dp(4);
            dockBar.addView(sep, sl);
        }
        if (land) {
            View sep = new View(this);
            sep.setBackgroundColor(0x26FFFFFF);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(dp(28), Math.max(1, dp(1)));
            sl.bottomMargin = dp(8);
            dockBar.addView(sep, sl);
        }
        DockButton home = new DockButton(this, Glyphs.GEAR, L.t("Ayarlar", "Settings"));
        home.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSettingsSheet(); }
        });
        dockBar.addView(home, land ? new LinearLayout.LayoutParams(dp(64), dp(56)) : new LinearLayout.LayoutParams(0, dp(56), 1f));

        // Pages + mini player
        LinearLayout mainCol = new LinearLayout(this);
        mainCol.setOrientation(LinearLayout.VERTICAL);
        pages = new FrameLayout(this);
        pageViews[PAGE_NOW] = buildNowPlaying();
        pageViews[PAGE_LIBRARY] = buildLibrary();
        pageViews[PAGE_LYRICS] = buildLyrics();
        pageViews[PAGE_QUEUE] = buildListPage(L.t("Sıradaki", "Up Next"), true);
        pageViews[PAGE_DEVICES] = buildListPage(L.t("Cihazlar", "Devices"), false);
        pageViews[PAGE_SEARCH] = buildSearch();
        for (View v : pageViews) pages.addView(v, new FrameLayout.LayoutParams(-1, -1));
        mainCol.addView(pages, new LinearLayout.LayoutParams(-1, 0, 1f));
        mini = buildMini();
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, dp(68));
        mlp.leftMargin = dp(land ? 16 : 14);
        mlp.rightMargin = dp(land ? 16 : 14);
        mlp.bottomMargin = dp(land ? 14 : 10);
        mainCol.addView(mini, mlp);

        // The dock floats as a glass panel, inset from the screen edges.
        if (land) {
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(76), -1);
            dl.leftMargin = dp(12);
            dl.topMargin = dp(12);
            dl.bottomMargin = dp(12);
            app.addView(dockBar, dl);
            app.addView(mainCol, new LinearLayout.LayoutParams(0, -1, 1f));
        } else {
            app.addView(mainCol, new LinearLayout.LayoutParams(-1, 0, 1f));
            LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, dp(68));
            dl.leftMargin = dl.rightMargin = dp(14);
            dl.bottomMargin = dp(12);
            app.addView(dockBar, dl);
        }
        appView = app;
        root.addView(app, new FrameLayout.LayoutParams(-1, -1));
        buildDisplay();
        buildIdle();
    }

    private void showPage(int p) {
        boolean changed = p != page && pageViews[p].getVisibility() != View.VISIBLE;
        page = p;
        for (int i = 0; i < pageViews.length; i++) {
            pageViews[i].setVisibility(i == p ? View.VISIBLE : View.GONE);
            dock[i].setSelected(i == p);
        }
        if (changed) {
            // Short fade + rise; drawn from a GPU layer during the animation so lists stay cheap.
            View v = pageViews[p];
            v.animate().cancel();
            v.setAlpha(0f);
            v.setTranslationY(dp(14));
            v.animate().alpha(1f).translationY(0).setDuration(200)
                    .setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).withLayer().start();
        }
        if (p == PAGE_SEARCH && (searchBox.getText().length() == 0)) showSearchHome(false);
        mini.setVisibility(p == PAGE_NOW ? View.GONE : View.VISIBLE);
        if (p == PAGE_LIBRARY && !keepLibrary) loadPlaylists();
        keepLibrary = false;
        if (p != PAGE_SEARCH && searchBox != null) hideKeyboard();
        if (p == PAGE_QUEUE) loadQueue();
        if (p == PAGE_DEVICES) loadDevices();
        if (p == PAGE_LYRICS) { userScrolledAt = 0; activeLine = -1; updateLyricsHighlight(); }
    }

    // ---------------------------------------------------------------- Now Playing

    private View buildNowPlaying() {
        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(36), dp(28), dp(36), dp(28));

        art = new ImageView(this);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        art.setBackground(round(0xFF2C2C2E, 16));
        art.setClipToOutline(true);
        art.setElevation(dp(16));
        int artSize = land ? Math.min(m.heightPixels - dp(90), (int) ((m.widthPixels - dp(84)) * 0.40f))
                : Math.min(m.widthPixels - dp(90), (int) (m.heightPixels * 0.36f));
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(artSize, artSize);
        if (land) al.rightMargin = dp(40); else al.bottomMargin = dp(26);
        p.addView(art, al);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        int textGravity = land ? Gravity.START : Gravity.CENTER_HORIZONTAL;

        titleText = text("", 28, Color.WHITE, "sans-serif-medium");
        titleText.setMaxLines(2);
        titleText.setEllipsize(TextUtils.TruncateAt.END);
        titleText.setGravity(textGravity);
        artistText = text("", 19, 0xD9FFFFFF, "sans-serif");
        artistText.setSingleLine(true);
        artistText.setEllipsize(TextUtils.TruncateAt.END);
        artistText.setGravity(textGravity);
        albumText = text("", 15, 0x80FFFFFF, "sans-serif");
        albumText.setSingleLine(true);
        albumText.setEllipsize(TextUtils.TruncateAt.END);
        albumText.setGravity(textGravity);
        info.addView(titleText, mw());
        LinearLayout.LayoutParams arl = mw();
        arl.topMargin = dp(4);
        info.addView(artistText, arl);
        info.addView(albumText, mw());

        seek = new Seek(this);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, dp(28));
        sl.topMargin = dp(22);
        info.addView(seek, sl);
        FrameLayout times = new FrameLayout(this);
        posText = text("0:00", 12, 0x99FFFFFF, "sans-serif-medium");
        durText = text("0:00", 12, 0x99FFFFFF, "sans-serif-medium");
        times.addView(posText, new FrameLayout.LayoutParams(-2, -2, Gravity.START));
        times.addView(durText, new FrameLayout.LayoutParams(-2, -2, Gravity.END));
        info.addView(times, mw());

        LinearLayout ctr = new LinearLayout(this);
        ctr.setGravity(Gravity.CENTER);
        shuffleBtn = iconBtn(Glyphs.SHUFFLE, 0.42f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                shuffle = !shuffle;
                updateModes();
                ignoreStateUntil = System.currentTimeMillis() + 2000;
                command("PUT", "/me/player/shuffle?state=" + shuffle, null);
            }
        });
        ctr.addView(shuffleBtn, sized(44, 0));
        ctr.addView(iconBtn(Glyphs.PREV, 0.46f, new View.OnClickListener() {
            @Override public void onClick(View v) { command("POST", "/me/player/previous", null); }
        }), sized(64, 20));
        playGlyph = iconBtn(Glyphs.PLAY, 0.5f, new View.OnClickListener() {
            @Override public void onClick(View v) { togglePlay(); }
        });
        ctr.addView(playGlyph, sized(84, 20));
        ctr.addView(iconBtn(Glyphs.NEXT, 0.46f, new View.OnClickListener() {
            @Override public void onClick(View v) { command("POST", "/me/player/next", null); }
        }), sized(64, 20));
        repeatBtn = iconBtn(Glyphs.REPEAT, 0.42f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                repeat = repeat.equals("off") ? "context" : repeat.equals("context") ? "track" : "off";
                updateModes();
                ignoreStateUntil = System.currentTimeMillis() + 2000;
                command("PUT", "/me/player/repeat?state=" + repeat, null);
            }
        });
        ctr.addView(repeatBtn, sized(44, 20));
        LinearLayout.LayoutParams cl = mw();
        cl.topMargin = dp(14);
        info.addView(ctr, cl);

        LinearLayout volRow = new LinearLayout(this);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        Glyphs.GlyphView spk = new Glyphs.GlyphView(this, Glyphs.SPEAKER);
        spk.color = 0x99FFFFFF;
        spk.scale = 0.55f;
        volRow.addView(spk, new LinearLayout.LayoutParams(dp(28), dp(28)));
        volume = new Slider(this, new Slider.Listener() {
            @Override public float get() { return volumePct / 100f; }
            @Override public void set(float v) {
                volumePct = Math.round(v * 100);
                ignoreVolumeUntil = System.currentTimeMillis() + 3000;
                main.removeCallbacks(sendVolume);
                main.postDelayed(sendVolume, 250);
            }
        });
        volume.fillColor = Color.WHITE;
        volRow.addView(volume, new LinearLayout.LayoutParams(0, dp(30), 1f));
        LinearLayout.LayoutParams vl = mw();
        vl.topMargin = dp(12);
        info.addView(volRow, vl);

        // Secondary row: like · device · full-screen display
        LinearLayout extra = new LinearLayout(this);
        extra.setGravity(Gravity.CENTER_VERTICAL | (land ? Gravity.START : Gravity.CENTER_HORIZONTAL));
        heartBtn = iconBtn(Glyphs.HEART, 0.46f, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleLike(); }
        });
        extra.addView(heartBtn, new LinearLayout.LayoutParams(dp(42), dp(42)));
        deviceText = text("", 14, GREEN, "sans-serif-medium");
        deviceText.setGravity(Gravity.CENTER);
        deviceText.setPadding(dp(14), dp(7), dp(14), dp(7));
        deviceText.setBackground(round(0x26FFFFFF, 16));
        deviceText.setSingleLine(true);
        deviceText.setEllipsize(TextUtils.TruncateAt.END);
        deviceText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(PAGE_DEVICES); }
        });
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.leftMargin = dp(10);
        dl.rightMargin = dp(10);
        extra.addView(deviceText, dl);
        extra.addView(iconBtn(Glyphs.MOON, 0.4f, new View.OnClickListener() {
            @Override public void onClick(View v) { showSleepSheet(); }
        }), new LinearLayout.LayoutParams(dp(42), dp(42)));
        sleepText = text("", 12, 0xB3FFFFFF, "sans-serif-medium");
        sleepText.setVisibility(View.GONE);
        extra.addView(sleepText);
        extra.addView(iconBtn(Glyphs.EXPAND, 0.4f, new View.OnClickListener() {
            @Override public void onClick(View v) { showDisplay(true); }
        }), new LinearLayout.LayoutParams(dp(42), dp(42)));
        artistText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openArtist(currentArtistId); }
        });
        albumText.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAlbum(currentAlbumId); }
        });
        LinearLayout.LayoutParams el = mw();
        el.topMargin = dp(8);
        info.addView(extra, el);
        // Gestures on the cover: tap = full-screen display, double-tap = like, swipe = next/previous.
        final android.view.GestureDetector gd = new android.view.GestureDetector(this,
                new android.view.GestureDetector.SimpleOnGestureListener() {
                    @Override public boolean onDown(MotionEvent e) { return true; }
                    @Override public boolean onSingleTapConfirmed(MotionEvent e) { showDisplay(true); return true; }
                    @Override public boolean onDoubleTap(MotionEvent e) {
                        if (!liked) toggleLike();
                        art.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).withEndAction(new Runnable() {
                            @Override public void run() { art.animate().scaleX(1f).scaleY(1f).setDuration(160).start(); }
                        }).start();
                        return true;
                    }
                    @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                        if (Math.abs(vx) < Math.abs(vy) || Math.abs(vx) < dp(350)) return false;
                        final boolean next = vx < 0;
                        art.animate().translationX(next ? -dp(60) : dp(60)).alpha(0.4f).setDuration(120)
                                .withEndAction(new Runnable() {
                                    @Override public void run() {
                                        art.setTranslationX(next ? dp(60) : -dp(60));
                                        art.animate().translationX(0).alpha(1f).setDuration(180).start();
                                    }
                                }).start();
                        command("POST", next ? "/me/player/next" : "/me/player/previous", null);
                        return true;
                    }
                });
        art.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) { return gd.onTouchEvent(e); }
        });

        statusText = text("", 14, 0xFFFF9F0A, "sans-serif");
        statusText.setGravity(textGravity);
        info.addView(statusText, mw());

        p.addView(info, land ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-1, -2));
        return p;
    }

    private void updateModes() {
        shuffleBtn.setColor(shuffle ? accent : 0xB3FFFFFF);
        repeatBtn.type = repeat.equals("track") ? Glyphs.REPEAT_ONE : Glyphs.REPEAT;
        repeatBtn.setColor(repeat.equals("off") ? 0xB3FFFFFF : accent);
    }

    // ---------------------------------------------------------------- Mini player

    private View buildMini() {
        LinearLayout m = new LinearLayout(this);
        m.setGravity(Gravity.CENTER_VERTICAL);
        m.setPadding(dp(8), dp(8), dp(12), dp(8));
        m.setBackground(glass(20));
        m.setElevation(dp(8));
        miniArt = new ImageView(this);
        miniArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        miniArt.setBackground(round(0xFF2C2C2E, 8));
        miniArt.setClipToOutline(true);
        m.addView(miniArt, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), 0, dp(8), 0);
        miniTitle = text("", 16, Color.WHITE, "sans-serif-medium");
        miniTitle.setSingleLine(true);
        miniTitle.setEllipsize(TextUtils.TruncateAt.END);
        miniArtist = text("", 13, 0xB3FFFFFF, "sans-serif");
        miniArtist.setSingleLine(true);
        miniArtist.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(miniTitle);
        t.addView(miniArtist);
        m.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        m.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPage(PAGE_NOW); }
        });
        miniPlay = iconBtn(Glyphs.PLAY, 0.42f, new View.OnClickListener() {
            @Override public void onClick(View v) { togglePlay(); }
        });
        m.addView(miniPlay, new LinearLayout.LayoutParams(dp(48), dp(48)));
        m.addView(iconBtn(Glyphs.NEXT, 0.42f, new View.OnClickListener() {
            @Override public void onClick(View v) { command("POST", "/me/player/next", null); }
        }), new LinearLayout.LayoutParams(dp(48), dp(48)));
        return m;
    }

    // ---------------------------------------------------------------- Lyrics

    private View buildLyrics() {
        FrameLayout f = new FrameLayout(this);
        lyricsScroll = new ScrollView(this) {
            @Override public boolean onTouchEvent(MotionEvent e) {
                userScrolledAt = System.currentTimeMillis();
                return super.onTouchEvent(e);
            }
        };
        lyricsScroll.setVerticalScrollBarEnabled(false);
        lyricsScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        lyricsScroll.setFadingEdgeLength(dp(60));
        lyricsScroll.setVerticalFadingEdgeEnabled(true);
        lyricsList = new LinearLayout(this);
        lyricsList.setOrientation(LinearLayout.VERTICAL);
        lyricsList.setPadding(dp(40), dp(40), dp(40), dp(200));
        lyricsScroll.addView(lyricsList);
        f.addView(lyricsScroll, new FrameLayout.LayoutParams(-1, -1));
        lyricsInfo = text("", 17, 0xB3FFFFFF, "sans-serif");
        lyricsInfo.setGravity(Gravity.CENTER);
        lyricsInfo.setPadding(dp(40), 0, dp(40), 0);
        f.addView(lyricsInfo, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        return f;
    }

    private static final Pattern LRC = Pattern.compile("\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\](.*)");

    /** Fetch lyrics for the current track from LRCLIB (free, open lyrics database). */
    private void loadLyrics() {
        final String key = trackId;
        if (key == null || key.equals(lyricsFor)) return;
        lyricsFor = key;
        lyricTimes.clear();
        lyricViews.clear();
        lyricsList.removeAllViews();
        activeLine = -1;
        lyricsInfo.setText(L.t("Sözler aranıyor…", "Looking for lyrics…"));
        lyricsInfo.setVisibility(View.VISIBLE);
        final String t = trackName, a = artistName, al = albumName;
        final long dur = durationMs / 1000;
        net.execute(new Runnable() {
            @Override public void run() {
                String synced = null, plain = null;
                boolean instrumental = false;
                try {
                    Resp r = http("GET", "https://lrclib.net/api/get?track_name=" + enc(t) + "&artist_name=" + enc(a)
                            + "&album_name=" + enc(al) + "&duration=" + dur, null, null, null);
                    if (r.code == 200) {
                        JSONObject j = new JSONObject(r.body);
                        synced = nz(j.optString("syncedLyrics", null));
                        plain = nz(j.optString("plainLyrics", null));
                        instrumental = j.optBoolean("instrumental");
                    }
                    if (synced == null && plain == null && !instrumental) {
                        Resp s = http("GET", "https://lrclib.net/api/search?track_name=" + enc(t) + "&artist_name=" + enc(a),
                                null, null, null);
                        if (s.code == 200) {
                            JSONArray arr = new JSONArray(s.body);
                            for (int i = 0; i < arr.length() && synced == null; i++) {
                                JSONObject o = arr.getJSONObject(i);
                                if (Math.abs(o.optDouble("duration", 0) - dur) > 4) continue;
                                synced = nz(o.optString("syncedLyrics", null));
                                if (plain == null) plain = nz(o.optString("plainLyrics", null));
                            }
                        }
                    }
                } catch (Exception ignored) { }
                final String fs = synced, fp = plain;
                final boolean fi = instrumental;
                main.post(new Runnable() {
                    @Override public void run() { if (key.equals(lyricsFor)) showLyrics(fs, fp, fi); }
                });
            }
        });
    }

    private static String nz(String s) { return s == null || s.equals("null") || s.trim().isEmpty() ? null : s; }

    private void showLyrics(String synced, String plain, boolean instrumental) {
        lyricsList.removeAllViews();
        lyricTimes.clear();
        lyricViews.clear();
        activeLine = -1;
        if (instrumental) { lyricsInfo.setText(L.t("Bu parça enstrümantal ♪", "This track is instrumental ♪")); return; }
        if (synced != null) {
            for (String line : synced.split("\n")) {
                Matcher mt = LRC.matcher(line.trim());
                if (!mt.matches()) continue;
                long ms = Long.parseLong(mt.group(1)) * 60000 + Long.parseLong(mt.group(2)) * 1000;
                if (mt.group(3) != null) {
                    String f = (mt.group(3) + "00").substring(0, 3);
                    ms += Long.parseLong(f);
                }
                String txt = mt.group(4).trim();
                addLyricLine(txt.isEmpty() ? "♪" : txt, ms);
            }
            lyricsInfo.setVisibility(lyricViews.isEmpty() ? View.VISIBLE : View.GONE);
            if (lyricViews.isEmpty()) lyricsInfo.setText(L.t("Bu şarkı için söz bulunamadı", "No lyrics found for this song"));
            updateLyricsHighlight();
            return;
        }
        if (plain != null) {
            for (String line : plain.split("\n")) addLyricLine(line.trim().isEmpty() ? " " : line.trim(), -1);
            for (TextView v : lyricViews) v.setTextColor(0xE6FFFFFF);
            lyricsInfo.setVisibility(View.GONE);
            return;
        }
        lyricsInfo.setText(L.t("Bu şarkı için söz bulunamadı", "No lyrics found for this song"));
    }

    private void addLyricLine(String txt, final long ms) {
        TextView v = text(txt, land ? 30 : 26, 0x59FFFFFF, "sans-serif-medium");
        v.setPadding(0, dp(9), 0, dp(9));
        v.setLineSpacing(0, 1.05f);
        if (ms >= 0) {
            v.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View x) { seekTo(ms); }
            });
        }
        lyricsList.addView(v, mw());
        lyricViews.add(v);
        lyricTimes.add(new long[]{ms});
    }

    private void updateLyricsHighlight() {
        if (page != PAGE_LYRICS || lyricViews.isEmpty() || lyricTimes.get(0)[0] < 0) return;
        long pos = currentPos() + 250;   // tiny lead so the line lights up on the beat
        int idx = -1;
        for (int i = 0; i < lyricTimes.size(); i++) {
            if (lyricTimes.get(i)[0] <= pos) idx = i; else break;
        }
        if (idx == activeLine) return;
        if (activeLine >= 0 && activeLine < lyricViews.size()) lyricViews.get(activeLine).setTextColor(0x59FFFFFF);
        activeLine = idx;
        if (idx < 0) return;
        TextView cur = lyricViews.get(idx);
        cur.setTextColor(Color.WHITE);
        if (System.currentTimeMillis() - userScrolledAt > 4000) {
            int target = cur.getTop() + lyricsList.getPaddingTop() - (int) (lyricsScroll.getHeight() * 0.32f);
            lyricsScroll.smoothScrollTo(0, Math.max(0, target - lyricsList.getPaddingTop()));
        }
    }

    // ---------------------------------------------------------------- Queue / Devices pages

    private View buildListPage(String title, boolean queue) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(32), dp(22), dp(32), 0);
        TextView h = text(title, 30, Color.WHITE, "sans-serif-medium");
        h.setPadding(dp(4), 0, 0, dp(12));
        col.addView(h);
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, 0, 0, dp(20));
        sv.addView(list);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        if (queue) queueList = list; else deviceList = list;
        return col;
    }

    private void loadQueue() {
        queueList.removeAllViews();
        queueList.addView(note(L.t("Yükleniyor…", "Loading…")));
        net.execute(new Runnable() {
            @Override public void run() {
                try {
                    String t = token();
                    if (t == null) return;
                    final Resp r = http("GET", API + "/me/player/queue", null, null, t);
                    main.post(new Runnable() { @Override public void run() { fillQueue(r); } });
                } catch (Exception ignored) { }
            }
        });
    }

    private void fillQueue(Resp r) {
        queueList.removeAllViews();
        if (r.code != 200) { queueList.addView(note(L.t("Sıra alınamadı (", "Couldn't load the queue (") + r.code + ")")); return; }
        try {
            JSONArray q = new JSONObject(r.body).optJSONArray("queue");
            if (q == null || q.length() == 0) { queueList.addView(note(L.t("Sırada şarkı yok", "Nothing in the queue"))); return; }
            for (int i = 0; i < Math.min(q.length(), 30); i++) {
                JSONObject it = q.getJSONObject(i);
                JSONObject album = it.optJSONObject("album");
                JSONArray imgs = album != null ? album.optJSONArray("images") : it.optJSONArray("images");
                queueList.addView(trackRow(smallestImage(imgs), it.optString("name"), artists(it)));
            }
        } catch (Exception e) { queueList.addView(note(L.t("Sıra okunamadı", "Couldn't read the queue"))); }
    }

    private View trackRow(String img, String title, String sub) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(round(0xFF2C2C2E, 6));
        iv.setClipToOutline(true);
        row.addView(iv, new LinearLayout.LayoutParams(dp(48), dp(48)));
        loadInto(iv, img);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), 0, 0, 0);
        TextView a = text(title, 16, Color.WHITE, "sans-serif-medium");
        a.setSingleLine(true);
        a.setEllipsize(TextUtils.TruncateAt.END);
        TextView b = text(sub, 13, 0x99FFFFFF, "sans-serif");
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(a);
        t.addView(b);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        return row;
    }

    private void loadDevices() {
        deviceList.removeAllViews();
        deviceList.addView(note(L.t("Yükleniyor…", "Loading…")));
        net.execute(new Runnable() {
            @Override public void run() {
                try {
                    String t = token();
                    if (t == null) return;
                    final Resp r = http("GET", API + "/me/player/devices", null, null, t);
                    main.post(new Runnable() { @Override public void run() { fillDevices(r); } });
                } catch (Exception ignored) { }
            }
        });
    }

    private void fillDevices(Resp r) {
        deviceList.removeAllViews();
        try {
            JSONArray ds = new JSONObject(r.body).optJSONArray("devices");
            if (ds == null || ds.length() == 0) {
                deviceList.addView(note(L.t("Spotify açık bir cihaz bulunamadı. Telefonunuzda veya bilgisayarınızda Spotify'ı açın.", "No device with Spotify open was found. Open Spotify on your phone or computer.")));
                return;
            }
            for (int i = 0; i < ds.length(); i++) {
                final JSONObject d = ds.getJSONObject(i);
                boolean active = d.optBoolean("is_active");
                LinearLayout row = new LinearLayout(this);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(14), dp(16), dp(14));
                row.setBackground(round(active ? 0x331ED760 : 0x33FFFFFF, 14));
                Glyphs.GlyphView g = new Glyphs.GlyphView(this, Glyphs.SPEAKER);
                g.color = active ? GREEN : Color.WHITE;
                g.scale = 0.55f;
                row.addView(g, new LinearLayout.LayoutParams(dp(32), dp(32)));
                LinearLayout t = new LinearLayout(this);
                t.setOrientation(LinearLayout.VERTICAL);
                t.setPadding(dp(14), 0, 0, 0);
                t.addView(text(d.optString("name"), 17, active ? GREEN : Color.WHITE, "sans-serif-medium"));
                t.addView(text(deviceType(d.optString("type")) + (active ? L.t(" · şu an çalıyor", " · playing now") : ""), 13, 0x99FFFFFF, "sans-serif"));
                row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
                row.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        command("PUT", "/me/player", "{\"device_ids\":[\"" + d.optString("id") + "\"],\"play\":true}");
                        showPage(PAGE_NOW);
                    }
                });
                LinearLayout.LayoutParams lp = mw();
                lp.bottomMargin = dp(10);
                deviceList.addView(row, lp);
            }
        } catch (Exception e) {
            deviceList.addView(note(L.t("Cihaz listesi alınamadı (", "Couldn't load devices (") + r.code + ")"));
        }
    }

    private static String deviceType(String t) {
        switch (t == null ? "" : t.toLowerCase(Locale.US)) {
            case "computer": return L.t("Bilgisayar", "Computer");
            case "smartphone": return L.t("Telefon", "Phone");
            case "tablet": return "Tablet";
            case "speaker": return L.t("Hoparlör", "Speaker");
            case "tv": return L.t("Televizyon", "TV");
            case "automobile": return L.t("Araç", "Car");
            default: return t;
        }
    }

    private TextView note(String s) {
        TextView t = text(s, 15, 0xB3FFFFFF, "sans-serif");
        t.setPadding(dp(4), dp(10), dp(4), dp(10));
        return t;
    }

    // ---------------------------------------------------------------- Library (playlists)

    private View buildLibrary() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(32), dp(22), dp(32), 0);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Glyphs.GlyphView back = iconBtn(Glyphs.BACK, 0.42f, new View.OnClickListener() {
            @Override public void onClick(View v) { loadPlaylists(); }
        });
        libraryBack = back;
        head.addView(back, new LinearLayout.LayoutParams(dp(40), dp(40)));
        libraryTitle = text(L.t("Kitaplık", "Library"), 30, Color.WHITE, "sans-serif-medium");
        libraryTitle.setSingleLine(true);
        libraryTitle.setEllipsize(TextUtils.TruncateAt.END);
        libraryTitle.setPadding(dp(4), 0, 0, 0);
        head.addView(libraryTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(head, new LinearLayout.LayoutParams(-1, dp(48)));
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        libraryList = new LinearLayout(this);
        libraryList.setOrientation(LinearLayout.VERTICAL);
        libraryList.setPadding(0, dp(10), 0, dp(20));
        sv.addView(libraryList);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return col;
    }

    private void loadPlaylists() {
        libraryBack.setVisibility(View.GONE);
        libraryTitle.setText(L.t("Kitaplık", "Library"));
        libraryList.removeAllViews();
        libraryList.addView(note(L.t("Yükleniyor…", "Loading…")));
        apiGet("/me/playlists?limit=50", new Callback() {
            @Override public void done(Resp r) {
                libraryList.removeAllViews();
                View liked = listRow(null, L.t("Beğenilen Şarkılar", "Liked Songs"), L.t("Kitaplığınız", "Your library"), true);
                liked.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { openLiked(); }
                });
                libraryList.addView(liked);
                View recent = listRow(null, L.t("Son Çalınanlar", "Recently Played"), L.t("Son dinledikleriniz", "What you played lately"), true);
                ((Glyphs.GlyphView) ((ViewGroup) recent).getChildAt(0)).type = Glyphs.CLOCK;
                ((GradientDrawable) ((ViewGroup) recent).getChildAt(0).getBackground())
                        .setColors(new int[]{0xFFFF6B35, 0xFFF7B32B});
                recent.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { openRecent(); }
                });
                libraryList.addView(recent);
                if (r.code != 200) { libraryList.addView(note(L.t("Çalma listeleri alınamadı (", "Couldn't load playlists (") + r.code + ")")); return; }
                try {
                    JSONArray items = new JSONObject(r.body).optJSONArray("items");
                    if (items == null) return;
                    for (int i = 0; i < items.length(); i++) {
                        final JSONObject pl = items.optJSONObject(i);
                        if (pl == null) continue;
                        JSONObject owner = pl.optJSONObject("owner");
                        JSONObject cnt = pl.has("items") ? pl.optJSONObject("items") : pl.optJSONObject("tracks");
                        String sub = (owner != null ? owner.optString("display_name") : "")
                                + (cnt != null ? " · " + cnt.optInt("total") + L.t(" şarkı", " songs") : "");
                        View row = listRow(smallestImage(pl.optJSONArray("images")), pl.optString("name"), sub, false);
                        row.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) { openPlaylist(pl); }
                        });
                        libraryList.addView(row);
                    }
                } catch (Exception e) { libraryList.addView(note(L.t("Liste okunamadı", "Couldn't read the list"))); }
            }
        });
    }

    private void openPlaylist(JSONObject pl) {
        final String id = pl.optString("id"), uri = pl.optString("uri"), name = pl.optString("name");
        libraryBack.setVisibility(View.VISIBLE);
        libraryTitle.setText(name);
        libraryList.removeAllViews();
        libraryList.addView(playButtons(uri, null));
        libraryList.addView(note(L.t("Yükleniyor…", "Loading…")));
        apiGet("/playlists/" + id + "/items?limit=100", new Callback() {
            @Override public void done(Resp r) {
                if (libraryList.getChildCount() > 1) libraryList.removeViewAt(1);
                if (r.code != 200) {
                    libraryList.addView(note(L.t("Spotify, size ait olmayan listelerin şarkılarını göstermiyor. ", "Spotify doesn't list the songs of playlists you don't own. ")
                            + L.t("Listeyi yukarıdaki düğmelerle çalabilirsiniz.", "You can still play it with the buttons above.")));
                    return;
                }
                try {
                    JSONArray items = new JSONObject(r.body).optJSONArray("items");
                    if (items == null || items.length() == 0) { libraryList.addView(note(L.t("Liste boş", "This list is empty"))); return; }
                    for (int i = 0; i < items.length(); i++) {
                        JSONObject wrap = items.optJSONObject(i);
                        if (wrap == null) continue;
                        JSONObject t = wrap.has("item") ? wrap.optJSONObject("item") : wrap.optJSONObject("track");
                        if (t == null) continue;
                        addTrackRow(t, uri, null);
                    }
                } catch (Exception e) { libraryList.addView(note(L.t("Liste okunamadı", "Couldn't read the list"))); }
            }
        });
    }

    private void openLiked() {
        libraryBack.setVisibility(View.VISIBLE);
        libraryTitle.setText(L.t("Beğenilen Şarkılar", "Liked Songs"));
        libraryList.removeAllViews();
        libraryList.addView(note(L.t("Yükleniyor…", "Loading…")));
        apiGet("/me/tracks?limit=50", new Callback() {
            @Override public void done(Resp r) {
                libraryList.removeAllViews();
                if (r.code != 200) { libraryList.addView(note(L.t("Beğenilen şarkılar alınamadı (", "Couldn't load liked songs (") + r.code + ")")); return; }
                try {
                    JSONArray items = new JSONObject(r.body).optJSONArray("items");
                    final JSONArray uris = new JSONArray();
                    List<JSONObject> tracks = new ArrayList<>();
                    for (int i = 0; items != null && i < items.length(); i++) {
                        JSONObject t = items.getJSONObject(i).optJSONObject("track");
                        if (t == null) continue;
                        uris.put(t.optString("uri"));
                        tracks.add(t);
                    }
                    libraryList.addView(playButtons(null, uris));
                    for (JSONObject t : tracks) addTrackRow(t, null, uris);
                    if (tracks.isEmpty()) libraryList.addView(note(L.t("Henüz beğenilen şarkı yok", "No liked songs yet")));
                } catch (Exception e) { libraryList.addView(note(L.t("Liste okunamadı", "Couldn't read the list"))); }
            }
        });
    }

    /** "Çal" and L.t("Karıştır", "Shuffle") pill buttons for a playlist (contextUri) or a track list (uris). */
    private View playButtons(final String contextUri, final JSONArray uris) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(0, dp(4), 0, dp(14));
        TextView play = pillButton(L.t("▶  Çal", "▶  Play"), Color.BLACK, GREEN);
        play.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startPlayback(contextUri, uris, null, false); }
        });
        TextView mix = pillButton(L.t("Karıştır", "Shuffle"), Color.WHITE, 0x33FFFFFF);
        mix.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startPlayback(contextUri, uris, null, true); }
        });
        row.addView(play);
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(-2, -2);
        ml.leftMargin = dp(10);
        row.addView(mix, ml);
        return row;
    }

    private TextView pillButton(String s, int fg, int bg) {
        TextView t = text(s, 15, fg, "sans-serif-medium");
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(22), dp(10), dp(22), dp(10));
        t.setBackground(round(bg, 20));
        t.setOnTouchListener(PRESS);
        return t;
    }

    private void addTrackRow(JSONObject t, final String contextUri, final JSONArray uris) {
        JSONObject album = t.optJSONObject("album");
        final String uri = t.optString("uri");
        View row = listRow(smallestImage(album != null ? album.optJSONArray("images") : null), t.optString("name"), artists(t), false);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startPlayback(contextUri, uris, uri, false); }
        });
        libraryList.addView(row);
    }

    /** Start a playlist/track list, optionally at a given track, optionally shuffled. */
    private void startPlayback(final String contextUri, JSONArray uris, String atUri, final boolean shuffled) {
        try {
            JSONObject body = new JSONObject();
            if (contextUri != null) body.put("context_uri", contextUri);
            else if (uris != null) body.put("uris", uris);
            if (atUri != null) body.put("offset", new JSONObject().put("uri", atUri));
            final String json = body.toString();
            net.execute(new Runnable() {
                @Override public void run() {
                    try {
                        String t = token();
                        if (t == null) return;
                        http("PUT", API + "/me/player/shuffle?state=" + shuffled, "", "application/json", t);
                        final Resp r = http("PUT", API + "/me/player/play", json, "application/json", t);
                        main.post(new Runnable() {
                            @Override public void run() {
                                if (r.code == 404) { showError(L.t("Etkin cihaz yok. Önce Cihazlar'dan birini seçin.", "No active device. Pick one under Devices first.")); showPage(PAGE_DEVICES); }
                                else if (r.code >= 400) showError(L.t("Çalınamıyor (", "Can't play (") + r.code + ")");
                                else showPage(PAGE_NOW);
                                main.postDelayed(new Runnable() { @Override public void run() { refreshState(); } }, 600);
                            }
                        });
                    } catch (Exception ignored) { }
                }
            });
        } catch (Exception ignored) { }
    }

    private View listRow(String img, String title, String sub, boolean likedTile) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(7), dp(8), dp(7));
        View cover;
        if (likedTile) {
            Glyphs.GlyphView h = new Glyphs.GlyphView(this, Glyphs.HEART_FILL);
            h.scale = 0.42f;
            h.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF4B2BD6, 0xFF8FB3E9}));
            h.setClipToOutline(true);
            ((GradientDrawable) h.getBackground()).setCornerRadius(dp(6));
            cover = h;
        } else {
            ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(round(0xFF2C2C2E, 6));
            iv.setClipToOutline(true);
            loadInto(iv, img);
            cover = iv;
        }
        row.addView(cover, new LinearLayout.LayoutParams(dp(52), dp(52)));
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(14), 0, 0, 0);
        TextView a = text(title, 16, Color.WHITE, "sans-serif-medium");
        a.setSingleLine(true);
        a.setEllipsize(TextUtils.TruncateAt.END);
        TextView b = text(sub, 13, 0x99FFFFFF, "sans-serif");
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        t.addView(a);
        t.addView(b);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        row.setBackground(pressBg());
        return row;
    }

    private android.graphics.drawable.Drawable pressBg() {
        android.graphics.drawable.StateListDrawable s = new android.graphics.drawable.StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(0x26FFFFFF, 10));
        return s;
    }

    interface Callback { void done(Resp r); }

    private void apiGet(final String path, final Callback cb) {
        net.execute(new Runnable() {
            @Override public void run() {
                try {
                    String t = token();
                    if (t == null) return;
                    final Resp r = http("GET", API + path, null, null, t);
                    main.post(new Runnable() { @Override public void run() { cb.done(r); } });
                } catch (Exception e) {
                    final Resp r = new Resp();
                    r.code = -1;
                    main.post(new Runnable() { @Override public void run() { cb.done(r); } });
                }
            }
        });
    }

    // ---------------------------------------------------------------- Search

    private View buildSearch() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(32), dp(22), dp(32), 0);
        TextView h = text(L.t("Ara", "Search"), 30, Color.WHITE, "sans-serif-medium");
        h.setPadding(dp(4), 0, 0, dp(10));
        col.addView(h);

        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(glass(14));
        box.setPadding(dp(12), 0, dp(8), 0);
        Glyphs.GlyphView mg = new Glyphs.GlyphView(this, Glyphs.SEARCH);
        mg.scale = 0.72f;
        mg.setColor(0x99FFFFFF);
        box.addView(mg, new LinearLayout.LayoutParams(dp(26), dp(26)));
        searchBox = new android.widget.EditText(this);
        searchBox.setHint(L.t("Şarkı, sanatçı, albüm, çalma listesi", "Songs, artists, albums, playlists"));
        searchBox.setHintTextColor(0x80FFFFFF);
        searchBox.setTextColor(Color.WHITE);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        searchBox.setBackground(null);
        searchBox.setSingleLine(true);
        searchBox.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        searchBox.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, android.view.KeyEvent e) {
                doSearch(v.getText().toString());
                hideKeyboard();
                return true;
            }
        });
        searchBox.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(final android.text.Editable s) {
                main.removeCallbacks(searchDebounce);
                if (s.toString().trim().length() >= 2) main.postDelayed(searchDebounce, 600);
                else if (s.toString().trim().isEmpty()) showSearchHome(true);
            }
        });
        box.addView(searchBox, new LinearLayout.LayoutParams(0, dp(48), 1f));
        col.addView(box, new LinearLayout.LayoutParams(-1, dp(48)));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        searchList = new LinearLayout(this);
        searchList.setOrientation(LinearLayout.VERTICAL);
        searchList.setPadding(0, dp(10), 0, dp(20));
        sv.addView(searchList);
        col.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        return col;
    }

    private final Runnable searchDebounce = new Runnable() {
        @Override public void run() { if (searchBox != null) doSearch(searchBox.getText().toString()); }
    };

    private void hideKeyboard() {
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null && searchBox != null) im.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
    }

    private void doSearch(String q) {
        q = q.trim();
        if (q.isEmpty()) return;
        final String query = q;
        searchList.removeAllViews();
        searchList.addView(note(L.t("Aranıyor…", "Searching…")));
        apiGet("/search?type=track,artist,album,playlist&limit=10&q=" + encQuiet(query), new Callback() {
            @Override public void done(Resp r) {
                if (!query.equals(searchBox.getText().toString().trim())) return;   // a newer search is coming
                searchList.removeAllViews();
                if (r.code != 200) { searchList.addView(note(L.t("Arama yapılamadı (", "Search failed (") + r.code + ")")); return; }
                try {
                    JSONObject j = new JSONObject(r.body);
                    int shown = 0;
                    JSONArray tracks = items(j, "tracks");
                    if (tracks.length() > 0) {
                        searchList.addView(section(L.t("Şarkılar", "Songs")));
                        for (int i = 0; i < tracks.length(); i++) {
                            final JSONObject t = tracks.optJSONObject(i);
                            if (t == null) continue;
                            JSONObject al = t.optJSONObject("album");
                            View row = listRow(smallestImage(al != null ? al.optJSONArray("images") : null), t.optString("name"), artists(t), false);
                            row.setOnClickListener(new View.OnClickListener() {
                                @Override public void onClick(View v) {
                                    JSONObject al2 = t.optJSONObject("album");
                                    // Play inside its album so playback continues naturally.
                                    if (al2 != null) startPlayback(al2.optString("uri"), null, t.optString("uri"), false);
                                    else startPlayback(null, new JSONArray().put(t.optString("uri")), null, false);
                                }
                            });
                            searchList.addView(row);
                            shown++;
                        }
                    }
                    JSONArray artists = items(j, "artists");
                    if (artists.length() > 0) {
                        searchList.addView(section(L.t("Sanatçılar", "Artists")));
                        for (int i = 0; i < Math.min(5, artists.length()); i++) {
                            final JSONObject a = artists.optJSONObject(i);
                            if (a == null) continue;
                            View row = listRow(smallestImage(a.optJSONArray("images")), a.optString("name"), L.t("Sanatçı", "Artist"), false);
                            row.setOnClickListener(new View.OnClickListener() {
                                @Override public void onClick(View v) { openArtist(a.optString("id")); }
                            });
                            searchList.addView(row);
                            shown++;
                        }
                    }
                    JSONArray albums = items(j, "albums");
                    if (albums.length() > 0) {
                        searchList.addView(section(L.t("Albümler", "Albums")));
                        for (int i = 0; i < Math.min(6, albums.length()); i++) {
                            final JSONObject a = albums.optJSONObject(i);
                            if (a == null) continue;
                            View row = listRow(smallestImage(a.optJSONArray("images")), a.optString("name"), artists(a), false);
                            row.setOnClickListener(new View.OnClickListener() {
                                @Override public void onClick(View v) { openAlbum(a.optString("id")); }
                            });
                            searchList.addView(row);
                            shown++;
                        }
                    }
                    JSONArray pls = items(j, "playlists");
                    if (pls.length() > 0) {
                        searchList.addView(section(L.t("Çalma listeleri", "Playlists")));
                        for (int i = 0; i < Math.min(5, pls.length()); i++) {
                            final JSONObject p = pls.optJSONObject(i);
                            if (p == null) continue;
                            JSONObject owner = p.optJSONObject("owner");
                            View row = listRow(smallestImage(p.optJSONArray("images")), p.optString("name"),
                                    owner != null ? owner.optString("display_name") : "", false);
                            row.setOnClickListener(new View.OnClickListener() {
                                @Override public void onClick(View v) { keepLibrary = true; showPage(PAGE_LIBRARY); openPlaylist(p); }
                            });
                            searchList.addView(row);
                            shown++;
                        }
                    }
                    if (shown == 0) searchList.addView(note(L.t("Sonuç bulunamadı", "No results")));
                    else rememberQuery(query);
                } catch (Exception e) { searchList.addView(note(L.t("Sonuçlar okunamadı", "Couldn't read the results"))); }
            }
        });
    }

    // ---- Search home (empty box): recent searches + recently played covers

    private static final int MAX_RECENT_SEARCHES = 8;
    private long searchHomeAt;
    private long lastRememberAt;

    private List<String> recentSearches() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("recentSearches", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    /** Keeps the query at the front. While typing ("rad" → "radiohead") the newer one replaces the older;
     *  while deleting ("radiohead" → "ra") nothing is saved. */
    private void rememberQuery(String q) {
        List<String> list = recentSearches();
        long now = System.currentTimeMillis();
        if (!list.isEmpty() && now - lastRememberAt < 20000) {
            String last = list.get(0).toLowerCase(Locale.ROOT), cur = q.toLowerCase(Locale.ROOT);
            if (last.startsWith(cur)) return;          // deleting characters: keep the longer one
            if (cur.startsWith(last)) list.remove(0);  // still typing: the newer one replaces it
        }
        lastRememberAt = now;
        for (int i = list.size() - 1; i >= 0; i--) if (list.get(i).equalsIgnoreCase(q)) list.remove(i);
        list.add(0, q);
        JSONArray a = new JSONArray();
        for (int i = 0; i < Math.min(MAX_RECENT_SEARCHES, list.size()); i++) a.put(list.get(i));
        prefs.edit().putString("recentSearches", a.toString()).apply();
    }

    /** What the Search page shows before anything is typed. Recently played is refreshed at most once a minute. */
    private void showSearchHome(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && searchList.getChildCount() > 0 && now - searchHomeAt < 60000 && searchHomeAt != 0) return;
        searchHomeAt = now;
        searchList.removeAllViews();

        List<String> recent = recentSearches();
        if (!recent.isEmpty()) {
            LinearLayout head = new LinearLayout(this);
            head.setGravity(Gravity.BOTTOM);
            head.addView(section(L.t("Son aramalar", "Recent searches")), new LinearLayout.LayoutParams(0, -2, 1f));
            TextView clear = text(L.t("Temizle", "Clear"), 14, 0x99FFFFFF, "sans-serif-medium");
            clear.setPadding(dp(12), dp(8), dp(8), dp(6));
            clear.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { prefs.edit().remove("recentSearches").apply(); showSearchHome(true); }
            });
            head.addView(clear);
            searchList.addView(head, mw());
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
            LinearLayout chips = new LinearLayout(this);
            chips.setPadding(dp(4), dp(4), dp(4), dp(4));
            for (final String q : recent) {
                TextView c = text(q, 15, Color.WHITE, "sans-serif-medium");
                c.setPadding(dp(16), dp(9), dp(16), dp(9));
                c.setBackground(glass(18));
                c.setSingleLine(true);
                c.setOnTouchListener(PRESS);
                c.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        searchBox.setText(q);
                        searchBox.setSelection(q.length());
                        hideKeyboard();
                        main.removeCallbacks(searchDebounce);
                        doSearch(q);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
                lp.rightMargin = dp(8);
                chips.addView(c, lp);
            }
            hs.addView(chips);
            searchList.addView(hs, mw());
        }

        searchList.addView(section(L.t("Son çalınanlar", "Recently played")));
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout tiles = new LinearLayout(this);
        tiles.setPadding(dp(4), dp(4), dp(4), 0);
        tiles.addView(note(L.t("Yükleniyor…", "Loading…")));
        hs.addView(tiles);
        searchList.addView(hs, mw());
        TextView hint = text(L.t("İpucu: Kitaplık'ta çalma listeleriniz ve Beğenilen Şarkılar var.",
                "Tip: your playlists and Liked Songs are under Library."), 13, 0x80FFFFFF, "sans-serif");
        hint.setPadding(dp(8), dp(16), dp(8), 0);
        searchList.addView(hint);

        apiGet("/me/player/recently-played?limit=30", new Callback() {
            @Override public void done(Resp r) {
                if (searchBox.getText().toString().trim().length() > 0) return;   // the user started a search
                tiles.removeAllViews();
                if (r.code != 200) { tiles.addView(note(L.t("Alınamadı (", "Couldn't load (") + r.code + ")")); searchHomeAt = 0; return; }
                try {
                    JSONArray items = new JSONObject(r.body).optJSONArray("items");
                    java.util.HashSet<String> seen = new java.util.HashSet<>();
                    for (int i = 0; items != null && i < items.length() && seen.size() < 10; i++) {
                        final JSONObject t = items.getJSONObject(i).optJSONObject("track");
                        if (t == null || !seen.add(t.optString("uri"))) continue;
                        tiles.addView(coverTile(t));
                    }
                    if (seen.isEmpty()) tiles.addView(note(L.t("Henüz bir şey yok", "Nothing here yet")));
                } catch (Exception e) { tiles.addView(note(L.t("Liste okunamadı", "Couldn't read the list"))); }
            }
        });
    }

    /** Square cover with title and artist below; a tap plays the song inside its album. */
    private View coverTile(final JSONObject t) {
        final int size = dp(112);
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setPadding(dp(4), dp(4), dp(4), dp(4));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(round(0xFF2C2C2E, 10));
        iv.setClipToOutline(true);
        if (tnFix()) iv.setColorFilter(vivid(1.3f, 1.12f));
        JSONObject al = t.optJSONObject("album");
        loadInto(iv, pickImage(al != null ? al.optJSONArray("images") : null));
        tile.addView(iv, new LinearLayout.LayoutParams(size, size));
        TextView title = text(t.optString("name"), 14, Color.WHITE, "sans-serif-medium");
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        title.setPadding(0, dp(6), 0, 0);
        tile.addView(title, new LinearLayout.LayoutParams(size, -2));
        TextView who = text(artists(t), 12, 0xA6FFFFFF, "sans-serif");
        who.setSingleLine(true);
        who.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(who, new LinearLayout.LayoutParams(size, -2));
        tile.setOnTouchListener(PRESS);
        tile.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                JSONObject a = t.optJSONObject("album");
                if (a != null) startPlayback(a.optString("uri"), null, t.optString("uri"), false);
                else startPlayback(null, new JSONArray().put(t.optString("uri")), null, false);
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        tile.setLayoutParams(lp);
        return tile;
    }

    private static JSONArray items(JSONObject j, String key) {
        JSONObject o = j.optJSONObject(key);
        JSONArray a = o != null ? o.optJSONArray("items") : null;
        return a != null ? a : new JSONArray();
    }

    private TextView section(String s) {
        TextView t = text(s, 18, Color.WHITE, "sans-serif-medium");
        t.setPadding(dp(8), dp(14), 0, dp(4));
        return t;
    }

    // ---------------------------------------------------------------- Artist / Album pages

    private void openArtist(final String id) {
        if (id == null || id.isEmpty()) return;
        keepLibrary = true;
        showPage(PAGE_LIBRARY);
        libraryBack.setVisibility(View.VISIBLE);
        libraryTitle.setText(L.t("Sanatçı", "Artist"));
        libraryList.removeAllViews();
        libraryList.addView(note(L.t("Yükleniyor…", "Loading…")));
        apiGet("/artists/" + id, new Callback() {
            @Override public void done(Resp r) {
                try {
                    JSONObject a = new JSONObject(r.body);
                    libraryTitle.setText(a.optString("name"));
                    libraryList.removeAllViews();
                    libraryList.addView(playButtons(a.optString("uri"), null));
                } catch (Exception e) {
                    libraryList.removeAllViews();
                    libraryList.addView(note(L.t("Sanatçı alınamadı (", "Couldn't load the artist (") + r.code + ")"));
                    return;
                }
                libraryList.addView(section(L.t("Albümler ve tekliler", "Albums and singles")));
                loadArtistAlbums(id, 0);
            }
        });
    }

    /** Spotify now caps this endpoint at 10 per request, so page through up to 30 items. */
    private void loadArtistAlbums(final String id, final int offset) {
        apiGet("/artists/" + id + "/albums?include_groups=album,single&limit=10&offset=" + offset, new Callback() {
                    @Override public void done(Resp r2) {
                        if (r2.code != 200) {
                            if (offset == 0) libraryList.addView(note(L.t("Albümler alınamadı (", "Couldn't load albums (") + r2.code + ")"));
                            return;
                        }
                        try {
                            JSONObject page = new JSONObject(r2.body);
                            JSONArray albums = page.optJSONArray("items");
                            if (albums == null) return;
                            if (!page.isNull("next") && offset < 20) loadArtistAlbums(id, offset + 10);
                            for (int i = 0; i < albums.length(); i++) {
                                final JSONObject al = albums.optJSONObject(i);
                                if (al == null) continue;
                                String year = al.optString("release_date", "");
                                if (year.length() >= 4) year = year.substring(0, 4);
                                String kind = "single".equals(al.optString("album_type")) ? L.t("Tekli", "Single") : L.t("Albüm", "Album");
                                View row = listRow(smallestImage(al.optJSONArray("images")), al.optString("name"), kind + " · " + year, false);
                                row.setOnClickListener(new View.OnClickListener() {
                                    @Override public void onClick(View v) { openAlbum(al.optString("id")); }
                                });
                                libraryList.addView(row);
                            }
                        } catch (Exception ignored) { }
                    }
                });
    }

    private void openAlbum(String id) {
        if (id == null || id.isEmpty()) return;
        keepLibrary = true;
        showPage(PAGE_LIBRARY);
        libraryBack.setVisibility(View.VISIBLE);
        libraryTitle.setText(L.t("Albüm", "Album"));
        libraryList.removeAllViews();
        libraryList.addView(note(L.t("Yükleniyor…", "Loading…")));
        apiGet("/albums/" + id, new Callback() {
            @Override public void done(Resp r) {
                libraryList.removeAllViews();
                if (r.code != 200) { libraryList.addView(note(L.t("Albüm alınamadı (", "Couldn't load the album (") + r.code + ")")); return; }
                try {
                    JSONObject al = new JSONObject(r.body);
                    final String uri = al.optString("uri");
                    libraryTitle.setText(al.optString("name"));
                    String img = smallestImage(al.optJSONArray("images"));
                    TextView by = text(artists(al) + " · " + al.optString("release_date", "").replaceAll("-.*", ""), 15, 0xB3FFFFFF, "sans-serif");
                    by.setPadding(dp(4), 0, 0, dp(8));
                    libraryList.addView(by);
                    libraryList.addView(playButtons(uri, null));
                    JSONObject tr = al.optJSONObject("tracks");
                    JSONArray items = tr != null ? tr.optJSONArray("items") : null;
                    for (int i = 0; items != null && i < items.length(); i++) {
                        final JSONObject t = items.optJSONObject(i);
                        if (t == null) continue;
                        View row = listRow(img, (i + 1) + ".  " + t.optString("name"), artists(t), false);
                        row.setOnClickListener(new View.OnClickListener() {
                            @Override public void onClick(View v) { startPlayback(uri, null, t.optString("uri"), false); }
                        });
                        libraryList.addView(row);
                    }
                } catch (Exception e) { libraryList.addView(note(L.t("Albüm okunamadı", "Couldn't read the album"))); }
            }
        });
    }

    private void openRecent() {
        libraryBack.setVisibility(View.VISIBLE);
        libraryTitle.setText(L.t("Son Çalınanlar", "Recently Played"));
        libraryList.removeAllViews();
        libraryList.addView(note(L.t("Yükleniyor…", "Loading…")));
        apiGet("/me/player/recently-played?limit=40", new Callback() {
            @Override public void done(Resp r) {
                libraryList.removeAllViews();
                if (r.code != 200) { libraryList.addView(note(L.t("Son çalınanlar alınamadı (", "Couldn't load recently played (") + r.code + ")")); return; }
                try {
                    JSONArray items = new JSONObject(r.body).optJSONArray("items");
                    java.util.HashSet<String> seen = new java.util.HashSet<>();
                    for (int i = 0; items != null && i < items.length(); i++) {
                        JSONObject t = items.getJSONObject(i).optJSONObject("track");
                        if (t == null || !seen.add(t.optString("uri"))) continue;
                        JSONObject al = t.optJSONObject("album");
                        addTrackRow(t, al != null ? al.optString("uri") : null, null);
                    }
                    if (seen.isEmpty()) libraryList.addView(note(L.t("Henüz bir şey yok", "Nothing here yet")));
                } catch (Exception e) { libraryList.addView(note(L.t("Liste okunamadı", "Couldn't read the list"))); }
            }
        });
    }

    // ---------------------------------------------------------------- Sleep timer

    private View openSheet;

    private void showSleepSheet() {
        final FrameLayout dim = new FrameLayout(this);
        openSheet = dim;
        dim.setBackgroundColor(0x99000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(dim); }
        });
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(16), dp(14), dp(12));
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xF21C1C1E);
        cb.setCornerRadius(dp(22));
        card.setBackground(cb);
        card.setClickable(true);
        TextView h = text(L.t("Uyku zamanlayıcısı", "Sleep timer"), 18, Color.WHITE, "sans-serif-medium");
        h.setPadding(dp(8), 0, 0, dp(4));
        card.addView(h);
        TextView sub = text(L.t("Seçtiğiniz süre sonunda müzik duraklatılır.", "Music pauses when the time is up."), 13, 0x99FFFFFF, "sans-serif");
        sub.setPadding(dp(8), 0, 0, dp(10));
        card.addView(sub);
        int[] mins = {15, 30, 45, 60, 90, 0};
        for (final int m : mins) {
            TextView row = text(m == 0 ? L.t("Kapat", "Turn off") : m + L.t(" dakika", " minutes"), 16, m == 0 ? 0xFFFF453A : Color.WHITE, "sans-serif");
            row.setPadding(dp(10), dp(12), dp(10), dp(12));
            row.setBackground(pressBg());
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    SpotifyClient.setSleepTimer(ControllerActivity.this, m);
                    root.removeView(dim);
                    updateSleep();
                }
            });
            card.addView(row, mw());
        }
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        dim.addView(card, new FrameLayout.LayoutParams(Math.min(dm.widthPixels - dp(40), dp(340)), -2, Gravity.CENTER));
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    private void updateSleep() {
        long at = SpotifyClient.sleepAt(this);
        if (at == 0) { sleepText.setVisibility(View.GONE); return; }
        long left = Math.max(1, (at - System.currentTimeMillis() + 59999) / 60000);
        sleepText.setVisibility(View.VISIBLE);
        setT(sleepText, left + L.t(" dk", " min"));
    }

    // ---------------------------------------------------------------- Like (heart)

    private void checkLiked() {
        if (trackUri == null || trackUri.equals(likedFor)) return;
        likedFor = trackUri;
        final String u = trackUri;
        apiGet("/me/library/contains?uris=" + encQuiet(u), new Callback() {
            @Override public void done(Resp r) {
                if (!u.equals(trackUri) || r.code != 200) return;
                liked = r.body.trim().startsWith("[true");
                updateHeart();
            }
        });
    }

    private void toggleLike() {
        if (trackUri == null) return;
        liked = !liked;
        updateHeart();
        command(liked ? "PUT" : "DELETE", "/me/library?uris=" + encQuiet(trackUri), null);
    }

    private void updateHeart() {
        heartBtn.type = liked ? Glyphs.HEART_FILL : Glyphs.HEART;
        heartBtn.setColor(liked ? accent : Color.WHITE);
    }

    private static String encQuiet(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (Exception e) { return s; }
    }

    // ---------------------------------------------------------------- Idle screen (clock + weather)

    private static final long WEATHER_EVERY = 30 * 60000;

    // Idle-screen options (Settings → Idle screen). Each is an index into its list, cycled by tapping the row.
    /** No music loaded, no touch for this long → idle screen. */
    private static final long[] OPT_EMPTY = {15000, 30000, 60000, 120000, 300000};
    /** A paused song, no touch for this long → idle screen (0 = never). */
    private static final long[] OPT_PAUSED = {60000, 180000, 300000, 600000, 0};
    /** Keep the screen on while charging: minutes, -1 = always, 0 = no (the system timeout turns it off). */
    private static final int[] OPT_AWAKE = {-1, 120, 60, 30, 0};

    private int opt(String key, int def, int n) {
        int i = prefs.getInt(key, def);
        return i >= 0 && i < n ? i : def;
    }
    private boolean idleEnabled() { return opt("idleEnabled", 0, 2) == 0; }
    private boolean idleNightDim() { return opt("idleNight", 0, 2) == 0; }
    private boolean idleCoverBg() { return opt("idleBg", 0, 2) == 1; }

    private FrameLayout idle;
    private AuroraView idleAurora;
    private LinearLayout idleContent;
    private TextView idleClock, idleDate, idleNowTitle;
    private LinearLayout idleWx;
    private final List<WxChip> wxChips = new ArrayList<>();
    private static final int MAX_PLACES = 2;
    private View idleNow;
    private ImageView idleNowArt;
    private ImageView idleCover;
    private View idleDim;
    private Bitmap backdropBitmap;
    private boolean idleOn, idlePreview, weatherLoading;
    private long notPlayingSince, lastTouch, weatherAt, idleShownAt;
    private int idleMinute = -1, idlePaletteKey = -1;
    private int[] coverPalette;
    private SimpleDateFormat idleTimeFmt, idleDateFmt;

    private void buildIdle() {
        idle = new FrameLayout(this);
        idle.setBackgroundColor(Color.BLACK);
        idleAurora = new AuroraView(this);
        idleAurora.setFrameDelay(40);    // 25 fps: smooth; each frame is a 48×32 software paint + one GPU stretch
        idleAurora.setSpeed(0.35f);      // slow, calm drift
        idle.addView(idleAurora, new FrameLayout.LayoutParams(-1, -1));
        // "Blurred cover" background: the last song's backdrop, slightly enlarged so it can drift.
        idleCover = new ImageView(this);
        idleCover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        idleCover.setScaleX(1.12f);
        idleCover.setScaleY(1.12f);
        idleCover.setVisibility(View.GONE);
        idle.addView(idleCover, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x1A000000, 0x33000000, 0x8C000000}));
        idle.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        idleContent = new LinearLayout(this);
        idleContent.setOrientation(LinearLayout.VERTICAL);
        idleContent.setGravity(Gravity.CENTER_HORIZONTAL);
        idleClock = text("", land ? 104 : 92, Color.WHITE, "sans-serif-thin");
        idleClock.setIncludeFontPadding(false);
        idleClock.setShadowLayer(dp(12), 0, dp(2), 0x59000000);
        idleContent.addView(idleClock, new LinearLayout.LayoutParams(-2, -2));
        idleDate = text("", 22, 0xF2FFFFFF, "sans-serif-light");
        idleDate.setShadowLayer(dp(8), 0, dp(1), 0x59000000);
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-2, -2);
        dl.topMargin = dp(2);
        idleContent.addView(idleDate, dl);

        // Weather: one chip per place (up to MAX_PLACES), side by side in landscape.
        idleWx = new LinearLayout(this);
        idleWx.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        idleWx.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(-2, -2);
        wl.topMargin = dp(20);
        idleContent.addView(idleWx, wl);
        rebuildWxChips();
        idle.addView(idleContent, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        // Paused track, top-right: tap play to resume (the idle screen then fades away by itself).
        LinearLayout now = new LinearLayout(this);
        now.setGravity(Gravity.CENTER_VERTICAL);
        now.setPadding(dp(6), dp(6), dp(4), dp(6));
        now.setBackground(glass(20));
        idleNowArt = new ImageView(this);
        idleNowArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        idleNowArt.setBackground(round(0xFF2C2C2E, 8));
        idleNowArt.setClipToOutline(true);
        now.addView(idleNowArt, new LinearLayout.LayoutParams(dp(36), dp(36)));
        idleNowTitle = text("", 14, Color.WHITE, "sans-serif-medium");
        idleNowTitle.setSingleLine(true);
        idleNowTitle.setEllipsize(TextUtils.TruncateAt.END);
        idleNowTitle.setMaxWidth(dp(220));
        idleNowTitle.setPadding(dp(10), 0, dp(4), 0);
        now.addView(idleNowTitle, new LinearLayout.LayoutParams(-2, -2));
        now.addView(iconBtn(Glyphs.PLAY, 0.46f, new View.OnClickListener() {
            @Override public void onClick(View v) { if (!playing) togglePlay(); }
        }), new LinearLayout.LayoutParams(dp(40), dp(40)));
        idleNow = now;
        FrameLayout.LayoutParams nl = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
        nl.topMargin = nl.rightMargin = dp(18);
        idle.addView(now, nl);

        // Night dimming layer, on top of everything.
        idleDim = new View(this);
        idleDim.setBackgroundColor(Color.BLACK);
        idleDim.setAlpha(0f);
        idle.addView(idleDim, new FrameLayout.LayoutParams(-1, -1));

        idle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideIdle(); }
        });
        idle.setVisibility(View.GONE);
        root.addView(idle, new FrameLayout.LayoutParams(-1, -1));
    }

    /** Called from {@link #tick}: shows the idle screen after a quiet spell, hides it when music starts. */
    private void updateIdle() {
        long now = System.currentTimeMillis();
        if (playing) notPlayingSince = 0;
        else if (notPlayingSince == 0) notPlayingSince = now;
        if (idleOn) {
            if (playing && !idlePreview) hideIdle();
            else refreshIdle(now);
            return;
        }
        if (!idleEnabled()) return;
        long wait = trackId == null ? OPT_EMPTY[opt("idleEmpty", 1, OPT_EMPTY.length)]
                : OPT_PAUSED[opt("idlePaused", 1, OPT_PAUSED.length)];
        if (wait == 0) return;
        boolean sheet = openSheet != null && openSheet.getParent() != null;
        if (notPlayingSince != 0 && now - notPlayingSince >= wait && now - lastTouch >= wait && !sheet) showIdle();
    }

    private void showIdle() {
        idleOn = true;
        idleShownAt = System.currentTimeMillis();
        idleMinute = idlePaletteKey = -1;
        refreshIdle(System.currentTimeMillis());
        idle.animate().cancel();
        idle.setVisibility(View.VISIBLE);
        idle.setAlpha(0f);
        idle.animate().alpha(1f).setDuration(900).start();
        idleContent.setScaleX(0.96f);
        idleContent.setScaleY(0.96f);
        idleContent.animate().scaleX(1f).scaleY(1f).setDuration(1200).start();
        applyKeepScreen();
    }

    private void hideIdle() {
        if (!idleOn) return;
        idleOn = false;
        idlePreview = false;
        applyNight();
        idle.animate().cancel();
        idle.animate().alpha(0f).setDuration(600).withEndAction(new Runnable() {
            @Override public void run() { if (!idleOn) idle.setVisibility(View.GONE); }
        }).start();
        applyKeepScreen();
    }

    private void refreshIdle(long now) {
        Date d = new Date(now);
        if (idleTimeFmt == null) {
            idleTimeFmt = new SimpleDateFormat(android.text.format.DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm", Locale.getDefault());
            idleDateFmt = new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault());
        }
        setT(idleClock, idleTimeFmt.format(d));
        int minute = (int) (now / 60000);
        if (minute != idleMinute) {
            idleMinute = minute;
            idleDate.setText(idleDateFmt.format(d));
            for (WxChip c : wxChips) c.tick(now);
            // Drift a little every minute so nothing sits on the same pixels for hours.
            java.util.Random r = new java.util.Random(minute);
            idleContent.animate().translationX((r.nextFloat() - 0.5f) * dp(36))
                    .translationY((r.nextFloat() - 0.5f) * dp(24)).setDuration(4000).start();
            int hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
            applyIdleBg();
            if (idleCover.getVisibility() == View.VISIBLE)
                idleCover.animate().translationX((r.nextFloat() - 0.5f) * dp(40))
                        .translationY((r.nextFloat() - 0.5f) * dp(24)).setDuration(20000).start();
            applyNight();
            applyKeepScreen();
            // Paused track → its cover colors; otherwise colors for the time of day.
            int key = trackId != null && coverPalette != null ? 100 + (artUrl == null ? 0 : artUrl.hashCode() & 0xFF) : hour;
            if (key != idlePaletteKey) {
                idlePaletteKey = key;
                idleAurora.setColors(key >= 100 ? coverPalette : timePalette(hour));
            }
        }
        if (trackId != null) {
            idleNow.setVisibility(View.VISIBLE);
            setT(idleNowTitle, artistName.isEmpty() ? trackName : trackName + "  ·  " + artistName);
            if (idleNowArt.getTag() != artBitmap) { idleNowArt.setTag(artBitmap); idleNowArt.setImageBitmap(artBitmap); }
        } else idleNow.setVisibility(View.GONE);
        if (now - weatherAt > WEATHER_EVERY) loadWeather();
    }

    /** Background: the last song's blurred cover if chosen (and there is one), else the moving colors. */
    private void applyIdleBg() {
        boolean cover = idleCoverBg() && backdropBitmap != null;
        if (cover && idleCover.getTag() != backdropBitmap) {
            BitmapDrawable d = new BitmapDrawable(getResources(), backdropBitmap);
            d.setFilterBitmap(true);
            idleCover.setImageDrawable(d);
            idleCover.setTag(backdropBitmap);
        }
        idleCover.setVisibility(cover ? View.VISIBLE : View.GONE);
        idleAurora.setVisibility(cover ? View.GONE : View.VISIBLE);   // the aurora only animates while shown
    }

    /** Night dimming (22:00–07:00): a dark layer plus the lowest backlight, only while the idle screen is up. */
    private void applyNight() {
        int h = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY);
        boolean night = idleOn && idleNightDim() && (h >= 22 || h < 7);
        idleDim.animate().alpha(night ? 0.45f : 0f).setDuration(1500).start();
        android.view.WindowManager.LayoutParams lp = getWindow().getAttributes();
        float want = night ? 0.02f : android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        if (lp.screenBrightness != want) {
            lp.screenBrightness = want;
            getWindow().setAttributes(lp);
        }
    }

    /** Idle sheet's "Show now": idle screen right away, staying up even while music plays until tapped. */
    private void previewIdle() {
        idlePreview = true;
        if (idleOn) refreshIdle(System.currentTimeMillis()); else showIdle();
    }

    private static int[] timePalette(int hour) {
        if (hour >= 6 && hour < 11) return new int[]{0xFF2E86AB, 0xFFF6AE2D, 0xFF86BBD8, 0xFF33658A, 0xFFF26419};
        if (hour >= 11 && hour < 17) return new int[]{0xFF1E88E5, 0xFF26C6DA, 0xFF5C6BC0, 0xFF00897B, 0xFF42A5F5};
        if (hour >= 17 && hour < 21) return new int[]{0xFFE76F51, 0xFF9D4EDD, 0xFFF4A261, 0xFF6A4C93, 0xFFD1495B};
        return new int[]{0xFF283593, 0xFF4527A0, 0xFF1565C0, 0xFF00695C, 0xFF6A1B9A};
    }

    /** Saved weather places (up to {@link #MAX_PLACES}), as JSON in prefs. */
    private List<Weather.Place> places() {
        List<Weather.Place> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("wxPlaces", "[]"));
            for (int i = 0; i < a.length() && out.size() < MAX_PLACES; i++) {
                JSONObject o = a.getJSONObject(i);
                Weather.Place p = new Weather.Place();
                p.name = o.optString("name");
                p.detail = o.optString("detail");
                p.lat = o.getDouble("lat");
                p.lon = o.getDouble("lon");
                out.add(p);
            }
        } catch (Exception ignored) { }
        return out;
    }

    private void savePlaces(List<Weather.Place> ps) {
        JSONArray a = new JSONArray();
        try {
            for (Weather.Place p : ps)
                a.put(new JSONObject().put("name", p.name).put("detail", p.detail).put("lat", p.lat).put("lon", p.lon));
        } catch (Exception ignored) { }
        prefs.edit().putString("wxPlaces", a.toString()).apply();
        rebuildWxChips();
        weatherAt = 0;
        loadWeather();
    }

    private void rebuildWxChips() {
        idleWx.removeAllViews();
        wxChips.clear();
        List<Weather.Place> ps = places();
        int n = Math.max(1, ps.size());
        for (int i = 0; i < n; i++) {
            WxChip c = new WxChip(this, i < ps.size() ? ps.get(i).name : null);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) { if (land) lp.leftMargin = dp(12); else lp.topMargin = dp(10); }
            idleWx.addView(c, lp);
            wxChips.add(c);
        }
    }

    private void loadWeather() {
        if (weatherLoading) return;
        weatherAt = System.currentTimeMillis();
        final List<Weather.Place> ps = places();
        if (ps.isEmpty()) return;   // the single chip already says "tap to choose a place"
        weatherLoading = true;
        images.execute(new Runnable() {
            @Override public void run() {
                final Weather.Now[] got = new Weather.Now[ps.size()];
                boolean any = false;
                for (int i = 0; i < got.length; i++) {
                    try { got[i] = Weather.fetch(ps.get(i).lat, ps.get(i).lon); any = true; }
                    catch (Exception e) { android.util.Log.w("Kara", "weather", e); }
                }
                final boolean ok = any;
                main.post(new Runnable() {
                    @Override public void run() {
                        weatherLoading = false;
                        if (!ok) weatherAt = System.currentTimeMillis() - WEATHER_EVERY + 120000;   // retry in 2 min
                        for (int i = 0; i < got.length && i < wxChips.size(); i++) wxChips.get(i).show(got[i]);
                    }
                });
            }
        });
    }

    /** Weather chip on the idle screen: icon, temperature, condition, place (+ its local time if it differs). */
    private final class WxChip extends LinearLayout {
        final Glyphs.GlyphView icon;
        final TextView temp, cond, place;
        final String name;
        Weather.Now now;

        WxChip(Context c, String name) {
            super(c);
            this.name = name;
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(14), dp(8), dp(18), dp(8));
            setBackground(round(0x1FFFFFFF, 22));
            icon = new Glyphs.GlyphView(c, Glyphs.LOCATION);
            icon.scale = 0.78f;
            addView(icon, new LayoutParams(dp(38), dp(38)));
            temp = text("", 28, Color.WHITE, "sans-serif-light");
            LayoutParams tl = new LayoutParams(-2, -2);
            tl.leftMargin = dp(8);
            addView(temp, tl);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            cond = text(name == null ? L.t("Hava durumu", "Weather") : "…", 15, Color.WHITE, "sans-serif-medium");
            place = text(name == null ? L.t("Konum seçmek için dokunun", "Tap to choose a place") : name, 13, 0xB3FFFFFF, "sans-serif");
            col.addView(cond);
            col.addView(place);
            LayoutParams cl = new LayoutParams(-2, -2);
            cl.leftMargin = dp(12);
            addView(col, cl);
            setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) { showPlaceSheet(); }
            });
        }

        void show(Weather.Now w) {
            if (w == null) {
                if (now == null) cond.setText(L.t("Hava durumu alınamadı", "Weather unavailable"));
                return;
            }
            now = w;
            icon.type = Weather.glyph(w.code, w.day);
            icon.invalidate();
            temp.setText(Math.round(w.temp) + "°");
            cond.setText(Weather.describe(w.code));
            tick(System.currentTimeMillis());
        }

        /** Place line; adds the place's own clock when it's in another time zone (e.g. Cardiff). */
        void tick(long t) {
            if (now == null) return;
            String s = name;
            if (now.utcOffset != java.util.TimeZone.getDefault().getOffset(t) / 1000) {
                SimpleDateFormat f = new SimpleDateFormat(android.text.format.DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm a", Locale.getDefault());
                f.setTimeZone(java.util.TimeZone.getTimeZone("GMT"));
                s += "  ·  " + f.format(new Date(t + now.utcOffset * 1000L));
            }
            place.setText(s + "   ↑" + Math.round(now.hi) + "°  ↓" + Math.round(now.lo) + "°");
        }
    }

    /** Idle screen settings: each row shows its value; tapping it steps to the next choice. */
    private void showIdleSheet() {
        final FrameLayout dim = new FrameLayout(this);
        if (openSheet != null) root.removeView(openSheet);
        openSheet = dim;
        dim.setBackgroundColor(0x99000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(dim); }
        });
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(16), dp(14), dp(12));
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xF21C1C1E);
        cb.setCornerRadius(dp(22));
        card.setBackground(cb);
        card.setClickable(true);
        TextView h = text(L.t("Boşta ekranı", "Idle screen"), 18, Color.WHITE, "sans-serif-medium");
        h.setPadding(dp(8), 0, 0, dp(4));
        card.addView(h);
        TextView sub = text(L.t("Müzik çalmazken saat, tarih ve hava durumu. Değiştirmek için satıra dokunun.",
                "Clock, date and weather while no music plays. Tap a row to change it."), 13, 0x99FFFFFF, "sans-serif");
        sub.setPadding(dp(8), 0, 0, dp(8));
        card.addView(sub);

        optionRow(card, L.t("Boşta ekranı", "Idle screen"), "idleEnabled", 0,
                new String[]{L.t("Açık", "On"), L.t("Kapalı", "Off")});
        optionRow(card, L.t("Müzik yokken açılır", "Opens with no music after"), "idleEmpty", 1,
                new String[]{L.t("15 sn", "15 s"), L.t("30 sn", "30 s"), L.t("1 dk", "1 min"), L.t("2 dk", "2 min"), L.t("5 dk", "5 min")});
        optionRow(card, L.t("Duraklatınca açılır", "Opens when paused after"), "idlePaused", 1,
                new String[]{L.t("1 dk", "1 min"), L.t("3 dk", "3 min"), L.t("5 dk", "5 min"), L.t("10 dk", "10 min"), L.t("Hiç", "Never")});
        optionRow(card, L.t("Şarjdayken ekran açık", "Screen on while charging"), "idleAwake", 0,
                new String[]{L.t("Sürekli", "Always"), L.t("2 saat", "2 hours"), L.t("1 saat", "1 hour"), L.t("30 dk", "30 min"),
                        L.t("Hayır", "No")});
        optionRow(card, L.t("Arka plan", "Background"), "idleBg", 0,
                new String[]{L.t("Hareketli renkler", "Moving colors"), L.t("Bulanık kapak", "Blurred cover")});
        optionRow(card, L.t("Gece karartma (22–07)", "Dim at night (22–07)"), "idleNight", 0,
                new String[]{L.t("Açık", "On"), L.t("Kapalı", "Off")});

        TextView show = text(L.t("Şimdi göster", "Show now"), 16, accent, "sans-serif-medium");
        show.setPadding(dp(10), dp(12), dp(10), dp(8));
        show.setBackground(pressBg());
        show.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(dim); openSheet = null; previewIdle(); }
        });
        card.addView(show, mw());

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(card);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(Math.min(dm.widthPixels - dp(40), dp(420)), -2, Gravity.CENTER);
        cl.topMargin = cl.bottomMargin = dp(12);
        dim.addView(sv, cl);
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    /** "Label ........ value" row; a tap stores the next choice and applies it at once. */
    private void optionRow(LinearLayout card, String label, final String key, final int def, final String[] values) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(11), dp(10), dp(11));
        row.setBackground(pressBg());
        row.addView(text(label, 16, Color.WHITE, "sans-serif"), new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView v = text(values[opt(key, def, values.length)], 15, accent, "sans-serif-medium");
        row.addView(v, new LinearLayout.LayoutParams(-2, -2));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                int next = (opt(key, def, values.length) + 1) % values.length;
                prefs.edit().putInt(key, next).apply();
                if (key.equals("tnFix")) applyTnFix();
                v.setText(values[next]);
                if (!idleEnabled()) hideIdle();
                applyKeepScreen();
            }
        });
        card.addView(row, mw());
    }

    /** Weather places: list with remove, plus a city search (Open-Meteo geocoding) to add one. */
    private void showPlaceSheet() {
        final FrameLayout dim = new FrameLayout(this);
        if (openSheet != null) root.removeView(openSheet);
        openSheet = dim;
        dim.setBackgroundColor(0x99000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideKeyboardOf(v); root.removeView(dim); }
        });
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(16), dp(14), dp(12));
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xF21C1C1E);
        cb.setCornerRadius(dp(22));
        card.setBackground(cb);
        card.setClickable(true);
        TextView h = text(L.t("Hava durumu konumları", "Weather locations"), 18, Color.WHITE, "sans-serif-medium");
        h.setPadding(dp(8), 0, 0, dp(4));
        card.addView(h);
        final List<Weather.Place> ps = places();
        TextView sub = text(L.t("Boşta ekranında en fazla " + MAX_PLACES + " şehrin hava durumu gösterilir.",
                "The idle screen shows the weather for up to " + MAX_PLACES + " cities."), 13, 0x99FFFFFF, "sans-serif");
        sub.setPadding(dp(8), 0, 0, dp(8));
        card.addView(sub);

        for (int i = 0; i < ps.size(); i++) {
            final int idx = i;
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(6), dp(4), dp(6));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text(ps.get(i).name, 16, Color.WHITE, "sans-serif"));
            if (ps.get(i).detail != null && !ps.get(i).detail.isEmpty()) col.addView(text(ps.get(i).detail, 12, 0x99FFFFFF, "sans-serif"));
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView rm = text(L.t("Kaldır", "Remove"), 14, 0xFFFF453A, "sans-serif-medium");
            rm.setPadding(dp(12), dp(8), dp(12), dp(8));
            rm.setBackground(pressBg());
            rm.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    ps.remove(idx);
                    root.removeView(dim);
                    openSheet = null;
                    savePlaces(ps);
                    showPlaceSheet();
                }
            });
            row.addView(rm);
            card.addView(row, mw());
        }

        if (ps.size() < MAX_PLACES) {
            LinearLayout box = new LinearLayout(this);
            box.setGravity(Gravity.CENTER_VERTICAL);
            box.setBackground(round(0x1FFFFFFF, 12));
            box.setPadding(dp(12), 0, dp(4), 0);
            final android.widget.EditText q = new android.widget.EditText(this);
            q.setHint(ps.isEmpty() ? L.t("Şehir ekle, ör. Bursa", "Add a city, e.g. London") : L.t("İkinci şehir, ör. Cardiff", "Second city, e.g. Cardiff"));
            q.setHintTextColor(0x80FFFFFF);
            q.setTextColor(Color.WHITE);
            q.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            q.setBackground(null);
            q.setSingleLine(true);
            q.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
                    | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            box.addView(q, new LinearLayout.LayoutParams(0, dp(44), 1f));
            final TextView go = pillButton(L.t("Ara", "Search"), Color.BLACK, Color.WHITE);
            go.setPadding(dp(16), dp(6), dp(16), dp(6));
            box.addView(go, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-1, dp(48));
            bl.topMargin = dp(6);
            card.addView(box, bl);

            final LinearLayout results = new LinearLayout(this);
            results.setOrientation(LinearLayout.VERTICAL);
            results.setPadding(0, dp(6), 0, 0);
            ScrollView sv = new ScrollView(this);
            sv.addView(results);
            card.addView(sv, new LinearLayout.LayoutParams(-1, -2));

            final Runnable search = new Runnable() {
                @Override public void run() {
                    final String s = q.getText().toString().trim();
                    if (s.length() < 2) return;
                    hideKeyboardOf(q);
                    results.removeAllViews();
                    results.addView(note(L.t("Aranıyor…", "Searching…")));
                    images.execute(new Runnable() {
                        @Override public void run() {
                            List<Weather.Place> found = null;
                            try { found = Weather.search(s); } catch (Exception e) { android.util.Log.w("Kara", "place search", e); }
                            final List<Weather.Place> f = found;
                            main.post(new Runnable() {
                                @Override public void run() {
                                    results.removeAllViews();
                                    if (f == null) { results.addView(note(L.t("Bağlantı hatası", "Connection error"))); return; }
                                    if (f.isEmpty()) { results.addView(note(L.t("Sonuç yok", "No results"))); return; }
                                    for (final Weather.Place p : f) {
                                        LinearLayout row = new LinearLayout(ControllerActivity.this);
                                        row.setOrientation(LinearLayout.VERTICAL);
                                        row.setPadding(dp(10), dp(8), dp(10), dp(8));
                                        row.setBackground(pressBg());
                                        row.addView(text(p.name, 16, Color.WHITE, "sans-serif"));
                                        if (!p.detail.isEmpty()) row.addView(text(p.detail, 12, 0x99FFFFFF, "sans-serif"));
                                        row.setOnClickListener(new View.OnClickListener() {
                                            @Override public void onClick(View v) {
                                                ps.add(p);
                                                root.removeView(dim);
                                                openSheet = null;
                                                savePlaces(ps);
                                            }
                                        });
                                        results.addView(row, mw());
                                    }
                                }
                            });
                        }
                    });
                }
            };
            go.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { search.run(); } });
            q.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                @Override public boolean onEditorAction(TextView v, int id, android.view.KeyEvent e) { search.run(); return true; }
            });
        }
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        FrameLayout.LayoutParams cl = new FrameLayout.LayoutParams(Math.min(dm.widthPixels - dp(40), dp(380)), -2,
                Gravity.CENTER_HORIZONTAL | Gravity.TOP);
        cl.topMargin = dp(24);
        dim.addView(card, cl);
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        lastTouch = System.currentTimeMillis();
        return super.dispatchTouchEvent(e);
    }

    @Override public boolean dispatchKeyEvent(android.view.KeyEvent e) {
        lastTouch = System.currentTimeMillis();
        return super.dispatchKeyEvent(e);
    }

    // ---------------------------------------------------------------- Full-screen display

    private void buildDisplay() {
        display = new FrameLayout(this);
        display.setBackgroundColor(Color.BLACK);
        aurora = new AuroraView(this);
        display.addView(aurora, new FrameLayout.LayoutParams(-1, -1));
        View shade = new View(this);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x33000000, 0x4D000000, 0xA6000000}));
        display.addView(shade, new FrameLayout.LayoutParams(-1, -1));

        android.util.DisplayMetrics m = getResources().getDisplayMetrics();
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(land ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(48), dp(40), dp(48), dp(40));
        displayArt = new ImageView(this);
        displayArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        displayArt.setBackground(round(0xFF2C2C2E, 18));
        displayArt.setClipToOutline(true);
        displayArt.setElevation(dp(24));
        int size = land ? m.heightPixels - dp(100) : m.widthPixels - dp(110);
        LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(size, size);
        if (land) al.rightMargin = dp(48); else al.bottomMargin = dp(36);
        c.addView(displayArt, al);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        displayTitle = text("", land ? 40 : 34, Color.WHITE, "sans-serif-medium");
        displayTitle.setMaxLines(3);
        displayTitle.setEllipsize(TextUtils.TruncateAt.END);
        displayTitle.setGravity(land ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        displayTitle.setShadowLayer(dp(8), 0, dp(2), 0x80000000);
        displayArtist = text("", land ? 24 : 22, 0xCCFFFFFF, "sans-serif");
        displayArtist.setMaxLines(2);
        displayArtist.setEllipsize(TextUtils.TruncateAt.END);
        displayArtist.setGravity(land ? Gravity.START : Gravity.CENTER_HORIZONTAL);
        t.addView(displayTitle, mw());
        LinearLayout.LayoutParams dl = mw();
        dl.topMargin = dp(8);
        t.addView(displayArtist, dl);
        c.addView(t, land ? new LinearLayout.LayoutParams(0, -2, 1f) : new LinearLayout.LayoutParams(-1, -2));
        display.addView(c, new FrameLayout.LayoutParams(-1, -1));

        displayBar = new View(this) {
            private final Paint p = new Paint();
            @Override protected void onDraw(Canvas cv) {
                p.setColor(0x33FFFFFF);
                cv.drawRect(0, 0, getWidth(), getHeight(), p);
                p.setColor(0xCCFFFFFF);
                cv.drawRect(0, 0, getWidth() * (durationMs == 0 ? 0 : currentPos() / (float) durationMs), getHeight(), p);
            }
        };
        display.addView(displayBar, new FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM));
        display.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showDisplay(false); }
        });
        display.setVisibility(View.GONE);
        root.addView(display, new FrameLayout.LayoutParams(-1, -1));
    }

    private void showDisplay(boolean on) {
        display.setVisibility(on ? View.VISIBLE : View.GONE);
        if (on) {
            display.setAlpha(0f);
            display.animate().alpha(1f).setDuration(250).start();
            updateDisplay();
        }
        applyKeepScreen();
    }

    private void updateDisplay() {
        if (display == null || display.getVisibility() != View.VISIBLE) return;
        displayTitle.setText(trackName.isEmpty() ? L.t("Hiçbir şey çalmıyor", "Nothing playing") : trackName);
        displayArtist.setText(artistName);
        if (artBitmap == null) { displayArt.setImageDrawable(null); displayArt.setTag(null); } else crossfade(displayArt, artBitmap);
        aurora.setPlaying(playing);
        displayBar.invalidate();
    }

    /** Keep the screen on in display mode, and on the idle screen for the chosen time — only while charging. */
    private void applyKeepScreen() {
        int awake = OPT_AWAKE[opt("idleAwake", 0, OPT_AWAKE.length)];
        boolean idleAwake = idleOn && (awake < 0 || (awake > 0 && System.currentTimeMillis() - idleShownAt < awake * 60000L));
        boolean on = plugged && (idleAwake || (display != null && display.getVisibility() == View.VISIBLE));
        if (on) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private final android.content.BroadcastReceiver power = new android.content.BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            plugged = i.getIntExtra(android.os.BatteryManager.EXTRA_PLUGGED, 0) != 0;
            applyKeepScreen();
        }
    };

    // ================================================================ setup + login screen

    private android.widget.EditText clientIdBox;

    private void buildLogin() {
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.CENTER_HORIZONTAL);
        l.setPadding(dp(32), dp(36), dp(32), dp(36));
        sv.addView(l, new FrameLayout.LayoutParams(-1, -2));

        Glyphs.GlyphView logo = new Glyphs.GlyphView(this, Glyphs.SPEAKER);
        logo.color = GREEN;
        logo.scale = 0.6f;
        l.addView(logo, new LinearLayout.LayoutParams(dp(64), dp(64)));
        TextView t = text("Kara Controller", 26, Color.WHITE, "sans-serif-medium");
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(12), 0, dp(6));
        l.addView(t);
        TextView d = text(L.t("Telefonunuzda veya bilgisayarınızda çalan Spotify'ı buradan görün ve kontrol edin. Ses bu cihazdan çıkmaz.",
                "See and control the Spotify playing on your phone or computer. No sound plays on this device."),
                15, 0xFFAEAEB2, "sans-serif");
        d.setGravity(Gravity.CENTER);
        d.setMaxWidth(dp(460));
        l.addView(d);

        // Step 1: the user's own Spotify app (Client ID)
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(glass(18));
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        TextView s1 = text(L.t("1 · Spotify uygulamanızı bağlayın", "1 · Connect your Spotify app"), 16, Color.WHITE, "sans-serif-medium");
        card.addView(s1);
        TextView how = text(L.t(
                "developer.spotify.com/dashboard adresinde ücretsiz bir uygulama oluşturun (API: Web API) ve Redirect URI olarak şunu ekleyin:",
                "Create a free app at developer.spotify.com/dashboard (API: Web API) and add this Redirect URI:"),
                13, 0xB3FFFFFF, "sans-serif");
        how.setPadding(0, dp(6), 0, dp(6));
        card.addView(how);
        TextView uri = text(REDIRECT, 14, GREEN, "monospace");
        uri.setTextIsSelectable(true);
        card.addView(uri);
        TextView paste = text(L.t("Sonra uygulamanın Client ID'sini buraya yazın:", "Then enter the app's Client ID here:"),
                13, 0xB3FFFFFF, "sans-serif");
        paste.setPadding(0, dp(10), 0, dp(6));
        card.addView(paste);
        clientIdBox = new android.widget.EditText(this);
        clientIdBox.setSingleLine(true);
        clientIdBox.setHint(L.t("Client ID (32 karakter)", "Client ID (32 characters)"));
        clientIdBox.setHintTextColor(0x66FFFFFF);
        clientIdBox.setTextColor(Color.WHITE);
        clientIdBox.setTypeface(Typeface.MONOSPACE);
        clientIdBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        clientIdBox.setBackground(round(0x26FFFFFF, 10));
        clientIdBox.setPadding(dp(12), dp(10), dp(12), dp(10));
        clientIdBox.setText(client().clientId());
        clientIdBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        clientIdBox.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        card.addView(clientIdBox, mw());
        TextView tip = text(L.t("İpucu: Uzun kodu yazmak zorsa \"Telefon veya bilgisayardan giriş yap\"ı seçin; Client ID'yi oradan da girebilirsiniz.",
                "Tip: if typing the long ID is a pain, choose \"Sign in from phone or computer\" — you can enter the Client ID there too."),
                12, 0x80FFFFFF, "sans-serif");
        tip.setPadding(0, dp(8), 0, 0);
        card.addView(tip);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(Math.min(getResources().getDisplayMetrics().widthPixels - dp(64), dp(520)), -2);
        cl.topMargin = dp(22);
        l.addView(card, cl);

        // Step 2: sign in
        TextView s2 = text(L.t("2 · Spotify ile giriş yapın", "2 · Sign in with Spotify"), 16, Color.WHITE, "sans-serif-medium");
        s2.setGravity(Gravity.CENTER);
        s2.setPadding(0, dp(22), 0, dp(4));
        l.addView(s2);
        TextView btn = text(L.t("Bu cihazda giriş yap", "Sign in on this device"), 17, Color.BLACK, "sans-serif-medium");
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(28), dp(14), dp(28), dp(14));
        btn.setBackground(round(GREEN, 26));
        btn.setOnTouchListener(PRESS);
        btn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beginLogin(false); }
        });
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
        bl.topMargin = dp(10);
        l.addView(btn, bl);
        TextView other = text(L.t("Telefon veya bilgisayardan giriş yap", "Sign in from phone or computer"), 15, GREEN, "sans-serif-medium");
        other.setGravity(Gravity.CENTER);
        other.setPadding(dp(16), dp(14), dp(16), dp(6));
        other.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { beginLogin(true); }
        });
        l.addView(other);
        loginStatus = text("", 14, 0xFFFF9F0A, "sans-serif");
        loginStatus.setGravity(Gravity.CENTER);
        loginStatus.setPadding(0, dp(12), 0, 0);
        loginStatus.setMaxWidth(dp(480));
        loginStatus.setTextIsSelectable(true);
        l.addView(loginStatus);
        TextView prem = text(L.t("Uzaktan kontrol için Spotify Premium gerekir.", "Remote control requires Spotify Premium."),
                12, 0x66FFFFFF, "sans-serif");
        prem.setGravity(Gravity.CENTER);
        prem.setPadding(0, dp(18), 0, 0);
        l.addView(prem);
        loginView = sv;
        root.addView(sv, new FrameLayout.LayoutParams(-1, -1));
    }

    private SpotifyClient client() { return SpotifyClient.get(this); }

    private String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return ""; }
    }

    // ================================================================ login (PKCE + local server)

    /**
     * Login finished elsewhere and the redirect URL (…/callback?code=…&state=…) is handed to us as an
     * intent extra, e.g. {@code adb shell am start -n …/.ControllerActivity --es callback "<url>"}.
     * The PKCE verifier never leaves this device, so the code is useless anywhere else.
     */
    private void handleCallbackExtra(Intent i) {
        final String cb = i == null ? null : i.getStringExtra("callback");
        if (cb == null) return;
        String err = acceptCallback(cb);
        if (err != null) { postLoginError(err); return; }
        closeServer();
    }

    /** Validates a pasted/forwarded redirect URL and starts the token exchange. Returns an error or null. */
    private String acceptCallback(String url) {
        Uri u = Uri.parse(url.trim());
        String code = u.getQueryParameter("code"), state = u.getQueryParameter("state"), err = u.getQueryParameter("error");
        final String verifier = prefs.getString("verifier", null);
        if (err != null) return L.t("Giriş iptal edildi: ", "Sign-in was cancelled: ") + err;
        if (code == null || verifier == null || !String.valueOf(state).equals(prefs.getString("state", "")))
            return L.t("Giriş bağlantısı geçersiz veya eski. Tekrar deneyin.", "That sign-in link is invalid or old. Please try again.");
        final String fc = code;
        main.post(new Runnable() {
            @Override public void run() {
                loginStatus.setTextColor(0xFFAEAEB2);
                loginStatus.setText(L.t("Giriş tamamlanıyor…", "Finishing sign-in…"));
            }
        });
        net.execute(new Runnable() { @Override public void run() { exchangeCode(fc, verifier); } });
        return null;
    }

    private static String challenge;

    /** Spotify authorize URL for the current login session (current Client ID). */
    private String authUrl() throws Exception {
        return "https://accounts.spotify.com/authorize?client_id=" + enc(client().clientId())
                + "&response_type=code&redirect_uri=" + enc(REDIRECT)
                + "&code_challenge_method=S256&code_challenge=" + challenge
                + "&scope=" + enc(SCOPES) + "&state=" + prefs.getString("state", "");
    }

    /**
     * Starts a login session. {@code fromOtherDevice}: also listen on the Wi-Fi address so a phone or
     * computer on the same network can open a small helper page (enter Client ID, sign in, paste the
     * final address back). Otherwise only 127.0.0.1 is used and this device's browser is opened.
     */
    private void beginLogin(boolean fromOtherDevice) {
        String typed = clientIdBox.getText().toString().trim();
        if (SpotifyClient.validClientId(typed)) client().setClientId(typed);
        else if (!typed.isEmpty() || !fromOtherDevice) {
            loginStatus.setTextColor(0xFFFF453A);
            loginStatus.setText(typed.isEmpty()
                    ? L.t("Önce Client ID'yi girin.", "Enter your Client ID first.")
                    : L.t("Client ID 32 karakterlik bir koddur (0-9, a-f). Kontrol edip tekrar deneyin.",
                          "A Client ID is a 32-character code (0-9, a-f). Please check it and try again."));
            return;
        }
        hideKeyboardOf(clientIdBox);
        try {
            byte[] rnd = new byte[48];
            new SecureRandom().nextBytes(rnd);
            String verifier = b64(rnd);
            challenge = b64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")));
            byte[] st = new byte[16];
            new SecureRandom().nextBytes(st);
            prefs.edit().putString("verifier", verifier).putString("state", b64(st)).commit();
            pairKey = fromOtherDevice ? newPairKey() : null;
            badRequests = 0;
            if (!startServer(fromOtherDevice)) {
                loginStatus.setTextColor(0xFFFF453A);
                loginStatus.setText(L.t("Giriş dinleyicisi başlatılamadı. Uygulamayı kapatıp tekrar deneyin.",
                        "Couldn't start the sign-in listener. Close the app and try again."));
                return;
            }
            loginStatus.setTextColor(0xFFAEAEB2);
            if (fromOtherDevice) {
                String ip = wifiAddress();
                loginStatus.setText(ip == null
                        ? L.t("Bu cihaz bir Wi-Fi ağına bağlı değil.", "This device isn't connected to Wi-Fi.")
                        : L.t("Aynı Wi-Fi ağındaki telefon veya bilgisayarın tarayıcısında şu adresi açın:\n",
                              "On a phone or computer on the same Wi-Fi, open this address in a browser:\n")
                          + "http://" + ip + ":" + PORT + "/" + pairKey + "\n"
                          + L.t("10 dakika geçerli · Yalnızca kendi ev ağınızda kullanın.", "Valid for 10 minutes · Use only on your own home network."));
            } else {
                loginStatus.setText(L.t("Tarayıcıda Spotify giriş sayfası açılıyor…", "Opening the Spotify sign-in page in the browser…"));
                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(authUrl()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            }
        } catch (Exception e) {
            loginStatus.setTextColor(0xFFFF453A);
            loginStatus.setText(L.t("Giriş başlatılamadı: ", "Couldn't start sign-in: ") + e.getMessage());
        }
    }

    private void hideKeyboardOf(View v) {
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    /** First IPv4 address of a non-loopback interface (the Wi-Fi address on a tablet), or null. */
    private static String wifiAddress() {
        try {
            String fallback = null;
            for (java.net.NetworkInterface ni : java.util.Collections.list(java.net.NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (InetAddress a : java.util.Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof java.net.Inet4Address) || a.isLoopbackAddress()) continue;
                    if (ni.getName().startsWith("wlan")) return a.getHostAddress();
                    if (fallback == null && a.isSiteLocalAddress()) fallback = a.getHostAddress();
                }
            }
            return fallback;
        } catch (Exception e) { return null; }
    }

    private static ServerSocket server;

    private static void closeServer() {
        synchronized (ControllerActivity.class) {
            try { if (server != null) server.close(); } catch (Exception ignored) { }
            server = null;
        }
    }

    /**
     * Small HTTP server for the OAuth redirect (and, when {@code lan}, the helper page).
     * Binds synchronously (on a helper thread, waited for) so we know it is really listening.
     * Runs until a sign-in succeeds or 10 minutes pass.
     */
    private boolean startServer(final boolean lan) {
        closeServer();
        final ServerSocket[] holder = new ServerSocket[1];
        Thread binder = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    ServerSocket s = new ServerSocket();
                    s.setReuseAddress(true);
                    s.bind(lan ? new java.net.InetSocketAddress(PORT)
                            : new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), PORT), 8);
                    holder[0] = s;
                } catch (Exception e) {
                    android.util.Log.w("KaraController", "bind failed: " + e);
                }
            }
        });
        binder.start();
        try { binder.join(3000); } catch (InterruptedException ignored) { }
        final ServerSocket bound = holder[0];
        if (bound == null) return false;
        synchronized (ControllerActivity.class) { server = bound; }
        final long until = System.currentTimeMillis() + 10 * 60 * 1000;
        new Thread(new Runnable() {
            @Override public void run() {
                ServerSocket ss = bound;
                try {
                    while (System.currentTimeMillis() < until) {
                        ss.setSoTimeout((int) Math.max(1000, until - System.currentTimeMillis()));
                        Socket s = ss.accept();
                        try {
                            if (serve(s)) break;
                        } catch (Exception ignored) {
                            try { s.close(); } catch (Exception ignored2) { }
                        }
                    }
                } catch (java.net.SocketTimeoutException e) {
                    postLoginError(L.t("Giriş süresi doldu. Tekrar deneyin.", "Sign-in timed out. Please try again."));
                } catch (Exception ignored) {
                    // closed on purpose
                } finally {
                    try { ss.close(); } catch (Exception ignored) { }
                    synchronized (ControllerActivity.class) { if (server == ss) server = null; }
                }
            }
        }).start();
        return true;
    }

    /** One-time pairing key: the helper page only answers under /KEY, so other devices on the network can't use it. */
    private static String pairKey;
    private static int badRequests;

    private static String newPairKey() {
        String abc = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";   // no 0/O or 1/I look-alikes
        SecureRandom r = new SecureRandom();
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < 6; i++) b.append(abc.charAt(r.nextInt(abc.length())));
        return b.toString();
    }

    /** Handles one request. Returns true when sign-in has been handed to the token exchange. */
    private boolean serve(Socket s) throws Exception {
        s.setSoTimeout(5000);   // browsers may open idle "preconnect" sockets
        java.io.InputStream raw = s.getInputStream();
        String line = readLine(raw);
        if (line == null) { s.close(); return false; }
        String[] parts = line.split(" ");
        if (parts.length < 2 || !(parts[0].equals("GET") || parts[0].equals("POST"))) { respond(s, 400, "", null); return false; }
        int length = 0;
        for (String h; (h = readLine(raw)) != null && !h.isEmpty(); ) {
            if (h.regionMatches(true, 0, "Content-Length:", 0, 15)) {
                try { length = Integer.parseInt(h.substring(15).trim()); } catch (NumberFormatException ignored) { }
            }
        }
        if (length > 8192) { respond(s, 400, "", null); return false; }
        String body = "";
        if (parts[0].equals("POST") && length > 0) {
            byte[] b = new byte[length];
            int off = 0;
            while (off < length) { int n = raw.read(b, off, length - off); if (n < 0) break; off += n; }
            body = new String(b, 0, off, "UTF-8");
        }
        Uri u = Uri.parse("http://x" + parts[1]);
        Uri form = Uri.parse("http://x/?" + body);
        String path = u.getPath() == null ? "/" : u.getPath();

        // OAuth redirect from this device's own browser (or a computer through `adb forward`).
        // Safe without the pairing key: it only completes a sign-in this device started (state + PKCE).
        if (path.equals("/callback")) {
            String err = acceptCallback("http://x" + parts[1]);
            respond(s, 200, err == null ? donePage() : page("<p class=err>" + html(err) + "</p>"), null);
            return err == null;
        }

        String key = pairKey;
        String prefix = key == null ? null : "/" + key;
        if (prefix == null || !(path.equals(prefix) || path.startsWith(prefix + "/"))) {
            // Wrong or missing key. Too many wrong guesses → stop listening altogether.
            if (!path.equals("/favicon.ico") && ++badRequests > 20) {
                closeServer();
                postLoginError(L.t("Çok fazla hatalı istek geldi, giriş durduruldu. Tekrar deneyin.",
                        "Too many wrong requests — sign-in was stopped. Please try again."));
            }
            respond(s, 404, page("<p>" + L.t("Tabletteki adresin tamamını (sondaki kod dahil) açın.",
                    "Open the full address shown on the tablet, including the code at the end.") + "</p>"), null);
            return false;
        }
        String sub = path.substring(prefix.length());
        if (sub.isEmpty() || sub.equals("/")) { respond(s, 200, helperPage(null), null); return false; }
        if (sub.equals("/login")) {
            if (!SpotifyClient.validClientId(client().clientId())) respond(s, 303, "", prefix);
            else respond(s, 302, "", authUrl());
            return false;
        }
        if (!parts[0].equals("POST")) { respond(s, 303, "", prefix); return false; }
        if (sub.equals("/set")) {                 // Client ID typed on the helper page
            String id = form.getQueryParameter("id");
            if (!SpotifyClient.validClientId(id)) {
                respond(s, 200, helperPage(L.t("Client ID 32 karakterlik bir koddur (0-9, a-f).",
                        "A Client ID is a 32-character code (0-9, a-f).")), null);
                return false;
            }
            client().setClientId(id);
            main.post(new Runnable() { @Override public void run() { clientIdBox.setText(client().clientId()); } });
            respond(s, 303, "", prefix);
            return false;
        }
        if (sub.equals("/paste")) {               // final address pasted on the helper page
            String pasted = form.getQueryParameter("u");
            String err = pasted == null || pasted.trim().isEmpty()
                    ? L.t("Adres boş.", "The address is empty.") : acceptCallback(pasted);
            if (err == null) { respond(s, 200, donePage(), null); return true; }
            respond(s, 200, helperPage(err), null);
            return false;
        }
        respond(s, 404, "", null);
        return false;
    }

    /** Reads one CRLF-terminated header line (ASCII), or null at end of stream. */
    private static String readLine(java.io.InputStream in) throws Exception {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.append((char) c);
            if (b.length() > 8192) throw new java.io.IOException("line too long");
        }
        return c == -1 && b.length() == 0 ? null : b.toString();
    }

    private static String html(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String page(String body) {
        return "<!doctype html><html lang=" + (L.TR ? "tr" : "en") + "><head><meta charset=utf-8>"
                + "<meta name=viewport content='width=device-width,initial-scale=1'><meta name=referrer content=no-referrer>"
                + "<title>Kara Controller</title><style>"
                + "*{box-sizing:border-box}body{background:#000;color:#f2f2f7;font:16px/1.55 -apple-system,system-ui,'Segoe UI',Roboto,sans-serif;margin:0;padding:28px 18px}"
                + "main{max-width:600px;margin:0 auto}h1{font-size:26px;margin:0}h1 small{display:block;font-size:14px;color:#8e8e93;font-weight:500;margin-top:2px}"
                + ".card{background:#1c1c1e;border:1px solid #2c2c2e;border-radius:16px;padding:18px;margin:16px 0}"
                + ".step{display:flex;gap:12px;align-items:flex-start}.n{flex:none;width:28px;height:28px;border-radius:50%;background:#1ed760;color:#000;font-weight:700;display:flex;align-items:center;justify-content:center}"
                + "h2{font-size:17px;margin:2px 0 6px}p{color:#c7c7cc;margin:6px 0}code{color:#1ed760;word-break:break-all;font-size:14px}"
                + ".note{background:#0f2a1a;border:1px solid #1e5a35;color:#b8f0cc;border-radius:12px;padding:12px 14px;font-size:14px}"
                + ".warn{background:#2a230f;border:1px solid #5a4a1e;color:#f0e0b8;border-radius:12px;padding:12px 14px;font-size:14px}"
                + "input{width:100%;padding:13px;border-radius:10px;border:1px solid #3a3a3c;background:#000;color:#fff;font:15px ui-monospace,Menlo,Consolas,monospace;margin-top:8px}"
                + "button,a.btn{display:inline-block;margin-top:10px;padding:12px 22px;border:0;border-radius:24px;background:#1ed760;color:#000;"
                + "font:600 16px system-ui,sans-serif;text-decoration:none;cursor:pointer}a{color:#1ed760}.err{color:#ff6961;font-weight:600}"
                + ".muted{color:#8e8e93;font-size:13px}"
                + "</style></head><body><main><h1>Kara Controller<small>" + L.t("Giriş yardımcısı", "Sign-in helper") + "</small></h1>"
                + body + "</main></body></html>";
    }

    private String helperPage(String error) {
        String id = client().clientId();
        boolean hasId = SpotifyClient.validClientId(id);
        String k = "/" + pairKey;
        StringBuilder b = new StringBuilder();
        if (error != null) b.append("<div class='card err'>").append(html(error)).append("</div>");
        b.append("<div class=note>").append(L.t(
                "Bu sayfayı ev ağınız üzerinden <b>tabletinizdeki Kara Controller</b> sunuyor. Burada Spotify şifreniz <b>asla</b> istenmez; "
                        + "şifrenizi yalnızca <b>accounts.spotify.com</b> adresinde girersiniz. Tarayıcının \"Güvenli değil\" demesi normaldir: "
                        + "ev ağındaki cihazlar https kullanamaz. Sayfa girişten hemen sonra, en geç 10 dakika içinde kapanır.",
                "This page is served over your home network by <b>Kara Controller on your tablet</b>. It <b>never</b> asks for your Spotify "
                        + "password — you type that only on <b>accounts.spotify.com</b>. The browser's \"Not secure\" label is expected: devices "
                        + "on a home network can't use https. The page closes after sign-in, or after 10 minutes.")).append("</div>");

        // 1 · Client ID
        b.append("<div class=card><div class=step><div class=n>1</div><div style='flex:1'><h2>Client ID</h2>");
        if (hasId) {
            b.append("<p>").append(L.t("Kayıtlı: ", "Saved: ")).append("<code>").append(html(id.substring(0, 6)))
                    .append("…").append(html(id.substring(26))).append("</code></p>");
        } else {
            b.append("<p>").append(L.t("<a href='https://developer.spotify.com/dashboard' target=_blank rel='noopener noreferrer'>developer.spotify.com/dashboard</a> "
                            + "adresinde bir uygulama oluşturun (API: Web API) ve Redirect URI olarak şunu ekleyin:",
                    "Create an app at <a href='https://developer.spotify.com/dashboard' target=_blank rel='noopener noreferrer'>developer.spotify.com/dashboard</a> "
                            + "(API: Web API) and add this Redirect URI:")).append("<br><code>").append(REDIRECT).append("</code></p>");
        }
        b.append("<form method=post action='").append(k).append("/set'><input name=id autocomplete=off autocapitalize=off spellcheck=false maxlength=32 placeholder='")
                .append(L.t("32 karakterlik Client ID", "32-character Client ID")).append("'><button>")
                .append(hasId ? L.t("Değiştir", "Change") : L.t("Kaydet", "Save")).append("</button></form></div></div></div>");

        if (hasId) {
            // 2 · Sign in
            b.append("<div class=card><div class=step><div class=n>2</div><div style='flex:1'><h2>").append(L.t("Spotify ile giriş", "Sign in with Spotify")).append("</h2>");
            b.append("<p>").append(L.t("Düğme Spotify'ın kendi giriş sayfasını yeni sekmede açar. Adres çubuğunda <b>accounts.spotify.com</b> ve kilit simgesini görmelisiniz.",
                    "The button opens Spotify's own sign-in page in a new tab. You should see <b>accounts.spotify.com</b> and a padlock in the address bar.")).append("</p>");
            b.append("<a class=btn target=_blank rel=noreferrer href='").append(k).append("/login'>").append(L.t("Spotify'ı aç", "Open Spotify")).append("</a>");
            b.append("<div class=warn style='margin-top:14px'>").append(L.t(
                    "Onay verdikten sonra o sekme <b>\"Bu siteye ulaşılamıyor\"</b> (127.0.0.1) diyecek. <b>Bu beklenen bir durum</b>: "
                            + "adresin içinde tabletiniz için tek kullanımlık bir kod var. O sekmeyi kapatmadan 3. adıma geçin.",
                    "After you approve, that tab will say <b>\"This site can't be reached\"</b> (127.0.0.1). <b>That's expected</b>: "
                            + "its address carries a one-time code for your tablet. Keep that tab open and go to step 3.")).append("</div></div></div></div>");
            // 3 · Paste
            b.append("<div class=card><div class=step><div class=n>3</div><div style='flex:1'><h2>").append(L.t("Adresi yapıştırın", "Paste the address")).append("</h2>");
            b.append("<p>").append(L.t("O sekmenin adres çubuğundaki adresin tamamını kopyalayıp buraya yapıştırın. Kod yalnızca bu tablette ve birkaç dakika geçerlidir.",
                    "Copy the whole address from that tab's address bar and paste it here. The code only works on this tablet, for a few minutes.")).append("</p>");
            b.append("<form method=post action='").append(k).append("/paste'><input name=u autocomplete=off autocapitalize=off spellcheck=false placeholder='http://127.0.0.1:")
                    .append(PORT).append("/callback?code=…'><button>").append(L.t("Girişi tamamla", "Finish sign-in")).append("</button></form></div></div></div>");
        }
        b.append("<p class=muted>").append(L.t("Bu sayfayı siz açmadıysanız kapatın; tablette yeni bir giriş başlatılmadıkça hiçbir şey yapamaz.",
                "If you didn't open this page yourself, just close it — it can't do anything unless a sign-in was started on the tablet.")).append("</p>");
        return page(b.toString());
    }

    private static String donePage() {
        return page("<div class=card><h2>" + L.t("Giriş tamam ✓", "Signed in ✓") + "</h2><p>"
                + L.t("Tablete dönebilirsiniz; hangi hesapla giriş yapıldığı orada görünecek. Bu sayfayı ve 127.0.0.1 sekmesini kapatabilirsiniz.",
                      "Go back to the tablet — it shows which account was signed in. You can close this page and the 127.0.0.1 tab.") + "</p></div>");
    }

    private static void respond(Socket s, int code, String body, String location) throws Exception {
        byte[] b = body.getBytes("UTF-8");
        String status = code == 200 ? "200 OK" : code == 302 ? "302 Found" : code == 303 ? "303 See Other"
                : code == 404 ? "404 Not Found" : "400 Bad Request";
        OutputStream o = s.getOutputStream();
        o.write(("HTTP/1.1 " + status + "\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\n"
                + "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'; form-action 'self'; frame-ancestors 'none'; base-uri 'none'\r\n"
                + "X-Frame-Options: DENY\r\nX-Content-Type-Options: nosniff\r\nReferrer-Policy: no-referrer\r\n"
                + (location != null ? "Location: " + location + "\r\n" : "")
                + "Content-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        o.write(b);
        o.flush();
        s.close();
    }

    private void exchangeCode(String code, String verifier) {
        try {
            String body = "grant_type=authorization_code&code=" + enc(code) + "&redirect_uri=" + enc(REDIRECT)
                    + "&client_id=" + enc(client().clientId()) + "&code_verifier=" + enc(verifier);
            Resp r = http("POST", "https://accounts.spotify.com/api/token", body, "application/x-www-form-urlencoded", null);
            if (r.code != 200) {
                postLoginError(L.t("Spotify girişi kabul etmedi (", "Spotify rejected the sign-in (") + r.code + "): " + r.body
                        + L.t("\nRedirect URI'nin birebir aynı olduğunu ve hesabınızın uygulamanın User Management listesinde olduğunu kontrol edin.",
                              "\nCheck that the Redirect URI matches exactly and that your account is listed under the app's User Management."));
                return;
            }
            saveTokens(new JSONObject(r.body));
            prefs.edit().putInt("scopeVersion", SCOPE_VERSION).remove("verifier").commit();
            pairKey = null;
            closeServer();
            String who = "";
            try {
                Resp me = http("GET", API + "/me", null, null, client().token());
                if (me.code == 200) who = new JSONObject(me.body).optString("display_name", "");
            } catch (Exception ignored) { }
            final String account = who;
            main.post(new Runnable() {
                @Override public void run() {
                    Intent i = new Intent(ControllerActivity.this, ControllerActivity.class);
                    i.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                    loginStatus.setText("");
                    showMode();
                    android.widget.Toast.makeText(ControllerActivity.this, account.isEmpty()
                            ? L.t("Spotify'a giriş yapıldı", "Signed in to Spotify")
                            : L.t("Giriş yapıldı: ", "Signed in as ") + account, android.widget.Toast.LENGTH_LONG).show();
                    main.removeCallbacks(poll);
                    main.removeCallbacks(tick);
                    main.post(poll);
                    main.post(tick);
                }
            });
        } catch (Exception e) {
            postLoginError(L.t("Bağlantı hatası: ", "Connection error: ") + e);
        }
    }

    private void postLoginError(final String msg) {
        main.post(new Runnable() {
            @Override public void run() {
                loginStatus.setTextColor(0xFFFF453A);
                loginStatus.setText(msg);
            }
        });
    }

    // ================================================================ settings sheet

    private void showSettingsSheet() {
        final FrameLayout dim = new FrameLayout(this);
        openSheet = dim;
        dim.setBackgroundColor(0x99000000);
        dim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(dim); }
        });
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(16), dp(14), dp(12));
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(0xF21C1C1E);
        cb.setCornerRadius(dp(22));
        card.setBackground(cb);
        card.setClickable(true);
        TextView h = text(L.t("Ayarlar", "Settings"), 18, Color.WHITE, "sans-serif-medium");
        h.setPadding(dp(8), 0, 0, dp(4));
        card.addView(h);
        final TextView who = text(L.t("Spotify hesabı: …", "Spotify account: …"), 13, 0x99FFFFFF, "sans-serif");
        who.setPadding(dp(8), 0, 0, dp(10));
        card.addView(who);
        apiGet("/me", new Callback() {
            @Override public void done(Resp r) {
                try { who.setText(L.t("Spotify hesabı: ", "Spotify account: ") + new JSONObject(r.body).optString("display_name")); }
                catch (Exception ignored) { }
            }
        });
        StringBuilder wxNames = new StringBuilder();
        for (Weather.Place p : places()) wxNames.append(wxNames.length() > 0 ? ", " : "").append(p.name);
        TextView wxRow = text(L.t("Hava durumu", "Weather") + (wxNames.length() > 0 ? ":  " + wxNames : "") + "  ›", 16, Color.WHITE, "sans-serif");
        wxRow.setPadding(dp(10), dp(12), dp(10), dp(12));
        wxRow.setBackground(pressBg());
        wxRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(dim); openSheet = null; showPlaceSheet(); }
        });
        card.addView(wxRow, mw());
        TextView idleRow = text(L.t("Boşta ekranı", "Idle screen") + ":  " + (idleEnabled() ? L.t("Açık", "On") : L.t("Kapalı", "Off")) + "  ›", 16, Color.WHITE, "sans-serif");
        idleRow.setPadding(dp(10), dp(12), dp(10), dp(12));
        idleRow.setBackground(pressBg());
        idleRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { root.removeView(dim); openSheet = null; showIdleSheet(); }
        });
        card.addView(idleRow, mw());
        optionRow(card, L.t("Soluk ekran düzeltme", "Washed-out screen fix"), "tnFix", 0,
                new String[]{L.t("Kapalı", "Off"), L.t("Açık", "On")});
        String[] labels = {L.t("Çıkış yap", "Sign out"), L.t("Uygulamayı kapat", "Close the app")};
        for (int i = 0; i < labels.length; i++) {
            final int which = i;
            TextView row = text(labels[i], 16, i == 0 ? 0xFFFF453A : Color.WHITE, "sans-serif");
            row.setPadding(dp(10), dp(12), dp(10), dp(12));
            row.setBackground(pressBg());
            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    root.removeView(dim);
                    openSheet = null;
                    if (which == 0) {
                        client().logout();
                        SpotifyClient.setSleepTimer(ControllerActivity.this, 0);
                        setArt(null);
                        trackId = trackUri = lyricsFor = likedFor = null;
                        main.removeCallbacks(poll);
                        main.removeCallbacks(tick);
                        showMode();
                    } else {
                        finish();
                        overridePendingTransition(0, 0);
                    }
                }
            });
            card.addView(row, mw());
        }
        TextView about = text("Kara Controller " + appVersion() + " · " + L.t("Sözler: LRCLIB · Spotify ile ilişkili değildir.",
                "Lyrics: LRCLIB · Not affiliated with Spotify."), 11, 0x66FFFFFF, "sans-serif");
        about.setPadding(dp(10), dp(10), dp(10), 0);
        card.addView(about);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        dim.addView(card, new FrameLayout.LayoutParams(Math.min(dm.widthPixels - dp(40), dp(360)), -2, Gravity.CENTER));
        root.addView(dim, new FrameLayout.LayoutParams(-1, -1));
    }

    private void saveTokens(JSONObject j) throws Exception { client().saveTokens(j); }

    /** Valid access token via the shared client (single, serialized refresh path), or null. */
    private String token() throws Exception {
        String t = client().token();
        if (t == null && prefs.getString("refresh", null) == null) {
            main.post(new Runnable() { @Override public void run() { showMode(); } });
        }
        return t;
    }

    // ================================================================ player API

    private void refreshState() {
        net.execute(new Runnable() {
            @Override public void run() {
                try {
                    String t = token();
                    if (t == null) return;
                    final Resp r = http("GET", API + "/me/player?additional_types=episode", null, null, t);
                    main.post(new Runnable() { @Override public void run() { applyState(r); } });
                } catch (final Exception e) {
                    main.post(new Runnable() { @Override public void run() { showError(L.t("Bağlantı hatası: ", "Connection error: ") + e.getClass().getSimpleName()); } });
                }
            }
        });
    }

    private void applyState(Resp r) {
        if (r.code == 204 || (r.code == 200 && TextUtils.isEmpty(r.body))) {
            playing = false;
            trackId = null;
            titleText.setText(L.t("Hiçbir şey çalmıyor", "Nothing playing"));
            artistText.setText(L.t("Telefonunuzda Spotify'ı açın veya Cihazlar'dan birini seçin", "Open Spotify on your phone, or pick a device under Devices"));
            albumText.setText("");
            miniTitle.setText(L.t("Hiçbir şey çalmıyor", "Nothing playing"));
            miniArtist.setText("");
            deviceText.setText(L.t("Cihaz seç  ›", "Choose a device  ›"));
            statusText.setText("");
            setArt(null);
            progressMs = durationMs = 0;
            updatePlayIcon();
            return;
        }
        if (r.code == 403) { showError(L.t("Bu işlem için Spotify Premium gerekiyor.", "This needs Spotify Premium.")); return; }
        if (r.code != 200) { showError(L.t("Spotify hatası (", "Spotify error (") + r.code + ")"); return; }
        try {
            JSONObject j = new JSONObject(r.body);
            if (System.currentTimeMillis() > ignoreStateUntil) {
                playing = j.optBoolean("is_playing");
                shuffle = j.optBoolean("shuffle_state");
                repeat = j.optString("repeat_state", "off");
                updateModes();
            }
            progressMs = j.optLong("progress_ms");
            stateAt = System.currentTimeMillis();
            JSONObject dev = j.optJSONObject("device");
            if (dev != null) {
                deviceText.setText(L.t("Çalıyor: ", "Playing on: ") + dev.optString("name") + "  ›");
                if (System.currentTimeMillis() > ignoreVolumeUntil && !dev.isNull("volume_percent")) {
                    volumePct = dev.optInt("volume_percent", volumePct);
                    volume.refresh();
                }
            }
            JSONObject item = j.optJSONObject("item");
            if (item != null) {
                trackId = item.optString("id", item.optString("uri"));
                trackUri = item.optString("uri", null);
                trackName = item.optString("name");
                durationMs = item.optLong("duration_ms");
                artistName = artists(item);
                JSONObject album = item.optJSONObject("album");
                albumName = album != null ? album.optString("name") : "";
                currentAlbumId = album != null ? album.optString("id", null) : null;
                JSONArray ars = item.optJSONArray("artists");
                currentArtistId = ars != null && ars.length() > 0 ? ars.optJSONObject(0).optString("id", null) : null;
                if (album == null && item.optJSONObject("show") != null) artistName = item.getJSONObject("show").optString("name");
                titleText.setText(trackName);
                artistText.setText(artistName);
                albumText.setText(albumName);
                miniTitle.setText(trackName);
                miniArtist.setText(artistName);
                JSONArray imgs = album != null ? album.optJSONArray("images") : item.optJSONArray("images");
                setArt(pickImage(imgs));
                loadLyrics();
                checkLiked();
                updateDisplay();
            }
            statusText.setText("");
            updatePlayIcon();
            drawProgress();
        } catch (Exception e) {
            showError(L.t("Yanıt okunamadı", "Couldn't read the response"));
        }
    }

    private static String artists(JSONObject item) {
        StringBuilder who = new StringBuilder();
        JSONArray artists = item.optJSONArray("artists");
        if (artists != null) for (int i = 0; i < artists.length(); i++) {
            if (i > 0) who.append(", ");
            who.append(artists.optJSONObject(i).optString("name"));
        }
        return who.toString();
    }

    private void showError(String s) { statusText.setTextColor(0xFFFF9F0A); statusText.setText(s); }

    // ---------------------------------------------------------------- album-colored accent

    private int accent = GREEN;

    /** Most vivid color of the cover, lifted so it reads well on dark glass. */
    private static int vividColor(Bitmap b) {
        Bitmap s = Bitmap.createScaledBitmap(b, 16, 16, true);
        float[] hsv = new float[3], best = null;
        float bestScore = -1;
        for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) {
            Color.colorToHSV(s.getPixel(x, y), hsv);
            float score = hsv[1] * (0.4f + hsv[2]);
            if (hsv[2] > 0.25f && score > bestScore) { bestScore = score; best = hsv.clone(); }
        }
        if (best == null || best[1] < 0.18f) return GREEN;   // grey-ish cover → keep Spotify green
        best[1] = Math.max(0.45f, Math.min(0.85f, best[1]));
        best[2] = Math.max(0.88f, best[2]);
        return Color.HSVToColor(best);
    }

    private void applyAccent(int c) {
        accent = c;
        for (int i = 0; i < dock.length; i++) dock[i].setSelected(i == page);
        deviceText.setTextColor(accent);
        updateModes();
        updateHeart();
    }

    private void updatePlayIcon() {
        int g = playing ? Glyphs.PAUSE : Glyphs.PLAY;
        playGlyph.type = g;
        playGlyph.invalidate();
        miniPlay.type = g;
        miniPlay.invalidate();
        if (aurora != null) aurora.setPlaying(playing);
    }

    private long currentPos() {
        long pos = progressMs + (playing ? System.currentTimeMillis() - stateAt : 0);
        return durationMs > 0 ? Math.min(pos, durationMs) : pos;
    }

    private void drawProgress() {
        long pos = currentPos();
        if (!seek.dragging) seek.set(durationMs == 0 ? 0 : pos / (float) durationMs);
        setT(posText, fmt(seek.dragging ? (long) (seek.value * durationMs) : pos));
        setT(durText, fmt(durationMs));
    }

    private static String fmt(long ms) {
        long s = ms / 1000;
        return String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    private void togglePlay() {
        playing = !playing;
        progressMs = currentPos();
        stateAt = System.currentTimeMillis();
        ignoreStateUntil = System.currentTimeMillis() + 2000;
        updatePlayIcon();
        command("PUT", playing ? "/me/player/play" : "/me/player/pause", null);
    }

    private void seekTo(long ms) {
        progressMs = ms;
        stateAt = System.currentTimeMillis();
        userScrolledAt = 0;
        drawProgress();
        command("PUT", "/me/player/seek?position_ms=" + ms, null);
    }

    private final Runnable sendVolume = new Runnable() {
        @Override public void run() { command("PUT", "/me/player/volume?volume_percent=" + volumePct, null); }
    };

    private void command(final String method, final String path, final String json) {
        net.execute(new Runnable() {
            @Override public void run() {
                try {
                    String t = token();
                    if (t == null) return;
                    final Resp r = http(method, API + path, json == null ? "" : json, "application/json", t);
                    main.post(new Runnable() {
                        @Override public void run() {
                            if (r.code == 404) showError(L.t("Etkin cihaz yok. Cihazlar'dan birini seçin.", "No active device. Pick one under Devices."));
                            else if (r.code == 403) showError(L.t("Bu işlem şu an yapılamıyor.", "That can't be done right now."));
                            else if (r.code >= 400) showError(L.t("Spotify hatası (", "Spotify error (") + r.code + ")");
                            main.postDelayed(new Runnable() { @Override public void run() { refreshState(); } }, 500);
                        }
                    });
                } catch (Exception ignored) { }
            }
        });
    }

    // ================================================================ images

    private static String pickImage(JSONArray imgs) {
        if (imgs == null || imgs.length() == 0) return null;
        String best = null;
        int bestW = 0;
        for (int i = 0; i < imgs.length(); i++) {
            JSONObject o = imgs.optJSONObject(i);
            if (o == null) continue;
            int w = o.optInt("width", 300);
            if (best == null || (w >= 300 && (bestW < 300 || w < bestW)) || (bestW < 300 && w > bestW)) {
                best = o.optString("url");
                bestW = w;
            }
        }
        return best;
    }

    private static String smallestImage(JSONArray imgs) {
        if (imgs == null || imgs.length() == 0) return null;
        String best = null;
        int bestW = Integer.MAX_VALUE;
        for (int i = 0; i < imgs.length(); i++) {
            JSONObject o = imgs.optJSONObject(i);
            if (o == null) continue;
            int w = o.optInt("width", 64);
            if (w < bestW) { bestW = w; best = o.optString("url"); }
        }
        return best;
    }

    private void setArt(final String url) {
        if (url == null) {
            artUrl = null;
            art.setImageDrawable(null);
            art.setTag(null);
            artBitmap = null;
            miniArt.setImageDrawable(null);
            bgArt.animate().alpha(0f).setDuration(600).withEndAction(new Runnable() {
                @Override public void run() { if (artUrl == null) bgArt.setImageDrawable(null); }
            }).start();
            return;
        }
        if (url.equals(artUrl)) return;
        artUrl = url;
        images.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = fetchBitmap(url);
                if (b == null) return;
                final Bitmap blur = backdrop(b, tnFix());
                final int vivid = vividColor(b);
                final int[] pal = AuroraView.palette(b);
                main.post(new Runnable() {
                    @Override public void run() {
                        if (!url.equals(artUrl)) return;
                        if (aurora != null) aurora.setColors(pal);
                        coverPalette = pal;
                        artBitmap = b;
                        crossfade(art, b);
                        miniArt.setImageBitmap(b);
                        backdropBitmap = blur;
                        showBackdrop(blur);
                        applyAccent(vivid);
                        updateDisplay();
                    }
                });
            }
        });
    }

    /**
     * Full-screen blurred cover (CarPlay style), made once per track on a background thread: the
     * cover is shrunk to 24 px, scaled up to 96 px and box-blurred three times (≈ Gaussian), then
     * toned — a little more colourful, and darkened only as much as white text needs. The GPU
     * stretches the 96 px result over the screen; with no fine detail left that stays smooth.
     * No RenderScript or live blur, so it costs a few milliseconds even on old phones.
     */
    static Bitmap backdrop(Bitmap src, boolean vivid) {
        final int n = 96;
        Bitmap big = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(src, 24, 24, true), n, n, true);
        int[] px = new int[n * n], tmp = new int[n * n];
        big.getPixels(px, 0, n, 0, 0, n, n);
        for (int k = 0; k < 3; k++) { boxBlur(px, tmp, n, 1, n); boxBlur(tmp, px, n, n, 1); }
        double sum = 0;
        for (int p : px) sum += (0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)) / 255.0;
        float mean = (float) (sum / px.length);
        float target = vivid ? 0.30f : 0.42f, sat = vivid ? 1.6f : 1.35f;   // vivid: washed-out (TN) panels
        float dark = Math.min(0.92f, target / Math.max(0.01f, mean));   // keep the average at most ~42% (30%) bright
        for (int i = 0; i < px.length; i++) {
            int p = px[i];
            float r = Color.red(p), g = Color.green(p), b = Color.blue(p);
            float l = 0.299f * r + 0.587f * g + 0.114f * b;
            r = (l + (r - l) * sat) * dark;
            g = (l + (g - l) * sat) * dark;
            b = (l + (b - l) * sat) * dark;
            px[i] = Color.rgb(clamp(r), clamp(g), clamp(b));
        }
        return Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
    }

    /** One box-blur pass (radius 7) along rows (step 1) or columns (step n), edges clamped. */
    private static void boxBlur(int[] in, int[] out, int n, int step, int lineStep) {
        final int r = 7, w = 2 * r + 1;
        for (int line = 0; line < n; line++) {
            int base = line * lineStep, ra = 0, ga = 0, ba = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[base + Math.max(0, Math.min(n - 1, i)) * step];
                ra += (p >> 16) & 0xFF; ga += (p >> 8) & 0xFF; ba += p & 0xFF;
            }
            for (int i = 0; i < n; i++) {
                out[base + i * step] = 0xFF000000 | ((ra / w) << 16) | ((ga / w) << 8) | (ba / w);
                int add = in[base + Math.min(n - 1, i + r + 1) * step], sub = in[base + Math.max(0, i - r) * step];
                ra += ((add >> 16) & 0xFF) - ((sub >> 16) & 0xFF);
                ga += ((add >> 8) & 0xFF) - ((sub >> 8) & 0xFF);
                ba += (add & 0xFF) - (sub & 0xFF);
            }
        }
    }

    private static int clamp(float v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }

    // ---------------------------------------------------------------- washed-out screen fix

    private View bgShade;

    /** Settings → "Washed-out screen fix": for cheap TN panels that show everything pale and whitish. */
    private boolean tnFix() { return opt("tnFix", 0, 2) == 1; }

    /** Saturation, then contrast around mid-grey, pulled slightly darker (TN panels lift the blacks). */
    private static android.graphics.ColorMatrixColorFilter vivid(float sat, float contrast) {
        android.graphics.ColorMatrix m = new android.graphics.ColorMatrix();
        m.setSaturation(sat);
        float t = (1f - contrast) * 128f - 6f;
        m.postConcat(new android.graphics.ColorMatrix(new float[]{
                contrast, 0, 0, 0, t,
                0, contrast, 0, 0, t,
                0, 0, contrast, 0, t,
                0, 0, 0, 1, 0}));
        return new android.graphics.ColorMatrixColorFilter(m);
    }

    /** Applies the fix (or undoes it): GPU color filters on covers and moving backgrounds, darker shade, brighter secondary text. */
    private void applyTnFix() {
        boolean on = tnFix();
        android.graphics.ColorFilter cover = on ? vivid(1.3f, 1.12f) : null, bg = on ? vivid(1.25f, 1.1f) : null;
        for (ImageView iv : new ImageView[]{art, miniArt, displayArt, idleNowArt}) if (iv != null) iv.setColorFilter(cover);
        if (aurora != null) aurora.setFilter(bg);
        if (idleAurora != null) idleAurora.setFilter(bg);
        bgShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                on ? new int[]{0x40000000, 0x59000000, 0xA6000000} : new int[]{0x1A000000, 0x33000000, 0x80000000}));
        if (artistText != null) {
            artistText.setTextColor(on ? Color.WHITE : 0xD9FFFFFF);
            albumText.setTextColor(on ? 0xCCFFFFFF : 0x80FFFFFF);
            posText.setTextColor(on ? 0xE6FFFFFF : 0x99FFFFFF);
            durText.setTextColor(on ? 0xE6FFFFFF : 0x99FFFFFF);
            miniArtist.setTextColor(on ? 0xE6FFFFFF : 0xB3FFFFFF);
        }
        // Re-tone the blurred background for the current song.
        final Bitmap b = artBitmap;
        final String url = artUrl;
        if (b != null) images.execute(new Runnable() {
            @Override public void run() {
                final Bitmap blur = backdrop(b, tnFix());
                main.post(new Runnable() {
                    @Override public void run() {
                        if (url == null || !url.equals(artUrl)) return;
                        backdropBitmap = blur;
                        showBackdrop(blur);
                    }
                });
            }
        });
    }

    /** Current track's cover (full size), shared by Now Playing, display mode and the idle screen. */
    private Bitmap artBitmap;

    /** Cover change: cross-fade from the old cover with a slight zoom-in, like the background. */
    private void crossfade(ImageView iv, Bitmap b) {
        if (iv.getTag() == b) return;
        iv.setTag(b);
        BitmapDrawable nd = new BitmapDrawable(getResources(), b);
        android.graphics.drawable.Drawable old = iv.getDrawable();
        if (old instanceof android.graphics.drawable.TransitionDrawable)
            old = ((android.graphics.drawable.TransitionDrawable) old).getDrawable(1);
        if (old == null || !iv.isShown()) { iv.setImageDrawable(nd); return; }
        android.graphics.drawable.TransitionDrawable t =
                new android.graphics.drawable.TransitionDrawable(new android.graphics.drawable.Drawable[]{old, nd});
        t.setCrossFadeEnabled(true);
        iv.setImageDrawable(t);
        t.startTransition(650);
        iv.setScaleX(0.96f);
        iv.setScaleY(0.96f);
        iv.animate().scaleX(1f).scaleY(1f).setDuration(550).setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
    }

    /** Cross-fades the background to a new blurred cover (or fades it in if there was none). */
    private void showBackdrop(Bitmap blur) {
        BitmapDrawable d = new BitmapDrawable(getResources(), blur);
        d.setFilterBitmap(true);
        android.graphics.drawable.Drawable old = bgArt.getDrawable();
        if (old instanceof android.graphics.drawable.TransitionDrawable)
            old = ((android.graphics.drawable.TransitionDrawable) old).getDrawable(1);
        bgArt.animate().cancel();
        if (old == null || bgArt.getAlpha() < 0.5f) {
            bgArt.setImageDrawable(d);
            bgArt.setAlpha(0f);
            bgArt.animate().alpha(1f).setDuration(700).start();
        } else {
            android.graphics.drawable.TransitionDrawable t =
                    new android.graphics.drawable.TransitionDrawable(new android.graphics.drawable.Drawable[]{old, d});
            t.setCrossFadeEnabled(true);
            bgArt.setImageDrawable(t);
            bgArt.setAlpha(1f);
            t.startTransition(900);
        }
    }

    private void loadInto(final ImageView iv, final String url) {
        if (url == null) return;
        iv.setTag(url);
        Bitmap c = imageCache.get(url);
        if (c != null) { iv.setImageBitmap(c); return; }
        images.execute(new Runnable() {
            @Override public void run() {
                final Bitmap b = fetchBitmap(url);
                if (b == null) return;
                main.post(new Runnable() {
                    @Override public void run() { if (url.equals(iv.getTag())) iv.setImageBitmap(b); }
                });
            }
        });
    }

    private Bitmap fetchBitmap(String url) {
        Bitmap c = imageCache.get(url);
        if (c != null) return c;
        try {
            HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
            con.setConnectTimeout(8000);
            con.setReadTimeout(8000);
            Bitmap b = BitmapFactory.decodeStream(con.getInputStream());
            con.disconnect();
            if (b != null) imageCache.put(url, b);
            return b;
        } catch (Exception e) { return null; }
    }

    // ================================================================ HTTP

    static final class Resp { int code; String body = ""; }

    private static Resp http(String method, String url, String body, String type, String bearer) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(10000);
        c.setRequestMethod(method);
        c.setRequestProperty("User-Agent", SpotifyClient.USER_AGENT);
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer " + bearer);
        if (body != null && !method.equals("GET")) {
            c.setDoOutput(true);
            byte[] b = body.getBytes("UTF-8");
            c.setRequestProperty("Content-Type", type);
            c.setFixedLengthStreamingMode(b.length);
            OutputStream o = c.getOutputStream();
            o.write(b);
            o.close();
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
        if (in != null) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            r.body = bo.toString("UTF-8");
            in.close();
        }
        c.disconnect();
        return r;
    }

    private static String enc(String s) throws Exception { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); }

    private static String b64(byte[] b) {
        return Base64.encodeToString(b, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
    }

    // ================================================================ helpers

    private Glyphs.GlyphView iconBtn(int glyph, float scale, View.OnClickListener l) {
        Glyphs.GlyphView g = new Glyphs.GlyphView(this, glyph);
        g.scale = scale;
        g.setOnClickListener(l);
        g.setOnTouchListener(PRESS);
        return g;
    }

    private LinearLayout.LayoutParams sized(int sizeDp, int leftDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp));
        lp.leftMargin = dp(leftDp);
        return lp;
    }

    /** Modern press feedback: slight shrink + a soft round highlight behind bare icons. */
    private static final View.OnTouchListener PRESS = new View.OnTouchListener() {
        @Override public boolean onTouch(View v, MotionEvent e) {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                v.animate().scaleX(0.9f).scaleY(0.9f).setDuration(80).start();
                if (v.getBackground() == null && v instanceof Glyphs.GlyphView) {
                    GradientDrawable g = new GradientDrawable();
                    g.setShape(GradientDrawable.OVAL);
                    g.setColor(0x2EFFFFFF);
                    v.setBackground(g);
                    v.setTag("pressHL");
                }
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(140).start();
                if ("pressHL".equals(v.getTag())) { v.setBackground(null); v.setTag(null); }
            }
            return false;
        }
    };

    private TextView text(String s, int sp, int color, String family) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(family, Typeface.NORMAL));
        return t;
    }

    private GradientDrawable round(int color, int r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    private LinearLayout.LayoutParams mw() { return new LinearLayout.LayoutParams(-1, -2); }

    /** setText only when the text really changes: every setText on a wrap_content view re-lays out the whole
     *  screen, which the 300 ms tick would otherwise do three times a second (visible stutter on old devices). */
    private static void setT(TextView t, CharSequence s) { if (!TextUtils.equals(t.getText(), s)) t.setText(s); }

    /** Frosted-glass panel: translucent fill with a faint light edge, like iPadOS floating bars. */
    private GradientDrawable glass(int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x2EFFFFFF, 0x1AFFFFFF});
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(Math.max(1, dp(1) / 2 + 1), 0x29FFFFFF);
        return g;
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ================================================================ views

    /** Modern dock item: line icon + label; the selected one sits on a soft translucent pill. */
    private final class DockButton extends LinearLayout {
        private final Glyphs.GlyphView icon;
        private final GradientDrawable pill;
        private final TextView label;

        DockButton(Context c, int glyph, String text) {
            super(c);
            setOrientation(VERTICAL);
            setGravity(Gravity.CENTER);
            icon = new Glyphs.GlyphView(c, glyph);
            icon.scale = 0.66f;
            addView(icon, new LayoutParams(dp(30), dp(30)));
            label = ControllerActivity.this.text(text, 11, 0x99FFFFFF, "sans-serif-medium");
            label.setGravity(Gravity.CENTER);
            label.setSingleLine(true);
            LayoutParams ll = new LayoutParams(-2, -2);
            ll.topMargin = dp(4);
            addView(label, ll);
            pill = new GradientDrawable();
            pill.setCornerRadius(dp(14));
            setBackground(pill);
            setSelected(false);
            setOnTouchListener(PRESS);
        }

        @Override public void setSelected(boolean s) {
            super.setSelected(s);
            if (pill == null) return;
            pill.setColor(s ? 0x29FFFFFF : 0x00000000);
            icon.setColor(s ? accent : 0xB3FFFFFF);
            label.setTextColor(s ? Color.WHITE : 0xA6FFFFFF);
        }
    }

    /** Seekable progress bar: drag to scrub, release to seek. */
    private final class Seek extends View {
        float value;
        boolean dragging;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Seek(Context c) { super(c); }

        void set(float v) { value = Math.max(0, Math.min(1, v)); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            float d = getResources().getDisplayMetrics().density;
            float cy = getHeight() / 2f, h = (dragging ? 4f : 2.5f) * d, w = getWidth();
            p.setColor(0x40FFFFFF);
            c.drawRoundRect(new RectF(0, cy - h, w, cy + h), h, h, p);
            p.setColor(Color.WHITE);
            c.drawRoundRect(new RectF(0, cy - h, Math.max(2 * h, w * value), cy + h), h, h, p);
            if (dragging) c.drawCircle(w * value, cy, 8 * d, p);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (durationMs <= 0) return false;
            int a = e.getActionMasked();
            set(e.getX() / getWidth());
            if (a == MotionEvent.ACTION_DOWN) { dragging = true; getParent().requestDisallowInterceptTouchEvent(true); }
            else if (a == MotionEvent.ACTION_UP) { dragging = false; seekTo((long) (value * durationMs)); }
            else if (a == MotionEvent.ACTION_CANCEL) dragging = false;
            drawProgress();
            return true;
        }
    }
}
