# Build the APK using GitHub (no Android Studio required)

1. Extract this ZIP, then open the extracted folder.
2. Sign into GitHub and create a new **private** repository named xbox-robot-controller. Initialize it with a README.
3. In the new repository, choose Add file > Upload files. Drag all extracted project files/folders (including `.github`, `app`, `build.gradle`, `settings.gradle`, and `gradle.properties`) into the upload area. Commit the upload. The actual files must be at the repository root, not inside an extra enclosing folder. If the README conflicts, omit README.md. If `.github` was skipped, click Add file > Create new file, name it `.github/workflows/build-apk.yml`, and paste the contents of the extracted workflow file.
4. Open the Actions tab and select Build Android APK. Pushing the files triggers the build. If necessary, select Run workflow.
5. Open the successful run. Under Artifacts, download XboxRobotController-APK and unzip it to get `app-debug.apk`.
6. Transfer the APK to your Android phone and install it. Allow installing unknown apps for your file manager temporarily if Android asks. Only install the APK you built yourself.
7. Pair the Xbox controller and HC-06 in Android Bluetooth settings. Open the app, select HC-06 and connect. Test the displayed axis values with wheels safely lifted. Release every control, then press A to arm, B to stop.

The source and motor protocol are unchanged from the companion Arduino sketch. This ZIP contains an automated build workflow, not a compiled APK; actual compilation happens in your GitHub account. GitHub Actions availability and quota depend on your account and settings.
