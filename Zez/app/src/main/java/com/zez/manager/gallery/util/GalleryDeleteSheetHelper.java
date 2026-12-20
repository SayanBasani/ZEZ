package com.zez.manager.gallery.util;

import android.app.Activity;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.zez.manager.R;

/**
 * Modern Material 3 bottom sheet confirmations for moving media to Recycle Bin
 * and permanently clearing deleted items.
 */
public final class GalleryDeleteSheetHelper {

    private GalleryDeleteSheetHelper() {}

    public static void showMoveToBinSheet(
            Activity activity,
            int itemCount,
            String itemSubtitle,
            Uri previewUri,
            Runnable onConfirm) {
        if (activity == null || activity.isFinishing()) return;
        String title = itemCount <= 1 ? "Move to Recycle Bin?" : "Move " + itemCount + " items to Bin?";
        String msg = "Items stay in Recycle Bin for 30 days so you can preview or restore them anytime.";
        showSheet(activity, title, itemSubtitle, msg, "Move to Bin", previewUri, onConfirm);
    }

    public static void showPermanentDeleteSheet(
            Activity activity,
            String title,
            String itemSubtitle,
            String message,
            String confirmLabel,
            Uri previewUri,
            Runnable onConfirm) {
        if (activity == null || activity.isFinishing()) return;
        showSheet(activity, title, itemSubtitle, message, confirmLabel, previewUri, onConfirm);
    }

    private static void showSheet(
            Activity activity,
            String title,
            String itemSubtitle,
            String message,
            String confirmLabel,
            Uri previewUri,
            Runnable onConfirm) {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_gallery_delete_confirm, null);
        dialog.setContentView(view);
        dialog.setOnShowListener(d -> {
            FrameLayout bs = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bs != null) {
                bs.setBackgroundResource(android.R.color.transparent);
                BottomSheetBehavior<FrameLayout> bh = BottomSheetBehavior.from(bs);
                bh.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        });

        TextView tvTitle = view.findViewById(R.id.tv_delete_confirm_title);
        TextView tvName = view.findViewById(R.id.tv_delete_confirm_item_name);
        TextView tvMsg = view.findViewById(R.id.tv_delete_confirm_message);
        ImageView ivThumb = view.findViewById(R.id.iv_delete_preview_thumb);
        ImageView ivIcon = view.findViewById(R.id.iv_delete_preview_icon);
        MaterialButton btnCancel = view.findViewById(R.id.btn_delete_confirm_cancel);
        MaterialButton btnProceed = view.findViewById(R.id.btn_delete_confirm_proceed);

        if (tvTitle != null) tvTitle.setText(title);
        if (tvName != null) tvName.setText(itemSubtitle != null && !itemSubtitle.isEmpty() ? itemSubtitle : "Selected media");
        if (tvMsg != null) tvMsg.setText(message);
        if (btnProceed != null) btnProceed.setText(confirmLabel);

        if (previewUri != null && ivThumb != null) {
            ivThumb.setVisibility(View.VISIBLE);
            if (ivIcon != null) ivIcon.setVisibility(View.GONE);
            Glide.with(activity)
                    .load(previewUri)
                    .centerCrop()
                    .placeholder(R.drawable.ic_photo_library)
                    .into(ivThumb);
        } else {
            if (ivThumb != null) ivThumb.setVisibility(View.GONE);
            if (ivIcon != null) ivIcon.setVisibility(View.VISIBLE);
        }

        if (btnCancel != null) btnCancel.setOnClickListener(v -> dialog.dismiss());
        if (btnProceed != null) {
            btnProceed.setOnClickListener(v -> {
                dialog.dismiss();
                if (onConfirm != null) onConfirm.run();
            });
        }
        dialog.show();
    }
}
