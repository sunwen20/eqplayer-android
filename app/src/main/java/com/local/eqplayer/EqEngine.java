package com.local.eqplayer;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

public class EqEngine {

    private static final String TAG = "EqEngine";
    public static final int BANDS = 10;
    public static final float[] FREQS = {62f, 115f, 250f, 450f, 630f, 1250f, 2700f, 5300f, 7500f, 13000f};

    public interface Listener {
        void onTick(int posMs, int durMs);
        void onFinished();
        void onError(String msg);
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final float[] gainsDb = new float[BANDS];
    private volatile float preGain = 1f;

    private final float[][] b = new float[BANDS][3];
    private final float[][] a = new float[BANDS][3];
    private final float[][] x1 = new float[BANDS][2];
    private final float[][] x2 = new float[BANDS][2];
    private final float[][] y1 = new float[BANDS][2];
    private final float[][] y2 = new float[BANDS][2];

    private volatile boolean running;
    private volatile boolean stopRequested;
    private volatile boolean playing;
    private volatile AudioTrack track;
    private Thread thread;
    private volatile int sampleRate = 44100;
    private volatile int durationMs;
    private volatile int lastPosMs;
    private int basePosMs;
    private volatile Listener listener;
    private Uri currentUri;

    public EqEngine(Context context) {
        this.ctx = context.getApplicationContext();
        recalcCoefficients(44100);
    }

    public boolean isPlaying() {
        return playing;
    }

    public int getDurationMs() {
        return durationMs;
    }

    public int getPositionMs() {
        return lastPosMs;
    }

    public float[] getGains() {
        float[] copy = new float[BANDS];
        System.arraycopy(gainsDb, 0, copy, 0, BANDS);
        return copy;
    }

    public void setGain(int band, float db) {
        if (band < 0 || band >= BANDS) {
            return;
        }
        gainsDb[band] = db;
        recalcCoefficients(sampleRate);
    }

    public void setGains(float[] values) {
        if (values == null) {
            return;
        }
        for (int i = 0; i < BANDS && i < values.length; i++) {
            gainsDb[i] = values[i];
        }
        recalcCoefficients(sampleRate);
    }

    public void setPreGainDb(float db) {
        preGain = (float) Math.pow(10.0, db / 20.0);
    }

    private synchronized void recalcCoefficients(int sr) {
        sampleRate = sr;
        for (int i = 0; i < BANDS; i++) {
            double f = FREQS[i];
            if (f >= sr * 0.45) {
                b[i][0] = 1f; b[i][1] = 0f; b[i][2] = 0f;
                a[i][0] = 1f; a[i][1] = 0f; a[i][2] = 0f;
                continue;
            }
            double amp = Math.pow(10.0, gainsDb[i] / 40.0);
            double w0 = 2.0 * Math.PI * f / sr;
            double cw = Math.cos(w0);
            double sw = Math.sin(w0);
            double alpha = sw / 2.0;
            double b0 = 1.0 + alpha * amp;
            double b1 = -2.0 * cw;
            double b2 = 1.0 - alpha * amp;
            double a0 = 1.0 + alpha / amp;
            double a1 = -2.0 * cw;
            double a2 = 1.0 - alpha / amp;
            b[i][0] = (float) (b0 / a0);
            b[i][1] = (float) (b1 / a0);
            b[i][2] = (float) (b2 / a0);
            a[i][0] = 1f;
            a[i][1] = (float) (a1 / a0);
            a[i][2] = (float) (a2 / a0);
        }
    }

    public void play(Uri uri, int startMs, Listener l) {
        stop();
        currentUri = uri;
        basePosMs = Math.max(0, startMs);
        lastPosMs = basePosMs;
        listener = l;
        stopRequested = false;
        running = true;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                decodeLoop();
            }
        }, "eq-decode");
        thread.start();
    }

    public void pause() {
        AudioTrack t = track;
        if (t != null) {
            try {
                t.pause();
            } catch (Exception ignored) {
            }
        }
        playing = false;
    }

    public void resume() {
        AudioTrack t = track;
        if (t != null) {
            try {
                t.play();
                playing = true;
            } catch (Exception ignored) {
            }
        }
    }

    public void stop() {
        stopRequested = true;
        running = false;
        playing = false;
        AudioTrack t = track;
        track = null;
        if (t != null) {
            try {
                t.pause();
                t.flush();
                t.stop();
                t.release();
            } catch (Exception ignored) {
            }
        }
        Thread th = thread;
        thread = null;
        if (th != null && th != Thread.currentThread()) {
            try {
                th.join(500);
            } catch (InterruptedException ignored) {
            }
        }
        listener = null;
    }

    private void decodeLoop() {
        MediaExtractor extractor = null;
        MediaCodec codec = null;
        try {
            extractor = new MediaExtractor();
            extractor.setDataSource(ctx, currentUri, null);

            int trackIndex = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIndex = i;
                    format = f;
                    break;
                }
            }
            if (trackIndex < 0 || format == null) {
                fail("这个文件里没有音频轨");
                return;
            }
            extractor.selectTrack(trackIndex);

            String mime = format.getString(MediaFormat.KEY_MIME);
            int sr = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int inChannels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            recalcCoefficients(sr);
            if (format.containsKey(MediaFormat.KEY_DURATION)) {
                durationMs = (int) (format.getLong(MediaFormat.KEY_DURATION) / 1000L);
            } else {
                durationMs = 0;
            }
            if (basePosMs > 0) {
                extractor.seekTo(basePosMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC);
            }

            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            short[] pcm = null;
            int outChannels = 0;

            while (running) {
                int inIndex = codec.dequeueInputBuffer(10000);
                if (inIndex >= 0) {
                    ByteBuffer inBuf = codec.getInputBuffer(inIndex);
                    int size = extractor.readSampleData(inBuf, 0);
                    if (size < 0) {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                    } else {
                        codec.queueInputBuffer(inIndex, 0, size, extractor.getSampleTime(), 0);
                        extractor.advance();
                    }
                }

                int outIndex = codec.dequeueOutputBuffer(info, 10000);
                if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    MediaFormat of = codec.getOutputFormat();
                    outChannels = of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                            ? of.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : inChannels;
                    ensureTrack(sr, outChannels);
                } else if (outIndex >= 0) {
                    if (info.size > 0) {
                        if (track == null) {
                            outChannels = outChannels > 0 ? outChannels : inChannels;
                            ensureTrack(sr, outChannels);
                        }
                        ByteBuffer outBuf = codec.getOutputBuffer(outIndex);
                        if (outBuf != null) {
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            ShortBuffer sb = outBuf.order(ByteOrder.nativeOrder()).asShortBuffer();
                            int count = sb.remaining();
                            if (pcm == null || pcm.length < count) {
                                pcm = new short[count];
                            }
                            sb.get(pcm, 0, count);
                            process(pcm, count, outChannels);
                            AudioTrack at = track;
                            if (at != null && running) {
                                at.write(pcm, 0, count);
                            }
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false);
                    if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        break;
                    }
                }

                AudioTrack at = track;
                if (at != null) {
                    long head = at.getPlaybackHeadPosition() & 0xffffffffL;
                    int pos = basePosMs + (int) (head * 1000L / Math.max(1, sr));
                    if (pos != lastPosMs) {
                        lastPosMs = pos;
                        postTick(pos, durationMs);
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "decode failed", e);
            if (!stopRequested) {
                fail("播放失败：" + e.getClass().getSimpleName());
            }
        } finally {
            try {
                if (codec != null) {
                    codec.stop();
                    codec.release();
                }
            } catch (Exception ignored) {
            }
            try {
                if (extractor != null) {
                    extractor.release();
                }
            } catch (Exception ignored) {
            }
            AudioTrack at = track;
            track = null;
            if (at != null) {
                try {
                    at.stop();
                    at.release();
                } catch (Exception ignored) {
                }
            }
            playing = false;
            if (!stopRequested) {
                final Listener l = listener;
                if (l != null) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            l.onFinished();
                        }
                    });
                }
            }
        }
    }

    private void ensureTrack(int sr, int channels) {
        if (channels < 1) {
            channels = 2;
        }
        AudioTrack old = track;
        if (old != null) {
            track = null;
            try {
                old.pause();
                old.flush();
                old.stop();
                old.release();
            } catch (Exception ignored) {
            }
        }
        int mask = channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int minBuf = AudioTrack.getMinBufferSize(sr, mask, AudioFormat.ENCODING_PCM_16BIT);
        if (minBuf < 0) {
            minBuf = 16384;
        }
        AudioTrack at = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build())
                .setAudioFormat(new AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sr)
                        .setChannelMask(mask)
                        .build())
                .setBufferSizeInBytes(Math.max(minBuf * 2, 16384))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build();
        at.play();
        track = at;
        playing = true;
    }

    private void process(short[] pcm, int count, int channels) {
        if (channels < 1) {
            channels = 1;
        }
        if (channels > 2) {
            channels = 2;
        }
        float pg = preGain;
        for (int n = 0; n + channels <= count; n += channels) {
            for (int ch = 0; ch < channels; ch++) {
                float x = pcm[n + ch] / 32768f;
                for (int k = 0; k < BANDS; k++) {
                    float y = b[k][0] * x + b[k][1] * x1[k][ch] + b[k][2] * x2[k][ch]
                            - a[k][1] * y1[k][ch] - a[k][2] * y2[k][ch];
                    x2[k][ch] = x1[k][ch];
                    x1[k][ch] = x;
                    y2[k][ch] = y1[k][ch];
                    y1[k][ch] = y;
                    x = y;
                }
                x *= pg;
                if (x > 1f) {
                    x = 1f;
                } else if (x < -1f) {
                    x = -1f;
                }
                pcm[n + ch] = (short) (x * 32767f);
            }
        }
    }

    private void postTick(final int pos, final int dur) {
        final Listener l = listener;
        if (l == null) {
            return;
        }
        main.post(new Runnable() {
            @Override
            public void run() {
                if (listener == l) {
                    l.onTick(pos, dur);
                }
            }
        });
    }

    private void fail(final String msg) {
        final Listener l = listener;
        if (l != null) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    l.onError(msg);
                }
            });
        }
    }
}
