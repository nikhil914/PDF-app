# Android release

"Build the Android release and the Google Play bundle instead" in the Build workflow makes two files and publishes nothing:

| Artifact | File | For |
| --- | --- | --- |
| `android-release-app` | `.apk` | Installing on a phone by hand |
| `android-release-bundle` | `.aab` | Uploading to Google Play |

To run it: Actions, Build, Run workflow, tick the box, Run workflow. The files are at the bottom of the finished run.

Until the upload key below is set, the app is signed with a temporary key that is thrown away, and the bundle is not signed at all. Such an app is only for trying it out. Every build has another key, so uninstall the last one first. Google Play takes neither file.

## The upload key

Once, on your own computer. Google Play ties the app to the key of the first upload.

1. Make the key. `keytool` comes with the JDK and asks for a password and a name. For the password of the key itself, press Enter or use the same one.

       keytool -genkeypair -v -keystore pdf-app-upload.jks -storetype PKCS12 -alias pdfapp -keyalg RSA -keysize 2048 -validity 10000

2. Turn it into text for GitHub. On macOS:

       base64 -i pdf-app-upload.jks | pbcopy

   In Windows PowerShell:

       [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\pdf-app-upload.jks")) | Set-Clipboard

   On Linux:

       base64 -w0 pdf-app-upload.jks

3. Add these in the repository under Settings, Secrets and variables, Actions, on the Secrets tab:

   | Secret | Value |
   | --- | --- |
   | `RELEASE_KEYSTORE_BASE64` | The text from step 2 |
   | `RELEASE_KEYSTORE_PASSWORD` | The password |
   | `RELEASE_KEY_ALIAS` | `pdfapp` |
   | `RELEASE_KEY_PASSWORD` | Only when the key has a password of its own |

4. Keep `pdf-app-upload.jks` and its password somewhere safe outside the repository.

The next build is signed with it. The log shows the owner and the fingerprint of the key.

## On your own computer

Add the key to `local.properties`, which Git leaves out. Use forward slashes in the path on Windows too:

    RELEASE_KEYSTORE_FILE=/path/to/pdf-app-upload.jks
    RELEASE_KEYSTORE_PASSWORD=...
    RELEASE_KEY_ALIAS=pdfapp

Then `./gradlew :androidApp:assembleRelease :androidApp:bundleRelease`. The files are in `androidApp/build/outputs`.

## Before each upload

- Raise `versionCode` in `androidApp/build.gradle.kts`. Google Play refuses a number it has seen. `versionName` is what people see.
- The application id, `io.github.nikhil914.pdfapp`, can never change after the first upload.
- [google-play.md](google-play.md) says what the scanner adds to the data safety form.

## Smaller code

Release builds leave out code that nothing seems to use. Classes that are found by name, by native code or by Google's scanner for example, have to be listed in `androidApp/proguard-rules.pro`, or the app closes when it gets there. Debug builds and the tests do not show this, so after adding a library try its part of the release build on a phone.
