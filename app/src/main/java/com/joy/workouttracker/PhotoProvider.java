package com.joy.workouttracker;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Lets the camera app write a pump photo straight into this app's private
 * storage (files/photos). Not exported; access is granted per photo only.
 */
public class PhotoProvider extends ContentProvider {

    static File dir(android.content.Context ctx) {
        File d = new File(ctx.getFilesDir(), "photos");
        //noinspection ResultOfMethodCallIgnored
        d.mkdirs();
        return d;
    }

    /** A finished photo: pump_<time>.jpg (old) or pump_<set time>_<pose>.jpg. */
    static boolean validName(String name) {
        return name != null && name.matches("pump_\\d+(_(front|left|right|back))?\\.jpg");
    }

    /** What the camera may write: a finished name, or its .part temp file. */
    static boolean validTarget(String name) {
        return name != null && name.matches("pump_\\d+(_(front|left|right|back))?(\\.part)?\\.jpg");
    }

    static String partName(String name) {
        return name.replace(".jpg", ".part.jpg");
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        String name = uri.getLastPathSegment();
        if (!validTarget(name)) throw new FileNotFoundException(String.valueOf(uri));
        return ParcelFileDescriptor.open(new File(dir(getContext()), name), ParcelFileDescriptor.parseMode(mode));
    }

    @Override
    public String getType(Uri uri) {
        return "image/jpeg";
    }

    @Override
    public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
