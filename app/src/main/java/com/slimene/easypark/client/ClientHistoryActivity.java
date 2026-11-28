package com.slimene.easypark.client;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.slimene.easypark.R;
import com.slimene.easypark.model.Ticket;
import com.slimene.easypark.utils.MoneyFormat;
import com.slimene.easypark.utils.NavigationHelper;
import com.slimene.easypark.utils.RoleGuard;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public class ClientHistoryActivity extends AppCompatActivity {

    private RecyclerView rvHistory;
    private View emptyState;
    private ProgressBar progressBar;

    private ClientTicketAdapter adapter;
    private List<Ticket> ticketList;

    private FirebaseAuth mAuth;
    private FirebaseFirestore db;
    private ListenerRegistration ticketsListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_client_history);

        mAuth = FirebaseAuth.getInstance();
        db = FirebaseFirestore.getInstance();

        RoleGuard.require(this, "client");

        rvHistory = findViewById(R.id.rvHistory);
        emptyState = findViewById(R.id.emptyState);
        progressBar = findViewById(R.id.progressBar);

        rvHistory.setLayoutManager(new LinearLayoutManager(this));
        ticketList = new ArrayList<>();
        adapter = new ClientTicketAdapter();
        rvHistory.setAdapter(adapter);

        BottomNavigationView bottomNav = findViewById(R.id.bottomNavigation);
        NavigationHelper.setupBottomNavigation(this, R.id.nav_history, false);
    }

    @Override
    protected void onStart() {
        super.onStart();
        listenToTickets();
    }

    @Override
    protected void onResume() {
        super.onResume();
        NavigationHelper.setupBottomNavigation(this, R.id.nav_history, false);
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (ticketsListener != null) {
            ticketsListener.remove();
            ticketsListener = null;
        }
    }

    private void listenToTickets() {
        if (mAuth.getCurrentUser() == null) return;
        String uid = mAuth.getCurrentUser().getUid();

        if (progressBar != null) progressBar.setVisibility(View.VISIBLE);

        ticketsListener = db.collection("tickets")
                .whereEqualTo("clientId", uid)
                .addSnapshotListener((querySnapshot, error) -> {
                    if (progressBar != null) progressBar.setVisibility(View.GONE);
                    if (error != null) {
                        Toast.makeText(ClientHistoryActivity.this, "Erreur chargement: " + error.getMessage(), Toast.LENGTH_SHORT).show();
                        return;
                    }

                    if (querySnapshot != null) {
                        ticketList = new ArrayList<>();
                        for (DocumentSnapshot doc : querySnapshot.getDocuments()) {
                            Ticket t = doc.toObject(Ticket.class);
                            if (t != null) {
                                ticketList.add(t);
                            }
                        }

                        Collections.sort(ticketList, (a, b) -> Long.compare(b.getTimestamp(), a.getTimestamp()));

                        if (ticketList.isEmpty()) {
                            if (emptyState != null) emptyState.setVisibility(View.VISIBLE);
                            rvHistory.setVisibility(View.GONE);
                        } else {
                            if (emptyState != null) emptyState.setVisibility(View.GONE);
                            rvHistory.setVisibility(View.VISIBLE);
                        }
                        adapter.submitList(ticketList);
                    }
                });
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (ticketsListener != null) {
            ticketsListener.remove();
        }
    }

    private static class ClientTicketAdapter extends ListAdapter<Ticket, ClientTicketAdapter.ViewHolder> {

        private static final DiffUtil.ItemCallback<Ticket> DIFF_CALLBACK = new DiffUtil.ItemCallback<Ticket>() {
            @Override
            public boolean areItemsTheSame(@NonNull Ticket oldItem, @NonNull Ticket newItem) {
                return Objects.equals(oldItem.getTicketId(), newItem.getTicketId());
            }

            @Override
            public boolean areContentsTheSame(@NonNull Ticket oldItem, @NonNull Ticket newItem) {
                return Objects.equals(oldItem.getSpotId(), newItem.getSpotId()) &&
                       Objects.equals(oldItem.getAmountMillimes(), newItem.getAmountMillimes());
            }
        };

        private final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault());

        public ClientTicketAdapter() {
            super(DIFF_CALLBACK);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_ticket, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            Ticket ticket = getItem(position);

            String spot = ticket.getSpotId() != null ? ticket.getSpotId() : "--";
            String vehicleType = ticket.getVehicleType() != null ? ticket.getVehicleType().toUpperCase(Locale.US) : "VOITURE";
            holder.tvTicketSpot.setText("Place " + spot + " • " + vehicleType);

            long millimes = ticket.getAmountMillimes() != null ? ticket.getAmountMillimes() : Math.round(ticket.getTotalAmount() * 1000.0);
            holder.tvTicketAmount.setText(MoneyFormat.format(millimes));

            String plate = (ticket.getClientPlate() != null && !ticket.getClientPlate().trim().isEmpty()) ? ticket.getClientPlate().trim() : "Inconnu";
            holder.tvTicketPlate.setText(plate);

            long duration = ticket.getDurationMinutes();
            holder.tvTicketDuration.setVisibility(View.VISIBLE);
            holder.tvTicketDuration.setText("Durée : " + (duration > 0 ? duration + " min" : "1 h"));

            if (ticket.getTimestamp() > 0) {
                holder.tvTicketDate.setText(dateFormat.format(new Date(ticket.getTimestamp())));
            } else {
                holder.tvTicketDate.setText("--/--/----");
            }
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            TextView tvTicketSpot, tvTicketAmount, tvTicketPlate, tvTicketDuration, tvTicketDate;

            public ViewHolder(@NonNull View itemView) {
                super(itemView);
                tvTicketSpot = itemView.findViewById(R.id.tvTicketSpot);
                tvTicketAmount = itemView.findViewById(R.id.tvTicketAmount);
                tvTicketPlate = itemView.findViewById(R.id.tvTicketPlate);
                tvTicketDuration = itemView.findViewById(R.id.tvTicketDuration);
                tvTicketDate = itemView.findViewById(R.id.tvTicketDate);
            }
        }
    }
}
