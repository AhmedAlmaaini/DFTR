# DFTR cloud AI setup

The Android app keeps its SQLite ledger on the phone and can sync an encrypted-in-transit copy to a Supabase project. AI is optional and is called only for uncategorized expense merchants. The app never sends SMS bodies, card suffixes, SMS IDs, account balances, or transaction amounts to Gemini.

## Free services selected

- **Supabase Free**: PostgreSQL, email/password authentication, and Edge Functions. Its free plan currently lists 500 MB database space and 500,000 Edge Function invocations/month. Supabase may pause a free project after one week of inactivity; resume it in the dashboard if cloud requests stop working.
- **Gemini API Free tier**: use `gemini-3.5-flash-lite` through Google AI Studio. Google shows current per-project request limits in AI Studio; the Supabase function additionally caps each signed-in account at 100 AI requests/day.

Free quotas, models, and data terms can change. Check the linked provider pages before relying on them:

- [Supabase pricing](https://supabase.com/pricing)
- [Gemini API pricing](https://ai.google.dev/gemini-api/docs/pricing)
- [Gemini API data terms](https://ai.google.dev/gemini-api/docs/terms)

Google's Gemini API pricing page says free-tier content may be used to improve its products. Only a merchant name and transaction direction are sent for categorization, but a merchant name can still reveal spending. Use your own judgment before enabling this with financial data. Free request limits vary by project and can change.

## Create and deploy the cloud project

1. Create a Supabase project on its free plan. Save the project URL and its **publishable** key from Project Settings → API Keys. The publishable key is intended for app clients; the SQL migration's row-level security policies restrict records to their signed-in owner.
2. Create a Gemini API key in [Google AI Studio](https://aistudio.google.com/apikey). Keep the key private.
3. Install the Supabase CLI and run these commands from the DFTR project directory:

   ```text
   supabase login
   supabase link --project-ref YOUR_PROJECT_REF
   supabase db push
   supabase secrets set GEMINI_API_KEY=YOUR_GEMINI_API_KEY
   supabase functions deploy categorize-merchant
   ```

4. In Supabase Auth settings, enable email/password sign-up. If email confirmation is on, users must confirm their email before signing in. The free built-in mailer has low sending limits; configure an SMTP provider if needed.
5. Install DFTR. In Settings → Cloud and AI → Cloud project setup, enter the Supabase project URL and publishable key. Create an account or sign in.
6. Tap **Sync ledger now** and accept the upload notice. This syncs transactions, budgets, and selected financial preferences (currency, salary and cycle). SMS bodies, card suffixes, SMS IDs, app-lock settings, cloud keys and SMS-import settings remain local. The phone retains its own SQLite database.
7. Enable **AI merchant suggestions** separately and accept its data-use notice. Only pending, uncategorized expenses are sent to the Edge Function. Suggestions below 75% confidence remain Miscellaneous; higher-confidence suggestions receive a category but stay Pending for the user to confirm. When you edit and save an expense with a merchant and category, that choice is saved as a personal rule and synced to your cloud account.

## Safety and behavior

- The Gemini key is stored as a Supabase Function secret; it is not in the Android source or APK.
- Supabase access tokens are encrypted using Android Keystore. Supabase row-level security isolates each user's transactions.
- Cloud sync starts only after the user signs in and explicitly accepts the first sync. Later local edits sync in the background when online; the Settings button can also start a manual sync.
- AI suggestions are a separate opt-in. The local merchant catalogue still works offline, and an unavailable AI service leaves transactions pending for review.
- **Delete my cloud ledger** removes the signed-in user's cloud transactions, budgets and synced financial preferences. **Delete all data** in the existing data section clears only this phone and signs out.
- Google's free-tier limits are project-specific and may change. Provider rate limits leave unclassified items pending; they do not prevent local ledger use.

## App build

Use the project's existing JDK 21 / Android SDK setup:

```powershell
$env:JAVA_HOME = "C:\Users\alma8\.jdks\jbr-21.0.11"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
.\gradlew.bat assembleRelease --console=plain --no-daemon
```

The APK is built at `app/build/outputs/apk/release/app-release.apk`. Copy it to `dist\DFTR.apk` for distribution.
