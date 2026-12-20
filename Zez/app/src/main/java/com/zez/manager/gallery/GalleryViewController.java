package com.zez.manager.gallery;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.content.ContextCompat;
import androidx.print.PrintHelper;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.color.MaterialColors;
import com.zez.manager.MainActivity;
import com.zez.manager.R;
import com.zez.manager.gallery.adapter.AlbumsAdapter;
import com.zez.manager.gallery.adapter.GalleryAdapter;
import com.zez.manager.gallery.adapter.RecycleBinAdapter;
import com.zez.manager.gallery.model.AlbumItem;
import com.zez.manager.gallery.model.MediaItem;
import com.zez.manager.gallery.util.FavoritesHelper;
import com.zez.manager.gallery.util.MediaHelper;
import com.zez.manager.gallery.util.RecycleBinHelper;

import java.util.ArrayList;
import java.util.List;

public class GalleryViewController {

    private static final int GALLERY_TAB_PHOTOS = 0;
    private static final int GALLERY_TAB_ALBUMS = 1;

    public static final int REQUEST_IMAGE_VIEWER = 2001;
    public static final int REQUEST_ALBUM_DETAIL = 2002;

    private final MainActivity activity;

    private TextView tabPhotos, tabAlbums;
    private View galleryFilterScroll;
    private TextView chipAll, chipPhotos, chipVideos, chipFavorites, tvGalleryCount, btnSelectToggle;
    private View btnBinShortcut;
    private SwipeRefreshLayout swipeGallery2;
    private RecyclerView recyclerGallery2;
    private SwipeRefreshLayout swipeAlbums;
    private RecyclerView recyclerAlbums;
    private LinearLayout layoutGalleryEmpty;
    private TextView tvGalleryEmptySubtitle;
    private Button btnGalleryGrantPermission;

    private View galleryActionBar;
    private View btnGalleryShare, btnGalleryMove, btnGalleryCreate, btnGalleryBin, btnGalleryMore;

    private GalleryAdapter galleryAdapter;
    private AlbumsAdapter albumsAdapter;

    private List<MediaItem> allMediaCache = new ArrayList<>();
    private int currentGalleryTab = GALLERY_TAB_PHOTOS;

    public GalleryViewController(MainActivity activity) {
        this.activity = activity;
        initViews();
        setupAdapters();
        setupListeners();
    }

    private void initViews() {
        tabPhotos              = activity.findViewById(R.id.tab_gallery_photos);
        tabAlbums              = activity.findViewById(R.id.tab_gallery_albums);
        btnBinShortcut         = activity.findViewById(R.id.btn_gallery_bin_shortcut);
        btnSelectToggle        = activity.findViewById(R.id.btn_gallery_select_toggle);
        galleryFilterScroll    = activity.findViewById(R.id.gallery_filter_scroll);
        chipAll                = activity.findViewById(R.id.chip_all);
        chipPhotos             = activity.findViewById(R.id.chip_photos);
        chipVideos             = activity.findViewById(R.id.chip_videos);
        chipFavorites          = activity.findViewById(R.id.chip_favorites);
        tvGalleryCount         = activity.findViewById(R.id.tv_gallery_count);
        swipeGallery2          = activity.findViewById(R.id.swipe_refresh_gallery2);
        recyclerGallery2       = activity.findViewById(R.id.recycler_gallery2);
        swipeAlbums            = activity.findViewById(R.id.swipe_refresh_albums);
        recyclerAlbums         = activity.findViewById(R.id.recycler_albums);
        layoutGalleryEmpty     = activity.findViewById(R.id.layout_gallery_empty);

        if (layoutGalleryEmpty != null) {
            tvGalleryEmptySubtitle = layoutGalleryEmpty.findViewById(R.id.tv_gallery_empty_subtitle);
            btnGalleryGrantPermission = layoutGalleryEmpty.findViewById(R.id.btn_gallery_grant_permission);
            if (btnGalleryGrantPermission != null) {
                btnGalleryGrantPermission.setOnClickListener(v -> activity.requestGalleryPermissions());
            }
        }

        galleryActionBar = activity.findViewById(R.id.gallery_action_bar);
        btnGalleryShare  = activity.findViewById(R.id.btn_gallery_share);
        btnGalleryMove   = activity.findViewById(R.id.btn_gallery_move);
        btnGalleryCreate = activity.findViewById(R.id.btn_gallery_create);
        btnGalleryBin    = activity.findViewById(R.id.btn_gallery_bin);
        btnGalleryMore   = activity.findViewById(R.id.btn_gallery_more);
    }

    private void setupAdapters() {
        GridLayoutManager glm = new GridLayoutManager(activity, 3);
        galleryAdapter = new GalleryAdapter(new GalleryAdapter.Listener() {
            @Override
            public void onMediaClick(MediaItem item, int idx, List<MediaItem> flat) {
                openImageViewerPager(flat, idx);
            }

            @Override
            public void onSelectionChanged(int count) {
                boolean active = galleryAdapter != null && galleryAdapter.isSelectMode();
                if (btnSelectToggle != null) {
                    btnSelectToggle.setText(active ? "Done" : "Select");
                }
                if (active && count > 0) {
                    activity.updateHeaderForSelection(count + " selected", "Tap tiles to toggle · Favorite, PDF or Bin");
                    if (galleryActionBar != null) galleryActionBar.setVisibility(View.VISIBLE);
                } else if (active) {
                    activity.updateHeaderForSelection("Select items", "Tap tiles to select");
                    if (galleryActionBar != null) galleryActionBar.setVisibility(View.VISIBLE);
                } else {
                    activity.resetHeaderTitle();
                    if (galleryActionBar != null) galleryActionBar.setVisibility(View.GONE);
                }
            }

            @Override
            public void onMultiSelectStart() {
                if (btnSelectToggle != null) btnSelectToggle.setText("Done");
                if (galleryActionBar != null) galleryActionBar.setVisibility(View.VISIBLE);
            }
        });
        glm.setSpanSizeLookup(galleryAdapter.getSpanSizeLookup());
        recyclerGallery2.setLayoutManager(glm);
        recyclerGallery2.setAdapter(galleryAdapter);

        albumsAdapter = new AlbumsAdapter(album -> {
            if (album.specialType == AlbumItem.TYPE_BIN) {
                openRecycleBinDialog();
                return;
            }
            Intent intent = new Intent(activity, AlbumDetailActivity.class);
            intent.putExtra(AlbumDetailActivity.EXTRA_ALBUM_NAME, album.name);
            intent.putExtra(AlbumDetailActivity.EXTRA_BUCKET_ID, album.bucketId);
            intent.putExtra(AlbumDetailActivity.EXTRA_SPECIAL_TYPE, album.specialType);
            activity.startActivityForResult(intent, REQUEST_ALBUM_DETAIL);
        });
        recyclerAlbums.setLayoutManager(new GridLayoutManager(activity, 2));
        recyclerAlbums.setAdapter(albumsAdapter);
    }

    private void setupListeners() {
        if (swipeGallery2 != null) swipeGallery2.setOnRefreshListener(this::loadGalleryData);
        if (swipeAlbums != null) swipeAlbums.setOnRefreshListener(this::loadGalleryData);

        if (chipAll != null) chipAll.setOnClickListener(v -> applyFilter(GalleryAdapter.FILTER_ALL));
        if (chipPhotos != null) chipPhotos.setOnClickListener(v -> applyFilter(GalleryAdapter.FILTER_PHOTOS));
        if (chipVideos != null) chipVideos.setOnClickListener(v -> applyFilter(GalleryAdapter.FILTER_VIDEOS));
        if (chipFavorites != null) chipFavorites.setOnClickListener(v -> applyFilter(GalleryAdapter.FILTER_FAVORITES));

        if (tabPhotos != null) tabPhotos.setOnClickListener(v -> switchGalleryTab(GALLERY_TAB_PHOTOS));
        if (tabAlbums != null) tabAlbums.setOnClickListener(v -> switchGalleryTab(GALLERY_TAB_ALBUMS));

        if (btnBinShortcut != null) btnBinShortcut.setOnClickListener(v -> openRecycleBinDialog());
        if (btnSelectToggle != null) {
            btnSelectToggle.setOnClickListener(v -> {
                if (galleryAdapter == null) return;
                if (currentGalleryTab != GALLERY_TAB_PHOTOS) {
                    switchGalleryTab(GALLERY_TAB_PHOTOS);
                }
                if (galleryAdapter.isSelectMode()) {
                    galleryAdapter.exitSelectMode();
                } else {
                    galleryAdapter.enterSelectMode();
                }
            });
        }

        if (btnGalleryShare != null) btnGalleryShare.setOnClickListener(v -> shareSelectedMedia());
        if (btnGalleryMove != null) btnGalleryMove.setOnClickListener(v -> toggleFavoritesForSelected());
        if (btnGalleryCreate != null) btnGalleryCreate.setOnClickListener(v -> launchPdfGeneratorFromGallery());
        if (btnGalleryBin != null) btnGalleryBin.setOnClickListener(v -> moveSelectedToBin());
        if (btnGalleryMore != null) btnGalleryMore.setOnClickListener(this::showGalleryMorePopup);
    }

    private void switchGalleryTab(int tab) {
        currentGalleryTab = tab;
        int secColor = MaterialColors.getColor(activity, R.attr.colorThemeTextSecondary, Color.parseColor("#475569"));
        boolean isPhotos = tab == GALLERY_TAB_PHOTOS;
        if (tabPhotos != null) {
            tabPhotos.setBackgroundResource(isPhotos ? R.drawable.bg_segmented_active : android.R.color.transparent);
            tabPhotos.setTextColor(isPhotos ? Color.WHITE : secColor);
        }
        if (tabAlbums != null) {
            tabAlbums.setBackgroundResource(!isPhotos ? R.drawable.bg_segmented_active : android.R.color.transparent);
            tabAlbums.setTextColor(!isPhotos ? Color.WHITE : secColor);
        }
        if (swipeGallery2 != null) swipeGallery2.setVisibility(isPhotos ? View.VISIBLE : View.GONE);
        if (swipeAlbums != null) swipeAlbums.setVisibility(isPhotos ? View.GONE : View.VISIBLE);
        if (galleryFilterScroll != null) galleryFilterScroll.setVisibility(isPhotos ? View.VISIBLE : View.GONE);
        if (btnSelectToggle != null) btnSelectToggle.setVisibility(isPhotos ? View.VISIBLE : View.GONE);
        if (!isPhotos && galleryAdapter != null && galleryAdapter.isSelectMode()) {
            galleryAdapter.exitSelectMode();
        }
    }

    private void applyFilter(int filter) {
        if (galleryAdapter != null) galleryAdapter.setFilter(filter);
        int secColor = MaterialColors.getColor(activity, R.attr.colorThemeTextSecondary, Color.parseColor("#475569"));
        TextView[] pills = {chipAll, chipPhotos, chipVideos, chipFavorites};
        int[] modes = {GalleryAdapter.FILTER_ALL, GalleryAdapter.FILTER_PHOTOS, GalleryAdapter.FILTER_VIDEOS, GalleryAdapter.FILTER_FAVORITES};
        for (int i = 0; i < pills.length; i++) {
            if (pills[i] == null) continue;
            boolean active = modes[i] == filter;
            pills[i].setBackgroundResource(active ? R.drawable.bg_segmented_active : R.drawable.bg_pill_unselected);
            pills[i].setTextColor(active ? Color.WHITE : secColor);
        }
        updateGalleryCountLabel();
    }

    private void updateGalleryCountLabel() {
        if (tvGalleryCount == null || galleryAdapter == null) return;
        int n = galleryAdapter.getFilteredMediaCount();
        tvGalleryCount.setText(n + (n == 1 ? " item" : " items"));
    }

    public void onTabSelected() {
        loadGalleryData();
    }

    public void loadGalleryData() {
        if (!hasStoragePermission()) {
            if (layoutGalleryEmpty != null) {
                layoutGalleryEmpty.setVisibility(View.VISIBLE);
                if (tvGalleryEmptySubtitle != null) {
                    tvGalleryEmptySubtitle.setText("Storage permission is required to view your photos and videos.");
                }
                if (btnGalleryGrantPermission != null) {
                    btnGalleryGrantPermission.setVisibility(View.VISIBLE);
                }
            }
            if (swipeGallery2 != null) swipeGallery2.setRefreshing(false);
            if (swipeAlbums != null) swipeAlbums.setRefreshing(false);
            return;
        }

        if (btnGalleryGrantPermission != null) btnGalleryGrantPermission.setVisibility(View.GONE);
        if (tvGalleryEmptySubtitle != null) tvGalleryEmptySubtitle.setText("No photos or videos found on device");

        if (swipeGallery2 != null) swipeGallery2.setRefreshing(true);
        if (swipeAlbums != null) swipeAlbums.setRefreshing(true);

        new Thread(() -> {
            List<MediaItem> allMedia = MediaHelper.getImagesAndVideos(activity);
            List<MediaItem> activeMedia = new ArrayList<>();
            for (MediaItem item : allMedia) {
                if (!RecycleBinHelper.isRecycled(activity, item.getId())) {
                    activeMedia.add(item);
                }
            }
            allMediaCache = activeMedia;
            List<AlbumItem> albums = MediaHelper.getAlbums(activity);

            activity.runOnUiThread(() -> {
                if (swipeGallery2 != null) swipeGallery2.setRefreshing(false);
                if (swipeAlbums != null) swipeAlbums.setRefreshing(false);
                if (galleryAdapter != null) galleryAdapter.setItems(activeMedia);
                if (albumsAdapter != null) albumsAdapter.setItems(albums);
                updateGalleryCountLabel();
                if (layoutGalleryEmpty != null) {
                    layoutGalleryEmpty.setVisibility(activeMedia.isEmpty() ? View.VISIBLE : View.GONE);
                }
            });
        }).start();
    }

    private boolean hasStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_MEDIA_IMAGES)
                    == PackageManager.PERMISSION_GRANTED;
        } else {
            return ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
    }

    private void shareSelectedMedia() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected.isEmpty()) {
            Toast.makeText(activity, "Select items to share", Toast.LENGTH_SHORT).show();
            return;
        }
        if (selected.size() == 1) {
            MediaItem item = selected.get(0);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType(item.isVideo() ? "video/*" : "image/*");
            intent.putExtra(Intent.EXTRA_STREAM, item.getUri());
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, "Share via"));
        } else {
            ArrayList<Uri> uris = new ArrayList<>();
            for (MediaItem m : selected) uris.add(m.getUri());
            Intent intent = new Intent(Intent.ACTION_SEND_MULTIPLE);
            intent.setType("image/*");
            intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(intent, "Share " + selected.size() + " items"));
        }
        galleryAdapter.exitSelectMode();
    }

    private void toggleFavoritesForSelected() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected.isEmpty()) {
            Toast.makeText(activity, "Select items to favorite", Toast.LENGTH_SHORT).show();
            return;
        }
        boolean allFav = true;
        for (MediaItem m : selected) {
            if (!FavoritesHelper.isFavorite(activity, m.getId())) {
                allFav = false;
                break;
            }
        }
        for (MediaItem m : selected) {
            if (allFav) FavoritesHelper.removeFavorite(activity, m.getId());
            else FavoritesHelper.addFavorite(activity, m.getId());
        }
        Toast.makeText(activity,
                allFav ? "Removed " + selected.size() + " from Favorites"
                       : "Added " + selected.size() + " to Favorites",
                Toast.LENGTH_SHORT).show();
        galleryAdapter.exitSelectMode();
        loadGalleryData();
    }

    private void moveSelectedToBin() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected.isEmpty()) {
            Toast.makeText(activity, "Select items first", Toast.LENGTH_SHORT).show();
            return;
        }
        for (MediaItem item : selected) {
            RecycleBinHelper.addToRecycleBin(activity, item.getId(), item.getUri().toString(), item.getName());
        }
        Toast.makeText(activity, selected.size() + " item(s) moved to Recycle Bin", Toast.LENGTH_SHORT).show();
        galleryAdapter.exitSelectMode();
        activity.resetHeaderTitle();
        if (galleryActionBar != null) galleryActionBar.setVisibility(View.GONE);
        loadGalleryData();
    }

    private void showGalleryMorePopup(View anchor) {
        PopupMenu popup = new PopupMenu(activity, anchor);
        popup.getMenu().add(0, 1, 0, "Copy to Clipboard");
        popup.getMenu().add(0, 2, 1, "Create PDF / PPT");
        popup.getMenu().add(0, 3, 2, "Print Photo");
        popup.getMenu().add(0, 4, 3, "Open Recycle Bin");

        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == 1) {
                copyFirstSelectedToClipboard();
            } else if (id == 2) {
                launchPdfGeneratorFromGallery();
            } else if (id == 3) {
                printFirstSelectedPhoto();
            } else if (id == 4) {
                openRecycleBinDialog();
            }
            return true;
        });
        popup.show();
    }

    private void copyFirstSelectedToClipboard() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected.isEmpty()) {
            Toast.makeText(activity, "Select a photo first", Toast.LENGTH_SHORT).show();
            return;
        }
        MediaItem first = selected.get(0);
        ClipboardManager cb = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cb != null && first.getUri() != null) {
            cb.setPrimaryClip(ClipData.newUri(activity.getContentResolver(), first.getName(), first.getUri()));
            Toast.makeText(activity, "Copied " + first.getName() + " to clipboard", Toast.LENGTH_SHORT).show();
        }
        galleryAdapter.exitSelectMode();
    }

    private void printFirstSelectedPhoto() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        MediaItem photo = null;
        for (MediaItem m : selected) {
            if (!m.isVideo()) { photo = m; break; }
        }
        if (photo == null || photo.getUri() == null) {
            Toast.makeText(activity, "Select a photo to print", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!PrintHelper.systemSupportsPrint()) {
            Toast.makeText(activity, "System print is unavailable on this device", Toast.LENGTH_SHORT).show();
            return;
        }
        final MediaItem target = photo;
        new Thread(() -> {
            try {
                Bitmap bmp;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(activity.getContentResolver(), target.getUri()));
                } else {
                    bmp = MediaStore.Images.Media.getBitmap(activity.getContentResolver(), target.getUri());
                }
                activity.runOnUiThread(() -> {
                    PrintHelper ph = new PrintHelper(activity);
                    ph.setScaleMode(PrintHelper.SCALE_MODE_FIT);
                    ph.printBitmap(target.getName() != null ? target.getName() : "Zez_Photo", bmp);
                });
            } catch (Exception e) {
                activity.runOnUiThread(() ->
                        Toast.makeText(activity, "Could not prepare photo for print", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    public void launchPdfGeneratorFromGallery() {
        if (galleryAdapter == null) return;
        List<MediaItem> selected = galleryAdapter.getSelectedItems();
        if (selected == null || selected.isEmpty()) {
            Toast.makeText(activity, "Select at least one image", Toast.LENGTH_SHORT).show();
            return;
        }
        ArrayList<String> uris = new ArrayList<>();
        for (MediaItem item : selected) {
            if (item != null && item.getUri() != null && !item.isVideo()) {
                uris.add(item.getUri().toString());
            }
        }
        if (uris.isEmpty()) {
            Toast.makeText(activity, "Select at least one photo for PDF/PPT", Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(activity, PdfGeneratorActivity.class);
        intent.putStringArrayListExtra(PdfGeneratorActivity.EXTRA_IMAGE_URIS, uris);
        activity.startActivity(intent);
        galleryAdapter.exitSelectMode();
    }

    private void openImageViewerPager(List<MediaItem> list, int startIdx) {
        if (list == null || list.isEmpty()) return;
        Intent intent = new Intent(activity, ImageViewerActivity.class);

        ArrayList<String>  uriList  = new ArrayList<>();
        ArrayList<Long>    idList   = new ArrayList<>();
        ArrayList<String>  nameList = new ArrayList<>();
        ArrayList<Long>    sizeList = new ArrayList<>();
        ArrayList<Integer> wList    = new ArrayList<>();
        ArrayList<Integer> hList    = new ArrayList<>();
        ArrayList<Long>    dateList = new ArrayList<>();
        ArrayList<Boolean> vidList  = new ArrayList<>();
        ArrayList<Long>    durList  = new ArrayList<>();

        for (MediaItem m : list) {
            uriList.add(m.getUri().toString());
            idList.add(m.getId());
            nameList.add(m.getName());
            sizeList.add(m.getSize());
            wList.add(m.getWidth());
            hList.add(m.getHeight());
            dateList.add(m.getDateAdded());
            vidList.add(m.isVideo());
            durList.add(m.getDuration());
        }

        intent.putStringArrayListExtra(ImageViewerActivity.EXTRA_URI_LIST, uriList);
        intent.putExtra(ImageViewerActivity.EXTRA_ID_LIST, idList);
        intent.putStringArrayListExtra(ImageViewerActivity.EXTRA_NAME_LIST, nameList);
        intent.putExtra(ImageViewerActivity.EXTRA_SIZE_LIST, sizeList);
        intent.putIntegerArrayListExtra(ImageViewerActivity.EXTRA_W_LIST, wList);
        intent.putIntegerArrayListExtra(ImageViewerActivity.EXTRA_H_LIST, hList);
        intent.putExtra(ImageViewerActivity.EXTRA_DATE_LIST, dateList);
        intent.putExtra(ImageViewerActivity.EXTRA_VIDEO_LIST, vidList);
        intent.putExtra(ImageViewerActivity.EXTRA_DUR_LIST, durList);
        intent.putExtra(ImageViewerActivity.EXTRA_START_IDX, startIdx);

        activity.startActivityForResult(intent, REQUEST_IMAGE_VIEWER);
    }

    public void openRecycleBinDialog() {
        BottomSheetDialog dialog = new BottomSheetDialog(activity);
        View view = LayoutInflater.from(activity).inflate(R.layout.dialog_recycle_bin, null);
        dialog.setContentView(view);
        dialog.setOnShowListener(d -> {
            FrameLayout bs = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bs != null) {
                bs.setBackgroundResource(android.R.color.transparent);
                BottomSheetBehavior<FrameLayout> bh = BottomSheetBehavior.from(bs);
                bh.setState(BottomSheetBehavior.STATE_EXPANDED);
            }
        });

        RecyclerView rvBin = view.findViewById(R.id.rv_bin_items);
        View layoutEmpty = view.findViewById(R.id.layout_bin_empty);
        View btnRestoreAll = view.findViewById(R.id.btn_bin_restore_all);
        View btnEmpty = view.findViewById(R.id.btn_bin_empty);

        List<RecycleBinHelper.RecycledItem> items = RecycleBinHelper.getRecycledItems(activity);
        boolean isEmpty = items == null || items.isEmpty();

        if (btnRestoreAll != null) btnRestoreAll.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        if (btnEmpty != null) btnEmpty.setVisibility(isEmpty ? View.GONE : View.VISIBLE);
        if (layoutEmpty != null) layoutEmpty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        if (rvBin != null) rvBin.setVisibility(isEmpty ? View.GONE : View.VISIBLE);

        if (!isEmpty && rvBin != null) {
            rvBin.setLayoutManager(new LinearLayoutManager(activity));
            RecycleBinAdapter binAdapter = new RecycleBinAdapter(item -> {
                RecycleBinHelper.restoreItem(activity, item.mediaId);
                Toast.makeText(activity, "Restored: " + item.name, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                loadGalleryData();
            });
            binAdapter.setItems(items);
            rvBin.setAdapter(binAdapter);
        }

        if (btnRestoreAll != null) {
            btnRestoreAll.setOnClickListener(v -> {
                RecycleBinHelper.restoreAll(activity);
                Toast.makeText(activity, "Restored all items", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
                loadGalleryData();
            });
        }
        if (btnEmpty != null) {
            btnEmpty.setOnClickListener(v -> new AlertDialog.Builder(activity)
                    .setTitle("Clear Recycle Bin")
                    .setMessage("Remove all items from the Recycle Bin? Originals on device storage remain intact.")
                    .setPositiveButton("Clear", (dlg, w) -> {
                        RecycleBinHelper.clearRecycleBin(activity);
                        Toast.makeText(activity, "Recycle Bin cleared", Toast.LENGTH_SHORT).show();
                        dialog.dismiss();
                        loadGalleryData();
                    })
                    .setNegativeButton("Cancel", null)
                    .show());
        }

        dialog.show();
    }

    public boolean onBackPressed() {
        if (galleryAdapter != null && galleryAdapter.isSelectMode()) {
            galleryAdapter.exitSelectMode();
            activity.resetHeaderTitle();
            if (galleryActionBar != null) galleryActionBar.setVisibility(View.GONE);
            return true;
        }
        return false;
    }

    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if ((requestCode == REQUEST_IMAGE_VIEWER || requestCode == REQUEST_ALBUM_DETAIL) && resultCode == activity.RESULT_OK) {
            loadGalleryData();
        }
    }
}
