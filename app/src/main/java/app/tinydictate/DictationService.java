package app.tinydictate;

import android.Manifest;
import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.InputMethod;
import android.annotation.SuppressLint;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.PixelFormat;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.SurroundingText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

/** The bubble: shown while a text field has the focus, types what {@link Dictation} hears into it. */
public class DictationService extends AccessibilityService implements Dictation.Listener {
    static final String PREFS = "settings";
    static volatile boolean running;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable hidePreview = () -> preview(null);
    private final Runnable leftField = this::stopDictation;
    private final BroadcastReceiver screenOff = new BroadcastReceiver() { // the field stays active behind the lock screen
        @Override public void onReceive(Context c, Intent i) {
            stopDictation();
        }
    };
    private final StringBuilder unplaced = new StringBuilder(); // said while no field could take it
    private SharedPreferences prefs;
    private WindowManager wm;
    private WindowManager.LayoutParams at;
    private View bubble, keyboardSensor;
    private ImageView mic;
    private TextView preview;
    private Dictation dictation;
    private boolean inField;
    private boolean keyboard; // is on the screen
    private boolean keyboardClosed; // since the dictation began (one can also begin without a keyboard)

    @Override protected void onServiceConnected() {
        if (bubble != null) return;
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        wm = getSystemService(WindowManager.class);
        bubble = LayoutInflater.from(this).inflate(R.layout.bubble, null);
        mic = bubble.findViewById(R.id.mic);
        preview = bubble.findViewById(R.id.preview);
        mic.setOnClickListener(v -> toggle());
        mic.setOnLongClickListener(v -> switchLanguage());
        mic.setOnTouchListener(new Drag());
        at = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        at.gravity = Gravity.TOP | Gravity.END;
        at.y = prefs.getInt("y", getResources().getDisplayMetrics().heightPixels / 3);
        bubble.setVisibility(View.GONE);
        wm.addView(bubble, at);
        watchKeyboard();
        registerReceiver(screenOff, new IntentFilter(Intent.ACTION_SCREEN_OFF));
        running = true;
        refresh();
    }

    /**
     * Android tells only windows behind the keyboard whether it is shown. The bubble must stay in front of it, so this
     * is a window of its own: invisible, untouchable, 1 px wide. (The other way, listing the windows on the screen,
     * needs the permission to read what is in them.)
     */
    private void watchKeyboard() {
        keyboardSensor = new View(this);
        keyboardSensor.setOnApplyWindowInsetsListener((v, insets) -> {
            boolean shown = insets.isVisible(WindowInsets.Type.ime());
            if (shown != keyboard) {
                keyboard = shown;
                keyboardClosed = !shown;
                refresh();
            }
            return insets;
        });
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(1, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM // with the one above: behind the keyboard
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.START;
        wm.addView(keyboardSensor, p);
    }

    @Override public void onDestroy() {
        running = false;
        if (dictation != null) dictation.finish();
        if (bubble != null) {
            unregisterReceiver(screenOff);
            wm.removeView(bubble);
            wm.removeView(keyboardSensor);
        }
        Dictation.unload();
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}

    @Override public void onInterrupt() {}

    @Override public InputMethod onCreateInputMethod() {
        return new InputMethod(this) {
            @Override public void onStartInput(EditorInfo field, boolean restarting) {
                super.onStartInput(field, restarting);
                inField = field.inputType != 0 && !Text.isPassword(field.inputType);
                refresh();
            }

            @Override public void onFinishInput() {
                super.onFinishInput();
                inField = false;
                refresh();
            }
        };
    }

    private void refresh() {
        main.removeCallbacks(leftField);
        if ((!inField || keyboardClosed) && dictation != null) main.postDelayed(leftField, 500); // not at once: the next field may follow
        if (bubble != null) bubble.setVisibility(inField || dictation != null ? View.VISIBLE : View.GONE);
    }

    private void toggle() {
        if (dictation != null) {
            dictation.finish();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast(getString(R.string.no_mic));
            return;
        }
        mic.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        look(true);
        preview(getString(R.string.starting));
        keyboardClosed = false;
        dictation = new Dictation(getAssets(), lang(), prefs.getString("words", ""), this);
        dictation.start();
    }

    private void stopDictation() {
        if (dictation != null) dictation.finish();
    }

    private String lang() {
        return prefs.getString("lang", "en");
    }

    private boolean switchLanguage() {
        if (dictation != null) return false;
        boolean hindi = !lang().equals("hi");
        prefs.edit().putString("lang", hindi ? "hi" : "en").apply();
        preview(getString(hindi ? R.string.hindi : R.string.english));
        main.postDelayed(hidePreview, 1500);
        return true;
    }

    private void look(boolean live) {
        mic.setBackgroundTintList(ColorStateList.valueOf(getColor(live ? R.color.live : R.color.idle)));
        mic.setContentDescription(getString(live ? R.string.stop : R.string.dictate));
    }

    private void preview(String s) {
        main.removeCallbacks(hidePreview);
        if (s != null) preview.setText(s.length() > 120 ? "…" + s.substring(s.length() - 120) : s);
        preview.setVisibility(s == null ? View.GONE : View.VISIBLE);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // Dictation.Listener, called on its thread

    @Override public void onListening() {
        main.post(() -> { if (dictation != null) preview(getString(R.string.listening)); });
    }

    @Override public void onPartial(String text) {
        main.post(() -> { if (dictation != null) preview(text.isEmpty() ? getString(R.string.listening) : text); });
    }

    @Override public void onText(String text) {
        main.post(() -> type(text));
    }

    @Override public void onDone(String error) {
        main.post(() -> {
            dictation = null;
            look(false);
            preview(null);
            refresh();
            if (unplaced.length() > 0) {
                getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("TinyDictate", unplaced));
                unplaced.setLength(0);
                toast(getString(R.string.copied));
            }
            if (error != null) toast(error);
        });
    }

    private void type(String text) {
        InputMethod im = getInputMethod();
        InputMethod.AccessibilityInputConnection field = inField && im != null ? im.getCurrentInputConnection() : null;
        if (field == null) {
            unplaced.append(Text.spaced(text, unplaced.length() == 0 ? 0 : unplaced.charAt(unplaced.length() - 1)));
            return;
        }
        SurroundingText around = field.getSurroundingText(1, 0, 0);
        int cursor = around == null ? 0 : Math.min(around.getSelectionStart(), around.getSelectionEnd());
        field.commitText(Text.spaced(text, cursor > 0 ? around.getText().charAt(cursor - 1) : 0), 1, null);
    }

    /** Moves the bubble up and down the edge; taps and long presses stay the view's own. */
    private class Drag implements View.OnTouchListener {
        private final int slop = ViewConfiguration.get(DictationService.this).getScaledTouchSlop();
        private float fingerY;
        private int startY;
        private boolean dragging;

        @SuppressLint("ClickableViewAccessibility") // clicks still go through performClick
        @Override public boolean onTouch(View v, MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    fingerY = e.getRawY();
                    startY = at.y;
                    dragging = false;
                    return false;
                case MotionEvent.ACTION_MOVE:
                    float dy = e.getRawY() - fingerY;
                    if (!dragging && Math.abs(dy) > slop) {
                        dragging = true;
                        v.cancelLongPress();
                        v.setPressed(false);
                    }
                    if (dragging) {
                        int max = getResources().getDisplayMetrics().heightPixels - bubble.getHeight();
                        at.y = Math.max(0, Math.min(max, startY + Math.round(dy)));
                        wm.updateViewLayout(bubble, at);
                    }
                    return dragging;
                default:
                    if (dragging) prefs.edit().putInt("y", at.y).apply();
                    return dragging;
            }
        }
    }
}
