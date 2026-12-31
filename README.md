# TinyDictate

Voice typing for Android, like Wispr Flow but entirely on the phone. A microphone bubble appears next to any text
field, on top of your usual keyboard: tap, speak, tap. The app has no internet permission.

Speech recognition is [tinyasr](https://github.com/dkaraush/tinyasr), expected in `../tinyasr` (or `TINYASR_DIR`).

## Build and install (Android 13+)

    export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64      # Gradle 8 does not run on Java 25
    ./gradlew assembleDebug testDebugUnitTest                # needs the SDK in local.properties, Rust, NDK 28.2
    adb install -r app/build/outputs/apk/debug/app-debug.apk

`-Pabis=arm64-v8a` leaves out the emulator's library. Then open TinyDictate and follow steps 1 and 2. If the
Accessibility switch is greyed out (APK opened on the phone rather than installed with adb): App info → ⋮ → Allow
restricted settings.

## How it works

- `DictationService`: an accessibility service, for two things only: the bubble, and typing into the focused field
  (`flagInputMethodEditor`, Android 13). It cannot read the screen. Password fields are left alone.
- `Dictation`: one recording on its own thread: microphone → `Recognizer`. Stops when the text
  field or the keyboard goes away, or after 30 s without speech. With the screen off it goes on, and the text is typed
  after unlocking.
- `Recognizer`: English, Hindi and Hinglish, told apart sentence by sentence. The Hindi model hears everything; what it
  writes without Devanagari was English, and the English model does it again.
- `Text`: drops "um"/"uh", spaces the text from what is before the cursor.
- `cpp/engine.c`: JNI over tinyasr's C API. `native.sh` builds it and unpacks the models.

## Check recognition on a device, without the microphone

    ./gradlew installDebug installDebugAndroidTest
    adb push clips/*.wav /sdcard/Android/data/app.tinydictate/files/       # 16 kHz mono, 16 bit
    adb shell am instrument -w app.tinydictate.test/app.tinydictate.RecognizeFiles

This restarts the app, so Android turns the bubble off: switch TinyDictate off and on in Accessibility afterwards.
