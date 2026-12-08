package com.besome.sketch.editor.manage.library;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class ProjectComparatorTest {
    @Test
    public void comparingThePinnedProjectWithItselfReturnsZero() {
        var pinned = project("601", "Estoque");
        var comparator = new ProjectComparator(ProjectComparator.DEFAULT, "601");
        assertEquals(0, comparator.compare(pinned, pinned));
        assertEquals(0, comparator.compare(pinned, new HashMap<>(pinned)));
    }

    @Test
    public void pinsStayFirstAndOrdinaryIdsAreSortedNumerically() {
        var older = project("9", "A");
        var newer = project("10", "B");
        var pinned = project("2", "C");
        var projects = new ArrayList<>(List.of(older, pinned, newer));
        projects.sort(new ProjectComparator(ProjectComparator.DEFAULT, "2"));
        assertEquals(List.of(pinned, newer, older), projects);
        projects.sort(new ProjectComparator(ProjectComparator.SORT_BY_ID | ProjectComparator.SORT_ORDER_ASCENDING, "2"));
        assertEquals(List.of(pinned, older, newer), projects);
    }

    @Test
    public void projectIdWithoutAnIntegerDoesNotStopTheListFromSorting() {
        var older = project("9", "A");
        var newer = project("10", "B");
        var legacy = project("legacy-project", "C");
        var otherLegacy = project("legacy-archive", "D");
        var projects = new ArrayList<>(List.of(legacy, older, otherLegacy, newer));
        projects.sort(new ProjectComparator(ProjectComparator.DEFAULT));
        assertEquals(List.of(newer, older, legacy, otherLegacy), projects);
        projects.sort(new ProjectComparator(ProjectComparator.SORT_BY_ID | ProjectComparator.SORT_ORDER_ASCENDING));
        assertEquals(List.of(older, newer, otherLegacy, legacy), projects);
    }

    @Test
    public void nameSortKeepsThePinnedProjectFirst() {
        var a = project("101", "A");
        var b = project("102", "B");
        var z = project("100", "Z");
        var projects = new ArrayList<>(List.of(b, z, a));
        projects.sort(new ProjectComparator(ProjectComparator.SORT_BY_NAME | ProjectComparator.SORT_ORDER_ASCENDING, "100"));
        assertEquals(List.of(z, a, b), projects);
    }

    private static HashMap<String, Object> project(String id, String name) {
        var metadata = new HashMap<String, Object>();
        metadata.put("sc_id", id);
        metadata.put("my_ws_name", name);
        return metadata;
    }
}
