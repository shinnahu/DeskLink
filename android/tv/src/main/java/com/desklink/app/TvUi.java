package com.desklink.app;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

/** DeskLink TV's look, on top of the phone app's (Ui): what the remote's focus is on has a ring around it. */
final class TvUi {
    private TvUi() {}

    /** How far the TV screens keep their content from the screen's edges (some TVs cut the edges off). */
    static int edgeX(Context c) { return Ui.dp(c, 48); }

    static int edgeY(Context c) { return Ui.dp(c, 27); }

    /**
     * A ring while the view has the focus (the remote's arrows move it): in the accent colour, white on a button
     * filled with the accent colour (where an accent ring wouldn't show). A button whose fill changes is given its
     * ring again.
     */
    static <T extends View> T focusRing(T v, float radiusPx) {
        Context c = v.getContext();
        int ring = filled(v) ? Color.WHITE : Ui.color(c, R.color.accent);
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[] {android.R.attr.state_focused},
                Ui.roundedStroke(Color.TRANSPARENT, ring, Ui.dp(c, 3), radiusPx));
        d.addState(new int[0], new ColorDrawable(Color.TRANSPARENT));
        v.setForeground(d);
        v.setFocusable(true);
        return v;
    }

    /** The view's background is filled with the accent colour (Ui.button's primary look). */
    private static boolean filled(View v) {
        Drawable d = v.getBackground();
        if (d instanceof RippleDrawable && ((RippleDrawable) d).getNumberOfLayers() > 0) d = ((RippleDrawable) d).getDrawable(0);
        if (!(d instanceof GradientDrawable)) return false;
        ColorStateList fill = ((GradientDrawable) d).getColor();
        return fill != null && fill.getDefaultColor() == Ui.color(v.getContext(), R.color.accent);
    }

    /**
     * A sheet shown over a TV screen: the remote's focus goes to its first button and stays in the sheet until it
     * closes, then goes back to where it was. onDismiss: what closing it does (it replaces Sheet.onDismiss).
     */
    static Sheet focusIn(Sheet s, ViewGroup screen, Runnable onDismiss) {
        ViewGroup content = s.a.findViewById(android.R.id.content);
        ViewGroup overlay = null;
        for (int i = content.getChildCount() - 1; i >= 0 && overlay == null; i--) {
            View v = content.getChildAt(i);
            if (v.getTag() == s && v instanceof ViewGroup) overlay = (ViewGroup) v;
        }
        final View before = screen.findFocus();
        screen.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
        s.onDismiss(() -> {
            screen.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            if (before != null && before.isAttachedToWindow()) before.requestFocus();
            if (onDismiss != null) onDismiss.run();
        });
        if (overlay == null) return s;
        // the dimmed screen and the card take clicks (to close it, or to keep them from what's under it), not the focus
        overlay.setFocusable(false);
        if (overlay.getChildCount() > 0) overlay.getChildAt(0).setFocusable(false);
        View first = ring(overlay, overlay, Ui.dp(s.a, 24), Ui.dp(s.a, 12));
        if (first != null) first.requestFocus();
        return s;
    }

    /** Rings on what can be clicked or typed in, under g; returns the first of them. */
    private static View ring(ViewGroup g, ViewGroup overlay, float pill, float box) {
        View first = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View v = g.getChildAt(i);
            View f = null;
            boolean control = v.getParent() != overlay && (v.isClickable() || v instanceof EditText);
            if (!control) {
                v.setFocusable(false); // the card, its scroll area: the focus goes to the buttons in them
            } else if (v.isFocusable() && v.getVisibility() == View.VISIBLE) {
                focusRing(v, v instanceof TextView && !(v instanceof EditText) ? pill : box);
                f = v;
            }
            if (v instanceof ViewGroup) {
                View inner = ring((ViewGroup) v, overlay, pill, box);
                if (f == null) f = inner;
            }
            if (first == null) first = f;
        }
        return first;
    }
}
