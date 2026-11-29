package com.slimene.easypark.utils;

import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.cardview.widget.CardView;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.chip.Chip;
import com.slimene.easypark.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class AiAssistantBottomSheet extends BottomSheetDialogFragment {

    private RecyclerView rvChatMessages;
    private ProgressBar pbAiTyping;
    private EditText etAiInput;
    private MaterialButton btnSendAi;

    private ChatAdapter adapter;
    private final List<ChatMessage> messageList = new ArrayList<>();
    private final EasyParkAiService aiService = new EasyParkAiService();

    public static AiAssistantBottomSheet newInstance() {
        return new AiAssistantBottomSheet();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.dialog_ai_assistant, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        rvChatMessages = view.findViewById(R.id.rvChatMessages);
        pbAiTyping = view.findViewById(R.id.pbAiTyping);
        etAiInput = view.findViewById(R.id.etAiInput);
        btnSendAi = view.findViewById(R.id.btnSendAi);
        ImageButton btnClose = view.findViewById(R.id.btnCloseAi);

        if (btnClose != null) {
            btnClose.setOnClickListener(v -> dismiss());
        }

        rvChatMessages.setLayoutManager(new LinearLayoutManager(getContext()));
        adapter = new ChatAdapter();
        rvChatMessages.setAdapter(adapter);

        // Add welcome message
        addMessage(new ChatMessage("Bonjour ! 👋 Je suis votre Assistant IA EasyPark. Posez-moi une question sur le parking, vos réservations ou les tarifs !", false));

        // Quick Prompts Chips
        Chip chipFreeSpots = view.findViewById(R.id.chipFreeSpots);
        Chip chipRates = view.findViewById(R.id.chipRates);
        Chip chipBalance = view.findViewById(R.id.chipBalance);
        Chip chipReservation = view.findViewById(R.id.chipReservation);

        if (chipFreeSpots != null) {
            chipFreeSpots.setOnClickListener(v -> sendQuery("Quelles sont les places libres actuellement ?"));
        }
        if (chipRates != null) {
            chipRates.setOnClickListener(v -> sendQuery("Quels sont les tarifs de stationnement ?"));
        }
        if (chipBalance != null) {
            chipBalance.setOnClickListener(v -> sendQuery("Quel est mon solde et comment recharger ?"));
        }
        if (chipReservation != null) {
            chipReservation.setOnClickListener(v -> sendQuery("Quel est le statut de ma réservation actuelle ?"));
        }

        btnSendAi.setOnClickListener(v -> {
            String text = etAiInput.getText().toString().trim();
            if (!TextUtils.isEmpty(text)) {
                sendQuery(text);
                etAiInput.setText("");
            }
        });
    }

    private void sendQuery(String query) {
        addMessage(new ChatMessage(query, true));
        setTyping(true);

        aiService.askAssistant(getContext(), query, new EasyParkAiService.AiCallback() {
            @Override
            public void onResponse(String responseText) {
                setTyping(false);
                addMessage(new ChatMessage(responseText, false));
            }

            @Override
            public void onError(Exception e) {
                setTyping(false);
                String errorMessage = (e != null && e.getMessage() != null) ? e.getMessage() : "Le service IA est indisponible, réessayez plus tard.";
                addMessage(new ChatMessage(errorMessage, false));
            }
        });
    }

    private void addMessage(ChatMessage msg) {
        messageList.add(msg);
        adapter.submitList(new ArrayList<>(messageList));
        if (rvChatMessages != null) {
            rvChatMessages.smoothScrollToPosition(messageList.size() - 1);
        }
    }

    private void setTyping(boolean isTyping) {
        if (pbAiTyping != null) {
            pbAiTyping.setVisibility(isTyping ? View.VISIBLE : View.GONE);
        }
        if (btnSendAi != null) {
            btnSendAi.setEnabled(!isTyping);
        }
    }

    // Chat Message Model
    public static class ChatMessage {
        String message;
        boolean isUser;

        ChatMessage(String message, boolean isUser) {
            this.message = message;
            this.isUser = isUser;
        }
    }

    // Adapter for Chat Messages
    private static final DiffUtil.ItemCallback<ChatMessage> DIFF_CALLBACK = new DiffUtil.ItemCallback<ChatMessage>() {
        @Override
        public boolean areItemsTheSame(@NonNull ChatMessage oldItem, @NonNull ChatMessage newItem) {
            return oldItem == newItem;
        }

        @Override
        public boolean areContentsTheSame(@NonNull ChatMessage oldItem, @NonNull ChatMessage newItem) {
            return Objects.equals(oldItem.message, newItem.message) && oldItem.isUser == newItem.isUser;
        }
    };

    private static class ChatAdapter extends ListAdapter<ChatMessage, ChatAdapter.ViewHolder> {

        public ChatAdapter() {
            super(DIFF_CALLBACK);
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_chat_message, parent, false);
            return new ViewHolder(view);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            ChatMessage item = getItem(position);

            holder.tvMessageText.setText(item.message);
            Context ctx = holder.itemView.getContext();

            if (item.isUser) {
                holder.tvSenderName.setText("Vous");
                holder.layoutContainer.setGravity(Gravity.END);
                holder.cardBubble.setCardBackgroundColor(0xFF2563EB); // Blue
                holder.tvMessageText.setTextColor(0xFFFFFFFF);
                holder.tvSenderName.setTextColor(0xFFBFDBFE);
            } else {
                holder.tvSenderName.setText("Assistant IA ✨");
                holder.layoutContainer.setGravity(Gravity.START);
                holder.cardBubble.setCardBackgroundColor(0xFF1E293B); // Slate dark
                holder.tvMessageText.setTextColor(0xFFF8FAFC);
                holder.tvSenderName.setTextColor(0xFF60A5FA);
            }
        }

        static class ViewHolder extends RecyclerView.ViewHolder {
            LinearLayout layoutContainer;
            CardView cardBubble;
            TextView tvSenderName, tvMessageText;

            public ViewHolder(@NonNull View itemView) {
                super(itemView);
                layoutContainer = itemView.findViewById(R.id.layoutMessageContainer);
                cardBubble = itemView.findViewById(R.id.cardMessageBubble);
                tvSenderName = itemView.findViewById(R.id.tvSenderName);
                tvMessageText = itemView.findViewById(R.id.tvMessageText);
            }
        }
    }
}
