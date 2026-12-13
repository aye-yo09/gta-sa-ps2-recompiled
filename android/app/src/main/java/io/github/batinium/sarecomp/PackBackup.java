// [android] A copy of the game pack the phone just built, in the phone's own Downloads folder, so it can be kept
// somewhere else before the launcher imports it and deletes its work folder (launcher/model/phone_build.cpp clearWork:
// work/phone.sapack is the only copy the build leaves, and it goes with the work folder). The pack itself stays in the
// app's private folder: this is one extra file the player can copy, not the file the game reads.
//
// MediaStore, not a path: Android 11 gives an app no writable folder outside its sandbox, and Downloads is the one
// place every file manager and USB connection shows. An earlier copy of the same name is replaced, so each build costs
// one pack, not one per build. Nothing here may fail the build: the pack is already built, the copy is a convenience.
package io.github.batinium.sarecomp;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class PackBackup {
    private static final String TAG = "sa-build";
    /** The file the pack is imported from (tools/device_pack.py --out, launcher/model/phone_build.cpp packFile) */
    private static final String SOURCE = "work/phone.sapack";
    /** In Downloads, so a file manager shows it without a special app: the pack has no MIME type of its own */
    private static final String FOLDER = Environment.DIRECTORY_DOWNLOADS + "/GTA SA Recompiled";
    private static final String NAME = "GTASARecompiled-pack.sapack";

    private PackBackup() {}

    /**
     * Keeps a copy of `root`'s pack in Downloads. Any thread; returns the bytes copied, or -1 when there was nothing to
     * copy or it could not be done (a full disk, no Downloads provider): never throws.
     */
    static long keep(Context c, File root) {
        File pack = new File(root, SOURCE);
        // Opened first, before anything slow: the launcher imports this pack into its own folder and then deletes the whole
        // work folder (screens/setup.cpp pollPhoneBuild, phone_build.cpp clearWork), and a file that is read through an
        // open descriptor survives that deletion: the copy cannot be cut short by the launcher's own housekeeping.
        try (FileInputStream in = new FileInputStream(pack)) {
            final long size = in.getChannel().size();
            if (size <= 0) {
                Log.i(TAG, "pack backup: no pack at " + pack);
                return -1;
            }
            // the phone keeps the built pack, this copy and the imported pack: do not fill the disk with a third one
            if (pack.getUsableSpace() < size + size / 4) {
                Log.w(TAG, "pack backup: not enough space for another " + size + " bytes");
                return -1;
            }
            ContentResolver resolver = c.getContentResolver();
            Uri collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
            Uri item = null;
            try {
                removeEarlier(resolver, collection);
                ContentValues values = new ContentValues();
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, NAME);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER);
                values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                item = resolver.insert(collection, values);
                if (item == null) {
                    Log.w(TAG, "pack backup: Downloads has no entry for " + NAME);
                    return -1;
                }
                try (OutputStream out = resolver.openOutputStream(item, "w")) {
                    if (out == null)
                        throw new IOException("no stream for " + item);
                    copy(in, out);
                }
                values.clear();
                values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(item, values, null, null);
                Log.i(TAG, "pack backup: " + size + " bytes in " + FOLDER + "/" + NAME);
                return size;
            } catch (Exception e) {
                Log.w(TAG, "pack backup: " + e);
                if (item != null) {
                    try {
                        resolver.delete(item, null, null);
                    } catch (Exception ignored) {
                        // the half-written entry stays, marked pending: no app shows it
                    }
                }
                return -1;
            }
        } catch (IOException e) {
            Log.i(TAG, "pack backup: no pack at " + pack + ": " + e);
            return -1;
        }
    }

    /** An earlier build's copy: the app wrote it, so it may delete it without a permission */
    private static void removeEarlier(ContentResolver resolver, Uri collection) {
        String where = MediaStore.MediaColumns.DISPLAY_NAME + "=? AND " + MediaStore.MediaColumns.RELATIVE_PATH + "=?";
        try (Cursor cur = resolver.query(collection, new String[] {MediaStore.MediaColumns._ID}, where,
                new String[] {NAME, FOLDER + "/"}, null)) {
            if (cur == null)
                return;
            while (cur.moveToNext())
                resolver.delete(ContentUris.withAppendedId(collection, cur.getLong(0)), null, null);
        } catch (Exception e) {
            Log.w(TAG, "pack backup: an earlier copy stays: " + e);
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[1 << 16];
        for (int n; (n = in.read(buf)) > 0;)
            out.write(buf, 0, n);
    }
}
