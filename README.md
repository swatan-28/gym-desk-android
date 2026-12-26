# Gym Desk

Gym Desk is an offline Android app for a small gym front desk. It uses Kotlin, native XML views, Material Components, ViewBinding, RecyclerView, CardView, ConstraintLayout, SQLiteOpenHelper, and WorkManager. The application ID is `com.example.gymmanagement`. It supports Android 7.0 (API 24) and later. There is no backend, payment gateway, account recovery service, or Internet permission in the app.

## Install and run from Android Studio

1. Extract `GymManagementApp.zip` to a normal local folder. Keep the `GymManagementApp` directory intact.
2. In Android Studio choose **File > Open**, then select the extracted folder containing `settings.gradle.kts`.
3. Choose **File > Sync Project with Gradle Files**. The first sync needs an Internet connection to download the pinned Gradle wrapper and declared Maven dependencies. Use JDK 17 for Gradle (Settings > Build, Execution, Deployment > Build Tools > Gradle > Gradle JDK). In SDK Manager, install Android SDK Platform 35, Build-Tools 34.0.0, and Android SDK Platform-Tools if prompted. The project was built with AGP 8.7.3 and Gradle 8.9.
4. Connect your Android phone to your computer with a USB **data** cable. Unlock the phone. On Windows, install your phone manufacturer's USB driver if the device does not appear.
5. On the phone, open **Settings > About phone**, find **Build number**, and tap it seven times to enable Developer options. On some phones Build number is under **Software information**.
6. Open **Developer options**, then turn on **USB debugging**.
7. When the phone asks whether to allow USB debugging from this computer, check that it is your computer and tap **Allow**.
8. In the Android Studio toolbar, select the **app** run configuration and choose the connected phone in the device menu. `adb devices` should show its state as `device`, not `unauthorized`.
9. Click **Run**. Android Studio builds, installs, and opens Gym Desk.
10. To build a standalone debug APK, run `.\gradlew.bat :app:assembleDebug` from the project folder on Windows or `./gradlew :app:assembleDebug` on macOS/Linux. The result is `app/build/outputs/apk/debug/app-debug.apk`. For macOS/Linux, run `chmod +x gradlew` first if your unzip tool did not retain the execute bit.

You can also install the supplied debug APK over USB with `adb install app-debug.apk`. If another app with the same package is signed with a different key, Android will refuse to install it over that copy. Do not uninstall an existing app with important data before securing a compatible backup. The provided build is debug-signed and not intended for a Play Store release.

## First use

Create an owner account, then set the gym name and currency in **More > Settings**. The four default plans have no preset prices; edit them in **Membership Plans** before registering paying members. The membership fee can also be entered individually on member registration and renewal.

Use **Members** to add or archive members, and to see their full membership, payment, and attendance histories. Use **Attendance** to find a member or review the currently-inside list (including visits from earlier dates). Use **Payments** to record a full or partial payment against a specific membership and share or export the receipt. Use **More** for plans, dated expenses, trainer assignments, maintenance, reports, and settings.

## Records and backup

- Membership start and end dates are inclusive. A renewal appends after the last unexpired or scheduled term; otherwise it uses the selected date. Existing terms and their payment records are retained. The default expiry is the chosen start plus the duration in calendar months, minus one day; the form accepts a custom expiry.
- An active member can check in once at a time and can complete multiple visits on the same day. The Home count is distinct people who checked in today, not total visits.
- Amounts are stored as integer minor units. The app records payments as entered, does not verify UPI or bank transfers, and does not accept overpayments or hold advance credit. Pending fees include unpaid older terms, including for archived members. The currency cannot be changed after monetary amounts have been recorded.
- Reports calculate estimated profit as recorded payments minus expenses. They are local summaries, not audited accounts. Date filters apply to payments, expenses, and visits; roster and pending-fee figures are current snapshots.
- Reminders are optional Android notifications and may arrive later than scheduled. Sign out to stop reminders for the current session. No automated SMS or WhatsApp messages are sent.
- **Create Backup** writes an unencrypted JSON file through Android's file picker. Keep it somewhere private. **Restore Backup** is for an account with the same email and no operational records; it replaces its settings and membership plans only after confirmation and rolls back on validation failure. It restores photos and linked records while preserving receipt numbers. Credentials, login sessions, and reminder delivery logs are not copied. On a new device, create the owner account with that same email first. A lost password cannot be reset using the app alone.
- Clearing storage or uninstalling removes the local database. Archive members rather than deleting their histories. The SQLite file is sandboxed but is not separately encrypted.

## Project and verification

- `activities/` contains the account and front-desk Activities, UI/forms, and navigation. `database/` owns the schema and additive migration. `repositories/` enforces owner access, transactions, business queries, and backup validation. Models, exports, and reminders are in their own packages.
- `:app:testDebugUnitTest` runs JVM tests. `:app:lintDebug` generates an Android lint report. `:app:connectedDebugAndroidTest` runs the Android SQLite and UI suites using a connected emulator or dedicated test phone. Do not run instrumentation against live gym data.
- See `docs/VERIFICATION.md` in the ZIP for completed checks and coverage limits.
- The academic report was used for its offline architecture, account security, owner scoping, date-based validity, attendance integrity, and dashboard workflows. This is a new project, not an update to the report's existing Java prototype. The prototype source and a matching database were not supplied. Its trainee self-service accounts, join requests, manual fitness progress, and database import are not included; trainers and their assignments are managed by the owner in this build.
