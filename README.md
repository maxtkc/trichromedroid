# Trichrome

Android app that takes three images and builds one image from their channels:
red from the first, green from the second, blue from the third. The
Prokudin-Gorskii trick, on a phone.

Personal, sideload-only. No Play Store, no backwards compatibility (minSdk 33).

## Build

Needs JDK 17+ and an Android SDK. `local.properties` points at the SDK:

```
sdk.dir=/home/max/Android/Sdk
```

```sh
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

The APK is signed with the local debug key, which is all a sideload needs.

Unit tests cover the alignment search and channel composition:

```sh
./gradlew testDebugUnitTest
```

## Use

1. Pick an image for each of red, green and blue.
2. Leave "Auto-align channels" on unless it misbehaves.
3. Combine. The preview appears below.
4. Save to gallery (writes a PNG to `Pictures/Trichrome`) or Share.

Images are decoded at full resolution and EXIF rotation is applied. If the three
images differ in size, the output is cropped to the smallest common size.

## Layout

`Trichrome.kt` holds the pure logic (planes, pyramid, alignment search, row
composition) with no Android imports, so it is unit-testable on the JVM.
`MainActivity.kt` is the UI, image decoding and MediaStore export. The app module
has no runtime dependencies.

## Alignment

Translation only. The red and blue planes are each aligned against the green
plane by a coarse-to-fine search over an image pyramid, minimising mean-subtracted
SSD on a subsampled inner crop of the frame. Offsets found are shown under the
Combine button.

## Future work

- Rotation and scale alignment; currently only x/y translation is corrected.
- Feature-based registration (ORB/homography) for images that are not just
  shifted relative to each other.
- Manual per-channel offset nudging when the automatic search picks badly.
- Channel assignment other than image1/2/3 to R/G/B.
