# Xbox Robot Controller for Android

This native Android bridge reads an Xbox Bluetooth gamepad and sends controls to your paired HC-06 using classic Bluetooth serial (SPP). There are no external app dependencies.

## Build/install the Android app

The download is source code, **not a prebuilt APK**. Use Android Studio with Android SDK 35, JDK 17 and Gradle 8.9 (Android Gradle Plugin 8.7.3). If Android Studio asks for a Gradle distribution, select Gradle 8.9 or an installed compatible Gradle 8.9 distribution; a Gradle wrapper binary is not included. First synchronization requires Internet to download Gradle/Android plugins and SDK components.

1. Extract the ZIP and open the extracted `XboxRobotAndroid` folder in Android Studio (the folder containing `settings.gradle`).
2. Let Gradle sync; install Android SDK 35 if prompted. Use JDK 17 as the Gradle JDK.
3. Build > Build Bundle(s) / APK(s) > Build APK(s), or run directly on an Android phone connected with USB debugging enabled.
4. The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. Install that APK on your own phone.

## Arduino

Upload the accompanying `XboxRobotControl.ino` to your Arduino Uno. The existing TB6612FNG wiring is unchanged: STBY D4, PWM left D5, PWM right D6, AIN1 A1, AIN2 A2, BIN1 A3, BIN2 D13, and HC-06 hardware serial D0/D1 at 9600 baud. Disconnect the HC-06 TX/RX from D0/D1 while uploading, reconnect only after the upload with power off. Keep common ground and the existing HC-06 RX voltage-level protection. No pump, sensors or encoders are used.

## Connect and drive

1. In Android Settings > Bluetooth, pair the Xbox controller and HC-06. If the HC-06 requests a PIN, use its configured PIN (many use 1234 or 0000).
2. Open Xbox Robot Controller. Grant Nearby devices permission on Android 12 or newer.
3. Select HC-06 in the paired-device list, then tap Connect selected device.
4. Test with the drive wheels lifted off the floor. Move each stick and squeeze/release each trigger, confirming values on screen. LT and RT must return to 0; LX/RX must return near 0. If you see incorrect axes, do not arm.
5. With all controls released, press Xbox A once to arm. Press B or the app's STOP button to disarm. After stopping, release everything and press A again.

| Input | Action |
|---|---|
| LT | Proportional forward speed |
| RT | Proportional reverse speed |
| Left stick X | Curve left/right while driving; inside wheel slows |
| Right stick X | Proportional in-place spin; overrides trigger travel |
| Both triggers | Stop |
| A | Arm with all controls neutral |
| B | Emergency stop/disarm |

The right stick controls **rotation rate**, not a measured absolute heading. No sideways translation is possible with two ordinary wheels. Without encoders the Arduino cannot compensate automatically for wheel mismatch or guarantee a specific angle. The Arduino defaults to a 200/255 maximum drive PWM and 170/255 maximum rotation PWM; reduce these constants for initial testing. On serial command loss it disables motor outputs within approximately 350 ms and requires a neutral command before moving again. The app disarms when Android reports gamepad removal or when it leaves the foreground. Bluetooth/Android detection can be delayed, and disabled motor output does not mean an instantaneous physical stop. Test disconnect behavior safely, stay away from edges/people, keep the physical power switch within reach, and use only on a flat clear floor.

## Protocol

The app transmits ASCII lines at roughly 20 Hz, for example `J,150,0,-80,0` followed by newline. Order: LT, RT (0..255), LX, RX (-255..255). `S` followed by newline disarms and stops the Arduino. A malformed line cannot refresh its command-loss timer. Only the horizontal axes of the sticks are used.

## Limitations

This source has not been compiled with Android SDK or Arduino IDE or tested against your physical controller, HC-06 or chassis. The live input values should be checked before enabling motors. Some Xbox controller firmware/Android combinations may expose different axes. The app handles standard Android trigger axes (including BRAKE/GAS aliases), digital L2/R2 fallback and the common Z or RX right-stick X mapping.
