package pro.sketchware.activities.game3d;

import static pro.sketchware.activities.game3d.Game3DNativeHudGeometry.pixels;
import static pro.sketchware.activities.game3d.Game3DNativeHudGeometry.units;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.LruCache;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import com.google.android.material.color.MaterialColors;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.List;
import pro.sketchware.activities.game3d.Game3DNativeHudGeometry.Box;

/** Native screen layer above the Godot viewport; blank touches fall through to world editing. */
public final class Game3DNativeHudOverlay extends View {
    interface Callbacks {
        void select(int id);
        void place(int x, int y);
        void move(int id, int x, int y);
    }

    private record Entry(int id, Box box, String text, int percent, int color, boolean joystick, String imageKey, boolean visible, boolean locked) {}

    private static final ExecutorService THUMBNAIL_IO = Executors.newSingleThreadExecutor();
    private static final int THUMBNAIL_EDGE = 384;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> pictures = new LruCache<>(10 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap image) { return image.getAllocationByteCount(); }
    };
    private final LruCache<String, Boolean> unavailablePictures = new LruCache<>(64);
    private final Set<String> pendingPictures = new HashSet<>();
    private Game3DHudImageAssets imageStore;
    private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF imageBounds = new RectF();
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint joystickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF barFill = new RectF();
    private final RectF rect = new RectF();
    private final int slop;
    private List<Entry> entries = List.of();
    private Callbacks callbacks;
    private Entry target;
    private Box live;
    private int activePointer = -1, selection;
    private boolean armed, canEdit, placing, moved;
    private float startX, startY;

    public Game3DNativeHudOverlay(Context context, AttributeSet attrs) {
        super(context, attrs);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(2f * getResources().getDisplayMetrics().density);
    }

    void setCallbacks(Callbacks callbacks) {
        this.callbacks = callbacks;
        if (callbacks == null) resetGesture();
    }

    void setImageStore(Game3DHudImageAssets store) {
        if (store == imageStore) return;
        imageStore = store;
        pictures.evictAll();
        unavailablePictures.evictAll();
        pendingPictures.clear();
        invalidate();
    }

    void show(List<JsonObject> objects, int selected, boolean placingEnabled, boolean editable) {
        var next = new ArrayList<Entry>();
        for (var object : objects) {
            String shape = object.get("shape").getAsString();
            if (!Game3DNativeDocument.isPositionedHud(shape)) continue;
            boolean bar = "hud_bar".equals(shape);
            boolean joystick = "hud_joystick".equals(shape);
            boolean image = "hud_image".equals(shape);
            JsonObject style = Game3DNativeDocument.hudLayoutForEditor(object);
            Box box = new Box(style.get("x").getAsInt(), style.get("y").getAsInt(), style.get("width").getAsInt(),
                    style.get("height").getAsInt());
            boolean shown = object.get("visible").getAsBoolean() && object.get("active").getAsBoolean();
            String key = image ? style.get("asset_id").getAsString() + "." + style.get("format").getAsString() : null;
            if (image && shown) requestPicture(key);
            next.add(new Entry(object.get("id").getAsInt(), box, bar || joystick || image ? "" : style.get("text").getAsString(),
                    bar ? style.get("value").getAsInt() : -1,
                    joystick || image ? 0 : Color.parseColor(style.get("color").getAsString()), joystick, key, shown,
                    object.get("locked").getAsBoolean()));
        }
        if ((target != null && !next.contains(target)) || (placing && !placingEnabled)
                || (activePointer >= 0 && !editable && canEdit)) resetGesture();
        entries = next;
        selection = selected;
        armed = placingEnabled;
        canEdit = editable;
        invalidate();
    }

    void resetGesture() {
        activePointer = -1;
        target = null;
        live = null;
        placing = false;
        moved = false;
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        resetGesture();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (Entry entry : entries) {
            if (!entry.visible && entry.id != selection) continue;
            Box box = entry.equals(target) && live != null ? live : entry.box;
            rect.set(pixels(box.x(), getWidth()), pixels(box.y(), getHeight()),
                    pixels(box.x() + box.width(), getWidth()), pixels(box.y() + box.height(), getHeight()));
            if (rect.isEmpty()) continue;
            if (entry.visible && entry.imageKey != null) {
                drawPicture(canvas, entry.imageKey);
            } else if (entry.visible && entry.joystick) {
                drawJoystick(canvas);
            } else if (entry.visible && entry.percent >= 0) {
                float radius = Math.min(rect.height() / 2, 6f * getResources().getDisplayMetrics().density);
                barPaint.setColor(0xDD151827);
                canvas.drawRoundRect(rect, radius, radius, barPaint);
                if (entry.percent > 0) {
                    barFill.set(rect.left, rect.top, rect.left + rect.width() * entry.percent / 100f, rect.bottom);
                    barPaint.setColor(entry.color);
                    canvas.drawRoundRect(barFill, radius, radius, barPaint);
                }
            } else if (entry.visible) {
                text.setColor(entry.color);
                float density = getResources().getDisplayMetrics().density;
                text.setTextSize(Math.max(9 * density, Math.min(72 * density, rect.height() * 0.48f)));
                text.setShadowLayer(2, 1, 1, 0x99000000);
                var fm = text.getFontMetrics();
                String caption = TextUtils.ellipsize(entry.text, text, rect.width(), TextUtils.TruncateAt.END).toString();
                int save = canvas.save();
                canvas.clipRect(rect);
                canvas.drawText(caption, rect.left, rect.centerY() - (fm.ascent + fm.descent) * 0.5f, text);
                canvas.restoreToCount(save);
            }
            if (entry.id == selection) {
                outline.setColor(MaterialColors.getColor(this, pro.sketchware.R.attr.colorPrimary, 0xFF8068EB));
                canvas.drawRect(rect, outline);
            }
        }
    }

    private void requestPicture(String key) {
        var store = imageStore;
        if (store == null || pictures.get(key) != null || unavailablePictures.get(key) != null
                || pendingPictures.size() >= 32 || !pendingPictures.add(key)) return;
        THUMBNAIL_IO.execute(() -> {
            Bitmap bitmap = null;
            try {
                var picture = store.read(key.substring(0, 64));
                if (key.substring(65).equals(picture.asset().format().extension)) {
                    var options = new BitmapFactory.Options();
                    options.inPreferredConfig = Bitmap.Config.ARGB_8888;
                    int extent = Math.max(picture.asset().width(), picture.asset().height());
                    int sampling = 1;
                    while ((extent + sampling - 1) / sampling > THUMBNAIL_EDGE) sampling *= 2;
                    options.inSampleSize = sampling;
                    bitmap = BitmapFactory.decodeByteArray(picture.bytes(), 0, picture.bytes().length, options);
                }
            } catch (IOException | RuntimeException inaccessible) {
                // Draw a named missing resource instead of reverting the editor or silently using fake pixels.
            }
            final Bitmap decoded = bitmap;
            main.post(() -> {
                if (imageStore != store) {
                    if (decoded != null) decoded.recycle();
                    return;
                }
                pendingPictures.remove(key);
                if (decoded != null) pictures.put(key, decoded);
                else unavailablePictures.put(key, true);
                invalidate();
            });
        });
    }

    private void drawPicture(Canvas canvas, String key) {
        Bitmap bitmap = pictures.get(key);
        if (bitmap != null && !bitmap.isRecycled()) {
            float scale = Math.min(rect.width() / bitmap.getWidth(), rect.height() / bitmap.getHeight());
            float dx = bitmap.getWidth() * scale * 0.5f;
            float dy = bitmap.getHeight() * scale * 0.5f;
            imageBounds.set(rect.centerX() - dx, rect.centerY() - dy, rect.centerX() + dx, rect.centerY() + dy);
            canvas.drawBitmap(bitmap, null, imageBounds, imagePaint);
        } else if (unavailablePictures.get(key) != null) {
            text.setColor(Color.WHITE);
            text.setShadowLayer(2, 1, 1, Color.BLACK);
            text.setTextSize(12 * getResources().getDisplayMetrics().scaledDensity);
            String label = TextUtils.ellipsize("Imagem indisponível", text, rect.width(), TextUtils.TruncateAt.END).toString();
            int save = canvas.save();
            canvas.clipRect(rect);
            canvas.drawText(label, rect.left, rect.centerY(), text);
            canvas.restoreToCount(save);
        }
    }

    private void drawJoystick(Canvas canvas) {
        float density = getResources().getDisplayMetrics().density;
        float radius = Math.max(0, Math.min(rect.width(), rect.height()) * 0.5f - density);
        float cx = rect.centerX(), cy = rect.centerY();
        joystickPaint.setStyle(Paint.Style.FILL);
        joystickPaint.setColor(0xB81A293D);
        canvas.drawCircle(cx, cy, radius, joystickPaint);
        joystickPaint.setStyle(Paint.Style.STROKE);
        joystickPaint.setStrokeWidth(1.5f * density);
        joystickPaint.setColor(0xFFACCDFF);
        canvas.drawCircle(cx, cy, radius, joystickPaint);
        joystickPaint.setStyle(Paint.Style.FILL);
        joystickPaint.setColor(0xFFA4C6FA);
        canvas.drawCircle(cx, cy, radius * 0.32f, joystickPaint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (callbacks == null) return false;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                resetGesture();
                float x = event.getX(), y = event.getY();
                if (armed) placing = true;
                else target = hit(units(x, getWidth()), units(y, getHeight()));
                if (!placing && target == null) return false;
                activePointer = event.getPointerId(0);
                getParent().requestDisallowInterceptTouchEvent(true);
                startX = x;
                startY = y;
                if (target != null) callbacks.select(target.id);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                resetGesture();
                return true;
            }
            case MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                int index = event.findPointerIndex(activePointer);
                if (index < 0) return true;
                float x = event.getX(index), y = event.getY(index);
                moved = moved || Math.hypot(x - startX, y - startY) > slop;
                if (moved && target != null && canEdit && !target.locked) {
                    live = target.box.movedBy(units(x - startX, getWidth()), units(y - startY, getHeight()));
                    invalidate();
                }
                if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                    Entry completed = target;
                    Box proposed = live;
                    boolean put = placing && !moved && x >= 0 && x < getWidth() && y >= 0 && y < getHeight();
                    resetGesture();
                    if (put) callbacks.place(units(x, getWidth()), units(y, getHeight()));
                    else if (completed != null && proposed != null && !proposed.equals(completed.box))
                        callbacks.move(completed.id, proposed.x(), proposed.y());
                    performClick();
                }
                return true;
            }
            default -> { return activePointer >= 0; }
        }
    }

    @Override public boolean performClick() {
        return super.performClick();
    }

    private Entry hit(int x, int y) {
        for (int i = entries.size() - 1; i >= 0; i--) {
            Entry entry = entries.get(i);
            if (entry.visible && entry.box.contains(x, y)) return entry;
        }
        return null;
    }
}
