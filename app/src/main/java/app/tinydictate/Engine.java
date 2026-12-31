package app.tinydictate;

import android.content.res.AssetManager;

/** tinyasr (cpp/engine.c). Handles are native pointers; use each from one thread at a time. */
final class Engine {
    static {
        System.loadLibrary("tinydictate");
    }

    static native long load(AssetManager assets, String model);
    static native void unload(long models);

    /** words: names and terms to listen for, as free text. */
    static native long start(long models, String lang, String words);
    /** 16 kHz mono floats in, a JSON array of events out (see tinyasr.h). */
    static native String push(long session, float[] pcm, int n);
    static native String finish(long session);
    static native void end(long session);

    private Engine() {}
}
