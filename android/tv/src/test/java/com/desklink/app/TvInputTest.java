package com.desklink.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.desklink.core.Protocol;
import com.desklink.core.Vk;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** DeskLink TV's input: a mouse or touchpad, a keyboard and the remote, as the PC gets them. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class TvInputTest {
    /** What the PC got, one line each. */
    private final List<String> got = new ArrayList<>();
    private boolean live = true, barOpen, rel;
    private boolean keyboard; // the next keys come from a keyboard with letters
    private TvInput in;

    @Before
    public void setUp() {
        Viewport vp = new Viewport();
        vp.setView(960, 540);       // the TV's picture area
        vp.setDesktop(1920, 1080);  // the PC's screen: half size on the TV
        in = new TvInput(new TvInput.Sink() {
            @Override public boolean inputEnabled() { return live; }
            @Override public boolean keysToBar() { return barOpen; }
            @Override public void movePointer(float x, float y) { got.add("move " + Math.round(x) + "," + Math.round(y)); }
            @Override public boolean relativeMouse() { return rel; }
            @Override public void moveBy(int dx, int dy) { got.add("rel " + dx + "," + dy); }
            @Override public void button(int b, boolean down) { got.add((down ? "down " : "up ") + name(b)); }
            @Override public void wheel(int dy, int dx) { got.add("wheel " + dy + "," + dx); }
            @Override public boolean keyboardKey(KeyEvent e) {
                got.add("key " + e.getKeyCode() + (e.getAction() == KeyEvent.ACTION_UP ? " up" : " down"));
                return true;
            }
            @Override public void pcKey(int vk, boolean down) { got.add("vk 0x" + Integer.toHexString(vk) + (down ? " down" : " up")); }
            @Override public void held() { got.add("held"); }
        }, vp, new Handler(Looper.getMainLooper()));
        in.keyboards = e -> keyboard;
    }

    private static String name(int b) {
        return b == Protocol.BTN_LEFT ? "left" : b == Protocol.BTN_RIGHT ? "right" : b == Protocol.BTN_MIDDLE ? "middle" : "" + b;
    }

    // ------------------------------------------------------------------ events as a mouse sends them

    private static MotionEvent mouse(int action, float x, float y, int buttons) {
        return mouse(action, x, y, buttons, 0, 0);
    }

    private static MotionEvent mouse(int action, float x, float y, int buttons, float vscroll, float hscroll) {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.id = 0;
        p.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = x;
        c.y = y;
        c.setAxisValue(MotionEvent.AXIS_VSCROLL, vscroll);
        c.setAxisValue(MotionEvent.AXIS_HSCROLL, hscroll);
        long t = SystemClock.uptimeMillis();
        return MotionEvent.obtain(t, t, action, 1, new MotionEvent.PointerProperties[] {p}, new MotionEvent.PointerCoords[] {c},
                0, buttons, 1f, 1f, 3, 0, InputDevice.SOURCE_MOUSE, 0);
    }

    private static KeyEvent key(int action, int code, int source) {
        return key(action, code, source, 0, 0);
    }

    private static KeyEvent key(int action, int code, int source, int meta, int repeat) {
        long t = SystemClock.uptimeMillis();
        return new KeyEvent(t, t, action, code, repeat, meta, 5, 0, 0, source);
    }

    private static KeyEvent board(int action, int code) {
        return key(action, code, InputDevice.SOURCE_KEYBOARD);
    }

    private static KeyEvent remote(int action, int code) {
        return key(action, code, InputDevice.SOURCE_KEYBOARD | InputDevice.SOURCE_DPAD);
    }

    private static void wait(int ms) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));
    }

    // ------------------------------------------------------------------ mouse, touchpad

    @Test
    public void thePointerGoesWhereTheMouseIsOverThePicture() {
        assertTrue(in.onMouse(mouse(MotionEvent.ACTION_HOVER_MOVE, 400, 300, 0)));
        assertEquals("[move 800,600]", got.toString());
    }

    @Test
    public void aClickGoesWhereThePointerIs() {
        in.onMouse(mouse(MotionEvent.ACTION_HOVER_MOVE, 100, 100, 0));
        got.clear();
        in.onMouse(mouse(MotionEvent.ACTION_DOWN, 101, 100, MotionEvent.BUTTON_PRIMARY));
        in.onMouse(mouse(MotionEvent.ACTION_BUTTON_PRESS, 101, 100, MotionEvent.BUTTON_PRIMARY));
        in.onMouse(mouse(MotionEvent.ACTION_BUTTON_RELEASE, 101, 100, 0));
        in.onMouse(mouse(MotionEvent.ACTION_UP, 101, 100, 0));
        assertEquals("[move 202,200, down left, up left]", got.toString());
    }

    @Test
    public void theRightButtonIsARightClick() {
        in.onMouse(mouse(MotionEvent.ACTION_DOWN, 10, 10, MotionEvent.BUTTON_SECONDARY));
        in.onMouse(mouse(MotionEvent.ACTION_BUTTON_PRESS, 10, 10, MotionEvent.BUTTON_SECONDARY));
        in.onMouse(mouse(MotionEvent.ACTION_BUTTON_RELEASE, 10, 10, 0));
        in.onMouse(mouse(MotionEvent.ACTION_UP, 10, 10, 0));
        assertEquals("[move 20,20, down right, up right]", got.toString());
    }

    @Test
    public void aRightButtonTheTvTurnsIntoBackIsStillARightClick() {
        assertTrue(in.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, InputDevice.SOURCE_MOUSE)));
        assertTrue(in.onKey(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, InputDevice.SOURCE_MOUSE)));
        assertEquals("[down right, up right]", got.toString());
    }

    @Test
    public void theRemotesBackIsDeskLinks() {
        assertFalse(in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)));
        assertFalse(in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)));
        assertEquals("[]", got.toString());
    }

    @Test
    public void withTheBarOpenTheMousesBackClosesIt() {
        barOpen = true;
        assertFalse(in.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, InputDevice.SOURCE_MOUSE)));
        assertEquals("[]", got.toString());
    }

    @Test
    public void theWheelAndTwoFingersScroll() {
        in.setPointer(0, 0); // where the events are
        in.onMouse(mouse(MotionEvent.ACTION_SCROLL, 0, 0, 0, 1f, 0f));
        in.onMouse(mouse(MotionEvent.ACTION_SCROLL, 0, 0, 0, -0.25f, 0f)); // a touchpad's smaller steps add up
        in.onMouse(mouse(MotionEvent.ACTION_SCROLL, 0, 0, 0, 0f, 0.5f));
        assertEquals("[wheel 120,0, wheel -30,0, wheel 0,60]", got.toString());
    }

    @Test
    public void nothingGoesToThePcWhileThePictureIsntLive() {
        live = false;
        in.onMouse(mouse(MotionEvent.ACTION_HOVER_MOVE, 300, 300, 0));
        in.onMouse(mouse(MotionEvent.ACTION_DOWN, 300, 300, MotionEvent.BUTTON_PRIMARY));
        assertFalse(in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)));
        assertEquals("[]", got.toString());
    }

    @Test
    public void aButtonHeldWhenThePictureGoesIsLetGo() {
        in.onMouse(mouse(MotionEvent.ACTION_DOWN, 10, 10, MotionEvent.BUTTON_PRIMARY));
        in.reset();
        assertEquals("[move 20,20, down left, up left]", got.toString());
    }

    // ------------------------------------------------------------------ keyboard

    @Test
    public void aKeyboardsKeysGoToThePc() {
        keyboard = true;
        assertTrue(in.onKey(board(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)));
        assertTrue(in.onKey(board(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_A)));
        // its arrows are the PC's arrow keys, not the pointer
        assertTrue(in.onKey(board(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)));
        assertTrue(in.onKey(board(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT)));
        assertEquals("[vk 0x41 down, vk 0x41 up, vk 0x25 down, vk 0x25 up]", got.toString());
    }

    @Test
    public void aKeyHeldOnTheKeyboardIsHeldOnThePc() {
        keyboard = true; // a game's W: down while it's held, as a PC's own keyboard repeats it
        in.onKey(board(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_W));
        in.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_W, InputDevice.SOURCE_KEYBOARD, 0, 1));
        in.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_W, InputDevice.SOURCE_KEYBOARD, 0, 2));
        assertEquals("[vk 0x57 down, vk 0x57 down, vk 0x57 down]", got.toString());
        in.onKey(board(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_W));
        assertEquals("vk 0x57 up", got.get(got.size() - 1));
        // Shift and Ctrl too: held with the next key
        got.clear();
        in.onKey(board(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT));
        in.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_D, InputDevice.SOURCE_KEYBOARD, KeyEvent.META_SHIFT_ON, 0));
        in.onKey(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_D, InputDevice.SOURCE_KEYBOARD, KeyEvent.META_SHIFT_ON, 0));
        in.onKey(board(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT));
        assertEquals("[vk 0xa0 down, vk 0x44 down, vk 0x44 up, vk 0xa0 up]", got.toString());
    }

    @Test
    public void punctuationIsTypedAsPrintedOnTheKey() {
        keyboard = true; // keyboard layouts differ there: the character goes, not the key
        int semi = KeyEvent.KEYCODE_SEMICOLON, two = KeyEvent.KEYCODE_2;
        in.onKey(board(KeyEvent.ACTION_DOWN, semi));
        in.onKey(board(KeyEvent.ACTION_UP, semi));
        in.onKey(key(KeyEvent.ACTION_DOWN, two, InputDevice.SOURCE_KEYBOARD, KeyEvent.META_SHIFT_ON, 0)); // @ or "
        in.onKey(key(KeyEvent.ACTION_UP, two, InputDevice.SOURCE_KEYBOARD, KeyEvent.META_SHIFT_ON, 0));
        in.onKey(board(KeyEvent.ACTION_DOWN, two)); // a number on its own is the PC's key
        in.onKey(board(KeyEvent.ACTION_UP, two));
        assertEquals("[key " + semi + " down, key " + semi + " up, key " + two + " down, key " + two + " up, "
                + "vk 0x32 down, vk 0x32 up]", got.toString());
    }

    @Test
    public void aKeyboardsKeysAreTakenBeforeTheOnScreenKeyboardSeesThem() {
        keyboard = true;
        assertTrue(in.onKeyPreIme(board(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_A)));
        assertTrue(in.onKeyPreIme(board(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_A)));
        // with the bar open they're for it: they go on
        barOpen = true;
        assertFalse(in.onKeyPreIme(board(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        // the remote's go on to the on-screen keyboard (while it's up, they move on it), then to onKey
        barOpen = false;
        keyboard = false;
        assertFalse(in.onKeyPreIme(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        assertEquals("[vk 0x41 down, vk 0x41 up]", got.toString());
    }

    @Test
    public void aKeyboardsOkIsEnter() {
        keyboard = true;
        in.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, InputDevice.SOURCE_KEYBOARD));
        in.onKey(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, InputDevice.SOURCE_KEYBOARD));
        assertEquals("[vk 0xd down, vk 0xd up]", got.toString());
    }

    @Test
    public void playPauseNextAndPreviousPlayOnThePc() {
        keyboard = true;
        in.onKey(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, InputDevice.SOURCE_KEYBOARD));
        in.onKey(key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, InputDevice.SOURCE_KEYBOARD));
        keyboard = false; // the remote's
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_NEXT));
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_NEXT));
        assertEquals("[vk 0xb3 down, vk 0xb3 up, vk 0xb0 down, vk 0xb0 up]", got.toString());
    }

    @Test
    public void theVolumeStaysTheTvs() {
        assertFalse(in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_VOLUME_UP)));
        assertEquals("[]", got.toString());
    }

    // ------------------------------------------------------------------ the remote

    @Test
    public void theRemotesArrowsMoveThePointerFasterTheLongerTheyreHeld() {
        in.setPointer(0, 540);
        assertTrue(in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        float first = in.px;
        assertTrue("a short press moves it a little: " + first, first > 0 && first < 10);
        wait(200);
        float early = in.px;
        wait(200);
        float step1 = in.px - early; // 200 ms, early on
        wait(1200);
        float before = in.px;
        wait(200);
        float step2 = in.px - before; // 200 ms, at full speed
        assertTrue("faster: " + step1 + " then " + step2, step2 > step1 * 3);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
        float stopped = in.px;
        wait(300);
        assertEquals(stopped, in.px, 0.01f);
        // held on, it stops at the edge of the PC's screen
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        wait(3000);
        assertEquals(1919f, in.px, 0.01f);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
    }

    @Test
    public void okClicks() {
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        wait(150);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals("[down left, up left]", got.toString());
    }

    @Test
    public void okHeldRightClicks() {
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        wait((int) TvInput.OK_HOLD_MS + 50);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals("[down right, up right, held]", got.toString());
    }

    @Test
    public void okHeldWithAnArrowDrags() {
        in.setPointer(500, 500);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN));
        wait(300);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN));
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals("down left", got.get(0));
        assertTrue(got.get(1), got.get(1).startsWith("move 500,"));
        assertEquals("up left", got.get(got.size() - 1));
        assertTrue("moved down: " + in.py, in.py > 500);
        assertFalse(got.contains("down right"));
    }

    @Test
    public void withTheBarOpenTheRemotesKeysAreForIt() {
        barOpen = true;
        assertFalse(in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)));
        assertFalse(in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)));
        assertEquals("[]", got.toString());
    }

    @Test
    public void aPressWhoseUpWentMissingIsANewPress() {
        in.setPointer(100, 100);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        in.reset(); // DeskLink went away: its up never came
        float x = in.px;
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        wait(200);
        assertTrue("moves again: " + x + " -> " + in.px, in.px > x + 5);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
    }

    // ------------------------------------------------------------------ pointer speed, momentum

    /** How far the remote's right arrow moves the pointer in ms. */
    private float pushRight(int ms) {
        in.setPointer(0, 540);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        wait(ms);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
        return in.px;
    }

    @Test
    public void aFasterPointerSpeedGoesFurther() {
        in.setSpeed(1);
        float slow = pushRight(500);
        in.setSpeed(5);
        float normal = pushRight(500);
        in.setSpeed(9);
        float fast = pushRight(500);
        assertTrue(slow + " < " + normal + " < " + fast, slow * 1.5f < normal && normal * 2f < fast);
    }

    @Test
    public void withMomentumThePointerCarriesOnAndStops() {
        in.setMomentum(0);
        float none = pushRight(400);
        wait(400);
        assertEquals("off: it stops at once", none, in.px, 0.01f);
        in.setMomentum(6);
        float let = pushRight(400);
        wait(100);
        float soon = in.px;
        wait(1500);
        float later = in.px;
        wait(500);
        assertTrue("carries on: " + let + " -> " + soon + " -> " + later, soon > let + 3 && later > soon);
        assertEquals("then stops", later, in.px, 0.01f);
        // a press of any of the remote's keys stops it at once
        pushRight(400);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        float stopped = in.px;
        wait(300);
        assertEquals(stopped, in.px, 0.01f);
    }

    // ------------------------------------------------------------------ games

    @Test
    public void whileAGameHidesThePointerTheArrowsTurnItsCamera() {
        rel = true;
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT));
        wait(300);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT));
        assertFalse(got.isEmpty());
        for (String g : got) assertTrue(g, g.startsWith("rel -") && g.endsWith(",0"));
    }

    @Test
    public void aMouseHandedOverMovesByCounts() {
        MotionEvent.PointerProperties p = new MotionEvent.PointerProperties();
        p.toolType = MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords c = new MotionEvent.PointerCoords();
        c.x = 7;
        c.y = -3;
        long t = SystemClock.uptimeMillis();
        MotionEvent move = MotionEvent.obtain(t, t, MotionEvent.ACTION_MOVE, 1, new MotionEvent.PointerProperties[] {p},
                new MotionEvent.PointerCoords[] {c}, 0, 0, 1f, 1f, 3, 0, InputDevice.SOURCE_MOUSE_RELATIVE, 0);
        assertTrue(in.onCaptured(move));
        c.x = 0;
        c.y = 0;
        MotionEvent press = MotionEvent.obtain(t, t, MotionEvent.ACTION_BUTTON_PRESS, 1, new MotionEvent.PointerProperties[] {p},
                new MotionEvent.PointerCoords[] {c}, 0, MotionEvent.BUTTON_PRIMARY, 1f, 1f, 3, 0, InputDevice.SOURCE_MOUSE_RELATIVE, 0);
        in.onCaptured(press);
        MotionEvent up = MotionEvent.obtain(t, t, MotionEvent.ACTION_UP, 1, new MotionEvent.PointerProperties[] {p},
                new MotionEvent.PointerCoords[] {c}, 0, 0, 1f, 1f, 3, 0, InputDevice.SOURCE_MOUSE_RELATIVE, 0);
        in.onCaptured(up);
        assertEquals("[rel 7,-3, down left, up left]", got.toString());
        assertFalse("a touchpad's fingers aren't moves", in.onCaptured(mouse(MotionEvent.ACTION_MOVE, 1, 1, 0)));
    }

    @Test
    public void withTheGameControlsTheRemotesButtonsAreAGamesKeys() {
        in.setGame(true);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP));     // W: walks while held
        wait(500);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP));
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)); // the left button, held as long
        wait(800);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals("[vk 0x57 down, vk 0x57 up, down left, up left]", got.toString());
        // left and right turn the camera, a little at once and faster the longer they're held
        got.clear();
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertFalse("at once", got.isEmpty());
        wait(1000);
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
        int sum = 0;
        for (String g : got) {
            assertTrue(g, g.startsWith("rel ") && g.endsWith(",0"));
            sum += Integer.parseInt(g.substring(4, g.indexOf(',')));
        }
        // camera speed 5: 1000 counts a second at full speed, from 35% of it over half a second
        assertTrue("turned right: " + sum, sum > 600 && sum < 1000);
        int n = got.size();
        wait(300);
        assertEquals("stopped", n, got.size());
        // Back stays DeskLink's
        assertFalse(in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)));
    }

    @Test
    public void twoButtonsOnOneKeyHoldItUntilBothAreUp() {
        in.setActions(new int[] {0x57, 0x57, TvInput.ACT_TURN_LEFT, TvInput.ACT_TURN_RIGHT, Vk.SPACE});
        in.setGame(true);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP));
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN));
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP));
        assertEquals("[vk 0x57 down]", got.toString());
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN));
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER));
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER));
        assertEquals("[vk 0x57 down, vk 0x57 up, vk 0x20 down, vk 0x20 up]", got.toString());
    }

    @Test
    public void switchingTheGameControlsOffLetsGoOfWhatTheyHold() {
        in.setGame(true);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP));
        in.setGame(false);
        assertEquals("[vk 0x57 down, vk 0x57 up]", got.toString());
        assertTrue("its up is still taken", in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP)));
        assertEquals(2, got.size());
        // and the arrows move the pointer again
        in.setPointer(500, 500);
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT));
        assertTrue(got.get(2), got.get(2).startsWith("move "));
        in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_RIGHT));
    }

    @Test
    public void aKeyHeldWhenTheBarOpensLetsGoOnThePc() {
        in.onKey(remote(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT));
        barOpen = true;
        assertTrue(in.onKey(remote(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_LEFT))); // its up stays with the PC
        got.clear();
        wait(200);
        assertEquals("stopped", "[]", got.toString());
    }
}
