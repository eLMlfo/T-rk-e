package com.elmlfo.jarvis;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Uygulama ekranında görünen kısa günlük. */
final class JLog {
    private JLog() {}
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private static final SimpleDateFormat f = new SimpleDateFormat("HH:mm", new Locale("tr", "TR"));

    static synchronized void add(String s) {
        lines.addFirst(f.format(new Date()) + "  " + s);
        while (lines.size() > 60) lines.removeLast();
    }

    static synchronized String text() { return String.join("\n", lines); }
}
