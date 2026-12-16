package om.dftr;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Small REST client for Supabase Auth, PostgREST and the private AI Edge Function. */
final class CloudClient {
    static final class CloudException extends Exception {
        final int statusCode;
        final String providerCode;
        CloudException(int statusCode, String message) {
            this(statusCode, message, "");
        }
        CloudException(int statusCode, String message, String providerCode) {
            super(message);
            this.statusCode = statusCode;
            this.providerCode = providerCode == null ? "" : providerCode;
        }
    }

    static final class Suggestion {
        final String categoryId;
        final double confidence;
        Suggestion(String categoryId, double confidence) {
            this.categoryId = categoryId;
            this.confidence = confidence;
        }
    }

    private final Context context;
    private final Db db;

    CloudClient(Context context, Db db) {
        this.context = context.getApplicationContext();
        this.db = db;
    }

    static boolean configured(Db db) {
        return validUrl(effectiveUrl(db)) && !effectiveKey(db).isEmpty();
    }

    static String effectiveUrl(Db db) {
        String saved = db.setting("cloudUrl", "");
        if (validUrl(saved)) return saved;
        return BuildConfig.CLOUD_URL;
    }

    static String effectiveKey(Db db) {
        String saved = db.setting("cloudPublishableKey", "");
        if (!saved.isEmpty()) return saved;
        return BuildConfig.CLOUD_KEY;
    }

    static boolean signedIn(Context context) {
        JSONObject session = CloudSessionStore.load(context);
        return session != null && !session.optString("access_token", "").isEmpty();
    }

    static String accountEmail(Context context) {
        JSONObject session = CloudSessionStore.load(context);
        return session == null ? "" : session.optString("email", "");
    }

    static void saveConfig(Db db, String url, String publishableKey) throws CloudException {
        String normalized = url == null ? "" : url.trim().replaceAll("/+$", "");
        if (!validUrl(normalized) || publishableKey == null || publishableKey.trim().isEmpty()) {
            throw new CloudException(0, "Enter a valid HTTPS Supabase project URL and publishable key.");
        }
        db.setSetting("cloudUrl", normalized);
        db.setSetting("cloudPublishableKey", publishableKey.trim());
    }

    static void signUp(Context context, Db db, String email, String password) throws Exception {
        JSONObject result = authRequest(context, db, "/auth/v1/signup",
                new JSONObject().put("email", email).put("password", password));
        storeSession(context, result, email);
    }

    static void signIn(Context context, Db db, String email, String password) throws Exception {
        JSONObject result = authRequest(context, db, "/auth/v1/token?grant_type=password",
                new JSONObject().put("email", email).put("password", password));
        storeSession(context, result, email);
    }

    static void signOut(Context context) {
        CloudSessionStore.clear(context);
    }

    Suggestion categorize(String merchant, String kind, List<Db.CloudMerchantRule> examples) throws Exception {
        JSONArray hints = new JSONArray();
        for (Db.CloudMerchantRule rule : examples) {
            hints.put(new JSONObject().put("merchant", rule.normalizedMerchant)
                    .put("category_id", rule.categoryId));
        }
        JSONObject body = new JSONObject().put("merchant", merchant).put("kind", kind)
                .put("examples", hints);
        JSONObject result = requestJson("POST", "/functions/v1/categorize-merchant", body,
                accessToken(), null);
        String category = result.optString("category_id", "misc");
        double confidence = result.optDouble("confidence", 0);
        if (!isAllowedExpenseCategory(category) || !Double.isFinite(confidence)) {
            return new Suggestion("misc", 0);
        }
        return new Suggestion(category, Math.max(0, Math.min(1, confidence)));
    }

    int sync() throws Exception {
        String userId = userId();
        List<Model.Txn> localRows = db.transactionsForCloud();
        Map<String, Model.Txn> local = new LinkedHashMap<>();
        for (Model.Txn t : localRows) {
            if (t.clientId != null && !t.clientId.isEmpty()) local.put(t.clientId, t);
        }

        List<JSONObject> remoteRows = fetchRemoteRows();
        Map<String, JSONObject> remote = new LinkedHashMap<>();
        for (JSONObject json : remoteRows) {
            String clientId = json.optString("client_id", "");
            if (clientId.isEmpty()) continue;
            remote.put(clientId, json);
            Model.Txn localTxn = local.get(clientId);
            Model.Txn cloudTxn = fromCloudJson(json);
            if (localTxn == null
                    || (!"DIRTY".equals(localTxn.syncState) && cloudTxn.updatedAt >= localTxn.updatedAt)
                    || ("DIRTY".equals(localTxn.syncState) && cloudTxn.updatedAt > localTxn.updatedAt)) {
                db.mergeCloudTxn(cloudTxn);
                local.put(clientId, db.txnByClientId(clientId));
            }
        }

        List<Model.Txn> toPush = new ArrayList<>();
        for (Model.Txn localTxn : db.transactionsForCloud()) {
            JSONObject cloudJson = remote.get(localTxn.clientId);
            long cloudTimestamp = cloudJson == null ? -1 : cloudJson.optLong("updated_at", -1);
            if (cloudJson == null && localTxn.deleted) {
                db.markSynced(localTxn.clientId);
            } else if (cloudJson == null || ("DIRTY".equals(localTxn.syncState)
                    && localTxn.updatedAt >= cloudTimestamp)) {
                localTxn.syncState = "DIRTY";
                toPush.add(localTxn);
            } else {
                db.markSynced(localTxn.clientId);
            }
        }

        int pushed = 0;
        for (int start = 0; start < toPush.size(); start += 100) {
            JSONArray batch = new JSONArray();
            int end = Math.min(toPush.size(), start + 100);
            for (int i = start; i < end; i++) batch.put(toCloudJson(toPush.get(i), userId));
            requestJson("POST", "/rest/v1/transactions?on_conflict=user_id%2Cclient_id", batch,
                    accessToken(), "resolution=merge-duplicates,return=minimal");
            for (int i = start; i < end; i++) db.markSynced(toPush.get(i).clientId);
            pushed += end - start;
        }

        syncFinancialSettings(userId);

        // Fetch once more so other devices' changes appear immediately.
        for (JSONObject json : fetchRemoteRows()) {
            Model.Txn cloudTxn = fromCloudJson(json);
            Model.Txn localTxn = db.txnByClientId(cloudTxn.clientId);
            if (localTxn == null || (!"DIRTY".equals(localTxn.syncState)
                    && cloudTxn.updatedAt >= localTxn.updatedAt)) {
                db.mergeCloudTxn(cloudTxn);
            }
        }
        return pushed;
    }

    private void syncFinancialSettings(String userId) throws Exception {
        syncPreferences(userId);
        syncBudgets(userId);
        syncMerchantRules(userId);
    }

    private void syncPreferences(String userId) throws Exception {
        JSONArray remoteRows = requestArray("GET",
                "/rest/v1/user_preferences?select=*&limit=100",
                accessToken());
        Map<String, JSONObject> remote = new LinkedHashMap<>();
        for (int i = 0; i < remoteRows.length(); i++) {
            JSONObject row = remoteRows.getJSONObject(i);
            remote.put(row.optString("preference_key", ""), row);
        }

        List<Db.CloudSetting> locals = db.cloudSettings();
        List<Db.CloudSetting> push = new ArrayList<>();
        for (Db.CloudSetting local : locals) {
            JSONObject cloud = remote.get(local.key);
            if (cloud == null || ("DIRTY".equals(local.syncState)
                    && local.updatedAt >= cloud.optLong("updated_at", -1))) {
                push.add(local);
            } else {
                long cloudAt = cloud.optLong("updated_at", 0);
                if (!"DIRTY".equals(local.syncState) || cloudAt >= local.updatedAt) {
                    db.mergeCloudSetting(local.key,
                            cloud.optString("preference_value", local.value), cloudAt);
                }
            }
        }
        for (int i = 0; i < remoteRows.length(); i++) {
            JSONObject cloud = remoteRows.getJSONObject(i);
            String key = cloud.optString("preference_key", "");
            if (db.cloudSetting(key) == null) {
                db.mergeCloudSetting(key, cloud.optString("preference_value", ""),
                        cloud.optLong("updated_at", 0));
            }
        }

        for (int start = 0; start < push.size(); start += 100) {
            JSONArray batch = new JSONArray();
            int end = Math.min(push.size(), start + 100);
            for (int i = start; i < end; i++) {
                Db.CloudSetting row = push.get(i);
                batch.put(new JSONObject().put("user_id", userId)
                        .put("preference_key", row.key)
                        .put("preference_value", row.value)
                        .put("updated_at", row.updatedAt));
            }
            requestJson("POST", "/rest/v1/user_preferences?on_conflict=user_id%2Cpreference_key",
                    batch, accessToken(), "resolution=merge-duplicates,return=minimal");
            for (int i = start; i < end; i++) db.markCloudSettingSynced(push.get(i).key);
        }
    }

    private void syncBudgets(String userId) throws Exception {
        JSONArray remoteRows = requestArray("GET",
                "/rest/v1/budgets?select=*&limit=500",
                accessToken());
        Map<String, JSONObject> remote = new LinkedHashMap<>();
        for (int i = 0; i < remoteRows.length(); i++) {
            JSONObject row = remoteRows.getJSONObject(i);
            remote.put(row.optString("category_id", ""), row);
        }

        List<Db.CloudBudget> locals = db.cloudBudgets();
        List<Db.CloudBudget> push = new ArrayList<>();
        for (Db.CloudBudget local : locals) {
            JSONObject cloud = remote.get(local.categoryId);
            if (cloud == null || ("DIRTY".equals(local.syncState)
                    && local.updatedAt >= cloud.optLong("updated_at", -1))) {
                push.add(local);
            } else {
                long cloudAt = cloud.optLong("updated_at", 0);
                if (!"DIRTY".equals(local.syncState) || cloudAt >= local.updatedAt) {
                    db.mergeCloudBudget(local.categoryId, cloud.optLong("limit_minor", 0), cloudAt);
                }
            }
        }
        for (int i = 0; i < remoteRows.length(); i++) {
            JSONObject cloud = remoteRows.getJSONObject(i);
            String categoryId = cloud.optString("category_id", "");
            if (db.cloudBudget(categoryId) == null) {
                db.mergeCloudBudget(categoryId, cloud.optLong("limit_minor", 0),
                        cloud.optLong("updated_at", 0));
            }
        }

        for (int start = 0; start < push.size(); start += 100) {
            JSONArray batch = new JSONArray();
            int end = Math.min(push.size(), start + 100);
            for (int i = start; i < end; i++) {
                Db.CloudBudget row = push.get(i);
                batch.put(new JSONObject().put("user_id", userId)
                        .put("category_id", row.categoryId)
                        .put("limit_minor", row.limitMinor)
                        .put("updated_at", row.updatedAt));
            }
            requestJson("POST", "/rest/v1/budgets?on_conflict=user_id%2Ccategory_id",
                    batch, accessToken(), "resolution=merge-duplicates,return=minimal");
            for (int i = start; i < end; i++) db.markCloudBudgetSynced(push.get(i).categoryId);
        }
    }

    private void syncMerchantRules(String userId) throws Exception {
        JSONArray remoteRows = requestArray("GET",
                "/rest/v1/merchant_rules?select=*&limit=1000",
                accessToken());
        Map<String, JSONObject> remote = new LinkedHashMap<>();
        for (int i = 0; i < remoteRows.length(); i++) {
            JSONObject row = remoteRows.getJSONObject(i);
            remote.put(row.optString("normalized_merchant", ""), row);
        }

        List<Db.CloudMerchantRule> locals = db.cloudMerchantRules();
        List<Db.CloudMerchantRule> push = new ArrayList<>();
        for (Db.CloudMerchantRule local : locals) {
            JSONObject cloud = remote.get(local.normalizedMerchant);
            if (cloud == null || ("DIRTY".equals(local.syncState)
                    && local.updatedAt >= cloud.optLong("updated_at", -1))) {
                push.add(local);
            } else {
                long cloudAt = cloud.optLong("updated_at", 0);
                if (!"DIRTY".equals(local.syncState) || cloudAt >= local.updatedAt) {
                    db.mergeCloudMerchantRule(local.normalizedMerchant,
                            cloud.optString("category_id", "misc"), cloudAt);
                }
            }
        }
        for (int i = 0; i < remoteRows.length(); i++) {
            JSONObject cloud = remoteRows.getJSONObject(i);
            String key = cloud.optString("normalized_merchant", "");
            if (db.cloudMerchantRule(key) == null) {
                db.mergeCloudMerchantRule(key, cloud.optString("category_id", "misc"),
                        cloud.optLong("updated_at", 0));
            }
        }

        for (int start = 0; start < push.size(); start += 100) {
            JSONArray batch = new JSONArray();
            int end = Math.min(push.size(), start + 100);
            for (int i = start; i < end; i++) {
                Db.CloudMerchantRule row = push.get(i);
                batch.put(new JSONObject().put("user_id", userId)
                        .put("normalized_merchant", row.normalizedMerchant)
                        .put("category_id", row.categoryId)
                        .put("updated_at", row.updatedAt));
            }
            requestJson("POST", "/rest/v1/merchant_rules?on_conflict=user_id%2Cnormalized_merchant",
                    batch, accessToken(), "resolution=merge-duplicates,return=minimal");
            for (int i = start; i < end; i++) {
                db.markCloudMerchantRuleSynced(push.get(i).normalizedMerchant);
            }
        }
    }

    void deleteAllCloudData() throws Exception {
        String user = userId();
        requestJson("DELETE", "/rest/v1/transactions?user_id=eq." + user, null,
                accessToken(), "return=minimal");
        requestJson("DELETE", "/rest/v1/budgets?user_id=eq." + user, null,
                accessToken(), "return=minimal");
        requestJson("DELETE", "/rest/v1/user_preferences?user_id=eq." + user, null,
                accessToken(), "return=minimal");
        requestJson("DELETE", "/rest/v1/merchant_rules?user_id=eq." + user, null,
                accessToken(), "return=minimal");
    }

    private List<JSONObject> fetchRemoteRows() throws Exception {
        List<JSONObject> all = new ArrayList<>();
        int offset = 0;
        while (true) {
            JSONArray page = requestArray("GET",
                    "/rest/v1/transactions?select=*&order=updated_at.asc&limit=500&offset=" + offset,
                    accessToken());
            for (int i = 0; i < page.length(); i++) all.add(page.getJSONObject(i));
            if (page.length() < 500) break;
            offset += page.length();
        }
        return all;
    }

    private String userId() throws Exception {
        JSONObject session = currentSession();
        String id = session.optString("user_id", "");
        if (!id.isEmpty()) return id;
        JSONObject user = requestJson("GET", "/auth/v1/user", null, accessToken(), null);
        id = user.optString("id", "");
        if (id.isEmpty()) throw new CloudException(401, "Please sign in again.");
        session.put("user_id", id);
        CloudSessionStore.save(context, session);
        return id;
    }

    private String accessToken() throws Exception {
        JSONObject session = currentSession();
        long expiresAt = session.optLong("expires_at", 0);
        if (expiresAt > System.currentTimeMillis() / 1000L + 60L) {
            return session.getString("access_token");
        }

        String refreshToken = session.optString("refresh_token", "");
        if (refreshToken.isEmpty()) throw new CloudException(401, "Please sign in again.");
        JSONObject refreshed = authRequest(context, db, "/auth/v1/token?grant_type=refresh_token",
                new JSONObject().put("refresh_token", refreshToken));
        if (session.has("user_id")) refreshed.put("user_id", session.getString("user_id"));
        if (session.has("email")) refreshed.put("email", session.getString("email"));
        storeSession(context, refreshed, session.optString("email", ""));
        return refreshed.getString("access_token");
    }

    private JSONObject currentSession() throws CloudException {
        JSONObject session = CloudSessionStore.load(context);
        if (session == null || session.optString("access_token", "").isEmpty()) {
            throw new CloudException(401, "Sign in to your cloud account first.");
        }
        return session;
    }

    private static JSONObject authRequest(Context context, Db db, String path, JSONObject body) throws Exception {
        JSONObject result = httpJson("POST", effectiveUrl(db) + path, null,
                effectiveKey(db), body, null);
        return result;
    }

    private JSONObject requestJson(String method, String path, Object body, String bearer,
                                   String prefer) throws Exception {
        String key = effectiveKey(db);
        return httpJson(method, effectiveUrl(db) + path, bearer, key, body, prefer);
    }

    private JSONArray requestArray(String method, String path, String bearer) throws Exception {
        String key = effectiveKey(db);
        String text = http(method, effectiveUrl(db) + path, bearer, key, null, null);
        try {
            return new JSONArray(text);
        } catch (JSONException e) {
            throw new CloudException(502, "Cloud returned an invalid transaction list.");
        }
    }

    private static JSONObject httpJson(String method, String url, String bearer, String apiKey,
                                       Object body, String prefer) throws Exception {
        String text = http(method, url, bearer, apiKey, body, prefer);
        if (text == null || text.trim().isEmpty()) return new JSONObject();
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new CloudException(502, "Cloud returned an invalid response.");
        }
    }

    private static String http(String method, String url, String bearer, String apiKey,
                               Object body, String prefer) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(25000);
            connection.setRequestProperty("Accept", "application/json");
            connection.setRequestProperty("apikey", apiKey);
            if (bearer != null && !bearer.isEmpty()) {
                connection.setRequestProperty("Authorization", "Bearer " + bearer);
            }
            if (prefer != null) connection.setRequestProperty("Prefer", prefer);
            if (body != null) {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 200 && code < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            String response = stream == null ? "" : readAll(stream);
            if (code < 200 || code >= 300) {
                throw new CloudException(code, friendlyError(code, response), providerCode(response));
            }
            return response;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private static String readAll(InputStream input) throws Exception {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int count;
            while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** Short diagnostic code from our own edge function, such as gemini_403. Never free text. */
    private static String providerCode(String body) {
        try {
            String value = new JSONObject(body).optString("code", "");
            return value.matches("[a-z0-9_]{1,32}") ? value : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String friendlyError(int code, String body) {
        String detail = "";
        try {
            JSONObject error = new JSONObject(body);
            detail = error.optString("msg",
                    error.optString("message", error.optString("error_description", error.optString("error", ""))));
        } catch (Exception ignored) {
            // Return a generic message; don't surface server or provider response bodies.
        }
        if (code == 401) return "Sign in again to continue.";
        if (code == 403) return "Cloud access was denied. Check your account and table policies.";
        if (code == 429) return "The free AI limit was reached. It will be available again later.";
        if (code >= 500) return "The cloud service is temporarily unavailable.";
        return detail.isEmpty() ? "Cloud request failed (" + code + ")." : detail;
    }

    private static void storeSession(Context context, JSONObject result, String email) throws Exception {
        String access = result.optString("access_token", "");
        String refresh = result.optString("refresh_token", "");
        if (access.isEmpty() || refresh.isEmpty()) {
            throw new CloudException(0,
                    "Account created. If email confirmation is enabled, confirm your email and then sign in.");
        }
        JSONObject session = new JSONObject();
        session.put("access_token", access);
        session.put("refresh_token", refresh);
        session.put("expires_at", result.optLong("expires_at",
                System.currentTimeMillis() / 1000L + result.optLong("expires_in", 3600)));
        JSONObject user = result.optJSONObject("user");
        session.put("user_id", user == null ? "" : user.optString("id", ""));
        session.put("email", user == null ? email : user.optString("email", email));
        CloudSessionStore.save(context, session);
    }

    private static Model.Txn fromCloudJson(JSONObject json) {
        Model.Txn t = new Model.Txn();
        t.clientId = json.optString("client_id", "");
        t.amountMinor = json.optLong("amount_minor", 0);
        t.currency = json.optString("currency", "OMR");
        String kind = json.optString("kind", "EXPENSE");
        t.kind = "INCOME".equals(kind) || "TRANSFER".equals(kind) ? kind : "EXPENSE";
        String category = json.optString("category_id", "misc");
        t.categoryId = Cats.byId(category) == null ? "misc" : category;
        t.merchant = json.optString("merchant", "");
        t.note = json.optString("note", "");
        t.atMillis = json.optLong("at_millis", 0);
        String status = json.optString("status", "PENDING");
        t.status = "POSTED".equals(status) ? "POSTED" : "PENDING";
        t.updatedAt = json.optLong("updated_at", 0);
        t.deleted = json.optBoolean("is_deleted", false);
        t.syncState = "SYNCED";
        return t;
    }

    private static JSONObject toCloudJson(Model.Txn t, String userId) throws JSONException {
        return new JSONObject()
                .put("user_id", userId)
                .put("client_id", t.clientId)
                .put("amount_minor", t.amountMinor)
                .put("currency", t.currency)
                .put("kind", t.kind)
                .put("category_id", t.categoryId)
                .put("merchant", t.merchant)
                .put("note", t.note)
                .put("at_millis", t.atMillis)
                .put("status", t.status)
                .put("is_deleted", t.deleted)
                .put("updated_at", t.updatedAt);
    }

    private static boolean validUrl(String value) {
        return value != null && value.matches("^https://[A-Za-z0-9.-]+$");
    }

    private static boolean isAllowedExpenseCategory(String id) {
        return "groceries".equals(id) || "restaurants".equals(id) || "coffee".equals(id)
                || "delivery".equals(id) || "fuel".equals(id) || "taxi".equals(id)
                || "telecom".equals(id) || "bank_fees".equals(id) || "health".equals(id)
                || "pharmacy".equals(id) || "shopping".equals(id) || "entertainment".equals(id)
                || "housing".equals(id) || "mobile_transfer".equals(id) || "misc".equals(id);
    }
}
