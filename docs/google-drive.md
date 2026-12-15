# Optional Google Drive backup

## Register a build

Use the same Google Cloud project for all builds that should see the same snapshots. A project change can make earlier app data inaccessible.

1. In [Google Cloud Console](https://console.cloud.google.com/apis/library/drive.googleapis.com), select the personal Unforget project and enable Google Drive API.
2. In [Google Auth Platform](https://console.cloud.google.com/auth/overview), configure branding, support contact and audience. For an external app in testing, add the Google accounts that will test it. Testing grants can expire after seven days. Configure production access before general distribution.
3. In **Data Access**, add only `https://www.googleapis.com/auth/drive.appdata`.
4. In [Clients](https://console.cloud.google.com/auth/clients), create an **Android** OAuth client using the application ID `io.github.bazzz01010101.unforget` and the release certificate SHA-1 fingerprint `94:78:85:20:4E:31:BF:B2:D0:72:6A:E0:28:88:E4:B9:2C:55:21:FA`. This was verified against the signed v0.1.24 APK. For local debug builds register the debug certificate separately with the same application ID.
5. Google Play services identifies the calling Android application by package and certificate. No server client secret, signing key or Google account password belongs in this repository.

## Verify on an Android device with Google Play services

- Open **Settings → Backup → Google Drive**. If the device is new, use **Restore from Drive** first to inspect available copies. Choose a snapshot and check the date and event count before replacing local data.
- Enable automatic backup and grant access. Check that the last saved time appears. Create a test reminder offline, reconnect and wait for Android to run the queued job. Check that a new snapshot appears in the restore list.
- On a separate test installation with the same account, restore a copy. Check active reminders, completed items, trash, retention periods and scheduled alarms. Do not use a device with unsaved data for this test.
- Revoke access to check reconnection. Turning off automatic backup cancels pending uploads and retains existing copies. Revoke Google authorization separately from your Google Account if desired.

## Storage model

This is snapshot backup. There is no two-way merge. Changes queue a network job with a one-minute delay. Android controls when the job runs. The job checks the Google account identifier before uploading. It obtains a temporary token from Play services and keeps that token in memory. The app stores the account identifier, installation identifier and job status locally, outside Android Auto Backup.

The [hidden application data folder](https://developers.google.com/workspace/drive/api/guides/appdata) contains JSON snapshots with the same event data as a manual export. Google Drive storage and account security apply. The app adds no separate encryption. Snapshot checksums are verified on upload and download. The latest five snapshots are kept per installation. A new installation does not prune snapshots from a previous installation. Android Auto Backup operates separately.
