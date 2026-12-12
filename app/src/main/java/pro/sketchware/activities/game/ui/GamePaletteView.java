package pro.sketchware.activities.game.ui;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.Context;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.besome.sketch.editor.view.palette.IconBase;
import com.google.android.material.color.MaterialColors;

import java.util.ArrayList;
import java.util.List;

import pro.sketchware.R;
import pro.sketchware.activities.game.model.GameObjectBean;
import pro.sketchware.utility.SketchwareUtil;

/**
 * Compact vertical palette matching Sketchware's native PaletteWidget/widget_layout style,
 * supporting quick-tap creation and drag-and-drop onto the 2D Game Stage.
 */
public class GamePaletteView extends LinearLayout {

    record PaletteDrag(String type) {}

    public interface PaletteListener {
        void onQuickAddObject(String type);
    }

    public static class PaletteEntry {
        public final String type;
        public final String label;
        public final int iconRes;
        public final int accentColor;

        public PaletteEntry(String type, String label, @DrawableRes int iconRes, int accentColor) {
            this.type = type;
            this.label = label;
            this.iconRes = iconRes;
            this.accentColor = accentColor;
        }
    }

    /** Alternate palette contents rendered by the same native 2D item and drag code. */
    public static final class PaletteSection {
        public final String title;
        public final List<PaletteEntry> entries;

        public PaletteSection(@NonNull String title, @NonNull List<PaletteEntry> entries) {
            this.title = title;
            this.entries = List.copyOf(entries);
        }
    }

    private static final List<PaletteEntry> ALL_WORLD = List.of(
            new PaletteEntry(GameObjectBean.TYPE_SPRITE, "Sprite", R.drawable.ic_mtrl_image, 0xFF3B82F6),
            new PaletteEntry(GameObjectBean.TYPE_ANIMATED_SPRITE, "Animated", R.drawable.ic_mtrl_animation, 0xFF8B5CF6),
            new PaletteEntry(GameObjectBean.TYPE_PARALLAX_BG, "Tiled BG", R.drawable.ic_mtrl_pattern, 0xFF64748B),
            new PaletteEntry(GameObjectBean.TYPE_WORLD_TEXT, "World Text", R.drawable.ic_mtrl_article, 0xFF38BDF8),
            new PaletteEntry(GameObjectBean.TYPE_PARTICLES, "Particles", R.drawable.ic_mtrl_auto_awesome, 0xFFEC4899),
            new PaletteEntry(GameObjectBean.TYPE_LIGHT_2D, "Light 2D", R.drawable.ic_mtrl_bulb, 0xFFFACC15),
            new PaletteEntry(GameObjectBean.TYPE_CAMERA, "Camera", R.drawable.ic_mtrl_camera, 0xFFEAB308)
    );

    private static final List<PaletteEntry> ALL_GAMEPLAY = List.of(
            new PaletteEntry(GameObjectBean.TYPE_PLATFORM, "Platform", R.drawable.ic_mtrl_view_horizontal, 0xFF10B981),
            new PaletteEntry(GameObjectBean.TYPE_MOVING_PLATFORM, "Moving Plat", R.drawable.ic_mtrl_swipe_horizontal, 0xFF0EA5E9),
            new PaletteEntry(GameObjectBean.TYPE_ONEWAY_PLATFORM, "One-Way", R.drawable.ic_mtrl_swipe_up, 0xFF2DD4BF),
            new PaletteEntry(GameObjectBean.TYPE_PHYSICS_BOX, "Physics Box", R.drawable.ic_mtrl_box, 0xFFF59E0B),
            new PaletteEntry(GameObjectBean.TYPE_PHYSICS_CIRCLE, "Circle Body", R.drawable.ic_mtrl_circle, 0xFFF97316),
            new PaletteEntry(GameObjectBean.TYPE_TRIGGER, "Trigger", R.drawable.ic_mtrl_sensor, 0xFF14B8A6),
            new PaletteEntry(GameObjectBean.TYPE_GOAL, "Goal / Portal", R.drawable.ic_mtrl_next, 0xFF22C55E),
            new PaletteEntry(GameObjectBean.TYPE_CHECKPOINT, "Checkpoint", R.drawable.ic_mtrl_pin_fill, 0xFF38BDF8),
            new PaletteEntry(GameObjectBean.TYPE_DEATH_ZONE, "Death Zone", R.drawable.ic_mtrl_gpp_bad, 0xFFEF4444),
            new PaletteEntry(GameObjectBean.TYPE_HAZARD, "Hazard", R.drawable.ic_mtrl_warning, 0xFFF43F5E),
            new PaletteEntry(GameObjectBean.TYPE_COLLECTIBLE, "Collectible", R.drawable.ic_mtrl_star, 0xFFFACC15),
            new PaletteEntry(GameObjectBean.TYPE_BOUNCE_PAD, "Bounce Pad", R.drawable.ic_mtrl_arrow_up, 0xFFA855F7),
            new PaletteEntry(GameObjectBean.TYPE_SPAWNER, "Spawner", R.drawable.ic_mtrl_add_circle, 0xFF8B5CF6),
            new PaletteEntry(GameObjectBean.TYPE_PROJECTILE, "Projectile", R.drawable.ic_mtrl_arrow_right2, 0xFF06B6D4)
    );

    private static final List<PaletteEntry> ALL_HUD = List.of(
            new PaletteEntry(GameObjectBean.TYPE_HUD_PANEL, "HUD Panel", R.drawable.ic_mtrl_rectangle, 0xFF475569),
            new PaletteEntry(GameObjectBean.TYPE_HUD_TEXT, "HUD Text", R.drawable.ic_mtrl_formattext, 0xFF06B6D4),
            new PaletteEntry(GameObjectBean.TYPE_HUD_IMAGE, "HUD Image", R.drawable.ic_mtrl_preview, 0xFF60A5FA),
            new PaletteEntry(GameObjectBean.TYPE_HUD_BUTTON, "HUD Button", R.drawable.ic_mtrl_button_click, 0xFF6366F1),
            new PaletteEntry(GameObjectBean.TYPE_HUD_DPAD, "D-Pad", R.drawable.ic_mtrl_drag, 0xFF94A3B8),
            new PaletteEntry(GameObjectBean.TYPE_HUD_JOYSTICK, "Joystick", R.drawable.ic_mtrl_target, 0xFF0EA5E9),
            new PaletteEntry(GameObjectBean.TYPE_HUD_BAR, "HUD Bar", R.drawable.ic_mtrl_progress_bar, 0xFF22C55E),
            new PaletteEntry(GameObjectBean.TYPE_HUD_TOUCH_AREA, "Touch Area", R.drawable.ic_mtrl_touch, 0xFF06B6D4),
            new PaletteEntry(GameObjectBean.TYPE_HUD_DIALOG, "Dialog Box", R.drawable.ic_mtrl_chat, 0xFF3B82F6),
            new PaletteEntry(GameObjectBean.TYPE_HUD_TOGGLE, "HUD Toggle", R.drawable.ic_mtrl_switch, 0xFF10B981)
    );

    @DrawableRes
    public static int getTypeIconRes(@Nullable String type) {
        if (type != null) {
            for (PaletteEntry e : ALL_WORLD) if (type.equals(e.type)) return e.iconRes;
            for (PaletteEntry e : ALL_GAMEPLAY) if (type.equals(e.type)) return e.iconRes;
            for (PaletteEntry e : ALL_HUD) if (type.equals(e.type)) return e.iconRes;
        }
        return R.drawable.ic_mtrl_image;
    }

    public static List<PaletteEntry> getAllPaletteEntries() {
        List<PaletteEntry> all = new ArrayList<>();
        all.addAll(ALL_WORLD);
        all.addAll(ALL_GAMEPLAY);
        all.addAll(ALL_HUD);
        return all;
    }

    private final List<PaletteEntry> entries = new ArrayList<>();
    private final List<View> itemViews = new ArrayList<>();
    private PaletteListener paletteListener;
    private LinearLayout listContainer;
    private boolean paletteItemsEnabled = true;

    private int colorSurface;
    private int colorOutlineVariant;
    private int colorPrimary;

    public GamePaletteView(Context context) {
        this(context, null);
    }

    public GamePaletteView(@NonNull Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public void setPaletteListener(PaletteListener listener) {
        this.paletteListener = listener;
    }

    /** Hosts may replace the default catalog without introducing a new palette visual style. */
    public void setSections(@NonNull List<PaletteSection> sections) {
        listContainer.removeAllViews();
        entries.clear();
        itemViews.clear();
        for (PaletteSection section : sections) {
            if (section.entries.isEmpty()) continue;
            entries.addAll(section.entries);
            addSection(getContext(), listContainer, section.title, section.entries);
        }
    }

    /** Lets an alternate host disable placement without replacing the gesture implementation. */
    public void setPaletteItemsEnabled(boolean enabled) {
        if (paletteItemsEnabled == enabled) return;
        paletteItemsEnabled = enabled;
        for (View item : itemViews) item.setEnabled(enabled);
    }

    private void init(Context context) {
        setOrientation(HORIZONTAL);

        colorSurface = MaterialColors.getColor(context, R.attr.colorSurface, 0xFF141821);
        colorOutlineVariant = MaterialColors.getColor(context, R.attr.colorOutlineVariant, 0x3394A3B8);
        colorPrimary = MaterialColors.getColor(context, R.attr.colorPrimary, 0xFF3B82F6);

        setBackgroundColor(colorSurface);

        // Main scrollable palette column (120dp parent width minus 1dp right divider)
        LinearLayout contentColumn = new LinearLayout(context);
        contentColumn.setOrientation(VERTICAL);
        contentColumn.setBackgroundColor(colorSurface);

        ScrollView scrollView = new ScrollView(context);
        scrollView.setVerticalScrollBarEnabled(false);
        scrollView.setClipToPadding(false);

        listContainer = new LinearLayout(context);
        listContainer.setOrientation(VERTICAL);
        listContainer.setPadding(0, dp(4), 0, dp(8));
        scrollView.addView(listContainer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        contentColumn.addView(scrollView, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        addView(contentColumn, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1f));

        // Thin 1dp right divider matching native palette separation
        View rightDivider = new View(context);
        rightDivider.setBackgroundColor(colorOutlineVariant);
        addView(rightDivider, new LayoutParams(dp(1), LayoutParams.MATCH_PARENT));

        // Section 1: 2D World
        entries.addAll(ALL_WORLD);
        addSection(context, listContainer, "2D World", ALL_WORLD);

        // Section 2: Gameplay & Physics
        entries.addAll(ALL_GAMEPLAY);
        addSection(context, listContainer, "Gameplay", ALL_GAMEPLAY);

        // Section 3: UI / HUD
        entries.addAll(ALL_HUD);
        addSection(context, listContainer, "UI / HUD", ALL_HUD);
    }

    private void addSection(Context context, LinearLayout parent, String title, List<PaletteEntry> sectionEntries) {
        TextView header = new TextView(context);
        header.setText(title);
        header.setTextColor(colorPrimary);
        header.setTextSize(12f);
        header.setSingleLine(true);
        header.setEllipsize(TextUtils.TruncateAt.END);
        LayoutParams headerLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        headerLp.setMargins(dp(4), dp(4), dp(4), dp(4));
        parent.addView(header, headerLp);

        LinearLayout itemsContainer = new LinearLayout(context);
        itemsContainer.setOrientation(VERTICAL);
        itemsContainer.setPadding(0, 0, dp(4), dp(4));
        parent.addView(itemsContainer, new LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));

        header.setOnClickListener(v -> itemsContainer.setVisibility(
                itemsContainer.getVisibility() == VISIBLE ? GONE : VISIBLE));

        for (PaletteEntry entry : sectionEntries) {
            View item = createPaletteItem(context, entry);
            if (!paletteItemsEnabled) item.setEnabled(false);
            itemViews.add(item);
            itemsContainer.addView(item);
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private View createPaletteItem(Context context, PaletteEntry entry) {
        IconBase item = new IconBase(context);
        item.setText(entry.label);
        item.setWidgetImage(entry.iconRes);
        item.setFocusable(true);

        item.setOnClickListener(v -> {
            if (paletteListener != null) {
                paletteListener.onQuickAddObject(entry.type);
            }
        });

        final int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        final float[] downPos = new float[2];
        final boolean[] dragStarted = new boolean[1];
        final boolean[] scrolling = new boolean[1];
        final Runnable longPressDrag = () -> {
            if (!dragStarted[0]) {
                dragStarted[0] = true;
                startPaletteDrag(item, entry.type);
            }
        };

        item.setOnTouchListener((v, event) -> {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    downPos[0] = event.getX();
                    downPos[1] = event.getY();
                    dragStarted[0] = false;
                    scrolling[0] = false;
                    // Prevent ancestor ViewPager from stealing horizontal drag gestures out of the palette
                    ViewParent paletteParent = GamePaletteView.this.getParent();
                    if (paletteParent != null) {
                        paletteParent.requestDisallowInterceptTouchEvent(true);
                    }
                    v.removeCallbacks(longPressDrag);
                    v.postDelayed(longPressDrag, Math.max(160L, ViewConfiguration.getLongPressTimeout() / 2L));
                    return false;
                }
                case MotionEvent.ACTION_MOVE -> {
                    if (scrolling[0]) return true;
                    if (!dragStarted[0]) {
                        float dx = event.getX() - downPos[0];
                        float dy = event.getY() - downPos[1];
                        float absDx = Math.abs(dx);
                        float absDy = Math.abs(dy);
                        // Allow vertical scrolling only for mostly-vertical swipes; diagonal drags toward stage initiate drag.
                        if (absDy > touchSlop && absDy > absDx) {
                            v.removeCallbacks(longPressDrag);
                            scrolling[0] = true;
                            v.setPressed(false);
                            return true;
                        }
                        if (absDx > touchSlop * 0.7f && absDx >= absDy * 0.45f) {
                            v.removeCallbacks(longPressDrag);
                            dragStarted[0] = true;
                            startPaletteDrag(v, entry.type);
                            return true;
                        }
                    }
                    return dragStarted[0];
                }
                case MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longPressDrag);
                    ViewParent paletteParent = GamePaletteView.this.getParent();
                    if (paletteParent != null) {
                        paletteParent.requestDisallowInterceptTouchEvent(false);
                    }
                    if (dragStarted[0] || scrolling[0]) {
                        v.setPressed(false);
                        return true;
                    }
                    return false;
                }
                default -> {
                    return false;
                }
            }
        });

        return item;
    }

    private void startPaletteDrag(View view, String type) {
        if (view.getParent() != null) {
            view.getParent().requestDisallowInterceptTouchEvent(true);
        }
        ViewParent paletteParent = getParent();
        if (paletteParent != null) {
            paletteParent.requestDisallowInterceptTouchEvent(true);
        }
        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        ClipData data = ClipData.newPlainText("game_palette_type", type);
        View.DragShadowBuilder shadow = new View.DragShadowBuilder(view);
        view.startDragAndDrop(data, shadow, new PaletteDrag(type), 0);
    }

    private int dp(float val) {
        return SketchwareUtil.dpToPx(val);
    }
}
