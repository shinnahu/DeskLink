package com.desklink.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.desklink.core.AuthException;
import com.desklink.core.Connector;
import com.desklink.core.Discovery;
import com.desklink.core.PairedHost;
import com.desklink.core.Pairing;
import com.desklink.core.Protocol;
import com.desklink.core.SecureChannel;

import java.io.IOException;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Add a PC, on the TV: the steps, the PCs found on this network (looked for every 5 s, as on the phone), and a field
 * for a PC's address. Pairing shows the code to compare with the PC's; the PC's Allow links this TV.
 */
public final class TvAddPcActivity extends Activity {
    private HostStore store;
    private FrameLayout root;
    private LinearLayout foundList;
    private TextView emptyText;
    private ProgressBar scanSpinner;
    private EditText addrInput;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean visible;
    private volatile boolean scanning;
    private final Map<String, Discovery.Found> found = new LinkedHashMap<>();

    private Sheet pairDialog;
    private TextView pairButton;
    private TextView pairTitle, pairCode, pairMsg;
    private ProgressBar pairSpinner;
    private volatile SecureChannel pairChannel;
    private volatile boolean pairCancelled;
    private int pairGen;

    private final Runnable scanTick = new Runnable() {
        @Override
        public void run() {
            if (!visible) return;
            scan();
            main.postDelayed(this, 5000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new HostStore(this);

        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.color(this, R.color.bg));
        LinearLayout cols = new LinearLayout(this);
        cols.setOrientation(LinearLayout.HORIZONTAL);
        cols.setPadding(TvUi.edgeX(this), TvUi.edgeY(this), TvUi.edgeX(this), TvUi.edgeY(this));
        root.addView(cols, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // left: what to do
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.text(this, getString(R.string.add_title), 32, Ui.color(this, R.color.text), true));
        TextView steps = Ui.text(this, getString(R.string.tv_add_steps), 16, Ui.color(this, R.color.text_dim), false);
        steps.setLineSpacing(Ui.dp(this, 6), 1f);
        LinearLayout.LayoutParams sl = wrap();
        sl.topMargin = Ui.dp(this, 16);
        left.addView(steps, sl);
        LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 4f);
        ll.setMarginEnd(Ui.dp(this, 40));
        cols.addView(left, ll);

        // right: the PCs found, and an address
        ScrollView scroll = new ScrollView(this);
        scroll.setClipToPadding(false);
        LinearLayout right = new LinearLayout(this);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.text(this, getString(R.string.tv_add_nearby), 18, Ui.color(this, R.color.text), true));
        scanSpinner = new ProgressBar(this);
        scanSpinner.setIndeterminateTintList(ColorStateList.valueOf(Ui.color(this, R.color.accent)));
        LinearLayout.LayoutParams spl = new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20));
        spl.setMarginStart(Ui.dp(this, 12));
        head.addView(scanSpinner, spl);
        right.addView(head);

        emptyText = Ui.text(this, getString(R.string.add_scanning), 15, Ui.color(this, R.color.text_dim), false);
        LinearLayout.LayoutParams el = wrap();
        el.topMargin = Ui.dp(this, 10);
        right.addView(emptyText, el);

        foundList = new LinearLayout(this);
        foundList.setOrientation(LinearLayout.VERTICAL);
        right.addView(foundList, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView manual = Ui.text(this, getString(R.string.add_manual), 18, Ui.color(this, R.color.text), true);
        LinearLayout.LayoutParams ml = wrap();
        ml.topMargin = Ui.dp(this, 26);
        right.addView(manual, ml);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        addrInput = new EditText(this);
        addrInput.setHint(R.string.add_manual_hint);
        addrInput.setHintTextColor(Ui.color(this, R.color.text_dim));
        addrInput.setTextColor(Ui.color(this, R.color.text));
        addrInput.setTextSize(16);
        addrInput.setSingleLine(true);
        addrInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        addrInput.setImeOptions(EditorInfo.IME_ACTION_GO);
        addrInput.setOnEditorActionListener((v, action, e) -> {
            connectManual();
            return true;
        });
        float fr = Ui.dp(this, 12);
        addrInput.setBackground(Ui.roundedStroke(Ui.color(this, R.color.surface), Ui.color(this, R.color.stroke), Ui.dp(this, 1), fr));
        int fp = Ui.dp(this, 14);
        addrInput.setPadding(fp, fp, fp, fp);
        TvUi.focusRing(addrInput, fr);
        row.addView(addrInput, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView connect = TvUi.focusRing(Ui.button(this, getString(R.string.add_connect), true, v -> connectManual()), Ui.dp(this, 24));
        LinearLayout.LayoutParams cl = wrap();
        cl.setMarginStart(Ui.dp(this, 12));
        row.addView(connect, cl);
        LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rl.topMargin = Ui.dp(this, 10);
        right.addView(row, rl);

        scroll.addView(right);
        cols.addView(scroll, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 6f));
        setContentView(root);
        addrInput.requestFocus();
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        main.removeCallbacks(scanTick);
        main.post(scanTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        main.removeCallbacks(scanTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        cancelPairing();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (!Sheet.dismissTop(this)) super.onBackPressed();
    }

    // ------------------------------------------------------------------ finding PCs

    private void scan() {
        if (scanning || RemoteSession.offline) return;
        scanning = true;
        scanSpinner.setVisibility(View.VISIBLE);
        new Thread(() -> {
            Discovery.scan(Discovery.broadcastTargets(), 2000, f -> main.post(() -> addFound(f)));
            main.post(() -> {
                scanning = false;
                scanSpinner.setVisibility(View.INVISIBLE);
                emptyText.setText(R.string.tv_add_none_found);
                emptyText.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
            });
        }, "dl-discovery").start();
    }

    void addFound(Discovery.Found f) {
        if (isDestroyed()) return;
        boolean first = found.isEmpty();
        found.put(f.id.isEmpty() ? f.address : f.id, f);
        View had = getCurrentFocus();
        int at = had != null ? foundList.indexOfChild(had) : -1;
        renderFound();
        // the first PC found takes the focus from an empty address field; a card that had it keeps it
        if (at >= 0 && at < foundList.getChildCount()) foundList.getChildAt(at).requestFocus();
        else if (first && had == addrInput && addrInput.getText().length() == 0 && foundList.getChildCount() > 0) {
            foundList.getChildAt(0).requestFocus();
        }
    }

    private void renderFound() {
        foundList.removeAllViews();
        emptyText.setVisibility(found.isEmpty() ? View.VISIBLE : View.GONE);
        List<PairedHost> linked = store.all();
        for (final Discovery.Found f : found.values()) {
            boolean isLinked = false;
            for (PairedHost h : linked) if (h.hostId.equalsIgnoreCase(f.id)) isLinked = true;

            LinearLayout card = new LinearLayout(this);
            card.setGravity(Gravity.CENTER_VERTICAL);
            float r = Ui.dp(this, 14);
            card.setBackground(Ui.ripple(Ui.rounded(Ui.color(this, R.color.surface), r), r));
            int p = Ui.dp(this, 14);
            card.setPadding(Ui.dp(this, 16), p, Ui.dp(this, 16), p);
            card.setClickable(true);
            card.setOnClickListener(v -> startPairing(f.address, f.port, f.name));
            TvUi.focusRing(card, r);

            ImageView icon = new ImageView(this);
            icon.setImageResource(R.drawable.ic_monitor);
            icon.setImageTintList(ColorStateList.valueOf(Ui.color(this, R.color.text)));
            card.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));

            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tl.setMarginStart(Ui.dp(this, 14));
            texts.addView(Ui.text(this, f.name, 18, Ui.color(this, R.color.text), true));
            texts.addView(Ui.text(this, f.address, 14, Ui.color(this, R.color.text_dim), false));
            card.addView(texts, tl);

            int badgeColor;
            String badge;
            if (isLinked) {
                badge = getString(R.string.badge_linked);
                badgeColor = Ui.color(this, R.color.text_dim);
            } else if (f.pairing) {
                badge = getString(R.string.badge_pairing_open);
                badgeColor = Ui.color(this, R.color.green);
            } else {
                badge = getString(R.string.badge_pairing_closed);
                badgeColor = Ui.color(this, R.color.amber);
            }
            card.addView(Ui.text(this, badge, 14, badgeColor, true));

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 10);
            foundList.addView(card, lp);
        }
    }

    private void connectManual() {
        String a = addrInput.getText().toString().trim();
        if (a.isEmpty()) {
            addrInput.requestFocus();
            return;
        }
        Connector.Target t = Connector.parse(a, Protocol.DEFAULT_PORT); // "name" or "name:port"
        startPairing(t.host, t.port, a);
    }

    // ------------------------------------------------------------------ pairing (as on the phone)

    private void startPairing(final String address, final int port, final String label) {
        cancelPairing();
        pairCancelled = false;
        final int gen = ++pairGen;
        showPairDialog(label);
        final String devName = Prefs.deviceName(this);
        final String devModel = Prefs.deviceModel();
        new Thread(() -> {
            SecureChannel ch = null;
            try {
                Connector.Target t = Connector.parse(address, port);
                ch = Connector.open(Collections.singletonList(address), port, null, 8000, 0);
                pairChannel = ch;
                if (pairCancelled) throw new IOException("cancelled");
                PairedHost h = Pairing.pair(ch, t.port, devName, devModel, code -> main.post(() -> showCode(gen, code)));
                Pairing.finishWithHostInfo(ch, h, devName);
                store.put(h);
                main.post(() -> pairSuccess(gen, h));
            } catch (AuthException e) {
                if (ch != null) ch.close();
                main.post(() -> pairFailed(gen, messageFor(e)));
            } catch (IOException | RuntimeException e) {
                if (ch != null) ch.close();
                final String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                main.post(() -> pairFailed(gen, getString(R.string.pair_err_network, msg)));
            }
        }, "dl-pair").start();
    }

    private String messageFor(AuthException e) {
        switch (e.status) {
            case Protocol.ST_PAIRING_CLOSED: return getString(R.string.pair_err_closed);
            case Protocol.ST_DENIED: return getString(R.string.tv_pair_err_denied);
            case Protocol.ST_TIMEOUT: return getString(R.string.pair_err_timeout);
            case Protocol.ST_RATE_LIMITED: return getString(R.string.pair_err_rate);
            case Protocol.ST_VERSION: return getString(R.string.pair_err_version);
            case Protocol.ST_BUSY: return getString(R.string.conn_busy);
            default: return getString(R.string.pair_err_generic, e.getMessage());
        }
    }

    /** The code to compare with the PC's, in DeskLink's own card. Cancel (or Back) stops the pairing. */
    private void showPairDialog(String label) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = Ui.dp(this, 24);
        box.setPadding(p, Ui.dp(this, 6), p, Ui.dp(this, 4));
        pairSpinner = new ProgressBar(this);
        pairSpinner.setIndeterminateTintList(ColorStateList.valueOf(Ui.color(this, R.color.accent)));
        box.addView(pairSpinner, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        pairTitle = Ui.text(this, getString(R.string.pair_connecting, label), 18, Ui.color(this, R.color.text), true);
        pairTitle.setGravity(Gravity.CENTER);
        pairTitle.setPadding(0, Ui.dp(this, 14), 0, 0);
        box.addView(pairTitle);
        pairCode = Ui.text(this, "", 44, Ui.color(this, R.color.text), true);
        pairCode.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        pairCode.setLetterSpacing(0.08f);
        pairCode.setGravity(Gravity.CENTER);
        pairCode.setVisibility(View.GONE);
        pairCode.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
        box.addView(pairCode);
        pairMsg = Ui.text(this, "", 14, Ui.color(this, R.color.text_dim), false);
        pairMsg.setGravity(Gravity.CENTER);
        pairMsg.setPadding(0, Ui.dp(this, 8), 0, 0);
        box.addView(pairMsg);
        final Sheet s = new Sheet(this, Sheet.CENTER).keepOnOutsideTouch();
        s.body.addView(box);
        pairButton = Ui.button(this, getString(R.string.cancel), false, v -> s.dismiss());
        LinearLayout.LayoutParams bl = wrap();
        bl.gravity = Gravity.CENTER_HORIZONTAL;
        bl.topMargin = Ui.dp(this, 16);
        s.body.addView(pairButton, bl);
        // closing the card stops the pairing (unless it worked: see pairSuccess)
        pairDialog = TvUi.focusIn(s.show(), root, this::cancelPairing);
    }

    private boolean pairShowing() { return pairDialog != null && pairDialog.isShowing(); }

    private void showCode(int gen, String code) {
        if (gen != pairGen || !pairShowing()) return;
        pairTitle.setText(R.string.pair_confirm_title);
        pairCode.setText(code);
        pairCode.setVisibility(View.VISIBLE);
        pairMsg.setText(R.string.pair_waiting);
    }

    private void pairSuccess(int gen, PairedHost h) {
        if (gen != pairGen || isDestroyed()) return;
        if (pairDialog != null) {
            pairDialog.onDismiss(null);
            pairDialog.dismiss();
        }
        Toast.makeText(this, getString(R.string.pair_success, h.name()), Toast.LENGTH_SHORT).show();
        Intent i = new Intent(this, TvSessionActivity.class);
        i.putExtra(TvSessionActivity.EXTRA_HOST_ID, h.hostId);
        startActivity(i);
        finish();
    }

    private void pairFailed(int gen, String msg) {
        if (gen != pairGen || pairCancelled || isDestroyed()) return;
        if (!pairShowing()) {
            TvUi.focusIn(Sheet.message(this, null, msg), root, null);
            return;
        }
        pairSpinner.setVisibility(View.GONE);
        pairCode.setVisibility(View.GONE);
        pairTitle.setText(msg);
        pairTitle.setTextSize(16);
        pairMsg.setText("");
        pairButton.setText(R.string.close);
        pairButton.requestFocus();
    }

    private void cancelPairing() {
        pairCancelled = true;
        pairGen++;
        SecureChannel c = pairChannel;
        pairChannel = null;
        if (c != null) c.close();
        if (pairShowing()) pairDialog.dismiss();
    }
}
