package com.desklink.app;

import android.app.Activity;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/** DeskLink TV's settings, full screen, from the list of PCs (TvSettings). Back goes back. */
public final class TvSettingsActivity extends Activity {
    private TvSettings settings;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Ui.color(this, R.color.bg));
        root.setPadding(TvUi.edgeX(this), TvUi.edgeY(this), TvUi.edgeX(this), 0);
        settings = new TvSettings(this, null);
        int width = Math.min(getResources().getDisplayMetrics().widthPixels - 2 * TvUi.edgeX(this), Ui.dp(this, 760));
        root.addView(settings.view, new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER_HORIZONTAL));
        setContentView(root);
        settings.firstRow().requestFocus();
    }
}
