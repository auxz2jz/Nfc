# ZAK NFC Tools — native Android, v0.1.5

Standalone Java Android app (package com.zaksecurity.nfctools, min SDK 26, target SDK 35). The original GitHub Pages application is retained separately.

## Features

- Read the controller-reported hardware ID (UID), technology list and available NDEF metadata.
- Save NDEF messages with ordered records and Android-serialized bytes, and display payloads in hex.
- Local backups, SAF JSON export/import (including supported legacy web backups).
- Restore only to blank writable formatted tags; optional explicit formatting of compatible unformatted tags; read-back verification of standard writes.
- Compare two live scans or saved backups (hardware UID and NDEF bytes separately).
- Foreground read-only NFC Forum Type 4 HCE test card using a saved NDEF message or synthetic demo.
- Mock patrol check-ins and separate diagnostic JSON export.
- v0.1.2: optional foreground scan location (latitude, longitude, horizontal accuracy, fix time, provider, and signed fix-to-scan offset). Enabled by default, asks for Android location permission on first scan. When permission is denied or no current fix exists, NFC remains usable. A location fix must be within 10 seconds before or 8 seconds after detection; otherwise no coordinates are attached. Location is saved with manual backups and test checkpoint logs, shown in comparisons, and never written to the NFC tag or included in diagnostics. No background location permission. Older backups remain readable.

- v0.1.3 Tag Manager: read-only NTAG213/215/216 public chip metadata (reported model, capacity, accessible counter, counter flags, password state, configuration lock, modulation/mirror status, lock bits and capability container). A scan can itself affect the hardware counter; it is not a visit count. Chip metadata is optional in native backup JSON and comparisons. Other chips remain limited to supported Android NDEF operations.
- For personal test tags only: register a new blank writable NDEF tag, then edit text, HTTP/HTTPS website, email, telephone, SMS, geo and JSON records (add, replace, remove, write/readback verification with capacity and same-UID/content checks). Compatible unformatted new blank tags may be explicitly initialized, then re-scanned and registered. This is not a general raw memory writer.
- Supported NTAG21x personal-tag configuration: toggle hardware counter enablement, set/change/disable write-only password protection. Settings are available only on locally enrolled blank-origin tags with matching content and supported public configuration. Protected changes require the current password; the app does not recover passwords, guess passwords or store passwords. It does not change the hardware UID, recorded counter value, permanent lock bits, mirror, authentication attempt limits, or protected sectors. Operation results require a rescan; never treat a matching UID as proof of authentic hardware. Do not use production credentials. Test on spare tags first; loss of RF during a configuration change may leave a partial write.

- v0.1.4: Tag Manager always shows password enable/change/disable, counter enable/disable, registration, NDEF initialization, add/edit/remove/apply controls. Disabled controls show a specific reason, with chip/password/writable/registration state summarized at the top. Existing authorization checks remain unchanged. Manager scans add a capability-only diagnostic event (reported model, config availability, password/lock/counter state, writable flag, record count, capacity and availability reason codes); no actual UID, password, NDEF data, counter value or location coordinates are exported in diagnostics.

- v0.1.5: known-password verification on recognized, already password-protected personal NTAG213/215/216 tags with readable public configuration. No blank-tag registration requirement for verification. The user enters the existing 4-byte password (8 hexadecimal digits) twice and confirms ownership; one authentication attempt, no password storage or guessing. Incorrect passwords on chips with a limited attempt count may permanently block access; a prominent warning is displayed.
- Separate existing-personal-tag password change/disable operations require the current password, explicit ownership confirmation, matching saved scan backup, same scanned UID and unchanged public configuration. Changes are disallowed on permanent configuration locks, read/write protection, counter-password protection, or limited-attempt configurations. The operations change only the verified password or write-protection enforcement, not NDEF content, hardware UID, hardware lock bits, counter options or other flags. Verification does not register the tag or unlock a future NFC session. On each operation the existing known password is required. Password verification uses normal reader activations and may increment an enabled hardware counter.
- Diagnostics add reason codes for known password verification and changes, existence of a password attempt limit, counter password protection, mirror state, protection scope and read/write protection. No password bytes, actual tag IDs, payloads, coordinates, or actual counter values.

## Boundaries and validation

This tool is for owned and authorized tags/test readers only. No production credential authentication or protected sectors are copied. Android does not allow an app to select the hardware UID it broadcasts. The original UID is stored only as metadata; the emulated UID is controller-assigned. HCE presents an ISO-DEP Type 4 app, not a Type 2 NTAG215 clone. The application deactivates RF emulation when paused; the explicitly selected in-memory session resumes when the foreground activity returns. Stop or switching tabs ends the session. HCE is never stored as an active session on disk. Some readers won't accept HCE. Web import reconstructs logical NDEF records; it may normalize the wire encoding. Native NDEF serialization is not a raw chip-memory image.

The APK was compiled against the official Android API 35 platform and Build Tools 35.0.0 and signed with a private local test key. Signature and ZIP alignment verified. The pure Java protocol test covers application selection, capability file, exact payload reading, denied writes, out-of-range reads, malformed commands and deactivation. Version 0.1.1 adds lifecycle status synchronization and privacy-preserving reader command/payload coverage telemetry. All 14 protocol and 10 telemetry unit tests passed. The user verified that v0.1.0 launches and can reach its active state on a Samsung S22 Ultra; v0.1.1 and actual reader interoperability still need on-device testing. v0.1.2 adds 11 pure Java location-validation/selection tests; Android location provider behavior still needs physical-device validation.

v0.1.3 adds 21 pure Java NTAG version, counter and configuration-policy tests, in addition to the 35 prior tests. Android NFC transceive, actual chip settings and password write operations require physical-device testing.

v0.1.4 adds 59 pure Java availability assertions for visible/disabled states, including registration, protected/locked/unsupported chips, password actions and editor capacity. All 115 automated assertions/tests passed. The native UI and physical tag operations still require on-device confirmation.

v0.1.5 adds explicit existing-password policy tests. The Android password authentication and hardware changes must still be verified on actual personal test tags; no physical tag was available during automated testing.

## Build

Open the directory in Android Studio (AGP 8.7.3, compile SDK 35), then build a debug APK. Alternatively use the direct build script with API 35 platform and build-tools binaries, setting PLATFORM_JAR and BUILD_TOOLS; when javac is unavailable set ECJ_JAR to Eclipse compiler 3.38.0. Set KEYSTORE to the same private development signing keystore to install future versions as updates. Do not commit the signing keystore.

For physical verification: install on an NFC-enabled phone, read and save a test tag, export its backup, write onto a blank tag you own and compare it with the original; start the HCE demo and read with a second compatible Type 4 reader. Confirm original hardware UID differs from the new or emulated UID.

The native source is intentionally separate from the web app.
