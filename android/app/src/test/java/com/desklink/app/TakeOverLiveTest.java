package com.desklink.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.widget.TextView;

import com.desklink.core.Connector;
import com.desklink.core.HostConnection;
import com.desklink.core.PairedHost;
import com.desklink.core.Pairing;
import com.desklink.core.Protocol;
import com.desklink.core.SecureChannel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSystemClock;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Collections;
import java.util.function.BooleanSupplier;

/**
 * Taking the PC over from another device (PC 2.14), with the app's own code (the session screen, RemoteSession)
 * against a test build of DeskLink on this PC, and a second device paired with it that stands in for the TV (a
 * connection of its own, made here). Only when asked:
 *   gradlew :app:testDebugUnitTest --tests com.desklink.app.TakeOverLiveTest -Phost=127.0.0.1:47910
 * The PC is DeskLinkHostTest.exe --data <folder> --bind 127.0.0.1 --port 47910 --no-ui --auto-approve --no-inject.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 35)
public class TakeOverLiveTest {
    private static final String PHONE = "Take-over test phone", TV = "Living room TV";
    private static PairedHost phone, tv;

    private Context ctx;
    private ActivityController<SessionActivity> session;
    private HostConnection tvConn;

    /** The TV's connection: how it ended. */
    private static final class Watch implements HostConnection.Listener {
        volatile HostConnection.CloseInfo closed;

        @Override
        public void onClosed(HostConnection.CloseInfo info) { closed = info; }
    }

    @Before
    public void setUp() throws Exception {
        String host = System.getProperty("desklink.host", "");
        assumeTrue("only when asked: -Phost=<address:port>", !host.isEmpty());
        RemoteSession.offline = false;
        ctx = RuntimeEnvironment.getApplication();
        if (phone == null) {
            phone = pair(host, PHONE);
            tv = pair(host, TV);
        }
        new HostStore(ctx).put(phone.copy());
    }

    @After
    public void tearDown() throws Exception {
        if (session != null) {
            call(session.get(), "finishSession");
            pump(400);
        }
        if (tvConn != null) tvConn.disconnect();
    }

    @Test
    public void thePhoneAndTheTvTakeThePcFromEachOther() throws Exception {
        // The TV controls the PC; the phone is told who does, and that it can take it over
        Watch tv1 = new Watch();
        tvConn = HostConnection.connect(tv.copy(), TV, tv1, 5000);
        pump(500);
        open();
        waitFor(() -> state() == RemoteSession.State.FAILED, 10_000, "the PC to turn the phone away");
        assertEquals(ctx.getString(R.string.conn_busy_by, TV), text("overlayTitle"));
        assertEquals(ctx.getString(R.string.take_over), text("overlayPrimary"));
        assertNull("the TV keeps the PC", tv1.closed);

        // Take over: the phone gets the PC, and the TV is told who took it
        click("overlayPrimary");
        waitFor(() -> connection() != null, 10_000, "the phone's connection");
        waitFor(() -> tv1.closed != null, 5000, "the TV's session to end");
        assertEquals(Protocol.BYE_REPLACED, tv1.closed.byeReason);
        assertEquals(PHONE, tv1.closed.by);
        assertTrue("the phone has it", connection().hostInfo().can(Protocol.CAP_TAKEOVER));

        // The TV takes it back; the phone says who has it now
        Watch tv2 = new Watch();
        tvConn = HostConnection.connect(tv.copy(), TV, tv2, 5000, Protocol.AUTH_TAKEOVER);
        waitFor(() -> state() == RemoteSession.State.ENDED, 5000, "the phone's session to end");
        assertEquals(ctx.getString(R.string.conn_taken_over_by, TV), text("overlayTitle"));
        assertEquals(ctx.getString(R.string.take_over), text("overlayPrimary"));

        // ...and doesn't take it back by itself
        pump(4000);
        assertNull("the phone stays off the PC", connection());
        assertNull("the TV keeps the PC", tv2.closed);
        assertFalse(tvConn.isClosed());

        // Reconnecting without taking over is still turned away (the phone's own reconnects never take the PC)
        call(get(session.get(), "session"), "retryNow");
        waitFor(() -> state() == RemoteSession.State.FAILED, 10_000, "the PC to turn the phone away again");
        assertEquals(ctx.getString(R.string.conn_busy_by, TV), text("overlayTitle"));
        assertNull("the TV keeps the PC", tv2.closed);

        // Take over again
        click("overlayPrimary");
        waitFor(() -> connection() != null, 10_000, "the phone's connection");
        waitFor(() -> tv2.closed != null, 5000, "the TV's session to end");
        assertEquals(PHONE, tv2.closed.by);
        pump(2000);
        assertNotNull("the phone keeps it", connection());
    }

    @Test
    public void takenOverInTheBackgroundTheSessionIsOverAndNothingIsKeptAlive() throws Exception {
        new Prefs(ctx).setStayConnected(true);
        try {
            open();
            waitFor(() -> connection() != null, 10_000, "the phone's connection");
            pump(500);
            Application app = RuntimeEnvironment.getApplication();
            shadowOf(app).clearStartedServices();
            session.pause().stop(); // the phone locked, the session kept alive
            Intent kept = shadowOf(app).getNextStartedService();
            assertNotNull("the session is kept alive", kept);
            assertEquals(SessionService.ACTION_START, kept.getAction());

            Watch tv1 = new Watch();
            tvConn = HostConnection.connect(tv.copy(), TV, tv1, 5000, Protocol.AUTH_TAKEOVER);
            waitFor(() -> state() == RemoteSession.State.ENDED, 5000, "the phone's session to end");
            Intent let = shadowOf(app).getNextStartedService();
            assertNotNull("told to stop keeping it alive", let);
            assertEquals(SessionService.ACTION_STOP, let.getAction());
            pump(4000);
            assertEquals("no coming back by itself", RemoteSession.State.ENDED, state());
            assertNull("the TV keeps the PC", tv1.closed);

            session.start().resume(); // back in front: who has it, and Take over
            pump(300);
            assertEquals(ctx.getString(R.string.conn_taken_over_by, TV), text("overlayTitle"));
            assertEquals(ctx.getString(R.string.take_over), text("overlayPrimary"));
            click("overlayPrimary");
            waitFor(() -> connection() != null, 10_000, "the phone's connection");
            waitFor(() -> tv1.closed != null, 5000, "the TV's session to end");
            assertEquals(PHONE, tv1.closed.by);
        } finally {
            new Prefs(ctx).setStayConnected(false);
        }
    }

    // ------------------------------------------------------------------ helpers

    private static PairedHost pair(String host, String name) throws Exception {
        Connector.Target t = Connector.parse(host, 47810);
        SecureChannel ch = Connector.open(Collections.singletonList(t.host), t.port, null, 5000, 250);
        PairedHost p = Pairing.finishWithHostInfo(ch, Pairing.pair(ch, t.port, name, "Robolectric", null), name);
        p.addresses.clear(); // only the address asked for: the PC lists its others too
        p.addresses.add(t.host);
        p.lastAddress = t.host;
        return p;
    }

    private void open() {
        Intent i = new Intent(ctx, SessionActivity.class).putExtra(SessionActivity.EXTRA_HOST_ID, phone.hostId);
        session = Robolectric.buildActivity(SessionActivity.class, i).setup().windowFocusChanged(true);
    }

    private RemoteSession.State state() {
        try {
            RemoteSession s = get(session.get(), "session");
            return s == null ? null : s.state();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private HostConnection connection() {
        try {
            RemoteSession s = get(session.get(), "session");
            return s == null ? null : s.connection();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private String text(String field) throws Exception {
        TextView v = get(session.get(), field);
        return v.getText().toString();
    }

    private void click(String field) throws Exception {
        TextView v = get(session.get(), field);
        assertTrue(field + " is shown", v.isShown());
        v.performClick();
        pump(100);
    }

    private static long clockAt = System.nanoTime();

    /** Lets posted work run for a while, the app's clock moved on by the time that really passed. */
    private static void pump(long ms) throws InterruptedException {
        long until = System.currentTimeMillis() + ms;
        do {
            Thread.sleep(10);
            long passed = (System.nanoTime() - clockAt) / 1_000_000;
            clockAt += passed * 1_000_000;
            if (passed > 0) ShadowSystemClock.advanceBy(Duration.ofMillis(passed));
            shadowOf(Looper.getMainLooper()).idle();
        } while (System.currentTimeMillis() < until);
    }

    private static void waitFor(BooleanSupplier done, long ms, String what) throws InterruptedException {
        long until = System.currentTimeMillis() + ms;
        while (!done.getAsBoolean() && System.currentTimeMillis() < until) pump(50);
        assertTrue("waited " + ms + " ms for " + what, done.getAsBoolean());
    }

    @SuppressWarnings("unchecked")
    private static <T> T get(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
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
