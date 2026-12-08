package com.besome.sketch.adapters;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

import pro.sketchware.core.MapValueUtils;

final class ProjectListRows {
    private static final List<String> SEARCH_FIELDS = List.of("sc_id", "my_ws_name", "my_app_name", "my_sc_pkg_name");

    private ProjectListRows() {}

    static List<HashMap<String, Object>> snapshot(List<HashMap<String, Object>> source, String query) {
        if (query.isEmpty()) return new ArrayList<>(source);
        var visible = new ArrayList<HashMap<String, Object>>();
        String key = query.toLowerCase(Locale.ROOT);
        for (var project : source) {
            for (String field : SEARCH_FIELDS) {
                if (MapValueUtils.c(project, field).toLowerCase(Locale.ROOT).contains(key)) {
                    visible.add(project);
                    break;
                }
            }
        }
        return visible;
    }

    static void removeById(List<HashMap<String, Object>> source, String id) {
        if (!id.isEmpty()) {
            source.removeIf(project -> id.equals(MapValueUtils.c(project, "sc_id")));
        }
    }
}
