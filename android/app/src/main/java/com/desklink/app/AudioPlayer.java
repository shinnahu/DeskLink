package com.desklink.app;

import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import com.desklink.core.Messages;
import com.desklink.core.Protocol;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The PC's sound: AAC frames from the network (AUDIO_DATA), decoded by MediaCodec on a thread of its own and played
 * through an AudioTrack as media, so the volume keys set it. How long sound waits before it plays, and what happens
 * when frames come late, is Playout's. Frames held up on the way are told apart here ({@link #feed}): the PC sends one
 * every 21 ms; held-up ones come as a gap, then several at once. (A quiet PC sends nothing for a while too, but then
 * its sound comes at its pace.)
 */
final class AudioPlayer {
    private static final String TAG = "DeskLinkAudio";
    private static final int GAP_MS = 80;                     // none for this long is a gap
    private static final int BURST_FRAMES = 4, BURST_MS = 40; // then this many in this time: they were held up
    private static final int MAX_QUEUE = 64;                  // AAC frames (1.4 s) waiting for the decoder; older go

    private final Object lock = new Object();
    private final ArrayDeque<byte[]> queue = new ArrayDeque<>();
    private Messages.AudioFormat format; // a new one for the thread to take up
    private Thread thread;
    private volatile boolean running;

    // frames held up on the way (network thread, under lock)
    private final HeldUp heldUp = new HeldUp();
    private int heldUpMs;

    // what it's doing, for the stats line: frames from the PC, decoded
    private final AtomicLong got = new AtomicLong(), decoded = new AtomicLong();
    private volatile String what = "";
    private volatile Playout playout;
    private volatile String problem; // a failure to report once (takeProblem): it goes to the PC's log

    // the last minute, for the PC's log (under lock)
    private long reportAt, minuteFrames, minuteSkipped;
    private int minuteLate, minuteLongest, minuteCuts, minuteUnderruns, minuteRate;

    /** A new AUDIO_FORMAT (network thread): starts playing it, or starts over with it. */
    void start(Messages.AudioFormat f) {
        synchronized (lock) {
            format = f;
            queue.clear();
            got.set(0);
            decoded.set(0);
            heldUp.reset();
            what = "starting";
            if (thread == null) {
                running = true;
                thread = new Thread(this::loop, "dl-audio");
                thread.start();
            }
            lock.notifyAll();
        }
    }

    /** One AAC frame (network thread). */
    void feed(byte[] data, int off, int len) {
        byte[] b = Arrays.copyOfRange(data, off, off + len);
        long now = SystemClock.uptimeMillis();
        synchronized (lock) {
            if (thread == null) return;
            got.incrementAndGet();
            minuteFrames++;
            int ms = heldUp.frame(now);
            if (ms > 0) {
                heldUpMs = Math.max(heldUpMs, ms);
                minuteLate++;
                minuteLongest = Math.max(minuteLongest, ms);
            }
            while (queue.size() >= MAX_QUEUE) queue.pollFirst();
            queue.addLast(b);
            lock.notifyAll();
        }
    }

    /**
     * Tells frames held up on the way from a PC that went quiet: the PC sends a frame every 21 ms; held-up ones come
     * as a gap, then several at once. A quiet PC sends nothing for a while too, but then its sound comes at its pace.
     */
    static final class HeldUp {
        private long last, gapStart, resumeAt;
        private int resumed;

        /** A frame came at now (ms); returns how long the ones it came with were held up, once it's sure; else 0. */
        int frame(long now) {
            int ms = 0;
            if (last != 0 && now - last >= GAP_MS) {
                gapStart = last;
                resumeAt = now;
                resumed = 1;
            } else if (resumeAt != 0) {
                if (now - resumeAt > BURST_MS) resumeAt = 0;
                else if (++resumed == BURST_FRAMES) ms = (int) (resumeAt - gapStart);
            }
            last = now;
            return ms;
        }

        void reset() { last = resumeAt = 0; }
    }

    boolean started() { return thread != null; }

    /** One line for the stats: empty while it isn't playing anything. */
    String describe() {
        if (thread == null) return "";
        Playout p = playout;
        int w = p != null ? p.waitingMs() : -1;
        return String.format(Locale.US, "sound %s · got %d · decoded %d · %s", what, got.get(), decoded.get(),
                w < 0 ? "not playing" : w + " ms waiting" + " (target " + p.targetMs() + ")");
    }

    /** A failure to report, once, for the PC's log (main thread). */
    String takeProblem() {
        String p = problem;
        problem = null;
        return p;
    }

    /** Once a minute while the PC's sound comes: how it went, for the PC's log (main thread). Else null. */
    String takeReport() {
        long now = SystemClock.uptimeMillis();
        synchronized (lock) {
            if (reportAt == 0) reportAt = now;
            if (now - reportAt < 60_000) return null;
            reportAt = now;
            String r = null;
            if (minuteFrames > 0) {
                Playout p = playout;
                long skippedMs = minuteRate > 0 ? minuteSkipped * 1000 / minuteRate : 0;
                r = String.format(Locale.US, "Sound, last minute: %d frames; %d held up on the way (longest %d ms); "
                                + "ran out %d times because of it; %d ms skipped; %d underruns; waits %d ms",
                        minuteFrames, minuteLate, minuteLongest, minuteCuts, skippedMs, minuteUnderruns,
                        p != null ? p.targetMs() : Playout.learnedMs);
            }
            minuteFrames = minuteSkipped = 0;
            minuteLate = minuteLongest = minuteCuts = minuteUnderruns = 0;
            return r;
        }
    }

    /** Stops, and lets go of the decoder and the track (any thread). */
    void stop() {
        Thread t;
        synchronized (lock) {
            t = thread;
            thread = null;
            running = false;
            format = null;
            queue.clear();
            lock.notifyAll();
        }
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void loop() {
        try {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        } catch (RuntimeException ignored) {
            // some devices refuse it: it plays at the normal priority
        }
        MediaCodec codec = null;
        AudioTrack track = null;
        Playout p = null;
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        int rate = 0, channels = 0;
        long pts = 0; // the decoder's input times, 1024 samples apart
        long trackFailedAt = -10_000;
        boolean stuckSaid = false;
        try {
            while (running) {
                Messages.AudioFormat f;
                byte[] frame;
                int late;
                synchronized (lock) {
                    if (running && format == null && queue.isEmpty()) lock.wait(p != null && p.playing() ? 10 : 20);
                    if (!running) break;
                    f = format;
                    format = null;
                    frame = queue.pollFirst();
                    late = heldUpMs;
                    heldUpMs = 0;
                }
                long now = SystemClock.uptimeMillis();
                if (f != null) { // starts over with the new format
                    release(codec, track);
                    codec = null;
                    track = null;
                    p = null;
                    playout = null;
                    pts = 0;
                    if (f.codec == Protocol.AUDIO_CODEC_AAC_LC && f.sampleRate > 0 && f.channels > 0) {
                        rate = f.sampleRate;
                        channels = f.channels;
                        try {
                            codec = newDecoder(f);
                            what = String.format(Locale.US, "AAC %d Hz %d ch (%s)", rate, channels, codec.getName());
                        } catch (IOException | RuntimeException e) {
                            Log.w(TAG, "no AAC decoder", e);
                            what = "no AAC decoder";
                            problem = "Sound: this device's AAC decoder didn't start (" + e + ")";
                        }
                    } else {
                        what = "codec " + f.codec + " not played";
                    }
                }
                if (late > 0 && p != null) p.late(late, now);
                if (codec == null) continue; // frames without a usable format go
                if (frame != null) {
                    int in = codec.dequeueInputBuffer(10_000);
                    if (in >= 0) {
                        ByteBuffer b = codec.getInputBuffer(in);
                        if (b != null && b.capacity() >= frame.length) {
                            b.clear();
                            b.put(frame);
                            codec.queueInputBuffer(in, 0, frame.length, pts, 0);
                            pts += 1024L * 1_000_000 / rate;
                        } else {
                            codec.queueInputBuffer(in, 0, 0, pts, 0);
                        }
                    }
                }
                for (;;) { // what's decoded goes to the playout
                    int out = codec.dequeueOutputBuffer(info, 0);
                    if (out == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = codec.getOutputFormat();
                        rate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        release(null, track);
                        track = null;
                        p = null;
                        playout = null;
                        continue;
                    }
                    if (out < 0) break;
                    ByteBuffer ob = info.size > 0 ? codec.getOutputBuffer(out) : null;
                    if (ob != null && rate > 0 && channels > 0) {
                        decoded.incrementAndGet();
                        if (p == null) {
                            p = new Playout(rate, channels, Build.VERSION.SDK_INT >= 31, now);
                            playout = p;
                        }
                        byte[] chunk = new byte[info.size];
                        ob.clear();
                        ob.position(info.offset);
                        ob.limit(info.offset + info.size);
                        ob.get(chunk);
                        p.add(chunk, now);
                    }
                    codec.releaseOutputBuffer(out, false);
                }
                if (p == null) continue;
                if (track == null && p.pcmFrames() > 0 && now - trackFailedAt >= 1000) {
                    try {
                        track = newTrack(rate, channels);
                        p.setOut(new TrackOut(track));
                    } catch (RuntimeException e) {
                        Log.w(TAG, "no audio track", e);
                        trackFailedAt = now;
                        problem = "Sound: this device's audio output didn't take a track (" + e + ")";
                    }
                }
                int r = p.step(now);
                if (r != Playout.OK) { // the track is gone, or takes the sound but doesn't play it: a new one
                    if (r == Playout.STUCK && !stuckSaid) {
                        stuckSaid = true;
                        what += " · output not playing";
                        problem = "Sound: this device's audio output takes the sound but doesn't play it";
                    }
                    release(null, track);
                    track = null;
                    p.setOut(null);
                    trackFailedAt = now;
                }
                if (p.playing() && stuckSaid) {
                    stuckSaid = false;
                    what = what.replace(" · output not playing", "");
                }
                long[] c = p.takeCounts();
                if (c[0] != 0 || c[1] != 0 || c[2] != 0) {
                    synchronized (lock) {
                        minuteSkipped += c[0];
                        minuteCuts += (int) c[1];
                        minuteUnderruns += (int) c[2];
                    }
                }
                synchronized (lock) {
                    minuteRate = rate;
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (RuntimeException e) {
            Log.w(TAG, "sound stopped", e);
            what = "stopped";
            problem = "Sound stopped: " + e;
        } finally {
            release(codec, track);
        }
    }

    /** An AudioTrack as Playout uses it. */
    private static final class TrackOut implements Playout.Out {
        private final AudioTrack t;

        TrackOut(AudioTrack t) { this.t = t; }

        @Override public int write(byte[] b, int off, int len) { return t.write(b, off, len, AudioTrack.WRITE_NON_BLOCKING); }
        @Override public void play() { t.play(); }
        @Override public void pause() { t.pause(); }
        @Override public void flush() { t.flush(); }

        @Override
        public int setBufferSize(int frames) {
            try {
                int got = t.setBufferSizeInFrames(Math.max(1, frames));
                if (got > 0) return got;
            } catch (RuntimeException e) {
                Log.w(TAG, "buffer size not taken", e);
            }
            return t.getBufferSizeInFrames();
        }

        @Override
        public void setStartThreshold(int frames) {
            if (Build.VERSION.SDK_INT < 31) return;
            try {
                t.setStartThresholdInFrames(frames);
            } catch (RuntimeException e) {
                Log.w(TAG, "start threshold not taken", e);
            }
        }

        @Override public long head() { return t.getPlaybackHeadPosition(); }
        @Override public int underruns() { return t.getUnderrunCount(); }
    }

    private static MediaCodec newDecoder(Messages.AudioFormat f) throws IOException {
        MediaFormat mf = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, f.sampleRate, f.channels);
        mf.setByteBuffer("csd-0", ByteBuffer.wrap(f.config));
        mf.setInteger(MediaFormat.KEY_IS_ADTS, 0);
        MediaCodec c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_AUDIO_AAC);
        try {
            c.configure(mf, null, null, 0);
            c.start();
        } catch (RuntimeException e) {
            c.release();
            throw e;
        }
        return c;
    }

    private static AudioTrack newTrack(int rate, int channels) {
        int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int min = AudioTrack.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT);
        int bytes = Math.max(min, rate * channels * 2 * Playout.TRACK_MS / 1000);
        AudioTrack t = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(rate)
                        .setChannelMask(mask)
                        .build())
                .setBufferSizeInBytes(bytes) // (not "low latency": that may shrink it, and what doesn't fit is dropped)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        if (t.getState() != AudioTrack.STATE_INITIALIZED) {
            t.release();
            throw new IllegalStateException("track not initialized");
        }
        return t;
    }

    private static void release(MediaCodec codec, AudioTrack track) {
        if (codec != null) {
            try {
                codec.stop();
            } catch (RuntimeException ignored) {
                // already stopped or broken: it's released either way
            }
            codec.release();
        }
        if (track != null) {
            try {
                track.stop();
            } catch (RuntimeException ignored) {
                // never started
            }
            track.release();
        }
    }
}
