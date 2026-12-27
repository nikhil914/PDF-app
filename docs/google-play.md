# Google Play: data safety

What the scanner adds to the data safety form of the Android app. Read Google's pages again before filling it in, because they change:

- [ML Kit's data disclosure](https://developers.google.com/ml-kit/android-data-disclosure), read on 26 December 2026. It says it was last modified on 14 May 2025.
- [ML Kit terms and privacy](https://developers.google.com/ml-kit/terms)
- [Google Play's data safety form](https://support.google.com/googleplay/android-developer/answer/10787469)

The disclosure covers ML Kit as a whole. It has no section on the document scanner and does not say whether the scanner counts as a "thin" feature, which sends a device identifier, or a "bundled" one, which sends only an identifier of the installation. Both belong to the same entry of the form.

## What to declare

| Entry in the form | Why | Collected | Shared | Purpose |
| --- | --- | --- | --- | --- |
| Device or other IDs | The identifier that comes with the usage figures | Yes | No | Analytics |
| App info and performance: Diagnostics | How long steps take, error codes, the phone's model and Android version, the version of the app | Yes | No | Analytics |
| App activity: App interactions | Events such as starting the scanner. Google lists them among the usage figures | Yes | No | Analytics |

- **Encrypted in transit:** Google says yes, over HTTPS.
- **Processed ephemerally:** no. Google does not say so.
- **Required or optional:** optional, because nothing is sent unless someone uses the scanner. This is a reading of the form, not something Google states.
- **Shared:** Google says that ML Kit does not pass these data on to others.
- **Photos and scans:** not declared. Google says that its scanner works on the pictures only on the device. The filters (Auto, Colour, Black and white, Grey, Faint text, Photo), brightness and contrast are the app's own and run on the device too. Play does not ask about data that never leave it.

Google also makes the app responsible for telling its users about these figures, so the privacy policy needs a sentence on them:

> Scanning on Android uses Google's ML Kit document scanner. Your scans are processed on your device. Google receives technical data about the scanner's use, such as your device model, the app version, an identifier, performance figures and error codes.

The AI questions are not covered here. They send text of a document to the service the user chose, and need entries of their own.
