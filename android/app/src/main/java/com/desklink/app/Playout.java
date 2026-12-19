package com.desklink.app;

import java.util.ArrayDeque;

/**
 * How AudioPlayer plays the PC's decoded sound (16-bit PCM) through a track. No Android in it, so it can be tried out
 * on a pretend track (PlayoutTest).
 * <p>
 * Sound waits a little before it plays (the target), so that frames held up on the way don't cut it. It starts at
 * START_MS, or what the last session learned. Held-up frames ({@link #late}) make the target grow to cover a hold-up
 * that long, up to MAX_MS. It comes down again only when the PC goes quiet (nothing to cut then) after CALM_MS with
 * nothing late. When the track has nothing left to play, it pauses and fills up to the target before it plays on: one
 * clean gap rather than sound in bits. With more than the target and its slack waiting (more came than played: the
 * PC's clock runs a little faster), the oldest of what isn't in the track yet is skipped, in one go.
 * <p>
 * A streaming AudioTrack starts only once it holds its start threshold, which before Android 12 is its buffer size. So
 * before each start the buffer size is set to the target and the track is filled that far; once it plays, its buffer
 * size goes up to all of its room. A track that doesn't take a smaller buffer size starts only once it's full: its
 * room is kept small (TRACK_MS) so that this comes soon, and what's waiting beyond it waits here. From Android 12 the
 * start threshold is set to what was written, whatever the buffer size.
 */
final class Playout {
    /** The track, as Playout uses it: an AudioTrack, or a pretend one. */
    interface Out {
        /** Non-blocking: the bytes it took, or less than 0 (ERROR_DEAD_OBJECT: the track is gone). */
        int write(byte[] b, int off, int len);
        void play();
        void pause();
        /** Drops what it holds (paused). */
        void flush();
        /** Returns the size it took. */
        int setBufferSize(int frames);
        /** Android 12 and later. */
        void setStartThreshold(int frames);
        /** Frames played, 32 bits unsigned. */
        long head();
        int underruns();
    }

    static final int ERROR_DEAD_OBJECT = -6; // AudioTrack.ERROR_DEAD_OBJECT
    /** How long sound waits before it plays, ms: at first, at least, at most. */
    static final int START_MS = 150, MIN_MS = 100, MAX_MS = 700;
    static final int MARGIN_MS = 60;        // waits this much longer than the longest hold-up seen
    static final int CAPACITY_MS = 1500;    // what waits at most, in the track and here: the target, its slack, a burst
    static final int TRACK_MS = 300;        // the track's own room (AudioPlayer.newTrack)
    static final long CALM_MS = 180_000;    // nothing late this long: the target may come down
    static final int STUCK_MS = 2000;       // play() and nothing played: a new track
    private static final int RAN_OUT_MS = 40; // empty this long: it ran out
    private static final int IDLE = 0, STARTING = 1, PLAYING = 2;

    /** What the last one learned: the next starts there (the same TV or phone, likely the same network). */
    static volatile int learnedMs = START_MS;

    /** What step() asks of the player. */
    static final int OK = 0, NEW_TRACK = 1, STUCK = 2;

    final int rate, frameBytes;
    private final boolean threshold;
    private Out out;
    private final ArrayDeque<byte[]> pcm = new ArrayDeque<>(); // decoded, not in the track yet
    private int pcmOff;      // bytes of pcm's first chunk in the track already
    private long pcmFrames;  // frames in pcm (without those)
    private int phase = IDLE;
    private long written;    // frames written to the track since it was last flushed
    private long headBase;   // its head then
    private int startSize, startFor = -1; // the buffer size set for the next start, and the target it was set for
    private long startedAt, emptySince, ranOutAt, lastLateAt;
    private int underrunsBase;
    private boolean dead;
    private volatile int targetMs = Math.max(MIN_MS, Math.min(MAX_MS, learnedMs));
    private volatile int waitingMs = -1;

    // since the player last took them (takeCounts)
    private long skipped;
    private int cuts, underruns;

    /** threshold: the track has a start threshold of its own (Android 12 and later). */
    Playout(int rate, int channels, boolean threshold, long now) {
        this.rate = rate;
        this.frameBytes = 2 * channels;
        this.threshold = threshold;
        lastLateAt = now;
    }

    /** A new track (or none): it starts out paused and empty. */
    void setOut(Out o) {
        out = o;
        phase = IDLE;
        written = 0;
        headBase = 0;
        startFor = -1;
        dead = false;
        waitingMs = -1;
    }

    boolean hasOut() { return out != null; }

    long pcmFrames() { return pcmFrames; }

    int targetMs() { return targetMs; }

    /** Sound waiting, ms; -1 while it isn't playing. */
    int waitingMs() { return waitingMs; }

    boolean playing() { return phase == PLAYING; }

    /** Decoded sound, to play after what came before it. */
    void add(byte[] chunk, long now) {
        pcm.addLast(chunk);
        pcmFrames += chunk.length / frameBytes;
        long cap = (long) rate * CAPACITY_MS / 1000;
        if (pcmFrames > cap) skipped += skipTo(target()); // an output that doesn't take it: the oldest goes
    }

    /** Frames were held up this long on the way: wait that long (and a little) before playing them. */
    void late(int ms, long now) {
        lastLateAt = now;
        if (ranOutAt != 0 && now - ranOutAt < 3000) { // it ran out because of them
            ranOutAt = 0;
            cuts++;
        }
        if (ms + MARGIN_MS > targetMs) setTarget(ms + MARGIN_MS);
    }

    private void setTarget(int ms) {
        ms = Math.max(MIN_MS, Math.min(MAX_MS, ms));
        targetMs = ms;
        learnedMs = ms;
    }

    private int target() { return (int) ((long) rate * targetMs / 1000); }

    /** Plays what's waiting; returns what the player has to do (OK, NEW_TRACK, STUCK). */
    int step(long now) {
        Out o = out;
        if (o == null) return OK;
        if (dead) return NEW_TRACK; // the output went (another one, HDMI switched...)
        long raw = o.head() & 0xFFFFFFFFL;
        if (raw < headBase) headBase = raw; // (a track that resets its head only once it plays again)
        long head = raw - headBase;
        long inTrack = Math.max(0, written - head);
        int target = target();
        int result = OK;
        switch (phase) {
            case IDLE: { // filling up to the target, paused
                if (inTrack + pcmFrames < target) break;
                if (startFor != target) { // the track starts once it holds its buffer size (Android 11 and before)
                    int size = o.setBufferSize(target);
                    startSize = threshold ? Math.min(size, target) : size; // (from Android 12: its start threshold)
                    startFor = target;
                }
                if (inTrack + pcmFrames < startSize) break;
                written += writeOut(o, inTrack, startSize);
                if (threshold) o.setStartThreshold((int) Math.max(1, Math.min(startSize, written)));
                o.play();
                phase = STARTING;
                startedAt = now;
                break;
            }
            case STARTING: // play() called; nothing played yet
                written += writeOut(o, inTrack, startSize);
                if (head > 0) {
                    phase = PLAYING;
                    o.setBufferSize((int) ((long) rate * CAPACITY_MS / 1000)); // room for the slack and a burst
                    underrunsBase = o.underruns();
                    emptySince = 0;
                } else if (now - startedAt > STUCK_MS) {
                    result = STUCK; // a new track; the sound waiting stays
                }
                break;
            default: { // PLAYING
                // (a track that didn't take the target as its buffer size started fuller: it waits no less than that)
                long base = Math.max(target, startSize);
                long high = base + Math.max((long) rate * 80 / 1000, base / 2);
                if (inTrack + pcmFrames > high && pcmFrames > 0) skipped += skipTo(Math.max(0, base - inTrack));
                written += writeOut(o, inTrack, high);
                inTrack = Math.max(0, written - head);
                int u = o.underruns();
                if (u != underrunsBase) {
                    underruns += Math.max(0, u - underrunsBase);
                    underrunsBase = u;
                }
                if (inTrack == 0 && pcmFrames == 0) { // it ran out: pauses, and fills up to the target again
                    if (emptySince == 0) {
                        emptySince = now;
                    } else if (now - emptySince >= RAN_OUT_MS) {
                        o.pause();
                        o.flush();
                        written = 0;
                        headBase = o.head() & 0xFFFFFFFFL;
                        phase = IDLE;
                        startFor = -1;
                        ranOutAt = now;
                        // the PC went quiet, and nothing came late for a while: the next sound waits less
                        if (now - lastLateAt > CALM_MS && targetMs > MIN_MS) {
                            setTarget(targetMs * 3 / 4);
                            lastLateAt = now;
                        }
                    }
                } else {
                    emptySince = 0;
                }
                break;
            }
        }
        waitingMs = phase == IDLE ? -1 : (int) ((Math.max(0, written - head) + pcmFrames) * 1000 / rate);
        return dead ? NEW_TRACK : result;
    }

    /** Frames skipped, times it ran out because frames were held up, and the track's underruns, since the last call. */
    long[] takeCounts() {
        long[] c = {skipped, cuts, underruns};
        skipped = 0;
        cuts = underruns = 0;
        return c;
    }

    void clear() {
        pcm.clear();
        pcmOff = 0;
        pcmFrames = 0;
    }

    /** Writes what's waiting into the track until it holds upTo frames (or takes no more); returns the frames written. */
    private long writeOut(Out o, long inTrack, long upTo) {
        long n = 0;
        while (!pcm.isEmpty() && inTrack + n < upTo) {
            byte[] b = pcm.peekFirst();
            int bytes = (int) Math.min((upTo - inTrack - n) * frameBytes, b.length - pcmOff);
            int w = o.write(b, pcmOff, bytes);
            if (w < 0) {
                if (w == ERROR_DEAD_OBJECT) dead = true;
                break;
            }
            w -= w % frameBytes;
            if (w == 0) break;
            pcmOff += w;
            n += w / frameBytes;
            pcmFrames -= w / frameBytes;
            if (pcmOff >= b.length) {
                pcm.pollFirst();
                pcmOff = 0;
            }
        }
        return n;
    }

    /** Skips the oldest sound not in the track yet, until keep frames of it are left; returns the frames skipped. */
    private long skipTo(long keep) {
        long n = 0;
        while (!pcm.isEmpty() && pcmFrames > keep) {
            byte[] b = pcm.pollFirst();
            long f = (b.length - pcmOff) / frameBytes;
            pcmOff = 0;
            pcmFrames -= f;
            n += f;
        }
        return n;
    }
}
