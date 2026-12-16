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

/** Performs opt-in ledger sync out of the UI thread whenever connectivity is available. */
@Keep
public final class CloudSyncWorker extends Worker {
    public CloudSyncWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    public static void enqueue(Context context) {
        Constraints constraints = new Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build();
        OneTimeWorkRequest work = new OneTimeWorkRequest.Builder(CloudSyncWorker.class)
                .setConstraints(constraints)
                .build();
        WorkManager.getInstance(context).enqueueUniqueWork(
                "dftr-cloud-sync", ExistingWorkPolicy.REPLACE, work);
    }

    public static void cancel(Context context) {
        WorkManager.getInstance(context).cancelUniqueWork("dftr-cloud-sync");
    }

    @NonNull
    @Override
    public Result doWork() {
        Context context = getApplicationContext();
        Db db = new Db(context);
        try {
            if (!"1".equals(db.setting("cloudSyncEnabled", "0"))
                    || !CloudClient.configured(db)
                    || !CloudClient.signedIn(context)) {
                return Result.success();
            }
            new CloudClient(context, db).sync();
            return Result.success();
        } catch (CloudClient.CloudException e) {
            if (e.statusCode == 429 || e.statusCode >= 500) return Result.retry();
            return Result.failure();
        } catch (Exception e) {
            return Result.retry();
        } finally {
            db.close();
        }
    }
}
