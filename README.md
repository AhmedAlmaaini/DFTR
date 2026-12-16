# DFTR

DFTR (from دفتر, "ledger") is a small Android app for recording everyday
spending, income and transfers. It works offline and stores everything in a
local SQLite database on the phone. Cloud sync and AI suggestions are optional
extras — nothing leaves the phone unless the user turns them on and signs in.

Built in Java with native views. Most screens are built in code; there are
only two XML layouts. No Kotlin, no Compose, no Room — plain Android + SQLite.

- Package: `om.dftr`
- minSdk 26, compile/target SDK 35
- English and Arabic (with RTL layout)

## What it does

- **Home** — budget ring for the current cycle, a "needs review" card for
  transactions that still need a category, recent transactions, spend by
  category.
- **Activity** — all transactions grouped by day, with All / Expenses /
  Income / Transfers filters.
- **Reports** — This cycle / This month / Last month / All time: spent,
  income, count, daily average, biggest expense and the category breakdown.
  Can be exported as a PDF and shared.
- **Add / edit** — expense, income or transfer, category, note and date.
  "Paste message" reads a bank SMS from the clipboard and fills the form.
- **Settings** — language, main currency, cycle start day, salary day and
  amount, monthly and per-category budgets, bank SMS reading, inbox scan,
  app lock (biometric or device credential), optional cloud sign-in/sync,
  AI suggestions with an on-device activity log, sample data, and data
  deletion.
- **Bank SMS** — if enabled, incoming bank alerts are parsed (amount,
  debit/credit, merchant, card last 4) and saved automatically. OTP and
  declined messages are ignored. The inbox can also be scanned once for
  older alerts.
- **Cloud sync (optional)** — Supabase Auth + PostgreSQL. Each user only
  sees their own rows. SMS bodies, card suffixes and SMS ids never leave
  the phone.
- **AI categories (optional)** — for expenses the app cannot categorise,
  the merchant name and direction can be sent to a Supabase Edge Function,
  which asks Gemini. Confident answers (75%+) are applied and saved as a
  merchant rule; weaker ones stay Pending for the user to check. The
  offline shop catalogue keeps working either way.

Amounts are stored as integer minor units (12.500 OMR = 12500), so there is
no floating-point rounding on money. Currencies with 3 decimals (OMR, KWD,
BHD, ...) are supported.

## Project layout

```
app/src/main/java/om/dftr/
  MainActivity.java       the four tabs, dialogs, app lock, SMS flow
  EditActivity.java       add / edit / paste / delete one transaction
  Db.java                 SQLiteOpenHelper: schema, queries, totals, settings
  Model.java              Txn / Category plain data holders
  Cats.java               built-in categories and display groups
  MerchantMap.java        shop-name catalogue used for auto-categorising
  AutoCategory.java       picks category/kind/status for a parsed alert
  SmsParser.java          reads a bank SMS into a transaction
  SmsReceiver.java        saves alerts as they arrive
  Inbox.java              one-time scan of older messages
  Money.java              parsing/formatting amounts, minor units
  Dates.java              cycle and period date maths
  Views.java / Rows.java  small view helpers and list rows
  RingView.java           the budget ring on Home
  ReportPdf.java          A4 PDF export of the Reports screen
  CloudClient.java        Supabase Auth/sync/AI REST client
  CloudSessionStore.java  Keystore-encrypted cloud tokens
  CloudAIWorker.java      background AI suggestions
  CloudSyncWorker.java    background sync
app/src/main/res/
  layout/                 activity_main.xml, activity_edit.xml
  values/, values-ar/     colours, theme, strings (EN/AR)
supabase/                 SQL migration + categorize-merchant Edge Function
```

## Build

Needs JDK 17 or 21 and Android SDK 35.

```bat
gradlew.bat assembleDebug
gradlew.bat assembleRelease
```

Outputs are in `app/build/outputs/apk/debug/` and `.../release/`.
The release build uses R8 and resource shrinking, and is signed with the
debug key so the APK can be installed straight away. Use a real keystore
before publishing.

One Windows gotcha: if the project sits under a path with Arabic characters,
the Gradle wrapper can fail to load its own jar. Build through an ASCII
junction instead:

```bat
mklink /J C:\Users\<you>\dftr-build "C:\path\to\DFTR"
```

(`android.overridePathCheck=true` is already set in `gradle.properties`.)

## Install

```bat
adb install -r app-release.apk
```

Then open DFTR. To import bank alerts, go to Settings → Read bank SMS and
grant the SMS permission. Cloud sync and AI stay off until they are enabled.
See [CLOUD_SETUP.md](CLOUD_SETUP.md) for the Supabase/Gemini setup.

## Notes

- The ledger starts empty. Settings → Load sample data adds demo rows if
  you want to see the screens populated.
- A transaction shows as *Pending* when the parser or categoriser was not
  sure about it. Opening it and saving confirms it.
- Deleting all data only clears this phone. The cloud copy has its own
  delete action in Settings.
- The local database is **not** encrypted yet — it relies on Android's app
  sandbox. Encrypting it (SQLCipher) is still on the TODO list, see `Db.java`.
- The Gemini API key lives only in the Supabase Function secrets, never in
  the app.
