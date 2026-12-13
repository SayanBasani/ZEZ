package com.zez.manager.assistant.recovery;

import android.Manifest;
import android.content.ContentResolver;
import android.content.Context;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;

import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;

import com.zez.manager.assistant.storage.AssistantStoragePaths;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;

/**
 * Android {@link RecoveryStorageBridge} supporting ZEZ app-private vault files,
 * authorized local files, MediaStore content URIs, and SAF document trees.
 */
public final class AndroidRecoveryStorageBridge implements RecoveryStorageBridge {
    private final Context appContext;

    public AndroidRecoveryStorageBridge(Context context) {
        this.appContext = context.getApplicationContext();
    }

    @Override
    public boolean hasStorageAccess(String uriOrPath) {
        if (uriOrPath == null || uriOrPath.isEmpty()) return false;
        if (!uriOrPath.startsWith("content://")) {
            File f = new File(uriOrPath);
            String appRoot = appContext.getFilesDir().getParentFile() != null
                    ? appContext.getFilesDir().getParentFile().getAbsolutePath()
                    : appContext.getFilesDir().getAbsolutePath();
            if (f.getAbsolutePath().startsWith(appRoot)) {
                return true;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                return ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_MEDIA_IMAGES)
                        == PackageManager.PERMISSION_GRANTED
                        || ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_MEDIA_VIDEO)
                        == PackageManager.PERMISSION_GRANTED;
            }
            return ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        try {
            Uri uri = Uri.parse(uriOrPath);
            DocumentFile tree = DocumentFile.fromTreeUri(appContext, uri);
            if (tree != null && tree.exists()) {
                return tree.canWrite();
            }
        } catch (Exception ignored) {}
        try (InputStream is = appContext.getContentResolver().openInputStream(Uri.parse(uriOrPath))) {
            return is != null;
        } catch (Exception ex) {
            return false;
        }
    }

    @Override
    public boolean isVaultStorageAvailable() {
        File vault = AssistantStoragePaths.getRecentlyDeletedDir(appContext);
        return vault.exists() || vault.mkdirs();
    }

    @Override
    public boolean hasSufficientVaultSpace(long requiredBytes) {
        File vault = AssistantStoragePaths.getRecentlyDeletedDir(appContext);
        File checkDir = vault.exists() ? vault : appContext.getFilesDir();
        return checkDir.getUsableSpace() >= Math.max(0L, requiredBytes);
    }

    @Override
    public boolean exists(String uriOrPath) {
        if (uriOrPath == null || uriOrPath.isEmpty()) return false;
        if (uriOrPath.startsWith("content://")) {
            try (InputStream is = appContext.getContentResolver().openInputStream(Uri.parse(uriOrPath))) {
                return is != null;
            } catch (Exception ex) {
                return false;
            }
        }
        return new File(uriOrPath).exists();
    }

    @Override
    public long getFileSize(String uriOrPath) {
        if (uriOrPath == null || uriOrPath.isEmpty()) return 0L;
        if (uriOrPath.startsWith("content://")) {
            try (Cursor c = appContext.getContentResolver().query(
                    Uri.parse(uriOrPath), new String[]{OpenableColumns.SIZE}, null, null, null)) {
                if (c != null && c.moveToFirst()) {
                    return c.getLong(0);
                }
            } catch (Exception ignored) {}
            return 0L;
        }
        return new File(uriOrPath).length();
    }

    @Override
    public String computeSha256(String uriOrPath) {
        if (uriOrPath == null || uriOrPath.isEmpty()) return "";
        try (InputStream in = openInput(uriOrPath)) {
            if (in == null) return "";
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) != -1) {
                md.update(buf, 0, read);
            }
            byte[] digest = md.digest();
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception ex) {
            return "";
        }
    }

    @Override
    public String createVaultTempPath(String itemId, String originalFileName) {
        File vault = AssistantStoragePaths.getRecentlyDeletedDir(appContext);
        if (!vault.exists() && !vault.mkdirs()) return null;
        return new File(vault, itemId + ".tmp").getAbsolutePath();
    }

    @Override
    public String finalizeVaultPath(String tempVaultPath, String itemId, String originalFileName) {
        File vault = AssistantStoragePaths.getRecentlyDeletedDir(appContext);
        String sanitized = originalFileName.replaceAll("[^A-Za-z0-9._-]", "_");
        File dest = new File(vault, itemId + "_" + sanitized);
        if (dest.exists()) return null; // Never overwrite existing vault item
        File tmp = new File(tempVaultPath);
        return tmp.renameTo(dest) ? dest.getAbsolutePath() : null;
    }

    @Override
    public boolean copyFile(String sourceUriOrPath, String destUriOrPath) {
        try (InputStream in = openInput(sourceUriOrPath);
             OutputStream out = openOutput(destUriOrPath)) {
            if (in == null || out == null) return false;
            byte[] buf = new byte[8192];
            int read;
            while ((read = in.read(buf)) != -1) {
                out.write(buf, 0, read);
            }
            out.flush();
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    @Override
    public boolean deleteFile(String uriOrPath) {
        if (uriOrPath == null || uriOrPath.isEmpty()) return false;
        if (uriOrPath.startsWith("content://")) {
            try {
                return appContext.getContentResolver().delete(Uri.parse(uriOrPath), null, null) > 0;
            } catch (Exception ex) {
                return false;
            }
        }
        return new File(uriOrPath).delete();
    }

    @Override
    public boolean isDestinationDirectoryAvailable(String targetDirOrSafUri) {
        if (targetDirOrSafUri == null || targetDirOrSafUri.isEmpty()) return false;
        if (targetDirOrSafUri.startsWith("content://")) {
            DocumentFile doc = DocumentFile.fromTreeUri(appContext, Uri.parse(targetDirOrSafUri));
            return doc != null && doc.exists() && doc.isDirectory() && doc.canWrite();
        }
        File dir = new File(targetDirOrSafUri);
        return dir.exists() && dir.isDirectory() && dir.canWrite();
    }

    @Override
    public String resolveNonOverwritingDestination(String targetDirOrSafUri, String desiredFileName) {
        if (targetDirOrSafUri.startsWith("content://")) {
            DocumentFile tree = DocumentFile.fromTreeUri(appContext, Uri.parse(targetDirOrSafUri));
            if (tree == null) return null;
            for (int i = 0; i < 100; i++) {
                String candidate = RecoveryManager.buildNonOverwritingFileName(desiredFileName, i);
                if (tree.findFile(candidate) == null) {
                    DocumentFile created = tree.createFile("application/octet-stream", candidate);
                    return created != null ? created.getUri().toString() : null;
                }
            }
            return null;
        }
        File dir = new File(targetDirOrSafUri);
        for (int i = 0; i < 100; i++) {
            String candidate = RecoveryManager.buildNonOverwritingFileName(desiredFileName, i);
            File f = new File(dir, candidate);
            if (!f.exists()) {
                return f.getAbsolutePath();
            }
        }
        return null;
    }

    @Override
    public String getParentLocation(String uriOrPath) {
        if (uriOrPath == null || uriOrPath.startsWith("content://")) {
            return new File(appContext.getFilesDir(), "restored_files").getAbsolutePath();
        }
        File parent = new File(uriOrPath).getParentFile();
        return parent != null ? parent.getAbsolutePath() : null;
    }

    private InputStream openInput(String uriOrPath) throws Exception {
        if (uriOrPath.startsWith("content://")) {
            ContentResolver cr = appContext.getContentResolver();
            return cr.openInputStream(Uri.parse(uriOrPath));
        }
        return new FileInputStream(new File(uriOrPath));
    }

    private OutputStream openOutput(String uriOrPath) throws Exception {
        if (uriOrPath.startsWith("content://")) {
            return appContext.getContentResolver().openOutputStream(Uri.parse(uriOrPath));
        }
        File dest = new File(uriOrPath);
        File parent = dest.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        return new FileOutputStream(dest, false);
    }
}
