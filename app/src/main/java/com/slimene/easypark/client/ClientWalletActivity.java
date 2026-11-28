package com.slimene.easypark.client;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.chip.ChipGroup;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.slimene.easypark.R;
import com.slimene.easypark.model.Ticket;
import com.slimene.easypark.model.TopUp;
import com.slimene.easypark.utils.CardValidator;
import com.slimene.easypark.utils.FakePaymentGateway;
import com.slimene.easypark.utils.MoneyFormat;
import com.slimene.easypark.utils.NavigationHelper;
import com.slimene.easypark.utils.PaymentGateway;
import com.slimene.easypark.utils.RoleGuard;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class ClientWalletActivity extends AppCompatActivity {

    private TextView tvCurrentBalance, tvEmptyTransactions;
    private TextInputLayout tilCardholderName, tilCardNumber, tilExpiryDate, tilCvv, tilAmount;
    private EditText etCardholderName, etCardNumber, etExpiryDate, etCvv, etAmount;
    private ChipGroup chipGroupAmounts;
    private Button btnRecharge;
    private ProgressBar progressBar;
    private RecyclerView rvTransactions;

    private FirebaseAuth mAuth;
    private FirebaseFirestore db;
    private final PaymentGateway paymentGateway = new FakePaymentGateway();

    private ListenerRegistration balanceListener;
    private ListenerRegistration topUpsListener;
    private ListenerRegistration ticketsListener;

    private double currentBalance = 0.0;
    private List<TopUp> loadedTopUps = new ArrayList<>();
    private List<Ticket> loadedTickets = new ArrayList<>();
    private List<WalletTxItem> transactionItems = new ArrayList<>();
    private TxAdapter adapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_client_wallet);

        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();

        RoleGuard.require(this, "client");

        MaterialToolbar toolbar = findViewById(R.id.toolbar);

        tvCurrentBalance = findViewById(R.id.tvCurrentBalance);
        tvEmptyTransactions = findViewById(R.id.tvEmptyTransactions);

        tilCardholderName = findViewById(R.id.tilCardholderName);
        tilCardNumber = findViewById(R.id.tilCardNumber);
        tilExpiryDate = findViewById(R.id.tilExpiryDate);
        tilCvv = findViewById(R.id.tilCvv);
        tilAmount = findViewById(R.id.tilAmount);

        etCardholderName = findViewById(R.id.etCardholderName);
        etCardNumber = findViewById(R.id.etCardNumber);
        etExpiryDate = findViewById(R.id.etExpiryDate);
        etCvv = findViewById(R.id.etCvv);
        etAmount = findViewById(R.id.etAmount);

        chipGroupAmounts = findViewById(R.id.chipGroupAmounts);
        btnRecharge = findViewById(R.id.btnRecharge);
        progressBar = findViewById(R.id.progressBar);
        rvTransactions = findViewById(R.id.rvTransactions);

        rvTransactions.setLayoutManager(new LinearLayoutManager(this));
        adapter = new TxAdapter();
        rvTransactions.setAdapter(adapter);

        BottomNavigationView bottomNav = findViewById(R.id.bottomNavigation);

        boolean isDetail = getIntent().getBooleanExtra("is_detail", false);
        if (isDetail) {
            bottomNav.setVisibility(View.GONE);
            toolbar.setNavigationOnClickListener(v -> finish());
        } else {
            bottomNav.setVisibility(View.VISIBLE);
            NavigationHelper.setupBottomNavigation(this, R.id.nav_wallet, false);
        }

        setupFormattersAndChips();
        btnRecharge.setOnClickListener(v -> performRecharge());
    }

    @Override
    protected void onStart() {
        super.onStart();
        listenCurrentBalance();
        listenTransactions();
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean isDetail = getIntent().getBooleanExtra("is_detail", false);
        if (!isDetail) {
            NavigationHelper.setupBottomNavigation(this, R.id.nav_wallet, false);
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (balanceListener != null) {
            balanceListener.remove();
            balanceListener = null;
        }
        if (topUpsListener != null) {
            topUpsListener.remove();
            topUpsListener = null;
        }
        if (ticketsListener != null) {
            ticketsListener.remove();
            ticketsListener = null;
        }
    }

    private void setupFormattersAndChips() {
        etCardNumber.addTextChangedListener(new TextWatcher() {
            private boolean isFormatting = false;
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override
            public void afterTextChanged(Editable s) {
                if (isFormatting) return;
                isFormatting = true;

                String clean = s.toString().replaceAll("\\s+", "");
                StringBuilder formatted = new StringBuilder();

                for (int i = 0; i < clean.length(); i++) {
                    if (i > 0 && i % 4 == 0) {
                        formatted.append(" ");
                    }
                    formatted.append(clean.charAt(i));
                }

                s.replace(0, s.length(), formatted.toString());
                isFormatting = false;
            }
        });

        chipGroupAmounts.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (checkedIds.contains(R.id.chip10)) {
                etAmount.setText("10");
            } else if (checkedIds.contains(R.id.chip20)) {
                etAmount.setText("20");
            } else if (checkedIds.contains(R.id.chip50)) {
                etAmount.setText("50");
            }
        });
    }

    private void listenCurrentBalance() {
        if (mAuth.getCurrentUser() == null) return;
        String uid = mAuth.getCurrentUser().getUid();

        balanceListener = db.collection("users").document(uid)
                .addSnapshotListener((snapshot, error) -> {
                    if (snapshot != null && snapshot.exists()) {
                        Double balance = snapshot.getDouble("balance");
                        currentBalance = balance != null ? balance : 0.0;
                        long balanceMillimes = Math.round(currentBalance * 1000.0);
                        tvCurrentBalance.setText(MoneyFormat.format(balanceMillimes));
                    }
                });
    }

    private void listenTransactions() {
        if (mAuth.getCurrentUser() == null) return;
        String uid = mAuth.getCurrentUser().getUid();

        topUpsListener = db.collection("top_ups").whereEqualTo("clientId", uid)
                .addSnapshotListener((snapshot, error) -> {
                    if (snapshot != null) {
                        loadedTopUps.clear();
                        for (DocumentSnapshot doc : snapshot.getDocuments()) {
                            TopUp tu = doc.toObject(TopUp.class);
                            if (tu != null) loadedTopUps.add(tu);
                        }
                        mergeAndRenderTransactions();
                    }
                });

        ticketsListener = db.collection("tickets").whereEqualTo("clientId", uid)
                .addSnapshotListener((snapshot, error) -> {
                    if (snapshot != null) {
                        loadedTickets.clear();
                        for (DocumentSnapshot doc : snapshot.getDocuments()) {
                            Ticket t = doc.toObject(Ticket.class);
                            if (t != null) loadedTickets.add(t);
                        }
                        mergeAndRenderTransactions();
                    }
                });
    }

    private void mergeAndRenderTransactions() {
        transactionItems.clear();

        for (TopUp tu : loadedTopUps) {
            String card4 = tu.getCardLast4() != null ? tu.getCardLast4() : "••••";
            long amountMillimes = Math.round(tu.getAmount() * 1000.0);
            transactionItems.add(new WalletTxItem("Recharge (Carte •••• " + card4 + ")", tu.getTimestamp(), amountMillimes, true));
        }

        for (Ticket tk : loadedTickets) {
            String source = tk.getSource() != null ? tk.getSource() : "";
            boolean isWalletPayment = "client_wallet".equalsIgnoreCase(source) || "wallet".equalsIgnoreCase(source) || "agent_wallet".equalsIgnoreCase(source);
            if (!isWalletPayment && !source.isEmpty()) {
                continue;
            }

            long amountMillimes = tk.getAmountMillimes() != null ? tk.getAmountMillimes() : Math.round(tk.getTotalAmount() * 1000.0);
            String spot = tk.getSpotId() != null ? tk.getSpotId() : "--";
            transactionItems.add(new WalletTxItem("Paiement Stationnement " + spot, tk.getTimestamp(), amountMillimes, false));
        }

        Collections.sort(transactionItems, (a, b) -> Long.compare(b.timestamp, a.timestamp));

        if (transactionItems.isEmpty()) {
            tvEmptyTransactions.setVisibility(View.VISIBLE);
            rvTransactions.setVisibility(View.GONE);
        } else {
            tvEmptyTransactions.setVisibility(View.GONE);
            rvTransactions.setVisibility(View.VISIBLE);
        }
        adapter.submitList(new ArrayList<>(transactionItems));
    }

    private void performRecharge() {
        clearErrors();

        String name = etCardholderName.getText().toString().trim();
        String number = etCardNumber.getText().toString().trim();
        String expiry = etExpiryDate.getText().toString().trim();
        String cvv = etCvv.getText().toString().trim();
        String amountStr = etAmount.getText().toString().trim();

        boolean isValid = true;

        if (TextUtils.isEmpty(name)) {
            tilCardholderName.setError("Le nom du titulaire est requis");
            isValid = false;
        }

        String cleanNumber = number.replaceAll("\\s+", "");
        if (TextUtils.isEmpty(cleanNumber) || cleanNumber.length() < 4) {
            tilCardNumber.setError("Veuillez saisir un numéro de carte (au moins 4 chiffres)");
            isValid = false;
        }

        if (!CardValidator.isValidExpiry(expiry)) {
            tilExpiryDate.setError("Date d'expiration invalide (MM/YY)");
            isValid = false;
        }

        if (!CardValidator.isValidCvv(number, cvv)) {
            tilCvv.setError("CVV invalide (3 chiffres)");
            isValid = false;
        }

        double amount = 0.0;
        try {
            amount = Double.parseDouble(amountStr);
            if (amount <= 0) {
                tilAmount.setError("Le montant doit être supérieur à 0");
                isValid = false;
            }
        } catch (NumberFormatException e) {
            tilAmount.setError("Montant invalide");
            isValid = false;
        }

        if (!isValid) return;

        final double finalAmount = amount;
        setLoading(true);

        paymentGateway.processPayment(name, number, expiry, cvv, amount, new PaymentGateway.PaymentCallback() {
            @Override
            public void onSuccess() {
                executeTopUpBatch(number, finalAmount);
            }

            @Override
            public void onFailure(String errorMessage) {
                setLoading(false);
                Toast.makeText(ClientWalletActivity.this, "Échec du paiement: " + errorMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void executeTopUpBatch(String cardNumber, double amount) {
        if (mAuth.getCurrentUser() == null) return;
        String uid = mAuth.getCurrentUser().getUid();

        String cleanNumber = cardNumber.replaceAll("\\s+", "");
        String last4 = cleanNumber.length() >= 4 ? cleanNumber.substring(cleanNumber.length() - 4) : "0000";

        db.runTransaction(transaction -> {
            DocumentReference userRef = db.collection("users").document(uid);
            DocumentSnapshot snapshot = transaction.get(userRef);

            Double balance = snapshot.getDouble("balance");
            double currentBal = balance != null ? balance : 0.0;
            double newBalance = currentBal + amount;

            transaction.update(userRef, "balance", newBalance);

            String topUpId = db.collection("top_ups").document().getId();
            DocumentReference topUpRef = db.collection("top_ups").document(topUpId);

            TopUp topUp = new TopUp(topUpId, uid, amount, last4, System.currentTimeMillis());
            transaction.set(topUpRef, topUp);

            return null;
        }).addOnSuccessListener(aVoid -> {
            setLoading(false);
            long amountMillimes = Math.round(amount * 1000.0);
            Snackbar.make(findViewById(android.R.id.content), "Recharge de " + MoneyFormat.format(amountMillimes) + " réussie !", Snackbar.LENGTH_LONG).show();
            clearInputs();
        }).addOnFailureListener(e -> {
            setLoading(false);
            Toast.makeText(ClientWalletActivity.this, "Erreur mise à jour portefeuille: " + e.getMessage(), Toast.LENGTH_LONG).show();
        });
    }

    private void clearErrors() {
        tilCardholderName.setError(null);
        tilCardNumber.setError(null);
        tilExpiryDate.setError(null);
        tilCvv.setError(null);
        tilAmount.setError(null);
    }

    private void clearInputs() {
        etCardholderName.setText("");
        etCardNumber.setText("");
        etExpiryDate.setText("");
        etCvv.setText("");
        etAmount.setText("");
        chipGroupAmounts.clearCheck();
    }

    private void setLoading(boolean isLoading) {
        if (isLoading) {
            progressBar.setVisibility(View.VISIBLE);
            btnRecharge.setEnabled(false);
        } else {
            progressBar.setVisibility(View.GONE);
            btnRecharge.setEnabled(true);
        }
    }

    private static class WalletTxItem {
        String title;
        long timestamp;
        long amountMillimes;
        boolean isPositive;

        WalletTxItem(String title, long timestamp, long amountMillimes, boolean isPositive) {
            this.title = title;
            this.timestamp = timestamp;
            this.amountMillimes = amountMillimes;
            this.isPositive = isPositive;
        }
    }

    private static final DiffUtil.ItemCallback<WalletTxItem> DIFF_CALLBACK = new DiffUtil.ItemCallback<WalletTxItem>() {
        @Override
        public boolean areItemsTheSame(@NonNull WalletTxItem oldItem, @NonNull WalletTxItem newItem) {
            return oldItem.timestamp == newItem.timestamp && Objects.equals(oldItem.title, newItem.title);
        }

        @Override
        public boolean areContentsTheSame(@NonNull WalletTxItem oldItem, @NonNull WalletTxItem newItem) {
            return oldItem.amountMillimes == newItem.amountMillimes &&
                   oldItem.isPositive == newItem.isPositive;
        }
    };

    private class TxAdapter extends ListAdapter<WalletTxItem, TxAdapter.ViewHolder> {
        private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault());

        public TxAdapter() {
            super(DIFF_CALLBACK);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_topup, parent, false);
            return new ViewHolder(v);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            WalletTxItem item = getItem(position);

            holder.tvTxTitle.setText(item.title);
            holder.tvTxDate.setText(dateFormat.format(new Date(item.timestamp)));

            if (item.isPositive) {
                holder.tvTxAmount.setText("+ " + MoneyFormat.format(item.amountMillimes));
                holder.tvTxAmount.setTextColor(0xFF16A34A);
                holder.ivTxIcon.setImageResource(R.drawable.ic_account_balance_wallet);
            } else {
                holder.tvTxAmount.setText("- " + MoneyFormat.format(item.amountMillimes));
                holder.tvTxAmount.setTextColor(0xFFB91C1C);
                holder.ivTxIcon.setImageResource(R.drawable.ic_receipt_long);
            }
        }

        class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvTxTitle, tvTxDate, tvTxAmount;
            ImageView ivTxIcon;

            public ViewHolder(@NonNull View itemView) {
                super(itemView);
                tvTxTitle = itemView.findViewById(R.id.tvTxTitle);
                tvTxDate = itemView.findViewById(R.id.tvTxDate);
                tvTxAmount = itemView.findViewById(R.id.tvTxAmount);
                ivTxIcon = itemView.findViewById(R.id.ivTxIcon);
            }
        }
    }
}
