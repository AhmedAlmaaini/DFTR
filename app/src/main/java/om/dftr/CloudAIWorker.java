package om.dftr;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.annotation.Keep;
import androidx.work.Constraints;
import androidx.work.ExistingWorkPolicy;
import androidx.work.NetworkType;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;

import java.util.concurrent.TimeUnit;
import java.util.List;

/** Categorizes only pending, uncategorized expenses, and only while online and opted in. */
@Keep
public final class CloudAIWorker extends Worker {
    public CloudAIWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    public static void enqueue(Context context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
                "dftr-cloud-ai-categorize", ExistingWorkPolicy.KEEP, request(context, 0));
    }

    public static void cancel(Context context) {
        WorkManager.getInstance(context).cancelUniqueWork("dftr-cloud-ai-categorize");
    }

    private static OneTimeWorkRequest request(Context context, long delayMinutes) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest.Builder builder = new OneTimeWorkRequest.Builder(CloudAIWorker.class)
                .setConstraints(constraints);
        if (delayMinutes > 0) builder.setInitialDelay(delayMinutes, TimeUnit.MINUTES);
        return builder.build();
    }

    private static void enqueueContinuation(Context context, long delayMinutes) {
        WorkManager.getInstance(context).enqueueUniqueWork(
                "dftr-cloud-ai-categorize", ExistingWorkPolicy.APPEND_OR_REPLACE,
                request(context, delayMinutes));
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        Db db = new Db(context);
        try {
            if (!"1".equals(db.setting("cloudAiEnabled", "0"))) return Result.success();

            db.setSetting("aiLastRun", "" + System.currentTimeMillis());
            db.setSetting("aiLastError", "");
            db.setSetting("aiLastApplied", "0");
            if (!CloudClient.configured(db)) {
                db.setSetting("aiLastError", "not_configured");
                return Result.success();
            }
            if (!CloudClient.signedIn(context)) {
                db.setSetting("aiLastError", "signed_out");
                return Result.success();
            }

            List<Model.Txn> pending = db.pendingUncategorizedExpenses(25);
            List<Db.CloudMerchantRule> examples = db.ruleExamples(20);
            CloudClient client = new CloudClient(context, db);
            int appliedCount = 0;
            int attempted = 0;
            for (Model.Txn txn : pending) {
                if (isStopped()) return Result.retry();
                if (!"1".equals(db.setting("cloudAiEnabled", "0"))) return Result.success();
                if (attempted > 0) pause(250);
                attempted++;
                try {
                    CloudClient.Suggestion suggestion = client.categorize(txn.merchant, txn.kind, examples);
                    if (!"1".equals(db.setting("cloudAiEnabled", "0"))) return Result.success();
                    boolean apply = suggestion.confidence >= 0.75 && !"misc".equals(suggestion.categoryId);
                    db.recordAiAttempt(txn.merchant, suggestion.categoryId, suggestion.confidence, apply);
                    if (apply) {
                        db.applyAiCategoryToPendingMerchant(txn.merchant, suggestion.categoryId);
                        appliedCount++;
                    }
                } catch (CloudClient.CloudException e) {
                    if (e.statusCode == 429 && e.getMessage() != null
                            && e.getMessage().contains("Daily AI suggestion limit")) {
                        db.setSetting("aiLastError", "quota");
                        enqueueContinuation(context, 24L * 60L);
                        return Result.success();
                    }
                    String reason = e.statusCode == 401 ? "signed_out"
                            : (e.statusCode == 429 ? "rate" : (e.statusCode >= 500 ? "server" : "failed"));
                    db.setSetting("aiLastError", e.providerCode.isEmpty() ? reason : e.providerCode);
                    if (e.statusCode == 429 || e.statusCode >= 500) return Result.retry();
                    return Result.success();
                } catch (Exception e) {
                    db.setSetting("aiLastError", "network");
                    return Result.retry();
                }
            }
            db.setSetting("aiLastApplied", "" + appliedCount);
            if (appliedCount > 0 && "1".equals(db.setting("cloudSyncEnabled", "0"))) {
                CloudSyncWorker.enqueue(context);
            }
            if (pending.size() >= 25 && !db.pendingUncategorizedExpenses(1).isEmpty()) {
                enqueueContinuation(context, 1);
            }
            return Result.success();
        } finally {
            db.close();
        }
    }
}
