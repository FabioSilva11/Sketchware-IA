package com.besome.sketch.adapters;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class ProjectListRowsTest {
    @Test
    public void previouslyDisplayedRowsAreIndependentOfTheNextReload() {
        var a = row("601", "Estoque");
        var b = row("602", "Clima");
        var source = new ArrayList<>(List.of(a));
        var displayed = ProjectListRows.snapshot(source, "");
        source.clear();
        source.add(b);
        assertEquals(List.of(a), displayed);
        assertEquals(List.of(b), ProjectListRows.snapshot(source, ""));
    }

    @Test
    public void deletingByIdDoesNotRemoveTheRowThatTookItsOldPosition() {
        var delete = row("601", "Loja A");
        var keep = row("602", "Loja B");
        var source = new ArrayList<>(List.of(delete, keep));
        var displayedBefore = ProjectListRows.snapshot(source, "loja");
        source.clear();
        source.add(keep);
        source.add(row("601", "Loja A atualizada"));
        ProjectListRows.removeById(source, "601");
        assertEquals(List.of(keep), ProjectListRows.snapshot(source, "loja"));
        assertEquals(List.of(delete, keep), displayedBefore);
    }

    @Test
    public void refreshReappliesTheQueryToTheNewName() {
        var a = row("601", "Rascunho");
        var source = new ArrayList<>(List.of(a));
        assertTrue(ProjectListRows.snapshot(source, "ESTOQUE").isEmpty());
        var renamed = row("601", "Estoque");
        source.set(0, renamed);
        assertEquals(List.of(renamed), ProjectListRows.snapshot(source, "ESTOQUE"));
    }

    @Test
    public void deletionOfAnIdNoLongerInTheListLeavesOtherRowsUntouched() {
        var keep = row("602", "Clima");
        var source = new ArrayList<>(List.of(keep));
        ProjectListRows.removeById(source, "601");
        assertEquals(List.of(keep), source);
    }

    private static HashMap<String, Object> row(String id, String name) {
        var metadata = new HashMap<String, Object>();
        metadata.put("sc_id", id);
        metadata.put("my_ws_name", name);
        return metadata;
    }
}
