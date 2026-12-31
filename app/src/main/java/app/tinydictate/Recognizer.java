package app.tinydictate;

import android.content.res.AssetManager;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Arrays;

/**
 * Speech to text in English, Hindi or both mixed, chosen sentence by sentence. The Hindi model listens to everything
 * (it knows English words too); a sentence it wrote in English is recognized again by the English model, which is
 * better at it. Use from one thread.
 */
final class Recognizer implements AutoCloseable {
    interface Listener {
        /** The words not final yet (replaces the last ones). */
        void onPartial(String text);
        /** Final text, a sentence or so at a time. */
        void onText(String text);
    }

    static final int RATE = 16000;
    private static final int TAIL = RATE / 10; // a word's last sound may be a little after its end time

    // loaded models stay for the next dictation (~100 MB each); the English one comes with the first English sentence
    private static long hindi, english;

    private final AssetManager assets;
    private final String words;
    private final Listener listener;
    private final long session;
    private float[] audio = new float[30 * RATE]; // what is not final yet
    private int length;
    private long start; // the sample audio[0] is, from the beginning
    private String partial = "";

    /** words: names and terms to listen for, as free text. */
    Recognizer(AssetManager assets, String words, Listener listener) {
        this.assets = assets;
        this.words = words;
        this.listener = listener;
        if (hindi == 0) hindi = Engine.load(assets, "hi-mr-ur.tzf");
        session = Engine.start(hindi, "hi", words);
    }

    static void unload() {
        if (hindi != 0) Engine.unload(hindi);
        if (english != 0) Engine.unload(english);
        hindi = english = 0;
    }

    @Override public void close() {
        Engine.end(session);
    }

    /** The next n samples (16 kHz mono). True if anything new was heard. */
    boolean push(float[] pcm, int n) throws JSONException {
        if (length + n > audio.length) audio = Arrays.copyOf(audio, Math.max(audio.length * 2, length + n));
        System.arraycopy(pcm, 0, audio, length, n);
        length += n;
        return handle(Engine.push(session, pcm, n));
    }

    /** The end: what was said so far becomes final. */
    void finish() throws JSONException {
        handle(Engine.finish(session));
        // The Hindi model can miss English altogether (it does on phone calls)
        String rest = inEnglish(length);
        if (!rest.isEmpty()) listener.onText(rest);
    }

    private boolean handle(String json) throws JSONException {
        JSONArray events = new JSONArray(json);
        boolean news = false;
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.getJSONObject(i);
            switch (e.getString("type")) {
                case "commit":
                    news |= sentence(e.getJSONArray("words"));
                    break;
                case "partial":
                    String now = (join(e.getJSONArray("open")) + " " + join(e.getJSONArray("tail"))).trim();
                    news |= !now.equals(partial);
                    partial = now;
                    listener.onPartial(now);
                    break;
                default:
            }
        }
        return news;
    }

    private boolean sentence(JSONArray said) throws JSONException {
        if (said.length() == 0) return false;
        int end = (int) (Math.round(said.getJSONObject(said.length() - 1).getDouble("end") * RATE) - start);
        end = Math.max(0, Math.min(length, end));
        String text = Text.clean(join(said));
        if (Text.isEnglish(text)) {
            String better = inEnglish(Math.min(length, end + TAIL));
            if (!better.isEmpty()) text = better;
        }
        System.arraycopy(audio, end, audio, 0, length - end);
        length -= end;
        start += end;
        if (!text.isEmpty()) listener.onText(text);
        return !text.isEmpty();
    }

    /** What the English model hears in the first n samples of the audio. */
    private String inEnglish(int n) throws JSONException {
        if (n < RATE / 4) return "";
        if (english == 0) english = Engine.load(assets, "en-ru-uk.tzf");
        JSONArray pieces = new JSONArray(Engine.transcribe(english, "en", words, audio, 0, n));
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < pieces.length(); i++) s.append(join(pieces.getJSONArray(i))).append(' ');
        return Text.clean(s.toString().trim());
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
