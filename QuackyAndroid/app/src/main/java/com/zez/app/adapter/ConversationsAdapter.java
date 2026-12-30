package com.zez.app.adapter;

import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.zez.app.R;
import com.zez.app.model.ChatConversation;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class ConversationsAdapter extends RecyclerView.Adapter<ConversationsAdapter.ViewHolder> {
    public interface OnConversationClickListener {
        void onConversationClick(ChatConversation conversation);
    }

    public interface OnAvatarClickListener {
        void onAvatarClick(ChatConversation conversation);
    }

    public interface OnSelectionListener {
        void onSelectionChanged(int count);
    }

    private static final String PAYLOAD_SELECTION = "selection_payload";
    private static final String PAYLOAD_TYPING = "typing_payload";

    private final Set<String> selectedConversationIds = new HashSet<>();
    private final Set<String> typingConversationIds = new HashSet<>();
    private boolean isSelectionMode = false;
    private final OnConversationClickListener listener;
    private OnAvatarClickListener avatarClickListener;
    private OnSelectionListener selectionListener;

    private final androidx.recyclerview.widget.AsyncListDiffer<ChatConversation> differ =
            new androidx.recyclerview.widget.AsyncListDiffer<>(this, new androidx.recyclerview.widget.DiffUtil.ItemCallback<ChatConversation>() {
                @Override
                public boolean areItemsTheSame(@NonNull ChatConversation o, @NonNull ChatConversation n) {
                    if (o.getConversationId() != null && n.getConversationId() != null) {
                        return o.getConversationId().equals(n.getConversationId());
                    }
                    return java.util.Objects.equals(o.getOtherUserId(), n.getOtherUserId());
                }

                @Override
                public boolean areContentsTheSame(@NonNull ChatConversation o, @NonNull ChatConversation n) {
                    return isSameConversation(o, n);
                }
            });

    public void setOnAvatarClickListener(OnAvatarClickListener avatarClickListener) {
        this.avatarClickListener = avatarClickListener;
    }
    private static SimpleDateFormat createUtcIsoFormat() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        sdf.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return sdf;
    }
    private final SimpleDateFormat isoFormat = createUtcIsoFormat();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("MM/dd/yy", Locale.getDefault());

    private android.content.Context context;

    public ConversationsAdapter(OnConversationClickListener listener) {
        this(null, listener);
    }

    public ConversationsAdapter(android.content.Context context, OnConversationClickListener listener) {
        this.context = context;
        this.listener = listener;
        setHasStableIds(true);
    }

    public void setOnSelectionListener(OnSelectionListener selectionListener) {
        this.selectionListener = selectionListener;
    }

    public boolean isSelectionMode() {
        return isSelectionMode;
    }

    public int getSelectedCount() {
        return selectedConversationIds.size();
    }

    public List<ChatConversation> getSelectedConversations() {
        List<ChatConversation> selected = new ArrayList<>();
        for (ChatConversation c : differ.getCurrentList()) {
            if (c.getConversationId() != null && selectedConversationIds.contains(c.getConversationId())) {
                selected.add(c);
            }
        }
        return selected;
    }

    public void selectAll() {
        selectedConversationIds.clear();
        for (ChatConversation c : differ.getCurrentList()) {
            if (c.getConversationId() != null) {
                selectedConversationIds.add(c.getConversationId());
            }
        }
        isSelectionMode = !selectedConversationIds.isEmpty();
        notifyItemRangeChanged(0, getItemCount(), PAYLOAD_SELECTION);
        if (selectionListener != null) {
            selectionListener.onSelectionChanged(selectedConversationIds.size());
        }
    }

    public void clearSelection() {
        selectedConversationIds.clear();
        isSelectionMode = false;
        notifyItemRangeChanged(0, getItemCount(), PAYLOAD_SELECTION);
        if (selectionListener != null) {
            selectionListener.onSelectionChanged(0);
        }
    }

    public void toggleSelection(ChatConversation conv) {
        if (conv == null || conv.getConversationId() == null) return;
        String id = conv.getConversationId();
        if (selectedConversationIds.contains(id)) {
            selectedConversationIds.remove(id);
        } else {
            selectedConversationIds.add(id);
        }
        isSelectionMode = !selectedConversationIds.isEmpty();
        List<ChatConversation> current = differ.getCurrentList();
        int idx = -1;
        for (int i = 0; i < current.size(); i++) {
            ChatConversation c = current.get(i);
            if (c != null && id.equals(c.getConversationId())) {
                idx = i;
                break;
            }
        }
        if (idx >= 0) {
            notifyItemChanged(idx, PAYLOAD_SELECTION);
        } else {
            notifyItemRangeChanged(0, current.size(), PAYLOAD_SELECTION);
        }
        if (selectionListener != null) {
            selectionListener.onSelectionChanged(selectedConversationIds.size());
        }
    }

    public void setConversationTyping(String conversationId, boolean isTyping) {
        if (conversationId == null) return;
        boolean changed = isTyping
                ? typingConversationIds.add(conversationId)
                : typingConversationIds.remove(conversationId);
        if (!changed) return;
        List<ChatConversation> current = differ.getCurrentList();
        for (int i = 0; i < current.size(); i++) {
            ChatConversation c = current.get(i);
            if (c != null && conversationId.equals(c.getConversationId())) {
                notifyItemChanged(i, PAYLOAD_TYPING);
                return;
            }
        }
    }

    public ChatConversation getConversationAt(int position) {
        List<ChatConversation> current = differ.getCurrentList();
        if (position >= 0 && position < current.size()) {
            return current.get(position);
        }
        return null;
    }

    @Override
    public long getItemId(int position) {
        List<ChatConversation> current = differ.getCurrentList();
        if (position >= 0 && position < current.size()) {
            String id = current.get(position).getConversationId();
            if (id != null) return id.hashCode();
        }
        return position;
    }

    public void setConversations(List<ChatConversation> list) {
        if (list == null) list = new ArrayList<>();
        final List<ChatConversation> targetList = new ArrayList<>(list);
        if (context != null && !targetList.isEmpty()) {
            java.util.Collections.sort(targetList, (a, b) -> {
                boolean pinA = com.zez.app.util.ChatPreferencesHelper.isConversationPinned(context, a.getConversationId());
                boolean pinB = com.zez.app.util.ChatPreferencesHelper.isConversationPinned(context, b.getConversationId());
                if (pinA != pinB) {
                    return pinA ? -1 : 1;
                }
                String tA = a.getLastMessageTime();
                String tB = b.getLastMessageTime();
                if (tA == null && tB == null) return 0;
                if (tA == null) return 1;
                if (tB == null) return -1;
                return tB.compareTo(tA);
            });
        }
        differ.submitList(targetList);
    }

    private boolean isSameConversation(ChatConversation a, ChatConversation b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        boolean pinA = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationPinned(context, a.getConversationId());
        boolean pinB = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationPinned(context, b.getConversationId());
        if (pinA != pinB) return false;
        boolean muteA = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationMuted(context, a.getConversationId());
        boolean muteB = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationMuted(context, b.getConversationId());
        if (muteA != muteB) return false;
        boolean favA = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationFavorite(context, a.getConversationId());
        boolean favB = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationFavorite(context, b.getConversationId());
        if (favA != favB) return false;
        boolean unreadA = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationMarkedUnread(context, a.getConversationId());
        boolean unreadB = context != null && com.zez.app.util.ChatPreferencesHelper.isConversationMarkedUnread(context, b.getConversationId());
        if (unreadA != unreadB) return false;
        return java.util.Objects.equals(a.getConversationId(), b.getConversationId())
                && java.util.Objects.equals(a.getLastMessageText(), b.getLastMessageText())
                && java.util.Objects.equals(a.getLastMessageTime(), b.getLastMessageTime())
                && a.getUnreadCount() == b.getUnreadCount()
                && java.util.Objects.equals(a.getLastMessageSenderId(), b.getLastMessageSenderId())
                && java.util.Objects.equals(a.getLastMessageStatus(), b.getLastMessageStatus())
                && java.util.Objects.equals(a.getOtherUserName(), b.getOtherUserName())
                && java.util.Objects.equals(a.getOtherUserAvatar(), b.getOtherUserAvatar());
    }

    @NonNull
    @Override
    public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (context == null) context = parent.getContext().getApplicationContext();
        View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_chat_conversation, parent, false);
        return new ViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
        onBindViewHolder(holder, position, java.util.Collections.emptyList());
    }

    @Override
    public void onBindViewHolder(@NonNull ViewHolder holder, int position, @NonNull List<Object> payloads) {
        holder.itemView.setTranslationX(0f);
        ChatConversation item = differ.getCurrentList().get(position);
        boolean isSelected = item.getConversationId() != null && selectedConversationIds.contains(item.getConversationId());
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_SELECTION)) {
            holder.bindSelection(isSelected);
            return;
        }
        boolean isTyping = item.getConversationId() != null && typingConversationIds.contains(item.getConversationId());
        if (!payloads.isEmpty() && payloads.contains(PAYLOAD_TYPING)) {
            holder.bindTypingAndPresence(item, isTyping);
            return;
        }
        holder.bind(item, isSelected, isTyping, this, listener, isoFormat, timeFormat, dateFormat);
    }

    @Override
    public int getItemCount() {
        return differ.getCurrentList().size();
    }

    public static class ViewHolder extends RecyclerView.ViewHolder {
        View layoutRoot;
        View layoutAvatar;
        ImageView ivAvatar;
        TextView tvInitials;
        ImageView ivCheckBadge;
        View viewOnlineDot;
        TextView tvName;
        TextView tvTime;
        ImageView ivTick;
        TextView tvLastMessage;
        TextView tvUnreadBadge;
        ImageView ivMute;
        ImageView ivFavorite;
        ImageView ivPin;

        ViewHolder(@NonNull View itemView) {
            super(itemView);
            layoutRoot = itemView.findViewById(R.id.layout_conv_root);
            layoutAvatar = itemView.findViewById(R.id.layout_conv_avatar_container);
            ivAvatar = itemView.findViewById(R.id.iv_conv_avatar);
            tvInitials = itemView.findViewById(R.id.tv_conv_avatar_initials);
            ivCheckBadge = itemView.findViewById(R.id.iv_conv_check_badge);
            viewOnlineDot = itemView.findViewById(R.id.view_conv_online_dot);
            tvName = itemView.findViewById(R.id.tv_conv_name);
            tvTime = itemView.findViewById(R.id.tv_conv_time);
            ivTick = itemView.findViewById(R.id.iv_conv_tick);
            tvLastMessage = itemView.findViewById(R.id.tv_conv_last_message);
            tvUnreadBadge = itemView.findViewById(R.id.tv_conv_unread_badge);
            ivMute = itemView.findViewById(R.id.iv_conv_mute);
            ivFavorite = itemView.findViewById(R.id.iv_conv_favorite);
            ivPin = itemView.findViewById(R.id.iv_conv_pin);
        }

        void bindSelection(boolean isSelected) {
            if (isSelected) {
                if (layoutRoot != null) {
                    layoutRoot.setBackgroundColor(com.zez.app.theme.ThemeManager.getSelectionHighlightColor(itemView.getContext()));
                }
                if (ivCheckBadge != null) {
                    ivCheckBadge.setVisibility(View.VISIBLE);
                    ivCheckBadge.setColorFilter(com.zez.app.theme.ThemeManager.getPrimaryColor(itemView.getContext()));
                }
            } else {
                if (layoutRoot != null) layoutRoot.setBackgroundColor(Color.TRANSPARENT);
                if (ivCheckBadge != null) {
                    ivCheckBadge.setVisibility(View.GONE);
                    ivCheckBadge.clearColorFilter();
                }
            }
        }

        void bindTypingAndPresence(ChatConversation item, boolean isTyping) {
            if (viewOnlineDot != null) {
                boolean showDot = isTyping || (item != null && item.isOnline());
                viewOnlineDot.setVisibility(showDot ? View.VISIBLE : View.GONE);
            }
            if (isTyping && tvLastMessage != null) {
                tvLastMessage.setText("typing...");
                tvLastMessage.setTextColor(Color.parseColor("#22C55E"));
                tvLastMessage.setTypeface(null, android.graphics.Typeface.BOLD_ITALIC);
                if (ivTick != null) ivTick.setVisibility(View.GONE);
            } else if (item != null && tvLastMessage != null) {
                tvLastMessage.setTypeface(null, android.graphics.Typeface.NORMAL);
                String rawLastMsg = item.getLastMessageText();
                String lastMsg = "No messages yet";
                if (rawLastMsg != null && !rawLastMsg.trim().isEmpty()) {
                    com.zez.app.model.ChatMessage previewMsg = new com.zez.app.model.ChatMessage();
                    previewMsg.setMessageText(rawLastMsg);
                    lastMsg = previewMsg.getDisplaySnippet();
                }
                tvLastMessage.setText(lastMsg);
                boolean markedUnread = com.zez.app.util.ChatPreferencesHelper.isConversationMarkedUnread(
                        itemView.getContext(), item.getConversationId());
                int textRes = (item.getUnreadCount() > 0 || markedUnread)
                        ? R.color.theme_text_primary
                        : R.color.theme_text_secondary;
                tvLastMessage.setTextColor(itemView.getContext().getResources().getColor(textRes));
            }
        }

        void bind(ChatConversation item, boolean isSelected, boolean isTyping, ConversationsAdapter adapter, OnConversationClickListener listener, SimpleDateFormat isoFmt, SimpleDateFormat timeFmt, SimpleDateFormat dateFmt) {
            String myUserId = com.zez.app.util.ChatPreferencesHelper.getUserId(itemView.getContext());
            String displayName;
            if (item.getOtherUserId() != null && item.getOtherUserId().equals(myUserId)) {
                displayName = "You (Message yourself)";
            } else {
                displayName = com.zez.app.util.PhoneHelper.resolveContactName(itemView.getContext(), item.getOtherUserPhone(), item.getOtherUserName());
            }
            tvName.setText(displayName);

            // Selection state: row background and theme-aware checkmark badge
            bindSelection(isSelected);

            String avatarUrl = item.getOtherUserAvatar();
            if (item.getOtherUserId() != null && item.getOtherUserId().equals(myUserId)) {
                if (avatarUrl == null || avatarUrl.trim().isEmpty()) {
                    avatarUrl = com.zez.app.util.ChatPreferencesHelper.getUserAvatar(itemView.getContext());
                }
            }
            bindInitialsAvatar(ivAvatar, tvInitials, displayName);
            if (avatarUrl != null && !avatarUrl.trim().isEmpty()) {
                String fullUrl = com.zez.app.util.ChatApiClient.getAbsoluteMediaUrl(itemView.getContext(), avatarUrl);
                final String fallbackName = displayName;
                final TextView initialsRef = tvInitials;
                com.bumptech.glide.Glide.with(itemView.getContext())
                        .load(fullUrl)
                        .override(144, 144)
                        .circleCrop()
                        .listener(new com.bumptech.glide.request.RequestListener<android.graphics.drawable.Drawable>() {
                            @Override
                            public boolean onLoadFailed(@androidx.annotation.Nullable com.bumptech.glide.load.engine.GlideException e, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, boolean isFirstResource) {
                                bindInitialsAvatar(ivAvatar, initialsRef, fallbackName);
                                return true;
                            }

                            @Override
                            public boolean onResourceReady(android.graphics.drawable.Drawable resource, Object model, com.bumptech.glide.request.target.Target<android.graphics.drawable.Drawable> target, com.bumptech.glide.load.DataSource dataSource, boolean isFirstResource) {
                                if (initialsRef != null) initialsRef.setVisibility(View.GONE);
                                ivAvatar.setBackground(null);
                                return false;
                            }
                        })
                        .into(ivAvatar);
            }

            String rawLastMsg = item.getLastMessageText();
            String lastMsg = "No messages yet";
            if (rawLastMsg != null && !rawLastMsg.trim().isEmpty()) {
                com.zez.app.model.ChatMessage previewMsg = new com.zez.app.model.ChatMessage();
                previewMsg.setMessageText(rawLastMsg);
                lastMsg = previewMsg.getDisplaySnippet();
            }
            tvLastMessage.setText(lastMsg);

            // Outgoing delivery / read tick outside the chat thread (WhatsApp style)
            if (ivTick != null) {
                boolean hasPreviewMsg = rawLastMsg != null && !rawLastMsg.trim().isEmpty();
                boolean sentByMe = hasPreviewMsg && myUserId != null && !myUserId.isEmpty()
                        && myUserId.equals(item.getLastMessageSenderId());
                if (sentByMe) {
                    String status = item.getLastMessageStatus() != null ? item.getLastMessageStatus() : "sent";
                    ivTick.setVisibility(View.VISIBLE);
                    int mutedTick = itemView.getContext().getResources().getColor(R.color.theme_text_secondary);
                    if ("read".equals(status)) {
                        ivTick.setImageResource(R.drawable.ic_check_double);
                        ivTick.setColorFilter(Color.parseColor("#34B7F1"));
                    } else if ("delivered".equals(status)) {
                        ivTick.setImageResource(R.drawable.ic_check_double);
                        ivTick.setColorFilter(mutedTick);
                    } else if ("pending".equals(status)) {
                        ivTick.setImageResource(R.drawable.ic_clock);
                        ivTick.setColorFilter(mutedTick);
                    } else if ("failed".equals(status)) {
                        ivTick.setImageResource(R.drawable.ic_refresh);
                        ivTick.setColorFilter(Color.parseColor("#E53935"));
                    } else {
                        ivTick.setImageResource(R.drawable.ic_check_single);
                        ivTick.setColorFilter(mutedTick);
                    }
                } else {
                    ivTick.setVisibility(View.GONE);
                    ivTick.clearColorFilter();
                }
            }

            // Format timestamp
            String rawTime = item.getLastMessageTime();
            if (rawTime != null && !rawTime.isEmpty()) {
                try {
                    String cleanIso = rawTime.split("\\.")[0];
                    Date date = isoFmt.parse(cleanIso);
                    if (date != null) {
                        java.util.Calendar nowCal = java.util.Calendar.getInstance();
                        java.util.Calendar msgCal = java.util.Calendar.getInstance();
                        msgCal.setTime(date);

                        boolean isToday = nowCal.get(java.util.Calendar.YEAR) == msgCal.get(java.util.Calendar.YEAR)
                                && nowCal.get(java.util.Calendar.DAY_OF_YEAR) == msgCal.get(java.util.Calendar.DAY_OF_YEAR);

                        nowCal.add(java.util.Calendar.DAY_OF_YEAR, -1);
                        boolean isYesterday = nowCal.get(java.util.Calendar.YEAR) == msgCal.get(java.util.Calendar.YEAR)
                                && nowCal.get(java.util.Calendar.DAY_OF_YEAR) == msgCal.get(java.util.Calendar.DAY_OF_YEAR);

                        if (isToday) {
                            tvTime.setText(timeFmt.format(date));
                        } else if (isYesterday) {
                            tvTime.setText("Yesterday");
                        } else {
                            long diff = System.currentTimeMillis() - date.getTime();
                            if (diff < 7L * 24 * 60 * 60 * 1000) {
                                tvTime.setText(new SimpleDateFormat("EEE", Locale.getDefault()).format(date));
                            } else {
                                tvTime.setText(dateFmt.format(date));
                            }
                        }
                    } else {
                        tvTime.setText("");
                    }
                } catch (Exception e) {
                    tvTime.setText("");
                }
            } else {
                tvTime.setText("");
            }

            // Unread badge & time emphasis
            int accentColor = com.zez.app.util.PreferencesHelper.getAccentColorInt(itemView.getContext());
            boolean markedUnread = com.zez.app.util.ChatPreferencesHelper.isConversationMarkedUnread(
                    itemView.getContext(), item.getConversationId());
            if (item.getUnreadCount() > 0 || markedUnread) {
                tvUnreadBadge.setVisibility(View.VISIBLE);
                tvUnreadBadge.setText(item.getUnreadCount() > 99 ? "99+"
                        : (item.getUnreadCount() > 0 ? String.valueOf(item.getUnreadCount()) : "•"));
                if (tvUnreadBadge.getBackground() != null) {
                    tvUnreadBadge.getBackground().mutate().setTint(accentColor);
                }
                tvTime.setTextColor(accentColor);
                tvTime.setTypeface(null, android.graphics.Typeface.BOLD);
                tvLastMessage.setTextColor(itemView.getContext().getResources().getColor(R.color.theme_text_primary));
            } else {
                tvUnreadBadge.setVisibility(View.GONE);
                tvTime.setTextColor(itemView.getContext().getResources().getColor(R.color.theme_text_secondary));
                tvTime.setTypeface(null, android.graphics.Typeface.NORMAL);
                tvLastMessage.setTextColor(itemView.getContext().getResources().getColor(R.color.theme_text_secondary));
            }

            // Mute / Favorite / Pin badges
            boolean isMuted = com.zez.app.util.ChatPreferencesHelper.isConversationMuted(itemView.getContext(), item.getConversationId());
            if (ivMute != null) {
                ivMute.setVisibility(isMuted ? View.VISIBLE : View.GONE);
            }
            boolean isFavorite = com.zez.app.util.ChatPreferencesHelper.isConversationFavorite(itemView.getContext(), item.getConversationId());
            if (ivFavorite != null) {
                ivFavorite.setVisibility(isFavorite ? View.VISIBLE : View.GONE);
            }
            boolean isPinned = com.zez.app.util.ChatPreferencesHelper.isConversationPinned(itemView.getContext(), item.getConversationId());
            if (ivPin != null) {
                ivPin.setVisibility(isPinned ? View.VISIBLE : View.GONE);
            }
            bindTypingAndPresence(item, isTyping);

            View avatarClickTarget = layoutAvatar != null ? layoutAvatar : ivAvatar;
            if (avatarClickTarget != null) {
                avatarClickTarget.setOnClickListener(v -> {
                    if (adapter.isSelectionMode()) {
                        adapter.toggleSelection(item);
                    } else if (adapter.avatarClickListener != null) {
                        adapter.avatarClickListener.onAvatarClick(item);
                    } else if (listener != null) {
                        listener.onConversationClick(item);
                    }
                });
            }

            itemView.setOnLongClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                adapter.toggleSelection(item);
                return true;
            });

            itemView.setOnClickListener(v -> {
                if (adapter.isSelectionMode()) {
                    adapter.toggleSelection(item);
                } else if (listener != null) {
                    listener.onConversationClick(item);
                }
            });
        }

        public static void bindInitialsAvatar(ImageView ivAvatar, TextView tvInitials, String name) {
            if (ivAvatar != null) {
                ivAvatar.setImageDrawable(null);
                ivAvatar.clearColorFilter();
                ivAvatar.setPadding(0, 0, 0, 0);
                int primary = com.zez.app.theme.ThemeManager.getPrimaryColor(ivAvatar.getContext());
                android.graphics.drawable.GradientDrawable bgCircle = new android.graphics.drawable.GradientDrawable();
                bgCircle.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                bgCircle.setColor(primary);
                androidx.core.view.ViewCompat.setBackgroundTintList(ivAvatar, null);
                ivAvatar.setBackground(bgCircle);
            }
            if (tvInitials != null) {
                String trimmed = name != null ? name.trim() : "";
                String initials = "?";
                if (!trimmed.isEmpty()) {
                    String[] parts = trimmed.split("\\s+");
                    if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
                        initials = ("" + parts[0].charAt(0) + parts[1].charAt(0)).toUpperCase(java.util.Locale.ROOT);
                    } else {
                        initials = String.valueOf(trimmed.charAt(0)).toUpperCase(java.util.Locale.ROOT);
                    }
                }
                tvInitials.setVisibility(View.VISIBLE);
                tvInitials.setText(initials);
                tvInitials.setTextColor(Color.WHITE);
            }
        }
    }
}
