package com.zez.manager.gallery.util;

import android.app.Activity;
import android.app.Dialog;
import android.net.Uri;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.button.MaterialButton;
import com.zez.manager.R;
import com.zez.manager.gallery.adapter.RecycleBinAdapter;

import java.util.List;
import java.util.Set;

/**
 * Full-featured Google Photos / Vivo-style Recycle Bin controller supporting:
 * - Grid (3-column) and List view toggling
 * - Tap-to-preview full-screen modal with Restore & Delete Forever
 * - Long-press & button-triggered Multi-Select with Select All, bulk Restore, and bulk Delete
 */
public final class RecycleBinSheetController {

    private RecycleBinSheetController() {}

    public static void show(Activity activity, Runnable onChanged) {
        if (activity == null || activity.isFinishing()) return;

        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_recycle_bin, null);
        dialog.setContentView(view);
        dialog.setOnShowListener(d -> {
            FrameLayout bs = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bs != null) {
                bs.setBackgroundResource(android.R.color.transparent);
                BottomSheetBehavior<FrameLayout> bh = BottomSheetBehavior.from(bs);
                bh.setState(BottomSheetBehavior.STATE_EXPANDED);
                bh.setSkipCollapsed(true);
            }
        });

        RecyclerView rvBin = view.findViewById(R.id.rv_bin_items);
        View layoutEmpty = view.findViewById(R.id.layout_bin_empty);
        TextView tvSubtitle = view.findViewById(R.id.tv_bin_subtitle);
        ImageButton btnViewMode = view.findViewById(R.id.btn_bin_view_mode);
        TextView btnSelect = view.findViewById(R.id.btn_bin_select);
        TextView btnEmpty = view.findViewById(R.id.btn_bin_empty);
        View selectionBar = view.findViewById(R.id.layout_bin_selection_bar);
        MaterialButton btnSelectAll = view.findViewById(R.id.btn_bin_select_all);
        MaterialButton btnDeleteSelected = view.findViewById(R.id.btn_bin_delete_selected);
        MaterialButton btnRestoreSelected = view.findViewById(R.id.btn_bin_restore_selected);

        final RecycleBinAdapter[] adapterHolder = new RecycleBinAdapter[1];
        final Runnable refreshState = () -> {
            List<RecycleBinHelper.RecycledItem> items = RecycleBinHelper.getRecycledItems(activity);
            boolean empty = items.isEmpty();
            if (layoutEmpty != null) layoutEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
            if (rvBin != null) rvBin.setVisibility(empty ? View.GONE : View.VISIBLE);
            if (btnViewMode != null) btnViewMode.setVisibility(empty ? View.GONE : View.VISIBLE);
            if (btnSelect != null) btnSelect.setVisibility(empty ? View.GONE : View.VISIBLE);
            if (btnEmpty != null) btnEmpty.setVisibility(empty ? View.GONE : View.VISIBLE);
            if (adapterHolder[0] != null) {
                adapterHolder[0].setItems(items);
            }
            if (tvSubtitle != null && (adapterHolder[0] == null || !adapterHolder[0].isSelectMode())) {
                tvSubtitle.setText(empty
                        ? "No deleted items"
                        : items.size() + (items.size() == 1 ? " item" : " items") + " · Tap to preview · 30d limit");
            }
        };

        RecycleBinAdapter adapter = new RecycleBinAdapter(new RecycleBinAdapter.Listener() {
            @Override
            public void onPreview(RecycleBinHelper.RecycledItem item) {
                showPreviewDialog(activity, item, () -> {
                    refreshState.run();
                    if (onChanged != null) onChanged.run();
                });
            }

            @Override
            public void onRestore(RecycleBinHelper.RecycledItem item) {
                RecycleBinHelper.restoreItem(activity, item.mediaId);
                Toast.makeText(activity, "Restored: " + item.name, Toast.LENGTH_SHORT).show();
                refreshState.run();
                if (onChanged != null) onChanged.run();
            }

            @Override
            public void onSelectionChanged(int count, boolean allSelected) {
                boolean selectMode = adapterHolder[0] != null && adapterHolder[0].isSelectMode();
                if (selectionBar != null) {
                    selectionBar.setVisibility(selectMode ? View.VISIBLE : View.GONE);
                }
                if (btnSelect != null) {
                    btnSelect.setText(selectMode ? "Done" : "Select");
                }
                if (btnSelectAll != null) {
                    btnSelectAll.setText(allSelected ? "Unselect" : "Select All");
                }
                if (btnDeleteSelected != null) {
                    btnDeleteSelected.setEnabled(count > 0);
                    btnDeleteSelected.setText(count > 0 ? "Delete (" + count + ")" : "Delete");
                }
                if (btnRestoreSelected != null) {
                    btnRestoreSelected.setEnabled(count > 0);
                    btnRestoreSelected.setText(count > 0 ? "Restore (" + count + ")" : "Restore");
                }
                if (tvSubtitle != null) {
                    if (selectMode) {
                        tvSubtitle.setText(count + " selected");
                    } else {
                        List<RecycleBinHelper.RecycledItem> items = RecycleBinHelper.getRecycledItems(activity);
                        tvSubtitle.setText(items.isEmpty()
                                ? "No deleted items"
                                : items.size() + (items.size() == 1 ? " item" : " items") + " · Tap to preview · 30d limit");
                    }
                }
            }
        });
        adapterHolder[0] = adapter;

        if (rvBin != null) {
            adapter.setGridMode(true);
            rvBin.setLayoutManager(new GridLayoutManager(activity, 3));
            rvBin.setAdapter(adapter);
        }

        if (btnViewMode != null) {
            btnViewMode.setOnClickListener(v -> {
                boolean nextGrid = !adapter.isGridMode();
                adapter.setGridMode(nextGrid);
                if (rvBin != null) {
                    rvBin.setLayoutManager(nextGrid ? new GridLayoutManager(activity, 3) : new LinearLayoutManager(activity));
                    rvBin.setAdapter(adapter);
                }
                btnViewMode.setImageResource(nextGrid ? R.drawable.ic_view_list : R.drawable.ic_grid_view);
            });
        }

        if (btnSelect != null) {
            btnSelect.setOnClickListener(v -> {
                if (adapter.isSelectMode()) {
                    adapter.exitSelectMode();
                } else {
                    adapter.enterSelectMode();
                }
            });
        }

        if (btnSelectAll != null) {
            btnSelectAll.setOnClickListener(v -> adapter.toggleSelectAll());
        }

        if (btnRestoreSelected != null) {
            btnRestoreSelected.setOnClickListener(v -> {
                Set<Long> ids = adapter.getSelectedIds();
                if (ids.isEmpty()) return;
                RecycleBinHelper.restoreItems(activity, ids);
                Toast.makeText(activity, "Restored " + ids.size() + " item(s)", Toast.LENGTH_SHORT).show();
                adapter.exitSelectMode();
                refreshState.run();
                if (onChanged != null) onChanged.run();
            });
        }

        if (btnDeleteSelected != null) {
            btnDeleteSelected.setOnClickListener(v -> {
                Set<Long> ids = adapter.getSelectedIds();
                if (ids.isEmpty()) return;
                GalleryDeleteSheetHelper.showPermanentDeleteSheet(
                        activity,
                        "Remove " + ids.size() + " item(s) permanently?",
                        ids.size() + " selected item(s) in Recycle Bin",
                        "These items will be permanently removed from your Recycle Bin list. Originals on device storage remain safe.",
                        "Delete Forever",
                        null,
                        () -> {
                            RecycleBinHelper.deleteItemsPermanently(activity, ids);
                            Toast.makeText(activity, "Deleted " + ids.size() + " item(s) from Bin", Toast.LENGTH_SHORT).show();
                            adapter.exitSelectMode();
                            refreshState.run();
                            if (onChanged != null) onChanged.run();
                        }
                );
            });
        }

        if (btnEmpty != null) {
            btnEmpty.setOnClickListener(v -> {
                List<RecycleBinHelper.RecycledItem> cur = RecycleBinHelper.getRecycledItems(activity);
                if (cur.isEmpty()) return;
                GalleryDeleteSheetHelper.showPermanentDeleteSheet(
                        activity,
                        "Empty Recycle Bin?",
                        cur.size() + (cur.size() == 1 ? " item" : " items") + " will be removed",
                        "All items will be cleared from the Recycle Bin. Device storage files remain intact.",
                        "Empty Bin",
                        null,
                        () -> {
                            RecycleBinHelper.clearRecycleBin(activity);
                            Toast.makeText(activity, "Recycle Bin cleared", Toast.LENGTH_SHORT).show();
                            refreshState.run();
                            if (onChanged != null) onChanged.run();
                        }
                );
            });
        }

        refreshState.run();
        dialog.show();
    }

    private static void showPreviewDialog(
            Activity activity,
            RecycleBinHelper.RecycledItem item,
            Runnable onItemActioned) {
        if (activity == null || activity.isFinishing() || item == null) return;

        Dialog previewDialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        View pView = LayoutInflater.from(activity).inflate(R.layout.dialog_recycle_bin_preview, null);
        previewDialog.setContentView(pView);
        if (previewDialog.getWindow() != null) {
            previewDialog.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }

        ImageView ivFull = pView.findViewById(R.id.iv_bin_preview_full);
        ImageButton btnClose = pView.findViewById(R.id.btn_bin_preview_close);
        TextView tvName = pView.findViewById(R.id.tv_bin_preview_name);
        TextView tvMeta = pView.findViewById(R.id.tv_bin_preview_meta);
        MaterialButton btnDelete = pView.findViewById(R.id.btn_bin_preview_delete);
        MaterialButton btnRestore = pView.findViewById(R.id.btn_bin_preview_restore);

        Uri uri = item.uriString != null && !item.uriString.isEmpty() ? Uri.parse(item.uriString) : null;
        if (ivFull != null) {
            if (uri != null) {
                Glide.with(activity).load(uri).fitCenter().placeholder(R.drawable.ic_photo_library).into(ivFull);
            } else {
                ivFull.setImageResource(R.drawable.ic_photo_library);
            }
        }
        if (tvName != null) tvName.setText(item.name);
        if (tvMeta != null) {
            int daysLeft = RecycleBinHelper.calculateDaysRemaining(item.deletedTime, System.currentTimeMillis());
            String dateStr = DateFormat.format("dd MMM yyyy, hh:mm a", item.deletedTime).toString();
            tvMeta.setText("Deleted " + dateStr + " · " + daysLeft + (daysLeft == 1 ? " day left" : " days left"));
        }

        if (btnClose != null) btnClose.setOnClickListener(v -> previewDialog.dismiss());

        if (btnRestore != null) {
            btnRestore.setOnClickListener(v -> {
                RecycleBinHelper.restoreItem(activity, item.mediaId);
                Toast.makeText(activity, "Restored: " + item.name, Toast.LENGTH_SHORT).show();
                previewDialog.dismiss();
                if (onItemActioned != null) onItemActioned.run();
            });
        }

        if (btnDelete != null) {
            btnDelete.setOnClickListener(v -> GalleryDeleteSheetHelper.showPermanentDeleteSheet(
                    activity,
                    "Remove permanently?",
                    item.name,
                    "This removes the item from your Recycle Bin list. Original media on device storage remains intact.",
                    "Delete Forever",
                    uri,
                    () -> {
                        java.util.Set<Long> one = new java.util.HashSet<>();
                        one.add(item.mediaId);
                        RecycleBinHelper.deleteItemsPermanently(activity, one);
                        Toast.makeText(activity, "Removed from Recycle Bin", Toast.LENGTH_SHORT).show();
                        previewDialog.dismiss();
                        if (onItemActioned != null) onItemActioned.run();
                    }
            ));
        }

        previewDialog.show();
    }
}
