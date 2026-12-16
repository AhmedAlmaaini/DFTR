package om.dftr;

import android.Manifest;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.KeyguardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.biometric.BiometricManager;
import androidx.biometric.BiometricPrompt;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;
import androidx.lifecycle.ProcessLifecycleOwner;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** The whole app in one screen: four tabs, typed content, no fragments. */
public class MainActivity extends AppCompatActivity {

    private static final int REQ_SMS = 41;
    private static final int TAB_HOME = 0, TAB_TXNS = 1, TAB_REPORTS = 2, TAB_SETTINGS = 3;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static volatile boolean appLocked = true;
    private static final DefaultLifecycleObserver APP_LIFECYCLE = new DefaultLifecycleObserver() {
        @Override
        public void onStop(@NonNull LifecycleOwner owner) {
            appLocked = true;
        }
    };

    private Db db;
    private FrameLayout content;
    private FrameLayout lockedOverlay;
    private BiometricPrompt biometricPrompt;
    private LinearLayout tabbar;
    private final List<TextView> tabViews = new ArrayList<>();
    private int tab = TAB_HOME;
    private String filter = "ALL";
    private String period = "CYCLE";
    private long activityMonth = Dates.startOfMonth(System.currentTimeMillis());
    private boolean customActivityRange;
    private long activityFrom;
    private long activityTo;
    private String detailGroup;
    private String detailCategory;
    private boolean detailAi;
    private long detailFrom;
    private long detailTo;
    private Runnable pendingSms;
    private boolean unlockPromptLaunched;
    private final ExecutorService cloudExecutor = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        db = new Db(this);
        ProcessLifecycleOwner.get().getLifecycle().addObserver(APP_LIFECYCLE);
        setContentView(R.layout.activity_main);
        content = findViewById(R.id.content);
        tabbar = findViewById(R.id.tabbar);
        findViewById(R.id.fab).setOnClickListener(v ->
                startActivity(new Intent(this, EditActivity.class)));
        buildTabs();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isAppLockEnabled() && appLocked) {
            showLockOverlay();
            if (!unlockPromptLaunched) requestUnlock();
        } else {
            appLocked = false;
            removeLockOverlay();
            show();
        }
    }

    @Override
    protected void onDestroy() {
        ProcessLifecycleOwner.get().getLifecycle().removeObserver(APP_LIFECYCLE);
        cloudExecutor.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (lockedOverlay != null) return;
        if (detailAi) {
            detailAi = false;
            show();
            return;
        }
        if (detailCategory != null) {
            detailCategory = null;
            show();
            return;
        }
        if (detailGroup != null) {
            detailGroup = null;
            show();
            return;
        }
        super.onBackPressed();
    }

    private boolean isAppLockEnabled() {
        return "1".equals(db.setting("appLockEnabled", "0"));
    }

    private boolean canUnlockWithBiometricOrCredential() {
        BiometricManager manager = BiometricManager.from(this);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            int authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL;
            return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS;
        }

        KeyguardManager keyguard = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        boolean hasDeviceCredential = keyguard != null && keyguard.isDeviceSecure();
        return hasDeviceCredential
                || manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                == BiometricManager.BIOMETRIC_SUCCESS;
    }

    private void toggleAppLock() {
        if (isAppLockEnabled()) {
            db.setSetting("appLockEnabled", "0");
            appLocked = false;
            unlockPromptLaunched = false;
            removeLockOverlay();
            show();
            return;
        }

        if (!canUnlockWithBiometricOrCredential()) {
            toast(R.string.biometric_unavailable);
            return;
        }

        db.setSetting("appLockEnabled", "1");
        appLocked = true;
        unlockPromptLaunched = false;
        showLockOverlay();
        requestUnlock();
    }

    private void showLockOverlay() {
        if (lockedOverlay != null) return;

        FrameLayout host = findViewById(android.R.id.content);
        lockedOverlay = new FrameLayout(this);
        lockedOverlay.setBackgroundColor(Views.PAPER);
        lockedOverlay.setClickable(true);
        lockedOverlay.setFocusableInTouchMode(true);

        LinearLayout message = Views.col(this);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(28), dp(28), dp(28), dp(28));
        message.addView(Views.text(this, getString(R.string.unlock_title), 24, Views.INK, true));
        TextView subtitle = Views.text(this, getString(R.string.unlock_subtitle), 14, Views.MUTED, false);
        subtitle.setGravity(Gravity.CENTER);
        subtitle.setPadding(0, dp(12), 0, dp(20));
        message.addView(subtitle);
        TextView unlock = Views.chip(this, getString(R.string.unlock_button), true);
        unlock.setOnClickListener(v -> requestUnlock());
        message.addView(unlock);

        FrameLayout.LayoutParams messageLp = new FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER);
        lockedOverlay.addView(message, messageLp);
        host.addView(lockedOverlay, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    private void removeLockOverlay() {
        if (lockedOverlay == null) return;
        ViewGroup parent = (ViewGroup) lockedOverlay.getParent();
        if (parent != null) parent.removeView(lockedOverlay);
        lockedOverlay = null;
        biometricPrompt = null;
    }

    private void requestUnlock() {
        if (!isAppLockEnabled() || lockedOverlay == null || biometricPrompt != null) return;
        unlockPromptLaunched = true;

        BiometricPrompt.PromptInfo.Builder prompt = new BiometricPrompt.PromptInfo.Builder()
                .setTitle(getString(R.string.biometric_prompt_title))
                .setSubtitle(getString(R.string.biometric_prompt_subtitle));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            prompt.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
                    | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else {
            prompt.setDeviceCredentialAllowed(true);
        }

        biometricPrompt = new BiometricPrompt(this, ContextCompat.getMainExecutor(this),
                new BiometricPrompt.AuthenticationCallback() {
                    @Override
                    public void onAuthenticationSucceeded(
                            @NonNull BiometricPrompt.AuthenticationResult result) {
                        super.onAuthenticationSucceeded(result);
                        appLocked = false;
                        unlockPromptLaunched = false;
                        removeLockOverlay();
                        show();
                    }

                    @Override
                    public void onAuthenticationError(int errorCode, @NonNull CharSequence errString) {
                        super.onAuthenticationError(errorCode, errString);
                        biometricPrompt = null;
                        if (errorCode != BiometricPrompt.ERROR_USER_CANCELED
                                && errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON) {
                            toast(R.string.biometric_error);
                        }
                    }
                });
        biometricPrompt.authenticate(prompt.build());
    }

    @Override
    public void onRequestPermissionsResult(int code, @NonNull String[] perms, @NonNull int[] granted) {
        super.onRequestPermissionsResult(code, perms, granted);
        if (code != REQ_SMS) return;
        if (granted.length > 0 && granted[0] == PackageManager.PERMISSION_GRANTED) {
            if (pendingSms != null) pendingSms.run();
        } else {
            toast(R.string.sms_permission);
        }
        pendingSms = null;
    }

    // ------------------------------------------------------------------ tabs

    private void buildTabs() {
        String[] labels = {
                getString(R.string.tab_home),
                getString(R.string.tab_txns),
                getString(R.string.tab_reports),
                getString(R.string.tab_settings)
        };
        for (int i = 0; i < labels.length; i++) {
            TextView t = Views.text(this, labels[i], 12, Views.MUTED, false);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(10), 0, dp(10));
            t.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1));
            final int index = i;
            t.setOnClickListener(v -> {
                if (index == TAB_TXNS && tab != TAB_TXNS) resetActivityPeriod();
                detailCategory = null;
                detailGroup = null;
                detailAi = false;
                tab = index;
                show();
            });
            tabbar.addView(t);
            tabViews.add(t);
        }
    }

    private void applyTabs() {
        for (int i = 0; i < tabViews.size(); i++) {
            TextView t = tabViews.get(i);
            boolean active = i == tab;
            t.setTextColor(active ? Views.GREEN : Views.MUTED);
            t.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            t.setBackground(active ? Views.round(Views.SOFT_GREEN, 14, this) : null);
        }
    }

    private void show() {
        if (content == null) return;
        content.removeAllViews();
        applyTabs();
        findViewById(R.id.fab).setVisibility(tab == TAB_SETTINGS ? View.GONE : View.VISIBLE);
        if (detailAi) buildAiActivity();
        else if (detailCategory != null) buildCategoryDetail();
        else if (detailGroup != null) buildGroupDetail();
        else if (tab == TAB_HOME) buildHome();
        else if (tab == TAB_TXNS) buildTxns();
        else if (tab == TAB_REPORTS) buildReports();
        else buildSettings();
    }

    private void setBody(View body) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.setClipToPadding(false);
        s.addView(body, new ScrollView.LayoutParams(MATCH, WRAP));
        content.addView(s);
        s.setOnApplyWindowInsetsListener((v, insets) -> {
            int top = insets.getSystemWindowInsetTop();
            s.setPadding(0, top, 0, 0);
            return insets;
        });
        s.requestApplyInsets();
    }

    // ------------------------------------------------------------------ home

    private void buildHome() {
        long now = System.currentTimeMillis();
        int startDay = db.intSetting("cycleStartDay", 22);
        long from = Dates.startOfCycle(startDay, now);
        long to = Dates.endOfCycle(startDay, now);
        String cur = db.setting("currency", "OMR");
        long spent = db.sum("EXPENSE", from, to);
        long budget = db.budget("");
        int review = db.reviewCount();

        LinearLayout root = Views.col(this);
        root.setPadding(dp(16), dp(12), dp(16), dp(88));

        LinearLayout header = Views.col(this);
        header.setBackground(Views.round(0xFF102A43, 20, this));
        header.setPadding(dp(18), dp(18), dp(18), dp(18));

        LinearLayout row = Views.row(this);
        LinearLayout left = Views.col(this);
        left.addView(Views.text(this, getString(R.string.welcome_back), 12, 0xFFB9C4D4, false));
        left.addView(Views.spacer(this, 4));
        left.addView(Views.text(this, getString(R.string.this_cycle), 11, 0xFFD0D7E2, false));
        left.addView(Views.spacer(this, 8));
        left.addView(Views.text(this, Money.format(spent, cur), 25, Views.WHITE, true));
        left.addView(Views.spacer(this, 5));

        if (budget > 0) {
            left.addView(Views.text(this, getString(R.string.of_budget, Money.format(budget, cur)),
                    11, 0xFFD0D7E2, false));
            long diff = budget - spent;
            if (diff >= 0) {
                left.addView(Views.text(this, getString(R.string.left) + " " + Money.format(diff, cur),
                        11, 0xFFB9C4D4, false));
            } else {
                left.addView(Views.text(this, getString(R.string.over_by, Money.format(-diff, cur)),
                        11, 0xFFFFB4B4, true));
            }
        } else {
            left.addView(Views.text(this, getString(R.string.no_budget), 11, 0xFFD0D7E2, false));
        }
        row.addView(left, new LinearLayout.LayoutParams(0, WRAP, 1));

        RingView ring = new RingView(this);
        ring.setLabelColor(Views.WHITE);
        ring.setProgress(budget > 0 ? (float) spent / (float) budget : 0f);
        ring.setColor(budget > 0 && spent > budget ? Views.DANGER : Views.AMBER);
        LinearLayout.LayoutParams ringLp = new LinearLayout.LayoutParams(dp(92), dp(92));
        ringLp.setMargins(dp(10), 0, 0, 0);
        ring.setLayoutParams(ringLp);
        row.addView(ring);

        header.addView(row);
        root.addView(header);

        if (review > 0) {
            LinearLayout card = Views.row(this);
            card.setBackground(Views.round(Views.SOFT_AMBER, 16, this));
            card.setPadding(dp(14), dp(12), dp(14), dp(12));

            TextView badge = Views.text(this, "!", 16, 0xFF8A5A00, true);
            badge.setGravity(Gravity.CENTER);
            badge.setBackground(Views.round(Views.AMBER, 20, this));
            card.addView(badge, new LinearLayout.LayoutParams(dp(30), dp(30)));

            LinearLayout col = Views.col(this);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, WRAP, 1);
            clp.setMargins(dp(12), 0, 0, 0);
            col.setLayoutParams(clp);
            col.addView(Views.text(this, getString(R.string.needs_review_title), 14, Views.INK, true));
            col.addView(Views.text(this, getString(R.string.needs_review_sub, review), 12, Views.MUTED, false));
            card.addView(col);

            card.setClickable(true);
            card.setOnClickListener(v -> {
                tab = TAB_TXNS;
                filter = "REVIEW";
                resetActivityPeriod();
                filter = "REVIEW";
                show();
            });
            root.addView(card, lp(12, 0));
        }

        root.addView(section(getString(R.string.recent), getString(R.string.see_all), () -> {
            tab = TAB_TXNS;
            filter = "ALL";
            show();
        }));

        List<Model.Txn> recent = db.recent(5);
        LinearLayout recentCard = card(4);
        if (recent.isEmpty()) {
            TextView empty = Views.text(this, getString(R.string.home_empty_txns), 13, Views.MUTED, false);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            recentCard.addView(empty);
        } else {
            for (int i = 0; i < recent.size(); i++) {
                if (i > 0) recentCard.addView(Views.divider(this));
                recentCard.addView(Rows.txn(this, recent.get(i)));
            }
        }
        root.addView(recentCard);

        Map<String, Long> byGroup = db.spendByGroup(from, to);
        if (!byGroup.isEmpty()) {
            root.addView(section(getString(R.string.by_category), null, null));
            LinearLayout catCard = card(14);
            long total = 0;
            for (Long v : byGroup.values()) total += v;
            long max = byGroup.values().iterator().next();
            int i = 0;
            for (Map.Entry<String, Long> e : byGroup.entrySet()) {
                Cats.Group g = Cats.group(e.getKey());
                if (g == null) continue;
                if (i > 0) catCard.addView(Views.divider(this));
                View catRow = Rows.group(this, g, e.getValue(), max, total);
                final String groupId = g.id;
                catRow.setOnClickListener(v -> openGroup(groupId, from, to));
                catCard.addView(catRow);
                i++;
            }
            root.addView(catCard);
        }

        setBody(root);
    }

    private void openGroup(String groupId, long from, long to) {
        detailGroup = groupId;
        detailCategory = null;
        detailFrom = from;
        detailTo = to;
        show();
    }

    private void openCategory(String categoryId, long from, long to) {
        detailCategory = categoryId;
        detailFrom = from;
        detailTo = to;
        show();
    }

    private void buildGroupDetail() {
        String cur = db.setting("currency", "OMR");
        Cats.Group g = Cats.group(detailGroup);
        Map<String, Long> byCat = db.spendByCategory(detailFrom, detailTo);
        List<Model.Txn> list = db.txnsByGroup(detailGroup, detailFrom, detailTo);

        List<Map.Entry<String, Long>> rows = new ArrayList<>();
        long total = 0;
        for (String id : Cats.members(detailGroup)) {
            Long v = byCat.get(id);
            if (v == null || v == 0) continue;
            rows.add(new java.util.AbstractMap.SimpleEntry<>(id, v));
            total += v;
        }
        rows.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        long max = rows.isEmpty() ? 1 : rows.get(0).getValue();

        LinearLayout root = Views.col(this);
        root.setPadding(dp(16), dp(12), dp(16), dp(88));

        LinearLayout header = Views.row(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Views.chip(this, isArabic() ? "\u203A" : "\u2039", false);
        back.setContentDescription(getString(R.string.back));
        back.setOnClickListener(v -> {
            detailGroup = null;
            show();
        });
        header.addView(back);
        TextView title = Views.text(this, g == null ? "" : (isArabic() ? g.ar : g.en),
                22, Views.INK, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP, 1);
        tlp.setMargins(dp(10), 0, 0, 0);
        title.setLayoutParams(tlp);
        header.addView(title);
        root.addView(header);

        LinearLayout summary = card(14);
        summary.setLayoutParams(lp(12, 0));
        summary.addView(Views.text(this, Money.format(total, cur), 22, Views.INK, true));
        summary.addView(Views.spacer(this, 4));
        summary.addView(Views.text(this, getString(R.string.txn_count, list.size()) + " \u00B7 "
                + Dates.range(detailFrom, detailTo, isArabic()), 12, Views.MUTED, false));
        root.addView(summary);

        LinearLayout listCard = card(14);
        listCard.setLayoutParams(lp(8, 0));
        if (rows.isEmpty()) {
            TextView empty = Views.text(this, getString(R.string.empty_txns), 13, Views.MUTED, false);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            listCard.addView(empty);
        } else {
            boolean first = true;
            for (Map.Entry<String, Long> e : rows) {
                if (!first) listCard.addView(Views.divider(this));
                View row = Rows.category(this, e.getKey(), e.getValue(), max, total);
                final String catId = e.getKey();
                row.setOnClickListener(v -> openCategory(catId, detailFrom, detailTo));
                listCard.addView(row);
                first = false;
            }
        }
        root.addView(listCard);

        setBody(root);
    }

    private void buildCategoryDetail() {
        String cur = db.setting("currency", "OMR");
        List<Model.Txn> list = db.txnsByCategory(detailCategory, detailFrom, detailTo);
        long total = 0;
        for (Model.Txn t : list) total += t.amountMinor;

        LinearLayout root = Views.col(this);
        root.setPadding(dp(16), dp(12), dp(16), dp(88));

        LinearLayout header = Views.row(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Views.chip(this, isArabic() ? "\u203A" : "\u2039", false);
        back.setContentDescription(getString(R.string.back));
        back.setOnClickListener(v -> {
            detailCategory = null;
            show();
        });
        header.addView(back);
        TextView title = Views.text(this, detailCategory.isEmpty()
                ? getString(R.string.category_none) : catName(detailCategory), 22, Views.INK, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP, 1);
        tlp.setMargins(dp(10), 0, 0, 0);
        title.setLayoutParams(tlp);
        header.addView(title);
        root.addView(header);

        LinearLayout summary = card(14);
        summary.setLayoutParams(lp(12, 0));
        summary.addView(Views.text(this, Money.format(total, cur), 22, Views.INK, true));
        summary.addView(Views.spacer(this, 4));
        summary.addView(Views.text(this, getString(R.string.txn_count, list.size()) + " \u00B7 "
                + Dates.range(detailFrom, detailTo, isArabic()), 12, Views.MUTED, false));
        root.addView(summary);

        LinearLayout listCard = card(4);
        listCard.setLayoutParams(lp(8, 0));
        if (list.isEmpty()) {
            TextView empty = Views.text(this, getString(R.string.empty_txns), 13, Views.MUTED, false);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            listCard.addView(empty);
        } else {
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) listCard.addView(Views.divider(this));
                listCard.addView(Rows.txn(this, list.get(i)));
            }
        }
        root.addView(listCard);

        setBody(root);
    }

    // ------------------------------------------------------------------ transactions

    private void buildTxns() {
        LinearLayout root = Views.col(this);
        root.setPadding(dp(16), dp(12), dp(16), dp(88));
        root.addView(Views.text(this, getString(R.string.txn_title), 24, Views.INK, true));

        LinearLayout monthNav = Views.row(this);
        monthNav.setGravity(Gravity.CENTER_VERTICAL);
        monthNav.setLayoutParams(lp(12, 0));
        TextView previous = Views.chip(this, isArabic() ? "\u203A" : "\u2039", false);
        previous.setContentDescription(getString(R.string.previous_month));
        previous.setOnClickListener(v -> {
            customActivityRange = false;
            activityMonth = Dates.shiftMonth(activityMonth, -1);
            show();
        });
        monthNav.addView(previous);
        TextView month = Views.text(this, Dates.monthLabel(activityMonth, isArabic()), 16, Views.INK, true);
        month.setGravity(Gravity.CENTER);
        month.setLayoutParams(new LinearLayout.LayoutParams(0, WRAP, 1));
        month.setBackground(Views.round(Views.SOFT_GREEN, 14, this));
        month.setPadding(dp(8), dp(9), dp(8), dp(9));
        month.setOnClickListener(v -> pickActivityMonth());
        monthNav.addView(month);
        TextView next = Views.chip(this, isArabic() ? "\u2039" : "\u203A", false);
        next.setContentDescription(getString(R.string.next_month));
        next.setOnClickListener(v -> {
            customActivityRange = false;
            activityMonth = Dates.shiftMonth(activityMonth, 1);
            show();
        });
        monthNav.addView(next);
        root.addView(monthNav);

        LinearLayout dateOptions = Views.row(this);
        dateOptions.setLayoutParams(lp(0, 8));
        boolean isCurrentMonth = !customActivityRange
                && activityMonth == Dates.startOfMonth(System.currentTimeMillis());
        TextView thisMonth = Views.chip(this, getString(R.string.current_month), isCurrentMonth);
        thisMonth.setOnClickListener(v -> {
            customActivityRange = false;
            activityMonth = Dates.startOfMonth(System.currentTimeMillis());
            show();
        });
        dateOptions.addView(thisMonth);
        TextView customRange = Views.chip(this, getString(R.string.choose_date_range), customActivityRange);
        LinearLayout.LayoutParams rangeLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        rangeLp.setMargins(dp(7), 0, 0, 0);
        customRange.setLayoutParams(rangeLp);
        customRange.setOnClickListener(v -> pickActivityRange());
        dateOptions.addView(customRange);
        root.addView(dateOptions);
        if (customActivityRange) {
            root.addView(Views.text(this, Dates.range(activityFrom, activityTo, isArabic()),
                    12, Views.MUTED, false));
        }

        HorizontalScrollView filterScroll = new HorizontalScrollView(this);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.setLayoutParams(lp(8, 0));
        LinearLayout chips = Views.row(this);
        String[][] options = {
                {"ALL", getString(R.string.filter_all)},
                {"EXPENSE", getString(R.string.filter_expense)},
                {"INCOME", getString(R.string.filter_income)},
                {"TRANSFER", getString(R.string.filter_transfer)},
                {"REVIEW", getString(R.string.needs_review_title)}
        };
        for (String[] o : options) {
            TextView chip = Views.chip(this, o[1], o[0].equals(filter));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(WRAP, WRAP);
            p.setMargins(0, 0, dp(7), 0);
            chip.setLayoutParams(p);
            final String value = o[0];
            chip.setOnClickListener(v -> {
                filter = value;
                show();
            });
            chips.addView(chip);
        }
        filterScroll.addView(chips);
        root.addView(filterScroll);

        long from;
        long to;
        if (customActivityRange) {
            from = activityFrom;
            to = activityTo;
        } else {
            from = activityMonth;
            to = Dates.shiftMonth(activityMonth, 1);
        }
        List<Model.Txn> list = db.txns(filter, from, to);
        root.addView(Views.text(this, getString(R.string.txn_count, list.size()), 12, Views.MUTED, false));

        LinearLayout listCard = card(4);
        listCard.setLayoutParams(lp(8, 0));
        if (list.isEmpty()) {
            TextView empty = Views.text(this, getString(R.string.empty_txns), 13, Views.MUTED, false);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            listCard.addView(empty);
        } else {
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) listCard.addView(Views.divider(this));
                listCard.addView(Rows.txn(this, list.get(i)));
            }
        }
        root.addView(listCard);

        setBody(root);
    }

    private void resetActivityPeriod() {
        activityMonth = Dates.startOfMonth(System.currentTimeMillis());
        customActivityRange = false;
        activityFrom = 0;
        activityTo = 0;
        filter = "ALL";
    }

    private void pickActivityMonth() {
        DatePickerDialog picker = new DatePickerDialog(this, (view, year, month, day) -> {
            activityMonth = Dates.startOfMonth(year, month + 1);
            customActivityRange = false;
            show();
        }, Dates.year(activityMonth), Dates.month(activityMonth) - 1, 1);
        picker.show();
    }

    private void pickActivityRange() {
        long initial = customActivityRange ? activityFrom : System.currentTimeMillis();
        LocalDateParts first = dateParts(initial);
        DatePickerDialog fromPicker = new DatePickerDialog(this, (view, year, month, day) -> {
            long from = Dates.startOfDate(year, month + 1, day);
            LocalDateParts last = customActivityRange ? dateParts(Math.max(from, activityTo - 1)) : dateParts(from);
            DatePickerDialog toPicker = new DatePickerDialog(this, (toView, toYear, toMonth, toDay) -> {
                long end = Dates.startOfNextDate(toYear, toMonth + 1, toDay);
                if (end <= from) {
                    Toast.makeText(this, R.string.invalid_date_range, Toast.LENGTH_SHORT).show();
                    return;
                }
                activityFrom = from;
                activityTo = end;
                customActivityRange = true;
                show();
            }, last.year, last.month - 1, last.day);
            toPicker.setTitle(R.string.date_to);
            toPicker.show();
        }, first.year, first.month - 1, first.day);
        fromPicker.setTitle(R.string.date_from);
        fromPicker.show();
    }

    private LocalDateParts dateParts(long millis) {
        java.time.LocalDate d = Instant.ofEpochMilli(millis).atZone(Dates.zone()).toLocalDate();
        return new LocalDateParts(d.getYear(), d.getMonthValue(), d.getDayOfMonth());
    }

    private static final class LocalDateParts {
        final int year;
        final int month;
        final int day;

        LocalDateParts(int year, int month, int day) {
            this.year = year;
            this.month = month;
            this.day = day;
        }
    }

    // ------------------------------------------------------------------ reports

    private void buildReports() {
        long[] range = range();
        long from = range[0];
        long to = range[1];
        String cur = db.setting("currency", "OMR");
        long spent = db.sum("EXPENSE", from, to);
        long income = db.sum("INCOME", from, to);
        int count = db.count("EXPENSE", from, to) + db.count("INCOME", from, to)
                + db.count("TRANSFER", from, to);
        long days = Math.max(1, (to - from) / 86_400_000L);
        long avg = spent / days;
        Model.Txn largest = db.largestExpense(from, to);

        LinearLayout root = Views.col(this);
        root.setPadding(dp(16), dp(12), dp(16), dp(88));
        root.addView(Views.text(this, getString(R.string.reports_title), 24, Views.INK, true));

        LinearLayout chips = Views.row(this);
        chips.setLayoutParams(lp(14, 8));
        String[][] options = {
                {"CYCLE", getString(R.string.period_cycle)},
                {"MONTH", getString(R.string.period_month)},
                {"LAST", getString(R.string.period_last)},
                {"ALL", getString(R.string.period_all)}
        };
        for (String[] o : options) {
            TextView chip = Views.chip(this, o[1], o[0].equals(period));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(WRAP, WRAP);
            p.setMargins(0, 0, dp(7), 0);
            chip.setLayoutParams(p);
            final String value = o[0];
            chip.setOnClickListener(v -> {
                period = value;
                show();
            });
            chips.addView(chip);
        }
        root.addView(chips);

        TextView export = Views.chip(this, getString(R.string.export_pdf), false);
        LinearLayout.LayoutParams exportLp = new LinearLayout.LayoutParams(WRAP, WRAP);
        exportLp.bottomMargin = dp(10);
        export.setLayoutParams(exportLp);
        export.setOnClickListener(v -> exportReport());
        root.addView(export);

        LinearLayout hero = Views.col(this);
        hero.setBackground(Views.round(Views.GREEN, 20, this));
        hero.setPadding(dp(18), dp(18), dp(18), dp(18));
        hero.addView(Views.text(this, getString(R.string.stat_spent), 12, 0xFFC8D8D0, false));
        hero.addView(Views.spacer(this, 6));
        hero.addView(Views.text(this, Money.format(spent, cur), 28, Views.WHITE, true));
        hero.addView(Views.spacer(this, 8));
        hero.addView(Views.text(this, Dates.range(from, to, isArabic()), 11, 0xFFC8D8D0, false));
        root.addView(hero, lp(8, 0));

        LinearLayout first = Views.row(this);
        first.setLayoutParams(lp(10, 0));
        addHalf(first, statCard(getString(R.string.stat_income), Money.format(income, cur), Views.GREEN), true);
        addHalf(first, statCard(getString(R.string.stat_count), "" + count, Views.INK), false);
        root.addView(first);

        LinearLayout second = Views.row(this);
        second.setLayoutParams(lp(10, 0));
        addHalf(second, statCard(getString(R.string.stat_avg), Money.format(avg, cur), Views.INK), true);
        addHalf(second, statCard(getString(R.string.stat_largest),
                largest == null ? "\u2014" : Money.format(largest.amountMinor, largest.currency),
                Views.INK), false);
        root.addView(second);

        if (largest != null) {
            LinearLayout c = card(14);
            c.setLayoutParams(lp(10, 0));
            String name = largest.merchant.isEmpty() ? catName(largest.categoryId) : largest.merchant;
            c.addView(Views.text(this, getString(R.string.stat_largest) + " \u00B7 " + name,
                    12, Views.MUTED, false));
            c.addView(Views.spacer(this, 4));
            c.addView(Views.text(this, Money.format(largest.amountMinor, largest.currency),
                    16, Views.INK, true));
            root.addView(c);
        }

        Map<String, Long> byCat = db.spendByCategory(from, to);
        Map<String, Long> byGroup = db.spendByGroup(from, to);
        if (byGroup.isEmpty()) {
            TextView empty = Views.text(this, getString(R.string.reports_empty), 13, Views.MUTED, false);
            empty.setLayoutParams(lp(20, 0));
            root.addView(empty);
        } else {
            root.addView(section(getString(R.string.by_category), null, null));
            LinearLayout catCard = card(14);
            long total = 0;
            for (Long v : byGroup.values()) total += v;
            long max = byGroup.values().iterator().next();
            int i = 0;
            for (Map.Entry<String, Long> e : byGroup.entrySet()) {
                Cats.Group g = Cats.group(e.getKey());
                if (g == null) continue;
                if (i > 0) catCard.addView(Views.divider(this));
                View catRow = Rows.group(this, g, e.getValue(), max, total);
                final String groupId = g.id;
                catRow.setOnClickListener(v -> openGroup(groupId, from, to));
                catCard.addView(catRow);
                i++;
            }
            root.addView(catCard);
        }

        Map<String, Long> budgets = db.budgets();
        boolean anyBudget = false;
        for (Map.Entry<String, Long> e : budgets.entrySet()) {
            if (e.getValue() > 0) {
                anyBudget = true;
                break;
            }
        }
        if (anyBudget) {
            root.addView(section(getString(R.string.section_budget), null, null));
            LinearLayout budgetCard = card(14);
            boolean firstRow = true;
            for (Map.Entry<String, Long> e : budgets.entrySet()) {
                long limit = e.getValue();
                if (limit <= 0) continue;
                long used = "".equals(e.getKey()) ? spent : valueOrZero(byCat.get(e.getKey()));
                if (!firstRow) budgetCard.addView(Views.divider(this));
                budgetCard.addView(budgetRow(e.getKey(), limit, used, cur));
                firstRow = false;
            }
            root.addView(budgetCard);
        }

        setBody(root);
    }

    private void exportReport() {
        long[] range = range();
        long from = range[0];
        long to = range[1];
        String cur = db.setting("currency", "OMR");
        long spent = db.sum("EXPENSE", from, to);
        Model.Txn largest = db.largestExpense(from, to);
        long days = Math.max(1, (to - from) / 86_400_000L);

        ReportPdf.Data data = new ReportPdf.Data();
        data.arabic = isArabic();
        data.currency = cur;
        data.title = getString(R.string.reports_title);
        data.period = Dates.range(from, to, isArabic());
        data.spent = spent;
        data.income = db.sum("INCOME", from, to);
        data.count = db.count("EXPENSE", from, to) + db.count("INCOME", from, to)
                + db.count("TRANSFER", from, to);
        data.average = spent / days;
        data.largest = largest == null ? "\u2014" : Money.format(largest.amountMinor, largest.currency);
        data.heroLabel = getString(R.string.stat_spent);
        data.incomeLabel = getString(R.string.stat_income);
        data.countLabel = getString(R.string.stat_count);
        data.avgLabel = getString(R.string.stat_avg);
        data.largestLabel = getString(R.string.stat_largest);
        data.groupsTitle = getString(R.string.by_category);
        data.subcategoriesTitle = getString(R.string.pdf_subcategories);
        data.budgetsTitle = getString(R.string.section_budget);
        data.transactionsTitle = getString(R.string.pdf_transactions);
        data.noTransactions = getString(R.string.pdf_no_txns);
        data.colDate = getString(R.string.pdf_col_date);
        data.colMerchant = getString(R.string.pdf_col_merchant);
        data.colCategory = getString(R.string.pdf_col_category);
        data.colAmount = getString(R.string.pdf_col_amount);
        data.footer = getString(R.string.pdf_footer);

        for (Map.Entry<String, Long> e : db.spendByGroup(from, to).entrySet()) {
            Cats.Group g = Cats.group(e.getKey());
            if (g == null) continue;
            data.groups.add(new ReportPdf.Line(isArabic() ? g.ar : g.en, e.getValue(), 0, g.tint));
        }

        Map<String, Long> byCat = db.spendByCategory(from, to);
        for (Map.Entry<String, Long> e : byCat.entrySet()) {
            Model.Category k = db.category(e.getKey());
            int tint = k == null ? 0xFFF0F1EE : k.tint;
            data.subcategories.add(new ReportPdf.Line(catName(e.getKey()), e.getValue(), 0, tint));
        }

        for (Model.Txn t : db.txns(null, from, to)) {
            String title = t.merchant == null || t.merchant.isEmpty() ? catName(t.categoryId) : t.merchant;
            if (title.length() > 34) title = title.substring(0, 33) + "\u2026";
            data.txns.add(new ReportPdf.Txn(
                    Dates.full(t.atMillis, isArabic()), title, catName(t.categoryId),
                    Money.pretty(t.amountMinor, t.currency, t.kind), "INCOME".equals(t.kind)));
        }

        for (Map.Entry<String, Long> e : db.budgets().entrySet()) {
            long limit = e.getValue();
            if (limit <= 0) continue;
            boolean overall = "".equals(e.getKey());
            long used = overall ? spent : valueOrZero(byCat.get(e.getKey()));
            String name = overall ? getString(R.string.monthly_budget) : catName(e.getKey());
            data.budgets.add(new ReportPdf.Line(name, used, limit, 0));
        }

        try {
            java.io.File file = ReportPdf.write(this, data);
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", file);
            android.content.Intent share = new android.content.Intent(android.content.Intent.ACTION_SEND)
                    .setType("application/pdf")
                    .putExtra(android.content.Intent.EXTRA_STREAM, uri)
                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(android.content.Intent.createChooser(share, getString(R.string.export_pdf)));
        } catch (Exception e) {
            toast(R.string.export_failed);
        }
    }

    private long[] range() {
        long now = System.currentTimeMillis();
        int starDay = db.intSetting("cycleStartDay", 22);
        if ("MONTH".equals(period)) return new long[]{Dates.startOfMonth(now), now + 1};
        if ("LAST".equals(period)) return new long[]{Dates.startOfLastMonth(now), Dates.startOfMonth(now)};
        if ("ALL".equals(period)) return new long[]{0, now + 86_400_000L};
        return new long[]{Dates.startOfCycle(starDay, now), Dates.endOfCycle(starDay, now)};
    }

    private void addHalf(LinearLayout row, View v, boolean first) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, WRAP, 1);
        if (first) p.setMargins(0, 0, dp(5), 0);
        else p.setMargins(dp(5), 0, 0, 0);
        row.addView(v, p);
    }

    private View statCard(String label, String value, int color) {
        LinearLayout c = Views.col(this);
        c.setBackground(Views.round(Views.WHITE, 16, this));
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        c.addView(Views.text(this, label, 11, Views.MUTED, false));
        c.addView(Views.spacer(this, 6));
        c.addView(Views.text(this, value, 17, color, true));
        return c;
    }

    private View budgetRow(String id, long limit, long used, String cur) {
        LinearLayout col = Views.col(this);
        col.setPadding(0, dp(8), 0, dp(8));

        LinearLayout head = Views.row(this);
        String name = id.isEmpty() ? getString(R.string.monthly_budget) : catName(id);
        head.addView(Views.text(this, name, 14, Views.INK, true),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        head.addView(Views.text(this, Money.format(used, cur) + " / " + Money.format(limit, cur),
                11, used > limit ? Views.DANGER : Views.MUTED, false));
        col.addView(head);

        ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgress((int) Math.min(1000, 1000L * used / Math.max(1, limit)));
        bar.setProgressTintList(Views.tint(used > limit ? Views.DANGER : Views.GREEN));
        bar.setProgressBackgroundTintList(Views.tint(Views.LINE));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(MATCH, dp(6));
        blp.topMargin = dp(6);
        bar.setLayoutParams(blp);
        col.addView(bar);
        return col;
    }

    // ------------------------------------------------------------------ settings

    private void buildAiActivity() {
        boolean enabled = "1".equals(db.setting("cloudAiEnabled", "0"));
        boolean signedIn = CloudClient.signedIn(this);
        String lastError = db.setting("aiLastError", "");
        String lastErrorText = aiErrorText(lastError);
        long lastRun = db.longSetting("aiLastRun", 0);
        List<Db.AiLog> log = db.aiLog(100);
        int posted = 0;
        for (Db.AiLog e : log) if (e.applied) posted++;

        LinearLayout root = Views.col(this);
        root.setPadding(dp(16), dp(12), dp(16), dp(88));

        LinearLayout header = Views.row(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = Views.chip(this, isArabic() ? "\u203A" : "\u2039", false);
        back.setContentDescription(getString(R.string.back));
        back.setOnClickListener(v -> {
            detailAi = false;
            show();
        });
        header.addView(back);
        TextView title = Views.text(this, getString(R.string.ai_activity), 22, Views.INK, true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, WRAP, 1);
        tlp.setMargins(dp(10), 0, 0, 0);
        title.setLayoutParams(tlp);
        header.addView(title);
        root.addView(header);

        LinearLayout status = card(0);
        status.setLayoutParams(lp(12, 0));
        status.addView(infoRow(getString(R.string.ai_state),
                enabled ? getString(R.string.value_on) : getString(R.string.value_off)));
        status.addView(Views.divider(this));
        status.addView(infoRow(getString(R.string.ai_account),
                signedIn ? CloudClient.accountEmail(this) : getString(R.string.ai_not_signed_in)));
        status.addView(Views.divider(this));
        status.addView(infoRow(getString(R.string.ai_last_run),
                lastRun > 0 ? Dates.full(lastRun, isArabic()) : getString(R.string.ai_never_run)));
        if (!lastError.isEmpty()) {
            status.addView(Views.divider(this));
            status.addView(infoRow(getString(R.string.ai_last_error), lastErrorText));
        }
        status.addView(Views.divider(this));
        status.addView(infoRow(getString(R.string.ai_logged),
                getString(R.string.ai_logged_count, log.size(), posted)));
        root.addView(status);

        TextView hint = Views.text(this, getString(R.string.ai_activity_help), 12, Views.MUTED, false);
        hint.setLineSpacing(dp(2), 1f);
        hint.setPadding(dp(2), dp(8), dp(2), 0);
        root.addView(hint);

        root.addView(section(getString(R.string.ai_recent), null, null));
        LinearLayout listCard = card(0);
        if (log.isEmpty()) {
            TextView empty = Views.text(this, getString(R.string.ai_empty), 13, Views.MUTED, false);
            empty.setPadding(dp(14), dp(14), dp(14), dp(14));
            listCard.addView(empty);
        } else {
            boolean first = true;
            for (Db.AiLog e : log) {
                if (!first) listCard.addView(Views.divider(this));
                listCard.addView(aiLogRow(e));
                first = false;
            }
        }
        root.addView(listCard);

        TextView clear = Views.chip(this, getString(R.string.ai_clear), false);
        clear.setLayoutParams(lp(16, 0));
        clear.setOnClickListener(v -> confirmClearAi());
        root.addView(clear);

        setBody(root);
    }

    private View aiLogRow(Db.AiLog e) {
        LinearLayout row = Views.col(this);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        String merchant = e.merchant == null || e.merchant.isEmpty()
                ? getString(R.string.category_none) : e.merchant;
        row.addView(Views.text(this, merchant, 15, Views.INK, true));

        Cats.Group g = Cats.groupOf(e.categoryId);
        String label = g == null ? "" : (isArabic() ? g.ar : g.en) + " \u00B7 ";
        String category = label + catName(e.categoryId);
        int pct = (int) Math.round(e.confidence * 100);
        String state = e.applied ? getString(R.string.ai_posted) : getString(R.string.ai_kept_pending);
        String meta = category + " \u00B7 " + pct + "% \u00B7 " + state
                + " \u00B7 " + Dates.full(e.atMillis, isArabic());
        TextView metaView = Views.text(this, meta, 12, Views.MUTED, false);
        metaView.setLineSpacing(dp(2), 1f);
        metaView.setPadding(0, dp(3), 0, 0);
        row.addView(metaView);
        return row;
    }

    private void openAiActivity() {
        detailAi = true;
        detailCategory = null;
        detailGroup = null;
        show();
    }

    private String aiStatusValue() {
        String error = db.setting("aiLastError", "");
        if (!error.isEmpty()) return aiErrorText(error);
        int count = db.aiLogCount();
        return count > 0 ? getString(R.string.ai_count_value, count) : null;
    }

    private String aiErrorText(String code) {
        if ("not_configured".equals(code)) return getString(R.string.ai_error_not_configured);
        if ("signed_out".equals(code)) return getString(R.string.ai_error_signed_out);
        if ("quota".equals(code)) return getString(R.string.ai_error_quota);
        if ("rate".equals(code)) return getString(R.string.ai_error_rate);
        if ("server".equals(code)) return getString(R.string.ai_error_server);
        if ("network".equals(code)) return getString(R.string.ai_error_network);
        if (code.matches("[a-z0-9_]+")) return getString(R.string.ai_error_code, code);
        return getString(R.string.ai_error_failed);
    }

    private void confirmClearAi() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.ai_clear)
                .setMessage(R.string.ai_clear_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    db.clearAiAttempts();
                    db.clearAiLog();
                    db.setSetting("aiLastError", "");
                    db.setSetting("aiLastRun", "0");
                    db.setSetting("aiLastApplied", "0");
                    toast(R.string.ai_cleared);
                    show();
                })
                .show();
    }

    private View infoRow(String label, String value) {
        LinearLayout row = Views.row(this);
        row.setPadding(dp(14), dp(9), dp(14), dp(9));
        row.addView(Views.text(this, label, 13, Views.MUTED, false),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        TextView v = Views.text(this, value, 13, Views.INK, true);
        v.setGravity(Gravity.END);
        row.addView(v, new LinearLayout.LayoutParams(WRAP, WRAP));
        return row;
    }

    private void buildSettings() {
        LinearLayout root = Views.col(this);
        root.setPadding(dp(16), dp(12), dp(16), dp(88));
        root.addView(Views.text(this, getString(R.string.settings_title), 24, Views.INK, true));

        String cur = db.setting("currency", "OMR");
        boolean smsOn = "1".equals(db.setting("smsEnabled", "0"));

        root.addView(settingsSection(getString(R.string.section_general)));
        root.addView(rowsCard(
                settingRow(getString(R.string.language),
                        isArabic() ? getString(R.string.arabic) : getString(R.string.english),
                        this::languageDialog),
                settingRow(getString(R.string.main_currency), cur, this::currencyDialog),
                settingRow(getString(R.string.app_lock),
                        isAppLockEnabled() ? getString(R.string.value_on) : getString(R.string.value_off),
                        () -> toggleAppLock())
        ));

        root.addView(settingsSection(getString(R.string.section_cloud)));
        boolean cloudSignedIn = CloudClient.signedIn(this);
        root.addView(rowsCard(
                settingRow(getString(R.string.cloud_account),
                        cloudSignedIn ? CloudClient.accountEmail(this) : getString(R.string.value_off),
                        this::cloudAccountAction),
                settingRow(getString(R.string.cloud_ai),
                        "1".equals(db.setting("cloudAiEnabled", "0"))
                                ? getString(R.string.value_on) : getString(R.string.value_off),
                        this::toggleCloudAI),
                settingRow(getString(R.string.ai_activity), aiStatusValue(), this::openAiActivity),
                settingRow(getString(R.string.cloud_auto_sync),
                        "1".equals(db.setting("cloudSyncEnabled", "0"))
                                ? getString(R.string.value_on) : getString(R.string.value_off),
                        this::toggleCloudSync),
                settingRow(getString(R.string.cloud_sync), null, this::syncCloudNow),
                settingRow(getString(R.string.cloud_delete_data), null, this::confirmDeleteCloudData)
        ));
        TextView cloudPrivacy = Views.text(this, getString(R.string.cloud_privacy), 12, Views.MUTED, false);
        cloudPrivacy.setLineSpacing(dp(2), 1f);
        cloudPrivacy.setPadding(dp(2), dp(8), dp(2), 0);
        root.addView(cloudPrivacy);

        root.addView(settingsSection(getString(R.string.section_budget)));
        int catBudgets = 0;
        for (Map.Entry<String, Long> e : db.budgets().entrySet()) {
            if (!e.getKey().isEmpty() && e.getValue() > 0) catBudgets++;
        }
        final String catBudgetValue = catBudgets == 0 ? null : "" + catBudgets;
        root.addView(rowsCard(
                settingRow(getString(R.string.cycle_start),
                        "" + db.intSetting("cycleStartDay", 22), () ->
                                numberDialog(getString(R.string.cycle_start), "cycleStartDay", 1, 28, 22)),
                settingRow(getString(R.string.salary_day),
                        "" + db.intSetting("salaryDay", 18), () ->
                                numberDialog(getString(R.string.salary_day), "salaryDay", 1, 28, 18)),
                settingRow(getString(R.string.salary),
                        Money.format(db.longSetting("salaryMinor", 0), cur),
                        () -> amountDialog(getString(R.string.salary), "salaryMinor", false)),
                settingRow(getString(R.string.monthly_budget),
                        Money.format(db.budget(""), cur),
                        () -> amountDialog(getString(R.string.monthly_budget), "", true)),
                settingRow(getString(R.string.category_budgets), catBudgetValue,
                        this::categoryBudgetsDialog)
        ));

        root.addView(settingsSection(getString(R.string.section_sms)));
        root.addView(rowsCard(
                settingRow(getString(R.string.sms_enable),
                        smsOn ? getString(R.string.value_on) : getString(R.string.value_off),
                        () -> {
                            if (smsOn) {
                                db.setSetting("smsEnabled", "0");
                                show();
                            } else {
                                ensureSms(() -> {
                                    db.setSetting("smsEnabled", "1");
                                    show();
                                });
                            }
                        }),
                settingRow(getString(R.string.sms_scan), null, () -> ensureSms(this::scan))
        ));

        TextView privacy = Views.text(this, getString(R.string.sms_privacy), 12, Views.MUTED, false);
        privacy.setLineSpacing(dp(2), 1f);
        privacy.setPadding(dp(2), dp(8), dp(2), 0);
        root.addView(privacy);

        root.addView(settingsSection(getString(R.string.section_data)));
        root.addView(rowsCard(
                settingRow(getString(R.string.load_sample), null, () -> {
                    db.loadSample();
                    scheduleCloudSyncIfEnabled();
                    toast(R.string.sample_loaded);
                    show();
                }),
                settingRow(getString(R.string.delete_samples), null, this::confirmDeleteSamples)
        ));


        setBody(root);
    }

    private void cloudConfigDialog() {
        EditText projectUrl = new EditText(this);
        projectUrl.setSingleLine(true);
        projectUrl.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        projectUrl.setHint(getString(R.string.cloud_url_hint));
        projectUrl.setText(CloudClient.effectiveUrl(db));

        EditText publishableKey = new EditText(this);
        publishableKey.setSingleLine(true);
        publishableKey.setInputType(InputType.TYPE_CLASS_TEXT);
        publishableKey.setHint(getString(R.string.cloud_key_hint));
        publishableKey.setText(CloudClient.effectiveKey(db));

        LinearLayout form = Views.col(this);
        form.setPadding(dp(20), dp(6), dp(20), 0);
        form.addView(projectUrl);
        form.addView(publishableKey);
        new AlertDialog.Builder(this)
                .setTitle(R.string.cloud_setup)
                .setMessage(R.string.cloud_setup_help)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (dialog, which) -> {
                    try {
                        String previousUrl = db.setting("cloudUrl", "");
                        String previousKey = db.setting("cloudPublishableKey", "");
                        CloudClient.saveConfig(db, projectUrl.getText().toString(),
                                publishableKey.getText().toString());
                        if (!previousUrl.equals(db.setting("cloudUrl", ""))
                                || !previousKey.equals(db.setting("cloudPublishableKey", ""))) {
                            CloudClient.signOut(this);
                            CloudAIWorker.cancel(this);
                            CloudSyncWorker.cancel(this);
                            db.clearAiAttempts();
                            db.setSetting("cloudAiEnabled", "0");
                            db.setSetting("cloudSyncEnabled", "0");
                        }
                        toast(R.string.cloud_config_saved);
                        show();
                    } catch (Exception e) {
                        toast(e.getMessage() == null ? getString(R.string.cloud_config_invalid) : e.getMessage());
                    }
                })
                .show();
    }

    private void cloudAccountAction() {
        if (!CloudClient.configured(db)) {
            cloudConfigDialog();
            return;
        }
        if (CloudClient.signedIn(this)) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.cloud_account)
                    .setMessage(CloudClient.accountEmail(this))
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.cloud_sign_out, (dialog, which) -> {
                        CloudClient.signOut(this);
                        CloudAIWorker.cancel(this);
                        CloudSyncWorker.cancel(this);
                        db.clearAiAttempts();
                        db.setSetting("cloudAiEnabled", "0");
                        db.setSetting("cloudSyncEnabled", "0");
                        show();
                    })
                    .show();
            return;
        }
        String[] options = {getString(R.string.cloud_sign_in), getString(R.string.cloud_create_account)};
        new AlertDialog.Builder(this)
                .setTitle(R.string.cloud_account)
                .setItems(options, (dialog, which) -> cloudCredentialsDialog(which == 1))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void cloudCredentialsDialog(boolean createAccount) {
        EditText email = new EditText(this);
        email.setSingleLine(true);
        email.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        email.setHint(getString(R.string.cloud_email_hint));
        EditText password = new EditText(this);
        password.setSingleLine(true);
        password.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        password.setHint(getString(R.string.cloud_password_hint));
        LinearLayout form = Views.col(this);
        form.setPadding(dp(20), dp(6), dp(20), 0);
        form.addView(email);
        form.addView(password);
        new AlertDialog.Builder(this)
                .setTitle(createAccount ? R.string.cloud_create_account : R.string.cloud_sign_in)
                .setView(form)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(createAccount ? R.string.cloud_create_account : R.string.cloud_sign_in,
                        (dialog, which) -> runCloudAuth(createAccount,
                                email.getText().toString().trim(), password.getText().toString()))
                .show();
    }

    private void runCloudAuth(boolean createAccount, String email, String password) {
        toast(R.string.cloud_connecting);
        cloudExecutor.execute(() -> {
            String message;
            boolean success = false;
            try {
                if (createAccount) CloudClient.signUp(this, db, email, password);
                else CloudClient.signIn(this, db, email, password);
                success = true;
                message = getString(R.string.cloud_signed_in);
            } catch (Exception e) {
                message = e.getMessage() == null ? getString(R.string.cloud_failed) : e.getMessage();
            }
            final boolean authenticated = success;
            final String result = message;
            runOnUiThread(() -> {
                toast(result);
                if (authenticated) show();
            });
        });
    }

    private void toggleCloudAI() {
        if ("1".equals(db.setting("cloudAiEnabled", "0"))) {
            db.setSetting("cloudAiEnabled", "0");
            show();
            return;
        }
        if (!CloudClient.configured(db) || !CloudClient.signedIn(this)) {
            toast(R.string.cloud_sign_in_first);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.cloud_ai)
                .setMessage(R.string.cloud_ai_consent)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, (dialog, which) -> {
                    db.setSetting("cloudAiEnabled", "1");
                    db.setSetting("aiLastError", "");
                    db.clearAiAttempts();
                    show();
                    CloudAIWorker.enqueue(this);
                })
                .show();
    }

    private void syncCloudNow() {
        if (!CloudClient.configured(db) || !CloudClient.signedIn(this)) {
            toast(R.string.cloud_sign_in_first);
            return;
        }
        if (!"1".equals(db.setting("cloudSyncEnabled", "0"))) {
            new AlertDialog.Builder(this)
                    .setTitle(R.string.cloud_sync)
                    .setMessage(R.string.cloud_sync_consent)
                    .setNegativeButton(R.string.cancel, null)
                    .setPositiveButton(R.string.ok, (dialog, which) -> {
                        db.setSetting("cloudSyncEnabled", "1");
                        runCloudSync();
                    })
                    .show();
        } else {
            runCloudSync();
        }
    }

    private void toggleCloudSync() {
        if ("1".equals(db.setting("cloudSyncEnabled", "0"))) {
            db.setSetting("cloudSyncEnabled", "0");
            show();
            return;
        }
        if (!CloudClient.configured(db) || !CloudClient.signedIn(this)) {
            toast(R.string.cloud_sign_in_first);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.cloud_auto_sync)
                .setMessage(R.string.cloud_sync_consent)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, (dialog, which) -> {
                    db.setSetting("cloudSyncEnabled", "1");
                    show();
                    CloudSyncWorker.enqueue(this);
                })
                .show();
    }

    private void runCloudSync() {
        toast(R.string.cloud_syncing);
        cloudExecutor.execute(() -> {
            String result;
            try {
                int uploaded = new CloudClient(this, db).sync();
                result = getString(R.string.cloud_sync_done, uploaded);
            } catch (Exception e) {
                result = e.getMessage() == null ? getString(R.string.cloud_failed) : e.getMessage();
            }
            final String message = result;
            runOnUiThread(() -> toast(message));
        });
    }

    private void confirmDeleteCloudData() {
        if (!CloudClient.configured(db) || !CloudClient.signedIn(this)) {
            toast(R.string.cloud_sign_in_first);
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.cloud_delete_data)
                .setMessage(R.string.cloud_delete_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    CloudAIWorker.cancel(this);
                    CloudSyncWorker.cancel(this);
                    cloudExecutor.execute(() -> {
                        String message;
                        try {
                            new CloudClient(this, db).deleteAllCloudData();
                            db.setSetting("cloudAiEnabled", "0");
                            db.setSetting("cloudSyncEnabled", "0");
                            message = getString(R.string.cloud_deleted);
                        } catch (Exception e) {
                            message = e.getMessage() == null ? getString(R.string.cloud_failed) : e.getMessage();
                        }
                        final String result = message;
                        runOnUiThread(() -> toast(result));
                    });
                })
                .show();
    }

    private View settingsSection(String title) {
        TextView t = Views.text(this, title, 11, Views.MUTED, true);
        t.setAllCaps(true);
        t.setLayoutParams(lp(20, 8));
        return t;
    }

    private LinearLayout rowsCard(View... rows) {
        LinearLayout card = Views.col(this);
        card.setBackground(Views.round(Views.WHITE, 16, this));
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) card.addView(Views.divider(this));
            card.addView(rows[i]);
        }
        return card;
    }

    private View settingRow(String label, String value, Runnable click) {
        LinearLayout row = Views.row(this);
        row.setPadding(dp(14), dp(13), dp(14), dp(13));
        row.addView(Views.text(this, label, 15, Views.INK, false),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        if (value != null && !value.isEmpty()) {
            TextView v = Views.text(this, value, 13, Views.MUTED, false);
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(WRAP, WRAP);
            p.setMargins(dp(8), 0, dp(6), 0);
            row.addView(v, p);
        }
        row.addView(Views.text(this, getResources().getConfiguration().getLayoutDirection()
                == View.LAYOUT_DIRECTION_RTL ? "\u2039" : "\u203A", 18, Views.MUTED, false));
        row.setClickable(true);
        row.setOnClickListener(v -> click.run());
        return row;
    }

    // ------------------------------------------------------------------ dialogs

    private void languageDialog() {
        String[] items = {getString(R.string.english), getString(R.string.arabic)};
        int checked = isArabic() ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle(R.string.language)
                .setSingleChoiceItems(items, checked, (d, which) -> {
                    d.dismiss();
                    AppCompatDelegate.setApplicationLocales(
                            LocaleListCompat.forLanguageTags(which == 0 ? "en" : "ar"));
                })
                .show();
    }

    private void currencyDialog() {
        String[] currencies = Money.currencies();
        String current = db.setting("currency", "OMR");
        int checked = 0;
        for (int i = 0; i < currencies.length; i++) if (currencies[i].equals(current)) checked = i;
        new AlertDialog.Builder(this)
                .setTitle(R.string.main_currency)
                .setSingleChoiceItems(currencies, checked, (d, which) -> {
                    db.setSetting("currency", currencies[which]);
                    scheduleCloudSyncIfEnabled();
                    d.dismiss();
                    show();
                })
                .show();
    }

    private void numberDialog(String title, String key, int min, int max, int def) {
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setText("" + db.intSetting(key, def));
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(wrapView(input))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    try {
                        int v = Integer.parseInt(input.getText().toString().trim());
                        v = Math.max(min, Math.min(max, v));
                        db.setSetting(key, "" + v);
                        scheduleCloudSyncIfEnabled();
                        show();
                    } catch (Exception e) {
                        toast(R.string.invalid_number);
                    }
                })
                .show();
    }

    private void categoryBudgetsDialog() {
        String currency = db.setting("currency", "OMR");
        final List<String> ids = new ArrayList<>();
        final List<String> labels = new ArrayList<>();
        for (Model.Category c : db.categories()) {
            if (Cats.isIncome(c.id) || Cats.isTransfer(c.id)) continue;
            ids.add(c.id);
            long budget = db.budget(c.id);
            String name = isArabic() ? c.nameAr : c.nameEn;
            labels.add(budget > 0 ? name + "  \u00B7  " + Money.plain(budget, currency) : name);
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.category_budgets)
                .setItems(labels.toArray(new String[0]), (d, which) ->
                        amountDialog(catName(ids.get(which)), ids.get(which), true))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void amountDialog(String title, String key, boolean isBudget) {
        String currency = db.setting("currency", "OMR");
        EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        long current = isBudget ? db.budget(key) : db.longSetting(key, 0);
        input.setText(current > 0 ? Money.plain(current, currency) : "");
        input.setHint(R.string.budget_hint);
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setView(wrapView(input))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String text = input.getText().toString().trim();
                    long value = text.isEmpty() ? 0 : Money.parse(text, currency);
                    if (value < 0) {
                        toast(R.string.invalid_amount);
                        return;
                    }
                    if (isBudget) db.setBudget(key, value);
                    else db.setSetting(key, "" + value);
                    scheduleCloudSyncIfEnabled();
                    show();
                })
                .show();
    }

    private View wrapView(View v) {
        LinearLayout box = Views.col(this);
        box.setPadding(dp(20), dp(6), dp(20), 0);
        box.addView(v);
        return box;
    }

    private void scheduleCloudSyncIfEnabled() {
        if ("1".equals(db.setting("cloudSyncEnabled", "0"))
                && CloudClient.configured(db) && CloudClient.signedIn(this)) {
            CloudSyncWorker.enqueue(this);
        }
    }

    private void confirmDeleteSamples() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.delete_samples)
                .setMessage(R.string.delete_samples_confirm)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    int removed = db.deleteSampleData();
                    if (removed > 0) scheduleCloudSyncIfEnabled();
                    toast(getString(R.string.samples_deleted, removed));
                    show();
                })
                .show();
    }

    // ------------------------------------------------------------------ sms

    private boolean hasSmsPermission() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureSms(Runnable then) {
        if (hasSmsPermission()) {
            then.run();
            return;
        }
        pendingSms = then;
        requestPermissions(new String[]{Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS},
                REQ_SMS);
    }

    private void scan() {
        toast(R.string.sms_scanning);
        new Thread(() -> {
            final int imported = Inbox.scan(this, db);
            runOnUiThread(() -> {
                toast(getString(R.string.sms_scan_done, imported, 0));
                show();
            });
        }).start();
    }

    // ------------------------------------------------------------------ shared

    public Db db() {
        return db;
    }

    public boolean isArabic() {
        android.content.res.Configuration c = getResources().getConfiguration();
        if (c.getLocales().isEmpty()) return false;
        return "ar".equals(c.getLocales().get(0).getLanguage());
    }

    public String catName(String id) {
        String name = db.categoryName(id, isArabic());
        return name.isEmpty() ? getString(R.string.category_none) : name;
    }

    public void openEdit(long id) {
        Intent i = new Intent(this, EditActivity.class);
        i.putExtra("id", id);
        startActivity(i);
    }

    public void confirmDelete(Model.Txn t) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.confirm_delete_title)
                .setMessage(R.string.confirm_delete_msg)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    db.deleteTxn(t.id);
                    toast(R.string.toast_deleted);
                    show();
                })
                .show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "1.0";
        }
    }

    private long valueOrZero(Long v) {
        return v == null ? 0 : v;
    }

    private int dp(float d) {
        return Views.dp(this, d);
    }

    private LinearLayout.LayoutParams lp(int top, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH, WRAP);
        p.topMargin = dp(top);
        p.bottomMargin = dp(bottom);
        return p;
    }

    private View section(String title, String action, Runnable click) {
        LinearLayout row = Views.row(this);
        row.setLayoutParams(lp(20, 8));
        row.addView(Views.text(this, title, 16, Views.INK, true),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        if (action != null) {
            TextView a = Views.text(this, action, 13, Views.GREEN, true);
            a.setPadding(dp(8), dp(4), 0, dp(4));
            a.setClickable(true);
            a.setOnClickListener(v -> click.run());
            row.addView(a);
        }
        return row;
    }

    private LinearLayout card(int padding) {
        LinearLayout c = Views.col(this);
        c.setBackground(Views.round(Views.WHITE, 16, this));
        c.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        return c;
    }

    private void toast(int res) {
        Toast.makeText(this, res, Toast.LENGTH_SHORT).show();
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }
}
