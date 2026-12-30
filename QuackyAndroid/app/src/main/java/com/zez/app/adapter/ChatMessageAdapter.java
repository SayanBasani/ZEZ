package com.zez.app.adapter;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.text.SpannableStringBuilder;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.zez.app.R;
import com.zez.app.model.ChatMessage;
import com.zez.app.util.ChatApiClient;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class ChatMessageAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private static final int TYPE_DATE_HEADER = 0;
    private static final int TYPE_INCOMING = 1;
    private static final int TYPE_OUTGOING = 2;

    private static final String PAYLOAD_SELECTION = "selection_payload";
    private static final String PAYLOAD_GROUPING = "grouping_payload";
    private static final String PAYLOAD_AUDIO = "audio_payload";
    private static final long GROUPING_TIME_GAP_MS = 3L * 60L * 1000L;

    public static class ChatRowItem {
        public boolean isHeader;
        public String headerDate;
        public ChatMessage message;
        public boolean groupedWithPrev;
        public boolean groupedWithNext;
        String snapText;
        String snapStatus;
        String snapReaction;
        String snapMediaUrl;
        String snapLocalUri;
        boolean snapDeleted;
        boolean snapStarred;
        boolean snapGroupedPrev;
        boolean snapGroupedNext;

        public static ChatRowItem header(String date) {
            ChatRowItem item = new ChatRowItem();
            item.isHeader = true;
            item.headerDate = date;
            return item;
        }

        public static ChatRowItem message(ChatMessage msg) {
            ChatRowItem item = new ChatRowItem();
            item.isHeader = false;
            item.message = msg;
            item.captureSnapshot();
            return item;
        }

        void captureSnapshot() {
            if (message != null) {
                snapText = message.getMessageText();
                snapStatus = message.getStatus();
                snapReaction = message.getReaction();
                snapMediaUrl = message.getMediaUrl();
                snapLocalUri = message.getLocalUri();
                snapDeleted = message.isDeletedForEveryone();
                snapStarred = message.isStarred();
            }
            snapGroupedPrev = groupedWithPrev;
            snapGroupedNext = groupedWithNext;
        }
    }

    private final String currentUserId;
    private final List<ChatRowItem> rowItems = new ArrayList<>();
    private final java.util.Set<String> selectedMessageIds = new java.util.HashSet<>();
    private boolean isSelectionMode = false;
    private String highlightedMessageId = null;
    private static SimpleDateFormat createUtcIsoFormat() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf;
    }
    private final SimpleDateFormat isoFormat = createUtcIsoFormat();
    private final SimpleDateFormat timeFormat = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat dayFormat = new SimpleDateFormat("MMM d, yyyy", Locale.getDefault());

    public interface OnMessageActionListener {
        void onSelectionChanged(int selectedCount);
        void onMessageLongClick(ChatMessage message, View anchorView);
    }

    public interface OnMediaRetryListener {
        void onMediaRetry(ChatMessage message);
    }

    public interface OnGameInviteClickListener {
        void onGameInviteClick(ChatMessage message);
    }

    public interface OnGameDeclineClickListener {
        void onGameDeclineClick(ChatMessage message);
    }

    public interface OnQuoteClickListener {
        void onQuoteClick(ChatMessage message);
    }

    private OnMessageActionListener actionListener;
    private OnMediaRetryListener retryListener;
    private OnGameInviteClickListener gameInviteClickListener;
    private OnGameDeclineClickListener gameDeclineClickListener;
    private OnQuoteClickListener quoteClickListener;
    private static final java.util.Set<String> declinedGameInviteIds =
            java.util.Collections.synchronizedSet(new java.util.HashSet<>());

    public void markGameInviteDeclined(String gameId) {
        if (gameId != null && !gameId.trim().isEmpty()) {
            declinedGameInviteIds.add(gameId.trim());
            notifyDataSetChanged();
        }
    }

    public void setOnMessageActionListener(OnMessageActionListener listener) {
        this.actionListener = listener;
    }

    public void setOnMediaRetryListener(OnMediaRetryListener retryListener) {
        this.retryListener = retryListener;
    }

    public void setOnGameInviteClickListener(OnGameInviteClickListener listener) {
        this.gameInviteClickListener = listener;
    }

    public void setOnGameDeclineClickListener(OnGameDeclineClickListener listener) {
        this.gameDeclineClickListener = listener;
    }

    public void setOnQuoteClickListener(OnQuoteClickListener listener) {
        this.quoteClickListener = listener;
    }

    public String findMediaUrlForQuote(String quotedSender, String quotedText) {
        if (quotedText != null && !quotedText.isEmpty()) {
            for (int i = rowItems.size() - 1; i >= 0; i--) {
                ChatRowItem item = rowItems.get(i);
                if (!item.isHeader && item.message != null) {
                    ChatMessage m = item.message;
                    String source = (m.getLocalUri() != null && !m.getLocalUri().trim().isEmpty())
                            ? m.getLocalUri().trim()
                            : m.getMediaUrl();
                    if (source != null && !source.trim().isEmpty()) {
                        String snip = m.getDisplaySnippet();
                        if (quotedText.equals(snip) || (m.getMessageText() != null && m.getMessageText().equals(quotedText))) {
                            return source;
                        }
                    }
                }
            }
        }
        for (int i = rowItems.size() - 1; i >= 0; i--) {
            ChatRowItem item = rowItems.get(i);
            if (!item.isHeader && item.message != null) {
                ChatMessage m = item.message;
                String source = (m.getLocalUri() != null && !m.getLocalUri().trim().isEmpty())
                        ? m.getLocalUri().trim()
                        : m.getMediaUrl();
                if (source != null && !source.trim().isEmpty()) {
                    return source;
                }
            }
        }
        return null;
    }

    public static boolean isColorDark(int color) {
        double darkness = 1 - (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return darkness >= 0.5;
    }

    public boolean isSelectionMode() {
        return isSelectionMode;
    }

    public void toggleSelection(ChatMessage msg) {
        if (msg == null || msg.getId() == null) return;
        String targetId = msg.getId();
        if (selectedMessageIds.contains(targetId)) {
            selectedMessageIds.remove(targetId);
        } else {
            selectedMessageIds.add(targetId);
        }
        isSelectionMode = !selectedMessageIds.isEmpty();
        int idx = findRowIndexByMessageId(targetId);
        if (idx >= 0) {
            notifyItemChanged(idx, PAYLOAD_SELECTION);
        } else {
            notifyItemRangeChanged(0, rowItems.size(), PAYLOAD_SELECTION);
        }
        if (actionListener != null) {
            actionListener.onSelectionChanged(selectedMessageIds.size());
        }
    }

    public void clearSelection() {
        selectedMessageIds.clear();
        isSelectionMode = false;
        notifyItemRangeChanged(0, rowItems.size(), PAYLOAD_SELECTION);
        if (actionListener != null) {
            actionListener.onSelectionChanged(0);
        }
    }

    public List<ChatMessage> getSelectedMessages() {
        List<ChatMessage> list = new ArrayList<>();
        for (ChatRowItem row : rowItems) {
            if (!row.isHeader && row.message != null && selectedMessageIds.contains(row.message.getId())) {
                list.add(row.message);
            }
        }
        return list;
    }

    public void setHighlightedMessageId(String messageId) {
        String prevId = this.highlightedMessageId;
        this.highlightedMessageId = messageId;
        int prevIdx = findRowIndexByMessageId(prevId);
        if (prevIdx >= 0) notifyItemChanged(prevIdx, PAYLOAD_SELECTION);
        int nextIdx = findRowIndexByMessageId(messageId);
        if (nextIdx >= 0 && nextIdx != prevIdx) notifyItemChanged(nextIdx, PAYLOAD_SELECTION);
    }

    private int findRowIndexByMessageId(String messageId) {
        if (messageId == null) return -1;
        for (int i = 0; i < rowItems.size(); i++) {
            ChatRowItem row = rowItems.get(i);
            if (!row.isHeader && row.message != null && messageId.equals(row.message.getId())) {
                return i;
            }
        }
        return -1;
    }

    public List<Integer> searchMessagePositions(String query) {
        List<Integer> matches = new ArrayList<>();
        if (query == null || query.trim().isEmpty()) return matches;
        String q = query.trim().toLowerCase(Locale.getDefault());
        for (int i = 0; i < rowItems.size(); i++) {
            ChatRowItem item = rowItems.get(i);
            if (!item.isHeader && item.message != null && item.message.getMessageText() != null) {
                if (item.message.getMessageText().toLowerCase(Locale.getDefault()).contains(q)) {
                    matches.add(i);
                }
            }
        }
        return matches;
    }

    public void updateAudioProgress(String messageId) {
        int idx = findRowIndexByMessageId(messageId);
        if (idx >= 0) {
            notifyItemChanged(idx, PAYLOAD_AUDIO);
        }
    }

    public void updateMessageReaction(String messageId, String reaction) {
        if (messageId == null) return;
        for (int i = 0; i < rowItems.size(); i++) {
            ChatRowItem row = rowItems.get(i);
            if (!row.isHeader && row.message != null && messageId.equals(row.message.getId())) {
                if (java.util.Objects.equals(row.message.getReaction(), reaction)) {
                    return;
                }
                row.message.setReaction(reaction);
                notifyItemChanged(i, "reaction_payload");
                break;
            }
        }
    }

    public void markMessageDeleted(String messageId) {
        if (messageId == null) return;
        for (int i = 0; i < rowItems.size(); i++) {
            ChatRowItem row = rowItems.get(i);
            if (!row.isHeader && row.message != null && messageId.equals(row.message.getId())) {
                if (row.message.isDeletedForEveryone()) return;
                row.message.setDeletedForEveryone(true);
                row.message.setMessageText("🚫 This message was deleted");
                row.message.setMediaUrl(null);
                row.message.setReaction(null);
                notifyItemChanged(i);
                break;
            }
        }
    }

    public void removeMessages(List<String> messageIds) {
        if (messageIds == null || messageIds.isEmpty()) return;
        for (String id : messageIds) {
            for (int i = rowItems.size() - 1; i >= 0; i--) {
                ChatRowItem row = rowItems.get(i);
                if (!row.isHeader && row.message != null && id.equals(row.message.getId())) {
                    rowItems.remove(i);
                    notifyItemRemoved(i);
                    break;
                }
            }
        }
    }

    public ChatMessageAdapter(String currentUserId) {
        this.currentUserId = currentUserId;
        this.isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        if (position >= 0 && position < rowItems.size()) {
            ChatRowItem item = rowItems.get(position);
            if (item != null) {
                if (item.isHeader) {
                    return ("header_" + item.headerDate).hashCode();
                } else if (item.message != null && item.message.getId() != null) {
                    return item.message.getId().hashCode();
                }
            }
        }
        return position;
    }

    public void setMessages(List<ChatMessage> messages) {
        final List<ChatRowItem> oldRows = new ArrayList<>(rowItems);
        final List<ChatRowItem> nextRows = new ArrayList<>();
        if (messages != null && !messages.isEmpty()) {
            String lastDay = null;
            for (ChatMessage m : messages) {
                String day = getDayString(m.getCreatedAt());
                if (!day.equals(lastDay)) {
                    lastDay = day;
                    nextRows.add(ChatRowItem.header(day));
                }
                nextRows.add(ChatRowItem.message(m));
            }
        }
        recomputeGrouping(nextRows);
        androidx.recyclerview.widget.DiffUtil.DiffResult diffResult =
                androidx.recyclerview.widget.DiffUtil.calculateDiff(new androidx.recyclerview.widget.DiffUtil.Callback() {
                    @Override
                    public int getOldListSize() {
                        return oldRows.size();
                    }

                    @Override
                    public int getNewListSize() {
                        return nextRows.size();
                    }

                    @Override
                    public boolean areItemsTheSame(int oldPos, int newPos) {
                        ChatRowItem o = oldRows.get(oldPos);
                        ChatRowItem n = nextRows.get(newPos);
                        if (o.isHeader != n.isHeader) return false;
                        if (o.isHeader) {
                            return java.util.Objects.equals(o.headerDate, n.headerDate);
                        }
                        if (o.message == null || n.message == null) return o.message == n.message;
                        return java.util.Objects.equals(o.message.getId(), n.message.getId());
                    }

                    @Override
                    public boolean areContentsTheSame(int oldPos, int newPos) {
                        ChatRowItem o = oldRows.get(oldPos);
                        ChatRowItem n = nextRows.get(newPos);
                        if (o.isHeader) {
                            return java.util.Objects.equals(o.headerDate, n.headerDate);
                        }
                        if (o.message == null || n.message == null) return o.message == n.message;
                        return o.snapGroupedPrev == n.groupedWithPrev
                                && o.snapGroupedNext == n.groupedWithNext
                                && o.snapDeleted == n.message.isDeletedForEveryone()
                                && o.snapStarred == n.message.isStarred()
                                && java.util.Objects.equals(o.snapText, n.message.getMessageText())
                                && java.util.Objects.equals(o.snapStatus, n.message.getStatus())
                                && java.util.Objects.equals(o.snapReaction, n.message.getReaction())
                                && java.util.Objects.equals(o.snapMediaUrl, n.message.getMediaUrl())
                                && java.util.Objects.equals(o.snapLocalUri, n.message.getLocalUri());
                    }

                    @androidx.annotation.Nullable
                    @Override
                    public Object getChangePayload(int oldPos, int newPos) {
                        ChatRowItem o = oldRows.get(oldPos);
                        ChatRowItem n = nextRows.get(newPos);
                        if (o.isHeader || o.message == null || n.message == null) return null;
                        boolean baseSame = o.snapDeleted == n.message.isDeletedForEveryone()
                                && o.snapStarred == n.message.isStarred()
                                && java.util.Objects.equals(o.snapText, n.message.getMessageText())
                                && java.util.Objects.equals(o.snapMediaUrl, n.message.getMediaUrl())
                                && java.util.Objects.equals(o.snapLocalUri, n.message.getLocalUri());
                        if (!baseSame) return null;
                        if (o.snapGroupedPrev == n.groupedWithPrev
                                && o.snapGroupedNext == n.groupedWithNext
                                && java.util.Objects.equals(o.snapReaction, n.message.getReaction())
                                && !java.util.Objects.equals(o.snapStatus, n.message.getStatus())) {
                            return "status_payload";
                        }
                        if (o.snapGroupedPrev == n.groupedWithPrev
                                && o.snapGroupedNext == n.groupedWithNext
                                && java.util.Objects.equals(o.snapStatus, n.message.getStatus())
                                && !java.util.Objects.equals(o.snapReaction, n.message.getReaction())) {
                            return "reaction_payload";
                        }
                        if (java.util.Objects.equals(o.snapStatus, n.message.getStatus())
                                && java.util.Objects.equals(o.snapReaction, n.message.getReaction())
                                && (o.snapGroupedPrev != n.groupedWithPrev || o.snapGroupedNext != n.groupedWithNext)) {
                            return PAYLOAD_GROUPING;
                        }
                        return null;
                    }
                });
        for (ChatRowItem row : nextRows) {
            row.captureSnapshot();
        }
        rowItems.clear();
        rowItems.addAll(nextRows);
        diffResult.dispatchUpdatesTo(this);
    }

    public void addMessage(ChatMessage message) {
        if (message == null) return;
        int startIndex = rowItems.size();
        String day = getDayString(message.getCreatedAt());
        boolean needHeader = rowItems.isEmpty() || !day.equals(getDayString(rowItems.get(rowItems.size() - 1).message != null ? rowItems.get(rowItems.size() - 1).message.getCreatedAt() : null));
        if (needHeader) {
            rowItems.add(ChatRowItem.header(day));
        }
        ChatRowItem newRow = ChatRowItem.message(message);
        rowItems.add(newRow);
        recomputeGrouping();
        for (int i = Math.max(0, startIndex - 1); i < rowItems.size(); i++) {
            rowItems.get(i).captureSnapshot();
        }
        int addedCount = rowItems.size() - startIndex;
        notifyItemRangeInserted(startIndex, addedCount);
        if (startIndex > 0) {
            notifyItemChanged(startIndex - 1, PAYLOAD_GROUPING);
        }
    }

    private void recomputeGrouping() {
        recomputeGrouping(rowItems);
    }

    private void recomputeGrouping(List<ChatRowItem> targetRows) {
        for (int i = 0; i < targetRows.size(); i++) {
            ChatRowItem cur = targetRows.get(i);
            if (cur.isHeader || cur.message == null) {
                cur.groupedWithPrev = false;
                cur.groupedWithNext = false;
                continue;
            }
            boolean curOut = cur.message.getSenderId() != null && cur.message.getSenderId().equals(currentUserId);
            boolean prevSame = false;
            if (i > 0) {
                ChatRowItem prev = targetRows.get(i - 1);
                if (!prev.isHeader && prev.message != null) {
                    boolean prevOut = prev.message.getSenderId() != null && prev.message.getSenderId().equals(currentUserId);
                    prevSame = (curOut == prevOut) && isWithinGroupingGap(prev.message, cur.message);
                }
            }
            boolean nextSame = false;
            if (i + 1 < targetRows.size()) {
                ChatRowItem next = targetRows.get(i + 1);
                if (!next.isHeader && next.message != null) {
                    boolean nextOut = next.message.getSenderId() != null && next.message.getSenderId().equals(currentUserId);
                    nextSame = (curOut == nextOut) && isWithinGroupingGap(cur.message, next.message);
                }
            }
            cur.groupedWithPrev = prevSame;
            cur.groupedWithNext = nextSame;
        }
    }

    private boolean isWithinGroupingGap(ChatMessage earlier, ChatMessage later) {
        long t1 = parseUtcTimestampMs(earlier != null ? earlier.getCreatedAt() : null);
        long t2 = parseUtcTimestampMs(later != null ? later.getCreatedAt() : null);
        if (t1 <= 0 || t2 <= 0) return false;
        return Math.abs(t2 - t1) <= GROUPING_TIME_GAP_MS;
    }

    private long parseUtcTimestampMs(String rawTime) {
        if (rawTime == null || rawTime.isEmpty()) return -1L;
        try {
            String clean = rawTime.replace("Z", "").split("\\.")[0];
            synchronized (isoFormat) {
                Date d = isoFormat.parse(clean);
                return d != null ? d.getTime() : -1L;
            }
        } catch (Exception e) {
            return -1L;
        }
    }

    public int prependMessages(List<ChatMessage> olderMessages) {
        if (olderMessages == null || olderMessages.isEmpty()) return 0;
        List<ChatMessage> combined = new ArrayList<>();
        combined.addAll(olderMessages);
        for (ChatRowItem row : rowItems) {
            if (!row.isHeader && row.message != null) {
                combined.add(row.message);
            }
        }
        int oldCount = rowItems.size();
        setMessages(combined);
        return rowItems.size() - oldCount;
    }

    public ChatMessage getMessageAt(int position) {
        if (position >= 0 && position < rowItems.size()) {
            ChatRowItem row = rowItems.get(position);
            if (!row.isHeader) {
                return row.message;
            }
        }
        return null;
    }

    public void updateMessageStatus(String messageId, String newStatus) {
        if (messageId == null || newStatus == null) return;
        for (int i = 0; i < rowItems.size(); i++) {
            ChatRowItem row = rowItems.get(i);
            if (!row.isHeader && row.message != null && messageId.equals(row.message.getId())) {
                if (newStatus.equalsIgnoreCase(row.message.getStatus())) {
                    return;
                }
                row.message.setStatus(newStatus);
                notifyItemChanged(i, "status_payload");
                break;
            }
        }
    }

    public void updateTempMessage(String tempId, String realId, String newStatus) {
        for (int i = 0; i < rowItems.size(); i++) {
            ChatRowItem row = rowItems.get(i);
            if (!row.isHeader && row.message != null) {
                if ((tempId != null && tempId.equals(row.message.getId())) || (realId != null && realId.equals(row.message.getId()))) {
                    if (realId != null) row.message.setId(realId);
                    if (newStatus != null) row.message.setStatus(newStatus);
                    notifyItemChanged(i);
                    return;
                }
            }
        }
    }

    public void updateTempMessage(String tempId, ChatMessage realMsg) {
        if (realMsg == null) return;
        String realId = realMsg.getId();
        String newStatus = realMsg.getStatus();
        for (int i = 0; i < rowItems.size(); i++) {
            ChatRowItem row = rowItems.get(i);
            if (!row.isHeader && row.message != null) {
                if ((tempId != null && tempId.equals(row.message.getId())) || (realId != null && realId.equals(row.message.getId()))) {
                    if (realId != null) row.message.setId(realId);
                    if (newStatus != null) row.message.setStatus(newStatus);
                    if (realMsg.getMediaUrl() != null) row.message.setMediaUrl(realMsg.getMediaUrl());
                    if (realMsg.getLocalUri() != null) row.message.setLocalUri(realMsg.getLocalUri());
                    if (realMsg.getMediaType() != null) row.message.setMediaType(realMsg.getMediaType());
                    if (realMsg.getFileName() != null) row.message.setFileName(realMsg.getFileName());
                    if (realMsg.getFileSize() != null && realMsg.getFileSize() > 0) row.message.setFileSize(realMsg.getFileSize());
                    if (realMsg.getCreatedAt() != null && !realMsg.getCreatedAt().isEmpty()) row.message.setCreatedAt(realMsg.getCreatedAt());
                    notifyItemChanged(i);
                    return;
                }
            }
        }
    }

    private String getDayString(String rawTime) {
        if (rawTime == null || rawTime.isEmpty()) return "Today";
        try {
            String clean = rawTime.split("\\.")[0];
            Date d = isoFormat.parse(clean);
            if (d == null) return "Today";

            java.util.Calendar nowCal = java.util.Calendar.getInstance();
            java.util.Calendar msgCal = java.util.Calendar.getInstance();
            msgCal.setTime(d);

            boolean isToday = nowCal.get(java.util.Calendar.YEAR) == msgCal.get(java.util.Calendar.YEAR)
                    && nowCal.get(java.util.Calendar.DAY_OF_YEAR) == msgCal.get(java.util.Calendar.DAY_OF_YEAR);
            if (isToday) return "Today";

            nowCal.add(java.util.Calendar.DAY_OF_YEAR, -1);
            boolean isYesterday = nowCal.get(java.util.Calendar.YEAR) == msgCal.get(java.util.Calendar.YEAR)
                    && nowCal.get(java.util.Calendar.DAY_OF_YEAR) == msgCal.get(java.util.Calendar.DAY_OF_YEAR);
            if (isYesterday) return "Yesterday";

            return dayFormat.format(d);
        } catch (Exception e) {
            return "Today";
        }
    }

    @Override
    public int getItemViewType(int position) {
        ChatRowItem item = rowItems.get(position);
        if (item.isHeader) return TYPE_DATE_HEADER;
        if (item.message != null && currentUserId != null && currentUserId.equals(item.message.getSenderId())) {
            return TYPE_OUTGOING;
        }
        return TYPE_INCOMING;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_DATE_HEADER) {
            View view = inflater.inflate(R.layout.item_chat_date_header, parent, false);
            return new DateHeaderViewHolder(view);
        } else if (viewType == TYPE_OUTGOING) {
            View view = inflater.inflate(R.layout.item_message_outgoing, parent, false);
            return new OutgoingViewHolder(view);
        } else {
            View view = inflater.inflate(R.layout.item_message_incoming, parent, false);
            return new IncomingViewHolder(view);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        onBindViewHolder(holder, position, java.util.Collections.emptyList());
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position, @NonNull List<Object> payloads) {
        holder.itemView.setTranslationX(0f);
        ChatRowItem item = rowItems.get(position);
        if (item == null) return;

        if (!payloads.isEmpty() && item.message != null) {
            if (payloads.contains("status_payload")) {
                if (holder instanceof OutgoingViewHolder) {
                    ((OutgoingViewHolder) holder).bindStatusOnly(item.message);
                }
                return;
            }
            if (payloads.contains("reaction_payload")) {
                if (holder instanceof OutgoingViewHolder) {
                    ((OutgoingViewHolder) holder).bindReactionOnly(item.message);
                    return;
                } else if (holder instanceof IncomingViewHolder) {
                    ((IncomingViewHolder) holder).bindReactionOnly(item.message);
                    return;
                }
            }
            if (payloads.contains(PAYLOAD_AUDIO)) {
                if (holder instanceof OutgoingViewHolder) {
                    ((OutgoingViewHolder) holder).bindAudioProgressOnly(item.message);
                    return;
                } else if (holder instanceof IncomingViewHolder) {
                    ((IncomingViewHolder) holder).bindAudioProgressOnly(item.message);
                    return;
                }
            }
            if (payloads.contains(PAYLOAD_SELECTION)) {
                bindSelectionAndClicks(holder, item);
                return;
            }
            if (payloads.contains(PAYLOAD_GROUPING)) {
                if (holder instanceof OutgoingViewHolder) {
                    applyBubbleGrouping(holder.itemView, ((OutgoingViewHolder) holder).layoutBubble, true, item.groupedWithPrev, item.groupedWithNext);
                } else if (holder instanceof IncomingViewHolder) {
                    applyBubbleGrouping(holder.itemView, ((IncomingViewHolder) holder).layoutBubble, false, item.groupedWithPrev, item.groupedWithNext);
                }
                return;
            }
        }

        if (holder instanceof DateHeaderViewHolder) {
            ((DateHeaderViewHolder) holder).tvHeader.setText(item.headerDate);
            holder.itemView.setBackgroundColor(Color.TRANSPARENT);
            holder.itemView.setOnLongClickListener(null);
            holder.itemView.setOnClickListener(null);
        } else if (holder instanceof OutgoingViewHolder) {
            OutgoingViewHolder vh = (OutgoingViewHolder) holder;
            applyBubbleGrouping(vh.itemView, vh.layoutBubble, true, item.groupedWithPrev, item.groupedWithNext);
            vh.bind(item.message, this, isoFormat, timeFormat);
            bindSelectionAndClicks(holder, item);
        } else if (holder instanceof IncomingViewHolder) {
            IncomingViewHolder vh = (IncomingViewHolder) holder;
            applyBubbleGrouping(vh.itemView, vh.layoutBubble, false, item.groupedWithPrev, item.groupedWithNext);
            vh.bind(item.message, this, isoFormat, timeFormat);
            bindSelectionAndClicks(holder, item);
        }
    }

    private void applyBubbleGrouping(View itemView, View bubble, boolean isOutgoing,
                                     boolean groupedWithPrev, boolean groupedWithNext) {
        float density = itemView.getResources().getDisplayMetrics().density;
        int sidePad = Math.round(14f * density);
        int topPad = Math.round((groupedWithPrev ? 1.5f : 5f) * density);
        int bottomPad = Math.round((groupedWithNext ? 1.5f : 5f) * density);
        itemView.setPadding(sidePad, topPad, sidePad, bottomPad);

        if (bubble != null) {
            int bgRes;
            if (isOutgoing) {
                bgRes = groupedWithNext ? R.drawable.bg_bubble_outgoing_grouped : R.drawable.bg_bubble_outgoing;
            } else {
                bgRes = groupedWithNext ? R.drawable.bg_bubble_incoming_grouped : R.drawable.bg_bubble_incoming;
            }
            bubble.setBackgroundResource(bgRes);
        }
    }

    private void bindSelectionAndClicks(RecyclerView.ViewHolder holder, ChatRowItem item) {
        if (item == null || item.message == null) return;
        ChatMessage msg = item.message;

        if (selectedMessageIds.contains(msg.getId())) {
            holder.itemView.setBackgroundColor(com.zez.app.theme.ThemeManager.getSelectionHighlightColor(holder.itemView.getContext()));
        } else if (highlightedMessageId != null && highlightedMessageId.equals(msg.getId())) {
            holder.itemView.setBackgroundColor(Color.parseColor("#44F59E0B"));
        } else {
            holder.itemView.setBackgroundColor(Color.TRANSPARENT);
        }

        holder.itemView.setOnLongClickListener(v -> {
            if (msg.isDeletedForEveryone()) return false;
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            if (!selectedMessageIds.contains(msg.getId())) {
                toggleSelection(msg);
            }
            if (actionListener != null) {
                actionListener.onMessageLongClick(msg, holder.itemView);
            }
            return true;
        });

        holder.itemView.setOnClickListener(v -> {
            if (isSelectionMode) {
                toggleSelection(msg);
            }
        });
    }

    @Override
    public int getItemCount() {
        return rowItems.size();
    }

    public static class DateHeaderViewHolder extends RecyclerView.ViewHolder {
        TextView tvHeader;
        DateHeaderViewHolder(@NonNull View itemView) {
            super(itemView);
            tvHeader = itemView.findViewById(R.id.tv_chat_date_header);
        }
    }

    public static class OutgoingViewHolder extends RecyclerView.ViewHolder {
        TextView tvText;
        TextView tvTime;
        ImageView ivTick;
        FrameLayout layoutMedia;
        ImageView ivImage;
        ImageView ivPlay;
        FrameLayout layoutMediaProgress;
        ProgressBar pbMediaProgress;
        FrameLayout layoutMediaRetry;
        ImageView btnMediaRetry;
        LinearLayout layoutFile;
        TextView tvFileName;
        TextView tvFileSize;
        LinearLayout layoutQuote;
        TextView tvQuoteSender;
        TextView tvQuoteText;
        ImageView ivQuoteImage;
        LinearLayout layoutReaction;
        TextView tvReaction;
        LinearLayout layoutGameCard;
        TextView tvGameTitle;
        TextView tvGameSubtitle;
        TextView tvGameCta;
        View layoutBubble;
        ImageView ivStarred;
        View layoutMeta;
        View layoutMediaMeta;
        TextView tvMediaTime;
        ImageView ivMediaTick;
        View layoutAudio;
        android.widget.ImageButton btnAudioPlay;
        com.zez.app.view.VoiceWaveformView waveAudio;
        TextView tvAudioDuration;
        TextView tvAudioSpeed;

        OutgoingViewHolder(@NonNull View itemView) {
            super(itemView);
            layoutBubble = itemView.findViewById(R.id.layout_bubble_outgoing);
            tvText = itemView.findViewById(R.id.tv_msg_outgoing_text);
            tvTime = itemView.findViewById(R.id.tv_msg_outgoing_time);
            ivTick = itemView.findViewById(R.id.iv_msg_status_tick);
            ivStarred = itemView.findViewById(R.id.iv_msg_outgoing_starred);
            layoutMeta = itemView.findViewById(R.id.layout_msg_outgoing_meta);
            layoutMediaMeta = itemView.findViewById(R.id.layout_msg_outgoing_media_meta);
            tvMediaTime = itemView.findViewById(R.id.tv_msg_outgoing_media_time);
            ivMediaTick = itemView.findViewById(R.id.iv_msg_outgoing_media_tick);
            layoutAudio = itemView.findViewById(R.id.layout_msg_outgoing_audio);
            btnAudioPlay = itemView.findViewById(R.id.btn_msg_outgoing_audio_play);
            waveAudio = itemView.findViewById(R.id.wave_msg_outgoing_audio);
            tvAudioDuration = itemView.findViewById(R.id.tv_msg_outgoing_audio_duration);
            tvAudioSpeed = itemView.findViewById(R.id.tv_msg_outgoing_audio_speed);
            layoutMedia = itemView.findViewById(R.id.layout_msg_outgoing_media);
            ivImage = itemView.findViewById(R.id.iv_msg_outgoing_image);
            ivPlay = itemView.findViewById(R.id.iv_msg_outgoing_play);
            layoutMediaProgress = itemView.findViewById(R.id.layout_msg_outgoing_media_progress);
            pbMediaProgress = itemView.findViewById(R.id.pb_msg_outgoing_media_progress);
            layoutMediaRetry = itemView.findViewById(R.id.layout_msg_outgoing_media_retry);
            btnMediaRetry = itemView.findViewById(R.id.btn_msg_outgoing_media_retry);
            layoutFile = itemView.findViewById(R.id.layout_msg_outgoing_file);
            tvFileName = itemView.findViewById(R.id.tv_msg_outgoing_filename);
            tvFileSize = itemView.findViewById(R.id.tv_msg_outgoing_filesize);
            layoutQuote = itemView.findViewById(R.id.layout_msg_outgoing_quote);
            tvQuoteSender = itemView.findViewById(R.id.tv_msg_outgoing_quote_sender);
            tvQuoteText = itemView.findViewById(R.id.tv_msg_outgoing_quote_text);
            ivQuoteImage = itemView.findViewById(R.id.iv_msg_outgoing_quote_image);
            layoutReaction = itemView.findViewById(R.id.layout_msg_outgoing_reaction);
            tvReaction = itemView.findViewById(R.id.tv_msg_outgoing_reaction);
            layoutGameCard = itemView.findViewById(R.id.layout_msg_outgoing_game_card);
            tvGameTitle = itemView.findViewById(R.id.tv_msg_outgoing_game_title);
            tvGameSubtitle = itemView.findViewById(R.id.tv_msg_outgoing_game_subtitle);
            tvGameCta = itemView.findViewById(R.id.tv_msg_outgoing_game_cta);
        }

        void bindStatusOnly(ChatMessage msg) {
            if (ivTick == null || msg == null) return;
            if (msg.isDeletedForEveryone()) {
                ivTick.setVisibility(View.GONE);
                if (ivMediaTick != null) ivMediaTick.setVisibility(View.GONE);
                return;
            }
            applyTick(ivTick, msg.getStatus(), true);
            if (ivMediaTick != null) {
                applyTick(ivMediaTick, msg.getStatus(), true);
            }
        }

        void bindAudioProgressOnly(ChatMessage msg) {
            if (msg == null || layoutAudio == null || layoutAudio.getVisibility() != View.VISIBLE) return;
            com.zez.app.util.VoiceNotePlayer vp = com.zez.app.util.VoiceNotePlayer.getInstance();
            boolean active = vp.isPlayingMessage(msg.getId());
            if (btnAudioPlay != null) {
                btnAudioPlay.setImageResource(active ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
            }
            if (waveAudio != null) {
                waveAudio.setProgress(vp.getProgressFor(msg.getId()));
            }
            if (tvAudioDuration != null) {
                int ms = vp.getDisplayDurationMsFor(msg.getId());
                tvAudioDuration.setText(ms > 0 ? com.zez.app.util.VoiceNotePlayer.formatMs(ms) : "Voice note");
            }
            if (tvAudioSpeed != null) {
                tvAudioSpeed.setText(com.zez.app.util.VoiceNotePlayer.formatSpeedLabel(vp.getCurrentSpeed()));
            }
        }

        void bindReactionOnly(ChatMessage msg) {
            if (layoutReaction == null || tvReaction == null || msg == null) return;
            String formatted = ChatMessage.formatReactionPill(msg.getReaction());
            if (!formatted.isEmpty() && !msg.isDeletedForEveryone()) {
                layoutReaction.setVisibility(View.VISIBLE);
                tvReaction.setText(formatted);
            } else {
                layoutReaction.setVisibility(View.GONE);
            }
        }

        void bind(ChatMessage msg, ChatMessageAdapter adapter, SimpleDateFormat isoFmt, SimpleDateFormat timeFmt) {
            Context outCtx = itemView.getContext();
            int outgoingColor = com.zez.app.util.PreferencesHelper.getEffectiveOutgoingBubbleColorInt(outCtx);
            if (layoutBubble != null && layoutBubble.getBackground() != null) {
                layoutBubble.getBackground().mutate().setTint(outgoingColor);
            }

            int onOutgoingColor = com.zez.app.theme.ThemeManager.getContrastTextColor(outgoingColor);
            String customOutText = com.zez.app.util.PreferencesHelper.getOutgoingTextColor(outCtx);
            if (customOutText != null && !customOutText.isEmpty()) {
                try {
                    int candidate = Color.parseColor(customOutText);
                    if (androidx.core.graphics.ColorUtils.calculateContrast(candidate, outgoingColor) >= 3.0) {
                        onOutgoingColor = candidate;
                    }
                } catch (Exception ignored) {}
            }

            if (msg.isDeletedForEveryone()) {
                tvText.setVisibility(View.VISIBLE);
                tvText.setText("🚫 This message was deleted");
                tvText.setTypeface(null, android.graphics.Typeface.ITALIC);
                tvText.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onOutgoingColor, 185));
                if (layoutMedia != null) layoutMedia.setVisibility(View.GONE);
                if (layoutAudio != null) layoutAudio.setVisibility(View.GONE);
                if (layoutFile != null) layoutFile.setVisibility(View.GONE);
                if (layoutQuote != null) layoutQuote.setVisibility(View.GONE);
                if (layoutReaction != null) layoutReaction.setVisibility(View.GONE);
                if (layoutGameCard != null) layoutGameCard.setVisibility(View.GONE);
                if (layoutMeta != null) layoutMeta.setVisibility(View.VISIBLE);
                if (layoutMediaMeta != null) layoutMediaMeta.setVisibility(View.GONE);
                if (ivTick != null) ivTick.setVisibility(View.GONE);
                if (ivStarred != null) ivStarred.setVisibility(View.GONE);
                tvTime.setText(formatTime(msg.getCreatedAt(), isoFmt, timeFmt));
                tvTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onOutgoingColor, 185));
                return;
            }

            tvText.setTypeface(null, android.graphics.Typeface.NORMAL);
            tvText.setTextColor(onOutgoingColor);
            tvTime.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(onOutgoingColor, 200));
            if (ivTick != null) ivTick.setVisibility(View.VISIBLE);

            if (layoutQuote != null) {
                if (msg.hasQuotedReply()) {
                    layoutQuote.setVisibility(View.VISIBLE);
                    layoutQuote.setOnClickListener(v -> {
                        if (adapter.quoteClickListener != null) {
                            adapter.quoteClickListener.onQuoteClick(msg);
                        }
                    });
                    if (tvQuoteSender != null) tvQuoteSender.setText(msg.getQuotedSender());
                    if (tvQuoteText != null) tvQuoteText.setText(com.zez.app.util.MarkdownRenderer.render(msg.getQuotedText()));
                    if (ivQuoteImage != null) {
                        String qMediaUrl = msg.getQuotedMediaUrl();
                        String qText = msg.getQuotedText();
                        boolean isMedia = (qMediaUrl != null && !qMediaUrl.isEmpty()) ||
                                (qText != null && (qText.contains("Photo") || qText.contains("📷") || qText.contains("Video") || qText.contains("🎥")));
                        if (isMedia) {
                            ivQuoteImage.setVisibility(View.VISIBLE);
                            if (qMediaUrl == null || qMediaUrl.isEmpty()) {
                                qMediaUrl = adapter.findMediaUrlForQuote(msg.getQuotedSender(), qText);
                            }
                            if (qMediaUrl != null && !qMediaUrl.isEmpty()) {
                                Object quoteTarget = (qMediaUrl.startsWith("content://") || qMediaUrl.startsWith("file://"))
                                        ? Uri.parse(qMediaUrl)
                                        : ChatApiClient.getAbsoluteMediaUrl(itemView.getContext(), qMediaUrl);
                                ivQuoteImage.clearColorFilter();
                                Glide.with(itemView.getContext())
                                        .load(quoteTarget)
                                        .centerCrop()
                                        .placeholder(R.drawable.ic_photo_library)
                                        .error(R.drawable.ic_photo_library)
                                        .into(ivQuoteImage);
                            } else {
                                ivQuoteImage.setImageResource(R.drawable.ic_photo_library);
                                ivQuoteImage.setColorFilter(Color.parseColor("#A7F3D0"));
                            }
                        } else {
                            ivQuoteImage.setVisibility(View.GONE);
                        }
                    }
                } else {
                    layoutQuote.setVisibility(View.GONE);
                }
            }

            boolean isOutAudio = msg.isAudioMessage() && ((msg.getMediaUrl() != null && !msg.getMediaUrl().isEmpty()) || (msg.getLocalUri() != null && !msg.getLocalUri().isEmpty()));
            if (isOutAudio) {
                if (layoutMedia != null) layoutMedia.setVisibility(View.GONE);
                if (layoutFile != null) layoutFile.setVisibility(View.GONE);
                bindAudioBubble(itemView.getContext(), msg, layoutAudio, btnAudioPlay, waveAudio, tvAudioDuration, tvAudioSpeed, true, onOutgoingColor);
            } else {
                if (layoutAudio != null) layoutAudio.setVisibility(View.GONE);
                bindMedia(itemView.getContext(), msg, layoutMedia, ivImage, ivPlay, layoutFile, tvFileName, tvFileSize);
            }

            // WhatsApp-style media upload progress & retry overlays
            if (ChatMessage.STATUS_PENDING.equalsIgnoreCase(msg.getStatus())) {
                if (layoutMediaProgress != null) layoutMediaProgress.setVisibility(View.VISIBLE);
                if (layoutMediaRetry != null) layoutMediaRetry.setVisibility(View.GONE);
            } else if (ChatMessage.STATUS_FAILED.equalsIgnoreCase(msg.getStatus())) {
                if (layoutMediaProgress != null) layoutMediaProgress.setVisibility(View.GONE);
                if (layoutMediaRetry != null) layoutMediaRetry.setVisibility(View.VISIBLE);
                if (btnMediaRetry != null) {
                    btnMediaRetry.setOnClickListener(v -> {
                        if (adapter.retryListener != null) adapter.retryListener.onMediaRetry(msg);
                    });
                }
            } else {
                if (layoutMediaProgress != null) layoutMediaProgress.setVisibility(View.GONE);
                if (layoutMediaRetry != null) layoutMediaRetry.setVisibility(View.GONE);
            }

            tvText.setOnClickListener(null);
            if (msg.isGameInvite() && layoutGameCard != null) {
                layoutGameCard.setVisibility(View.VISIBLE);
                tvText.setVisibility(View.GONE);
                if (msg.isSnakesLaddersInvite()) {
                    if (tvGameTitle != null) tvGameTitle.setText("Snakes & Ladders Challenge");
                    long exp = msg.getGameExpiresAtMillis();
                    boolean expired = exp > 0 && System.currentTimeMillis() > exp;
                    boolean declined = declinedGameInviteIds.contains(msg.getGameId());
                    if (tvGameSubtitle != null) {
                        tvGameSubtitle.setText(declined ? "Challenge declined" : (expired ? "Challenge expired" : "Invited by: " + msg.getGameHostName()));
                    }
                    if (tvGameCta != null) tvGameCta.setText(declined ? "Declined" : (expired ? "Expired" : "Open"));
                } else if (msg.isTriangleChainInvite()) {
                    String sizeLabel = "COMPACT_37".equals(msg.getTriangleChainBoardSize()) ? "37 Pegs" : "61 Pegs";
                    if (tvGameTitle != null) tvGameTitle.setText("Triangle Chain (" + sizeLabel + ")");
                    long exp = msg.getGameExpiresAtMillis();
                    boolean expired = exp > 0 && System.currentTimeMillis() > exp;
                    boolean declined = declinedGameInviteIds.contains(msg.getGameId());
                    if (tvGameSubtitle != null) {
                        tvGameSubtitle.setText(declined ? "Challenge declined" : (expired ? "Challenge expired" : "Invited by: " + msg.getGameHostName()));
                    }
                    if (tvGameCta != null) tvGameCta.setText(declined ? "Declined" : (expired ? "Expired" : "Open"));
                } else {
                    if (tvGameTitle != null) tvGameTitle.setText("Tic Tac Toe");
                    if (tvGameSubtitle != null) tvGameSubtitle.setText("Tap Open to play together");
                    if (tvGameCta != null) tvGameCta.setText("Open");
                }
                View.OnClickListener openGame = v -> {
                    if (adapter.gameInviteClickListener != null) {
                        adapter.gameInviteClickListener.onGameInviteClick(msg);
                    }
                };
                layoutGameCard.setOnClickListener(openGame);
                if (tvGameCta != null) tvGameCta.setOnClickListener(openGame);
            } else {
                if (layoutGameCard != null) layoutGameCard.setVisibility(View.GONE);
                if (msg.isGameSummary()) {
                    tvText.setVisibility(View.VISIBLE);
                    tvText.setText("\uD83C\uDFAE " + msg.getGameSummaryText());
                } else if (msg.isContactCard()) {
                    String cName = msg.getSharedContactName();
                    String cPhone = msg.getSharedContactPhone();
                    tvText.setVisibility(View.VISIBLE);
                    tvText.setText(com.zez.app.util.MarkdownRenderer.render("\uD83D\uDC64 **" + cName + "**\n" + cPhone));
                    if (cPhone != null && !cPhone.trim().isEmpty()) {
                        tvText.setOnClickListener(v -> {
                            try {
                                Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + cPhone.trim()));
                                itemView.getContext().startActivity(dial);
                            } catch (Exception ignored) {}
                        });
                    }
                } else {
                    String text = msg.getCleanMessageText();
                    boolean isAutoCap = isAutoCaption(text);
                    if (text != null && !text.isEmpty() && !isAutoCap) {
                        tvText.setVisibility(View.VISIBLE);
                        setTextWithLinks(tvText, text);
                    } else if ((msg.getMediaUrl() == null || msg.getMediaUrl().isEmpty()) && (msg.getLocalUri() == null || msg.getLocalUri().isEmpty())) {
                        tvText.setVisibility(View.VISIBLE);
                        setTextWithLinks(tvText, text != null ? text : "");
                    } else {
                        tvText.setVisibility(View.GONE);
                    }
                }
            }

            String formattedTime = formatTime(msg.getCreatedAt(), isoFmt, timeFmt);
            tvTime.setText(formattedTime);
            boolean mediaOnlyCorner = layoutMedia != null && layoutMedia.getVisibility() == View.VISIBLE
                    && tvText.getVisibility() != View.VISIBLE
                    && (layoutGameCard == null || layoutGameCard.getVisibility() != View.VISIBLE);
            if (mediaOnlyCorner && layoutMediaMeta != null && tvMediaTime != null) {
                layoutMediaMeta.setVisibility(View.VISIBLE);
                tvMediaTime.setText(formattedTime);
                if (layoutMeta != null) layoutMeta.setVisibility(View.GONE);
            } else {
                if (layoutMediaMeta != null) layoutMediaMeta.setVisibility(View.GONE);
                if (layoutMeta != null) layoutMeta.setVisibility(View.VISIBLE);
            }
            if (ivStarred != null) {
                ivStarred.setVisibility(msg.isStarred() ? View.VISIBLE : View.GONE);
            }
            bindReactionOnly(msg);
            bindStatusOnly(msg);
        }
    }

    public static class IncomingViewHolder extends RecyclerView.ViewHolder {
        View layoutBubble;
        TextView tvText;
        TextView tvTime;
        FrameLayout layoutMedia;
        ImageView ivImage;
        ImageView ivPlay;
        LinearLayout layoutFile;
        TextView tvFileName;
        TextView tvFileSize;
        LinearLayout layoutQuote;
        TextView tvQuoteSender;
        TextView tvQuoteText;
        ImageView ivQuoteImage;
        LinearLayout layoutReaction;
        TextView tvReaction;
        LinearLayout layoutGameCard;
        TextView tvGameTitle;
        TextView tvGameSubtitle;
        TextView tvGameDecline;
        TextView tvGameCta;
        ImageView ivStarred;
        View layoutMeta;
        TextView tvMediaTime;
        View layoutAudio;
        android.widget.ImageButton btnAudioPlay;
        com.zez.app.view.VoiceWaveformView waveAudio;
        TextView tvAudioDuration;
        TextView tvAudioSpeed;

        IncomingViewHolder(@NonNull View itemView) {
            super(itemView);
            layoutBubble = itemView.findViewById(R.id.layout_msg_incoming_bubble);
            tvText = itemView.findViewById(R.id.tv_msg_incoming_text);
            tvTime = itemView.findViewById(R.id.tv_msg_incoming_time);
            ivStarred = itemView.findViewById(R.id.iv_msg_incoming_starred);
            layoutMeta = itemView.findViewById(R.id.layout_msg_incoming_meta);
            tvMediaTime = itemView.findViewById(R.id.tv_msg_incoming_media_time);
            layoutAudio = itemView.findViewById(R.id.layout_msg_incoming_audio);
            btnAudioPlay = itemView.findViewById(R.id.btn_msg_incoming_audio_play);
            waveAudio = itemView.findViewById(R.id.wave_msg_incoming_audio);
            tvAudioDuration = itemView.findViewById(R.id.tv_msg_incoming_audio_duration);
            tvAudioSpeed = itemView.findViewById(R.id.tv_msg_incoming_audio_speed);
            layoutMedia = itemView.findViewById(R.id.layout_msg_incoming_media);
            ivImage = itemView.findViewById(R.id.iv_msg_incoming_image);
            ivPlay = itemView.findViewById(R.id.iv_msg_incoming_play);
            layoutFile = itemView.findViewById(R.id.layout_msg_incoming_file);
            tvFileName = itemView.findViewById(R.id.tv_msg_incoming_filename);
            tvFileSize = itemView.findViewById(R.id.tv_msg_incoming_filesize);
            layoutQuote = itemView.findViewById(R.id.layout_msg_incoming_quote);
            tvQuoteSender = itemView.findViewById(R.id.tv_msg_incoming_quote_sender);
            tvQuoteText = itemView.findViewById(R.id.tv_msg_incoming_quote_text);
            ivQuoteImage = itemView.findViewById(R.id.iv_msg_incoming_quote_image);
            layoutReaction = itemView.findViewById(R.id.layout_msg_incoming_reaction);
            tvReaction = itemView.findViewById(R.id.tv_msg_incoming_reaction);
            layoutGameCard = itemView.findViewById(R.id.layout_msg_incoming_game_card);
            tvGameTitle = itemView.findViewById(R.id.tv_msg_incoming_game_title);
            tvGameSubtitle = itemView.findViewById(R.id.tv_msg_incoming_game_subtitle);
            tvGameDecline = itemView.findViewById(R.id.tv_msg_incoming_game_decline);
            tvGameCta = itemView.findViewById(R.id.tv_msg_incoming_game_cta);
        }

        void bindAudioProgressOnly(ChatMessage msg) {
            if (msg == null || layoutAudio == null || layoutAudio.getVisibility() != View.VISIBLE) return;
            com.zez.app.util.VoiceNotePlayer vp = com.zez.app.util.VoiceNotePlayer.getInstance();
            boolean active = vp.isPlayingMessage(msg.getId());
            if (btnAudioPlay != null) {
                btnAudioPlay.setImageResource(active ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
            }
            if (waveAudio != null) {
                waveAudio.setProgress(vp.getProgressFor(msg.getId()));
            }
            if (tvAudioDuration != null) {
                int ms = vp.getDisplayDurationMsFor(msg.getId());
                tvAudioDuration.setText(ms > 0 ? com.zez.app.util.VoiceNotePlayer.formatMs(ms) : "Voice note");
            }
            if (tvAudioSpeed != null) {
                tvAudioSpeed.setText(com.zez.app.util.VoiceNotePlayer.formatSpeedLabel(vp.getCurrentSpeed()));
            }
        }

        void bindReactionOnly(ChatMessage msg) {
            if (layoutReaction == null || tvReaction == null || msg == null) return;
            String formatted = ChatMessage.formatReactionPill(msg.getReaction());
            if (!formatted.isEmpty() && !msg.isDeletedForEveryone()) {
                layoutReaction.setVisibility(View.VISIBLE);
                tvReaction.setText(formatted);
            } else {
                layoutReaction.setVisibility(View.GONE);
            }
        }

        void bind(ChatMessage msg, ChatMessageAdapter adapter, SimpleDateFormat isoFmt, SimpleDateFormat timeFmt) {
            Context ctx = itemView.getContext();
            int surfaceColor = ContextCompat.getColor(ctx, R.color.theme_surface);
            int themeMode = com.zez.app.util.PreferencesHelper.getThemeMode(ctx);
            boolean isEffectiveDark;
            if (themeMode == com.zez.app.util.PreferencesHelper.THEME_LIGHT) {
                isEffectiveDark = false;
            } else if (themeMode == com.zez.app.util.PreferencesHelper.THEME_DARK) {
                isEffectiveDark = true;
            } else {
                isEffectiveDark = isColorDark(surfaceColor);
            }

            String customIncoming = com.zez.app.util.PreferencesHelper.getIncomingBubbleColor(ctx);
            boolean bubbleIsDark = isEffectiveDark;

            if (customIncoming != null && !customIncoming.trim().isEmpty() && layoutBubble != null && layoutBubble.getBackground() != null) {
                try {
                    int bubbleColor = Color.parseColor(customIncoming);
                    layoutBubble.getBackground().mutate().setTint(bubbleColor);
                    bubbleIsDark = isColorDark(bubbleColor);
                } catch (Exception e) {
                    layoutBubble.getBackground().mutate().setTintList(null);
                    bubbleIsDark = isEffectiveDark;
                }
            } else {
                if (layoutBubble != null && layoutBubble.getBackground() != null) {
                    layoutBubble.getBackground().mutate().setTintList(null);
                }
                bubbleIsDark = isEffectiveDark;
            }

            if (msg.isDeletedForEveryone()) {
                tvText.setVisibility(View.VISIBLE);
                tvText.setText("🚫 This message was deleted");
                tvText.setTypeface(null, android.graphics.Typeface.ITALIC);
                tvText.setTextColor(bubbleIsDark ? Color.parseColor("#94A3B8") : Color.parseColor("#475569"));
                if (layoutMedia != null) layoutMedia.setVisibility(View.GONE);
                if (layoutAudio != null) layoutAudio.setVisibility(View.GONE);
                if (layoutFile != null) layoutFile.setVisibility(View.GONE);
                if (layoutQuote != null) layoutQuote.setVisibility(View.GONE);
                if (layoutReaction != null) layoutReaction.setVisibility(View.GONE);
                if (layoutGameCard != null) layoutGameCard.setVisibility(View.GONE);
                if (layoutMeta != null) layoutMeta.setVisibility(View.VISIBLE);
                if (tvMediaTime != null) tvMediaTime.setVisibility(View.GONE);
                if (ivStarred != null) ivStarred.setVisibility(View.GONE);
                tvTime.setText(formatTime(msg.getCreatedAt(), isoFmt, timeFmt));
                return;
            }

            tvText.setTypeface(null, android.graphics.Typeface.NORMAL);

            // Always enforce high contrast: Crisp dark charcoal on light bubble, pure white on dark bubble
            int incomingTextColor = bubbleIsDark ? Color.parseColor("#F8FAFC") : Color.parseColor("#0F172A");
            int incomingTimeColor = bubbleIsDark ? Color.parseColor("#94A3B8") : Color.parseColor("#64748B");
            String customIncText = com.zez.app.util.PreferencesHelper.getIncomingTextColor(ctx);
            if (customIncText != null && !customIncText.isEmpty()) {
                try {
                    int candidate = Color.parseColor(customIncText);
                    int bgRef = (customIncoming != null && !customIncoming.isEmpty())
                            ? Color.parseColor(customIncoming)
                            : surfaceColor;
                    if (androidx.core.graphics.ColorUtils.calculateContrast(candidate, bgRef) >= 3.0) {
                        incomingTextColor = candidate;
                        incomingTimeColor = androidx.core.graphics.ColorUtils.setAlphaComponent(candidate, 185);
                    }
                } catch (Exception ignored) {}
            }
            tvText.setTextColor(incomingTextColor);
            tvTime.setTextColor(incomingTimeColor);

            if (layoutQuote != null) {
                if (msg.hasQuotedReply()) {
                    layoutQuote.setVisibility(View.VISIBLE);
                    layoutQuote.setOnClickListener(v -> {
                        if (adapter.quoteClickListener != null) {
                            adapter.quoteClickListener.onQuoteClick(msg);
                        }
                    });
                    if (tvQuoteSender != null) {
                        tvQuoteSender.setText(msg.getQuotedSender());
                        tvQuoteSender.setTextColor(bubbleIsDark ? Color.parseColor("#4ADE80") : Color.parseColor("#16A34A"));
                    }
                    if (tvQuoteText != null) {
                        tvQuoteText.setText(com.zez.app.util.MarkdownRenderer.render(msg.getQuotedText()));
                        tvQuoteText.setTextColor(bubbleIsDark ? Color.parseColor("#CBD5E1") : Color.parseColor("#334155"));
                    }
                    if (ivQuoteImage != null) {
                        String qMediaUrl = msg.getQuotedMediaUrl();
                        String qText = msg.getQuotedText();
                        boolean isMedia = (qMediaUrl != null && !qMediaUrl.isEmpty()) ||
                                (qText != null && (qText.contains("Photo") || qText.contains("📷") || qText.contains("Video") || qText.contains("🎥")));
                        if (isMedia) {
                            ivQuoteImage.setVisibility(View.VISIBLE);
                            if (qMediaUrl == null || qMediaUrl.isEmpty()) {
                                qMediaUrl = adapter.findMediaUrlForQuote(msg.getQuotedSender(), qText);
                            }
                            if (qMediaUrl != null && !qMediaUrl.isEmpty()) {
                                Object quoteTarget = (qMediaUrl.startsWith("content://") || qMediaUrl.startsWith("file://"))
                                        ? Uri.parse(qMediaUrl)
                                        : ChatApiClient.getAbsoluteMediaUrl(itemView.getContext(), qMediaUrl);
                                ivQuoteImage.clearColorFilter();
                                Glide.with(itemView.getContext())
                                        .load(quoteTarget)
                                        .centerCrop()
                                        .placeholder(R.drawable.ic_photo_library)
                                        .error(R.drawable.ic_photo_library)
                                        .into(ivQuoteImage);
                            } else {
                                ivQuoteImage.setImageResource(R.drawable.ic_photo_library);
                                ivQuoteImage.setColorFilter(Color.parseColor("#22C55E"));
                            }
                        } else {
                            ivQuoteImage.setVisibility(View.GONE);
                        }
                    }
                } else {
                    layoutQuote.setVisibility(View.GONE);
                }
            }

            boolean isInAudio = msg.isAudioMessage() && ((msg.getMediaUrl() != null && !msg.getMediaUrl().isEmpty()) || (msg.getLocalUri() != null && !msg.getLocalUri().isEmpty()));
            if (isInAudio) {
                if (layoutMedia != null) layoutMedia.setVisibility(View.GONE);
                if (layoutFile != null) layoutFile.setVisibility(View.GONE);
                bindAudioBubble(itemView.getContext(), msg, layoutAudio, btnAudioPlay, waveAudio, tvAudioDuration, tvAudioSpeed, false, incomingTextColor);
            } else {
                if (layoutAudio != null) layoutAudio.setVisibility(View.GONE);
                bindMedia(itemView.getContext(), msg, layoutMedia, ivImage, ivPlay, layoutFile, tvFileName, tvFileSize);
            }

            tvText.setOnClickListener(null);
            if (msg.isGameInvite() && layoutGameCard != null) {
                layoutGameCard.setVisibility(View.VISIBLE);
                tvText.setVisibility(View.GONE);
                boolean isInactiveInvite = false;
                if (msg.isSnakesLaddersInvite()) {
                    if (tvGameTitle != null) tvGameTitle.setText("Snakes & Ladders Challenge");
                    long exp = msg.getGameExpiresAtMillis();
                    boolean expired = exp > 0 && System.currentTimeMillis() > exp;
                    boolean declined = declinedGameInviteIds.contains(msg.getGameId());
                    isInactiveInvite = expired || declined;
                    if (tvGameSubtitle != null) {
                        tvGameSubtitle.setText(declined ? "Invitation declined" : (expired ? "Invitation expired" : "Invited by: " + msg.getGameHostName()));
                    }
                    if (tvGameDecline != null) {
                        tvGameDecline.setVisibility(isInactiveInvite ? View.GONE : View.VISIBLE);
                        tvGameDecline.setOnClickListener(v -> {
                            if (adapter.gameDeclineClickListener != null) {
                                adapter.gameDeclineClickListener.onGameDeclineClick(msg);
                            }
                        });
                    }
                    if (tvGameCta != null) {
                        tvGameCta.setText(declined ? "Declined" : (expired ? "Expired" : "Accept Game"));
                    }
                } else if (msg.isTriangleChainInvite()) {
                    String sizeLabel = "COMPACT_37".equals(msg.getTriangleChainBoardSize()) ? "37 Pegs" : "61 Pegs";
                    if (tvGameTitle != null) tvGameTitle.setText("Triangle Chain (" + sizeLabel + ")");
                    long exp = msg.getGameExpiresAtMillis();
                    boolean expired = exp > 0 && System.currentTimeMillis() > exp;
                    boolean declined = declinedGameInviteIds.contains(msg.getGameId());
                    isInactiveInvite = expired || declined;
                    if (tvGameSubtitle != null) {
                        tvGameSubtitle.setText(declined ? "Invitation declined" : (expired ? "Invitation expired" : "Invited by: " + msg.getGameHostName()));
                    }
                    if (tvGameDecline != null) {
                        tvGameDecline.setVisibility(isInactiveInvite ? View.GONE : View.VISIBLE);
                        tvGameDecline.setOnClickListener(v -> {
                            if (adapter.gameDeclineClickListener != null) {
                                adapter.gameDeclineClickListener.onGameDeclineClick(msg);
                            }
                        });
                    }
                    if (tvGameCta != null) {
                        tvGameCta.setText(declined ? "Declined" : (expired ? "Expired" : "Accept Game"));
                    }
                } else {
                    if (tvGameTitle != null) tvGameTitle.setText("Tic Tac Toe");
                    if (tvGameSubtitle != null) tvGameSubtitle.setText(msg.getGameHostName() + " invited you to play!");
                    if (tvGameDecline != null) tvGameDecline.setVisibility(View.GONE);
                    if (tvGameCta != null) tvGameCta.setText("Join");
                }

                layoutGameCard.setAlpha(isInactiveInvite ? 0.72f : 1.0f);
                if (isInactiveInvite) {
                    layoutGameCard.setOnClickListener(null);
                    layoutGameCard.setClickable(false);
                    if (tvGameCta != null) {
                        tvGameCta.setOnClickListener(null);
                        tvGameCta.setClickable(false);
                        tvGameCta.setEnabled(false);
                        tvGameCta.setAlpha(0.85f);
                        androidx.core.view.ViewCompat.setBackgroundTintList(
                                tvGameCta, android.content.res.ColorStateList.valueOf(0xFF64748B));
                        tvGameCta.setTextColor(Color.WHITE);
                    }
                } else {
                    View.OnClickListener openGame = v -> {
                        if (adapter.gameInviteClickListener != null) {
                            adapter.gameInviteClickListener.onGameInviteClick(msg);
                        }
                    };
                    layoutGameCard.setClickable(true);
                    layoutGameCard.setOnClickListener(openGame);
                    if (tvGameCta != null) {
                        tvGameCta.setEnabled(true);
                        tvGameCta.setClickable(true);
                        tvGameCta.setAlpha(1.0f);
                        int primaryColor = com.google.android.material.color.MaterialColors.getColor(
                                tvGameCta, R.attr.colorThemePrimary, 0xFF2563EB);
                        int onPrimaryColor = com.google.android.material.color.MaterialColors.getColor(
                                tvGameCta, R.attr.colorThemeOnPrimary, Color.WHITE);
                        androidx.core.view.ViewCompat.setBackgroundTintList(
                                tvGameCta, android.content.res.ColorStateList.valueOf(primaryColor));
                        tvGameCta.setTextColor(onPrimaryColor);
                        tvGameCta.setOnClickListener(openGame);
                    }
                }
            } else {
                if (layoutGameCard != null) layoutGameCard.setVisibility(View.GONE);
                if (msg.isGameSummary()) {
                    tvText.setVisibility(View.VISIBLE);
                    tvText.setText("\uD83C\uDFAE " + msg.getGameSummaryText());
                } else if (msg.isContactCard()) {
                    String cName = msg.getSharedContactName();
                    String cPhone = msg.getSharedContactPhone();
                    tvText.setVisibility(View.VISIBLE);
                    tvText.setText(com.zez.app.util.MarkdownRenderer.render("\uD83D\uDC64 **" + cName + "**\n" + cPhone));
                    if (cPhone != null && !cPhone.trim().isEmpty()) {
                        tvText.setOnClickListener(v -> {
                            try {
                                Intent dial = new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + cPhone.trim()));
                                itemView.getContext().startActivity(dial);
                            } catch (Exception ignored) {}
                        });
                    }
                } else {
                    String text = msg.getCleanMessageText();
                    boolean isAutoCap = isAutoCaption(text);
                    if (text != null && !text.isEmpty() && !isAutoCap) {
                        tvText.setVisibility(View.VISIBLE);
                        setTextWithLinks(tvText, text);
                    } else if ((msg.getMediaUrl() == null || msg.getMediaUrl().isEmpty()) && (msg.getLocalUri() == null || msg.getLocalUri().isEmpty())) {
                        tvText.setVisibility(View.VISIBLE);
                        setTextWithLinks(tvText, text != null ? text : "");
                    } else {
                        tvText.setVisibility(View.GONE);
                    }
                }
            }

            String formattedTime = formatTime(msg.getCreatedAt(), isoFmt, timeFmt);
            tvTime.setText(formattedTime);
            boolean mediaOnlyCorner = layoutMedia != null && layoutMedia.getVisibility() == View.VISIBLE
                    && tvText.getVisibility() != View.VISIBLE
                    && (layoutGameCard == null || layoutGameCard.getVisibility() != View.VISIBLE);
            if (mediaOnlyCorner && tvMediaTime != null) {
                tvMediaTime.setVisibility(View.VISIBLE);
                tvMediaTime.setText(formattedTime);
                if (layoutMeta != null) layoutMeta.setVisibility(View.GONE);
            } else {
                if (tvMediaTime != null) tvMediaTime.setVisibility(View.GONE);
                if (layoutMeta != null) layoutMeta.setVisibility(View.VISIBLE);
            }
            if (ivStarred != null) {
                ivStarred.setVisibility(msg.isStarred() ? View.VISIBLE : View.GONE);
            }
            bindReactionOnly(msg);
        }
    }

    private static boolean isAutoCaption(String text) {
        if (text == null) return true;
        String t = text.trim();
        return t.isEmpty()
                || t.equals("📷 Photo")
                || t.equals("🎥 Video")
                || t.equals("🎵 Audio")
                || t.equals("🎤 Voice message")
                || t.equals("[Voice message]")
                || t.equals("Voice note")
                || t.equals("GIF")
                || t.startsWith("📄 ")
                || t.equals("📎 Attachment");
    }

    private static void applyTick(ImageView iv, String status, boolean isOutgoingOnMedia) {
        if (iv == null) return;
        iv.setVisibility(View.VISIBLE);
        if (ChatMessage.STATUS_READ.equalsIgnoreCase(status)) {
            iv.setImageResource(R.drawable.ic_check_double);
            iv.setColorFilter(Color.parseColor("#34B7F1"));
        } else if (ChatMessage.STATUS_DELIVERED.equalsIgnoreCase(status)) {
            iv.setImageResource(R.drawable.ic_check_double);
            iv.setColorFilter(isOutgoingOnMedia ? Color.parseColor("#E2E8F0") : Color.parseColor("#94A3B8"));
        } else if (ChatMessage.STATUS_PENDING.equalsIgnoreCase(status)) {
            iv.setImageResource(R.drawable.ic_clock);
            iv.setColorFilter(isOutgoingOnMedia ? Color.parseColor("#E2E8F0") : Color.parseColor("#94A3B8"));
        } else if (ChatMessage.STATUS_FAILED.equalsIgnoreCase(status)) {
            iv.setImageResource(R.drawable.ic_refresh);
            iv.setColorFilter(Color.parseColor("#EF4444"));
        } else {
            iv.setImageResource(R.drawable.ic_check_single);
            iv.setColorFilter(isOutgoingOnMedia ? Color.parseColor("#E2E8F0") : Color.parseColor("#94A3B8"));
        }
    }

    private static void bindAudioBubble(Context context, ChatMessage msg,
                                        View layoutAudio,
                                        android.widget.ImageButton btnPlay,
                                        com.zez.app.view.VoiceWaveformView wave,
                                        TextView tvDuration,
                                        TextView tvSpeed,
                                        boolean isOutgoing,
                                        int fgColor) {
        if (layoutAudio == null || msg == null) return;
        layoutAudio.setVisibility(View.VISIBLE);
        String source = (msg.getLocalUri() != null && !msg.getLocalUri().trim().isEmpty())
                ? msg.getLocalUri().trim()
                : ChatApiClient.getAbsoluteMediaUrl(context, msg.getMediaUrl());

        com.zez.app.util.VoiceNotePlayer vp = com.zez.app.util.VoiceNotePlayer.getInstance();
        boolean isPlaying = vp.isPlayingMessage(msg.getId());
        if (btnPlay != null) {
            btnPlay.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play_arrow);
            btnPlay.setOnClickListener(v -> vp.toggle(msg.getId(), source));
        }
        if (wave != null) {
            wave.setSeed(msg.getId() != null ? msg.getId() : source);
            int played = isOutgoing ? fgColor : Color.parseColor("#22C55E");
            int unplayed = androidx.core.graphics.ColorUtils.setAlphaComponent(isOutgoing ? fgColor : Color.parseColor("#64748B"), 95);
            wave.setColors(played, unplayed);
            wave.setProgress(vp.getProgressFor(msg.getId()));
            wave.setOnSeekListener(frac -> vp.seekTo(msg.getId(), frac));
        }
        if (tvDuration != null) {
            int ms = vp.getDisplayDurationMsFor(msg.getId());
            tvDuration.setText(ms > 0 ? com.zez.app.util.VoiceNotePlayer.formatMs(ms) : "Voice note");
            tvDuration.setTextColor(androidx.core.graphics.ColorUtils.setAlphaComponent(fgColor, 200));
        }
        if (tvSpeed != null) {
            tvSpeed.setText(com.zez.app.util.VoiceNotePlayer.formatSpeedLabel(vp.getCurrentSpeed()));
            tvSpeed.setOnClickListener(v -> {
                float next = vp.cycleSpeed();
                tvSpeed.setText(com.zez.app.util.VoiceNotePlayer.formatSpeedLabel(next));
            });
        }
    }

    private static void setTextWithLinks(TextView tv, CharSequence text) {
        if (text == null || text.length() == 0) {
            tv.setText("");
            return;
        }
        CharSequence rendered = com.zez.app.util.MarkdownRenderer.render(text);
        SpannableStringBuilder ssb = new SpannableStringBuilder(rendered);
        android.text.util.Linkify.addLinks(ssb, android.text.util.Linkify.WEB_URLS | android.text.util.Linkify.EMAIL_ADDRESSES);
        tv.setText(ssb);
        tv.setMovementMethod(com.zez.app.util.LinkTouchMovementMethod.getInstance());
        tv.setLinkTextColor(Color.parseColor("#38BDF8"));
    }

    private static void bindMedia(Context context, ChatMessage msg, FrameLayout layoutMedia, ImageView ivImage, ImageView ivPlay, LinearLayout layoutFile, TextView tvFileName, TextView tvFileSize) {
        String localUri = msg.getLocalUri();
        String remoteUrl = msg.getMediaUrl();
        String remoteAbsolute = (remoteUrl != null && !remoteUrl.trim().isEmpty())
                ? ChatApiClient.getAbsoluteMediaUrl(context, remoteUrl)
                : null;

        Object primaryTarget = null;
        Object fallbackTarget = remoteAbsolute;

        // Verify if localUri is actually readable right now:
        if (localUri != null && !localUri.trim().isEmpty()) {
            Uri parsed = Uri.parse(localUri.trim());
            boolean canRead = false;
            try {
                if ("content".equalsIgnoreCase(parsed.getScheme())) {
                    try (java.io.InputStream is = context.getContentResolver().openInputStream(parsed)) {
                        canRead = (is != null);
                    }
                } else if ("file".equalsIgnoreCase(parsed.getScheme())) {
                    java.io.File f = new java.io.File(parsed.getPath());
                    canRead = f.exists() && f.canRead();
                } else {
                    java.io.File f = new java.io.File(localUri.trim());
                    if (f.exists() && f.canRead()) {
                        parsed = Uri.fromFile(f);
                        canRead = true;
                    }
                }
            } catch (Exception ignored) {}

            if (canRead) {
                primaryTarget = parsed;
            } else {
                primaryTarget = remoteAbsolute;
                fallbackTarget = null;
            }
        } else {
            primaryTarget = remoteAbsolute;
            fallbackTarget = null;
        }

        if (primaryTarget == null && fallbackTarget == null) {
            if (layoutMedia != null) layoutMedia.setVisibility(View.GONE);
            if (layoutFile != null) layoutFile.setVisibility(View.GONE);
            return;
        }

        final String clickUrl = (remoteAbsolute != null) ? remoteAbsolute : (localUri != null ? localUri : "");

        String mediaType = msg.getMediaType();
        if (mediaType == null || mediaType.trim().isEmpty() || "file".equalsIgnoreCase(mediaType)) {
            String checkStr = ((msg.getFileName() != null ? msg.getFileName() : "") + " " +
                               (remoteUrl != null ? remoteUrl : "") + " " +
                               (localUri != null ? localUri : "") + " " +
                               (msg.getMessageText() != null ? msg.getMessageText() : "")).toLowerCase();
            if (checkStr.contains(".jpg") || checkStr.contains(".jpeg") || checkStr.contains(".png")
                    || checkStr.contains(".webp") || checkStr.contains(".gif") || checkStr.contains("/chat-media/")
                    || checkStr.contains("/avatars/") || checkStr.contains("📷") || checkStr.contains("photo")
                    || checkStr.contains("image")) {
                mediaType = "image";
            } else if (checkStr.contains(".mp4") || checkStr.contains(".mov") || checkStr.contains(".mkv")
                    || checkStr.contains(".webm") || checkStr.contains(".3gp") || checkStr.contains("/videos/")
                    || checkStr.contains("🎥") || checkStr.contains("video")) {
                mediaType = "video";
            }
        }
        if (mediaType == null || mediaType.trim().isEmpty()) {
            mediaType = "file";
        }
        final String resolvedType = mediaType;

        if ("image".equalsIgnoreCase(resolvedType) || "video".equalsIgnoreCase(resolvedType)) {
            if (layoutFile != null) layoutFile.setVisibility(View.GONE);
            if (layoutMedia != null) {
                layoutMedia.setVisibility(View.VISIBLE);
                if (ivImage != null) {
                    ivImage.clearColorFilter();
                    com.bumptech.glide.RequestBuilder<android.graphics.drawable.Drawable> req = Glide.with(context)
                            .load(primaryTarget != null ? primaryTarget : fallbackTarget)
                            .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                            .placeholder(R.drawable.bg_search_input)
                            .centerCrop();
                    if (fallbackTarget != null && primaryTarget != null && !primaryTarget.equals(fallbackTarget)) {
                        req = req.error(Glide.with(context)
                                .load(fallbackTarget)
                                .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.ALL)
                                .error(R.drawable.ic_photo_library)
                                .centerCrop());
                    } else {
                        req = req.error(R.drawable.ic_photo_library);
                    }
                    req.into(ivImage);
                }
                if (ivPlay != null) {
                    ivPlay.setVisibility("video".equalsIgnoreCase(resolvedType) ? View.VISIBLE : View.GONE);
                }
                layoutMedia.setOnClickListener(v -> {
                    if ("image".equalsIgnoreCase(resolvedType)) {
                        try {
                            Intent viewer = new Intent(context, com.zez.app.ImageViewerActivity.class);
                            viewer.putExtra(com.zez.app.ImageViewerActivity.EXTRA_URI, clickUrl);
                            viewer.putExtra(com.zez.app.ImageViewerActivity.EXTRA_NAME, msg.getFileName() != null ? msg.getFileName() : "Photo");
                            viewer.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(viewer);
                            return;
                        } catch (Exception ignored) {}
                    }
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW);
                        intent.setDataAndType(Uri.parse(clickUrl), "video".equalsIgnoreCase(resolvedType) ? "video/*" : "image/*");
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        context.startActivity(intent);
                    } catch (Exception e) {
                        try {
                            Intent web = new Intent(Intent.ACTION_VIEW, Uri.parse(clickUrl));
                            web.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            context.startActivity(web);
                        } catch (Exception ignored) {}
                    }
                });
            }
        } else {
            if (layoutMedia != null) layoutMedia.setVisibility(View.GONE);
            if (layoutFile != null) {
                layoutFile.setVisibility(View.VISIBLE);
                if (tvFileName != null) {
                    tvFileName.setText(msg.getFileName() != null ? msg.getFileName() : "Document");
                }
                if (tvFileSize != null) {
                    tvFileSize.setText(formatFileSize(msg.getFileSize()));
                }
                layoutFile.setOnClickListener(v -> {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(clickUrl));
                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        context.startActivity(intent);
                    } catch (Exception ignored) {}
                });
            }
        }
    }

    private static String formatFileSize(Long bytes) {
        if (bytes == null || bytes <= 0) return "";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return String.format(Locale.getDefault(), "%.1f KB", bytes / 1024.0);
        return String.format(Locale.getDefault(), "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    public static String formatTime(String raw, SimpleDateFormat isoFmt, SimpleDateFormat timeFmt) {
        if (raw == null || raw.isEmpty()) return "";
        try {
            String clean = raw.split("\\.")[0];
            if (isoFmt != null && (isoFmt.getTimeZone() == null || !"UTC".equals(isoFmt.getTimeZone().getID()))) {
                isoFmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            }
            Date d = isoFmt != null ? isoFmt.parse(clean) : null;
            return d != null ? timeFmt.format(d) : "";
        } catch (Exception e) {
            return "";
        }
    }

    private static boolean isImageExtension(String str) {
        if (str == null || str.isEmpty()) return false;
        String s = str.toLowerCase();
        return s.endsWith(".jpg") || s.endsWith(".jpeg") || s.endsWith(".png") ||
               s.endsWith(".webp") || s.endsWith(".gif") || s.endsWith(".bmp") ||
               s.endsWith(".heic");
    }

    private static boolean isVideoExtension(String str) {
        if (str == null || str.isEmpty()) return false;
        String s = str.toLowerCase();
        return s.endsWith(".mp4") || s.endsWith(".mkv") || s.endsWith(".mov") ||
               s.endsWith(".3gp") || s.endsWith(".webm") || s.endsWith(".avi");
    }
}
