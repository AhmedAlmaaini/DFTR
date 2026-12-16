package om.dftr;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** Add or edit one transaction. */
public class EditActivity extends AppCompatActivity {

    private Db db;
    private Model.Txn txn;
    private boolean editing;

    private final List<String> catIds = new ArrayList<>();
    private final List<String> catNames = new ArrayList<>();

    private EditText amount;
    private EditText merchant;
    private EditText note;
    private Spinner category;
    private TextView dateView;
    private TextView delete;

    private String kind = "EXPENSE";
    private String currency = "OMR";
    private long selectedAt;

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_edit);
        db = new Db(this);

        long id = getIntent().getLongExtra("id", 0);
        Model.Txn loaded = id > 0 ? db.txn(id) : null;
        editing = loaded != null;
        txn = editing ? loaded : new Model.Txn();
        currency = editing ? txn.currency : db.setting("currency", "OMR");
        kind = editing ? txn.kind : "EXPENSE";
        selectedAt = editing ? txn.atMillis : System.currentTimeMillis();

        amount = findViewById(R.id.amount);
        merchant = findViewById(R.id.merchant);
        note = findViewById(R.id.note);
        category = findViewById(R.id.category);
        dateView = findViewById(R.id.date);
        delete = findViewById(R.id.delete);

        TextView title = findViewById(R.id.title);
        title.setText(editing ? R.string.edit_edit_title : R.string.edit_add_title);
        delete.setVisibility(editing ? View.VISIBLE : View.GONE);

        if (editing) amount.setText(Money.plain(Math.abs(txn.amountMinor), txn.currency));
        merchant.setText(txn.merchant);
        note.setText(txn.note);
        dateView.setText(Dates.full(selectedAt, isArabic()));

        findViewById(R.id.back).setOnClickListener(v -> finish());
        ((TextView) findViewById(R.id.back)).setText(isArabic() ? "\u2192" : "\u2190");

        // keep the form below the status bar
        View rootScroll = findViewById(R.id.title).getRootView().findViewById(android.R.id.content);
        if (rootScroll instanceof ViewGroup && ((ViewGroup) rootScroll).getChildCount() > 0) {
            View child = ((ViewGroup) rootScroll).getChildAt(0);
            if (child instanceof ScrollView) {
                ((ScrollView) child).setClipToPadding(false);
            }
            child.setOnApplyWindowInsetsListener((v, insets) -> {
                v.setPadding(v.getPaddingStart(), insets.getSystemWindowInsetTop() + dp(16), v.getPaddingEnd(), v.getPaddingBottom());
                return insets;
            });
            child.requestApplyInsets();
        }
        findViewById(R.id.save).setOnClickListener(v -> save());
        findViewById(R.id.paste).setOnClickListener(v -> paste());
        findViewById(R.id.type_expense).setOnClickListener(v -> setKind("EXPENSE"));
        findViewById(R.id.type_income).setOnClickListener(v -> setKind("INCOME"));
        findViewById(R.id.type_transfer).setOnClickListener(v -> setKind("TRANSFER"));
        dateView.setOnClickListener(v -> pickDate());
        delete.setOnClickListener(v -> confirmDelete());

        setKind(kind);
        if (editing) selectCategory(txn.categoryId);
    }

    private void setKind(String k) {
        kind = k;
        styleType(R.id.type_expense, "EXPENSE".equals(k));
        styleType(R.id.type_income, "INCOME".equals(k));
        styleType(R.id.type_transfer, "TRANSFER".equals(k));
        fillCategories();
    }

    private void styleType(int id, boolean active) {
        TextView v = findViewById(id);
        v.setTextColor(active ? Views.WHITE : Views.GREEN);
        v.setBackground(Views.round(active ? Views.GREEN : Views.SOFT_GREEN, 12, this));
        v.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
    }

    private void fillCategories() {
        catIds.clear();
        catNames.clear();
        List<Model.Category> all = db.categories();
        all.sort((a, b) -> Integer.compare(Cats.orderIndex(a.id), Cats.orderIndex(b.id)));
        for (Model.Category c : all) {
            boolean income = Cats.isIncome(c.id);
            boolean transfer = Cats.isTransfer(c.id);
            boolean keep;
            if ("INCOME".equals(kind)) keep = income;
            else if ("TRANSFER".equals(kind)) keep = transfer;
            else keep = !income && !transfer;
            if (!keep) continue;
            String name = isArabic() ? c.nameAr : c.nameEn;
            Cats.Group g = Cats.groupOf(c.id);
            if (c.parentId != null && !c.parentId.isEmpty() && g != null) {
                name = (isArabic() ? g.ar : g.en) + " \u00B7 " + name;
            }
            catIds.add(c.id);
            catNames.add(name);
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, catNames);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        category.setAdapter(adapter);
    }

    private void selectCategory(String id) {
        int index = catIds.indexOf(id);
        if (index >= 0) category.setSelection(index);
    }

    private void pickDate() {
        LocalDate d = Instant.ofEpochMilli(selectedAt).atZone(Dates.zone()).toLocalDate();
        new DatePickerDialog(this, (view, year, month, day) -> {
            selectedAt = Dates.atDate(year, month + 1, day);
            dateView.setText(Dates.full(selectedAt, isArabic()));
        }, d.getYear(), d.getMonthValue() - 1, d.getDayOfMonth()).show();
    }

    private void paste() {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm == null || !cm.hasPrimaryClip() || cm.getPrimaryClip() == null
                || cm.getPrimaryClip().getItemCount() == 0) {
            toast(R.string.paste_empty);
            return;
        }
        CharSequence text = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
        Model.Txn parsed = SmsParser.parse(text.toString(), "", System.currentTimeMillis());
        if (parsed == null) {
            toast(R.string.paste_failed);
            return;
        }
        currency = parsed.currency;
        amount.setText(Money.plain(Math.abs(parsed.amountMinor), currency));
        merchant.setText(parsed.merchant);
        setKind(parsed.kind);
        selectCategory(parsed.categoryId);
    }

    private void save() {
        long minor = Money.parse(amount.getText().toString(), currency);
        if (minor <= 0) {
            toast(R.string.invalid_amount);
            return;
        }

        if ("TRANSFER".equals(kind)) {
            long sign = editing && txn.amountMinor > 0 ? 1 : -1;
            txn.amountMinor = sign * minor;
        } else {
            txn.amountMinor = minor;
        }
        txn.kind = kind;
        txn.currency = currency;
        txn.merchant = merchant.getText().toString().trim();
        txn.note = note.getText().toString().trim();
        int pos = category.getSelectedItemPosition();
        txn.categoryId = pos >= 0 && pos < catIds.size() ? catIds.get(pos) : "";
        txn.atMillis = selectedAt;
        txn.status = "POSTED";
        if (!editing) {
            txn.smsBody = "";
            txn.smsKey = "";
            txn.last4 = "";
        }

        db.insertTxn(txn);
        if ("EXPENSE".equals(txn.kind)) {
            db.saveMerchantRule(txn.merchant, txn.categoryId);
            db.applyRuleToPending(txn.merchant, txn.categoryId);
        }
        if ("1".equals(db.setting("cloudSyncEnabled", "0"))
                && CloudClient.configured(db) && CloudClient.signedIn(this)) {
            CloudSyncWorker.enqueue(this);
        }
        toast(R.string.saved);
        finish();
    }

    private void confirmDelete() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.confirm_delete_title)
                .setMessage(R.string.confirm_delete_msg)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    db.deleteTxn(txn.id);
                    if ("1".equals(db.setting("cloudSyncEnabled", "0"))
                            && CloudClient.configured(db) && CloudClient.signedIn(this)) {
                        CloudSyncWorker.enqueue(this);
                    }
                    toast(R.string.toast_deleted);
                    finish();
                })
                .show();
    }

    private boolean isArabic() {
        android.content.res.Configuration c = getResources().getConfiguration();
        if (c.getLocales().isEmpty()) return false;
        return "ar".equals(c.getLocales().get(0).getLanguage());
    }

    private void toast(int res) {
        Toast.makeText(this, res, Toast.LENGTH_SHORT).show();
    }
}
