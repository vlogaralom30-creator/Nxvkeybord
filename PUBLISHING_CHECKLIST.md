# Before you publish

## Must do
1. **Build and test on a real phone first** (this project was edited without a compiler): `./gradlew assembleDebug`, then test typing in
   Bangla / Avro / English, shift, long-press, voice typing, clipboard, backup/restore, password fields.
2. **Application id** is `com.nxvkeyboard.app` (app/build.gradle.kts). It can never change after the first Play upload – change it now if you want another.
3. **Signing:** create an upload keystore (`keytool -genkey -v -keystore my-upload-key.jks -alias upload -keyalg RSA -keysize 2048 -validity 10000`),
   keep it OUT of git, set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD`. Build the bundle with `./gradlew bundleRelease` (Play wants .aab).
4. **Privacy policy URL:** host `PRIVACY_POLICY.md` as a web page (GitHub Pages is fine), fill in date + email, paste the URL in Play Console.
5. **Release build test:** R8 is on. Install the release APK/AAB build and repeat the tests above; a crash only in release usually means a missing keep rule.
6. **Sticker licences:** confirm you may redistribute the images in `app/src/main/assets/stickers` (Samu, Cutie Cat, Cures, Rino, Ripu), otherwise delete them.

## Google Play policy risks (read before submitting)
- **Link downloader (TikTok / Facebook etc.)**: Play rejects apps that download content in violation of the source service's terms. Safest: remove the downloader before a Play release (it can stay in a sideloaded APK).
- **Media permissions** (`READ_MEDIA_AUDIO/VIDEO`): Play asks you to justify these. If you cannot, remove the in-keyboard media browser and the permissions.
- **RECORD_AUDIO**: needs a clear in-app disclosure and a Data-safety entry (voice is handled by the system speech service).
- **Keyboard apps** must fill the Data-safety form honestly: "text typed" is processed on-device only; nothing is sent to the developer.
- Do not use the "Ridmik" name or logo anywhere (store listing, screenshots, app text). User-visible mentions were renamed to "Classic" / "Probhat".
