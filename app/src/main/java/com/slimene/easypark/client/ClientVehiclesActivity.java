package com.slimene.easypark.client;

import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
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
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.floatingactionbutton.ExtendedFloatingActionButton;
import com.google.android.material.snackbar.Snackbar;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.slimene.easypark.R;
import com.slimene.easypark.model.Vehicle;
import com.slimene.easypark.utils.NavigationHelper;
import com.slimene.easypark.utils.RoleGuard;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class ClientVehiclesActivity extends AppCompatActivity {

    private RecyclerView rvVehicles;
    private View emptyState;
    private ProgressBar progressBar;

    private VehicleAdapter adapter;
    private List<Vehicle> vehicleList;

    private FirebaseAuth mAuth;
    private FirebaseFirestore db;
    private ListenerRegistration vehiclesListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_client_vehicles);

        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();

        RoleGuard.require(this, "client");

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        rvVehicles = findViewById(R.id.rvVehicles);
        emptyState = findViewById(R.id.emptyState);
        progressBar = findViewById(R.id.progressBar);
        ExtendedFloatingActionButton fabAddVehicle = findViewById(R.id.fabAddVehicle);
        BottomNavigationView bottomNavigation = findViewById(R.id.bottomNavigation);

        rvVehicles.setLayoutManager(new LinearLayoutManager(this));
        vehicleList = new ArrayList<>();
        adapter = new VehicleAdapter(this::deleteVehicle);
        rvVehicles.setAdapter(adapter);

        fabAddVehicle.setOnClickListener(v -> showAddVehicleDialog());

        NavigationHelper.setupBottomNavigation(this, R.id.nav_vehicles, false);
    }

    @Override
    protected void onStart() {
        super.onStart();
        listenToVehicles();
    }

    @Override
    protected void onResume() {
        super.onResume();
        NavigationHelper.setupBottomNavigation(this, R.id.nav_vehicles, false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (vehiclesListener != null) {
            vehiclesListener.remove();
            vehiclesListener = null;
        }
    }

    private void listenToVehicles() {
        if (mAuth.getCurrentUser() == null) return;
        String uid = mAuth.getCurrentUser().getUid();

        progressBar.setVisibility(View.VISIBLE);

        vehiclesListener = db.collection("vehicles")
                .whereEqualTo("clientId", uid)
                .addSnapshotListener((querySnapshot, error) -> {
                    progressBar.setVisibility(View.GONE);

                    if (error != null) {
                        Toast.makeText(ClientVehiclesActivity.this, "Erreur chargement: " + error.getMessage(), Toast.LENGTH_SHORT).show();
                        return;
                    }

                    if (querySnapshot != null) {
                        vehicleList = new ArrayList<>();
                        for (DocumentSnapshot doc : querySnapshot.getDocuments()) {
                            Vehicle v = doc.toObject(Vehicle.class);
                            if (v != null) {
                                vehicleList.add(v);
                            }
                        }

                        if (vehicleList.isEmpty()) {
                            if (emptyState != null) emptyState.setVisibility(View.VISIBLE);
                            rvVehicles.setVisibility(View.GONE);
                        } else {
                            if (emptyState != null) emptyState.setVisibility(View.GONE);
                            rvVehicles.setVisibility(View.VISIBLE);
                        }
                        adapter.submitList(vehicleList);
                    }
                });
    }

    private void showAddVehicleDialog() {
        BottomSheetDialog dialog = new BottomSheetDialog(this);
        View view = LayoutInflater.from(this).inflate(R.layout.dialog_add_vehicle, null);
        dialog.setContentView(view);

        TextInputLayout tilPlate = view.findViewById(R.id.tilPlate);
        EditText etPlate = view.findViewById(R.id.etPlate);
        EditText etBrand = view.findViewById(R.id.etBrand);
        MaterialButtonToggleGroup toggleGroup = view.findViewById(R.id.toggleGroupType);
        Button btnSubmit = view.findViewById(R.id.btnSubmitVehicle);

        btnSubmit.setOnClickListener(v -> {
            String plate = etPlate.getText().toString().trim().toUpperCase(Locale.US);
            String brand = etBrand.getText().toString().trim();
            String type = toggleGroup.getCheckedButtonId() == R.id.btnTypeMoto ? "moto" : "voiture";

            if (TextUtils.isEmpty(plate)) {
                tilPlate.setError("La matricule est obligatoire");
                return;
            }
            tilPlate.setError(null);

            saveVehicleToFirestore(plate, brand, type);
            dialog.dismiss();
        });

        dialog.show();
    }

    private void saveVehicleToFirestore(String plate, String brand, String type) {
        if (mAuth.getCurrentUser() == null) return;
        String uid = mAuth.getCurrentUser().getUid();

        progressBar.setVisibility(View.VISIBLE);

        String vehicleId = db.collection("vehicles").document().getId();
        Vehicle vehicle = new Vehicle(vehicleId, uid, plate, brand, type);

        db.collection("vehicles").document(vehicleId)
                .set(vehicle)
                .addOnSuccessListener(aVoid -> {
                    progressBar.setVisibility(View.GONE);
                    Snackbar.make(findViewById(android.R.id.content), "Véhicule " + plate + " ajouté !", Snackbar.LENGTH_SHORT).show();
                })
                .addOnFailureListener(e -> {
                    progressBar.setVisibility(View.GONE);
                    Toast.makeText(ClientVehiclesActivity.this, "Erreur enregistrement: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
    }

    private void deleteVehicle(Vehicle vehicle) {
        if (vehicle == null || vehicle.getVehicleId() == null) return;

        progressBar.setVisibility(View.VISIBLE);

        db.collection("vehicles").document(vehicle.getVehicleId())
                .delete()
                .addOnSuccessListener(aVoid -> {
                    progressBar.setVisibility(View.GONE);
                    Snackbar.make(findViewById(android.R.id.content), "Véhicule supprimé", Snackbar.LENGTH_SHORT).show();
                })
                .addOnFailureListener(e -> {
                    progressBar.setVisibility(View.GONE);
                    Toast.makeText(ClientVehiclesActivity.this, "Erreur suppression: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                });
    }

    private static class VehicleAdapter extends ListAdapter<Vehicle, VehicleAdapter.ViewHolder> {

        private static final DiffUtil.ItemCallback<Vehicle> DIFF_CALLBACK = new DiffUtil.ItemCallback<Vehicle>() {
            @Override
            public boolean areItemsTheSame(@NonNull Vehicle oldItem, @NonNull Vehicle newItem) {
                return Objects.equals(oldItem.getVehicleId(), newItem.getVehicleId());
            }

            @Override
            public boolean areContentsTheSame(@NonNull Vehicle oldItem, @NonNull Vehicle newItem) {
                return Objects.equals(oldItem.getPlate(), newItem.getPlate()) &&
                       Objects.equals(oldItem.getBrand(), newItem.getBrand()) &&
                       Objects.equals(oldItem.getType(), newItem.getType());
            }
        };

        interface OnDeleteClickListener {
            void onDeleteClick(Vehicle vehicle);
        }

        private final OnDeleteClickListener deleteListener;

        public VehicleAdapter(OnDeleteClickListener deleteListener) {
            super(DIFF_CALLBACK);
            this.deleteListener = deleteListener;
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_vehicle, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Vehicle v = getItem(position);

            holder.tvPlate.setText(v.getPlate() != null ? v.getPlate() : "--");
            holder.tvBrand.setText(v.getBrand() != null && !v.getBrand().isEmpty() ? v.getBrand() : "Modèle non spécifié");

            String type = v.getType() != null ? v.getType() : "voiture";
            boolean isMoto = "moto".equalsIgnoreCase(type);
            if (holder.ivVehicleType != null) {
                holder.ivVehicleType.setImageResource(isMoto ? R.drawable.ic_two_wheeler : R.drawable.ic_directions_car);
            }

            holder.btnDelete.setOnClickListener(view -> deleteListener.onDeleteClick(v));
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvPlate, tvBrand, tvTypeBadge;
            ImageButton btnDelete;
            ImageView ivVehicleType;

            public ViewHolder(@NonNull View itemView) {
                super(itemView);
                tvPlate = itemView.findViewById(R.id.tvPlate);
                tvBrand = itemView.findViewById(R.id.tvBrand);
                tvTypeBadge = itemView.findViewById(R.id.tvTypeBadge);
                btnDelete = itemView.findViewById(R.id.btnDeleteVehicle);
                ivVehicleType = itemView.findViewById(R.id.ivVehicleType);
            }
        }
    }
}
