package com.besome.sketch.editor.logic;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Pattern;

final class PaletteSearch {
    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    private PaletteSearch() {}

    static <T> List<T> filter(List<T> entries, String query, Function<T, String> titleOf) {
        String key = normalize(query.trim());
        List<T> matches = new ArrayList<>();
        for (T entry : entries) {
            if (key.isEmpty() || normalize(titleOf.apply(entry)).contains(key)) {
                matches.add(entry);
            }
        }
        return matches;
    }

    private static String normalize(String text) {
        if (text == null) return "";
        String lower = text.toLowerCase(Locale.ROOT);
        return ACCENTS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
    }
}
