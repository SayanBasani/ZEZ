package com.zez.manager.gallery;

import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.zez.manager.R;
import com.zez.manager.assistant.api.AssistantModule;
import com.zez.manager.assistant.recovery.RecoveryManager;
import com.zez.manager.assistant.recovery.RecoveryOperationResult;
import com.zez.manager.assistant.recovery.TrashItemMetadata;
import com.zez.manager.gallery.util.RecycleBinHelper;
import com.zez.manager.theme.ThemeManager;
import com.zez.manager.util.PreferencesHelper;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;

/**
 * ZEZ Gallery Recently Deleted screen backed by {@link RecoveryManager}.
 * Supports preview, single/bulk restore with collision protection, SAF destination fallback,
 * and confirmation-gated permanent deletion.
 */
public class RecentlyDeletedActivity extends AppCompatActivity implements RecentlyDeletedAdapter.Listener {
    private RecoveryManager recoveryManager;
    private RecentlyDeletedAdapter adapter;
    private RecyclerView rvItems;
    private LinearLayout layoutEmpty;
    private LinearLayout layoutBulkBar;
    private TextView tvSubtitle;
    private String pendingSafRestoreItemId;
    private ActivityResultLauncher<Uri> safRestoreLauncher;

    @Override
    protected void attachBaseContext(android.content.Context newBase) {
        float fontScale = PreferencesHelper.getFontScale(newBase);
        android.content.res.Configuration config =
                new android.content.res.Configuration(newBase.getResources().getConfiguration());
        config.fontScale = fontScale;
        super.attachBaseContext(newBase.createConfigurationContext(config));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_recently_deleted);

        recoveryManager = AssistantModule.getRecoveryManager();

        safRestoreLauncher = registerForActivityResult(
                new ActivityResultContracts.OpenDocumentTree(),
                uri -> {
                    String targetId = pendingSafRestoreItemId;
                    pendingSafRestoreItemId = null;
                    if (uri == null) {
                        Toast.makeText(this, "Folder selection cancelled; item kept in vault.", Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (targetId != null && recoveryManager != null) {
                        RecoveryOperationResult res =
                                recoveryManager.restoreItem(targetId, uri.toString());
                        Toast.makeText(this, res.message, Toast.LENGTH_LONG).show();
                        refreshList();
                    }
                });

        rvItems = findViewById(R.id.rv_recently_deleted);
        layoutEmpty = findViewById(R.id.layout_rd_empty);
        layoutBulkBar = findViewById(R.id.layout_rd_bulk_bar);
        tvSubtitle = findViewById(R.id.tv_rd_subtitle);

        adapter = new RecentlyDeletedAdapter(this);
        rvItems.setLayoutManager(new LinearLayoutManager(this));
        rvItems.setAdapter(adapter);

        findViewById(R.id.btn_rd_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_rd_select_all).setOnClickListener(v -> adapter.toggleSelectAll());
        findViewById(R.id.btn_rd_restore_selected).setOnClickListener(v -> handleBulkRestore());
        findViewById(R.id.btn_rd_delete_selected).setOnClickListener(v -> handleBulkDeleteConfirmation());

        if ((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            tvSubtitle.setOnLongClickListener(v -> {
                createDebugSyntheticTrashItem();
                return true;
            });
        }

        refreshList();
    }

    private void refreshList() {
        if (recoveryManager == null) {
            rvItems.setVisibility(View.GONE);
            layoutEmpty.setVisibility(View.VISIBLE);
            return;
        }
        List<TrashItemMetadata> items = recoveryManager.listActiveTrashItems();
        adapter.setItems(items);
        boolean empty = items.isEmpty();
        rvItems.setVisibility(empty ? View.GONE : View.VISIBLE);
        layoutEmpty.setVisibility(empty ? View.VISIBLE : View.GONE);
        tvSubtitle.setText(items.size() + " item(s) in ZEZ recovery vault");
    }

    @Override
    public void onPreview(TrashItemMetadata item) {
        if (item == null) return;
        File vaultFile = new File(item.vaultFilePath);
        if (item.mimeType.startsWith("image/") && vaultFile.exists()) {
            ImageView preview = new ImageView(this);
            preview.setAdjustViewBounds(true);
            preview.setPadding(24, 24, 24, 24);
            Glide.with(this).load(Uri.fromFile(vaultFile)).into(preview);
            new AlertDialog.Builder(this)
                    .setTitle(item.originalFileName)
                    .setView(preview)
                    .setPositiveButton("Close", null)
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle(item.originalFileName)
                    .setMessage("Type: " + item.mimeType
                            + "\nSize: " + item.fileSizeBytes + " bytes"
                            + "\nOrigin: " + item.originalLocationLabel
                            + "\nSHA-256: " + item.sha256Checksum)
                    .setPositiveButton("Close", null)
                    .show();
        }
    }

    @Override
    public void onRestore(TrashItemMetadata item) {
        if (recoveryManager == null || item == null) return;
        RecoveryOperationResult res = recoveryManager.restoreItem(item.itemId, null);
        if (res.isSuccess()) {
            Toast.makeText(this, "Restored to: " + res.resolvedDestination, Toast.LENGTH_LONG).show();
            refreshList();
        } else if (res.status == RecoveryOperationResult.Status.DESTINATION_UNAVAILABLE) {
            pendingSafRestoreItemId = item.itemId;
            new AlertDialog.Builder(this)
                    .setTitle("Original Location Unavailable")
                    .setMessage(res.message)
                    .setPositiveButton("Choose Folder", (d, w) -> safRestoreLauncher.launch(null))
                    .setNegativeButton("Cancel", null)
                    .show();
        } else {
            Toast.makeText(this, res.message, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    public void onDeleteForever(TrashItemMetadata item) {
        if (recoveryManager == null || item == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Delete Permanently?")
                .setMessage("Permanently delete \"" + item.originalFileName + "\"?\n\nThis action cannot be undone.")
                .setPositiveButton("Delete Forever", (d, w) -> {
                    RecoveryOperationResult res = recoveryManager.permanentlyDelete(item.itemId, true);
                    Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show();
                    refreshList();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void onSelectionChanged(int selectedCount) {
        layoutBulkBar.setVisibility(selectedCount > 0 ? View.VISIBLE : View.GONE);
    }

    private void handleBulkRestore() {
        List<String> ids = adapter.getSelectedIds();
        if (ids.isEmpty() || recoveryManager == null) return;
        List<RecoveryOperationResult> results = recoveryManager.restoreBulk(ids, null);
        long okCount = results.stream().filter(RecoveryOperationResult::isSuccess).count();
        Toast.makeText(this, "Restored " + okCount + " of " + ids.size() + " item(s).", Toast.LENGTH_SHORT).show();
        refreshList();
    }

    private void handleBulkDeleteConfirmation() {
        List<String> ids = adapter.getSelectedIds();
        if (ids.isEmpty() || recoveryManager == null) return;
        new AlertDialog.Builder(this)
                .setTitle("Permanently Delete " + ids.size() + " Item(s)?")
                .setMessage("This action cannot be undone.")
                .setPositiveButton("Continue", (d, w) -> new AlertDialog.Builder(this)
                        .setTitle("Confirm Permanent Deletion")
                        .setMessage("Are you sure you want to permanently erase " + ids.size() + " selected file(s)?")
                        .setPositiveButton("Delete Forever", (d2, w2) -> {
                            recoveryManager.permanentlyDeleteBulk(ids, true, true);
                            Toast.makeText(this, "Deleted " + ids.size() + " item(s).", Toast.LENGTH_SHORT).show();
                            refreshList();
                        })
                        .setNegativeButton("Cancel", null)
                        .show())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void createDebugSyntheticTrashItem() {
        if (recoveryManager == null) return;
        try {
            File tmpDir = new File(getFilesDir(), "debug_synthetic_src");
            if (!tmpDir.exists()) tmpDir.mkdirs();
            File sample = new File(tmpDir, "synthetic_sample.txt");
            try (FileOutputStream fos = new FileOutputStream(sample, false)) {
                fos.write("ZEZ Phase 12 synthetic recovery test file".getBytes());
            }
            RecoveryOperationResult res = recoveryManager.moveToTrash(
                    sample.getAbsolutePath(),
                    "synthetic_sample.txt",
                    "text/plain",
                    "ZEZ Debug Sandbox",
                    System.currentTimeMillis());
            Toast.makeText(this, res.message, Toast.LENGTH_SHORT).show();
            refreshList();
        } catch (Exception ex) {
            Toast.makeText(this, "Synthetic trash error", Toast.LENGTH_SHORT).show();
        }
    }
}
