package app.tinydictate;

import android.annotation.SuppressLint;
import android.content.res.AssetManager;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** One dictation: microphone to text, on its own thread, from start() until finish() or a long silence. */
final class Dictation extends Thread {
    interface Listener {
        void onListening();
        /** The words not final yet (replaces the last ones). */
        void onPartial(String text);
        /** Final text, a sentence or so at a time. */
        void onText(String text);
        /** Always the last call; error is null if all went well. */
        void onDone(String error);
    }

    private static final int RATE = 16000;
    private static final int SILENCE = 30 * RATE; // a forgotten microphone turns itself off

    // the loaded model stays for the next dictation (~100 MB); guarded by the class
    private static long models;
    private static String modelsOf;

    private final AssetManager assets;
    private final String lang, words;
    private final Listener listener;
    private volatile boolean stopped;
    private String heard = "";

    Dictation(AssetManager assets, String lang, String words, Listener listener) {
        super("dictation");
        this.assets = assets;
        this.lang = lang;
        this.words = words;
        this.listener = listener;
    }

    /** Asks it to finish; what was said so far is still typed. */
    void finish() {
        stopped = true;
    }

    static synchronized void unload() {
        if (models != 0) Engine.unload(models);
        models = 0;
        modelsOf = null;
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
        // 20 s of buffer: recording starts at once, and nothing said while the model loads is lost
        AudioRecord mic = new AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_FLOAT, 20 * RATE * 4);
        long session = 0;
        try {
            if (mic.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("the microphone is not available");
            mic.startRecording();
            listener.onListening();
            String model = lang.equals("hi") ? "hi-mr-ur.tzf" : "en-ru-uk.tzf";
            if (!model.equals(modelsOf)) {
                unload();
                models = Engine.load(assets, model);
                modelsOf = model;
            }
            session = Engine.start(models, lang, words);
            float[] pcm = new float[RATE / 10];
            int quiet = 0;
            while (!stopped && quiet < SILENCE) {
                int n = mic.read(pcm, 0, pcm.length, AudioRecord.READ_BLOCKING);
                if (n < 0) throw new IllegalStateException("the microphone stopped (" + n + ")");
                quiet = handle(Engine.push(session, pcm, n)) ? 0 : quiet + n;
            }
            mic.stop();
            for (int n; (n = mic.read(pcm, 0, pcm.length, AudioRecord.READ_NON_BLOCKING)) > 0; ) handle(Engine.push(session, pcm, n));
            handle(Engine.finish(session));
        } finally {
            if (session != 0) Engine.end(session);
            mic.release();
        }
    }

    /** Passes the events on; true if anything new was heard. */
    private boolean handle(String json) throws JSONException {
        JSONArray events = new JSONArray(json);
        boolean news = false;
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.getJSONObject(i);
            switch (e.getString("type")) {
                case "commit":
                    String text = Text.clean(join(e.getJSONArray("words")));
                    if (!text.isEmpty()) listener.onText(text);
                    news |= !text.isEmpty();
                    break;
                case "partial":
                    String partial = (join(e.getJSONArray("open")) + " " + join(e.getJSONArray("tail"))).trim();
                    news |= !partial.equals(heard);
                    heard = partial;
                    listener.onPartial(partial);
                    break;
                default:
            }
        }
        return news;
    }

    private static String join(JSONArray words) throws JSONException {
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < words.length(); i++) {
            JSONObject w = words.getJSONObject(i);
            if (s.length() > 0 && !w.optBoolean("join")) s.append(' ');
            s.append(w.getString("text"));
        }
        return s.toString();
    }
}
