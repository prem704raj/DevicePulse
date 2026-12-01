# Secure Play upload signing — local owner steps

No production signing configuration or authorized upload key was found. The release bundle is unsigned by design. This is not a Play-ready signed bundle. Never send keystore passwords, private keys or PINs through chat or paste them as command-line arguments, environment variables, Gradle files or version control. Do not use the debug key for Play. Do not overwrite an existing upload key.

## First determine ownership

If com.devicepulse.app already exists in Play Console, use its registered upload key (or complete Google's official upload-key reset workflow). If this is a first publication, choose a new dedicated upload key in Android Studio (Build > Generate Signed Bundle / APK > Android App Bundle > Create new). Save the key outside the source project, secure a backup, choose your own passwords and alias, and enroll in Play App Signing. Do not create a key over an existing file. Keep the private key on the owner's machine.

## Sign the already-built bundle without rebuilding

The Java JDK jarsigner can sign an Android App Bundle. In a private local PowerShell terminal, run:

    Set-Location 'C:\Users\prem7\Downloads\Latin'
    $key = Read-Host 'Full path of your authorized upload keystore'
    $alias = Read-Host 'Upload key alias'
    $inputBundle = 'DevicePulse-v0.8.0-unsigned.aab'
    $outputBundle = 'DevicePulse-v0.8.0-upload.aab'
    if (!(Test-Path -LiteralPath $key)) { throw 'Keystore not found' }
    if (!(Test-Path -LiteralPath $inputBundle)) { throw 'Unsigned candidate not found' }
    if (Test-Path -LiteralPath $outputBundle) { throw 'Output already exists; do not overwrite' }
    jarsigner -keystore $key -signedjar $outputBundle $inputBundle $alias
    if ($LASTEXITCODE -ne 0) { throw 'Signing failed; do not upload' }
    jarsigner -verify -verbose -certs $outputBundle
    if ($LASTEXITCODE -ne 0) { throw 'Signature verification failed' }
    keytool -printcert -jarfile $outputBundle
    Get-FileHash $outputBundle

Let jarsigner prompt for keystore/key passwords interactively; type them only in your own local terminal. Do not use -storepass or -keypass in command line. The upload certificate fingerprint is public and can be compared to the registered upload certificate in Play Console. A self-signed upload certificate warning is normal for Android signing, not a substitute for verifying the correct certificate and cryptographic signature. Check that all bundle entries are signed. Run bundletool validate again on the signed output using the versioned validation instructions or Android Studio's bundle analyzer. The output path is C:\Users\prem7\Downloads\Latin\DevicePulse-v0.8.0-upload.aab (only after successful signing). The unsigned candidate and debug APK remain intact.

The locally generated test universal APK is signed with the debug key for emulator verification only. Play App Signing will generate distribution APKs with the Play app-signing key. A Play-installed build signed differently cannot update the debug APK in place; users may need to uninstall first (which removes local Room history and encrypted vault). Preserve diagnostic exports before switching; password vault intentionally is not exportable. Do not delete existing installations automatically.
