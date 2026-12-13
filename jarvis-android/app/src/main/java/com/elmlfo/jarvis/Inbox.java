package com.elmlfo.jarvis;

import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.List;

/** Bildirimlerden gelen son mesajlar ve cevap verme yolları. */
final class Inbox {
    private Inbox() {}

    static final class Msg {
        String pkg, key, sender, text;
        long time;
        boolean read;
        PendingIntent replyIntent;
        RemoteInput[] inputs;

        String alias() { return Anon.alias(sender); }
        boolean canReply() { return replyIntent != null && inputs != null && inputs.length > 0; }
    }

    private static final List<Msg> msgs = new ArrayList<>();
    private static String lastSent = "";

    /** Yeni mesajsa ekler ve döndürür; tekrar ya da bizim gönderdiğimizse null. */
    static synchronized Msg add(String pkg, String key, String sender, String text, PendingIntent pi, RemoteInput[] ri) {
        if (text.trim().isEmpty() || text.equals(lastSent)) return null;
        for (Msg m : msgs) {
            if (m.sender.equals(sender) && m.text.equals(text)) {
                if (pi != null) { m.replyIntent = pi; m.inputs = ri; }
                return null;
            }
        }
        Msg m = new Msg();
        m.pkg = pkg; m.key = key; m.sender = sender; m.text = text;
        m.time = System.currentTimeMillis(); m.replyIntent = pi; m.inputs = ri;
        msgs.add(m);
        while (msgs.size() > 40) msgs.remove(0);
        // Aynı kişinin eski mesajlarındaki cevap yolunu tazele.
        if (pi != null) for (Msg o : msgs) if (o.sender.equals(sender)) { o.replyIntent = pi; o.inputs = ri; }
        return m;
    }

    static synchronized List<Msg> recent(int n) {
        int from = Math.max(0, msgs.size() - n);
        return new ArrayList<>(msgs.subList(from, msgs.size()));
    }

    static synchronized List<Msg> unread(String sender) {
        List<Msg> out = new ArrayList<>();
        for (Msg m : msgs) if (!m.read && (sender == null || m.sender.equals(sender))) out.add(m);
        return out;
    }

    static synchronized Msg latestFrom(String sender) {
        for (int i = msgs.size() - 1; i >= 0; i--) {
            Msg m = msgs.get(i);
            if (m.sender.equals(sender) || m.sender.toLowerCase().startsWith(sender.toLowerCase())) return m;
        }
        return null;
    }

    static boolean reply(Context c, Msg m, String text) {
        if (!m.canReply()) return false;
        try {
            Intent i = new Intent();
            Bundle b = new Bundle();
            for (RemoteInput r : m.inputs) b.putCharSequence(r.getResultKey(), text);
            RemoteInput.addResultsToIntent(m.inputs, i, b);
            m.replyIntent.send(c, 0, i);
            synchronized (Inbox.class) { lastSent = text; }
            return true;
        } catch (Exception e) {
            JLog.add("Gönderilemedi: " + e.getMessage());
            return false;
        }
    }
}
