package com.desklink.app;

import android.os.Handler;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.desklink.core.Protocol;
import com.desklink.core.Vk;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * DeskLink TV's input, for the PC.
 * <ul>
 * <li>A mouse or touchpad (such as a keyboard with a touchpad): where the TV's pointer is over the picture is where the
 * PC's pointer goes. While a game hides the PC's pointer, the TV hands its pointer over ({@link #onCaptured}) and the
 * moves go as a real mouse's, by counts, so the game's camera turns. Its buttons are the PC's buttons, its wheel (two
 * fingers on a touchpad) scrolls. A right button that the TV turns into Back (a setting on some TVs) is still a right
 * click.</li>
 * <li>A keyboard with letters: its keys are the PC's keys, down while they're held (a game's W walks), taken before the
 * TV's on-screen keyboard can see them ({@link #onKeyPreIme}), so it doesn't pop up for them. Punctuation, and Shift with
 * the number row, are typed as the TV's keyboard layout has them: those are where keyboard layouts differ.</li>
 * <li>The TV's remote: the arrows move the PC's pointer (slowly at first, faster the longer they're held; with momentum
 * it carries on after they're let go), OK clicks, OK held right-clicks, OK held while an arrow moves the pointer drags.
 * While a game hides the PC's pointer, the arrows turn its camera. With the game controls on, each of the remote's
 * buttons is a key, a mouse button or a turn of the camera instead, held as long as the button is ({@link TvPrefs}).</li>
 * <li>Play/pause, next and previous (a keyboard's or the remote's) play and pause on the PC.</li>
 * </ul>
 * Main thread.
 */
final class TvInput {
    interface Sink {
        /** The picture is live: input goes to the PC. */
        boolean inputEnabled();
        /** DeskLink's bar (or its settings) is open: keys are for its buttons. */
        boolean keysToBar();
        /** The PC's pointer to x, y (desktop pixels). */
        void movePointer(float x, float y);
        /** The PC hides its pointer (a game is playing) and takes mouse moves by counts ({@link #moveBy}). */
        boolean relativeMouse();
        /** The mouse moves by dx, dy counts, as a real mouse's: a game's camera turns. */
        void moveBy(int dx, int dy);
        /** A PC mouse button ({@link Protocol#BTN_LEFT}...). */
        void button(int button, boolean down);
        /** 120 = one notch; dy > 0 = up, dx > 0 = right. */
        void wheel(int dy, int dx);
        /** A keyboard's character that has no key of its own on the PC, to type; false if it isn't one. */
        boolean keyboardKey(KeyEvent e);
        /** A key for the PC by its Windows code. */
        void pcKey(int vk, boolean down);
        /** OK was held and a right click went out: show it at the pointer. */
        void held();
    }

    /** Whether a key comes from a keyboard with letters (its keys go to the PC) rather than from the TV's remote. */
    interface Keyboards {
        boolean fromKeyboard(KeyEvent e);
    }

    static final Keyboards DEVICES = e -> {
        InputDevice d = e.getDevice();
        return d != null && d.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC;
    };

    /** OK held this long: a right click. */
    static final long OK_HOLD_MS = 600;
    private static final long TICK_MS = 16;
    /**
     * The remote's arrows at pointer speed 5, in widths of the PC's screen per second: a short press moves the pointer a
     * little (small targets), and held, it speeds up over ARROW_RAMP_MS to cross the screen in about two seconds.
     */
    static final float ARROW_START = 0.08f, ARROW_TOP = 0.7f;
    static final long ARROW_RAMP_MS = 1200;
    /** Pointer speed 1 … 9: the arrows' speeds times this (5 is the speed above); a faster one also speeds up sooner. */
    static final float[] SPEEDS = {0.5f, 0.62f, 0.75f, 0.87f, 1f, 1.3f, 1.65f, 2.1f, 2.7f};
    /**
     * Momentum 0 (off) … 9: once the arrows are let go, the pointer slows down over about this many ms, carrying on
     * about its speed times this.
     */
    static final float[] GLIDE_MS = {0, 80, 120, 170, 230, 300, 380, 470, 580, 700};
    private static final float GLIDE_STOP = 30; // desktop pixels a second: slower than that, it has stopped
    /** Camera speed 1 … 9: a held turn's mouse counts a second, at full speed (it starts at CAMERA_START of it). */
    static final float[] CAMERA_COUNTS = {250, 350, 500, 700, 1000, 1400, 2000, 2800, 4000};
    private static final float CAMERA_START = 0.35f;
    private static final long CAMERA_RAMP_MS = 500;

    /** What a remote button does with the game controls on: 1 … 0xFE is a key (its Windows code), or one of these. */
    static final int ACT_LEFT_CLICK = 0x101, ACT_RIGHT_CLICK = 0x102, ACT_TURN_LEFT = 0x111, ACT_TURN_RIGHT = 0x112,
            ACT_LOOK_UP = 0x113, ACT_LOOK_DOWN = 0x114;
    /** The remote's buttons with the game controls on, in TvPrefs' order. */
    static final int R_UP = 0, R_DOWN = 1, R_LEFT = 2, R_RIGHT = 3, R_OK = 4, REMOTE_BUTTONS = 5;
    /** Up walks forward, down walks back, left and right turn, OK is the left button: a first-person game. */
    static final int[] DEFAULT_ACTIONS = {0x57 /* W */, 0x53 /* S */, ACT_TURN_LEFT, ACT_TURN_RIGHT, ACT_LEFT_CLICK};

    private static final int BUTTONS = MotionEvent.BUTTON_PRIMARY | MotionEvent.BUTTON_SECONDARY
            | MotionEvent.BUTTON_TERTIARY;
    private static final int[] BUTTON_ORDER = {MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_SECONDARY,
            MotionEvent.BUTTON_TERTIARY};

    // what a key that went down was taken as: its key-up goes the same way
    private static final int KIND_TEXT = 1, KIND_ENTER = 2, KIND_ARROW = 3, KIND_OK = 4, KIND_MEDIA = 5, KIND_KEY = 6,
            KIND_GAME = 7;

    // a held camera turn: 1 left, 2 right, 4 up, 8 down
    private static final int CAM_LEFT = 1, CAM_RIGHT = 2, CAM_UP = 4, CAM_DOWN = 8;

    private final Sink sink;
    private final Viewport vp;
    private final Handler handler;
    Keyboards keyboards = DEVICES;

    // settings (TvPrefs)
    private float speed = 1f, glideMs, cameraCounts = CAMERA_COUNTS[4];
    private final int[] actions = DEFAULT_ACTIONS.clone();
    private boolean game;

    /** The PC's pointer, desktop pixels. */
    float px = 960, py = 540;
    private int held;               // MotionEvent.BUTTON_* bits down on the PC
    private boolean rightFromBack;  // the right button is down because of a mouse's Back key
    private float wheelY, wheelX;   // parts of a notch not sent yet
    private float relX, relY;       // parts of a mouse count not sent yet (the remote's moves while a game plays)
    private float capX, capY;       // the same, for a mouse the TV handed over
    private final Map<Integer, Integer> taken = new HashMap<>(); // keys down, and what they were taken as

    // the remote: the pointer
    private int arrows;             // held: 1 left, 2 right, 4 up, 8 down
    private long arrowsSince;
    private float vx, vy;           // the pointer's speed at the last step, desktop pixels a second (for momentum)
    private boolean gliding;        // carrying on after the arrows were let go
    private boolean okDown, okPending, okDrag;

    // the remote: the game controls
    private final Map<Integer, Integer> gameTaken = new HashMap<>(); // the remote's key, and what its press holds
    private final Map<Integer, Integer> holds = new HashMap<>();     // what's held, and by how many of its buttons
    private int camera;             // CAM_* held
    private long cameraSince;
    private float camX, camY;       // parts of a count not sent yet

    private boolean ticking;
    private long lastTick;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.uptimeMillis();
            long ms = Math.max(0, now - lastTick);
            lastTick = now;
            if (arrows != 0) step(ms);
            else if (gliding) glide(ms);
            if (camera != 0) stepCamera(ms);
            if (arrows != 0 || gliding || camera != 0) handler.postDelayed(this, TICK_MS);
            else ticking = false;
        }
    };

    private final Runnable okHold = this::okHeld;

    /** OK held without an arrow: a right click. */
    private void okHeld() {
        if (!okDown || !okPending) return;
        okPending = false;
        sink.button(Protocol.BTN_RIGHT, true);
        sink.button(Protocol.BTN_RIGHT, false);
        sink.held();
    }

    TvInput(Sink sink, Viewport vp, Handler handler) {
        this.sink = sink;
        this.vp = vp;
        this.handler = handler;
    }

    // ------------------------------------------------------------------ settings

    /** Pointer speed, 1 … 9 (5: as before there was a setting). */
    void setSpeed(int level) { speed = SPEEDS[Math.max(1, Math.min(SPEEDS.length, level)) - 1]; }

    /** Momentum, 0 (off) … 9. */
    void setMomentum(int level) {
        glideMs = GLIDE_MS[Math.max(0, Math.min(GLIDE_MS.length - 1, level))];
        if (glideMs == 0) gliding = false;
    }

    /** How fast a held turn turns a game's camera, 1 … 9. */
    void setCameraSpeed(int level) { cameraCounts = CAMERA_COUNTS[Math.max(1, Math.min(CAMERA_COUNTS.length, level)) - 1]; }

    /** What each of the remote's buttons does with the game controls on (R_UP … R_OK). */
    void setActions(int[] a) {
        for (int i = 0; i < REMOTE_BUTTONS && i < a.length; i++) actions[i] = a[i];
    }

    /** The game controls on or off: whatever the remote held lets go first. */
    void setGame(boolean on) {
        if (on == game) return;
        reset();
        game = on;
    }

    boolean game() { return game; }

    // ------------------------------------------------------------------ state

    /** Something moves the pointer or holds a button right now (the PC's own pointer reports wait). */
    boolean busy() { return held != 0 || arrows != 0 || okDown || gliding || camera != 0 || !holds.isEmpty(); }

    /** Where the PC says its pointer is. */
    void setPointer(float x, float y) {
        px = clampX(x);
        py = clampY(y);
    }

    /** Lets go of everything held on the PC (a drag, buttons, the game controls' keys) and stops the pointer. */
    void reset() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(okHold);
        ticking = false;
        arrows = 0;
        gliding = false;
        vx = vy = 0;
        if (okDrag) sink.button(Protocol.BTN_LEFT, false);
        okDown = okPending = okDrag = false;
        List<Integer> was = new ArrayList<>(holds.keySet());
        holds.clear();
        gameTaken.clear();
        camera = 0;
        for (int act : was) send(act, false);
        rightFromBack = false;
        release(0);
        wheelY = wheelX = relX = relY = capX = capY = camX = camY = 0;
    }

    private void startTicks() {
        if (ticking) return;
        ticking = true;
        lastTick = SystemClock.uptimeMillis();
        handler.postDelayed(tick, TICK_MS);
    }

    // ------------------------------------------------------------------ mouse, touchpad

    static boolean isPointer(MotionEvent e) {
        return e.isFromSource(InputDevice.SOURCE_MOUSE) || e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                || e.isFromSource(InputDevice.SOURCE_STYLUS);
    }

    /** An event from a mouse or touchpad over the picture (or a touch); true if it was one. */
    boolean onMouse(MotionEvent e) {
        if (!isPointer(e)) return false;
        gliding = false;
        int action = e.getActionMasked();
        if (!sink.inputEnabled()) {
            release(0);
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_SCROLL:
                moveTo(e);
                scroll(e);
                return true;
            case MotionEvent.ACTION_HOVER_EXIT:
                return true;
            case MotionEvent.ACTION_CANCEL:
                release(0);
                return true;
            default:
                break;
        }
        int buttons;
        if (e.isFromSource(InputDevice.SOURCE_MOUSE)) {
            buttons = e.getButtonState() & BUTTONS;
        } else { // a finger or a pen on a touchscreen: the left button, where it touches
            buttons = action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE ? MotionEvent.BUTTON_PRIMARY : 0;
        }
        if (action == MotionEvent.ACTION_UP) buttons = 0;
        moveTo(e); // first: a click goes where the pointer is
        release(buttons);
        return true;
    }

    /**
     * A mouse's event while the TV has handed its pointer over (a game hides the PC's pointer): the moves go by counts,
     * as a real mouse's. True if it was one.
     */
    boolean onCaptured(MotionEvent e) {
        if (!e.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)) return false; // (a touchpad hands over its fingers)
        gliding = false;
        int action = e.getActionMasked();
        if (!sink.inputEnabled()) {
            release(0);
            return true;
        }
        if (action == MotionEvent.ACTION_SCROLL) {
            scroll(e);
            return true;
        }
        float dx = e.getX(), dy = e.getY(); // by how much it moved (several moves may come in one event)
        for (int h = 0; h < e.getHistorySize(); h++) {
            dx += e.getHistoricalX(h);
            dy += e.getHistoricalY(h);
        }
        capX += dx;
        capY += dy;
        int ix = (int) capX, iy = (int) capY;
        if (ix != 0 || iy != 0) {
            capX -= ix;
            capY -= iy;
            px = clampX(px + ix);
            py = clampY(py + iy);
            sink.moveBy(ix, iy);
        }
        int buttons = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL ? 0 : e.getButtonState() & BUTTONS;
        release(buttons);
        return true;
    }

    private void scroll(MotionEvent e) {
        wheelY += e.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120f;
        wheelX += e.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120f;
        int wy = (int) wheelY, wx = (int) wheelX;
        if (wy != 0 || wx != 0) {
            wheelY -= wy;
            wheelX -= wx;
            sink.wheel(wy, wx);
        }
    }

    private void moveTo(MotionEvent e) {
        float x = clampX(vp.toDesktopX(e.getX())), y = clampY(vp.toDesktopY(e.getY()));
        if (x == px && y == py) return;
        px = x;
        py = y;
        sink.movePointer(x, y);
    }

    /** Makes the PC's buttons match {@code want} (MotionEvent.BUTTON_* bits): ups first, then downs. */
    private void release(int want) {
        if (rightFromBack) want |= MotionEvent.BUTTON_SECONDARY; // up when its Back key comes up
        int changed = want ^ held;
        if (changed == 0) return;
        for (int bit : BUTTON_ORDER) if ((changed & bit) != 0 && (want & bit) == 0) sink.button(pcButton(bit), false);
        for (int bit : BUTTON_ORDER) if ((changed & bit) != 0 && (want & bit) != 0) sink.button(pcButton(bit), true);
        held = want;
    }

    private static int pcButton(int bit) {
        switch (bit) {
            case MotionEvent.BUTTON_SECONDARY: return Protocol.BTN_RIGHT;
            case MotionEvent.BUTTON_TERTIARY: return Protocol.BTN_MIDDLE;
            default: return Protocol.BTN_LEFT;
        }
    }

    private float clampX(float x) { return Math.max(0, Math.min(vp.deskW - 1, x)); }

    private float clampY(float y) { return Math.max(0, Math.min(vp.deskH - 1, y)); }

    // ------------------------------------------------------------------ keys

    /**
     * A key before the TV's on-screen keyboard sees it: a keyboard's keys go to the PC from here, so the on-screen
     * keyboard neither takes them nor pops up for them. The remote's go on to the on-screen keyboard (while it's up,
     * they move on it), then to {@link #onKey}. True if taken.
     */
    boolean onKeyPreIme(KeyEvent e) {
        return keyboards.fromKeyboard(e) && onKey(e);
    }

    /** A key; true if it went to the PC (or moved the pointer, or clicked). */
    boolean onKey(KeyEvent e) {
        int kc = e.getKeyCode();
        if (kc == KeyEvent.KEYCODE_BACK) return onBackKey(e);
        switch (e.getAction()) {
            case KeyEvent.ACTION_UP: {
                Integer kind = taken.remove(kc);
                if (kind == null) return false;
                up(e, kind);
                return true;
            }
            case KeyEvent.ACTION_MULTIPLE: // characters a keyboard sends at once
                return sink.inputEnabled() && !sink.keysToBar() && keyboards.fromKeyboard(e) && sink.keyboardKey(e);
            default: {
                Integer kind = taken.get(kc);
                if (kind != null && e.getRepeatCount() > 0) {
                    // held: a keyboard's key repeats on the PC, as a PC's own does; the remote's don't
                    if (kind == KIND_KEY) sink.pcKey(KeyInputView.keycodeToVk(kc), true);
                    else if (kind == KIND_TEXT) sink.keyboardKey(e);
                    return true;
                }
                if (kind != null) taken.remove(kc); // its up went missing (DeskLink was away): this is a new press
                if (e.getRepeatCount() > 0 || !sink.inputEnabled() || sink.keysToBar()) return false;
                int k = down(e);
                if (k == 0) return false;
                taken.put(kc, k);
                return true;
            }
        }
    }

    private int down(KeyEvent e) {
        int kc = e.getKeyCode();
        int media = mediaVk(kc);
        if (media != 0) {
            sink.pcKey(media, true);
            return KIND_MEDIA;
        }
        if (keyboards.fromKeyboard(e)) {
            if (kc == KeyEvent.KEYCODE_DPAD_CENTER) { // a keyboard's OK, between its arrows: Enter
                sink.pcKey(Vk.RETURN, true);
                return KIND_ENTER;
            }
            int vk = KeyInputView.keycodeToVk(kc);
            if (vk != 0 && !typed(e)) { // the PC's key, down until it comes up
                sink.pcKey(vk, true);
                return KIND_KEY;
            }
            return sink.keyboardKey(e) ? KIND_TEXT : 0; // the character, as the TV's keyboard layout makes it
        }
        gliding = false; // the remote: any of its keys stops the pointer carrying on
        if (game) return gameDown(kc) ? KIND_GAME : 0;
        int bit = arrowBit(kc);
        if (bit != 0) {
            arrowDown(bit);
            return KIND_ARROW;
        }
        if (isOk(kc)) {
            okDown();
            return KIND_OK;
        }
        return 0;
    }

    private void up(KeyEvent e, int kind) {
        int kc = e.getKeyCode();
        switch (kind) {
            case KIND_MEDIA: sink.pcKey(mediaVk(kc), false); break;
            case KIND_ENTER: sink.pcKey(Vk.RETURN, false); break;
            case KIND_KEY: sink.pcKey(KeyInputView.keycodeToVk(kc), false); break;
            case KIND_TEXT: sink.keyboardKey(e); break;
            case KIND_ARROW: arrowUp(arrowBit(kc)); break;
            case KIND_OK: okUp(); break;
            case KIND_GAME: {
                Integer act = gameTaken.remove(kc);
                if (act != null) hold(act, false);
                break;
            }
            default: break;
        }
    }

    /**
     * A keyboard's key whose character depends on the keyboard layout: punctuation, and Shift with the number row (with
     * Ctrl, Alt or Win it's a shortcut, and KeyInputView sends the key). Typed, so what's printed on the key is what the
     * PC gets, whatever layout the PC has.
     */
    static boolean typed(KeyEvent e) {
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_GRAVE: case KeyEvent.KEYCODE_MINUS: case KeyEvent.KEYCODE_EQUALS:
            case KeyEvent.KEYCODE_LEFT_BRACKET: case KeyEvent.KEYCODE_RIGHT_BRACKET: case KeyEvent.KEYCODE_BACKSLASH:
            case KeyEvent.KEYCODE_SEMICOLON: case KeyEvent.KEYCODE_APOSTROPHE: case KeyEvent.KEYCODE_COMMA:
            case KeyEvent.KEYCODE_PERIOD: case KeyEvent.KEYCODE_SLASH:
                return true;
            default:
                return e.getKeyCode() >= KeyEvent.KEYCODE_0 && e.getKeyCode() <= KeyEvent.KEYCODE_9 && e.isShiftPressed()
                        && !e.isCtrlPressed() && !e.isAltPressed() && !e.isMetaPressed();
        }
    }

    /** Back from a mouse is its right button (on TVs set that way); the remote's Back is DeskLink's. */
    private boolean onBackKey(KeyEvent e) {
        if (!e.isFromSource(InputDevice.SOURCE_MOUSE)) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (!rightFromBack) return false;
            rightFromBack = false;
            if ((held & MotionEvent.BUTTON_SECONDARY) != 0) {
                held &= ~MotionEvent.BUTTON_SECONDARY;
                sink.button(Protocol.BTN_RIGHT, false);
            }
            return true;
        }
        if (e.getAction() != KeyEvent.ACTION_DOWN) return rightFromBack;
        if (rightFromBack) return true; // repeats while held
        if (!sink.inputEnabled() || sink.keysToBar()) return false; // then it's Back
        rightFromBack = true;
        if ((held & MotionEvent.BUTTON_SECONDARY) == 0) {
            held |= MotionEvent.BUTTON_SECONDARY;
            sink.button(Protocol.BTN_RIGHT, true);
        }
        return true;
    }

    /** Windows' media keys (the PC takes any key code from 1 to 0xFE). */
    static final int VK_MEDIA_NEXT = 0xB0, VK_MEDIA_PREV = 0xB1, VK_MEDIA_STOP = 0xB2, VK_MEDIA_PLAY_PAUSE = 0xB3;

    static int mediaVk(int kc) {
        switch (kc) {
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
            case KeyEvent.KEYCODE_MEDIA_PLAY:
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                return VK_MEDIA_PLAY_PAUSE;
            case KeyEvent.KEYCODE_MEDIA_NEXT: return VK_MEDIA_NEXT;
            case KeyEvent.KEYCODE_MEDIA_PREVIOUS: return VK_MEDIA_PREV;
            case KeyEvent.KEYCODE_MEDIA_STOP: return VK_MEDIA_STOP;
            default: return 0;
        }
    }

    private static boolean isOk(int kc) {
        return kc == KeyEvent.KEYCODE_DPAD_CENTER || kc == KeyEvent.KEYCODE_ENTER || kc == KeyEvent.KEYCODE_NUMPAD_ENTER;
    }

    private static int arrowBit(int kc) {
        switch (kc) {
            case KeyEvent.KEYCODE_DPAD_LEFT: return 1;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return 2;
            case KeyEvent.KEYCODE_DPAD_UP: return 4;
            case KeyEvent.KEYCODE_DPAD_DOWN: return 8;
            default: return 0;
        }
    }

    // ------------------------------------------------------------------ the remote: pointer and clicks

    private void arrowDown(int bit) {
        if (arrows == 0) arrowsSince = SystemClock.uptimeMillis();
        arrows |= bit;
        if (okDown && okPending) startDrag(); // OK held, then an arrow: a drag
        step(TICK_MS); // at once: a short press always moves the pointer
        startTicks();
    }

    private void arrowUp(int bit) {
        arrows &= ~bit;
        if (arrows != 0) return;
        // let go: with momentum (and not dragging) the pointer carries on, slowing down
        gliding = glideMs > 0 && !okDrag && Math.hypot(vx, vy) > GLIDE_STOP;
        if (!gliding) vx = vy = 0;
    }

    private void step(long ms) {
        int dx = ((arrows & 2) != 0 ? 1 : 0) - ((arrows & 1) != 0 ? 1 : 0);
        int dy = ((arrows & 8) != 0 ? 1 : 0) - ((arrows & 4) != 0 ? 1 : 0);
        if (dx == 0 && dy == 0) {
            vx = vy = 0;
            return;
        }
        float ramp = ARROW_RAMP_MS / (float) Math.sqrt(speed);
        float t = Math.min(1f, (SystemClock.uptimeMillis() - arrowsSince) / ramp);
        float v = vp.deskW * speed * (ARROW_START + (ARROW_TOP - ARROW_START) * t * t);
        if (dx != 0 && dy != 0) v *= 0.7071f;
        vx = dx * v;
        vy = dy * v;
        nudge(vx * ms / 1000f, vy * ms / 1000f);
    }

    /** Momentum: the pointer carries on after the arrows were let go, slowing down. */
    private void glide(long ms) {
        float k = (float) Math.exp(-ms / glideMs);
        vx *= k;
        vy *= k;
        if (Math.hypot(vx, vy) < GLIDE_STOP || !nudge(vx * ms / 1000f, vy * ms / 1000f)) {
            gliding = false;
            vx = vy = 0;
        }
    }

    /**
     * Moves the pointer by fx, fy desktop pixels: on the PC's screen, or, while a game hides the PC's pointer, as a
     * mouse moves (the camera turns). False at the edge of the screen, where nothing moved.
     */
    private boolean nudge(float fx, float fy) {
        if (sink.relativeMouse()) {
            relX += fx;
            relY += fy;
            int ix = (int) relX, iy = (int) relY;
            if (ix != 0 || iy != 0) {
                relX -= ix;
                relY -= iy;
                px = clampX(px + ix); // (where it would be: once the PC shows its pointer again, it says where)
                py = clampY(py + iy);
                sink.moveBy(ix, iy);
            }
            return true;
        }
        float x = clampX(px + fx), y = clampY(py + fy);
        if (x == px && y == py) return false;
        px = x;
        py = y;
        sink.movePointer(x, y);
        return true;
    }

    private void okDown() {
        okDown = true;
        okPending = true;
        okDrag = false;
        handler.removeCallbacks(okHold);
        if (arrows != 0) startDrag();
        else handler.postDelayed(okHold, OK_HOLD_MS);
    }

    private void startDrag() {
        okPending = false;
        okDrag = true;
        handler.removeCallbacks(okHold);
        sink.button(Protocol.BTN_LEFT, true);
    }

    private void okUp() {
        handler.removeCallbacks(okHold);
        if (okPending) {
            sink.button(Protocol.BTN_LEFT, true);
            sink.button(Protocol.BTN_LEFT, false);
        } else if (okDrag) {
            sink.button(Protocol.BTN_LEFT, false);
        }
        okDown = okPending = okDrag = false;
    }

    // ------------------------------------------------------------------ the remote: game controls

    private static int remoteButton(int kc) {
        switch (kc) {
            case KeyEvent.KEYCODE_DPAD_UP: return R_UP;
            case KeyEvent.KEYCODE_DPAD_DOWN: return R_DOWN;
            case KeyEvent.KEYCODE_DPAD_LEFT: return R_LEFT;
            case KeyEvent.KEYCODE_DPAD_RIGHT: return R_RIGHT;
            default: return isOk(kc) ? R_OK : -1;
        }
    }

    private boolean gameDown(int kc) {
        int b = remoteButton(kc);
        if (b < 0) return false;
        int act = actions[b];
        gameTaken.put(kc, act); // its up lets go of this, even if the settings change in between
        hold(act, true);
        return true;
    }

    /** Holds or lets go of an action; two buttons doing the same thing hold it until both are up. */
    private void hold(int act, boolean down) {
        Integer n0 = holds.get(act);
        int n = n0 == null ? 0 : n0;
        if (down) {
            holds.put(act, n + 1);
            if (n > 0) return;
        } else {
            if (n == 0) return;
            if (n > 1) {
                holds.put(act, n - 1);
                return;
            }
            holds.remove(act);
        }
        send(act, down);
    }

    private void send(int act, boolean down) {
        if (act >= 1 && act <= 0xFE) {
            sink.pcKey(act, down);
        } else if (act == ACT_LEFT_CLICK) {
            sink.button(Protocol.BTN_LEFT, down);
        } else if (act == ACT_RIGHT_CLICK) {
            sink.button(Protocol.BTN_RIGHT, down);
        } else {
            int bit = cameraBit(act);
            if (bit == 0) return;
            if (down) cameraDown(bit);
            else camera &= ~bit;
        }
    }

    private static int cameraBit(int act) {
        switch (act) {
            case ACT_TURN_LEFT: return CAM_LEFT;
            case ACT_TURN_RIGHT: return CAM_RIGHT;
            case ACT_LOOK_UP: return CAM_UP;
            case ACT_LOOK_DOWN: return CAM_DOWN;
            default: return 0;
        }
    }

    private void cameraDown(int bit) {
        if (camera == 0) {
            cameraSince = SystemClock.uptimeMillis();
            camX = camY = 0;
        }
        camera |= bit;
        stepCamera(TICK_MS); // at once: a short press always turns it a little
        startTicks();
    }

    private void stepCamera(long ms) {
        int dx = ((camera & CAM_RIGHT) != 0 ? 1 : 0) - ((camera & CAM_LEFT) != 0 ? 1 : 0);
        int dy = ((camera & CAM_DOWN) != 0 ? 1 : 0) - ((camera & CAM_UP) != 0 ? 1 : 0);
        if (dx == 0 && dy == 0) return;
        float t = Math.min(1f, (SystemClock.uptimeMillis() - cameraSince) / (float) CAMERA_RAMP_MS);
        float d = cameraCounts * (CAMERA_START + (1 - CAMERA_START) * t * t) * ms / 1000f;
        camX += dx * d;
        camY += dy * d;
        int ix = (int) camX, iy = (int) camY;
        if (ix == 0 && iy == 0) return;
        camX -= ix;
        camY -= iy;
        sink.moveBy(ix, iy);
    }
}
