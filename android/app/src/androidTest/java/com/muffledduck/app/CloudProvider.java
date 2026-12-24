package com.muffledduck.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.ParcelFileDescriptor;
import android.os.Process;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import java.io.ByteArrayOutputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Imitates a cloud app for the device tests: its files have no size and no path, and come as a slow stream. The URI is
 * content://authority/behaviour/sound, where the sound is one of tests/sounds.
 *
 * In Java, with the platform's classes only: it runs in a process of the test APK, which does not carry what it shares
 * with the app, Kotlin included.
 */
public class CloudProvider extends ContentProvider {
    private static final int CHUNK_BYTES = 500;
    private static final long CHUNK_MS = 5;

    /** The stream of "gate" waits here for the call "release". */
    private static volatile CountDownLatch gate = new CountDownLatch(1);

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (method.equals("release")) {
            gate.countDown();
        } else if (method.equals("close-gate")) {
            gate = new CountDownLatch(1);
        }
        return null;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        String behaviour = uri.getPathSegments().get(0);
        if (behaviour.equals("no-name")) {
            throw new SecurityException("the name is not for you");
        }
        if (behaviour.equals("dies-on-name")) {
            Process.killProcess(Process.myPid());
        }
        // No size, even if it is asked for.
        MatrixCursor cursor = new MatrixCursor(new String[] {OpenableColumns.DISPLAY_NAME});
        cursor.addRow(new Object[] {uri.getPathSegments().get(1)});
        return cursor;
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode, CancellationSignal signal)
            throws FileNotFoundException {
        final String behaviour = uri.getPathSegments().get(0);
        switch (behaviour) {
            case "refused":
                throw new SecurityException("no right to this file");
            case "gone":
                throw new FileNotFoundException("the file is not there any more");
            case "crash":
                // Not a class that Binder can carry.
                throw new RuntimeException("something broke in the other app");
            case "no-file":
                return null;
            case "silent":
                // Never answers, and does not look at the signal.
                SystemClock.sleep(TimeUnit.SECONDS.toMillis(60));
                throw new FileNotFoundException("too late");
            default:
                break;
        }
        final byte[] sound = asset(uri.getPathSegments().get(1));
        final ParcelFileDescriptor[] pipe;
        try {
            pipe = ParcelFileDescriptor.createReliablePipe();
        } catch (IOException e) {
            throw new FileNotFoundException(e.getMessage());
        }
        final CountDownLatch release = gate;
        new Thread(() -> write(behaviour, sound, pipe[1], release)).start();
        return new AssetFileDescriptor(pipe[0], 0, AssetFileDescriptor.UNKNOWN_LENGTH);
    }

    private static void write(String behaviour, byte[] sound, ParcelFileDescriptor end, CountDownLatch release) {
        // "broken" and "dies" give enough that only the failure itself can tell that something is missing.
        boolean fails = behaviour.equals("broken") || behaviour.equals("dies");
        int length = fails ? sound.length * 93 / 100 : sound.length;
        // "detached" lets go of the descriptor before it writes, which the other end of the pipe is told.
        try (OutputStream out = behaviour.equals("detached")
                ? new ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.adoptFd(end.detachFd()))
                : new FileOutputStream(end.getFileDescriptor())) {
            for (int at = 0; at < length; at += CHUNK_BYTES) {
                if (at >= length / 2 && behaviour.equals("gate")) {
                    release.await(60, TimeUnit.SECONDS);
                }
                if (at >= length / 2 && behaviour.equals("hang")) {
                    SystemClock.sleep(TimeUnit.SECONDS.toMillis(60));
                }
                out.write(sound, at, Math.min(CHUNK_BYTES, length - at));
                SystemClock.sleep(CHUNK_MS);
            }
            if (behaviour.equals("broken")) {
                end.closeWithError("the download failed");
            } else if (behaviour.equals("dies")) {
                Process.killProcess(Process.myPid());
            } else {
                end.close();
            }
        } catch (IOException | InterruptedException e) {
            // The app closed its end: it has given the import up.
        }
    }

    private byte[] asset(String name) throws FileNotFoundException {
        try (InputStream input = getContext().getAssets().open(name)) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] block = new byte[8192];
            for (int read = input.read(block); read >= 0; read = input.read(block)) {
                bytes.write(block, 0, read);
            }
            return bytes.toByteArray();
        } catch (IOException e) {
            throw new FileNotFoundException(name);
        }
    }

    @Override
    public String getType(Uri uri) {
        // As vague as some sources are.
        return "application/octet-stream";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        return 0;
    }
}
