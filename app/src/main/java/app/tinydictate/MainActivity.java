package app.tinydictate;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.RadioGroup;

/** Setup and settings. The dictation itself is in {@link DictationService}. */
public class MainActivity extends Activity {
    private SharedPreferences prefs;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.main);
        prefs = getSharedPreferences(DictationService.PREFS, MODE_PRIVATE);
        findViewById(R.id.allow_mic).setOnClickListener(v -> askMic());
        findViewById(R.id.allow_service).setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        ((RadioGroup) findViewById(R.id.lang)).setOnCheckedChangeListener(
                (g, id) -> prefs.edit().putString("lang", id == R.id.hi ? "hi" : "en").apply());
    }

    private void askMic() {
        // after two refusals Android no longer shows the question: only the app's settings page can allow it
        if (prefs.getBoolean("asked", false) && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        } else {
            requestPermissions(new String[] {Manifest.permission.RECORD_AUDIO}, 1);
        }
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (results.length > 0) prefs.edit().putBoolean("asked", true).apply();
        refresh();
    }

    @Override protected void onResume() {
        super.onResume();
        ((RadioGroup) findViewById(R.id.lang)).check(prefs.getString("lang", "en").equals("hi") ? R.id.hi : R.id.en);
        this.<EditText>findViewById(R.id.words).setText(prefs.getString("words", ""));
        refresh();
    }

    @Override protected void onPause() {
        super.onPause();
        prefs.edit().putString("words", this.<EditText>findViewById(R.id.words).getText().toString().trim()).apply();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        if (focused) refresh(); // the service connects a moment after its switch is turned on
    }

    private void refresh() {
        boolean mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        Button m = findViewById(R.id.allow_mic), s = findViewById(R.id.allow_service);
        m.setText(mic ? R.string.mic_ok : R.string.mic);
        m.setEnabled(!mic);
        s.setText(DictationService.running ? R.string.service_ok : R.string.service);
        findViewById(R.id.restricted).setVisibility(DictationService.running ? View.GONE : View.VISIBLE);
    }
}
