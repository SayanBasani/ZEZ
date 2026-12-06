package com.zez.app.wallpaper;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.zez.app.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Horizontal category selector adapter for the Wallpaper Picker.
 */
public class WallpaperCategoryAdapter extends RecyclerView.Adapter<WallpaperCategoryAdapter.Holder> {

    public interface OnCategorySelectedListener {
        void onCategorySelected(@NonNull String category);
    }

    private final List<String> categories = new ArrayList<>();
    private String selectedCategory = ChatWallpaperModel.CATEGORY_ALL;
    private final OnCategorySelectedListener listener;

    public WallpaperCategoryAdapter(@NonNull List<String> items,
                                    @NonNull OnCategorySelectedListener listener) {
        this.categories.addAll(items);
        this.listener = listener;
    }

    public void setSelectedCategory(@NonNull String category) {
        this.selectedCategory = category;
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_wallpaper_category, parent, false);
        return new Holder(v);
    }

    @Override
    public void onBindViewHolder(@NonNull Holder holder, int position) {
        String cat = categories.get(position);
        boolean isSelected = cat.equals(selectedCategory);

        holder.tvName.setText(cat);

        int primary = MaterialColors.getColor(holder.card, R.attr.colorThemePrimary, 0xFF2563EB);
        int onPrimary = MaterialColors.getColor(holder.card, R.attr.colorThemeOnPrimary, 0xFFFFFFFF);
        int surface = MaterialColors.getColor(holder.card, R.attr.colorThemeSurface, 0xFF1E293B);
        int border = MaterialColors.getColor(holder.card, R.attr.colorThemeBorder, 0xFF334155);
        int textPrimary = MaterialColors.getColor(holder.card, R.attr.colorThemeTextPrimary, 0xFFF8FAFC);

        holder.card.setCardBackgroundColor(isSelected ? primary : surface);
        holder.card.setStrokeColor(isSelected ? primary : border);
        holder.tvName.setTextColor(isSelected ? onPrimary : textPrimary);

        holder.card.setOnClickListener(v -> {
            if (!cat.equals(selectedCategory)) {
                selectedCategory = cat;
                notifyDataSetChanged();
                listener.onCategorySelected(cat);
            }
        });
    }

    @Override
    public int getItemCount() {
        return categories.size();
    }

    static class Holder extends RecyclerView.ViewHolder {
        final MaterialCardView card;
        final TextView tvName;

        Holder(@NonNull View itemView) {
            super(itemView);
            card = itemView.findViewById(R.id.card_category_chip);
            tvName = itemView.findViewById(R.id.tv_category_name);
        }
    }
}
