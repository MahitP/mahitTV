package dev.mahit.tv;

import android.content.Context;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;

/**
 * Files that more than one process changes (reminders.txt, inbox.txt): each read, change and write runs under a lock
 * on "<name>.lock", so :home and :keys changing one in the same instant can't lose either change.
 */
final class SharedFiles {
    private SharedFiles() {}

    private static final Object LOCAL = new Object();   // FileLock is per process: threads here wait on this first

    static void locked(Context c, String name, Runnable change) {
        synchronized (LOCAL) {
            try (RandomAccessFile f = new RandomAccessFile(new File(c.getFilesDir(), name + ".lock"), "rw");
                 FileChannel ch = f.getChannel(); FileLock lock = ch.lock()) {
                change.run();
            } catch (java.io.IOException e) {   // no lock to be had: change it anyway, as before
                AppLog.w("lock " + name + ": " + e.getMessage());
                change.run();
            }
        }
    }
}
