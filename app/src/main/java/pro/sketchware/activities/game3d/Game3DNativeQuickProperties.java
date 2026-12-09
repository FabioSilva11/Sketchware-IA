package pro.sketchware.activities.game3d;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.annotation.DrawableRes;
import androidx.annotation.Nullable;
import androidx.core.widget.ImageViewCompat;

import com.besome.sketch.lib.ui.CustomHorizontalScrollView;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.color.MaterialColors;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import pro.sketchware.R;

/** The same XML property rail as the 2D editor, bound only to a 3D document. */
final class Game3DNativeQuickProperties {
    enum Field { NAME, POSITION, POSITION_AND_SIZE, TRANSFORM, ROTATION, SCALE, STATE, COMPONENT, BOX_COLLIDER, CAMERA_PREVIEW, POINT_LIGHT, SPAWN_LINK, CHARACTER_APPEARANCE, PHYSICS_BOX, WORLD_TEXT, TERRAIN, SURFACE_TEXTURE, PARTICLES, HUD_TEXT, HUD_BAR, HUD_IMAGE }

    interface Callbacks {
        List<JsonObject> objects();
        /** Zero denotes the scene, i.e. no selected object. */
        void selectObject(int id);
        String sceneTitle();
        int cameraPreviewId();
        void inspect(int id, Field field);
        void focusObject(int id);

        default boolean supportsComponent(int id) { return false; }
        default boolean supportsEvent(int id, String event) { return false; }
        default void openEvent(int id, String event) { }
        default boolean canDuplicate(int id) { return false; }
        default void duplicate(int id) { }
        default boolean canDelete(int id) { return false; }
        default void delete(int id) { }
    }

    private static final int BASIC = 0;
    private static final int COMPONENT = 1;
    private static final int EVENT = 2;
    private static final String START = "start";
    private static final String UPDATE = "update";

    private final Context context;
    private final Callbacks callbacks;
    private final LayoutInflater inflater;
    private final Spinner spinner;
    private final ImageButton delete;
    private final LinearLayout groups;
    private final CustomHorizontalScrollView scroll;
    private final LinearLayout cards;
    private final int surfaceHigh;
    private final int surfaceHighest;
    private final int onSurface;
    private final int onSurfaceVariant;
    private final int primary;
    private final NumberFormat numberFormat = NumberFormat.getNumberInstance(new Locale("pt", "BR"));
    private final List<SpinnerEntry> entries = new ArrayList<>();
    private final SpinnerAdapter adapter = new SpinnerAdapter();

    private int tab = BASIC;
    private int selectedId;
    private int spinnerGeneration;
    private boolean spinnerSync;
    private @Nullable JsonObject selected;

    static Game3DNativeQuickProperties mount(LinearLayout host, Callbacks callbacks) {
        Game3DNativeQuickProperties strip = new Game3DNativeQuickProperties(host, callbacks);
        strip.render(null);
        return strip;
    }

    private Game3DNativeQuickProperties(LinearLayout host, Callbacks callbacks) {
        context = host.getContext();
        this.callbacks = callbacks;
        inflater = LayoutInflater.from(context);
        surfaceHigh = MaterialColors.getColor(context, R.attr.colorSurfaceContainerHigh, 0xFF283040);
        surfaceHighest = MaterialColors.getColor(context, R.attr.colorSurfaceContainerHighest, 0xFF323B4E);
        onSurface = MaterialColors.getColor(context, R.attr.colorOnSurface, 0xFFE5E7EB);
        onSurfaceVariant = MaterialColors.getColor(context, R.attr.colorOnSurfaceVariant, 0xFF94A3B8);
        primary = MaterialColors.getColor(context, R.attr.colorPrimary, 0xFF3B82F6);

        View root = inflater.inflate(R.layout.view_property, host, false);
        root.findViewById(R.id.view_event).setVisibility(View.GONE);
        root.findViewById(R.id.layout_property_see_all).setVisibility(View.GONE);
        root.findViewById(R.id.img_save).setVisibility(View.GONE); // No prefab save in this strip.

        spinner = root.findViewById(R.id.spn_widget);
        groups = root.findViewById(R.id.layout_property_group);
        scroll = root.findViewById(R.id.hcv_property);
        cards = root.findViewById(R.id.property_contents);
        delete = root.findViewById(R.id.img_delete);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setClickable(true);
        cards.setGravity(Gravity.CENTER_VERTICAL);
        numberFormat.setGroupingUsed(false);
        numberFormat.setMaximumFractionDigits(2);

        delete.setImageResource(R.drawable.ic_game_trash);
        delete.setContentDescription("Excluir objeto");
        delete.setOnClickListener(v -> {
            if (selectedId > 0 && callbacks.canDelete(selectedId)) callbacks.delete(selectedId);
        });
        spinner.setContentDescription("Objeto da cena");
        spinner.setAdapter(adapter);
        spinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long rowId) {
                if (spinnerSync || position < 0 || position >= entries.size()) return;
                int id = entries.get(position).id;
                if (id != selectedId) callbacks.selectObject(id);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });

        host.addView(root, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** Read-only binding; all mutations go back through the workbench owner. */
    void render(@Nullable JsonObject object) {
        selectedId = objectId(object);
        selected = selectedId > 0 ? object.deepCopy() : null;
        syncSpinner();
        delete.setVisibility(selectedId > 0 && callbacks.canDelete(selectedId) ? View.VISIBLE : View.GONE);
        refreshTabs();
        refreshCards();
    }

    private void syncSpinner() {
        List<SpinnerEntry> next = new ArrayList<>();
        next.add(new SpinnerEntry(0, "Cena: " + callbacks.sceneTitle()));
        int targetPosition = 0;
        for (JsonObject record : callbacks.objects()) {
            int id = objectId(record);
            if (id == 0) continue;
            if (id == selectedId) targetPosition = next.size();
            next.add(new SpinnerEntry(id, objectTitle(record, id)));
        }
        if (targetPosition == 0 && selectedId > 0 && selected != null) {
            targetPosition = next.size();
            next.add(new SpinnerEntry(selectedId, objectTitle(selected, selectedId)));
        }

        spinnerSync = true;
        final int generation = ++spinnerGeneration;
        entries.clear();
        entries.addAll(next);
        adapter.notifyDataSetChanged();
        if (spinner.getSelectedItemPosition() != targetPosition) spinner.setSelection(targetPosition, false);
        spinner.post(() -> {
            if (spinnerGeneration == generation) spinnerSync = false;
        });
    }

    private void refreshTabs() {
        boolean hasComponent = selectedId > 0 && callbacks.supportsComponent(selectedId);
        boolean hasEvents = callbacks.supportsEvent(selectedId, START) || callbacks.supportsEvent(selectedId, UPDATE);
        if ((tab == COMPONENT && !hasComponent) || (tab == EVENT && !hasEvents)) tab = BASIC;
        groups.removeAllViews();
        group(BASIC, "Basic");
        if (hasComponent) group(COMPONENT, "Component");
        if (hasEvents) group(EVENT, "Event");
    }

    private void group(int id, String label) {
        View tabView = inflater.inflate(R.layout.property_group_item, groups, false);
        TextView title = tabView.findViewById(R.id.tv_title);
        title.setText(label);
        tabView.setSelected(id == tab);
        tabView.setFocusable(true);
        float scale = id == tab ? 0.9f : 0.8f;
        tabView.setScaleX(scale);
        tabView.setScaleY(scale);
        tabView.setOnClickListener(v -> {
            if (id != tab) {
                tab = id;
                for (int i = 0; i < groups.getChildCount(); i++) {
                    View item = groups.getChildAt(i);
                    boolean active = item == tabView;
                    item.setSelected(active);
                    float target = active ? 0.9f : 0.8f;
                    item.animate().scaleX(target).scaleY(target).setDuration(120L).start();
                }
                refreshCards();
                scroll.scrollTo(0, 0);
            }
        });
        groups.addView(tabView);
    }

    private void refreshCards() {
        cards.removeAllViews();
        final int id = selectedId;
        if (tab == EVENT) {
            event(id, START, R.drawable.ic_mtrl_code, "Ao iniciar");
            event(id, UPDATE, R.drawable.ic_mtrl_run, "Ao atualizar");
            return;
        }
        JsonObject object = selected;
        if (object == null) {
            if (callbacks.supportsEvent(0, START)) card(R.drawable.ic_mtrl_code, "Eventos",
                    "Cena 3D", () -> {
                        tab = EVENT;
                        refreshTabs();
                        refreshCards();
                        scroll.scrollTo(0, 0);
                    });
            return;
        }
        if (tab == COMPONENT) {
            if (callbacks.supportsComponent(id)) {
                card(R.drawable.ic_mtrl_tune, "Componente", null, () -> callbacks.inspect(id, Field.COMPONENT));
            }
            return;
        }

        String position = xyz(object, "position");
        String rotation = xyz(object, "rotation");
        String scale = xyz(object, "scale");
        card(R.drawable.ic_mtrl_edit, "Nome", propertyText(object, "name", "Objeto " + id),
                () -> callbacks.inspect(id, Field.NAME));
        if (Game3DNativeDocument.isEmitter(object)) {
            var emitter = object.getAsJsonObject("emitter");
            card(R.drawable.ic_mtrl_auto_awesome, "Partículas",
                    emitter.get("amount").getAsInt() + " · " + (emitter.get("loop").getAsBoolean() ? "Contínua" : "Única"),
                    () -> callbacks.inspect(id, Field.PARTICLES));
        }
        if (Game3DNativeDocument.isTerrain(object)) {
            String surface = object.getAsJsonObject("terrain").get("surface").getAsString();
            card(R.drawable.ic_mtrl_map, context.getString(R.string.game_3d_terrain_relief),
                    context.getString(surfaceLabel(surface)), () -> callbacks.inspect(id, Field.TERRAIN));
        }
        if (Game3DNativeDocument.supportsSurfaceTexture(propertyText(object, "shape", ""))) {
            card(R.drawable.ic_mtrl_preview, context.getString(R.string.game_3d_surface_texture),
                    context.getString(object.has("surface_texture")
                            ? R.string.game_3d_surface_texture_custom : R.string.game_3d_surface_texture_default),
                    () -> callbacks.inspect(id, Field.SURFACE_TEXTURE));
        }
        if (Game3DNativeDocument.isWorldText(object)) {
            card(R.drawable.ic_mtrl_formattext, "Texto", propertyText(object, "world_text", ""),
                    () -> callbacks.inspect(id, Field.WORLD_TEXT));
        }
        if (Game3DNativeDocument.isPhysicsBox(object)) {
            JsonObject physics = object.getAsJsonObject("rigid_body");
            card(R.drawable.ic_mtrl_tune, "Física",
                    numberFormat.format(physics.get("mass").getAsDouble()) + " kg\n"
                            + (physics.get("gravity").getAsBoolean() ? "Com gravidade" : "Sem gravidade"),
                    () -> callbacks.inspect(id, Field.PHYSICS_BOX));
        }
        if (Game3DNativeDocument.isSpawnPoint(object)) {
            card(R.drawable.ic_mtrl_devices, "Posição", position, () -> callbacks.inspect(id, Field.POSITION));
            card(R.drawable.ic_mtrl_tune, "Estado",
                    object.get("locked").getAsBoolean() ? "Bloqueado" : object.get("visible").getAsBoolean() ? "Visível" : "Oculto",
                    () -> callbacks.inspect(id, Field.STATE));
            return;
        }
        if ("character".equals(propertyText(object, "shape", ""))) {
            var visual = object.getAsJsonObject("character_visual");
            card(R.drawable.ic_person_grey600_24dp, "Aparência", visual == null ? "Cápsula" : "Modelo GLB",
                    () -> callbacks.inspect(id, Field.CHARACTER_APPEARANCE));
            int linked = object.has("spawn_point_id") ? object.get("spawn_point_id").getAsInt() : 0;
            String name = "Nenhum";
            for (JsonObject item : callbacks.objects()) {
                if (Game3DNativeDocument.isSpawnPoint(item) && item.get("id").getAsInt() == linked) {
                    name = item.get("name").getAsString();
                    break;
                }
            }
            card(R.drawable.ic_mtrl_target, "Ponto de início", name, () -> callbacks.inspect(id, Field.SPAWN_LINK));
        }
        if (Game3DNativeDocument.isPointLight(object)) {
            var settings = object.getAsJsonObject("point_light");
            boolean active = object.get("active").getAsBoolean();
            boolean visible = object.get("visible").getAsBoolean();
            card(R.drawable.ic_mtrl_bulb, "Iluminação", settings.get("color").getAsString(),
                    () -> callbacks.inspect(id, Field.POINT_LIGHT));
            card(R.drawable.ic_mtrl_devices, "Posição", position, () -> callbacks.inspect(id, Field.POSITION));
            card(R.drawable.ic_mtrl_tune, "Estado", object.get("locked").getAsBoolean() ? "Bloqueada"
                    : !visible ? "Oculta" : active ? "Ligada" : "Desligada",
                    () -> callbacks.inspect(id, Field.STATE));
            return;
        }
        if (Game3DNativeDocument.isCamera(object)) {
            boolean startup = callbacks.cameraPreviewId() == id;
            boolean visible = object.get("visible").getAsBoolean();
            boolean available = visible
                    && (!object.has("camera_preview") || object.get("active").getAsBoolean());
            card(R.drawable.ic_mtrl_camera, "Usar na prévia",
                    !startup ? "Não selecionada" : available ? "Câmera inicial" : "Câmera inicial • indisponível",
                    () -> callbacks.inspect(id, Field.CAMERA_PREVIEW));
            card(R.drawable.ic_mtrl_devices, "Posição", position, () -> callbacks.inspect(id, Field.POSITION));
            card(R.drawable.ic_mtrl_rotate, "Rotação", rotation, () -> callbacks.inspect(id, Field.ROTATION));
            card(R.drawable.ic_mtrl_tune, "Estado",
                    object.get("locked").getAsBoolean() ? "Bloqueada" : visible ? "Visível" : "Oculta",
                    () -> callbacks.inspect(id, Field.STATE));
            card(R.drawable.ic_mtrl_center, "Focar", null, () -> callbacks.focusObject(id));
            return;
        }
        String hudShape = propertyText(object, "shape", "");
        if (Game3DNativeDocument.isPositionedHud(hudShape) && !"hud_joystick".equals(hudShape)) {
            var style = object.getAsJsonObject(hudShape);
            boolean bar = "hud_bar".equals(hudShape);
            boolean image = "hud_image".equals(hudShape);
            card(image ? R.drawable.ic_mtrl_preview : bar ? R.drawable.ic_mtrl_progress_bar : R.drawable.ic_mtrl_formattext,
                    image ? "Pos. e tamanho" : bar ? "Valor e posição" : "Texto e posição",
                    image ? style.get("format").getAsString().toUpperCase(Locale.ROOT)
                            : bar ? style.get("value").getAsInt() + "%" : style.get("text").getAsString(),
                    () -> callbacks.inspect(id, image ? Field.HUD_IMAGE : bar ? Field.HUD_BAR : Field.HUD_TEXT));
            card(R.drawable.ic_mtrl_tune, "Estado",
                    object.get("locked").getAsBoolean() ? "Bloqueado"
                            : object.get("visible").getAsBoolean() && object.get("active").getAsBoolean() ? "Visível" : "Oculto",
                    () -> callbacks.inspect(id, Field.STATE));
            return;
        }
        if (Game3DNativeDocument.isHudObject(object)) {
            String dock = "hud_button".equals(propertyText(object, "shape", "")) ? "Direita" : "Esquerda";
            card(R.drawable.ic_mtrl_tune, "Estado",
                    (object.get("visible").getAsBoolean() && object.get("active").getAsBoolean()
                            ? "Visível" : "Oculto") + "\n" + dock,
                    () -> callbacks.inspect(id, Field.STATE));
            return;
        }
        if ("model".equals(propertyText(object, "shape", ""))) {
            card(R.drawable.ic_mtrl_tune, "Colisão",
                    object.has("box_collider") ? "Caixa estática" : "Desativada",
                    () -> callbacks.inspect(id, Field.BOX_COLLIDER));
        }
        card(R.drawable.ic_mtrl_devices, "Pos. e tamanho", position + "\n" + scale,
                () -> callbacks.inspect(id, Field.POSITION_AND_SIZE));
        card(R.drawable.ic_mtrl_rotate, "Transformação", "Pos. / Rot. / Esc.",
                () -> callbacks.inspect(id, Field.TRANSFORM));
        card(R.drawable.ic_mtrl_rotate, "Rotação", rotation,
                () -> callbacks.inspect(id, Field.ROTATION));
        card(R.drawable.ic_mtrl_devices, "Escala", scale,
                () -> callbacks.inspect(id, Field.SCALE));
        card(R.drawable.ic_mtrl_tune, "Estado",
                object.get("locked").getAsBoolean() ? "Bloqueado" : object.get("visible").getAsBoolean() ? "Visível" : "Oculto",
                () -> callbacks.inspect(id, Field.STATE));
        card(R.drawable.ic_mtrl_center, "Focar", null, () -> callbacks.focusObject(id));
        if (callbacks.canDuplicate(id)) {
            card(R.drawable.ic_mtrl_content_copy, "Duplicar", null, () -> {
                if (callbacks.canDuplicate(id)) callbacks.duplicate(id);
            });
        }
    }

    @androidx.annotation.StringRes static int surfaceLabel(String surface) {
        return switch (surface) {
            case "earth" -> R.string.game_3d_terrain_earth;
            case "stone" -> R.string.game_3d_terrain_stone;
            default -> R.string.game_3d_terrain_grass;
        };
    }

    private void event(int id, String key, @DrawableRes int icon, String title) {
        if (callbacks.supportsEvent(id, key)) {
            card(icon, title, null, () -> {
                if (callbacks.supportsEvent(id, key)) callbacks.openEvent(id, key);
            });
        }
    }

    private void card(@DrawableRes int iconResource, String title, @Nullable String value, Runnable action) {
        MaterialCardView card = (MaterialCardView) inflater.inflate(R.layout.property_grid_item, cards, false);
        card.setCardBackgroundColor(surfaceHighest);
        card.setStrokeWidth(0);
        card.setOnClickListener(v -> action.run());
        ImageView icon = card.findViewById(R.id.img_icon);
        icon.setImageResource(iconResource);
        ImageViewCompat.setImageTintList(icon, ColorStateList.valueOf(onSurfaceVariant));
        if (icon.getLayoutParams() instanceof ViewGroup.MarginLayoutParams margins) {
            margins.bottomMargin = dp(4);
            icon.setLayoutParams(margins);
        }
        TextView label = card.findViewById(R.id.tv_title);
        label.setText(title);
        label.setTextSize(11f);
        TextView subtitle = card.findViewById(R.id.tv_sub_title);
        if (!TextUtils.isEmpty(value)) {
            boolean multiline = value.contains("\n");
            subtitle.setVisibility(View.VISIBLE);
            subtitle.setSingleLine(!multiline);
            subtitle.setMaxLines(multiline ? 2 : 1);
            subtitle.setGravity(Gravity.CENTER_HORIZONTAL);
            subtitle.setTextSize(multiline ? 9.5f : 10f);
            subtitle.setText(value);
        }
        cards.addView(card);
    }

    private String xyz(JsonObject object, String member) {
        JsonElement value = object.get(member);
        if (value == null || !value.isJsonArray()) return "—";
        JsonArray axes = value.getAsJsonArray();
        if (axes.size() != 3) return "—";
        StringBuilder result = new StringBuilder();
        for (JsonElement entry : axes) {
            if (!entry.isJsonPrimitive() || !entry.getAsJsonPrimitive().isNumber()) return "—";
            double number = entry.getAsDouble();
            if (!Double.isFinite(number)) return "—";
            if (result.length() > 0) result.append(" / ");
            result.append(numberFormat.format(number == 0 ? 0 : number));
        }
        return result.toString();
    }

    private static String objectTitle(JsonObject object, int id) {
        String name = propertyText(object, "name", "Objeto " + id);
        String shape = propertyText(object, "shape", "");
        for (var entry : Game3DPaletteCatalog.entries()) {
            if (entry.type.equals(shape)) return name + " (" + entry.label + ")";
        }
        return name;
    }

    private static String propertyText(JsonObject entry, String member, String fallback) {
        JsonElement value = entry.get(member);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return fallback;
        String text = value.getAsString();
        return text.trim().isEmpty() ? fallback : text;
    }

    private static int objectId(@Nullable JsonObject entry) {
        if (entry == null) return 0;
        JsonElement value = entry.get("id");
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                ? Math.max(0, value.getAsInt()) : 0;
    }

    private int dp(float value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    private static final class SpinnerEntry {
        final int id;
        final String label;
        SpinnerEntry(int id, String label) {
            this.id = id;
            this.label = label;
        }
    }

    /** Mirrors the 2D widget spinner's existing dropdown resources and styling. */
    private final class SpinnerAdapter extends BaseAdapter {
        @Override public int getCount() { return entries.size(); }
        @Override public SpinnerEntry getItem(int position) { return entries.get(position); }
        @Override public long getItemId(int position) { return getItem(position).id; }
        @Override public boolean hasStableIds() { return true; }

        @Override public View getView(int position, View reusable, ViewGroup parent) {
            TextView tv = reusable instanceof TextView ? (TextView) reusable
                    : (TextView) inflater.inflate(android.R.layout.simple_spinner_item, parent, false);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setTextSize(12.5f);
            tv.setTextColor(onSurface);
            tv.setPadding(dp(4), dp(2), dp(4), dp(2));
            tv.setText(getItem(position).label);
            return tv;
        }

        @Override public View getDropDownView(int position, View reusable, ViewGroup parent) {
            TextView tv = reusable instanceof TextView ? (TextView) reusable
                    : (TextView) inflater.inflate(android.R.layout.simple_spinner_dropdown_item, parent, false);
            SpinnerEntry entry = getItem(position);
            boolean active = selectedId == entry.id;
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setTextSize(13f);
            tv.setPadding(dp(16), dp(12), dp(16), dp(12));
            tv.setBackgroundColor(surfaceHigh);
            tv.setText(entry.label);
            tv.setTextColor(active ? primary : onSurface);
            tv.setTypeface(null, active ? Typeface.BOLD : Typeface.NORMAL);
            return tv;
        }
    }
}
