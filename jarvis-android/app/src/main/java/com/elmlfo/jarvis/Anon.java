package com.elmlfo.jarvis;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gemini'nin ücretsiz katmanında gönderilen metni Google okuyabilir ve eğitimde kullanabilir.
 * Bu yüzden kişi adları "Kişi 1" gibi takma adlara, telefon, e-posta ve IBAN'lar etiketlere çevrilir.
 * Takma adların gerçek karşılığı yalnız telefonda tutulur.
 */
final class Anon {
    private Anon() {}
    private static final Map<String, String> nameToAlias = new LinkedHashMap<>();
    private static final Map<String, String> aliasToName = new LinkedHashMap<>();

    static synchronized String alias(String name) {
        String a = nameToAlias.get(name);
        if (a == null) {
            a = "Kişi " + (nameToAlias.size() + 1);
            nameToAlias.put(name, a);
            aliasToName.put(a, name);
        }
        return a;
    }

    static synchronized String name(String alias) {
        if (alias == null) return null;
        String n = aliasToName.get(alias.trim());
        return n != null ? n : alias;
    }

    static String maskData(String t) {
        if (t == null) return "";
        t = t.replaceAll("(?i)TR\\s?\\d{2}[\\d ]{18,}\\d", "[IBAN]");
        t = t.replaceAll("[\\w.+-]+@[\\w-]+\\.[\\w.]+", "[e-posta]");
        t = t.replaceAll("\\+?\\d[\\d ()-]{8,}\\d", "[telefon]");
        return t;
    }

    /** Bilinen adları (tam ad ve ilk kelime) takma adla değiştirir, sonra veriyi maskeler. */
    static synchronized String mask(String t) {
        if (t == null) return "";
        List<String[]> pairs = new ArrayList<>();
        for (Map.Entry<String, String> e : nameToAlias.entrySet()) {
            pairs.add(new String[]{e.getKey(), e.getValue()});
            String first = e.getKey().trim().split("\\s+")[0];
            if (first.length() >= 3 && !first.equals(e.getKey())) pairs.add(new String[]{first, e.getValue()});
        }
        pairs.sort((a, b) -> b[0].length() - a[0].length());
        for (String[] p : pairs) {
            Pattern pat = Pattern.compile(Pattern.quote(p[0]), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            t = pat.matcher(t).replaceAll(Matcher.quoteReplacement(p[1]));
        }
        return maskData(t);
    }

    /** Gemini'nin cevabındaki takma adları gerçek adlara geri çevirir. */
    static synchronized String unmask(String t) {
        if (t == null) return "";
        List<String> aliases = new ArrayList<>(aliasToName.keySet());
        aliases.sort((a, b) -> b.length() - a.length());
        for (String a : aliases) t = t.replace(a, aliasToName.get(a));
        return t;
    }
}
