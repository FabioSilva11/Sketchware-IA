package com.besome.sketch.editor.logic;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;
import java.util.Locale;
import java.util.function.Function;

public class PaletteSearchTest {
    private final List<String> catalog = List.of("Variável", "Operador", "Animação", "Colisão");

    @Test
    public void findsCategoriesWithoutTypingAccents() {
        assertEquals(List.of("Animação"),
                PaletteSearch.filter(catalog, "  ANIMACAO  ", Function.identity()));
        assertEquals(List.of("Colisão"),
                PaletteSearch.filter(catalog, "colisao", Function.identity()));
    }

    @Test
    public void acceptsComposedAndDecomposedAccents() {
        assertEquals(List.of("Variável"),
                PaletteSearch.filter(catalog, "varia\u0301vel", Function.identity()));
    }

    @Test
    public void successiveQueriesUseTheSameFullCatalog() {
        assertEquals(List.of("Operador"), PaletteSearch.filter(catalog, "oper", Function.identity()));
        assertEquals(List.of("Colisão"), PaletteSearch.filter(catalog, "Colisão", Function.identity()));
        assertEquals(catalog, PaletteSearch.filter(catalog, "  ", Function.identity()));
    }

    @Test
    public void keepsMatchingCustomCategoriesDistinctAndInCatalogOrder() {
        record Category(int id, String label) {}
        var first = new Category(10, "Animação");
        var second = new Category(20, "Animacao");
        var unrelated = new Category(30, "Colisão");
        var categories = List.of(first, unrelated, second);

        assertEquals(List.of(first, second), PaletteSearch.filter(categories, "animacao", Category::label));
        assertEquals(List.of(unrelated), PaletteSearch.filter(categories, "colisao", Category::label));
        assertEquals(categories, PaletteSearch.filter(categories, "", Category::label));
    }

    @Test
    public void noMatchReturnsAnEmptyList() {
        assertTrue(PaletteSearch.filter(catalog, "missing", Function.identity()).isEmpty());
    }

    @Test
    public void matchesRegardlessOfSystemCaseRules() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals(List.of("Lista"),
                    PaletteSearch.filter(List.of("Lista"), "LISTA", Function.identity()));
        } finally {
            Locale.setDefault(previous);
        }
    }
}
