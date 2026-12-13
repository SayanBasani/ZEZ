package com.zez.manager.assistant.ui;

import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.zez.manager.R;
import com.zez.manager.assistant.history.AssistantMessage;

import java.util.ArrayList;
import java.util.List;

/**
 * RecyclerView adapter rendering user messages, assistant responses, and offline status notices.
 */
public final class AssistantChatAdapter extends RecyclerView.Adapter<AssistantChatAdapter.MessageViewHolder> {
    private final List<AssistantChatController.ChatUiMessage> items = new ArrayList<>();

    public void setMessages(List<AssistantChatController.ChatUiMessage> messages) {
        items.clear();
        if (messages != null) {
            items.addAll(messages);
        }
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public MessageViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_assistant_message, parent, false);
        return new MessageViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull MessageViewHolder holder, int position) {
        AssistantChatController.ChatUiMessage msg = items.get(position);
        boolean isUser = AssistantMessage.ROLE_USER.equals(msg.role);

        holder.rowRoot.setGravity(isUser ? Gravity.END : Gravity.START);
        holder.tvRoleLabel.setText(isUser ? "You" : (msg.isStatusNotice ? "ZEZ Assistant · Offline Notice" : "ZEZ Assistant"));
        holder.tvMessageBody.setText(msg.text);
        holder.bubbleContainer.setBackgroundResource(
                isUser ? R.drawable.bg_assistant_bubble_user : R.drawable.bg_assistant_bubble_assistant);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static final class MessageViewHolder extends RecyclerView.ViewHolder {
        final LinearLayout rowRoot;
        final LinearLayout bubbleContainer;
        final TextView tvRoleLabel;
        final TextView tvMessageBody;

        MessageViewHolder(@NonNull View itemView) {
            super(itemView);
            rowRoot = itemView.findViewById(R.id.assistant_msg_row);
            bubbleContainer = itemView.findViewById(R.id.assistant_msg_bubble);
            tvRoleLabel = itemView.findViewById(R.id.tv_assistant_msg_role);
            tvMessageBody = itemView.findViewById(R.id.tv_assistant_msg_body);
        }
    }
}
