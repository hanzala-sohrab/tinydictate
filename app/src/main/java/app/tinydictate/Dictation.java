package app.tinydictate;

import android.annotation.SuppressLint;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import org.json.JSONException;

/** One dictation: microphone to text, on its own thread, from start() until finish() or a long silence. */
final class Dictation extends Thread {
    interface Listener extends Recognizer.Listener {
        void onListening();
        /** Always the last call; error is null if all went well. */
        void onDone(String error);
    }

    private static final int RATE = Recognizer.RATE;
    private static final int SILENCE = 30 * RATE; // a forgotten microphone turns itself off

    private final AssetManager assets;
    private final String words;
    private final Listener listener;
    private volatile boolean stopped;

    Dictation(AssetManager assets, String words, Listener listener) {
        super("dictation");
        this.assets = assets;
        this.words = words;
        this.listener = listener;
    }

    /** Asks it to finish; what was said so far is still typed. */
    void finish() {
        stopped = true;
    }

    /** Frees the models once no dictation is running. */
    static void unload() {
        synchronized (Dictation.class) {
            Recognizer.unload();
        }
    }

    @Override public void run() {
        String error = null;
        try {
            synchronized (Dictation.class) {
                record();
            }
        } catch (Exception | UnsatisfiedLinkError e) {
            Log.e("TinyDictate", "dictation", e);
            error = String.valueOf(e.getMessage());
        }
        listener.onDone(error);
    }

    @SuppressLint("MissingPermission") // DictationService checks it
    private void record() throws JSONException {
        // 20 s of buffer: recording starts at once, and nothing said while a model loads is lost
        AudioRecord mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT, 20 * RATE * 4);
        try {
            if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("the microphone is not available");
            mic.startRecording();
            listener.onListening();
            try (Recognizer r = new Recognizer(assets, words, listener)) {
                float[] pcm = new float[RATE / 10];
                int quiet = 0;
                while (!stopped && quiet < SILENCE) {
                    int n = mic.read(pcm, 0, pcm.length, AudioRecord.READ_BLOCKING);
                    if (n < 0) throw new IllegalStateException("the microphone stopped (" + n + ")");
                    quiet = r.push(pcm, n) ? 0 : quiet + n;
                }
                mic.stop();
                for (int n; (n = mic.read(pcm, 0, pcm.length, AudioRecord.READ_NON_BLOCKING)) > 0; ) r.push(pcm, n);
                r.finish();
            }
        } finally {
            mic.release();
        }
    }
}
