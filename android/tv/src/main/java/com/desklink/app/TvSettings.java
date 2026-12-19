package com.desklink.app;

import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.desklink.core.Vk;

/**
 * DeskLink TV's settings page, for the remote: each row takes the focus, ← and → change its value and OK goes on to
 * the next one (or switches it). A change is saved and applied at once ({@link Listener}). Shown full screen from the
 * list of PCs (TvSettingsActivity) and beside the picture during a session.
 */
final class TvSettings {
    interface Listener {
        /** A setting changed and is saved. */
        void settingsChanged();
    }

    private interface Get {
        int get();
    }

    private interface Set {
        void set(int v);
    }

    private interface Name {
        String name(int v);
    }

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private final Activity a;
    private final TvPrefs tv;
    private final Prefs prefs;
    private final Listener listener;
    final ScrollView view;
    private final LinearLayout list;
    private View first;

    TvSettings(Activity a, Listener listener) {
        this.a = a;
        this.listener = listener;
        tv = new TvPrefs(a);
        prefs = new Prefs(a);
        view = new ScrollView(a);
        view.setFillViewport(true);
        view.setFocusable(false);
        view.setVerticalScrollBarEnabled(false); // (it would sit on the focus ring; the list follows the focus)
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, dp(8), 0, dp(24));
        view.addView(list, new ScrollView.LayoutParams(MATCH, WRAP));

        TextView title = Ui.text(a, a.getString(R.string.settings), 28, Ui.color(a, R.color.text), true);
        list.addView(title, new LinearLayout.LayoutParams(WRAP, WRAP));

        header(R.string.tv_settings_remote);
        level(R.string.tv_pointer_speed, 1, tv::pointerSpeed, tv::setPointerSpeed);
        level(R.string.tv_momentum, 0, tv::momentum, tv::setMomentum);

        header(R.string.tv_game_controls);
        int[] buttons = {R.string.tv_btn_up, R.string.tv_btn_down, R.string.tv_btn_left, R.string.tv_btn_right,
                R.string.tv_btn_ok};
        for (int i = 0; i < buttons.length; i++) {
            final int b = i;
            choice(buttons[i], TvPrefs.ACTIONS, v -> actionName(a, v), () -> tv.action(b), v -> tv.setAction(b, v));
        }
        level(R.string.set_camera_speed, 1, tv::cameraSpeed, tv::setCameraSpeed);

        header(R.string.set_sound);
        onOff(R.string.tv_pc_sound, prefs::sound, prefs::setSound);

        TextView version = Ui.text(a, a.getString(R.string.tv_version, versionName(a)), 14, Ui.color(a, R.color.text_dim), false);
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(WRAP, WRAP);
        vl.topMargin = dp(28);
        list.addView(version, vl);
    }

    /** The first row, for the focus. */
    View firstRow() { return first; }

    private int dp(float v) { return Ui.dp(a, v); }

    private void changed() {
        if (listener != null) listener.settingsChanged();
    }

    // ------------------------------------------------------------------ rows

    private void header(int text) {
        TextView h = Ui.text(a, a.getString(text), 15, Ui.color(a, R.color.text_dim), true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.topMargin = dp(26);
        lp.bottomMargin = dp(8);
        lp.setMarginStart(dp(4));
        list.addView(h, lp);
    }

    /** A row: its name on the left, its value on the right; ← → and OK are given to {@code step}. */
    private LinearLayout row(int label, View value, final java.util.function.IntConsumer step) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(60));
        r.setPadding(dp(22), dp(10), dp(22), dp(10));
        r.setBackground(Ui.ripple(Ui.rounded(Ui.color(a, R.color.surface), dp(14)), dp(14)));
        r.setClickable(true);
        TvUi.focusRing(r, dp(14));
        TextView name = Ui.text(a, a.getString(label), 18, Ui.color(a, R.color.text), false);
        r.addView(name, new LinearLayout.LayoutParams(0, WRAP, 1f));
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(WRAP, WRAP);
        vl.setMarginStart(dp(16));
        r.addView(value, vl);
        r.setOnClickListener(v -> step.accept(0));
        r.setOnKeyListener((v, code, e) -> {
            if (code != KeyEvent.KEYCODE_DPAD_LEFT && code != KeyEvent.KEYCODE_DPAD_RIGHT) return false;
            if (e.getAction() == KeyEvent.ACTION_DOWN) step.accept(code == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 1);
            return true;
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.bottomMargin = dp(8);
        list.addView(r, lp);
        if (first == null) first = r;
        return r;
    }

    /** A level from {@code min} to TvPrefs.LEVELS: ← → one step (no further than the ends), OK one up (round). */
    private void level(int label, final int min, final Get get, final Set set) {
        LinearLayout value = new LinearLayout(a);
        value.setGravity(Gravity.CENTER_VERTICAL);
        final Segments seg = new Segments(a, TvPrefs.LEVELS);
        final TextView off = Ui.text(a, a.getString(R.string.tv_off), 17, Ui.color(a, R.color.text_dim), true);
        value.addView(off, new LinearLayout.LayoutParams(WRAP, WRAP));
        value.addView(seg, new LinearLayout.LayoutParams(seg.widthPx(), dp(12)));
        final Runnable show = () -> {
            int v = get.get();
            seg.level = v;
            seg.invalidate();
            seg.setVisibility(v == 0 ? View.GONE : View.VISIBLE);
            off.setVisibility(v == 0 ? View.VISIBLE : View.GONE);
        };
        show.run();
        row(label, value, d -> {
            int v = get.get();
            int n = d == 0 ? (v >= TvPrefs.LEVELS ? min : v + 1) : Math.max(min, Math.min(TvPrefs.LEVELS, v + d));
            if (n == v) return;
            set.set(n);
            show.run();
            changed();
        });
    }

    /** One of {@code values}: ← → and OK go through them, round. */
    private void choice(int label, final int[] values, final Name name, final Get get, final Set set) {
        final TextView value = Ui.text(a, "", 17, Ui.color(a, R.color.accent), true);
        final Runnable show = () -> value.setText("‹  " + name.name(get.get()) + "  ›");
        show.run();
        row(label, value, d -> {
            int v = get.get(), at = 0;
            for (int i = 0; i < values.length; i++) if (values[i] == v) at = i;
            int n = values[((at + (d < 0 ? -1 : 1)) % values.length + values.length) % values.length];
            set.set(n);
            show.run();
            changed();
        });
    }

    private void onOff(int label, final java.util.function.BooleanSupplier get, final java.util.function.Consumer<Boolean> set) {
        final TextView value = Ui.text(a, "", 17, Ui.color(a, R.color.accent), true);
        final Runnable show = () -> {
            boolean on = get.getAsBoolean();
            value.setText(a.getString(on ? R.string.tv_on : R.string.tv_off));
            value.setTextColor(Ui.color(a, on ? R.color.accent : R.color.text_dim));
        };
        show.run();
        row(label, value, d -> {
            set.accept(!get.getAsBoolean());
            show.run();
            changed();
        });
    }

    // ------------------------------------------------------------------ names

    /** What a game-controls action is called: "W key", "Space", "Turn left"... */
    static String actionName(Context c, int act) {
        switch (act) {
            case TvInput.ACT_LEFT_CLICK: return c.getString(R.string.tv_act_left_click);
            case TvInput.ACT_RIGHT_CLICK: return c.getString(R.string.tv_act_right_click);
            case TvInput.ACT_TURN_LEFT: return c.getString(R.string.tv_act_turn_left);
            case TvInput.ACT_TURN_RIGHT: return c.getString(R.string.tv_act_turn_right);
            case TvInput.ACT_LOOK_UP: return c.getString(R.string.tv_act_look_up);
            case TvInput.ACT_LOOK_DOWN: return c.getString(R.string.tv_act_look_down);
            case Vk.SPACE: return c.getString(R.string.tv_act_space);
            case Vk.RETURN: return c.getString(R.string.tv_act_enter);
            case Vk.LSHIFT: return c.getString(R.string.tv_act_shift);
            case Vk.LCONTROL: return c.getString(R.string.tv_act_ctrl);
            case Vk.TAB: return c.getString(R.string.tv_act_tab);
            case Vk.ESCAPE: return c.getString(R.string.tv_act_esc);
            case Vk.UP: return c.getString(R.string.tv_act_key, "↑");
            case Vk.DOWN: return c.getString(R.string.tv_act_key, "↓");
            case Vk.LEFT: return c.getString(R.string.tv_act_key, "←");
            case Vk.RIGHT: return c.getString(R.string.tv_act_key, "→");
            default:
                return act >= 0x30 && act <= 0x5A ? c.getString(R.string.tv_act_key, String.valueOf((char) act)) : "";
        }
    }

    static String versionName(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName == null ? "" : pi.versionName;
        } catch (PackageManager.NameNotFoundException e) {
            return "";
        }
    }

    /** A level as a row of segments, the first {@code level} of them lit. */
    private static final class Segments extends View {
        private final int count;
        private final Paint on = new Paint(Paint.ANTI_ALIAS_FLAG), off = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        int level;

        Segments(Context c, int count) {
            super(c);
            this.count = count;
            on.setColor(Ui.color(c, R.color.accent));
            off.setColor(Ui.color(c, R.color.stroke));
        }

        int widthPx() { return Ui.dp(getContext(), 16) * count + Ui.dp(getContext(), 5) * (count - 1); }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = Ui.dp(getContext(), 16), gap = Ui.dp(getContext(), 5), h = getHeight(), rad = h / 2f;
            for (int i = 0; i < count; i++) {
                float x = i * (w + gap);
                r.set(x, 0, x + w, h);
                canvas.drawRoundRect(r, rad, rad, i < level ? on : off);
            }
        }
    }
}
