package com.besome.sketch.editor.manage.library;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Objects;

import pro.sketchware.core.MapValueUtils;

public class ProjectComparator implements Comparator<HashMap<String, Object>> {

    public static final int SORT_BY_NAME = 1;
    public static final int SORT_BY_ID = 2;
    public static final int SORT_ORDER_ASCENDING = 4;
    public static final int SORT_ORDER_DESCENDING = 8;
    public static final int DEFAULT = SORT_BY_ID | SORT_ORDER_DESCENDING;

    private final int sortBy;
    private final String pinnedId;

    public ProjectComparator() {
        this(DEFAULT);
    }

    public ProjectComparator(int sortBy) {
        this(sortBy, null);
    }

    public ProjectComparator(int sortBy, String pinnedId) {
        this.sortBy = sortBy;
        this.pinnedId = pinnedId;
    }

    @Override
    public int compare(HashMap<String, Object> first, HashMap<String, Object> second) {
        String firstId = MapValueUtils.c(first, "sc_id");
        String secondId = MapValueUtils.c(second, "sc_id");
        boolean firstPinned = Objects.equals(pinnedId, firstId);
        boolean secondPinned = Objects.equals(pinnedId, secondId);
        if (firstPinned || secondPinned) {
            return Boolean.compare(secondPinned, firstPinned);
        }

        boolean ascending = (sortBy & SORT_ORDER_ASCENDING) != 0;
        if ((sortBy & SORT_BY_ID) != 0) {
            return compareIds(firstId, secondId, ascending);
        }
        if ((sortBy & SORT_BY_NAME) != 0) {
            String firstName = MapValueUtils.c(first, "my_ws_name");
            String secondName = MapValueUtils.c(second, "my_ws_name");
            return ascending ? firstName.compareTo(secondName) : secondName.compareTo(firstName);
        }
        return compareIds(firstId, secondId, false);
    }

    private static int compareIds(String first, String second, boolean ascending) {
        Long firstNumber = readNumericId(first);
        Long secondNumber = readNumericId(second);
        if (firstNumber != null && secondNumber != null) {
            return ascending ? Long.compare(firstNumber, secondNumber) : Long.compare(secondNumber, firstNumber);
        }
        // Unknown ID formats should not abort loading the entire list or mix with numeric IDs.
        if (firstNumber != null) return -1;
        if (secondNumber != null) return 1;
        return ascending ? first.compareTo(second) : second.compareTo(first);
    }

    private static Long readNumericId(String id) {
        try {
            return Long.parseLong(id);
        } catch (NumberFormatException ignored) {
            return null;
        }
    }
}
