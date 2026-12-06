package com.godex.gxfps;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * v8.1 crash safety net.
 *  - Uncaught exceptions on ANY thread are written to files/last_crash.txt (and logcat tag GXCRASH)
 *    so the next launch can show what happened.
 *  - Per-frame guards (GL frame, HUD draw, touch, chunk worker) report recoverable glitches here instead of
 *    killing the match: one bad frame is skipped and the game keeps running.
 */
public final class CrashGuard {
    private CrashGuard() {}

    private static File dir;
    public static volatile String lastCrash;      // summary of the previous session's fatal crash (lobby notice)
    public static volatile int recovered;         // glitches swallowed this session
    private static long lastLogMs;

    public static void install(Context ctx) {
        dir = ctx.getFilesDir();
        try {
            File f = new File(dir, "last_crash.txt");
            if (f.exists() && f.length() > 0) {
                byte[] b = new byte[(int) Math.min(f.length(), 600)];
                java.io.FileInputStream in = new java.io.FileInputStream(f);
                int n = in.read(b); in.close();
                String s = n > 0 ? new String(b, 0, n, "UTF-8") : "";
                int nl = s.indexOf('\n', s.indexOf('\n') + 1);
                lastCrash = (nl > 0 ? s.substring(0, nl) : s).replace('\n', ' ').trim();
                f.renameTo(new File(dir, "prev_crash.txt"));
            }
        } catch (Throwable ignored) {}
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                write("last_crash.txt", "FATAL on thread " + t.getName(), e);
                if (def != null) def.uncaughtException(t, e);
            }
        });
    }

    /** A recoverable error inside a frame/touch/worker step. Logged (rate limited) and recorded once. */
    public static void recovered(String where, Throwable e) {
        recovered++;
        long now = System.currentTimeMillis();
        if (now - lastLogMs > 2000) {
            lastLogMs = now;
            Log.e("GXCRASH", "recovered in " + where + " (#" + recovered + ")", e);
            write("recovered.txt", "RECOVERED in " + where + " #" + recovered, e);
        }
    }

    private static void write(String name, String head, Throwable e) {
        StringWriter sw = new StringWriter();
        e.printStackTrace(new PrintWriter(sw));
        Log.e("GXCRASH", head + "\n" + sw);
        if (dir == null) return;
        try {
            FileOutputStream o = new FileOutputStream(new File(dir, name));
            o.write((head + "\n" + e + "\n" + sw).getBytes("UTF-8"));
            o.close();
        } catch (Throwable ignored) {}
    }
}
