package com.desklink.app;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.LinearLayout;

import com.desklink.core.Discovery;
import com.desklink.core.Messages;
import com.desklink.core.PairedHost;
import com.desklink.core.Protocol;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Map;

/**
 * DeskLink TV's screens at a 1080p TV's size, drawn by the app's own views (the phone app's PreviewShots, for the TV),
 * and the TV's banner. Only when asked:
 *   gradlew :tv:testDebugUnitTest --tests com.desklink.app.TvShots -Ppreviews=<folder>
 * Nothing connects anywhere (RemoteSession.offline). The PCs are stand-ins, and so is the PC's picture: desk-one.png
 * from <folder>/in (docs/standins.py makes it), drawn where the video goes.
 */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 35, qualifiers = TvShots.TV)
public class TvShots {
    /** A 1080p TV: 1920 x 1080 pixels at 320 dpi, landscape, a remote and no touchscreen. */
    static final String TV = "en-rUS-w960dp-h540dp-land-television-xhdpi-notouch-dpad";
    static final String HOST_ID = "5d1e0c3a9b7f4e2a8c6d1f0e3b5a7c91";
    static final String HOST2_ID = "a83c5e1f7b9d2046c8e1a3f5b7d9c2e4";

    private File out, in;
    private Context ctx;

    @Before
    public void setUp() {
        String dir = System.getProperty("desklink.previews", "");
        assumeTrue("only when asked: -Ppreviews=<folder>", !dir.isEmpty());
        out = new File(dir);
        in = new File(out, "in");
        RemoteSession.offline = true;
        ctx = RuntimeEnvironment.getApplication();
        long now = System.currentTimeMillis();
        new HostStore(ctx).put(host(HOST_ID, "OFFICE-PC", "192.168.1.20", now));
        new HostStore(ctx).put(host(HOST2_ID, "STUDIO-PC", "192.168.1.34", now - 2L * 86_400_000L));
    }

    private static PairedHost host(String id, String name, String address, long seen) {
        PairedHost h = new PairedHost();
        h.hostId = id;
        h.hostName = name;
        h.fingerprint = "7f3a9c2e5b8d1f4a6c0e2b9d7a5f3c1e8b6d4a2f0c9e7b5d3a1f8c6e4b2d0a9f";
        h.addresses.add(address);
        h.pairedAt = seen - 9L * 86_400_000L;
        h.lastConnected = seen;
        h.lastSeenOnline = seen;
        return h;
    }

    // ------------------------------------------------------------------ the screens

    @Test
    public void pcList() throws Exception {
        TvMainActivity a = Robolectric.buildActivity(TvMainActivity.class).setup().get();
        Map<String, MainActivity.Status> statuses = get(a, "statuses");
        MainActivity.Status on = new MainActivity.Status();
        on.kind = MainActivity.ST_ONLINE;
        statuses.put(HOST_ID, on);
        MainActivity.Status off = new MainActivity.Status();
        off.kind = MainActivity.ST_OFFLINE;
        statuses.put(HOST2_ID, off);
        HostStore store = new HostStore(ctx);
        call(a, "render", store.get(HOST_ID));
        call(a, "render", store.get(HOST2_ID));
        LinearLayout list = get(a, "list");
        list.getChildAt(0).requestFocusFromTouch(); // a TV isn't in touch mode: the focus shows
        settle();
        shoot(a, "tv-pcs.png", null);
    }

    @Test
    public void addPc() throws Exception {
        TvAddPcActivity a = Robolectric.buildActivity(TvAddPcActivity.class).setup().get();
        a.addFound(found("c41d9e2a7b3f5c8e1d6a4b2f9e7c3a51", "LIVING-ROOM-PC", "192.168.1.41", true));
        a.addFound(found(HOST_ID, "OFFICE-PC", "192.168.1.20", false));
        LinearLayout list = get(a, "foundList");
        list.getChildAt(0).requestFocusFromTouch();
        settle();
        shoot(a, "tv-add.png", null);
    }

    @Test
    public void pairing() throws Exception {
        TvAddPcActivity a = Robolectric.buildActivity(TvAddPcActivity.class).setup().get();
        a.addFound(found("c41d9e2a7b3f5c8e1d6a4b2f9e7c3a51", "LIVING-ROOM-PC", "192.168.1.41", true));
        ((View) get(a, "addrInput")).requestFocusFromTouch();
        call(a, "showPairDialog", "LIVING-ROOM-PC");
        call(a, "showCode", 0, "482 913");
        settle();
        shoot(a, "tv-pairing.png", null);
    }

    @Test
    public void session() throws Exception {
        TvSessionActivity a = live();
        shoot(a, "tv-session.png", picture("desk-one.png"));
    }

    @Test
    public void bar() throws Exception {
        TvSessionActivity a = live();
        call(a, "openBar");
        settle();
        shoot(a, "tv-bar.png", picture("desk-one.png"));
    }

    /** The bar in Spanish: the longest labels. */
    @Test
    @Config(qualifiers = "es-rAR-w960dp-h540dp-land-television-xhdpi-notouch-dpad")
    public void barInSpanish() throws Exception {
        TvSessionActivity a = live();
        call(a, "setGame", true);
        call(a, "openBar");
        settle();
        shoot(a, "tv-bar-es.png", picture("desk-one.png"));
    }

    @Test
    public void barWithGameControls() throws Exception {
        TvSessionActivity a = live();
        call(a, "setGame", true);
        call(a, "openBar");
        ((View) get(a, "btnGame")).requestFocusFromTouch(); // on: filled, and its focus ring white
        settle();
        shoot(a, "tv-bar-game.png", picture("desk-one.png"));
    }

    @Test
    public void sessionSettings() throws Exception {
        TvSessionActivity a = live();
        call(a, "openSettings");
        settle();
        View first = ((View) get(a, "settingsPanel")).findFocus(); // the first setting has the remote's focus
        assertNotNull(first);
        first.requestFocusFromTouch(); // (a TV isn't in touch mode: the focus shows)
        settle();
        shoot(a, "tv-session-settings.png", picture("desk-one.png"));
    }

    @Test
    public void settings() throws Exception {
        TvSettingsActivity a = Robolectric.buildActivity(TvSettingsActivity.class).setup().get();
        TvSettings ts = get(a, "settings");
        ts.firstRow().requestFocusFromTouch();
        settle();
        shoot(a, "tv-settings.png", null);
    }

    /** Another device has the PC: who, and Take over. */
    @Test
    public void busy() throws Exception {
        Intent i = new Intent(ctx, TvSessionActivity.class).putExtra(TvSessionActivity.EXTRA_HOST_ID, HOST_ID);
        TvSessionActivity a = Robolectric.buildActivity(TvSessionActivity.class, i).setup().get();
        RemoteSession rs = get(a, "session");
        set(rs, "otherDevice", "Pixel 8");
        set(rs, "canTakeOver", true);
        ((View) get(a, "overlaySecondary")).requestFocusFromTouch();
        a.onState(RemoteSession.State.FAILED, RemoteSession.FAIL_BUSY, null);
        ((View) get(a, "overlayPrimary")).requestFocusFromTouch();
        settle();
        shoot(a, "tv-busy.png", null);
    }

    @Test
    public void connecting() throws Exception {
        Intent i = new Intent(ctx, TvSessionActivity.class).putExtra(TvSessionActivity.EXTRA_HOST_ID, HOST_ID);
        TvSessionActivity a = Robolectric.buildActivity(TvSessionActivity.class, i).setup().get();
        ((View) get(a, "overlaySecondary")).requestFocusFromTouch();
        a.onState(RemoteSession.State.CONNECTING, 0, null);
        settle();
        shoot(a, "tv-connecting.png", null);
    }

    /**
     * The banner the TV's home screen shows for the app: 320 x 180 pixels (xhdpi). The app's launcher icon as it is
     * (launcher_bg, the white monitor of ic_launcher_fg) with the name beside it.
     */
    @Test
    public void banner() throws Exception {
        int w = 320, h = 180;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        c.drawColor(ctx.getColor(R.color.launcher_bg));
        // the monitor: ic_launcher_fg's shape spans x 28..80 and y 32..78 of its 108 x 108 viewport
        float k = 1.5f;              // pixels per viewport unit: the monitor is 78 x 69 px
        float margin = 24;           // from the banner's left edge to the monitor
        float left = margin - 28 * k, top = (h - 46 * k) / 2f - 32 * k;
        Drawable fg = ctx.getDrawable(R.drawable.ic_launcher_fg);
        fg.setBounds(Math.round(left), Math.round(top), Math.round(left + 108 * k), Math.round(top + 108 * k));
        fg.draw(c);
        // the name: as wide as the room right of the monitor allows, "TV" under it
        float x = margin + 52 * k + 16, room = w - x - margin;
        Paint name = new Paint(Paint.ANTI_ALIAS_FLAG);
        name.setColor(Color.WHITE); // ic_launcher_fg's fill, #FFFFFFFF
        name.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        name.setTextSize(100);
        name.setTextSize(100 * room / name.measureText("DeskLink"));
        Paint tv = new Paint(name);
        tv.setTextSize(name.getTextSize() * 0.6f);
        tv.setAlpha(0xD9);
        Paint.FontMetrics fm = name.getFontMetrics(), ft = tv.getFontMetrics();
        float gap = name.getTextSize() * 0.12f;
        float block = (-fm.ascent) + gap + (-ft.ascent);
        float base1 = (h - block) / 2f + (-fm.ascent);
        c.drawText("DeskLink", x, base1, name);
        c.drawText("TV", x, base1 + gap + (-ft.ascent), tv);
        save(b, "tv_banner.png");
    }

    // ------------------------------------------------------------------ a session as if connected

    /** The session as it is with the PC connected: two screens (the first shown), the PC's pointer. */
    private TvSessionActivity live() throws Exception {
        Intent i = new Intent(ctx, TvSessionActivity.class).putExtra(TvSessionActivity.EXTRA_HOST_ID, HOST_ID);
        TvSessionActivity a = Robolectric.buildActivity(TvSessionActivity.class, i).setup().get();
        ((View) get(a, "overlaySecondary")).requestFocusFromTouch();
        Messages.HostInfo info = new Messages.HostInfo();
        info.hostName = "OFFICE-PC";
        info.capabilities = Protocol.CAP_AUDIO | Protocol.CAP_PASTE;
        info.monitors.add(monitor(0, 0, 0, true));
        info.monitors.add(monitor(1, 1920, 120, false));
        set(a, "hostInfo", info);
        Messages.VideoFormat f = new Messages.VideoFormat();
        f.codec = 1;
        f.monitor = 0;
        f.width = f.desktopWidth = 1920;
        f.height = f.desktopHeight = 1080;
        a.onVideoFormat(f);
        a.onState(RemoteSession.State.LIVE, 0, null);
        Messages.CursorShape s = arrow();
        a.onCursorShape(s);
        a.onCursorState(1190, 420, true, s.id);
        settle();
        return a;
    }

    private static Discovery.Found found(String id, String name, String address, boolean pairing) {
        Discovery.Found f = new Discovery.Found();
        f.id = id;
        f.name = name;
        f.address = address;
        f.pairing = pairing;
        return f;
    }

    private static Messages.Monitor monitor(int index, int left, int top, boolean primary) {
        Messages.Monitor m = new Messages.Monitor();
        m.index = index;
        m.left = left;
        m.top = top;
        m.width = 1920;
        m.height = 1080;
        m.primary = primary;
        m.name = "Display " + (index + 1);
        return m;
    }

    /** A Windows-style arrow, as the PC sends its pointer (PreviewShots.arrow). */
    private static Messages.CursorShape arrow() {
        int w = 22, h = 32;
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Path p = new Path();
        p.moveTo(1.5f, 1.5f);
        p.lineTo(1.5f, 25f);
        p.lineTo(7f, 19.8f);
        p.lineTo(11f, 29f);
        p.lineTo(15f, 27.3f);
        p.lineTo(11.2f, 18.3f);
        p.lineTo(18.5f, 18.3f);
        p.close();
        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setColor(Color.WHITE);
        Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
        line.setColor(Color.BLACK);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeWidth(1.4f);
        line.setStrokeJoin(Paint.Join.ROUND);
        c.drawPath(p, fill);
        c.drawPath(p, line);
        int[] px = new int[w * h];
        b.getPixels(px, 0, w, 0, 0, w, h);
        byte[] rgba = new byte[w * h * 4];
        for (int i = 0; i < px.length; i++) {
            int v = px[i];
            rgba[i * 4] = (byte) (v >> 16);
            rgba[i * 4 + 1] = (byte) (v >> 8);
            rgba[i * 4 + 2] = (byte) v;
            rgba[i * 4 + 3] = (byte) (v >>> 24);
        }
        Messages.CursorShape s = new Messages.CursorShape();
        s.id = 7;
        s.width = w;
        s.height = h;
        s.hotX = 1;
        s.hotY = 1;
        s.rgba = rgba;
        return s;
    }

    // ------------------------------------------------------------------ drawing and saving

    private Bitmap picture(String name) {
        Bitmap b = BitmapFactory.decodeFile(new File(in, name).getPath());
        if (b == null) throw new IllegalStateException("missing " + name + " in " + in);
        return b;
    }

    /** The whole window as on the TV; `pic` goes where the video is (the session's viewport). */
    private void shoot(Activity a, String name, Bitmap pic) throws Exception {
        View decor = a.getWindow().getDecorView();
        DisplayMetrics dm = a.getResources().getDisplayMetrics();
        int w = dm.widthPixels, h = dm.heightPixels;
        decor.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, w, h);
        if (pic != null) {
            ((View) get(a, "root")).setBackground(null);
            decor.setBackground(null);
        }
        Bitmap ui = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas uc = new Canvas(ui);
        Drawable bg = decor.getBackground();
        if (bg != null) {
            bg.setBounds(0, 0, w, h);
            bg.draw(uc);
        }
        decor.draw(uc);
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        c.drawColor(Color.BLACK);
        if (pic != null) {
            Viewport v = get(a, "viewport");
            View video = get(a, "videoView");
            int[] at = new int[2];
            video.getLocationInWindow(at);
            RectF r = new RectF(at[0] + v.ox, at[1] + v.oy, at[0] + v.ox + v.deskW * v.scale, at[1] + v.oy + v.deskH * v.scale);
            c.drawBitmap(pic, null, r, new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG));
            System.out.println("preview: " + name + " picture at " + r.toShortString());
        }
        c.drawBitmap(ui, 0, 0, null);
        save(bmp, name);
    }

    private void save(Bitmap b, String name) throws Exception {
        out.mkdirs();
        try (FileOutputStream os = new FileOutputStream(new File(out, name))) {
            if (!b.compress(Bitmap.CompressFormat.PNG, 100, os)) throw new IllegalStateException("PNG: " + name);
        }
        System.out.println("preview: " + name + " " + b.getWidth() + "x" + b.getHeight());
    }

    // ------------------------------------------------------------------ helpers

    private static void settle() {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800)); // posted work, and sheets sliding in
    }

    @SuppressWarnings("unchecked")
    private static <T> T get(Object o, String name) throws Exception {
        return (T) field(o.getClass(), name).get(o);
    }

    private static void set(Object o, String name, Object v) throws Exception {
        field(o.getClass(), name).set(o, v);
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static Object call(Object o, String name, Object... args) throws Exception {
        for (Method m : o.getClass().getDeclaredMethods()) {
            if (!m.getName().equals(name) || m.getParameterCount() != args.length) continue;
            m.setAccessible(true);
            return m.invoke(o, args);
        }
        throw new NoSuchMethodException(name);
    }
}
