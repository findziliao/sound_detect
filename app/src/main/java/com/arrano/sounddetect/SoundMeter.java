package com.arrano.sounddetect;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;

final class SoundMeter implements AutoCloseable {
    interface Listener {
        void onLevel(double level, boolean clipped);
        void onError();
    }

    private final AudioRecord recorder;
    private final AWeighting weighting;
    private final double smoothing;
    private volatile boolean running = true;
    private double power;
    private final int sampleRate;

    SoundMeter(Context context, Listener listener) {
        recorder = openRecorder(context);
        sampleRate = recorder.getSampleRate();
        weighting = new AWeighting(sampleRate);
        smoothing = -Math.expm1(-1.0 / (0.125 * sampleRate));
        try {
            recorder.startRecording();
            if (recorder.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                throw new IllegalStateException("Microphone did not start");
            }
        } catch (RuntimeException error) {
            recorder.release();
            throw error;
        }
        new Thread(() -> read(listener), "SoundMeter").start();
    }

    private static AudioRecord openRecorder(Context context) {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new SecurityException("Microphone permission is required");
        }
        AudioManager manager = context.getSystemService(AudioManager.class);
        boolean raw = Build.VERSION.SDK_INT >= 24 && "true".equalsIgnoreCase(
                manager.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED));
        int[] sources = raw
                ? new int[]{MediaRecorder.AudioSource.UNPROCESSED, MediaRecorder.AudioSource.VOICE_RECOGNITION}
                : new int[]{MediaRecorder.AudioSource.VOICE_RECOGNITION};
        for (int source : sources) {
            for (int rate : new int[]{48000, 44100}) {
                int channel = AudioFormat.CHANNEL_IN_MONO;
                int encoding = AudioFormat.ENCODING_PCM_16BIT;
                int minimum = AudioRecord.getMinBufferSize(rate, channel, encoding);
                if (minimum <= 0) continue;
                AudioRecord candidate = new AudioRecord(source, rate, channel, encoding,
                        Math.max(minimum, rate / 5));
                if (candidate.getState() == AudioRecord.STATE_INITIALIZED) return candidate;
                candidate.release();
            }
        }
        throw new IllegalStateException("No supported microphone format");
    }

    private void read(Listener listener) {
        short[] samples = new short[sampleRate / 20];
        boolean clipped = false;
        int sinceUpdate = 0;
        int total = 0;
        try {
            while (running) {
                int count = recorder.read(samples, 0, samples.length);
                if (count <= 0) {
                    if (running) listener.onError();
                    return;
                }
                for (int i = 0; i < count; i++) {
                    clipped |= Math.abs((int) samples[i]) >= 32760;
                    double value = weighting.apply(samples[i] / 32768.0);
                    power += smoothing * (value * value - power);
                }
                sinceUpdate += count;
                total += count;
                if (sinceUpdate >= sampleRate / 10) {
                    if (total >= sampleRate / 2 && running) {
                        listener.onLevel(10 * Math.log10(Math.max(power, 1e-12)), clipped);
                    }
                    clipped = false;
                    sinceUpdate = 0;
                }
            }
        } catch (RuntimeException error) {
            if (running) listener.onError();
        } finally {
            synchronized (this) {
                running = false;
                recorder.release();
            }
        }
    }

    @Override
    public synchronized void close() {
        if (!running) return;
        running = false;
        try {
            recorder.stop();
        } catch (IllegalStateException ignored) {
            // The read loop releases the recorder even if the system has stopped it.
        }
    }
}
