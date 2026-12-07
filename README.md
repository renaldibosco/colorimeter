# Colorimeter

![platform](https://img.shields.io/badge/platform-Android-3DDC84?style=flat-square&logo=android) ![language](https://img.shields.io/badge/language-Kotlin-7F52FF?style=flat-square&logo=kotlin) ![license](https://img.shields.io/badge/license-MIT-green?style=flat-square)

**[⬇ Latest build (Actions artifact)](https://github.com/renaldibosco/colorimeter/actions)**


Turns an Android phone into a working colorimeter. The camera is the detector.

A coloured solution absorbs light, and the more concentrated it is the less light
gets through. That is the Beer-Lambert law:

    A = -log10(I / I0)

and absorbance **A** rises in a straight line with concentration. The app averages
the pixel values inside a small square of the camera frame, treats that as the
transmitted intensity **I**, uses a blank for **I0**, and fits a calibration line
through standards of known concentration.

## What it does

- Live absorbance from the camera, averaged over thousands of pixels
- Blank, standards and least-squares calibration with R squared reported
- Reads unknown concentrations off the calibration line
- Picks the colour channel the dye actually absorbs (a yellow solution absorbs blue)
- Locks auto-exposure and auto-white-balance, so the camera cannot cancel the signal
- Saves the calibration between sessions
- Exports standards and readings as CSV

## How to use it

1. Put the phone and the sample in a closed box so outside light cannot change.
2. Turn the flash on and lock the exposure.
3. Hold the blank in the green square and press **Set blank**.
4. Hold each known standard in turn and press **Add standard**.
5. Hold the unknown and read the concentration.

Aim for R squared above 0.98. Below that the line is not straight enough to trust.

## Honest limits

This is a camera, not a monochromator. It measures broad red, green and blue bands,
not a single wavelength, so it is not a drop-in replacement for a laboratory
spectrophotometer. Results should be quoted as calibrated against your own standards,
and the calibration redone whenever the lighting or the box changes.

## Build

    ./gradlew assembleDebug

Or push to `main` and collect `colorimeter.apk` from the Actions artifacts.

---

**Author:** Paul Renaldi · B.Sc. Biotechnology, Arignar Anna College (Arts & Science), Krishnagiri · [GitHub](https://github.com/renaldibosco)  
**License:** MIT, see [LICENSE](LICENSE).
