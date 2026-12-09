# Play Upload Signing — Local Release Steps

Never commit upload keystores, passwords, or private keys to version control or share them in chat. Do not use the debug key (`debug.keystore`) for Google Play uploads, and never overwrite an existing registered upload key.

## 1. Confirm Package Ownership

- **Application ID:** `com.fastmobilecharge.testapp`
- **Current Version:** `1.5.0` (`versionCode = 21`)

If `com.fastmobilecharge.testapp` is already registered in Google Play Console, use its existing upload key (or complete Google Play's upload-key reset flow). For a first publication, generate a dedicated upload keystore in Android Studio (**Build > Generate Signed App Bundle or APK > Android App Bundle > Create new**) and enroll in **Play App Signing**. Keep the keystore outside the project directory with a secure offline backup.

## 2. Automated Environment-Variable Signing (Gradle Release Build)

Without a complete existing keystore/password configuration, release builds are explicitly unsigned and cannot be uploaded. `app/build.gradle.kts` reads release signing credentials from environment variables (available to local builds and CI):

- `KEYSTORE_PATH` — Path to your upload keystore (defaults to `${rootDir}/my-upload-key.jks` if unset)
- `STORE_PASSWORD` — Keystore password
- `KEY_PASSWORD` — Key password
- `KEY_ALIAS` — Existing key alias (defaults to `upload`)

Provide those environment variables in your private local terminal or CI secrets before running:

```powershell
.\gradlew.bat :app:bundleRelease
```

## 3. Manual Post-Build Signing with `jarsigner` (Optional)

If you build an unsigned Android App Bundle locally and prefer interactive password prompts:

```bash
jarsigner -keystore /path/to/your-upload-key.jks \
  -signedjar FastMobileChargeMonitor-v1.5.0-upload.aab \
  app/build/outputs/bundle/release/app-release.aab \
  upload

jarsigner -verify -verbose -certs FastMobileChargeMonitor-v1.5.0-upload.aab
keytool -printcert -jarfile FastMobileChargeMonitor-v1.5.0-upload.aab
```

Let `jarsigner` prompt interactively for the keystore and key passwords rather than passing `-storepass` or `-keypass` on the command line.

## 4. Debug vs. Release Installs

Debug builds use a supplied project `debug.keystore`, or the standard Android debug key when absent, for local testing only. Because Play-distributed APKs are signed with the Play App Signing key, upgrading directly over a debug install is blocked by Android; export your JSON battery history backup from **Settings → Export JSON** before uninstalling a debug build to install a Play release build.

## Public privacy webpage

Set `$env:PRIVACY_POLICY_URL = 'https://your-real-domain/privacy'` before the final Gradle build. This is a public URL, not a secret. `.env.example` documents variables but Gradle does not automatically read `.env` files. Verify Settings → Permissions & Privacy → Privacy policy opens the final policy. A missing URL is allowed for local QA but blocks store readiness.

## First-release key prepared locally

After the publisher confirmed there was no existing key, a dedicated RSA 3072-bit upload key (alias `upload`) was created under `%USERPROFILE%/.android/devicepulse-upload/devicepulse-upload.p12`. Its random password is stored in `upload-password.clixml`, encrypted with Windows current-user protection. The directory is restricted to the current user and SYSTEM. Neither file belongs in Git.

On this Windows account, build using:

```powershell
.\release-preparation\build-signed.ps1 -PrivacyPolicyUrl 'https://your-published-policy/privacy.html'
```

Keep a secure backup of the keystore and recoverable password in your password manager before relying on this key. The encrypted XML is tied to this Windows account and is not a portable password backup. Use Play App Signing for the first upload; Google manages the distribution signing key separately. Never paste the password/private key into chat. If you later supply an existing registered key, use that key instead.
