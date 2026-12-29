package dev.rex.client;

import com.sun.jna.Native;
import com.sun.jna.platform.win32.User32;
import com.sun.jna.ptr.IntByReference;
import java.util.concurrent.atomic.AtomicBoolean;

/** Remote control for whatever is playing music on this PC. Reads the song from Spotify's window title. */
final class Tunes {
    static volatile String artist = "", song = "";
    static volatile boolean spotify, playing;
    private static long askedAt;
    private static final AtomicBoolean BUSY = new AtomicBoolean();
    static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");

    private Tunes() { }

    /** Looks at most once a second, off the game thread. */
    static void poll() {
        if (!WINDOWS || System.currentTimeMillis() - askedAt < 1000 || !BUSY.compareAndSet(false, true)) return;
        askedAt = System.currentTimeMillis();
        Thread t = new Thread(() -> {
            try {
                look();
            } catch (Throwable ignored) { // no JNA here: the buttons still work or simply do nothing
            } finally {
                BUSY.set(false);
            }
        }, "Rex music");
        t.setDaemon(true);
        t.start();
    }

    private static void look() {
        String[] found = {null};
        boolean[] open = {false};
        User32.INSTANCE.EnumWindows((window, data) -> {
            char[] cls = new char[64], text = new char[512];
            User32.INSTANCE.GetWindowText(window, text, text.length);
            String title = Native.toString(text);
            if (title.isEmpty() || !User32.INSTANCE.IsWindowVisible(window)) return true;
            IntByReference pid = new IntByReference();
            User32.INSTANCE.GetWindowThreadProcessId(window, pid);
            String exe = ProcessHandle.of(pid.getValue()).flatMap(p -> p.info().command()).orElse("");
            if (!exe.toLowerCase().endsWith("spotify.exe")) return true;
            open[0] = true;
            if (title.contains(" - ")) found[0] = title;
            return true;
        }, null);
        spotify = open[0];
        playing = found[0] != null;
        if (playing) {
            int cut = found[0].indexOf(" - ");
            artist = found[0].substring(0, cut);
            song = found[0].substring(cut + 3);
        } else if (!spotify) artist = song = "";
    }

    /** Presses a media key: 0xB3 play or pause, 0xB0 next, 0xB1 previous. */
    static void key(int code) {
        if (!WINDOWS) return;
        try {
            Keys.INSTANCE.keybd_event((byte) code, (byte) 0, 1, null);
            Keys.INSTANCE.keybd_event((byte) code, (byte) 0, 3, null);
            askedAt = 0;
        } catch (Throwable ignored) { }
    }

    private interface Keys extends com.sun.jna.win32.StdCallLibrary {
        Keys INSTANCE = Native.load("user32", Keys.class);
        void keybd_event(byte key, byte scan, int flags, com.sun.jna.Pointer extra);
    }
}
