# LudoSaathi

Android prototype for inspecting turn cues in the original yellow-seat match
recording. The debug app supports Android 11 and newer.

## Try the recording reader

Install the debug APK from the Android debug APK workflow. Open the app and
choose the original reference recording with the yellow player at the lower
left. Enter a time in seconds, then tap **Read match state**. Try 6, 9, 13
and 312 seconds for roll, select, wait and result states.

The recording is read on the device. The classifier uses two dice regions and
a result-screen template calibrated from designated frames of that recording.
It returns unclear when the nearest templates are too similar.

## Build

Use JDK 17, Gradle 8.9 and Android SDK Platform 35. Run
`gradle :app:assembleDebug` or open the project in Android Studio.

## Development status

The Android prototype reads saved recordings. Dice values, legal piece
selection, voice control and live input are pending. The Python turn reader
(`replay.py`) and score-based move selector (`strategy.py`) run independently.
