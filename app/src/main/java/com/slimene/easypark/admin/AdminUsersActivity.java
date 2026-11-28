package com.slimene.easypark.admin;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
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
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.FirebaseApp;
import com.google.firebase.FirebaseOptions;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;
import com.slimene.easypark.R;
import com.slimene.easypark.model.User;
import com.slimene.easypark.repository.UserRepository;
import com.slimene.easypark.utils.MoneyFormat;
import com.slimene.easypark.utils.NavigationHelper;
import com.slimene.easypark.utils.RoleGuard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class AdminUsersActivity extends AppCompatActivity {

    public static final String SUPER_ADMIN_EMAIL = "admin@easypark.tn";

    private ProgressBar progressBar;
    private ExtendedFloatingActionButton fabAddAdmin;

    private UserAdapter adapter;
    private List<User> allUserList;
    private List<User> filteredUserList;

    private final UserRepository userRepository = new UserRepository();
    private FirebaseFirestore db;
    private FirebaseAuth mAuth;
    private String currentAdminUid = "";
    private String selectedTabRole = "client";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_users);

        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();

        RoleGuard.require(this, "admin");

        if (mAuth.getCurrentUser() != null) {
            currentAdminUid = mAuth.getCurrentUser().getUid();
        }

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        RecyclerView rvUsers = findViewById(R.id.rvUsers);
        progressBar = findViewById(R.id.progressBar);
        fabAddAdmin = findViewById(R.id.fabAddAdmin);

        MaterialButtonToggleGroup toggleGroupRole = findViewById(R.id.toggleGroupRole);
        toggleGroupRole.check(R.id.btnRoleClients);

        toggleGroupRole.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
            if (isChecked) {
                if (checkedId == R.id.btnRoleClients) {
                    selectedTabRole = "client";
                    fabAddAdmin.setVisibility(View.GONE);
                } else if (checkedId == R.id.btnRoleAdmins) {
                    selectedTabRole = "admin";
                    fabAddAdmin.setVisibility(isSuperAdmin() ? View.VISIBLE : View.GONE);
                }
                filterUsers();
            }
        });

        fabAddAdmin.setOnClickListener(v -> showAddAdminDialog());

        rvUsers.setLayoutManager(new LinearLayoutManager(this));
        allUserList = new ArrayList<>();
        filteredUserList = new ArrayList<>();
        adapter = new UserAdapter(this::onUserClicked);
        rvUsers.setAdapter(adapter);

        NavigationHelper.setupBottomNavigation(this, R.id.nav_admin_users, true);
    }

    private boolean isSuperAdmin() {
        FirebaseUser u = mAuth.getCurrentUser();
        return u != null && u.getEmail() != null && SUPER_ADMIN_EMAIL.equalsIgnoreCase(u.getEmail().trim());
    }

    @Override
    protected void onStart() {
        super.onStart();
        loadUsers();
    }

    @Override
    protected void onResume() {
        super.onResume();
        NavigationHelper.setupBottomNavigation(this, R.id.nav_admin_users, true);
    }

    private void loadUsers() {
        progressBar.setVisibility(View.VISIBLE);
        userRepository.loadUsersByRole("", "", new UserRepository.UsersCallback() {
            @Override
            public void onUsersLoaded(List<User> users) {
                progressBar.setVisibility(View.GONE);
                allUserList = users;
                filterUsers();
            }

            @Override
            public void onError(Exception e) {
                progressBar.setVisibility(View.GONE);
                Toast.makeText(AdminUsersActivity.this, "Erreur chargement: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void filterUsers() {
        filteredUserList = new ArrayList<>();

        for (User u : allUserList) {
            String role = u.getRole() != null ? u.getRole().trim().toLowerCase(Locale.US) : "client";

            if ("admin".equalsIgnoreCase(selectedTabRole)) {
                if ("admin".equals(role) || "agent".equals(role)) {
                    filteredUserList.add(u);
                }
            } else {
                if ("client".equals(role)) {
                    filteredUserList.add(u);
                }
            }
        }
        adapter.submitList(filteredUserList);
    }

    private void onUserClicked(User user) {
        FirebaseUser currentUser = mAuth.getCurrentUser();
        if ((user.getUid() != null && user.getUid().equals(currentAdminUid)) ||
            (currentUser != null && currentUser.getEmail() != null && currentUser.getEmail().equalsIgnoreCase(user.getEmail()))) {
            Snackbar.make(findViewById(android.R.id.content), "Vous ne pouvez pas modifier votre propre compte !", Snackbar.LENGTH_SHORT).show();
            return;
        }

        String role = user.getRole() != null ? user.getRole().trim().toLowerCase(Locale.US) : "client";
        boolean isStaffTarget = "admin".equals(role) || "agent".equals(role);

        if (isStaffTarget) {
            if (!isSuperAdmin()) {
                Snackbar.make(findViewById(android.R.id.content), "Seul le super-administrateur (admin@easypark.tn) peut gérer les comptes administrateurs.", Snackbar.LENGTH_LONG).show();
                return;
            }
        }

        boolean isCurrentlySuspended = user.isSuspended();
        String toggleSuspendTitle = isCurrentlySuspended ? "Réactiver le compte" : "Suspendre le compte";

        String[] options = new String[]{toggleSuspendTitle, "Supprimer le compte"};

        new MaterialAlertDialogBuilder(this)
                .setTitle("Gérer le compte : " + (user.getFullName() != null ? user.getFullName() : user.getEmail()))
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        toggleUserSuspension(user, !isCurrentlySuspended);
                    } else if (which == 1) {
                        confirmDeleteUser(user);
                    }
                })
                .setNegativeButton("Annuler", (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void confirmDeleteUser(User user) {
        new MaterialAlertDialogBuilder(this)
                .setTitle("Supprimer le compte")
                .setMessage("Êtes-vous sûr de vouloir supprimer définitivement le compte de " + user.getFullName() + " ? Cette action est irréversible.")
                .setPositiveButton("Supprimer", (dialog, which) -> deleteUserAccount(user))
                .setNegativeButton("Annuler", (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void deleteUserAccount(User user) {
        progressBar.setVisibility(View.VISIBLE);

        db.collection("users").document(user.getUid())
                .delete()
                .addOnSuccessListener(aVoid -> {
                    progressBar.setVisibility(View.GONE);
                    Toast.makeText(AdminUsersActivity.this, "Compte supprimé avec succès !", Toast.LENGTH_SHORT).show();
                    loadUsers();
                })
                .addOnFailureListener(e -> {
                    progressBar.setVisibility(View.GONE);
                    Toast.makeText(AdminUsersActivity.this, "Erreur suppression: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
    }

    private void toggleUserSuspension(User user, boolean newSuspendedState) {
        progressBar.setVisibility(View.VISIBLE);

        db.collection("users").document(user.getUid())
                .update("suspended", newSuspendedState)
                .addOnSuccessListener(aVoid -> {
                    new Handler(Looper.getMainLooper()).postDelayed(() -> {
                        progressBar.setVisibility(View.GONE);
                        String msg = newSuspendedState ? "Compte suspendu !" : "Compte réactivé !";
                        Toast.makeText(AdminUsersActivity.this, msg, Toast.LENGTH_SHORT).show();
                        loadUsers();
                    }, 500);
                })
                .addOnFailureListener(e -> {
                    progressBar.setVisibility(View.GONE);
                    Toast.makeText(AdminUsersActivity.this, "Erreur: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
    }

    private void showAddAdminDialog() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_add_admin, null);
        dialog.setContentView(view);

        MaterialButtonToggleGroup toggleGroupStaffRole = view.findViewById(R.id.toggleGroupStaffRole);
        if (toggleGroupStaffRole != null) {
            toggleGroupStaffRole.check(R.id.btnRoleAgent);
        }

        TextInputLayout tilName = view.findViewById(R.id.tilAdminName);
        TextInputLayout tilEmail = view.findViewById(R.id.tilAdminEmail);
        TextInputLayout tilPassword = view.findViewById(R.id.tilAdminPassword);

        EditText etName = view.findViewById(R.id.etAdminName);
        EditText etEmail = view.findViewById(R.id.etAdminEmail);
        EditText etPassword = view.findViewById(R.id.etAdminPassword);
        Button btnSubmit = view.findViewById(R.id.btnSubmitAdmin);

        btnSubmit.setOnClickListener(v -> {
            String name = etName.getText().toString().trim();
            String email = etEmail.getText().toString().trim();
            String password = etPassword.getText().toString().trim();
            String role = (toggleGroupStaffRole != null && toggleGroupStaffRole.getCheckedButtonId() == R.id.btnRoleAdmin) ? "admin" : "agent";

            if (TextUtils.isEmpty(name)) {
                tilName.setError("Le nom est obligatoire");
                return;
            }
            tilName.setError(null);

            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                tilEmail.setError("Format d'email invalide");
                return;
            }
            tilEmail.setError(null);

            if (password.length() < 6) {
                tilPassword.setError("Mot de passe de 6 caractères minimum");
                return;
            }
            tilPassword.setError(null);

            createNewStaffSecondaryAuth(name, email, password, role);
            dialog.dismiss();
        });

        dialog.show();
    }

    private void createNewStaffSecondaryAuth(String name, String email, String password, String role) {
        progressBar.setVisibility(View.VISIBLE);

        FirebaseApp secondaryApp;
        try {
            secondaryApp = FirebaseApp.getInstance("SecondaryApp");
        } catch (IllegalStateException e) {
            FirebaseOptions options = FirebaseApp.getInstance().getOptions();
            secondaryApp = FirebaseApp.initializeApp(this, options, "SecondaryApp");
        }

        FirebaseAuth secondaryAuth = FirebaseAuth.getInstance(secondaryApp);

        secondaryAuth.createUserWithEmailAndPassword(email, password)
                .addOnCompleteListener(task -> {
                    if (task.isSuccessful() && task.getResult() != null && task.getResult().getUser() != null) {
                        String newUid = task.getResult().getUser().getUid();

                        User newStaff = new User(newUid, name, email, role, 0.0, false);

                        db.collection("users").document(newUid)
                                .set(newStaff)
                                .addOnSuccessListener(aVoid -> {
                                    secondaryAuth.signOut();
                                    progressBar.setVisibility(View.GONE);
                                    String label = "admin".equalsIgnoreCase(role) ? "Administrateur" : "Agent";
                                    Toast.makeText(AdminUsersActivity.this, "Nouvel " + label + " créé avec succès !", Toast.LENGTH_SHORT).show();
                                    loadUsers();
                                })
                                .addOnFailureListener(e -> {
                                    secondaryAuth.getCurrentUser().delete();
                                    secondaryAuth.signOut();
                                    progressBar.setVisibility(View.GONE);
                                    Toast.makeText(AdminUsersActivity.this, "Erreur enregistrement Firestore: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                                });

                    } else {
                        progressBar.setVisibility(View.GONE);
                        Exception ex = task.getException();
                        Toast.makeText(AdminUsersActivity.this, "Erreur création compte: " + (ex != null ? ex.getMessage() : ""), Toast.LENGTH_LONG).show();
                    }
                });
    }

    // RecyclerView Adapter for Users using ListAdapter
    private static class UserAdapter extends ListAdapter<User, UserAdapter.ViewHolder> {

        private static final DiffUtil.ItemCallback<User> DIFF_CALLBACK = new DiffUtil.ItemCallback<User>() {
            @Override
            public boolean areItemsTheSame(@NonNull User oldItem, @NonNull User newItem) {
                return Objects.equals(oldItem.getUid(), newItem.getUid());
            }

            @Override
            public boolean areContentsTheSame(@NonNull User oldItem, @NonNull User newItem) {
                return Objects.equals(oldItem.getFullName(), newItem.getFullName()) &&
                       Objects.equals(oldItem.getRole(), newItem.getRole()) &&
                       oldItem.isSuspended() == newItem.isSuspended() &&
                       Double.compare(oldItem.getBalance(), newItem.getBalance()) == 0;
            }
        };

        interface OnUserClickListener {
            void onUserClick(User user);
        }

        private final OnUserClickListener listener;

        public UserAdapter(OnUserClickListener listener) {
            super(DIFF_CALLBACK);
            this.listener = listener;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_user, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            User u = getItem(position);

            holder.tvUserName.setText(u.getFullName() != null ? u.getFullName() : "Sans nom");
            holder.tvUserEmail.setText(u.getEmail() != null ? u.getEmail() : "Sans email");

            String role = u.getRole() != null ? u.getRole().toUpperCase(Locale.US) : "CLIENT";
            holder.tvRoleBadge.setText(role);

            if (u.isSuspended()) {
                holder.tvStatusBadge.setText("Suspendu");
                holder.tvStatusBadge.setTextColor(0xFFEF4444); // Red
            } else {
                holder.tvStatusBadge.setText("Actif");
                holder.tvStatusBadge.setTextColor(0xFF16A34A); // Green
            }

            long balanceMillimes = Math.round(u.getBalance() * 1000.0);
            holder.tvUserBalance.setText("Solde : " + MoneyFormat.format(balanceMillimes));

            holder.itemView.setOnClickListener(v -> listener.onUserClick(u));
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvUserName, tvUserEmail, tvUserBalance, tvRoleBadge, tvStatusBadge;

            public ViewHolder(@NonNull View itemView) {
                super(itemView);
                tvUserName = itemView.findViewById(R.id.tvUserName);
                tvUserEmail = itemView.findViewById(R.id.tvUserEmail);
                tvUserBalance = itemView.findViewById(R.id.tvUserBalance);
                tvRoleBadge = itemView.findViewById(R.id.tvRoleBadge);
                tvStatusBadge = itemView.findViewById(R.id.tvStatusBadge);
            }
        }
    }
}
