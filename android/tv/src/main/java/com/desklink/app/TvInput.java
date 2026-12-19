package com.desklink.app;

import android.os.Handler;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.desklink.core.Protocol;
import com.desklink.core.Vk;

import java.util.HashMap;
import java.util.Map;

/**
 * DeskLink TV's input, for the PC.
 * <ul>
 * <li>A mouse or touchpad (such as a keyboard with a touchpad): where the TV's pointer is over the picture is where the
 * PC's pointer goes. Its buttons are the PC's buttons, its wheel (two fingers on a touchpad) scrolls. A right button
 * that the TV turns into Back (a setting on some TVs) is still a right click.</li>
 * <li>A keyboard with letters: its keys go to the PC, as a keyboard on the phone does ({@link KeyInputView}).</li>
 * <li>The TV's remote: the arrows move the PC's pointer (slowly at first, faster the longer they're held), OK clicks,
 * OK held right-clicks, OK held while an arrow moves the pointer drags.</li>
 * <li>Play/pause, next and previous (a keyboard's or the remote's) play and pause on the PC.</li>
 * </ul>
 * Main thread.
 */
final class TvInput {
    interface Sink {
        /** The picture is live: input goes to the PC. */
        boolean inputEnabled();
        /** DeskLink's bar is open: keys are for its buttons. */
        boolean keysToBar();
        /** The PC's pointer to x, y (desktop pixels). */
        void movePointer(float x, float y);
        /** A PC mouse button ({@link Protocol#BTN_LEFT}...). */
        void button(int button, boolean down);
        /** 120 = one notch; dy > 0 = up, dx > 0 = right. */
        void wheel(int dy, int dx);
        /** A keyboard's key, for the PC; false if it isn't one the PC takes. */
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
     * The remote's arrows, in widths of the PC's screen per second: a short press moves the pointer a little (small
     * targets), and held, it speeds up over ARROW_RAMP_MS to cross the screen in about two seconds.
     */
    static final float ARROW_START = 0.08f, ARROW_TOP = 0.7f;
    static final long ARROW_RAMP_MS = 1200;

    private static final int BUTTONS = MotionEvent.BUTTON_PRIMARY | MotionEvent.BUTTON_SECONDARY
            | MotionEvent.BUTTON_TERTIARY;
    private static final int[] BUTTON_ORDER = {MotionEvent.BUTTON_PRIMARY, MotionEvent.BUTTON_SECONDARY,
            MotionEvent.BUTTON_TERTIARY};

    // what a key that went down was taken as: its key-up goes the same way
    private static final int KIND_KEYBOARD = 1, KIND_ENTER = 2, KIND_ARROW = 3, KIND_OK = 4, KIND_MEDIA = 5;

    private final Sink sink;
    private final Viewport vp;
    private final Handler handler;
    Keyboards keyboards = DEVICES;

    /** The PC's pointer, desktop pixels. */
    float px = 960, py = 540;
    private int held;               // MotionEvent.BUTTON_* bits down on the PC
    private boolean rightFromBack;  // the right button is down because of a mouse's Back key
    private float wheelY, wheelX;   // parts of a notch not sent yet
    private final Map<Integer, Integer> taken = new HashMap<>(); // keys down, and what they were taken as

    // the remote
    private int arrows;             // held: 1 left, 2 right, 4 up, 8 down
    private long arrowsSince, lastStep;
    private boolean okDown, okPending, okDrag;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (arrows == 0) return;
            long now = SystemClock.uptimeMillis();
            step(now - lastStep);
            lastStep = now;
            handler.postDelayed(this, TICK_MS);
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

    /** Something moves the pointer or holds a button right now (the PC's own pointer reports wait). */
    boolean busy() { return held != 0 || arrows != 0 || okDown; }

    /** Where the PC says its pointer is. */
    void setPointer(float x, float y) {
        px = clampX(x);
        py = clampY(y);
    }

    /** Lets go of everything held on the PC (a drag, buttons) and stops the pointer. */
    void reset() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(okHold);
        arrows = 0;
        if (okDrag) sink.button(Protocol.BTN_LEFT, false);
        okDown = okPending = okDrag = false;
        rightFromBack = false;
        release(0);
        wheelY = wheelX = 0;
    }

    // ------------------------------------------------------------------ mouse, touchpad

    static boolean isPointer(MotionEvent e) {
        return e.isFromSource(InputDevice.SOURCE_MOUSE) || e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                || e.isFromSource(InputDevice.SOURCE_STYLUS);
    }

    /** An event from a mouse or touchpad over the picture (or a touch); true if it was one. */
    boolean onMouse(MotionEvent e) {
        if (!isPointer(e)) return false;
        int action = e.getActionMasked();
        if (!sink.inputEnabled()) {
            release(0);
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_SCROLL: {
                moveTo(e);
                wheelY += e.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120f;
                wheelX += e.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120f;
                int wy = (int) wheelY, wx = (int) wheelX;
                if (wy != 0 || wx != 0) {
                    wheelY -= wy;
                    wheelX -= wx;
                    sink.wheel(wy, wx);
                }
                return true;
            }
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
                if (kind != null) { // held: a keyboard's key repeats on the PC; the remote's keep doing what they do
                    if (kind == KIND_KEYBOARD) sink.keyboardKey(e);
                    return true;
                }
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
            return sink.keyboardKey(e) ? KIND_KEYBOARD : 0;
        }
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
            case KIND_KEYBOARD: sink.keyboardKey(e); break;
            case KIND_ARROW: arrowUp(arrowBit(kc)); break;
            case KIND_OK: okUp(); break;
            default: break;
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
        if (arrows == 0) {
            arrowsSince = lastStep = SystemClock.uptimeMillis();
            handler.removeCallbacks(tick);
            handler.postDelayed(tick, TICK_MS);
        }
        arrows |= bit;
        if (okDown && okPending) startDrag(); // OK held, then an arrow: a drag
        step(TICK_MS); // at once: a short press always moves the pointer
    }

    private void arrowUp(int bit) {
        arrows &= ~bit;
        if (arrows == 0) handler.removeCallbacks(tick);
    }

    private void step(long ms) {
        int dx = ((arrows & 2) != 0 ? 1 : 0) - ((arrows & 1) != 0 ? 1 : 0);
        int dy = ((arrows & 8) != 0 ? 1 : 0) - ((arrows & 4) != 0 ? 1 : 0);
        if (dx == 0 && dy == 0) return;
        float t = Math.min(1f, (SystemClock.uptimeMillis() - arrowsSince) / (float) ARROW_RAMP_MS);
        float speed = vp.deskW * (ARROW_START + (ARROW_TOP - ARROW_START) * t * t);
        float d = speed * Math.max(0, ms) / 1000f;
        if (dx != 0 && dy != 0) d *= 0.7071f;
        float x = clampX(px + dx * d), y = clampY(py + dy * d);
        if (x == px && y == py) return;
        px = x;
        py = y;
        sink.movePointer(x, y);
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
}
