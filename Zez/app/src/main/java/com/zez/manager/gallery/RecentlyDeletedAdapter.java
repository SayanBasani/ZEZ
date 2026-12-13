package com.zez.manager.gallery;

import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.zez.manager.R;
import com.zez.manager.assistant.recovery.TrashItemMetadata;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Adapter displaying items stored in the ZEZ-managed Recently Deleted vault.
 */
public final class RecentlyDeletedAdapter extends RecyclerView.Adapter<RecentlyDeletedAdapter.ItemViewHolder> {
    public interface Listener {
        void onPreview(TrashItemMetadata item);

        void onRestore(TrashItemMetadata item);

        void onDeleteForever(TrashItemMetadata item);

        void onSelectionChanged(int selectedCount);
    }

    private final List<TrashItemMetadata> items = new ArrayList<>();
    private final Set<String> selectedIds = new LinkedHashSet<>();
    private final Listener listener;

    public RecentlyDeletedAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setItems(List<TrashItemMetadata> newItems) {
        items.clear();
        selectedIds.clear();
        if (newItems != null) {
            items.addAll(newItems);
        }
        notifyDataSetChanged();
        if (listener != null) {
            listener.onSelectionChanged(0);
        }
    }

    public List<String> getSelectedIds() {
        return new ArrayList<>(selectedIds);
    }

    public void toggleSelectAll() {
        if (selectedIds.size() == items.size()) {
            selectedIds.clear();
        } else {
            for (TrashItemMetadata item : items) {
                selectedIds.add(item.itemId);
            }
        }
        notifyDataSetChanged();
        if (listener != null) {
            listener.onSelectionChanged(selectedIds.size());
        }
    }

    @NonNull
    @Override
    public ItemViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View view = LayoutInflater.from(parent.getContext())
                .inflate(R.layout.item_recently_deleted, parent, false);
        return new ItemViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull ItemViewHolder holder, int position) {
        TrashItemMetadata item = items.get(position);
        holder.tvName.setText(item.originalFileName);

        String dateStr = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(new Date(item.deletedAtMs));
        String sizeStr = formatBytes(item.fileSizeBytes);
        holder.tvMeta.setText(item.mimeType + " · " + sizeStr + "\nDeleted " + dateStr + " · " + item.originalLocationLabel);

        holder.cbSelect.setOnCheckedChangeListener(null);
        holder.cbSelect.setChecked(selectedIds.contains(item.itemId));
        holder.cbSelect.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isChecked) {
                selectedIds.add(item.itemId);
            } else {
                selectedIds.remove(item.itemId);
            }
            if (listener != null) {
                listener.onSelectionChanged(selectedIds.size());
            }
        });

        File vaultFile = new File(item.vaultFilePath);
        if (item.mimeType.startsWith("image/") && vaultFile.exists()) {
            Glide.with(holder.ivThumb.getContext())
                    .load(Uri.fromFile(vaultFile))
                    .centerCrop()
                    .into(holder.ivThumb);
        } else {
            holder.ivThumb.setImageResource(R.drawable.ic_photo_library);
        }

        holder.itemView.setOnClickListener(v -> {
            if (listener != null) listener.onPreview(item);
        });
        holder.btnRestore.setOnClickListener(v -> {
            if (listener != null) listener.onRestore(item);
        });
        holder.btnDelete.setOnClickListener(v -> {
            if (listener != null) listener.onDeleteForever(item);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) return bytes + " B";
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        return String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0));
    }

    static final class ItemViewHolder extends RecyclerView.ViewHolder {
        final CheckBox cbSelect;
        final ImageView ivThumb;
        final TextView tvName;
        final TextView tvMeta;
        final Button btnRestore;
        final Button btnDelete;

        ItemViewHolder(@NonNull View itemView) {
            super(itemView);
            cbSelect = itemView.findViewById(R.id.cb_rd_select);
            ivThumb = itemView.findViewById(R.id.iv_rd_thumb);
            tvName = itemView.findViewById(R.id.tv_rd_name);
            tvMeta = itemView.findViewById(R.id.tv_rd_meta);
            btnRestore = itemView.findViewById(R.id.btn_rd_item_restore);
            btnDelete = itemView.findViewById(R.id.btn_rd_item_delete);
        }
    }
}
