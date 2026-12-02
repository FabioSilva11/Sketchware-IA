package com.besome.sketch.editor.view;

import android.view.Gravity;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.besome.sketch.beans.LayoutBean;
import com.besome.sketch.beans.ViewBean;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import mod.agus.jcoderz.beans.ViewBeans;

/**
 * Positioning rules of children of RelativeLayout and ConstraintLayout, stored in
 * {@link ViewBean#parentAttributes} (ids without "@id/", "parent" for the parent). The visual editor,
 * the property panel and the AI generator all change positions through these rules.
 */
public final class LayoutRelations {

    public enum Side {TOP, BOTTOM, START, END}

    /** One drawn connection: {@code side} of the view is attached to {@code targetSide} of {@code target}. */
    public static final class Connection {
        public final Side side;
        /** "parent" or a sibling id. */
        public final String target;
        /** Null for centring rules (to the middle of the parent). */
        @Nullable
        public final Side targetSide;
        public final String attribute;

        Connection(Side side, String target, @Nullable Side targetSide, String attribute) {
            this.side = side;
            this.target = target;
            this.targetSide = targetSide;
            this.attribute = attribute;
        }
    }

    public static final String PARENT = "parent";
    private static final String R = "android:layout_";
    private static final String C = "app:layout_constraint";

    private LayoutRelations() {
    }

    public static boolean isRelative(int parentType) {
        return parentType == ViewBean.VIEW_TYPE_LAYOUT_RELATIVE;
    }

    public static boolean isConstraint(int parentType) {
        return parentType == ViewBeans.VIEW_TYPE_LAYOUT_CONSTRAINTLAYOUT;
    }

    public static boolean isFrame(int parentType) {
        return parentType == ViewBeans.VIEW_TYPE_LAYOUT_FRAMELAYOUT;
    }

    public static boolean supports(@Nullable ViewBean bean) {
        return bean != null && bean.id != null && !bean.id.startsWith("_")
                && (isRelative(bean.parentType) || isConstraint(bean.parentType));
    }

    public static boolean supportsResize(@Nullable ViewBean bean) {
        return bean != null && bean.id != null && !bean.id.startsWith("_")
                && (isRelative(bean.parentType) || isConstraint(bean.parentType) || isFrame(bean.parentType));
    }

    private static boolean isHorizontal(Side side) {
        return side == Side.START || side == Side.END;
    }

    /** Attributes that position {@code side}; any of them present means the side is connected. */
    private static String[] sideAttributes(boolean constraint, Side side) {
        if (constraint) {
            return switch (side) {
                case TOP -> new String[]{C + "Top_toTopOf", C + "Top_toBottomOf", C + "Baseline_toBaselineOf"};
                case BOTTOM -> new String[]{C + "Bottom_toTopOf", C + "Bottom_toBottomOf"};
                case START -> new String[]{C + "Start_toStartOf", C + "Start_toEndOf", C + "Left_toLeftOf", C + "Left_toRightOf"};
                case END -> new String[]{C + "End_toStartOf", C + "End_toEndOf", C + "Right_toLeftOf", C + "Right_toRightOf"};
            };
        }
        return switch (side) {
            case TOP -> new String[]{R + "alignParentTop", R + "below", R + "alignTop", R + "centerVertical",
                    R + "centerInParent", R + "alignBaseline"};
            case BOTTOM -> new String[]{R + "alignParentBottom", R + "above", R + "alignBottom", R + "centerVertical",
                    R + "centerInParent"};
            case START -> new String[]{R + "alignParentStart", R + "alignParentLeft", R + "toEndOf", R + "toRightOf",
                    R + "alignStart", R + "alignLeft", R + "centerHorizontal", R + "centerInParent"};
            case END -> new String[]{R + "alignParentEnd", R + "alignParentRight", R + "toStartOf", R + "toLeftOf",
                    R + "alignEnd", R + "alignRight", R + "centerHorizontal", R + "centerInParent"};
        };
    }

    public static boolean hasSide(@NonNull ViewBean bean, @NonNull Side side) {
        boolean constraint = isConstraint(bean.parentType);
        for (String attribute : sideAttributes(constraint, side)) {
            String value = bean.parentAttributes.get(attribute);
            if (value == null) continue;
            if (constraint || !value.equals("false")) return true;
        }
        return false;
    }

    public static void clearSide(@NonNull ViewBean bean, @NonNull Side side) {
        boolean constraint = isConstraint(bean.parentType);
        boolean centeredInParent = !constraint && "true".equals(bean.parentAttributes.get(R + "centerInParent"));
        for (String attribute : sideAttributes(constraint, side)) {
            bean.parentAttributes.remove(attribute);
        }
        if (centeredInParent) {
            // centerInParent covered both axes; keep the centring of the other one.
            bean.parentAttributes.put(isHorizontal(side) ? R + "centerVertical" : R + "centerHorizontal", "true");
        }
        if (constraint) {
            bean.parentAttributes.remove(isHorizontal(side) ? C + "Horizontal_bias" : C + "Vertical_bias");
        }
    }

    /** Removes every position rule and the margins that went with them. */
    public static void clearAll(@NonNull ViewBean bean) {
        for (Side side : Side.values()) {
            disconnect(bean, side);
        }
        bean.parentAttributes.remove(R + "centerInParent");
        bean.parentAttributes.remove(R + "centerHorizontal");
        bean.parentAttributes.remove(R + "centerVertical");
    }

    /**
     * Attaches {@code side} of {@code bean} to {@code targetSide} of {@code target} ("parent" or a
     * sibling id). Returns false when the combination makes no sense (e.g. a top edge to a start edge).
     */
    public static boolean connect(@NonNull ViewBean bean, @NonNull Side side, @NonNull String target, @NonNull Side targetSide) {
        if (isHorizontal(side) != isHorizontal(targetSide)) return false;
        boolean constraint = isConstraint(bean.parentType);
        boolean parent = PARENT.equals(target);
        String attribute;
        String value;
        if (constraint) {
            String from = switch (side) {
                case TOP -> "Top";
                case BOTTOM -> "Bottom";
                case START -> "Start";
                case END -> "End";
            };
            String to = switch (targetSide) {
                case TOP -> "Top";
                case BOTTOM -> "Bottom";
                case START -> "Start";
                case END -> "End";
            };
            attribute = C + from + "_to" + to + "Of";
            value = target;
        } else if (parent) {
            if (side != targetSide) return false;
            attribute = switch (side) {
                case TOP -> R + "alignParentTop";
                case BOTTOM -> R + "alignParentBottom";
                case START -> R + "alignParentStart";
                case END -> R + "alignParentEnd";
            };
            value = "true";
        } else {
            attribute = switch (side) {
                case TOP -> targetSide == Side.BOTTOM ? R + "below" : R + "alignTop";
                case BOTTOM -> targetSide == Side.TOP ? R + "above" : R + "alignBottom";
                case START -> targetSide == Side.END ? R + "toEndOf" : R + "alignStart";
                case END -> targetSide == Side.START ? R + "toStartOf" : R + "alignEnd";
            };
            value = target;
        }
        clearSide(bean, side);
        if (!constraint) {
            // In a RelativeLayout two anchors on one axis (e.g. alignParentTop and alignParentBottom)
            // stretch the view between them. A connection made on the canvas must not resize the
            // widget, so it replaces the anchor of the opposite side.
            clearSide(bean, opposite(side));
        }
        bean.parentAttributes.put(attribute, value);
        return true;
    }

    /**
     * Connects a side as the canvas does, like Android Studio: the widget stays where it is because
     * the margin of the connected side becomes its current distance to the target edge. In a
     * RelativeLayout the anchor of the opposite side is replaced, and its margin goes with it.
     */
    public static boolean connect(@NonNull ViewBean bean, @NonNull Side side, @NonNull String target,
                                  @NonNull Side targetSide, int distanceDp) {
        boolean constraint = isConstraint(bean.parentType);
        if (!constraint && PARENT.equals(target) && side == targetSide && isParentAnchored(bean, opposite(side))) {
            // Both edges of the parent on one axis, as in Android Studio: the widget is centred
            // between them and keeps its size (centerHorizontal/centerVertical in a RelativeLayout).
            center(bean, isHorizontal(side));
            return true;
        }
        if (!connect(bean, side, target, targetSide)) return false;
        setMargin(bean, side, distanceDp);
        if (!constraint) setMargin(bean, opposite(side), 0);
        return true;
    }

    /** Whether {@code side} is held by an align-to-parent rule (alignParentTop, alignParentEnd, ...). */
    public static boolean isParentAnchored(@NonNull ViewBean bean, @NonNull Side side) {
        String[] attributes = switch (side) {
            case TOP -> new String[]{R + "alignParentTop"};
            case BOTTOM -> new String[]{R + "alignParentBottom"};
            case START -> new String[]{R + "alignParentStart", R + "alignParentLeft"};
            case END -> new String[]{R + "alignParentEnd", R + "alignParentRight"};
        };
        for (String attribute : attributes) {
            if ("true".equals(bean.parentAttributes.get(attribute))) return true;
        }
        return false;
    }

    /**
     * Whether connecting {@code side} of a RelativeLayout child to {@code target} would have to
     * release the anchor of the opposite side: two anchors on one axis stretch the widget in a
     * RelativeLayout, unless both are parent edges (then it's centred instead).
     */
    public static boolean replacesOppositeAnchor(@NonNull ViewBean bean, @NonNull Side side, @NonNull String target,
                                                 @NonNull Side targetSide) {
        if (isConstraint(bean.parentType)) return false;
        Side other = opposite(side);
        if (!hasSide(bean, other)) return false;
        String centre = isHorizontal(side) ? R + "centerHorizontal" : R + "centerVertical";
        if ("true".equals(bean.parentAttributes.get(centre)) || "true".equals(bean.parentAttributes.get(R + "centerInParent"))) {
            return false;
        }
        return !(PARENT.equals(target) && side == targetSide && isParentAnchored(bean, other));
    }

    /** Removes what a side is attached to, with the margin that belonged to that attachment. */
    public static void disconnect(@NonNull ViewBean bean, @NonNull Side side) {
        clearSide(bean, side);
        setMargin(bean, side, 0);
    }

    public static Side opposite(Side side) {
        return switch (side) {
            case TOP -> Side.BOTTOM;
            case BOTTOM -> Side.TOP;
            case START -> Side.END;
            case END -> Side.START;
        };
    }

    /** Centres the view in its parent on one axis. */
    public static void center(@NonNull ViewBean bean, boolean horizontal) {
        if (isConstraint(bean.parentType)) {
            Side first = horizontal ? Side.START : Side.TOP;
            Side second = horizontal ? Side.END : Side.BOTTOM;
            connect(bean, first, PARENT, first);
            connect(bean, second, PARENT, second);
            bean.parentAttributes.remove(horizontal ? C + "Horizontal_bias" : C + "Vertical_bias");
            if (horizontal) {
                bean.layout.marginLeft = 0;
                bean.layout.marginRight = 0;
            } else {
                bean.layout.marginTop = 0;
                bean.layout.marginBottom = 0;
            }
        } else {
            clearSide(bean, horizontal ? Side.START : Side.TOP);
            clearSide(bean, horizontal ? Side.END : Side.BOTTOM);
            bean.parentAttributes.put(horizontal ? R + "centerHorizontal" : R + "centerVertical", "true");
            // RelativeLayout ignores margins when centring; leftovers would only clutter the XML.
            if (horizontal) {
                bean.layout.marginLeft = 0;
                bean.layout.marginRight = 0;
            } else {
                bean.layout.marginTop = 0;
                bean.layout.marginBottom = 0;
            }
        }
    }

    /** Pins the view at a position (dp) from the parent's top-start corner. */
    public static void placeAt(@NonNull ViewBean bean, int leftDp, int topDp) {
        placeAt(bean, leftDp, topDp, 0, 0, 0, 0);
    }

    /**
     * Pins a dropped view at {@code (leftDp, topDp)}. In a RelativeLayout (when parent dimensions
     * are known), matches Android Studio's {@code RelativeDropHandler}: anchors each axis to the
     * nearest parent edge (start vs end, top vs bottom) based on the widget's center.
     */
    public static void placeAt(@NonNull ViewBean bean, int leftDp, int topDp,
                               int widgetWidthDp, int widgetHeightDp,
                               int parentWidthDp, int parentHeightDp) {
        clearAll(bean);
        boolean relative = isRelative(bean.parentType);
        if (relative && parentWidthDp > 0 && widgetWidthDp >= 0
                && leftDp + widgetWidthDp / 2f > parentWidthDp / 2f) {
            connect(bean, Side.END, PARENT, Side.END);
            bean.layout.marginRight = Math.max(0, parentWidthDp - (leftDp + widgetWidthDp));
            bean.layout.marginLeft = 0;
        } else {
            connect(bean, Side.START, PARENT, Side.START);
            bean.layout.marginLeft = Math.max(0, leftDp);
            bean.layout.marginRight = 0;
        }
        if (relative && parentHeightDp > 0 && widgetHeightDp >= 0
                && topDp + widgetHeightDp / 2f > parentHeightDp / 2f) {
            connect(bean, Side.BOTTOM, PARENT, Side.BOTTOM);
            bean.layout.marginBottom = Math.max(0, parentHeightDp - (topDp + widgetHeightDp));
            bean.layout.marginTop = 0;
        } else {
            connect(bean, Side.TOP, PARENT, Side.TOP);
            bean.layout.marginTop = Math.max(0, topDp);
            bean.layout.marginBottom = 0;
        }
    }

    /**
     * Places a FrameLayout child using its 9-zone {@code layout_gravity} and edge margins on the
     * anchored sides (clearing margins on free/centered sides so it centers and doesn't shift).
     */
    public static void placeInFrame(@NonNull ViewBean bean, int gravity,
                                    int marginLeftDp, int marginTopDp,
                                    int marginRightDp, int marginBottomDp) {
        bean.parentAttributes.clear();
        bean.layout.layoutGravity = gravity == (Gravity.LEFT | Gravity.TOP) ? LayoutBean.GRAVITY_NONE : gravity;
        int resolved = gravity == LayoutBean.GRAVITY_NONE ? (Gravity.LEFT | Gravity.TOP) : gravity;
        int h = resolved & Gravity.HORIZONTAL_GRAVITY_MASK;
        int v = resolved & Gravity.VERTICAL_GRAVITY_MASK;
        bean.layout.marginLeft = h == Gravity.RIGHT || h == Gravity.CENTER_HORIZONTAL ? 0 : Math.max(0, marginLeftDp);
        bean.layout.marginRight = h == Gravity.RIGHT ? Math.max(0, marginRightDp) : 0;
        bean.layout.marginTop = v == Gravity.BOTTOM || v == Gravity.CENTER_VERTICAL ? 0 : Math.max(0, marginTopDp);
        bean.layout.marginBottom = v == Gravity.BOTTOM ? Math.max(0, marginBottomDp) : 0;
    }

    /** Minimum size (dp) when resizing a widget directly on the canvas. */
    public static final int MIN_RESIZE_DP = 12;

    /**
     * Updates {@code width}/{@code height} (in dp) after a canvas resize drag, and adjusts the margin
     * of an anchored leading/trailing edge (matching Android Studio's {@code RelativeResizeTarget}
     * and {@code FrameResizeTarget}) so the opposite edge stays in place.
     */
    public static void resizeBy(@NonNull ViewBean bean,
                                int oldWidthDp, int oldHeightDp,
                                int newWidthDp, int newHeightDp,
                                boolean resizeLeft, boolean resizeTop,
                                boolean resizeWidth, boolean resizeHeight) {
        if (resizeWidth) {
            bean.layout.width = resizeAxis(bean, true, oldWidthDp, newWidthDp, resizeLeft);
        }
        if (resizeHeight) {
            bean.layout.height = resizeAxis(bean, false, oldHeightDp, newHeightDp, resizeTop);
        }
    }

    private static int resizeAxis(ViewBean bean, boolean horizontal, int oldSizeDp, int newSizeDp, boolean resizeLeading) {
        int clamped = Math.max(MIN_RESIZE_DP, newSizeDp);
        int delta = clamped - Math.max(0, oldSizeDp);
        if (delta == 0) return clamped;
        if (isFrame(bean.parentType)) {
            int resolved = bean.layout.layoutGravity == LayoutBean.GRAVITY_NONE
                    ? (Gravity.LEFT | Gravity.TOP)
                    : bean.layout.layoutGravity;
            int axisGravity = resolved & (horizontal ? Gravity.HORIZONTAL_GRAVITY_MASK : Gravity.VERTICAL_GRAVITY_MASK);
            boolean anchoredLeading = horizontal ? (axisGravity != Gravity.RIGHT && axisGravity != Gravity.CENTER_HORIZONTAL)
                    : (axisGravity != Gravity.BOTTOM && axisGravity != Gravity.CENTER_VERTICAL);
            boolean anchoredTrailing = horizontal ? (axisGravity == Gravity.RIGHT) : (axisGravity == Gravity.BOTTOM);
            Side marginSide = null;
            if (resizeLeading && anchoredLeading) {
                marginSide = horizontal ? Side.START : Side.TOP;
            } else if (!resizeLeading && anchoredTrailing) {
                marginSide = horizontal ? Side.END : Side.BOTTOM;
            }
            if (marginSide != null) {
                int currentMargin = getMargin(bean, marginSide);
                int maxGrow = currentMargin;
                if (delta > maxGrow) {
                    clamped = Math.max(MIN_RESIZE_DP, Math.max(0, oldSizeDp) + maxGrow);
                    delta = clamped - Math.max(0, oldSizeDp);
                }
                setMargin(bean, marginSide, currentMargin - delta);
            }
            return clamped;
        }
        Side first = horizontal ? Side.START : Side.TOP;
        Side second = horizontal ? Side.END : Side.BOTTOM;
        boolean hasFirst = hasSide(bean, first);
        boolean hasSecond = hasSide(bean, second);
        if (hasFirst != hasSecond) {
            Side anchoredSide = resizeLeading && hasFirst ? first : (!resizeLeading && hasSecond ? second : null);
            if (anchoredSide != null) {
                int currentMargin = getMargin(bean, anchoredSide);
                if (delta > currentMargin) {
                    clamped = Math.max(MIN_RESIZE_DP, Math.max(0, oldSizeDp) + currentMargin);
                    delta = clamped - Math.max(0, oldSizeDp);
                }
                setMargin(bean, anchoredSide, currentMargin - delta);
            }
        }
        return clamped;
    }

    /**
     * Moves the view by a distance (dp) while keeping its relations: margins of the connected sides
     * change, or the bias when both sides of a ConstraintLayout child are connected.
     *
     * @param freeSpaceXDp horizontal room left for the view between its two anchors (for the bias)
     * @param freeSpaceYDp vertical room left between its two anchors
     */
    public static void moveBy(@NonNull ViewBean bean, int dxDp, int dyDp, int leftDp, int topDp,
                              int freeSpaceXDp, int freeSpaceYDp) {
        moveAxis(bean, true, dxDp, leftDp, freeSpaceXDp);
        moveAxis(bean, false, dyDp, topDp, freeSpaceYDp);
    }

    private static void moveAxis(ViewBean bean, boolean horizontal, int delta, int absoluteDp, int freeSpaceDp) {
        if (delta == 0) return;
        Side first = horizontal ? Side.START : Side.TOP;
        Side second = horizontal ? Side.END : Side.BOTTOM;
        boolean constraint = isConstraint(bean.parentType);
        if (!constraint && "true".equals(bean.parentAttributes.get(R + "centerInParent"))) {
            // Split centerInParent into independent axes (matching RelativeDropHandler.preProcessAttribute).
            bean.parentAttributes.remove(R + "centerInParent");
            bean.parentAttributes.put(R + "centerHorizontal", "true");
            bean.parentAttributes.put(R + "centerVertical", "true");
        }
        boolean hasFirst = hasSide(bean, first);
        boolean hasSecond = hasSide(bean, second);
        boolean centred = !constraint && "true".equals(bean.parentAttributes.get(horizontal ? R + "centerHorizontal" : R + "centerVertical"));
        if (constraint && hasFirst && hasSecond) {
            String biasKey = horizontal ? C + "Horizontal_bias" : C + "Vertical_bias";
            float bias = 0.5f;
            try {
                String current = bean.parentAttributes.get(biasKey);
                if (current != null) bias = Float.parseFloat(current);
            } catch (NumberFormatException ignored) {
            }
            if (freeSpaceDp > 0) {
                bias = Math.max(0f, Math.min(1f, bias + (float) delta / freeSpaceDp));
            }
            bean.parentAttributes.put(biasKey, String.valueOf(Math.round(bias * 100) / 100f));
            return;
        }
        if (centred || (!hasFirst && !hasSecond)) {
            // Not positioned on this axis yet (or centred): pin it to the parent's start/top edge.
            if (centred) {
                bean.parentAttributes.remove(horizontal ? R + "centerHorizontal" : R + "centerVertical");
            }
            connect(bean, first, PARENT, first);
            setMargin(bean, first, absoluteDp + delta);
            return;
        }
        if (hasFirst) {
            setMargin(bean, first, getMargin(bean, first) + delta);
        } else {
            setMargin(bean, second, getMargin(bean, second) - delta);
        }
        if (!constraint && hasFirst != hasSecond) {
            // RelativeLayout still subtracts the margin of the free side when it measures the child:
            // a leftover there squeezes the widget as it moves towards that side.
            setMargin(bean, hasFirst ? second : first, 0);
        }
    }

    private static int getMargin(ViewBean bean, Side side) {
        return switch (side) {
            case TOP -> bean.layout.marginTop;
            case BOTTOM -> bean.layout.marginBottom;
            case START -> bean.layout.marginLeft;
            case END -> bean.layout.marginRight;
        };
    }

    private static void setMargin(ViewBean bean, Side side, int value) {
        int margin = Math.max(0, value);
        switch (side) {
            case TOP -> bean.layout.marginTop = margin;
            case BOTTOM -> bean.layout.marginBottom = margin;
            case START -> bean.layout.marginLeft = margin;
            case END -> bean.layout.marginRight = margin;
        }
    }

    /** Every connection of the view, for drawing. */
    @NonNull
    public static List<Connection> connections(@NonNull ViewBean bean) {
        List<Connection> result = new ArrayList<>();
        Map<String, String> attributes = bean.parentAttributes;
        if (isConstraint(bean.parentType)) {
            for (Map.Entry<String, String> entry : attributes.entrySet()) {
                String key = entry.getKey();
                if (!key.startsWith(C) || !key.endsWith("Of") || entry.getValue() == null) continue;
                String body = key.substring(C.length(), key.length() - 2);
                int separator = body.indexOf("_to");
                if (separator < 0) continue;
                Side side = sideOf(body.substring(0, separator));
                Side targetSide = sideOf(body.substring(separator + 3));
                if (side != null && targetSide != null) {
                    result.add(new Connection(side, entry.getValue(), targetSide, key));
                }
            }
            return result;
        }
        for (Map.Entry<String, String> entry : attributes.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (value == null || "false".equals(value)) continue;
            switch (key.substring(key.indexOf(':') + 1)) {
                case "layout_alignParentTop" -> result.add(new Connection(Side.TOP, PARENT, Side.TOP, key));
                case "layout_alignParentBottom" -> result.add(new Connection(Side.BOTTOM, PARENT, Side.BOTTOM, key));
                case "layout_alignParentStart", "layout_alignParentLeft" -> result.add(new Connection(Side.START, PARENT, Side.START, key));
                case "layout_alignParentEnd", "layout_alignParentRight" -> result.add(new Connection(Side.END, PARENT, Side.END, key));
                case "layout_below" -> result.add(new Connection(Side.TOP, value, Side.BOTTOM, key));
                case "layout_alignTop" -> result.add(new Connection(Side.TOP, value, Side.TOP, key));
                case "layout_above" -> result.add(new Connection(Side.BOTTOM, value, Side.TOP, key));
                case "layout_alignBottom" -> result.add(new Connection(Side.BOTTOM, value, Side.BOTTOM, key));
                case "layout_toEndOf", "layout_toRightOf" -> result.add(new Connection(Side.START, value, Side.END, key));
                case "layout_alignStart", "layout_alignLeft" -> result.add(new Connection(Side.START, value, Side.START, key));
                case "layout_toStartOf", "layout_toLeftOf" -> result.add(new Connection(Side.END, value, Side.START, key));
                case "layout_alignEnd", "layout_alignRight" -> result.add(new Connection(Side.END, value, Side.END, key));
                case "layout_centerHorizontal" -> {
                    result.add(new Connection(Side.START, PARENT, null, key));
                    result.add(new Connection(Side.END, PARENT, null, key));
                }
                case "layout_centerVertical" -> {
                    result.add(new Connection(Side.TOP, PARENT, null, key));
                    result.add(new Connection(Side.BOTTOM, PARENT, null, key));
                }
                case "layout_centerInParent" -> {
                    for (Side side : Side.values()) result.add(new Connection(side, PARENT, null, key));
                }
                default -> {
                }
            }
        }
        return result;
    }

    @Nullable
    private static Side sideOf(String name) {
        return switch (name) {
            case "Top", "Baseline" -> Side.TOP;
            case "Bottom" -> Side.BOTTOM;
            case "Start", "Left" -> Side.START;
            case "End", "Right" -> Side.END;
            default -> null;
        };
    }

    private static final List<String> HORIZONTAL_REFERENCES = java.util.Arrays.asList(
            R + "toEndOf", R + "toRightOf", R + "toStartOf", R + "toLeftOf",
            R + "alignStart", R + "alignLeft", R + "alignEnd", R + "alignRight");
    private static final List<String> VERTICAL_REFERENCES = java.util.Arrays.asList(
            R + "below", R + "above", R + "alignTop", R + "alignBottom", R + "alignBaseline");

    /**
     * Whether the RelativeLayout rules of these siblings form a cycle on either axis, which makes
     * RelativeLayout throw "Circular dependencies cannot exist in RelativeLayout" at runtime.
     */
    public static boolean hasRelativeCycle(@NonNull List<ViewBean> siblings) {
        return hasCycle(siblings, HORIZONTAL_REFERENCES) || hasCycle(siblings, VERTICAL_REFERENCES);
    }

    private static boolean hasCycle(List<ViewBean> siblings, List<String> references) {
        Map<String, List<String>> edges = new HashMap<>();
        for (ViewBean bean : siblings) {
            List<String> targets = new ArrayList<>();
            for (String attribute : references) {
                String target = bean.parentAttributes.get(attribute);
                if (target != null && !target.equals(PARENT)) targets.add(target);
            }
            edges.put(bean.id, targets);
        }
        Map<String, Integer> state = new HashMap<>();
        for (String id : edges.keySet()) {
            if (visit(id, edges, state)) return true;
        }
        return false;
    }

    /** Depth-first search; state 1 = on the current path, 2 = finished. */
    private static boolean visit(String id, Map<String, List<String>> edges, Map<String, Integer> state) {
        Integer current = state.get(id);
        if (current != null) return current == 1;
        state.put(id, 1);
        List<String> targets = edges.get(id);
        if (targets != null) {
            for (String target : targets) {
                if (edges.containsKey(target) && visit(target, edges, state)) return true;
            }
        }
        state.put(id, 2);
        return false;
    }

    /** "@id/name", "@+id/name" or "name" → "name"; "parent" stays as it is. */
    @NonNull
    public static String referenceId(@NonNull String value) {
        String trimmed = value.trim();
        return trimmed.startsWith("@") && trimmed.contains("/") ? trimmed.substring(trimmed.indexOf('/') + 1) : trimmed;
    }

    /**
     * The RelativeLayout rules that point at a sibling and lie on a circular dependency, as
     * {@code "<id> <attribute>"}. {@code rulesById} maps every sibling id to its rules
     * ("android:layout_below" → "other_id"). RelativeLayout throws "Circular dependencies cannot exist
     * in RelativeLayout" for these, so the editor lays the widgets out without them.
     */
    @NonNull
    public static java.util.Set<String> cyclicRules(@NonNull Map<String, Map<String, String>> rulesById) {
        java.util.Set<String> result = new java.util.HashSet<>();
        for (List<String> references : java.util.Arrays.asList(HORIZONTAL_REFERENCES, VERTICAL_REFERENCES)) {
            Map<String, List<String>> edges = new HashMap<>();
            for (Map.Entry<String, Map<String, String>> sibling : rulesById.entrySet()) {
                List<String> targets = new ArrayList<>();
                for (String attribute : references) {
                    String target = sibling.getValue().get(attribute);
                    if (target != null) {
                        target = referenceId(target);
                        if (rulesById.containsKey(target)) targets.add(target);
                    }
                }
                edges.put(sibling.getKey(), targets);
            }
            for (Map.Entry<String, Map<String, String>> sibling : rulesById.entrySet()) {
                String id = sibling.getKey();
                for (String attribute : references) {
                    String target = sibling.getValue().get(attribute);
                    if (target == null) continue;
                    target = referenceId(target);
                    if (rulesById.containsKey(target) && reaches(target, id, edges, new java.util.HashSet<>())) {
                        result.add(id + " " + attribute);
                    }
                }
            }
        }
        return result;
    }

    private static boolean reaches(String from, String to, Map<String, List<String>> edges, java.util.Set<String> seen) {
        if (from.equals(to)) return true;
        if (!seen.add(from)) return false;
        List<String> targets = edges.get(from);
        if (targets == null) return false;
        for (String next : targets) {
            if (reaches(next, to, edges, seen)) return true;
        }
        return false;
    }

    /** {@link #cyclicRules} for beans, using their {@link ViewBean#parentAttributes}. */
    @NonNull
    public static java.util.Set<String> cyclicRules(@NonNull List<ViewBean> siblings) {
        Map<String, Map<String, String>> rules = new HashMap<>();
        for (ViewBean sibling : siblings) {
            rules.put(sibling.id, sibling.parentAttributes);
        }
        return cyclicRules(rules);
    }

    /** Copy of the rules, used to restore them when a change is rejected. */
    @NonNull
    public static HashMap<String, String> snapshot(@NonNull ViewBean bean) {
        return new HashMap<>(bean.parentAttributes);
    }
}
