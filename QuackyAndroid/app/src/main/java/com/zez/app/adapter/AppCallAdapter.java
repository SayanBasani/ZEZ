package com.zez.app.adapter;

import android.content.Context;
import android.graphics.Color;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.AsyncListDiffer;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.RecyclerView;

import com.zez.app.R;
import com.zez.app.model.AppCallItem;
import com.zez.app.util.ContactAvatarHelper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class AppCallAdapter extends RecyclerView.Adapter<AppCallAdapter.CallViewHolder> {

    public interface OnCallActionListener {
        void onItemClick(AppCallItem item);
        void onAudioCallClick(AppCallItem item);
        void onVideoCallClick(AppCallItem item);
    }

    private final Context context;
    private final OnCallActionListener listener;
    private final SimpleDateFormat isoFormat = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat dateFmt = new SimpleDateFormat("MMM d, h:mm a", Locale.getDefault());

    public static class GroupedCall {
        public final AppCallItem latest;
        public final int count;

        public GroupedCall(AppCallItem latest, int count) {
            this.latest = latest;
            this.count = Math.max(1, count);
        }
    }

    /**
     * Groups consecutive call log entries sharing the same peer, call type, and direction/missed state.
     */
    public static List<GroupedCall> groupConsecutiveCalls(List<AppCallItem> rawItems) {
        List<GroupedCall> grouped = new ArrayList<>();
        if (rawItems == null || rawItems.isEmpty()) return grouped;
        AppCallItem currentLatest = null;
        String currentKey = null;
        int currentCount = 0;
        for (AppCallItem item : rawItems) {
            if (item == null) continue;
            String peerKey = (item.getPeerId() != null && !item.getPeerId().isEmpty())
                    ? item.getPeerId()
                    : (item.getPeerPhone() != null && !item.getPeerPhone().isEmpty() ? item.getPeerPhone() : item.getPeerName());
            String bucket = peerKey + "|" + (item.isVideo() ? "v" : "a") + "|" + (item.isMissed() ? "m" : (item.isOutgoing() ? "o" : "i"));
            if (currentLatest != null && bucket.equals(currentKey)) {
                currentCount++;
            } else {
                if (currentLatest != null) {
                    grouped.add(new GroupedCall(currentLatest, currentCount));
                }
                currentLatest = item;
                currentKey = bucket;
                currentCount = 1;
            }
        }
        if (currentLatest != null) {
            grouped.add(new GroupedCall(currentLatest, currentCount));
        }
        return grouped;
    }

    private static final DiffUtil.ItemCallback<GroupedCall> DIFF_CALLBACK = new DiffUtil.ItemCallback<GroupedCall>() {
        @Override
        public boolean areItemsTheSame(@NonNull GroupedCall og, @NonNull GroupedCall ng) {
            AppCallItem o = og.latest;
            AppCallItem n = ng.latest;
            if (o.getId() != null && n.getId() != null) {
                return o.getId().equals(n.getId());
            }
            return java.util.Objects.equals(o.getPeerId(), n.getPeerId())
                    && java.util.Objects.equals(o.getStartedAt(), n.getStartedAt());
        }

        @Override
        public boolean areContentsTheSame(@NonNull GroupedCall og, @NonNull GroupedCall ng) {
            AppCallItem o = og.latest;
            AppCallItem n = ng.latest;
            return og.count == ng.count
                    && java.util.Objects.equals(o.getPeerName(), n.getPeerName())
                    && java.util.Objects.equals(o.getPeerAvatar(), n.getPeerAvatar())
                    && java.util.Objects.equals(o.getStatus(), n.getStatus())
                    && java.util.Objects.equals(o.getCallType(), n.getCallType())
                    && o.isOutgoing() == n.isOutgoing()
                    && o.getDurationSeconds() == n.getDurationSeconds()
                    && java.util.Objects.equals(o.getStartedAt(), n.getStartedAt());
        }
    };

    private final AsyncListDiffer<GroupedCall> differ = new AsyncListDiffer<>(this, DIFF_CALLBACK);

    public AppCallAdapter(Context context, OnCallActionListener listener) {
        this.context = context;
        this.listener = listener;
        this.isoFormat.setTimeZone(TimeZone.getTimeZone("UTC"));
        setHasStableIds(true);
    }

    @Override
    public long getItemId(int position) {
        List<GroupedCall> current = differ.getCurrentList();
        if (position >= 0 && position < current.size()) {
            GroupedCall gc = current.get(position);
            AppCallItem item = gc != null ? gc.latest : null;
            if (item != null) {
                String key = item.getId() != null ? item.getId()
                        : (String.valueOf(item.getPeerId()) + "_" + String.valueOf(item.getStartedAt()));
                return key.hashCode();
            }
        }
        return position;
    }

    public void setCalls(List<AppCallItem> newItems) {
        differ.submitList(groupConsecutiveCalls(newItems));
    }

    @NonNull
    @Override
    public CallViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_app_call, parent, false);
        return new CallViewHolder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull CallViewHolder holder, int position) {
        GroupedCall grouped = differ.getCurrentList().get(position);
        AppCallItem item = grouped != null ? grouped.latest : null;
        if (item == null) return;

        String nameLabel = item.getPeerName();
        if (grouped.count > 1) {
            nameLabel = nameLabel + " (" + grouped.count + ")";
        }
        holder.tvName.setText(nameLabel);

        // Call details: "Voice call · 2 min" or "Missed video call"
        String typeLabel = item.isVideo() ? "Video call" : "Voice call";
        int secondaryColor = context.getResources().getColor(R.color.theme_text_secondary);
        if (item.isMissed()) {
            holder.tvDetails.setText("Missed " + (item.isVideo() ? "video" : "voice") + " call");
            holder.tvDetails.setTextColor(Color.parseColor("#EF4444"));
            holder.ivDirection.setImageResource(R.drawable.ic_call_missed);
            holder.ivDirection.setColorFilter(Color.parseColor("#EF4444"));
        } else if (item.isOutgoing()) {
            holder.tvDetails.setText(typeLabel + " · " + item.getFormattedDuration());
            holder.tvDetails.setTextColor(secondaryColor);
            holder.ivDirection.setImageResource(R.drawable.ic_call_made);
            holder.ivDirection.setColorFilter(Color.parseColor("#22C55E"));
        } else {
            holder.tvDetails.setText(typeLabel + " · " + item.getFormattedDuration());
            holder.tvDetails.setTextColor(secondaryColor);
            holder.ivDirection.setImageResource(R.drawable.ic_call_received);
            holder.ivDirection.setColorFilter(Color.parseColor("#22C55E"));
        }

        // Timestamp
        holder.tvTime.setText(formatTime(item.getStartedAt()));

        // Peer avatar with crisp initials fallback
        ContactAvatarHelper.bindAvatar(context, holder.ivAvatar, holder.tvInitials, item.getPeerAvatar(), item.getPeerName());

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onItemClick(item);
        });

        holder.btnAudio.setOnClickListener(v -> {
            if (listener != null) listener.onAudioCallClick(item);
        });

        holder.btnVideo.setOnClickListener(v -> {
            if (listener != null) listener.onVideoCallClick(item);
        });
    }

    private String formatTime(String isoString) {
        if (isoString == null || isoString.isEmpty()) return "";
        try {
            String clean = isoString.replaceAll("\\.\\d+", "");
            if (clean.endsWith("Z")) clean = clean.substring(0, clean.length() - 1);
            Date date = isoFormat.parse(clean);
            if (date == null) return isoString;

            Calendar now = Calendar.getInstance();
            Calendar then = Calendar.getInstance();
            then.setTime(date);

            boolean sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                    && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
            if (sameDay) {
                return "Today, " + timeFmt.format(date);
            }

            now.add(Calendar.DAY_OF_YEAR, -1);
            boolean yesterday = now.get(Calendar.YEAR) == then.get(Calendar.YEAR)
                    && now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR);
            if (yesterday) {
                return "Yesterday, " + timeFmt.format(date);
            }

            return dateFmt.format(date);
        } catch (Exception e) {
            return isoString;
        }
    }

    @Override
    public int getItemCount() {
        return differ.getCurrentList().size();
    }

    static class CallViewHolder extends RecyclerView.ViewHolder {
        ImageView ivAvatar;
        TextView tvInitials;
        TextView tvName;
        ImageView ivDirection;
        TextView tvDetails;
        TextView tvTime;
        ImageButton btnAudio;
        ImageButton btnVideo;

        CallViewHolder(@NonNull View itemView) {
            super(itemView);
            ivAvatar = itemView.findViewById(R.id.iv_call_avatar);
            tvInitials = itemView.findViewById(R.id.tv_call_avatar_initials);
            tvName = itemView.findViewById(R.id.tv_call_name);
            ivDirection = itemView.findViewById(R.id.iv_call_direction);
            tvDetails = itemView.findViewById(R.id.tv_call_details);
            tvTime = itemView.findViewById(R.id.tv_call_time);
            btnAudio = itemView.findViewById(R.id.btn_action_audiocall);
            btnVideo = itemView.findViewById(R.id.btn_action_videocall);
        }
    }
}
