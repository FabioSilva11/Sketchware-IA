package com.besome.sketch.editor.view;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.view.Gravity;

import com.besome.sketch.beans.LayoutBean;
import com.besome.sketch.beans.ViewBean;

import org.junit.Test;

import mod.agus.jcoderz.beans.ViewBeans;

public class LayoutRelationsTest {

    private static ViewBean relativeChild(String id) {
        ViewBean bean = new ViewBean(id, ViewBean.VIEW_TYPE_WIDGET_BUTTON);
        bean.parentType = ViewBean.VIEW_TYPE_LAYOUT_RELATIVE;
        return bean;
    }

    private static ViewBean frameChild(String id) {
        ViewBean bean = new ViewBean(id, ViewBean.VIEW_TYPE_WIDGET_BUTTON);
        bean.parentType = ViewBeans.VIEW_TYPE_LAYOUT_FRAMELAYOUT;
        return bean;
    }

    @Test
    public void placeAtAnchorsToNearestParentEdgesInRelativeLayout() {
        ViewBean topLeft = relativeChild("button1");
        LayoutRelations.placeAt(topLeft, 20, 30, 80, 40, 360, 640);
        assertEquals("true", topLeft.parentAttributes.get("android:layout_alignParentStart"));
        assertEquals("true", topLeft.parentAttributes.get("android:layout_alignParentTop"));
        assertNull(topLeft.parentAttributes.get("android:layout_alignParentEnd"));
        assertNull(topLeft.parentAttributes.get("android:layout_alignParentBottom"));
        assertEquals(20, topLeft.layout.marginLeft);
        assertEquals(30, topLeft.layout.marginTop);

        ViewBean bottomRight = relativeChild("button2");
        LayoutRelations.placeAt(bottomRight, 240, 560, 80, 40, 360, 640);
        assertEquals("true", bottomRight.parentAttributes.get("android:layout_alignParentEnd"));
        assertEquals("true", bottomRight.parentAttributes.get("android:layout_alignParentBottom"));
        assertNull(bottomRight.parentAttributes.get("android:layout_alignParentStart"));
        assertNull(bottomRight.parentAttributes.get("android:layout_alignParentTop"));
        assertEquals(40, bottomRight.layout.marginRight);
        assertEquals(40, bottomRight.layout.marginBottom);
    }

    @Test
    public void moveBySplitsCenterInParentByAxis() {
        ViewBean bean = relativeChild("button1");
        bean.parentAttributes.put("android:layout_centerInParent", "true");

        LayoutRelations.moveBy(bean, 16, 0, 140, 300, 280, 600);

        assertNull(bean.parentAttributes.get("android:layout_centerInParent"));
        assertEquals("true", bean.parentAttributes.get("android:layout_centerVertical"));
        assertNull(bean.parentAttributes.get("android:layout_centerHorizontal"));
        assertEquals("true", bean.parentAttributes.get("android:layout_alignParentStart"));
        assertEquals(156, bean.layout.marginLeft);
    }

    @Test
    public void placeInFrameSetsGravityAndClearsCenteredMargins() {
        ViewBean bean = frameChild("button1");
        bean.layout.marginLeft = 24;
        bean.layout.marginTop = 18;
        bean.layout.marginRight = 12;
        bean.layout.marginBottom = 10;

        LayoutRelations.placeInFrame(bean, Gravity.CENTER, 50, 60, 50, 60);
        assertEquals(Gravity.CENTER, bean.layout.layoutGravity);
        assertEquals(0, bean.layout.marginLeft);
        assertEquals(0, bean.layout.marginTop);
        assertEquals(0, bean.layout.marginRight);
        assertEquals(0, bean.layout.marginBottom);

        LayoutRelations.placeInFrame(bean, Gravity.RIGHT | Gravity.BOTTOM, 100, 200, 16, 24);
        assertEquals(Gravity.RIGHT | Gravity.BOTTOM, bean.layout.layoutGravity);
        assertEquals(0, bean.layout.marginLeft);
        assertEquals(0, bean.layout.marginTop);
        assertEquals(16, bean.layout.marginRight);
        assertEquals(24, bean.layout.marginBottom);

        LayoutRelations.placeInFrame(bean, Gravity.LEFT | Gravity.TOP, 14, 22, 99, 88);
        assertEquals(LayoutBean.GRAVITY_NONE, bean.layout.layoutGravity);
        assertEquals(14, bean.layout.marginLeft);
        assertEquals(22, bean.layout.marginTop);
        assertEquals(0, bean.layout.marginRight);
        assertEquals(0, bean.layout.marginBottom);
    }

    @Test
    public void resizeByAdjustsAnchoredMarginsAndEnforcesMinimum() {
        ViewBean rel = relativeChild("button1");
        LayoutRelations.placeAt(rel, 30, 40, 100, 50, 360, 640);

        // Pulling left edge 10dp further left grows width by 10dp and reduces marginLeft by 10dp.
        LayoutRelations.resizeBy(rel, 100, 50, 110, 50, true, false, true, false);
        assertEquals(110, rel.layout.width);
        assertEquals(20, rel.layout.marginLeft);

        // Pulling left edge beyond remaining marginLeft (20dp) clamps width growth at 130dp and marginLeft at 0.
        LayoutRelations.resizeBy(rel, 110, 50, 200, 50, true, false, true, false);
        assertEquals(130, rel.layout.width);
        assertEquals(0, rel.layout.marginLeft);

        // Shrinking below minimum clamps to MIN_RESIZE_DP.
        LayoutRelations.resizeBy(rel, 130, 50, 2, 3, false, false, true, true);
        assertEquals(LayoutRelations.MIN_RESIZE_DP, rel.layout.width);
        assertEquals(LayoutRelations.MIN_RESIZE_DP, rel.layout.height);

        // FrameLayout child supports resize and preserves right-edge pinning when anchored right.
        ViewBean frame = frameChild("button2");
        assertTrue(LayoutRelations.supportsResize(frame));
        assertFalse(LayoutRelations.supports(frame));
        LayoutRelations.placeInFrame(frame, Gravity.RIGHT | Gravity.TOP, 0, 20, 40, 0);
        LayoutRelations.resizeBy(frame, 100, 40, 115, 60, false, false, true, true);
        assertEquals(115, frame.layout.width);
        assertEquals(60, frame.layout.height);
        assertEquals(25, frame.layout.marginRight);
        assertEquals(20, frame.layout.marginTop);
    }
}
