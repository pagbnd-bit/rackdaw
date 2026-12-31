# RackDaw (working name)

Open source rack-style music studio for Android. GPL-3.0-or-later (see LICENSE).

## Build
Open this folder in Android Studio, accept the SDK/NDK/CMake installs, and run on a phone.
There is no `gradlew` script yet; run `gradle wrapper` once if you want command-line builds.

## Layout
- `cpp/rack.h`: clock, 14 slots, mixer, export
- `cpp/synth.h`, `cpp/drums.h`: the machines
- `cpp/effects.h`: delay, reverb, drive, filter, compressor, chorus
- `java/.../History.kt`: undo
- `cpp/effects.h`: delay, reverb, drive, filter, compressor, chorus
- `java/.../History.kt`: undo
- `cpp/engine.cpp`: Oboe and JNI
- `java/.../Song.kt`: song model, WAV import, project files
- `java/.../Ui.kt`: screens
