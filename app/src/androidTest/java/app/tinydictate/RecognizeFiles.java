package app.tinydictate;

import android.app.Instrumentation;
import android.os.Bundle;

import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.Arrays;

/** Prints what the app's recognizer makes of the .wav files in its files folder, and how long it took (see README). */
public class RecognizeFiles extends Instrumentation {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        start();
    }

    @Override public void onStart() {
        Bundle out = new Bundle();
        try {
            File[] files = getTargetContext().getExternalFilesDir(null).listFiles((d, n) -> n.endsWith(".wav"));
            Arrays.sort(files);
            for (File f : files) {
                ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(f.toPath())).order(ByteOrder.LITTLE_ENDIAN);
                b.position(44);
                float[] pcm = new float[b.remaining() / 2];
                for (int i = 0; i < pcm.length; i++) pcm[i] = b.getShort() / 32768f;
                StringBuilder text = new StringBuilder();
                long[] slowest = {0};
                long t = System.nanoTime(), opened;
                try (Recognizer r = new Recognizer(getTargetContext().getAssets(), "", new Recognizer.Listener() {
                    @Override public void onPartial(String s) {}
                    @Override public void onText(String s) { text.append(s).append(" | "); }
                })) {
                    opened = System.nanoTime();
                    for (int i = 0; i < pcm.length; i += 1600) {
                        long t1 = System.nanoTime();
                        r.push(Arrays.copyOfRange(pcm, i, Math.min(pcm.length, i + 1600)), Math.min(1600, pcm.length - i));
                        slowest[0] = Math.max(slowest[0], System.nanoTime() - t1);
                    }
                    long t2 = System.nanoTime();
                    r.finish();
                    long end = System.nanoTime();
                    Bundle line = new Bundle();
                    line.putString(REPORT_KEY_STREAMRESULT, String.format("%s\t%s\topen %d ms, %.1f s audio in %.2f s, slowest 100 ms: %d ms, stop: %d ms\n",
                            f.getName(), text, (opened - t) / 1000000, pcm.length / 16000f, (end - opened) / 1e9, slowest[0] / 1000000, (end - t2) / 1000000));
                    sendStatus(0, line);
                }
            }
        } catch (Exception e) {
            out.putString(REPORT_KEY_STREAMRESULT, "failed: " + e + "\n");
        }
        finish(0, out);
    }
}
