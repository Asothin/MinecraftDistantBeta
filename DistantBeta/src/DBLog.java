import java.io.*;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;

/**
 * DistantBeta's log. Everything the mod used to print goes through here: to the game console when enableConsoleLogging is on, and to
 * config/DistantBeta/logs/log.txt when enableLogging is on. Each game launch starts a new log.txt; the previous one is kept as log.txt.bak
 * (the one before that is deleted). Lines logged before init() (the config is read first) are held back and then written.
 */
final class DBLog {
    private static boolean ready, console, file;
    private static Writer out;
    private static final ArrayList<String> pending = new ArrayList<String>();
    private static final boolean earlyConsole = Boolean.getBoolean("db.log.console");      // tests: show everything, also before init()
    private static final SimpleDateFormat fmt = new SimpleDateFormat("HH:mm:ss.SSS");

    private DBLog() {}

    static synchronized boolean isReady() { return ready; }

    /** Starts this launch's log. dir = config/DistantBeta/logs (null = no file). Does nothing when called again. */
    static synchronized void init(File dir, boolean toFile, boolean toConsole) {
        if (ready) return;
        ready = true;
        console = toConsole || earlyConsole;
        if (toFile && dir != null) {
            try {
                dir.mkdirs();
                File cur = new File(dir, "log.txt"), bak = new File(dir, "log.txt.bak");
                if (cur.exists()) { if (bak.exists()) bak.delete(); if (!cur.renameTo(bak)) cur.delete(); }
                out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(cur), "UTF-8"));
                file = true;
                write("DistantBeta log, started " + new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
            } catch (Throwable t) {
                file = false; out = null;
                if (console) System.out.println("[DistantBeta] cannot write the log file: " + t);
            }
        }
        for (String s : pending) emit(s, false);
        pending.clear();
    }

    static synchronized void log(String s) {
        if (!ready) {
            if (earlyConsole) System.out.println(s);
            if (pending.size() < 500) pending.add(s);
            return;
        }
        emit(s, true);
    }

    static synchronized void trace(Throwable t) {
        final StringWriter sw = new StringWriter();
        t.printStackTrace(new PrintWriter(sw));
        for (String line : sw.toString().split("\r?\n")) log(line);
    }

    private static void emit(String s, boolean toConsole) {
        if (console && toConsole) System.out.println(s);
        if (console && !toConsole && !earlyConsole) System.out.println(s);       // held back until now: show it
        if (file) write(s);
    }

    private static void write(String s) {
        try {
            out.write("[" + fmt.format(new Date()) + "] " + s + "\n");
            out.flush();
        } catch (Throwable t) { file = false; }
    }
}
