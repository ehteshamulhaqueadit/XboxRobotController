# Robot Touch Controller 2.0

A touch-only landscape Android controller for Arduino Uno, TB6612FNG and HC-06. No physical Xbox or other gamepad is required or used. The layout has two on-screen sticks, analog LT/RT touch sliders, and A/B controls. It continues to send the original `J,LT,RT,LX,RX\n` protocol and `S\n` stop command, so the steering-fixed Arduino sketch is compatible without any code changes. The optional low-latency Arduino sketch reduces the motor PWM ramp from about 240 ms to approximately 40 ms.

## Rebuild on your existing GitHub repository

Extract the ZIP over a cloned copy of your existing private repository. All files (including `.github/workflows/build-apk.yml`) are at the archive root. Commit and push; the GitHub Actions job installs the Android SDK and compiles the debug APK. Download `RobotTouchController-APK` from the successful workflow's Artifacts section, then extract and install `app-debug.apk`. A different debug signing key can require uninstalling the old version first. Pair the HC-06 with your phone. Disconnect the physical Xbox controller; it is no longer needed.

## Drive

1. Lift the robot's drive wheels for the first test. Keep the physical power switch within reach. Do not use near an edge or people; the old edge and obstacle sensors are no longer used.
2. Open the app in landscape, grant Nearby devices permission and select HC-06, then tap Connect.
3. Without touching sticks or triggers, tap A to arm. The app first sends neutral commands to the Arduino.
4. Drag LT or RT horizontally and hold for forward/reverse speed. Both triggers together stop. Left stick horizontal steers; its vertical axis also provides forward/reverse throttle if neither on-screen trigger is held. Right stick horizontal commands in-place spin and overrides drive. All analog touch controls return to zero on release. Touch multiple controls simultaneously with separate fingers.
5. Touch B or the toolbar STOP to disarm. Leaving the app or losing window focus also disarms. The Arduino link timeout remains active in the compatible firmware.

The phone writes only the newest control state, rate-limited to about 40 Hz on changes with 100 ms heartbeats when unchanged. The app rejects touch events that reach it over 200 ms late and disarms on cancellation/focus loss. The display uses a single coalesced Canvas repaint, not a full layout update per touch event. These design changes reduce avoidable software lag; actual Bluetooth and mechanical latency depends on your phone and robot. Test release and disconnect behavior with the wheels lifted before driving. This source has not been built or physically tested in the local environment.
