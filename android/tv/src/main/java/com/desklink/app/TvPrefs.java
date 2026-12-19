package com.desklink.app;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * DeskLink TV's own settings: the remote's pointer and its game controls. They're kept on this TV only, in the same
 * file as the settings the TV shares with the phone app's code (Prefs: the PC's sound).
 */
final class TvPrefs {
    static final int LEVELS = 9, SPEED_DEFAULT = 5, MOMENTUM_DEFAULT = 0, CAMERA_DEFAULT = 5;

    /** What a remote button can do with the game controls on, in the order the setting goes through them. */
    static final int[] ACTIONS = {
            0x57 /* W */, 0x41 /* A */, 0x53 /* S */, 0x44 /* D */,
            com.desklink.core.Vk.UP, com.desklink.core.Vk.DOWN, com.desklink.core.Vk.LEFT, com.desklink.core.Vk.RIGHT,
            com.desklink.core.Vk.SPACE, com.desklink.core.Vk.RETURN,
            0x45 /* E */, 0x46 /* F */, 0x51 /* Q */, 0x52 /* R */,
            com.desklink.core.Vk.LSHIFT, com.desklink.core.Vk.LCONTROL, com.desklink.core.Vk.TAB, com.desklink.core.Vk.ESCAPE,
            TvInput.ACT_LEFT_CLICK, TvInput.ACT_RIGHT_CLICK,
            TvInput.ACT_TURN_LEFT, TvInput.ACT_TURN_RIGHT, TvInput.ACT_LOOK_UP, TvInput.ACT_LOOK_DOWN,
    };

    private final SharedPreferences sp;

    TvPrefs(Context c) {
        sp = c.getApplicationContext().getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    private static int clamp(int v, int lo, int hi) { return Math.max(lo, Math.min(hi, v)); }

    /** How fast the remote's arrows move the pointer, 1 … 9. */
    int pointerSpeed() { return clamp(sp.getInt("tvSpeed", SPEED_DEFAULT), 1, LEVELS); }

    void setPointerSpeed(int v) { sp.edit().putInt("tvSpeed", clamp(v, 1, LEVELS)).apply(); }

    /** How far the pointer carries on after the arrows are let go, 0 (not at all) … 9. */
    int momentum() { return clamp(sp.getInt("tvMomentum", MOMENTUM_DEFAULT), 0, LEVELS); }

    void setMomentum(int v) { sp.edit().putInt("tvMomentum", clamp(v, 0, LEVELS)).apply(); }

    /** How fast the game controls turn a game's camera, 1 … 9. */
    int cameraSpeed() { return clamp(sp.getInt("tvCamera", CAMERA_DEFAULT), 1, LEVELS); }

    void setCameraSpeed(int v) { sp.edit().putInt("tvCamera", clamp(v, 1, LEVELS)).apply(); }

    /** What a remote button (TvInput.R_UP … R_OK) does with the game controls on: one of {@link #ACTIONS}. */
    int action(int button) {
        int a = sp.getInt("tvGame" + button, TvInput.DEFAULT_ACTIONS[button]);
        for (int x : ACTIONS) if (x == a) return a;
        return TvInput.DEFAULT_ACTIONS[button];
    }

    void setAction(int button, int a) { sp.edit().putInt("tvGame" + button, a).apply(); }

    int[] actions() {
        int[] a = new int[TvInput.REMOTE_BUTTONS];
        for (int i = 0; i < a.length; i++) a[i] = action(i);
        return a;
    }

    /** Puts these settings into the input. */
    void applyTo(TvInput in) {
        in.setSpeed(pointerSpeed());
        in.setMomentum(momentum());
        in.setCameraSpeed(cameraSpeed());
        in.setActions(actions());
    }
}
