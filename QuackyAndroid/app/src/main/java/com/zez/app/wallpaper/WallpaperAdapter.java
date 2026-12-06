package com.zez.app.wallpaper;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zez.app.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Grid adapter rendering wallpaper thumbnails with semantic selection state.
 */
public class WallpaperAdapter extends RecyclerView.Adapter<WallpaperAdapter.Holder> {

    public interface OnWallpaperSelectedListener {
        void onWallpaperSelected(@NonNull ChatWallpaperModel wallpaper);
    }

    private final List<ChatWallpaperModel> items = new ArrayList<>();
    private String selectedId = "system_default";
    private final OnWallpaperSelectedListener listener;

    public WallpaperAdapter(@NonNull OnWallpaperSelectedListener listener) {
        this.listener = listener;
    }

    public void submitList(@NonNull List<ChatWallpaperModel> newItems, @Nullable String selectedId) {
        items.clear();
        items.addAll(newItems);
        this.selectedId = selectedId;
        notifyDataSetChanged();
    }

    public void setSelectedId(@Nullable String selectedId) {
        this.selectedId = selectedId;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_wallpaper_card, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        ChatWallpaperModel item = items.get(position);
        boolean isSelected = item.getId() != null && item.getId().equals(selectedId);

        holder.tvTitle.setText(item.getTitle());
        ChatWallpaperManager.applyThumbnail(holder.itemView.getContext(), holder.ivThumb, item);

        int primary = MaterialColors.getColor(holder.card, R.attr.colorThemePrimary, 0xFF2563EB);
        int border = MaterialColors.getColor(holder.card, R.attr.colorThemeBorder, 0xFF334155);
        float density = holder.itemView.getResources().getDisplayMetrics().density;

        holder.card.setStrokeColor(isSelected ? primary : border);
        holder.card.setStrokeWidth(Math.round((isSelected ? 2.5f : 1f) * density));
        holder.badgeSelected.setVisibility(isSelected ? View.VISIBLE : View.GONE);

        holder.card.setOnClickListener(v -> {
            selectedId = item.getId();
            notifyDataSetChanged();
            listener.onWallpaperSelected(item);
        });
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final ImageView ivThumb;
        final TextView tvTitle;
        final View badgeSelected;

        Holder(@NonNull View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.card_wallpaper_item);
            ivThumb = itemView.findViewById(R.id.iv_wallpaper_thumb);
            tvTitle = itemView.findViewById(R.id.tv_wallpaper_title);
            badgeSelected = itemView.findViewById(R.id.badge_wallpaper_selected);
        }
    }
}
