package com.desklink.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.PointerIcon;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.desklink.core.HostConnection;
import com.desklink.core.Messages;
import com.desklink.core.PairedHost;
import com.desklink.core.Protocol;
import com.desklink.core.Vk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DeskLink TV's remote desktop screen: the PC's picture fills the TV, with its sound. A mouse or touchpad, a keyboard
 * and the TV's remote work the PC (TvInput). The remote's Back opens DeskLink's bar at the top (Keyboard, Game controls,
 * Next screen, Settings, Disconnect); a mouse opens it with the small tab at the top. The connection, the picture and
 * the sound are the phone app's (RemoteSession, VideoDecoder, AudioPlayer), run the way SessionActivity runs them.
 */
public final class TvSessionActivity extends Activity implements HostConnection.Listener, RemoteSession.StateListener,
        TvInput.Sink, KeyInputView.Sink, VideoDecoder.Callback, TextureView.SurfaceTextureListener {
    static final String EXTRA_HOST_ID = "hostId";

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private HostStore store;
    private Prefs prefs;
    private TvPrefs tvPrefs;
    private String hostId;
    private String hostName = "";
    private RemoteSession session;
    private final Handler main = new Handler(Looper.getMainLooper());

    // ---- views
    private FrameLayout root;
    private TextureView videoView;
    private CursorView cursorView;
    private KeyInputView keyInput;
    private LinearLayout bar;
    private View barDot;
    private LinearLayout barButtons; // the bar's second line (its first: the dot and the PC's name)
    private TextView barName, btnKeyboard, btnGame, btnNextScreen;
    private FrameLayout handle;
    private android.widget.ImageView handleIcon;
    private FrameLayout settingsPanel;
    private LinearLayout overlay;
    private ProgressBar overlaySpinner;
    private TextView overlayTitle, overlayDetail, overlayPrimary, overlaySecondary;
    private TextView weakBanner;

    // ---- picture, sound, input
    private final Viewport viewport = new Viewport();
    private TvInput input;
    private volatile VideoDecoder decoder;
    private final AudioPlayer audio = new AudioPlayer();
    private final WifiAwake wifi = new WifiAwake(); // while the session is on screen
    private VideoSurface videoSurface;   // the TextureView's surface (null until it has one)
    private VideoSurface decoderSurface; // the surface the decoder draws on
    private long decoderStartedAt;
    private boolean started;             // between onStart and onStop: the decoder may run
    private boolean waitingForSurface;   // the next decoder waits for the last one to let go of the surface
    private final Handler surfaceHandler = new Handler(Looper.getMainLooper());
    private final Object pcLogLock = new Object();
    private long pcLogMinute;
    private int pcLogCount;

    // ---- the PC
    private Messages.HostInfo hostInfo;
    private Messages.VideoFormat format;          // main thread
    private volatile Messages.VideoFormat netFormat; // network thread (detects format changes)
    private final Map<Integer, Messages.CursorShape> shapes = new HashMap<>();
    private int shapeId = -1;
    private int monitorIndex = Protocol.MONITOR_PRIMARY;
    private int lastScreen = -1;
    private int hostStatusFlags;
    private String hostStatusMsg = "";
    private RemoteSession.State state = RemoteSession.State.CONNECTING;
    private int stateDetail;
    private long waitingSince;
    private boolean weak, barOpen, settingsOpen;
    private boolean pcCursorShown = true; // the PC's pointer is on show (a game playing hides it)
    private boolean mouseSeen;            // a mouse or touchpad works the PC: a game that hides the pointer gets its moves
    private boolean noCapture;            // the TV can't hand this one's moves over (a touchpad gives its fingers instead)
    private boolean soundOn;              // the sound setting, as the PC was last told
    private long lastInputMs;
    private int imeBottom;
    private final Matrix matrix = new Matrix();

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            check();
            main.postDelayed(this, 1000);
        }
    };

    // =================================================================== lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setVolumeControlStream(android.media.AudioManager.STREAM_MUSIC); // the volume keys set the PC's sound
        store = new HostStore(this);
        prefs = new Prefs(this);
        tvPrefs = new TvPrefs(this);
        soundOn = prefs.sound();
        hostId = getIntent().getStringExtra(EXTRA_HOST_ID);
        PairedHost host = hostId == null ? null : store.get(hostId);
        if (host == null) {
            finish();
            return;
        }
        hostName = host.name();
        new Thread(VideoDecoder::maxSize, "dl-decoder-size").start(); // read once, off the main thread, for STREAM_START
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        input = new TvInput(this, viewport, main);
        tvPrefs.applyTo(input);
        buildUi();
        session = new RemoteSession(store, hostId, Prefs.deviceName(this), this, this);
        session.start();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (session == null) return;
        started = true;
        wifi.hold(this);
        startDecoder(); // released in onStop; the TextureView keeps its surface
        session.onForeground();
        main.removeCallbacks(tick);
        main.post(tick);
    }

    @Override
    protected void onStop() {
        super.onStop();
        main.removeCallbacks(tick);
        wifi.release();
        if (session != null && !isFinishing()) {
            input.reset(); // a button or a drag held on the PC lets go
            session.onBackground(false, false); // then RELEASE_ALL + STREAM_PAUSE
        }
        started = false;
        waitingForSurface = false;
        surfaceHandler.removeCallbacks(surfaceTimeout);
        stopDecoder();
        audio.stop(); // the PC says its sound format again when the stream resumes
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        if (input != null) input.reset();
        if (session != null) session.stop();
        wifi.release();
        stopDecoder();
        audio.stop();
    }

    private void finishSession() {
        input.reset();
        if (session != null) session.stop();
        finish();
    }

    // =================================================================== keys, Back

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        if (input != null && input.onKey(e)) return true;
        return super.dispatchKeyEvent(e);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        updateCapture();
    }

    /** Back: closes what's open; on the PC's picture it opens DeskLink's bar; otherwise it leaves. */
    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (Sheet.dismissTop(this)) return;
        if (settingsOpen) {
            closeSettings();
            return;
        }
        if (barOpen) {
            closeBar();
            return;
        }
        if (isLive()) {
            openBar();
            return;
        }
        finishSession();
    }

    // =================================================================== UI construction

    private int dp(float v) { return Ui.dp(this, v); }

    private FrameLayout.LayoutParams match() { return new FrameLayout.LayoutParams(MATCH, MATCH); }

    /** Over the picture: where a mouse or touchpad points is where the PC's pointer goes; the TV's own is hidden. */
    private final class Pad extends View {
        Pad(Context c) {
            super(c);
            setFocusable(false);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent e) {
            sawPointer(e);
            return input.onMouse(e);
        }

        @Override
        public boolean onHoverEvent(MotionEvent e) {
            sawPointer(e);
            return input.onMouse(e) || super.onHoverEvent(e);
        }

        @Override
        public boolean onGenericMotionEvent(MotionEvent e) {
            sawPointer(e);
            return input.onMouse(e) || super.onGenericMotionEvent(e);
        }

        @Override
        public PointerIcon onResolvePointerIcon(MotionEvent e, int pointerIndex) {
            return PointerIcon.getSystemIcon(getContext(), PointerIcon.TYPE_NULL); // the PC's pointer is drawn instead
        }
    }

    private void buildUi() {
        root = new FrameLayout(this) {
            @Override
            public boolean dispatchKeyEventPreIme(KeyEvent e) {
                // a keyboard's keys go to the PC before the TV's on-screen keyboard sees them: it doesn't pop up
                if (input != null && input.onKeyPreIme(e)) return true;
                return super.dispatchKeyEventPreIme(e);
            }
        };
        root.setBackgroundColor(Color.BLACK);

        videoView = new TextureView(this);
        videoView.setSurfaceTextureListener(this);
        root.addView(videoView, match());

        cursorView = new CursorView(this);
        root.addView(cursorView, match());

        root.addView(new Pad(this), match());

        keyInput = new KeyInputView(this);
        keyInput.setSink(this);
        // while a game hides the PC's pointer, a mouse's moves come here as moves, not as places on the TV
        keyInput.setOnCapturedPointerListener((v, e) -> {
            if (input.onCaptured(e)) return true;
            noCapture = true; // a touchpad: it goes on as a pointer over the picture
            updateCapture();
            return true;
        });
        root.addView(keyInput, new FrameLayout.LayoutParams(1, 1));

        weakBanner = Ui.text(this, getString(R.string.conn_weak), 15, Color.BLACK, true);
        weakBanner.setBackground(Ui.rounded(Ui.color(this, R.color.amber), dp(16)));
        weakBanner.setPadding(dp(14), dp(6), dp(14), dp(6));
        weakBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams wl = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        wl.bottomMargin = TvUi.edgeY(this);
        root.addView(weakBanner, wl);

        buildOverlay();
        root.addView(overlay, match());

        buildBar();
        root.addView(bar, new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP));

        buildHandle();
        root.addView(handle, new FrameLayout.LayoutParams(dp(64), dp(26), Gravity.TOP | Gravity.CENTER_HORIZONTAL));

        settingsPanel = new FrameLayout(this);
        settingsPanel.setBackgroundColor(Ui.color(this, R.color.bg)); // opaque: the PC's picture doesn't show through
        settingsPanel.setPadding(dp(36), 0, TvUi.edgeX(this), 0);
        settingsPanel.setClickable(true); // a click on the settings is not a click on the PC under them
        settingsPanel.setVisibility(View.GONE);
        int sw = Math.min(dp(600), Math.round(getResources().getDisplayMetrics().widthPixels * 0.62f));
        root.addView(settingsPanel, new FrameLayout.LayoutParams(sw, MATCH, Gravity.END));

        root.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (r - l != or - ol || b - t != ob - ot) placeVideo();
        });
        // the on-screen keyboard: the picture fits above it
        root.setOnApplyWindowInsetsListener((v, in) -> {
            int ime = Build.VERSION.SDK_INT >= 30 ? in.getInsets(WindowInsets.Type.ime()).bottom : 0;
            if (ime != imeBottom) {
                imeBottom = ime;
                placeVideo();
            }
            return in;
        });
        setContentView(root);
        keyInput.requestFocus();
        refreshOverlay();
        refreshChrome();
    }

    /** The phone's tab (SessionActivity.buildHandle): a mouse opens the bar with it. */
    private void buildHandle() {
        handle = new FrameLayout(this);
        handle.setBackground(Ui.ripple(Ui.rounded(0xCC0D1117, dp(13)), dp(13)));
        handleIcon = new android.widget.ImageView(this);
        handleIcon.setImageResource(R.drawable.ic_expand_more); // the game controls' pad while they're on
        handleIcon.setImageTintList(ColorStateList.valueOf(Ui.color(this, R.color.text)));
        handle.addView(handleIcon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        handle.setContentDescription(getString(R.string.tb_show));
        handle.setOnClickListener(v -> openBar());
        handle.setFocusable(false); // the remote opens the bar with Back
        handle.setVisibility(View.GONE);
    }

    private void buildBar() {
        bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(0xE60D1117);
        bar.setPadding(TvUi.edgeX(this), dp(16), TvUi.edgeX(this), dp(14));
        bar.setClickable(true); // a click on the bar is not a click on the PC under it
        bar.setFocusable(false);

        // the PC's name on a line of its own: the buttons take the whole width under it, in every language
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        barDot = new View(this);
        head.addView(barDot, new LinearLayout.LayoutParams(dp(10), dp(10)));
        barName = Ui.text(this, hostName, 18, Ui.color(this, R.color.text), true);
        barName.setSingleLine(true);
        barName.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, WRAP, 1f);
        nl.setMarginStart(dp(12));
        head.addView(barName, nl);
        LinearLayout.LayoutParams hdl = new LinearLayout.LayoutParams(MATCH, WRAP);
        hdl.setMarginStart(dp(4));
        bar.addView(head, hdl);

        barButtons = new LinearLayout(this);
        barButtons.setOrientation(LinearLayout.HORIZONTAL);
        barButtons.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(MATCH, WRAP);
        bl.topMargin = dp(10);
        bar.addView(barButtons, bl);

        btnKeyboard = barButton(R.drawable.ic_keyboard, R.string.tb_keyboard, v -> {
            closeBar();
            showKeyboard();
        });
        btnGame = barButton(R.drawable.ic_gamepad, R.string.tv_game_controls, v -> {
            setGame(!input.game());
            closeBar(); // straight to the game
        });
        btnNextScreen = barButton(R.drawable.ic_screen_next, R.string.tb_screen_next, v -> nextScreen());
        ImageButton gear = Ui.iconButton(this, R.drawable.ic_settings, Ui.color(this, R.color.text),
                getString(R.string.settings), v -> openSettings());
        TvUi.focusRing(gear, dp(24));
        LinearLayout.LayoutParams gl = new LinearLayout.LayoutParams(dp(48), dp(48));
        gl.setMarginStart(dp(10));
        barButtons.addView(gear, gl);
        barButton(R.drawable.ic_power, R.string.disconnect, v -> finishSession());
        ImageButton hide = Ui.iconButton(this, R.drawable.ic_expand_less, Ui.color(this, R.color.text),
                getString(R.string.tb_hide), v -> closeBar());
        TvUi.focusRing(hide, dp(24));
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(dp(48), dp(48));
        hl.setMarginStart(dp(10));
        barButtons.addView(hide, hl);
        bar.setVisibility(View.GONE);
    }

    private TextView barButton(int icon, int label, View.OnClickListener l) {
        TextView b = Ui.button(this, getString(label), false, l);
        Drawable d = getDrawable(icon);
        if (d != null) {
            d = d.mutate();
            d.setTint(Ui.color(this, R.color.text));
            int s = dp(20);
            d.setBounds(0, 0, s, s);
            b.setCompoundDrawablesRelative(d, null, null, null);
            b.setCompoundDrawablePadding(dp(8));
        }
        TvUi.focusRing(b, dp(24));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        if (barButtons.getChildCount() > 0) lp.setMarginStart(dp(10));
        barButtons.addView(b, lp);
        return b;
    }

    private void buildOverlay() {
        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setClickable(true); // no input while not live
        overlay.setFocusable(false);
        int p = dp(28);
        overlay.setPadding(p, p, p, p);

        overlaySpinner = new ProgressBar(this);
        overlaySpinner.setIndeterminateTintList(ColorStateList.valueOf(Ui.color(this, R.color.accent)));
        overlay.addView(overlaySpinner, new LinearLayout.LayoutParams(dp(44), dp(44)));

        overlayTitle = Ui.text(this, "", 22, Color.WHITE, true);
        overlayTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        tlp.topMargin = dp(18);
        overlay.addView(overlayTitle, tlp);

        overlayDetail = Ui.text(this, "", 16, Ui.color(this, R.color.text_dim), false);
        overlayDetail.setGravity(Gravity.CENTER);
        overlayDetail.setMaxWidth(dp(520));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(WRAP, WRAP);
        dlp.topMargin = dp(8);
        overlay.addView(overlayDetail, dlp);

        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        overlayPrimary = TvUi.focusRing(Ui.button(this, "", true, null), dp(24));
        overlaySecondary = TvUi.focusRing(Ui.button(this, "", false, null), dp(24));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(WRAP, WRAP);
        b1.setMargins(dp(6), 0, dp(6), 0);
        buttons.addView(overlaySecondary, b1);
        buttons.addView(overlayPrimary, new LinearLayout.LayoutParams(b1));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(WRAP, WRAP);
        blp.topMargin = dp(22);
        overlay.addView(buttons, blp);
    }

    // =================================================================== the bar

    private void openBar() {
        if (!isLive() || barOpen) return;
        input.reset(); // a drag held with OK lets go
        barOpen = true;
        keyInput.setFocusable(false); // the arrows stay on the bar's buttons
        refreshBar();
        bar.setVisibility(View.VISIBLE);
        btnKeyboard.requestFocus();
        refreshChrome();
    }

    private void closeBar() {
        if (!barOpen) return;
        barOpen = false;
        bar.setVisibility(View.GONE);
        keyInput.setFocusableInTouchMode(true); // (and focusable again)
        keyInput.requestFocus();
        refreshChrome();
    }

    // ---- the game controls: the remote's buttons are a game's keys (TvInput), until they're switched off again

    private void setGame(boolean on) {
        input.setGame(on);
        float r = dp(24);
        btnGame.setBackground(Ui.ripple(on ? Ui.rounded(Ui.color(this, R.color.accent), r)
                : Ui.roundedStroke(Color.TRANSPARENT, Ui.color(this, R.color.stroke), dp(1), r), r));
        TvUi.focusRing(btnGame, r); // (white on the fill)
        int fg = on ? Color.WHITE : Ui.color(this, R.color.text);
        btnGame.setTextColor(fg);
        Drawable d = btnGame.getCompoundDrawablesRelative()[0];
        if (d != null) d.setTint(fg);
        handleIcon.setImageResource(on ? R.drawable.ic_gamepad : R.drawable.ic_expand_more);
    }

    // ---- settings, beside the picture (TvSettings)

    private void openSettings() {
        if (settingsOpen) return;
        input.reset();
        barOpen = false;
        bar.setVisibility(View.GONE);
        settingsOpen = true;
        keyInput.setFocusable(false); // the arrows stay on the settings
        TvSettings s = new TvSettings(this, this::settingsChanged);
        settingsPanel.removeAllViews();
        settingsPanel.addView(s.view, match());
        settingsPanel.setVisibility(View.VISIBLE);
        s.firstRow().requestFocus();
        refreshChrome();
    }

    private void closeSettings() {
        if (!settingsOpen) return;
        settingsOpen = false;
        settingsPanel.setVisibility(View.GONE);
        settingsPanel.removeAllViews();
        keyInput.setFocusableInTouchMode(true); // (and focusable again)
        keyInput.requestFocus();
        refreshChrome();
    }

    /** A setting changed: the remote's at once; the sound as the phone does it (SessionActivity, K_SOUND). */
    private void settingsChanged() {
        tvPrefs.applyTo(input);
        boolean on = prefs.sound();
        if (on == soundOn) return;
        soundOn = on;
        if (!on) audio.stop();
        HostConnection c = conn();
        if (c != null) c.setOptions(false, soundWanted());
    }

    private void refreshBar() {
        int n = hostInfo != null ? hostInfo.monitors.size() : 0;
        btnNextScreen.setVisibility(n > 1 ? View.VISIBLE : View.GONE);
        barName.setText(n > 1 ? hostName + "  ·  " + screenName(monitorIndex) : hostName);
    }

    /** What shows around the picture: the tab (with the bar closed), the bar's dot, the weak-connection note. */
    private void refreshChrome() {
        boolean live = isLive();
        if (!live && barOpen) closeBar();
        if (!live && settingsOpen) closeSettings();
        handle.setVisibility(live && !barOpen && !settingsOpen ? View.VISIBLE : View.GONE);
        weakBanner.setVisibility(weak && live ? View.VISIBLE : View.GONE);
        barDot.setBackground(Ui.circle(Ui.color(this, weak ? R.color.amber : R.color.green)));
        updateCapture();
    }

    // ---- a mouse, while a game hides the PC's pointer

    private void sawPointer(MotionEvent e) {
        if (mouseSeen || !e.isFromSource(InputDevice.SOURCE_MOUSE)) return;
        mouseSeen = true;
        updateCapture();
    }

    /**
     * While a game hides the PC's pointer, the TV hands a mouse's moves over (pointer capture): they go to the PC as a
     * real mouse's, so the game's camera turns as far as the mouse goes, instead of stopping at the edge of the TV.
     */
    private void updateCapture() {
        if (keyInput == null) return;
        boolean want = mouseSeen && !noCapture && relativeMouse() && isLive() && !barOpen && !settingsOpen
                && hasWindowFocus();
        if (want && !keyInput.hasPointerCapture() && keyInput.hasFocus()) keyInput.requestPointerCapture();
        else if (!want && keyInput.hasPointerCapture()) keyInput.releasePointerCapture();
    }

    // ---- screens (as on the phone, without "all screens")

    private void nextScreen() {
        if (hostInfo == null || hostInfo.monitors.size() < 2) return;
        List<Messages.Monitor> order = screensInOrder();
        int cur = monitorIndex == Protocol.MONITOR_PRIMARY || monitorIndex == Protocol.MONITOR_ALL
                ? (lastScreen >= 0 ? lastScreen : primaryScreen()) : monitorIndex, at = 0;
        for (int i = 0; i < order.size(); i++) if (order.get(i).index == cur) at = i;
        showScreen(order.get((at + 1) % order.size()).index);
    }

    private void showScreen(int index) {
        lastScreen = index;
        monitorIndex = index;
        HostConnection c = conn();
        if (c != null) c.selectMonitor(index);
        refreshBar();
    }

    private List<Messages.Monitor> screensInOrder() {
        List<Messages.Monitor> l = new ArrayList<>(hostInfo.monitors);
        Collections.sort(l, (x, y) -> x.left != y.left ? Integer.compare(x.left, y.left) : Integer.compare(x.top, y.top));
        return l;
    }

    private int primaryScreen() {
        if (hostInfo != null) for (Messages.Monitor m : hostInfo.monitors) if (m.primary) return m.index;
        return 0;
    }

    /** "Screen 2 of 3", counting from the left. */
    private String screenName(int index) {
        if (hostInfo != null) {
            int i0 = index == Protocol.MONITOR_PRIMARY ? primaryScreen() : index;
            List<Messages.Monitor> order = screensInOrder();
            for (int i = 0; i < order.size(); i++)
                if (order.get(i).index == i0) return getString(R.string.screen_n_of, i + 1, order.size());
        }
        return getString(R.string.menu_monitor);
    }

    // ---- the on-screen keyboard

    private void showKeyboard() {
        keyInput.requestFocus();
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController ic = getWindow().getInsetsController();
            if (ic != null) ic.show(WindowInsets.Type.ime());
        }
        if (imm != null) imm.showSoftInput(keyInput, 0);
    }

    // =================================================================== picture and pointer

    /** The picture fits the TV (above the on-screen keyboard while it's up). */
    private void placeVideo() {
        if (root.getWidth() <= 0 || root.getHeight() <= 0) return;
        viewport.setView(root.getWidth(), root.getHeight());
        viewport.setInsets(0, 0, 0, imeBottom, imeBottom);
        updateTransform();
    }

    private void updateTransform() {
        if (videoView == null) return;
        videoView.setTransform(viewport.textureMatrix(matrix));
        videoView.invalidate(); // a TextureView applies a new transform only when it redraws
        updateCursor();
    }

    private void updateCursor() {
        Messages.CursorShape s = shapes.get(shapeId);
        float base = s != null && s.height > 0 ? s.height : 24f;
        float cs = Ui.dp(this, 28) / base; // the phone's size (SessionActivity.updateCursor)
        cursorView.setPosition(viewport.toViewX(input.px), viewport.toViewY(input.py), cs);
    }

    // =================================================================== state

    @Override
    public void onState(RemoteSession.State s, int detail, String message) {
        state = s;
        stateDetail = detail;
        if (s == RemoteSession.State.WAITING_VIDEO) {
            waitingSince = System.currentTimeMillis();
            if (detail == RemoteSession.WAIT_NEW_STREAM) {
                // a new or resumed stream: the PC says again whether it's locked, and the next keyframe makes it live
                hostStatusFlags = 0;
                VideoDecoder d = decoder;
                if (d != null) d.resetStream();
            }
        }
        if (s != RemoteSession.State.LIVE && s != RemoteSession.State.WAITING_VIDEO) {
            input.reset();
            audio.stop(); // a new stream says its sound format again
        }
        refreshOverlay();
        refreshChrome();
    }

    private boolean isLive() {
        return state == RemoteSession.State.LIVE && (hostStatusFlags & (Protocol.HS_SECURE_DESKTOP | Protocol.HS_NO_SIGNAL)) == 0;
    }

    /** As on the phone (SessionActivity.refreshOverlay), in the TV's words; the remote's focus goes to its buttons. */
    private void refreshOverlay() {
        String title = null, detail = "";
        boolean spinner = false;
        int bg = 0xE6000000;
        String primary = null, secondary = null;
        Runnable onPrimary = null, onSecondary = null;
        boolean ever = session != null && session.everConnected();
        switch (state) {
            case CONNECTING:
                title = getString(R.string.conn_connecting, hostName);
                spinner = true;
                bg = Color.BLACK;
                secondary = getString(R.string.cancel);
                onSecondary = this::finishSession;
                break;
            case WAITING_VIDEO:
                if ((hostStatusFlags & Protocol.HS_SECURE_DESKTOP) != 0) {
                    title = getString(R.string.conn_secure);
                    detail = getString(R.string.conn_secure_hint);
                } else if ((hostStatusFlags & Protocol.HS_NO_SIGNAL) != 0 && hostStatusMsg != null && !hostStatusMsg.isEmpty()) {
                    title = hostStatusMsg;
                    spinner = true;
                } else {
                    title = getString(R.string.conn_waiting_video);
                    spinner = true;
                }
                bg = ever && format != null ? 0xD9000000 : Color.BLACK;
                secondary = getString(R.string.cancel);
                onSecondary = this::finishSession;
                break;
            case LOST: {
                int attempt = Math.max(0, stateDetail);
                spinner = true;
                bg = ever ? 0xE0000000 : Color.BLACK;
                if (stateDetail == RemoteSession.LOST_BACKGROUND) {
                    title = getString(R.string.conn_paused_bg);
                    detail = getString(R.string.conn_reconnecting_simple);
                } else if (!ever && attempt >= 3) {
                    title = getString(R.string.conn_unreachable, hostName);
                    detail = getString(R.string.tv_conn_unreachable_hint);
                } else {
                    title = ever ? getString(R.string.conn_lost) : getString(R.string.conn_connecting, hostName);
                    detail = attempt > 0 ? getString(R.string.conn_reconnecting, attempt) : getString(R.string.conn_reconnecting_simple);
                    if (attempt >= 3) detail += "\n\n" + getString(R.string.tv_conn_unreachable_hint);
                }
                secondary = getString(R.string.cancel);
                onSecondary = this::finishSession;
                break;
            }
            case ENDED:
                switch (stateDetail) {
                    case RemoteSession.END_STOPPED_ON_PC: title = getString(R.string.conn_ended_pc); break;
                    case RemoteSession.END_REPLACED:
                        title = session.otherDevice().isEmpty() ? getString(R.string.conn_ended_replaced)
                                : getString(R.string.conn_taken_over_by, session.otherDevice());
                        break;
                    case RemoteSession.END_HOST_EXIT: title = getString(R.string.conn_ended_host_exit); break;
                    default: title = getString(R.string.conn_disconnected);
                }
                bg = 0xF0000000;
                if (stateDetail == RemoteSession.END_REPLACED && session.canTakeOver()) {
                    primary = getString(R.string.take_over);
                    onPrimary = () -> session.takeOver();
                } else {
                    primary = getString(R.string.reconnect);
                    onPrimary = () -> session.retryNow();
                }
                secondary = getString(R.string.close);
                onSecondary = this::finishSession;
                break;
            case FAILED:
                bg = 0xF0000000;
                switch (stateDetail) {
                    case RemoteSession.FAIL_UNLINKED: title = getString(R.string.tv_conn_unlinked, hostName); break;
                    case RemoteSession.FAIL_IDENTITY: title = getString(R.string.conn_identity, hostName); break;
                    case RemoteSession.FAIL_BUSY:
                        title = session.otherDevice().isEmpty() ? getString(R.string.conn_busy)
                                : getString(R.string.conn_busy_by, session.otherDevice());
                        if (session.canTakeOver()) {
                            primary = getString(R.string.take_over);
                            onPrimary = () -> session.takeOver();
                        } else {
                            primary = getString(R.string.retry);
                            onPrimary = () -> session.retryNow();
                        }
                        break;
                    case RemoteSession.FAIL_VERSION: title = getString(R.string.conn_version); break;
                    default: title = getString(R.string.conn_disconnected);
                }
                secondary = getString(R.string.close);
                onSecondary = this::finishSession;
                break;
            case LIVE:
            default:
                if ((hostStatusFlags & Protocol.HS_SECURE_DESKTOP) != 0) {
                    title = getString(R.string.conn_secure);
                    detail = getString(R.string.conn_secure_hint);
                    bg = 0xD9000000;
                } else if ((hostStatusFlags & Protocol.HS_NO_SIGNAL) != 0) {
                    title = hostStatusMsg == null || hostStatusMsg.isEmpty() ? getString(R.string.conn_waiting_video) : hostStatusMsg;
                    spinner = true;
                    bg = 0xD9000000;
                }
                break;
        }
        View focus = getCurrentFocus();
        boolean onOverlay = focus == overlayPrimary || focus == overlaySecondary;
        if (title == null) {
            overlay.setVisibility(View.GONE);
            if (onOverlay && !barOpen) keyInput.requestFocus();
            return;
        }
        overlay.setVisibility(View.VISIBLE);
        overlay.setBackgroundColor(bg);
        overlaySpinner.setVisibility(spinner ? View.VISIBLE : View.GONE);
        overlayTitle.setText(title);
        overlayDetail.setText(detail);
        overlayDetail.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        setOverlayButton(overlayPrimary, primary, onPrimary);
        setOverlayButton(overlaySecondary, secondary, onSecondary);
        if (!onOverlay || focus.getVisibility() != View.VISIBLE) {
            TextView first = primary != null ? overlayPrimary : secondary != null ? overlaySecondary : null;
            if (first != null) first.requestFocus();
        }
    }

    private void setOverlayButton(TextView b, String label, final Runnable action) {
        if (label == null) {
            b.setVisibility(View.GONE);
            return;
        }
        b.setVisibility(View.VISIBLE);
        b.setText(label);
        b.setOnClickListener(v -> action.run());
    }

    @Override
    public void onWeak(boolean w) {
        weak = w;
        refreshChrome();
    }

    @Override
    public void onConnected(HostConnection c, boolean background) {
        hostInfo = c.hostInfo();
        if (hostInfo != null && hostInfo.hostName != null && !hostInfo.hostName.isEmpty()) {
            PairedHost h = store.get(hostId);
            if (h != null) hostName = h.name();
        }
        refreshBar();
        shapes.clear();
        shapeId = -1;
        cursorView.setShape(null);
        hostStatusFlags = 0;
        VideoDecoder d = decoder;
        if (d != null) d.resetStream();
        // always START (RemoteSession pauses right after when the TV app is in the background)
        int[] p = Prefs.streamParams(this, prefs.quality());
        int[] dec = VideoDecoder.maxSize(); // a picture the TV's decoder takes
        c.startStream(monitorIndex, p[0], p[1], p[2], p[3], false, soundWanted(), dec[0], dec[1]);
    }

    /** The PC's sound is asked for: the PC can send it (DeskLink 2.7). */
    private boolean soundWanted() {
        Messages.HostInfo i = hostInfo;
        return prefs.sound() && i != null && i.can(Protocol.CAP_AUDIO);
    }

    private HostConnection conn() {
        RemoteSession s = session;
        return s == null ? null : s.connection();
    }

    // =================================================================== HostConnection.Listener (network thread)

    @Override
    public void onAudioFormat(Messages.AudioFormat f) {
        boolean none = f.codec == Protocol.AUDIO_CODEC_NONE;
        if (none) audio.stop();
        else if (prefs.sound()) audio.start(f);
    }

    @Override
    public void onAudioData(long timestampUs, byte[] data, int off, int len) {
        audio.feed(data, off, len);
    }

    @Override
    public void onVideoFormat(Messages.VideoFormat f) {
        Messages.VideoFormat prev = netFormat;
        netFormat = f;
        final boolean changed = prev != null && (prev.width != f.width || prev.height != f.height || prev.monitor != f.monitor
                || prev.desktopWidth != f.desktopWidth || prev.desktopHeight != f.desktopHeight);
        VideoDecoder d = decoder;
        if (d != null) {
            d.setSize(f.width, f.height);
            if (changed) d.resetStream(); // here (network thread), so the keyframe after VIDEO_FORMAT isn't dropped
        }
        main.post(() -> {
            boolean desktopChanged = format == null || format.desktopWidth != f.desktopWidth || format.desktopHeight != f.desktopHeight;
            format = f;
            if (f.monitor != Protocol.MONITOR_ALL && hostInfo != null && f.monitor < hostInfo.monitors.size()) {
                monitorIndex = f.monitor;
                lastScreen = f.monitor;
                refreshBar();
            }
            viewport.setDesktop(f.desktopWidth, f.desktopHeight);
            if (desktopChanged) input.setPointer(f.desktopWidth / 2f, f.desktopHeight / 2f);
            updateTransform();
            if (changed && session != null) {
                session.videoReset(); // size or screen changed: the old picture isn't live anymore
                HostConnection c = session.connection();
                if (c != null) c.requestKeyframe();
            }
        });
    }

    @Override
    public void onVideoFrame(int frameId, boolean keyframe, long timestampUs, byte[] data, int off, int len) {
        VideoDecoder d = decoder;
        if (d != null) d.submit(data, off, len, keyframe, timestampUs);
    }

    @Override
    public void onCursorShape(Messages.CursorShape s) {
        main.post(() -> {
            shapes.put(s.id, s);
            if (s.id == shapeId) {
                cursorView.setShape(s);
                updateCursor();
            }
        });
    }

    @Override
    public void onCursorState(int x, int y, boolean visible, int sid) {
        main.post(() -> {
            cursorView.setCursorVisible(visible);
            if (visible != pcCursorShown) {
                pcCursorShown = visible;
                updateCapture();
            }
            if (sid != shapeId) {
                shapeId = sid;
                cursorView.setShape(shapes.get(sid));
            }
            // where the PC says its pointer is, unless the mouse or the remote is moving it right now
            if (!input.busy() && (lastInputMs == 0 || SystemClock.uptimeMillis() - lastInputMs > 400)) input.setPointer(x, y);
            updateCursor();
        });
    }

    @Override
    public void onHostStatus(int flags, String message) {
        main.post(() -> {
            hostStatusFlags = flags;
            hostStatusMsg = message;
            if (!isLive()) input.reset();
            refreshOverlay();
            refreshChrome();
        });
    }

    @Override
    public void onNotice(int level, String text) {
        main.post(() -> Toast.makeText(this, text, Toast.LENGTH_LONG).show());
    }

    // =================================================================== decoder (as SessionActivity runs it)

    /**
     * The TextureView's surface. It goes once the view is done with it and no decoder draws on it any more: a codec
     * whose surface is taken away while it still holds it can hang, and a codec can't draw on a surface another one
     * still holds. Main thread.
     */
    private final class VideoSurface {
        final SurfaceTexture st;
        final Surface surface;
        int users;        // decoders drawing on it, or still letting go of it
        boolean viewGone; // the TextureView is done with it

        VideoSurface(SurfaceTexture st) {
            this.st = st;
            surface = new Surface(st);
        }

        void done() {
            users--;
            if (viewGone) {
                releaseIfUnused();
            } else if (users == 0 && this == videoSurface && waitingForSurface) {
                waitingForSurface = false;
                surfaceHandler.removeCallbacks(surfaceTimeout);
                startDecoder();
            }
        }

        void viewGone() {
            viewGone = true;
            releaseIfUnused();
        }

        private void releaseIfUnused() {
            if (users > 0) return;
            surface.release();
            st.release();
        }
    }

    // the last decoder didn't let go of the surface in time (a codec call hangs): the picture gets a new surface
    private final Runnable surfaceTimeout = () -> {
        if (!waitingForSurface) return;
        waitingForSurface = false;
        if (!started || decoder != null || isFinishing()) return;
        pcLog("the last decoder didn't let go of the picture's surface in 1.5 s: drawing on a new one");
        newVideoView();
    };

    @Override
    public void onSurfaceTextureAvailable(SurfaceTexture st, int w, int h) {
        videoSurface = new VideoSurface(st);
        placeVideo();
        startDecoder();
    }

    @Override
    public void onSurfaceTextureSizeChanged(SurfaceTexture st, int w, int h) {
        placeVideo();
    }

    @Override
    public boolean onSurfaceTextureDestroyed(SurfaceTexture st) {
        VideoSurface vs = videoSurface;
        if (vs == null || vs.st != st) return true;
        if (decoderSurface == vs) stopDecoder();
        videoSurface = null;
        waitingForSurface = false;
        surfaceHandler.removeCallbacks(surfaceTimeout);
        vs.viewGone(); // released here once no decoder holds it
        return false;
    }

    @Override
    public void onSurfaceTextureUpdated(SurfaceTexture st) {}

    private void startDecoder() {
        VideoSurface vs = videoSurface;
        if (!started || vs == null || decoder != null || isFinishing()) return;
        if (vs.users > 0) {
            if (!waitingForSurface) {
                waitingForSurface = true;
                surfaceHandler.postDelayed(surfaceTimeout, 1500);
            }
            return;
        }
        VideoDecoder d = new VideoDecoder(vs.surface, this);
        if (format != null) d.setSize(format.width, format.height);
        vs.users++;
        decoderSurface = vs;
        d.start();
        decoder = d;
        decoderStartedAt = SystemClock.elapsedRealtime();
        HostConnection c = conn();
        if (c != null) c.requestKeyframe();
    }

    private void stopDecoder() {
        VideoDecoder d = decoder;
        VideoSurface vs = decoderSurface;
        decoder = null;
        decoderSurface = null;
        if (d == null) return;
        d.release(() -> surfaceHandler.post(() -> {
            if (vs != null) vs.done();
        }));
    }

    private void newVideoView() {
        TextureView old = videoView;
        TextureView v = new TextureView(this);
        v.setSurfaceTextureListener(this);
        root.addView(v, root.indexOfChild(old), match());
        videoView = v;
        root.removeView(old);
        updateTransform();
    }

    private void giveUpOnDecoder(DecoderWatch.Trouble t) {
        VideoDecoder.gaveNothing(t.codec);
        pcLog("gave up on " + (t.codec.isEmpty() ? "the decoder" : t.codec) + ": " + t.why + "; next: "
                + VideoDecoder.next());
        stopDecoder();
        if (t.surface) newVideoView();
        else startDecoder();
        refreshOverlay();
    }

    private void switchToFasterDecoder(VideoDecoder vd) {
        if (vd != decoder || SystemClock.elapsedRealtime() - decoderStartedAt < 10_000) return;
        String faster = VideoDecoder.better(vd.codecName());
        if (faster == null) return;
        pcLog("trying " + faster + " again instead of " + vd.codecName());
        stopDecoder();
        startDecoder();
    }

    /** Every second: the keyframe safety net, a decoder that shows nothing, the sound's problems (for the PC's log). */
    private void check() {
        HostConnection c = conn();
        if (c != null && state == RemoteSession.State.WAITING_VIDEO && System.currentTimeMillis() - waitingSince > 3000) {
            waitingSince = System.currentTimeMillis();
            c.requestKeyframe();
        }
        VideoDecoder vd = decoder;
        if (vd != null && c != null && (state == RemoteSession.State.WAITING_VIDEO || state == RemoteSession.State.LIVE)) {
            DecoderWatch.Trouble t = vd.trouble();
            if (t != null) giveUpOnDecoder(t);
            else if (state == RemoteSession.State.LIVE) switchToFasterDecoder(vd);
        }
        String soundProblem = audio.takeProblem();
        if (soundProblem != null) pcLog(soundProblem);
        String soundReport = audio.takeReport();
        if (soundReport != null) pcLog(soundReport);
    }

    /** A line for the PC's log (PC 2.9 and later). Any thread. */
    private void pcLog(String line) {
        Log.i("DeskLink", line);
        synchronized (pcLogLock) {
            long now = SystemClock.elapsedRealtime();
            if (now - pcLogMinute >= 60_000) {
                pcLogMinute = now;
                pcLogCount = 0;
            }
            if (++pcLogCount > 20) return;
        }
        HostConnection c = conn();
        if (c != null) c.clientLog(line);
    }

    @Override
    public void onDecoderEvent(String line) { pcLog(line); }

    @Override
    public void onFirstFrame() {
        main.post(() -> {
            if (session != null) session.firstFrame();
        });
    }

    @Override
    public void onFrameRendered() {}

    @Override
    public void onNeedKeyframe() {
        HostConnection c = conn();
        if (c != null) c.requestKeyframe();
    }

    @Override
    public void onDecoderReset() {
        main.post(() -> {
            if (session != null) session.videoReset();
        });
    }

    // =================================================================== TvInput.Sink

    @Override
    public boolean inputEnabled() { return isLive(); }

    @Override
    public boolean keysToBar() { return barOpen || settingsOpen; }

    @Override
    public boolean relativeMouse() {
        Messages.HostInfo i = hostInfo;
        return !pcCursorShown && i != null && i.can(Protocol.CAP_REL_MOUSE);
    }

    @Override
    public void moveBy(int dx, int dy) {
        lastInputMs = SystemClock.uptimeMillis();
        HostConnection c = conn();
        if (c != null) c.mouseRel(dx, dy);
        updateCursor();
    }

    @Override
    public void movePointer(float x, float y) {
        lastInputMs = SystemClock.uptimeMillis();
        HostConnection c = conn();
        if (c != null) c.mouseMove(Math.round(x), Math.round(y));
        updateCursor();
    }

    @Override
    public void button(int button, boolean down) {
        lastInputMs = SystemClock.uptimeMillis();
        HostConnection c = conn();
        if (c != null) c.mouseButton(button, down);
    }

    @Override
    public void wheel(int dy, int dx) {
        HostConnection c = conn();
        if (c != null) c.mouseWheel(dy, dx);
    }

    @Override
    public boolean keyboardKey(KeyEvent e) { return keyInput.handleKey(e); }

    @Override
    public void pcKey(int vk, boolean down) { keyEvent(vk, down); }

    @Override
    public void held() { cursorView.showHold(); }

    // =================================================================== KeyInputView.Sink (keyboards)

    @Override
    public void typeText(String text) {
        HostConnection c = conn();
        if (c == null || !isLive()) return;
        c.text(text);
    }

    /** As on the phone: a PC with PASTE (2.10+) pastes it; otherwise it's typed, a line break being Shift+Enter. */
    @Override
    public void pasteText(String text) {
        HostConnection c = conn();
        if (c == null || !isLive()) return;
        Messages.HostInfo hi = c.hostInfo();
        if (hi != null && hi.can(Protocol.CAP_PASTE) && c.paste(text)) return;
        String[] lines = KeyInputView.lines(text);
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) {
                c.key(Vk.SHIFT, true);
                c.keyTap(Vk.RETURN);
                c.key(Vk.SHIFT, false);
            }
            c.text(lines[i]);
        }
    }

    @Override
    public void keyTap(int vk) {
        HostConnection c = conn();
        if (c == null || !isLive()) return;
        c.keyTap(vk);
    }

    /** Key-ups always go out, so nothing stays held on the PC. */
    @Override
    public void keyEvent(int vk, boolean down) {
        HostConnection c = conn();
        if (c == null || (down && !isLive())) return;
        c.key(vk, down);
    }

    @Override
    public boolean modifiersActive() { return false; }
}
