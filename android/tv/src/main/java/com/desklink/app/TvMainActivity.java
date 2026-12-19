package com.desklink.app;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.desklink.core.Discovery;
import com.desklink.core.IdentityMismatchException;
import com.desklink.core.Messages;
import com.desklink.core.PairedHost;
import com.desklink.core.Protocol;
import com.desklink.core.StatusProbe;

import java.io.IOException;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * DeskLink TV's first screen: the PCs this TV is linked with (checked while it shows, as on the phone), and Add a PC.
 * The remote's arrows move between them; a PC's card opens it, the bin beside it forgets it.
 */
public final class TvMainActivity extends Activity {
    private static final int PROBE_INTERVAL_MS = 30_000;

    private static final class Card {
        View view;
        ImageView icon;
        View dot;
        TextView name, status;
    }

    private HostStore store;
    private FrameLayout root;
    private LinearLayout list;
    private View emptyView, addCard;
    private final Handler main = new Handler(Looper.getMainLooper());
    private ExecutorService pool;
    private boolean visible;
    private final Map<String, MainActivity.Status> statuses = new HashMap<>();
    private final Map<String, Card> cards = new HashMap<>();
    private final Map<String, Long> foundAt = new HashMap<>();

    private final Runnable probeTick = new Runnable() {
        @Override
        public void run() {
            if (!visible) return;
            probeAll();
            main.postDelayed(this, PROBE_INTERVAL_MS);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new HostStore(this);
        pool = Executors.newCachedThreadPool();

        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.color(this, R.color.bg));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(TvUi.edgeX(this), TvUi.edgeY(this), TvUi.edgeX(this), TvUi.edgeY(this));

        col.addView(Ui.text(this, getString(R.string.app_name), 32, Ui.color(this, R.color.text), true));
        TextView sub = Ui.text(this, getString(R.string.tv_pcs), 16, Ui.color(this, R.color.text_dim), false);
        LinearLayout.LayoutParams subLp = wrap();
        subLp.topMargin = Ui.dp(this, 2);
        subLp.bottomMargin = Ui.dp(this, 20);
        col.addView(sub, subLp);

        int width = cardWidth();
        LinearLayout empty = new LinearLayout(this);
        empty.setOrientation(LinearLayout.VERTICAL);
        empty.addView(Ui.text(this, getString(R.string.empty_title), 18, Ui.color(this, R.color.text), true));
        TextView eb = Ui.text(this, getString(R.string.tv_empty_body), 15, Ui.color(this, R.color.text_dim), false);
        eb.setPadding(0, Ui.dp(this, 6), 0, 0);
        empty.addView(eb);
        emptyView = empty;
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.bottomMargin = Ui.dp(this, 18);
        col.addView(empty, elp);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list, new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT));

        addCard = buildAddCard();
        col.addView(addCard, new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 12);
        col.addView(buildSettingsCard(), slp);

        scroll.addView(col);
        root.addView(scroll, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        visible = true;
        rebuild();
        main.removeCallbacks(probeTick);
        main.post(probeTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        visible = false;
        main.removeCallbacks(probeTick);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        pool.shutdownNow();
    }

    @SuppressWarnings("deprecation")
    @Override
    public void onBackPressed() {
        if (!Sheet.dismissTop(this)) super.onBackPressed();
    }

    // ------------------------------------------------------------------ list

    /** As wide as the screen allows, up to a width that reads well from the sofa. */
    private int cardWidth() {
        int screen = getResources().getDisplayMetrics().widthPixels - 2 * TvUi.edgeX(this);
        return Math.max(Ui.dp(this, 200), Math.min(screen, Ui.dp(this, 720)));
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private void rebuild() {
        // the card that has the focus keeps it
        String focused = null;
        View f = getCurrentFocus();
        for (Map.Entry<String, Card> e : cards.entrySet()) {
            View v = e.getValue().view;
            if (f != null && (f == v || f.getParent() == v)) focused = e.getKey();
        }
        boolean addFocused = f == addCard;
        list.removeAllViews();
        cards.clear();
        List<PairedHost> hosts = store.all();
        emptyView.setVisibility(hosts.isEmpty() ? View.VISIBLE : View.GONE);
        for (PairedHost h : hosts) addCard(h);
        Card c = focused != null ? cards.get(focused) : null;
        if (c != null) c.view.requestFocus();
        else if (addFocused || hosts.isEmpty()) addCard.requestFocus();
        else if (list.getChildCount() > 0) list.getChildAt(0).requestFocus();
    }

    private LinearLayout card(View.OnClickListener l) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        float r = Ui.dp(this, 16);
        card.setBackground(Ui.ripple(Ui.rounded(Ui.color(this, R.color.surface), r), r));
        int p = Ui.dp(this, 14);
        card.setPadding(Ui.dp(this, 16), p, Ui.dp(this, 10), p);
        card.setClickable(true);
        card.setOnClickListener(l);
        TvUi.focusRing(card, r);
        return card;
    }

    private FrameLayout iconBox(int icon, int tint, View dot) {
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.rounded(Ui.color(this, R.color.surface2), Ui.dp(this, 12)));
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setImageTintList(ColorStateList.valueOf(tint));
        int ip = Ui.dp(this, 10);
        iv.setPadding(ip, ip, ip, ip);
        box.addView(iv, new FrameLayout.LayoutParams(Ui.dp(this, 52), Ui.dp(this, 52)));
        if (dot != null) {
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(Ui.dp(this, 12), Ui.dp(this, 12), Gravity.BOTTOM | Gravity.END);
            dl.setMargins(0, 0, Ui.dp(this, 5), Ui.dp(this, 5));
            box.addView(dot, dl);
        }
        return box;
    }

    private View buildAddCard() {
        LinearLayout card = card(v -> startActivity(new Intent(this, TvAddPcActivity.class)));
        card.addView(iconBox(R.drawable.ic_add, Ui.color(this, R.color.accent), null));
        TextView t = Ui.text(this, getString(R.string.tv_add_pc), 20, Ui.color(this, R.color.text), true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Ui.dp(this, 16));
        card.addView(t, tl);
        card.setMinimumHeight(Ui.dp(this, 80));
        return card;
    }

    private View buildSettingsCard() {
        LinearLayout card = card(v -> startActivity(new Intent(this, TvSettingsActivity.class)));
        card.addView(iconBox(R.drawable.ic_settings, Ui.color(this, R.color.text_dim), null));
        TextView t = Ui.text(this, getString(R.string.settings), 20, Ui.color(this, R.color.text), true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Ui.dp(this, 16));
        card.addView(t, tl);
        card.setMinimumHeight(Ui.dp(this, 80));
        return card;
    }

    private void addCard(final PairedHost h) {
        final String id = h.hostId;
        LinearLayout card = card(v -> onCardClick(id));
        card.setOnLongClickListener(v -> {
            forget(id);
            return true;
        });
        card.setOnContextClickListener(v -> { // a mouse's right button
            forget(id);
            return true;
        });

        View dot = new View(this);
        FrameLayout box = iconBox(R.drawable.ic_monitor, Ui.color(this, R.color.text_dim), dot);
        card.addView(box);

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tl.setMarginStart(Ui.dp(this, 16));
        TextView name = Ui.text(this, h.name(), 20, Ui.color(this, R.color.text), true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        TextView status = Ui.text(this, "", 15, Ui.color(this, R.color.text_dim), false);
        status.setMaxLines(2);
        texts.addView(name);
        texts.addView(status);
        card.addView(texts, tl);

        ImageButton del = Ui.iconButton(this, R.drawable.ic_delete, Ui.color(this, R.color.text_dim), getString(R.string.forget),
                v -> forget(id));
        TvUi.focusRing(del, Ui.dp(this, 24));
        card.addView(del, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48)));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(this, 12);
        list.addView(card, lp);

        Card c = new Card();
        c.view = card;
        c.icon = (ImageView) box.getChildAt(0);
        c.dot = dot;
        c.name = name;
        c.status = status;
        cards.put(id, c);
        render(h);
    }

    /** As on the phone (MainActivity.render), in the TV's words. */
    private void render(PairedHost h) {
        Card c = cards.get(h.hostId);
        if (c == null) return;
        MainActivity.Status s = statuses.get(h.hostId);
        c.name.setText(h.name());
        int dim = Ui.color(this, R.color.text_dim);
        int green = Ui.color(this, R.color.green), amber = Ui.color(this, R.color.amber), red = Ui.color(this, R.color.red);
        String text;
        int textColor = dim, dotColor = Color.TRANSPARENT, iconColor = dim;
        int kind = s == null ? MainActivity.ST_CHECKING : s.kind;
        switch (kind) {
            case MainActivity.ST_ONLINE: {
                String who = s.activeDevice == null ? "" : s.activeDevice;
                if (s.locked) {
                    text = s.inUse && !who.isEmpty() ? getString(R.string.status_locked_in_use, who) : getString(R.string.status_locked);
                    textColor = amber;
                    dotColor = amber;
                } else if (s.inUse) {
                    text = who.isEmpty() ? getString(R.string.status_in_use_unknown) : getString(R.string.status_in_use, who);
                    textColor = amber;
                    dotColor = amber;
                } else {
                    text = getString(R.string.status_online);
                    textColor = green;
                    dotColor = green;
                }
                iconColor = Ui.color(this, R.color.text);
                break;
            }
            case MainActivity.ST_OFFLINE:
                text = h.lastSeenOnline > 0 ? getString(R.string.status_offline_seen, relative(h.lastSeenOnline)) : getString(R.string.status_never);
                dotColor = 0xFF5A6270;
                break;
            case MainActivity.ST_UNLINKED:
                text = getString(R.string.tv_status_unlinked);
                textColor = red;
                dotColor = red;
                break;
            case MainActivity.ST_IDENTITY:
                text = getString(R.string.status_identity);
                textColor = red;
                dotColor = red;
                break;
            default:
                text = getString(R.string.status_checking);
        }
        c.status.setText(text);
        c.status.setTextColor(textColor);
        c.icon.setImageTintList(ColorStateList.valueOf(iconColor));
        c.dot.setBackground(dotColor == Color.TRANSPARENT ? null : Ui.circle(dotColor));
    }

    private CharSequence relative(long t) {
        long now = System.currentTimeMillis();
        if (now - t < 60_000) return getString(R.string.just_now);
        return DateUtils.getRelativeTimeSpanString(t, now, DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE);
    }

    // ------------------------------------------------------------------ checking the PCs (as on the phone)

    private void probeAll() {
        final List<PairedHost> hosts = store.all();
        if (hosts.isEmpty() || RemoteSession.offline) return;
        for (final PairedHost h : hosts) {
            if (!statuses.containsKey(h.hostId)) {
                statuses.put(h.hostId, new MainActivity.Status());
                render(h);
            }
            submit(() -> probeOne(h));
        }
        submit(() -> discover(hosts));
    }

    private void submit(Runnable r) {
        try {
            pool.execute(r);
        } catch (RuntimeException ignored) {
            // shut down
        }
    }

    private void probeOne(final PairedHost h) {
        final MainActivity.Status s = new MainActivity.Status();
        try {
            final Messages.StatusResult res = StatusProbe.probe(h, StatusProbe.DEFAULT_TIMEOUT_MS);
            if (res.status == Protocol.ST_OK) {
                s.kind = MainActivity.ST_ONLINE;
                s.inUse = res.inUse();
                s.locked = res.secureDesktop();
                s.activeDevice = res.activeDeviceName;
                store.update(h.hostId, x -> {
                    x.lastSeenOnline = System.currentTimeMillis();
                    x.lastAddress = res.address;
                    if (res.hostName != null && !res.hostName.isEmpty()) x.hostName = res.hostName;
                });
            } else {
                s.kind = MainActivity.ST_UNLINKED;
            }
        } catch (IdentityMismatchException e) {
            s.kind = MainActivity.ST_IDENTITY;
        } catch (IOException | RuntimeException e) {
            s.kind = MainActivity.ST_OFFLINE;
        }
        main.post(() -> {
            if (isDestroyed()) return;
            MainActivity.Status prev = statuses.get(h.hostId);
            // a discovery hit may have just fixed the address: a stale failure doesn't override "online"
            if (s.kind == MainActivity.ST_OFFLINE && prev != null && prev.kind == MainActivity.ST_ONLINE && recentlyFound(h.hostId)) return;
            statuses.put(h.hostId, s);
            PairedHost fresh = store.get(h.hostId);
            if (fresh != null) render(fresh);
        });
    }

    private boolean recentlyFound(String id) {
        Long t = foundAt.get(id);
        return t != null && System.currentTimeMillis() - t < 5000;
    }

    private void discover(List<PairedHost> hosts) {
        List<String> all = new ArrayList<>();
        for (PairedHost h : hosts) all.addAll(h.addresses);
        List<InetAddress> targets = Discovery.broadcastTargets();
        targets.addAll(Discovery.literalTargets(all));
        List<Discovery.Found> found = Discovery.scan(targets, 1500, null);
        for (final Discovery.Found f : found) {
            for (final PairedHost h : hosts) {
                if (!h.hostId.equalsIgnoreCase(f.id) || !h.fingerprint.equalsIgnoreCase(f.fingerprint)) continue;
                final boolean isNew = !h.addresses.contains(f.address) || !f.address.equals(h.lastAddress);
                final PairedHost updated = store.update(h.hostId, x -> {
                    x.lastSeenOnline = System.currentTimeMillis();
                    x.mergeAddresses(Collections.singletonList(f.address));
                    if (isNew) x.lastAddress = f.address; // a changed address goes first next time
                });
                main.post(() -> foundAt.put(h.hostId, System.currentTimeMillis()));
                if (isNew && updated != null) submit(() -> probeOne(updated));
            }
        }
    }

    // ------------------------------------------------------------------ actions

    private void onCardClick(final String id) {
        final PairedHost h = store.get(id);
        if (h == null) return;
        MainActivity.Status s = statuses.get(id);
        if (s != null && s.kind == MainActivity.ST_UNLINKED) {
            TvUi.focusIn(Sheet.confirm(this, h.name(), getString(R.string.tv_conn_unlinked, h.name()), getString(R.string.forget),
                    R.drawable.ic_delete, Sheet.DANGER, () -> {
                        store.remove(id);
                        statuses.remove(id);
                        rebuild();
                        startActivity(new Intent(this, TvAddPcActivity.class));
                    }), root, null);
            return;
        }
        if (s != null && s.kind == MainActivity.ST_IDENTITY) {
            TvUi.focusIn(Sheet.confirm(this, h.name(), getString(R.string.conn_identity, h.name()), getString(R.string.forget),
                    R.drawable.ic_delete, Sheet.DANGER, () -> {
                        store.remove(id);
                        statuses.remove(id);
                        rebuild();
                    }), root, null);
            return;
        }
        Intent i = new Intent(this, TvSessionActivity.class);
        i.putExtra(TvSessionActivity.EXTRA_HOST_ID, id);
        startActivity(i);
    }

    private void forget(final String id) {
        final PairedHost h = store.get(id);
        if (h == null) return;
        TvUi.focusIn(Sheet.confirm(this, getString(R.string.forget_title, h.name()), getString(R.string.tv_forget_body),
                getString(R.string.forget), R.drawable.ic_delete, Sheet.DANGER, () -> {
                    store.remove(id);
                    statuses.remove(id);
                    rebuild();
                }), root, null);
    }
}
