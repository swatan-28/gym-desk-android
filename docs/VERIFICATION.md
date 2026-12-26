# Verification

## Build artifacts

The debug app and Android instrumentation APKs were built with Gradle 8.9, Android Gradle Plugin 8.7.3, JDK 17, and Android SDK Platform 35. The debug app APK passed `apksigner verify --verbose`. The manifest reports package `com.example.gymmanagement`, minimum API 24, and target API 35, with no Internet permission.

| Check | Result |
| --- | --- |
| `:app:assembleDebug` | Passed |
| `:app:assembleDebugAndroidTest` | Passed |
| `:app:testDebugUnitTest` | 5 passed, 0 failed |
| `:app:lintDebug` | 0 errors, 26 non-blocking warnings |
| ADB install, Android 15 / API 35 emulator | App APK and test APK installed successfully |
| Android SQLite repository suite | 6 passed before the registration layout-only change |
| Espresso, Android 15 / API 35 emulator at 320 x 640 | 1 passed on the delivered app build |

The JVM tests cover date boundaries, renewal dates, exact monetary arithmetic, invalid input, and password hashing. Android fixtures exercise owner isolation, membership history, attendance constraints, the payment ledger and receipts, expense reporting, backup/restore, and migration. The first UI run exposed a registration action below the usable viewport. The registration layout was changed to keep the actions visible below the scrollable fields. The final UI rerun registered an owner and visited all five tabs successfully at 320 x 640 pixels.

## Coverage limits

- No physical Android phone was connected. The install and Android tests do not certify OEM-specific behavior or the complete Android API range.
- The UI smoke test does not exhaust every form, notification timing, document-provider restore destination, or accessibility configuration. The repository tests exercise business rules independently of the UI. The migration fixture covers this project's own schema, not the report prototype.
- Lint warnings include newer dependency versions, English-only strings, and rendering recommendations. The project pins a compatible set rather than claiming to use the newest releases.

## Suggested acceptance check on your phone

1. Create a test owner and set the gym name, currency, and a nonzero Monthly plan price.
2. Add a member, record a partial payment, and verify the pending balance and receipt. Use the PDF and CSV exports with a destination on the phone.
3. Check the member in and out, then make a second visit. Renew the membership and verify both terms are in history.
4. Record an expense and check the report totals. Assign a trainer and log a maintenance event.
5. Back up the test records. Try restoring the file in the same populated account and verify the rejection. Restore it in an empty installation under the same owner email and compare the records and receipt number.
6. Force-stop and reopen the app to confirm session and record persistence. Log out and sign in again.
