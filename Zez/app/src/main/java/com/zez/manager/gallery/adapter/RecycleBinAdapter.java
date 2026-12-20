package com.zez.manager.gallery.adapter;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.net.Uri;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zez.manager.R;
import com.zez.manager.gallery.util.RecycleBinHelper;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class RecycleBinAdapter extends RecyclerView.Adapter<RecycleBinAdapter.BinViewHolder> {

    private static final int VIEW_TYPE_LIST = 0;
    private static final int VIEW_TYPE_GRID = 1;

    public interface OnRestoreClickListener {
        void onRestore(RecycleBinHelper.RecycledItem item);
    }

    public interface Listener {
        void onPreview(RecycleBinHelper.RecycledItem item);
        void onRestore(RecycleBinHelper.RecycledItem item);
        void onSelectionChanged(int count, boolean allSelected);
    }

    private List<RecycleBinHelper.RecycledItem> items = new ArrayList<>();
    private final Set<Long> selectedIds = new HashSet<>();
    private boolean gridMode = true;
    private boolean selectMode = false;
    private final Listener listener;

    public RecycleBinAdapter(OnRestoreClickListener legacyListener) {
        this.gridMode = false;
        this.listener = new Listener() {
            @Override public void onPreview(RecycleBinHelper.RecycledItem item) {}
            @Override public void onRestore(RecycleBinHelper.RecycledItem item) {
                if (legacyListener != null) legacyListener.onRestore(item);
            }
            @Override public void onSelectionChanged(int count, boolean allSelected) {}
        };
    }

    public RecycleBinAdapter(Listener listener) {
        this.listener = listener;
    }

    public void setGridMode(boolean gridMode) {
        if (this.gridMode != gridMode) {
            this.gridMode = gridMode;
            notifyDataSetChanged();
        }
    }

    public boolean isGridMode() {
        return gridMode;
    }

    public void setItems(List<RecycleBinHelper.RecycledItem> list) {
        this.items = list != null ? list : new ArrayList<>();
        Set<Long> validIds = new HashSet<>();
        for (RecycleBinHelper.RecycledItem it : this.items) validIds.add(it.mediaId);
        selectedIds.retainAll(validIds);
        if (this.items.isEmpty()) selectMode = false;
        notifyDataSetChanged();
        if (listener != null) listener.onSelectionChanged(selectedIds.size(), isAllSelected());
    }

    public boolean isSelectMode() {
        return selectMode;
    }

    public void enterSelectMode() {
        selectMode = true;
        selectedIds.clear();
        notifyDataSetChanged();
        if (listener != null) listener.onSelectionChanged(0, false);
    }

    public void enterSelectMode(long initialMediaId) {
        selectMode = true;
        selectedIds.clear();
        selectedIds.add(initialMediaId);
        notifyDataSetChanged();
        if (listener != null) listener.onSelectionChanged(selectedIds.size(), isAllSelected());
    }

    public void exitSelectMode() {
        selectMode = false;
        selectedIds.clear();
        notifyDataSetChanged();
        if (listener != null) listener.onSelectionChanged(0, false);
    }

    public void toggleSelectAll() {
        if (items.isEmpty()) return;
        if (!selectMode) selectMode = true;
        if (isAllSelected()) {
            selectedIds.clear();
        } else {
            for (RecycleBinHelper.RecycledItem it : items) {
                selectedIds.add(it.mediaId);
            }
        }
        notifyDataSetChanged();
        if (listener != null) listener.onSelectionChanged(selectedIds.size(), isAllSelected());
    }

    public boolean isAllSelected() {
        return !items.isEmpty() && selectedIds.size() >= items.size();
    }

    public Set<Long> getSelectedIds() {
        return new HashSet<>(selectedIds);
    }

    public int getSelectedCount() {
        return selectedIds.size();
    }

    @Override
    public int getItemViewType(int position) {
        return gridMode ? VIEW_TYPE_GRID : VIEW_TYPE_LIST;
    }

    @NonNull
    @Override
    public BinViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        int layoutId = viewType == VIEW_TYPE_GRID ? R.layout.item_recycle_bin_grid : R.layout.item_recycle_bin;
        View view = LayoutInflater.from(parent.getContext()).inflate(layoutId, parent, false);
        return new BinViewHolder(view);
    }

    @Override
    public void onBindViewHolder(@NonNull BinViewHolder holder, int position) {
        RecycleBinHelper.RecycledItem item = items.get(position);
        Context ctx = holder.itemView.getContext();
        long nowMs = System.currentTimeMillis();
        int daysLeft = RecycleBinHelper.calculateDaysRemaining(item.deletedTime, nowMs);

        if (holder.tvName != null) {
            holder.tvName.setText(item.name);
        }
        if (holder.tvDate != null) {
            String dateStr = "Deleted " + DateFormat.format("dd MMM", item.deletedTime).toString()
                    + " · " + daysLeft + (daysLeft == 1 ? " day left" : " days left");
            holder.tvDate.setText(dateStr);
        }
        if (holder.tvDaysBadge != null) {
            holder.tvDaysBadge.setText(RecycleBinHelper.formatDaysRemainingBadge(item.deletedTime, nowMs));
        }

        if (holder.ivThumb != null) {
            if (item.uriString != null && !item.uriString.isEmpty()) {
                Glide.with(ctx)
                        .load(Uri.parse(item.uriString))
                        .centerCrop()
                        .placeholder(R.drawable.ic_photo_library)
                        .into(holder.ivThumb);
            } else {
                holder.ivThumb.setImageResource(R.drawable.ic_photo_library);
            }
        }

        boolean selected = selectedIds.contains(item.mediaId);
        int primaryColor = MaterialColors.getColor(holder.itemView, R.attr.colorThemePrimary, Color.parseColor("#2563EB"));
        int borderColor = MaterialColors.getColor(holder.itemView, R.attr.colorThemeBorder, Color.parseColor("#E2E8F0"));
        float d = ctx.getResources().getDisplayMetrics().density;

        if (holder.cardRoot != null) {
            if (selected) {
                holder.cardRoot.setStrokeColor(primaryColor);
                holder.cardRoot.setStrokeWidth((int) (2.5f * d));
            } else {
                holder.cardRoot.setStrokeColor(borderColor);
                holder.cardRoot.setStrokeWidth(Math.max(1, (int) (1f * d)));
            }
        }
        if (holder.viewSelectOverlay != null) {
            holder.viewSelectOverlay.setVisibility(selected ? View.VISIBLE : View.GONE);
        }
        if (holder.ivCheckCircle != null) {
            holder.ivCheckCircle.setVisibility(selectMode ? View.VISIBLE : View.GONE);
            if (selected) {
                holder.ivCheckCircle.setImageResource(R.drawable.ic_check);
                ViewCompat.setBackgroundTintList(holder.ivCheckCircle, ColorStateList.valueOf(primaryColor));
            } else {
                holder.ivCheckCircle.setImageResource(0);
                ViewCompat.setBackgroundTintList(holder.ivCheckCircle, ColorStateList.valueOf(Color.parseColor("#660F172A")));
            }
        }

        if (holder.btnRestore != null) {
            holder.btnRestore.setVisibility(selectMode ? View.GONE : View.VISIBLE);
            holder.btnRestore.setOnClickListener(v -> {
                if (listener != null) listener.onRestore(item);
            });
        }

        holder.itemView.setOnClickListener(v -> {
            if (selectMode) {
                toggleSelection(item.mediaId);
            } else if (listener != null) {
                listener.onPreview(item);
            }
        });

        holder.itemView.setOnLongClickListener(v -> {
            if (!selectMode) {
                enterSelectMode(item.mediaId);
            } else {
                toggleSelection(item.mediaId);
            }
            return true;
        });
    }

    private void toggleSelection(long mediaId) {
        if (selectedIds.contains(mediaId)) {
            selectedIds.remove(mediaId);
        } else {
            selectedIds.add(mediaId);
        }
        notifyDataSetChanged();
        if (listener != null) listener.onSelectionChanged(selectedIds.size(), isAllSelected());
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class BinViewHolder extends RecyclerView.ViewHolder {
        MaterialCardView cardRoot;
        ImageView ivThumb, ivCheckCircle;
        View viewSelectOverlay;
        TextView tvName, tvDate, tvDaysBadge;
        Button btnRestore;

        public BinViewHolder(@NonNull View itemView) {
            super(itemView);
            cardRoot = itemView instanceof MaterialCardView ? (MaterialCardView) itemView : null;
            ivThumb = itemView.findViewById(R.id.iv_bin_thumb);
            ivCheckCircle = itemView.findViewById(R.id.iv_bin_check_circle);
            viewSelectOverlay = itemView.findViewById(R.id.view_bin_select_overlay);
            tvName = itemView.findViewById(R.id.tv_bin_name);
            tvDate = itemView.findViewById(R.id.tv_bin_deleted_date);
            tvDaysBadge = itemView.findViewById(R.id.tv_bin_days_badge);
            btnRestore = itemView.findViewById(R.id.btn_restore);
        }
    }
}
