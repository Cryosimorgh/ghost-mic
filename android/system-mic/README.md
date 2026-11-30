# Ghost Mic System — experimental legacy Android audio effect

An independent native capture preprocessor; it does not open AudioRecord or compete with the foreground app. The rootless app remains unchanged. This is a proof of concept for legacy HIDL/legacy effect loaders, **not a universal Android virtual microphone**. Modern AIDL-only audio HALs, OEM hardware/offloaded paths, unprocessed sources, calls and certain Bluetooth routes may bypass it. Do not install on a primary phone without a tested recovery path.

## Build and install (Magisk ARM64, Linux host)
1. Verify the device uses the legacy effects loader and has /vendor/etc/audio_effects.xml. Disable other audio modification modules, then reboot. Save the original configuration: `adb pull /vendor/etc/audio_effects.xml original.xml`.
2. Run `python3 package.py --xml original.xml --ndk /path/to/android-ndk --out GhostMicSystem.zip`. Use NDK r28 or newer. Run `python3 -m unittest test_package.py` and `cc -std=c11 test_dsp.c -lm -o test_dsp && ./test_dsp`.
3. Install the device-specific ZIP through Magisk Modules, then reboot. It overlays only vendor audio effects configuration and libraries, and checks the source XML hash before installation. No permissive SELinux or direct partition modifications. Keep the module disabled until ready.
4. Use the Ghost Mic app's System mode control or `adb shell su -c 'setprop persist.vendor.audio.ghostmic 1,1,6,80'`. Format: enabled, high-pass enabled, gain dB (-24 to +96), cutoff Hz (20–1000). Default or unreadable property = bypass. To bypass: `adb shell su -c 'setprop persist.vendor.audio.ghostmic 0,1,0,80'`. A property readback does not prove audio processing.
5. Open a separate recorder/VoIP app, leaving Ghost Mic local capture stopped. Check `adb shell dumpsys media.audio_flinger` for Ghost Mic System attached to the active capture session. Compare recordings with 0/+12 dB and 80/500 Hz, using a controlled tone. Verify no clipping, echo regressions, or capture failure. Reboot and test again. If unavailable or SELinux prevents access, do not loosen system policy blindly.
6. Disable or remove the module in Magisk and reboot to restore stock audio. If boot fails, use your root manager recovery procedure to disable ghostmic_system.

## Scope
PCM16/float, 8–192 kHz, up to 8 channels, per-session state. No audio file, socket or second mic capture. Controls use a single validated property, polled off the audio thread; no disk access or allocation in process(). Existing OEM effect entries are retained. Only mic, voice_communication and camcorder sources are targeted; voice_recognition and unprocessed are intentionally untouched. Initial DSP is smoothed gain, adjustable high-pass and sample peak ceiling, not full RNNoise or system spectrogram. Property access, effect attachment and ABI compatibility are hardware validation gates. No device support claimed until tested.

ABI references (Apache-2.0 AOSP):
- https://android.googlesource.com/platform/hardware/libhardware/+/android16-release/include_all/hardware/audio_effect.h
- https://android.googlesource.com/platform/system/media/+/refs/heads/main/audio/include/system/audio_effect.h
- https://source.android.com/docs/core/audio/implement-pre-processing

Clarifae was evaluated, but no license was found; no Clarifae source is included.
