package com.elmlfo.kilik;

/** Servislerden açık olan ekrana olay iletir (ekran kapalıysa sessizce düşer). */
public final class Events {
    public interface Sink { void emit(String name, String json); }

    private static volatile Sink sink;

    private Events() {}

    public static void set(Sink s) { sink = s; }

    public static void clear(Sink s) { if (sink == s) sink = null; }

    public static void emit(String name, String json) {
        Sink s = sink;
        if (s != null) s.emit(name, json);
    }
}
