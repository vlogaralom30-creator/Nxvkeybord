# NXV Keyboard – Fixes Applied (round 2, final)

**Note:** Gradle/Kotlin compiler was not available in the sandbox, so the project was NOT built or run.
Brace/paren balance of every edited file was checked. Please run `./gradlew assembleDebug` (or build in
Android Studio / GitHub Actions) and fix any tiny compile error first.

## Round 1 (already in previous zip)
SEC-01, SEC-03, SEC-04, SEC-05, SEC-06, SEC-07, SEC-08, SEC-09, BUG-01..08, BUG-10, BUG-11 (Avro lookup),
BUG-13 (apostrophes, NO_ENTER_ACTION), BUG-14, BUG-16, BUG-17 – see git history / earlier report.

## Round 2 (this zip)
| ID | What changed |
|---|---|
| Voice (BUG-18) | **Root cause:** manifest had no `<queries>` for `android.speech.RecognitionService`, so on Android 11+ speech recognition was reported "unavailable". Added. Also: "Grant Permission" button did nothing (callback was never wired) – now requests RECORD_AUDIO and starts listening; permission state is no longer cached forever; mic auto-restarts after silence/no-match/busy (up to 3 retries) and keeps listening for continuous dictation until the user stops it; recognizer is destroyed on fatal errors; silence timeouts raised so the mic doesn't cut off early |
| SEC-02 | **Supabase fully removed** (see round 3) – no backend, so the RLS/token problem no longer exists |
| BUG-09 | Backup now really includes clipboard items, text shortcuts and learned dictionary words; restore is idempotent (counts use max instead of sum, text logs de-duplicated, clipboard/dictionary upserted), tolerant of bad items, numeric settings clamped; clipboard restore no longer triggers cloud upload |
| BUG-12 | 94 duplicate Banglish dictionary keys resolved (e.g. `chador`→চাদর, `jan`→জান, `naa`→না); Banglish words `kisu`/`kis`/`uma` no longer auto-corrected into "kiss you 😘" etc. |
| BUG-15 | Destructive DB fallback only for old v1/v2 schemas and downgrades (v3+ must get real migrations) |
| HYG-02 | Unused Firebase App Check dependencies removed |
| HYG-04 | `*.jks` / `*.keystore` git-ignored; release build falls back to debug signing when no upload key is provided (so `assembleRelease` works) |
| HYG-05 | CI marks tag releases as pre-release (they contain the debug APK) |
| HYG-08 | README + in-app privacy text no longer claim "100% offline / zero logging / no internet permission" |

## Round 3 – Supabase / backend removed
Deleted: `data/cloud/*` (CloudSyncManager, CloudClipboardSyncWorker, Supabase client/API/models/config, UserManager), the login/sign-up `AuthScreen`, the account button + tile, the whole cloud-sync card in Backup screen, retrofit / converter-moshi / logging-interceptor dependencies. The app now has no account and no server; INTERNET is still needed only for voice typing (phone speech service) and the link downloader. Local JSON backup/restore stays.

## Still NOT done (need your decision)
- Backup as SAF file export + password encryption; fully transactional restore.
- BUG-18 media/sticker lifecycle (`MediaPlayer.prepare()` on main thread, audio focus, sticker MIME check).
- Product decisions: Avro `o` behaviour, autocorrect-on-space, downloader endpoints, sticker licences.
- HYG-03 (old okhttp / alpha security-crypto – upgrade carefully), HYG-06 (real tests).

## Packaging note
The uploaded project had no `app/src/main/assets/stickers/`, so the sticker packs would have been empty. The images from
`stickers Packs/` were copied there (folder names matched to what `StickerManager` expects: samu, cutie_cat, cures, rino, ripu).
Please confirm you have the licence to redistribute these sticker images before publishing the app.
