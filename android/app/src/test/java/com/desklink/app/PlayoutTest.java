package com.desklink.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayDeque;

/**
 * The PC's sound through Playout, with a pretend PC (a frame of 1024 samples every 21.3 ms), a pretend network (which
 * can hold frames up), and a pretend output that starts and plays the way Android's mixer treats a streaming track.
 */
public class PlayoutTest {
    static final int RATE = 48000, FRAME = 1024, FB = 4; // 48 kHz stereo, 16 bits
    static final double FRAME_MS = FRAME * 1000.0 / RATE;
    static final int STEP_MS = 5;

    @Before
    public void setUp() {
        Playout.learnedMs = Playout.START_MS;
    }

    /** A streaming track as Android's mixer treats it. */
    static final class Track implements Playout.Out {
        final boolean android11; // it starts once it holds its buffer size (Android 12: its start threshold)
        final int round;         // the buffer size it takes, rounded up to this (as some outputs do)
        final int capacity = RATE * Playout.TRACK_MS / 1000;
        boolean neverPlays;      // an output that takes the sound and doesn't play it
        boolean keepsSize;       // an output that doesn't take a smaller buffer size (Robolectric's track)
        int bufferSize = capacity, threshold = capacity;
        long written, played, starved, everPlayed;
        boolean playing, ready, starving;
        int underruns;
        double carry;

        Track(boolean android11, int round) {
            this.android11 = android11;
            this.round = round;
        }

        long held() { return written - played; }

        @Override
        public int write(byte[] b, int off, int len) {
            long room = bufferSize - held();
            if (room <= 0) return 0;
            long f = Math.min(room, len / FB);
            written += f;
            return (int) (f * FB);
        }

        @Override
        public void play() {
            if (playing) return;
            playing = true;
            ready = false; // it fills up again first
        }

        @Override public void pause() { playing = false; }
        @Override public void flush() { written = played = 0; }

        @Override
        public int setBufferSize(int frames) {
            if (!keepsSize) bufferSize = Math.min(capacity, (frames + round - 1) / round * round);
            return bufferSize;
        }

        @Override public void setStartThreshold(int frames) { threshold = Math.min(frames, capacity); }
        @Override public long head() { return played; }
        @Override public int underruns() { return underruns; }

        /** The output takes ms of sound. */
        void run(int ms) {
            if (!playing) {
                starving = false;
                return;
            }
            if (!ready) {
                long need = android11 ? bufferSize : Math.min(threshold, bufferSize);
                if (neverPlays || held() < need) return;
                ready = true;
            }
            carry += RATE * ms / 1000.0;
            long want = (long) carry;
            carry -= want;
            long take = Math.min(want, held());
            played += take;
            everPlayed += take;
            if (take < want) {
                starved += want - take;
                if (!starving) underruns++;
                starving = true;
            } else {
                starving = false;
            }
        }
    }

    /** The PC, the network, the player and the output, 5 ms at a time. */
    final class Sim {
        Track track;
        final Playout p;
        final AudioPlayer.HeldUp heldUp = new AudioPlayer.HeldUp();
        final ArrayDeque<Double> inFlight = new ArrayDeque<>(); // when each frame on its way gets here
        long now;
        double nextFrameAt = 0;
        double pcClock = 1.0;         // the PC's clock against the output's: 1.02 is 2% faster
        boolean sound = true;         // the PC has sound to send
        long holdFrom = -1, holdTo = -1; // frames sent in this time come at its end, all at once
        long frames, firstFrameAt = -1, firstPlayedAt = -1, stuck, skipped, cuts, underruns;

        Sim(Track t) {
            track = t;
            p = new Playout(RATE, 2, !t.android11, 0);
        }

        void holdUp(long from, long to) {
            holdFrom = from;
            holdTo = to;
        }

        void run(long untilMs) {
            while (now < untilMs) {
                // the PC sends what it makes; the network takes 3 ms, or holds it up
                while (nextFrameAt <= now) {
                    if (sound) {
                        double at = nextFrameAt >= holdFrom && nextFrameAt < holdTo ? holdTo + 0.1 * inFlight.size()
                                : nextFrameAt + 3;
                        inFlight.addLast(at);
                    }
                    nextFrameAt += FRAME_MS / pcClock;
                }
                while (!inFlight.isEmpty() && inFlight.peekFirst() <= now) {
                    long at = (long) Math.floor(inFlight.pollFirst());
                    int late = heldUp.frame(at);
                    if (late > 0) p.late(late, now);
                    p.add(new byte[FRAME * FB], now);
                    frames++;
                    if (firstFrameAt < 0) firstFrameAt = now;
                }
                if (!p.hasOut() && p.pcmFrames() > 0) p.setOut(track);
                int r = p.step(now);
                if (r != Playout.OK) { // the player makes a new track
                    stuck++;
                    p.setOut(null);
                    Track t = new Track(track.android11, track.round);
                    t.keepsSize = track.keepsSize; // (the same output)
                    track = t;
                }
                long[] c = p.takeCounts();
                skipped += c[0];
                cuts += c[1];
                underruns += c[2];
                track.run(STEP_MS);
                if (firstPlayedAt < 0 && track.everPlayed > 0) firstPlayedAt = now;
                now += STEP_MS;
            }
        }

        /** How long the output had nothing to play while it played, ms. */
        long starvedMs() { return track.starved * 1000 / RATE; }

        /** Sound waiting to be heard: in the track and not in it yet, ms. */
        long waitingMs() { return (track.held() + p.pcmFrames()) * 1000 / RATE; }
    }

    // ------------------------------------------------------------------ starting

    private void startsAndPlaysOn(Track t) {
        Sim s = new Sim(t);
        s.run(3000);
        assertEquals("no new track", 0, s.stuck);
        assertTrue("plays", s.p.playing());
        long startedAfter = s.firstPlayedAt - s.firstFrameAt;
        assertTrue("starts once the target's there: " + startedAfter + " ms", startedAfter <= Playout.START_MS + 60);
        assertEquals("never runs out", 0, s.starvedMs());
        assertEquals("nothing skipped", 0, s.skipped);
        // every frame that came is heard or waiting
        assertEquals(s.frames * FRAME, t.written + s.p.pcmFrames());
        assertTrue("waits about the target: " + s.waitingMs(), s.waitingMs() >= Playout.START_MS - 25
                && s.waitingMs() <= Playout.START_MS + 80 + 25);
    }

    @Test
    public void startsOnAnAndroid11Output() {
        // the Motorola TV's: it starts once it holds its buffer size, which it rounds up
        startsAndPlaysOn(new Track(true, 1024));
    }

    @Test
    public void startsOnAnAndroid12Output() {
        startsAndPlaysOn(new Track(false, 1));
    }

    @Test
    public void startsOnAnAndroid11OutputThatKeepsItsBufferSize() {
        // it starts once it's full: the track's room
        Track t = new Track(true, 1);
        t.keepsSize = true;
        Sim s = new Sim(t);
        s.run(3000);
        assertEquals("no new track", 0, s.stuck);
        assertTrue("plays", s.p.playing());
        long startedAfter = s.firstPlayedAt - s.firstFrameAt;
        assertTrue("starts once its room is full: " + startedAfter + " ms", startedAfter <= Playout.TRACK_MS + 60);
        assertEquals("never runs out", 0, s.starvedMs());
        assertEquals("nothing skipped", 0, s.skipped);
        assertEquals(s.frames * FRAME, t.written + s.p.pcmFrames());
    }

    @Test
    public void startsOnAnAndroid12OutputThatKeepsItsBufferSize() {
        // its start threshold is set: it starts at the target as any other
        Track t = new Track(false, 1);
        t.keepsSize = true;
        startsAndPlaysOn(t);
    }

    @Test
    public void anOutputThatNeverPlaysGetsANewTrack() {
        Track t = new Track(true, 1);
        t.neverPlays = true;
        Sim s = new Sim(t);
        s.run(5000);
        assertEquals(1, s.stuck);
        assertTrue("the new one plays", s.p.playing() && s.track.everPlayed > 0);
    }

    // ------------------------------------------------------------------ held up on the way

    @Test
    public void aShortHoldUpDoesntCutIt() {
        Sim s = new Sim(new Track(true, 1024));
        s.run(1000);
        s.holdUp(1000, 1110);
        s.run(3000);
        assertEquals("never runs out", 0, s.starvedMs());
        assertEquals("nothing skipped", 0, s.skipped);
        assertEquals(0, s.cuts);
    }

    @Test
    public void aLongHoldUpCutsOnceThenTheSoundWaitsLongEnough() {
        Sim s = new Sim(new Track(false, 1));
        s.run(1000);
        s.holdUp(1000, 1400);
        s.run(4000);
        assertTrue("it ran out", s.starvedMs() > 0);
        assertEquals("once, because of the hold-up", 1, s.cuts);
        int target = s.p.targetMs();
        assertTrue("it waits longer now: " + target, target >= 400 + Playout.MARGIN_MS - 25);
        long starved = s.track.starved;
        s.holdUp(5000, 5400); // the same again
        s.run(9000);
        assertEquals("not again", starved, s.track.starved);
        assertEquals(1, s.cuts);
    }

    @Test
    public void aFasterPcClockIsSkippedNotPiledUp() {
        Sim s = new Sim(new Track(true, 1024));
        s.pcClock = 1.02;
        s.run(30_000);
        assertTrue("skipped some", s.skipped > 0);
        int target = s.p.targetMs();
        assertTrue("doesn't pile up: " + s.waitingMs(), s.waitingMs() <= target + Math.max(80, target / 2) + FRAME_MS + 5);
        assertEquals("never runs out", 0, s.starvedMs());
    }

    @Test
    public void afterACalmSpellTheSoundWaitsLessFromTheNextQuiet() {
        Sim s = new Sim(new Track(false, 1));
        s.run(500);
        s.holdUp(500, 900);
        s.run(2000);
        int learned = s.p.targetMs();
        assertTrue(learned > 400);
        s.run(2000 + Playout.CALM_MS + 1000); // three minutes with nothing late
        assertEquals("not while it plays", learned, s.p.targetMs());
        s.sound = false; // the PC goes quiet
        s.run(s.now + 2000);
        assertEquals(learned * 3 / 4, s.p.targetMs());
        s.sound = true; // and its next sound comes at its pace: not held up
        s.run(s.now + 2000);
        assertTrue("plays again", s.p.playing());
        assertEquals(learned * 3 / 4, s.p.targetMs());
    }

    // ------------------------------------------------------------------ telling held-up frames from a quiet PC

    @Test
    public void aQuietPcIsntAHoldUp() {
        AudioPlayer.HeldUp h = new AudioPlayer.HeldUp();
        double t = 0;
        for (int i = 0; i < 50; i++, t += FRAME_MS) assertEquals(0, h.frame((long) t));
        t += 2000; // quiet: then its sound comes at its pace
        for (int i = 0; i < 50; i++, t += FRAME_MS) assertEquals(0, h.frame((long) t));
    }

    @Test
    public void heldUpFramesComeAllAtOnce() {
        AudioPlayer.HeldUp h = new AudioPlayer.HeldUp();
        double t = 0;
        for (int i = 0; i < 50; i++, t += FRAME_MS) h.frame((long) t);
        long last = (long) (t - FRAME_MS);
        long back = last + 300;
        int said = 0;
        for (int i = 0; i < 14; i++) said = Math.max(said, h.frame(back + i / 4));
        assertEquals(300, said);
    }
}
