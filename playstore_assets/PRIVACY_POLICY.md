# Privacy Policy — Photo & Document Utility

**App Name:** Photo & Document Utility  
**Package Name:** `com.shubham.photoresizer`  
**Version Covered:** `1.0.0` (Offline MVP)  
**Effective Date:** December 26, 2026  
**Last Updated:** December 26, 2026  
**Developer:** `shubhamkalamkar`  
**Contact Email:** `shubhamkalamkar0101@gmail.com`

---

## 1. Summary

**Photo & Document Utility** is built to be **offline-first and privacy-focused**. In version `1.0.0`:

- **100% on-device processing:** Every image compression, resize, format conversion, crop, rotate, flip, and preset check happens locally on your Android device.
- **No data collection or sharing:** We do not collect, store on servers, sell, or share any personal data, photos, documents, or usage analytics.
- **No internet permission:** The app does not declare the `INTERNET` permission and cannot transmit data over the network.
- **No accounts or logins:** You do not need to sign up or sign in to use any feature.
- **No ads or third-party tracking SDKs:** Version `1.0.0` contains no advertisements, analytics SDKs, crash-reporting SDKs, or advertising identifiers.

---

## 2. Data We Do NOT Collect

We do **not** collect or receive:
- Photos, images, documents, or copies of your processed files
- Names, email addresses, phone numbers, or account credentials
- Precise or approximate location data (or GPS/EXIF data uploaded off-device)
- Device identifiers, advertising IDs, or IP addresses
- Usage telemetry, behavioral analytics, or remote crash logs
- Contacts, call logs, SMS, microphone, or camera recordings

---

## 3. Permissions & How the App Accesses Files

Photo & Document Utility requests **no broad storage permissions** (it does **not** request `READ_EXTERNAL_STORAGE`, `WRITE_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, or `INTERNET`).

- **Android Photo Picker:** When you select an image to process or check against a preset, access is granted only to the specific image you pick for that session via the system Photo Picker.
- **Saving Outputs (MediaStore / Storage Access Framework):** When you choose to save a verified output, the app writes only to the destination you select—such as your device's `Pictures/PhotoUtility` folder via Android MediaStore (Android 10+) or a document/folder chosen through the system Storage Access Framework (SAF).
- **Sharing Outputs (`FileProvider`):** When you tap **Share**, the app temporarily exposes only the specific exported file inside its private `shared_exports/` cache folder to the Android Sharesheet and grants temporary read access strictly to the receiving app you choose.

---

## 4. What Is Stored Locally on Your Device

All app data remains strictly on your device:

1. **Temporary Processing Files (`cacheDir/processing_tmp/`):** Short-lived working copies created while compressing, resizing, converting, or editing an image. They are deleted when you cancel, discard, leave the result, or on app startup cleanup after an unexpected interruption.
2. **Temporary Shared Exports (`cacheDir/shared_exports/`):** Copies prepared for the Android Sharesheet. Expired share files older than 24 hours are automatically removed during cleanup.
3. **Processing History Metadata (`history_metadata.json`):** Stores lightweight metadata **only** (operation type, status, input/output display labels, byte sizes, pixel dimensions, output format, and timestamp), capped at the most recent 100 entries. It **never** stores image copies or full file paths. You can clear history anytime in the app.
4. **Interrupted-Job Recovery State (`active_job.json`):** Stores minimal local checkpoint state so the app can clean up orphaned temporary files if processing is interrupted.
5. **App Preferences (DataStore):** Stores your chosen theme (System/Light/Dark), dynamic color toggle, preferred language (English/Hindi/Marathi), default format, and KB calculation standard (1,000 vs. 1,024 bytes).

### Android Auto Backup & Device Transfer
- The app explicitly excludes `active_job.json*` and `history_metadata.json*` from Android cloud Auto Backup (`backup_rules.xml` and `data_extraction_rules.xml`), and excludes `active_job.json*` from device-to-device transfer.
- Only non-sensitive app preferences (such as theme, language, and unit settings) may be included in Android's standard OS backup if you have Android Backup enabled on your device.
- Uninstalling the app or clearing app storage permanently deletes all locally stored history, preferences, checkpoints, and temporary files. (Files you already saved to your Gallery or another folder remain under your control.)

---

## 5. Logs & Security

- The app uses redacted local logging that excludes image contents, full `content://` or `file://` URIs, absolute file paths, and sensitive document names.
- All outputs undergo local verification checks (file existence, non-zero size, header magic bytes, extension/MIME match, and decode integrity) before saving or sharing.
- No remote servers exist in version `1.0.0`, so there is no server-side data breach surface for your images.

---

## 6. Third-Party Services & Official Requirements Disclaimer

- Version `1.0.0` does not integrate third-party analytics, advertising, or cloud storage services.
- When you use **Share** or **Save to another location**, the receiving app or storage provider you select handles that file under its own privacy policy.
- Generic size templates included in the app are provided for convenience only. Photo & Document Utility is **not** affiliated with any government agency, examination board, or official portal.

---

## 7. Children's Privacy

Photo & Document Utility is a general-purpose utility app and does not knowingly collect personal information from children or any other users. Because version `1.0.0` collects no data and requires no network access or account, no personal information is transmitted to us.

---

## 8. Your Privacy Rights & Controls

Because all data stays locally on your device, you have direct control at all times:
- **Delete History:** Open **History** in the app and use the clear history option.
- **Delete Preferences & Cache:** Use Android **Settings → Apps → Photo & Document Utility → Storage → Clear data / Clear cache**, or uninstall the app.
- **Saved Outputs:** Delete saved images anytime using your device's Gallery or Files app.

---

## 9. Changes to This Privacy Policy

If a future version of Photo & Document Utility introduces features that change how data is processed (for example, optional ads, crash reporting, or network-enabled features), we will update this Privacy Policy, revise the **Last Updated** date above, and update the Google Play Data Safety disclosures **before** releasing that version.

---

## 10. Contact Us

If you have questions about this Privacy Policy or the app's privacy practices, contact:

- **Developer:** `shubhamkalamkar`
- **Email:** [shubhamkalamkar0101@gmail.com](mailto:shubhamkalamkar0101@gmail.com)
