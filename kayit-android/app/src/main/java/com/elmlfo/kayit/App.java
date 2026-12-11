package com.elmlfo.kayit;

import android.app.Application;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/** Çökme olursa son hatayı dosyaya yazar; uygulama tekrar açılınca ekranda gösterilir (teşhis için). */
public class App extends Application {
    public static File crashFile(android.content.Context c) {
        return new File(c.getFilesDir(), "last_crash.txt");
    }

    @Override
    public void onCreate() {
        super.onCreate();
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String txt = new Date().toString() + "\n"
                        + Build.MANUFACTURER + " " + Build.MODEL + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")\n"
                        + "thread=" + t.getName() + "\n\n" + sw;
                try (FileOutputStream o = new FileOutputStream(crashFile(this))) {
                    o.write(txt.getBytes(StandardCharsets.UTF_8));
                }
            } catch (Throwable ignored) {}
            if (def != null) def.uncaughtException(t, e);
            else android.os.Process.killProcess(android.os.Process.myPid());
        });
    }
}
