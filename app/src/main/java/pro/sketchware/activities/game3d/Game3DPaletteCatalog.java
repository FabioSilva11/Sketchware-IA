package pro.sketchware.activities.game3d;

import androidx.annotation.DrawableRes;

import java.util.ArrayList;
import java.util.List;

import pro.sketchware.R;
import pro.sketchware.activities.game.model.GameObjectBean;
import pro.sketchware.activities.game.ui.GamePaletteView;

/** Only renderable primitives. Uses existing 2D palette entries and installed icons as analogues. */
final class Game3DPaletteCatalog {
    private static final List<GamePaletteView.PaletteEntry> NATIVE_2D = GamePaletteView.getAllPaletteEntries();

    private static final List<GamePaletteView.PaletteEntry> SHAPES = List.of(
            analogous("cube", "Cubo", GameObjectBean.TYPE_PHYSICS_BOX),
            analogous("sphere", "Esfera", GameObjectBean.TYPE_PHYSICS_CIRCLE),
            analogous("cylinder", "Cilindro", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_firebase_storage),
            analogous("capsule", "Cápsula", GameObjectBean.TYPE_HUD_TOGGLE),
            analogous("cone", "Cone", GameObjectBean.TYPE_PHYSICS_CIRCLE, R.drawable.ic_mtrl_category),
            analogous("pyramid", "Pirâmide", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_category),
            analogous("torus", "Toro", GameObjectBean.TYPE_PHYSICS_CIRCLE, R.drawable.ic_mtrl_target)
    );

    private static final List<GamePaletteView.PaletteEntry> SURFACES = List.of(
            analogous("plane", "Plano", GameObjectBean.TYPE_HUD_PANEL),
            analogous("platform", "Plataforma", GameObjectBean.TYPE_PLATFORM)
    );

    private static final List<GamePaletteView.PaletteSection> SECTIONS = List.of(
            new GamePaletteView.PaletteSection("Formas 3D", SHAPES),
            new GamePaletteView.PaletteSection("Superfícies", SURFACES)
    );

    private static final List<GamePaletteView.PaletteEntry> ENTRIES = flatten();

    private Game3DPaletteCatalog() { }

    static List<GamePaletteView.PaletteSection> sections() { return SECTIONS; }

    static List<GamePaletteView.PaletteEntry> entries() { return ENTRIES; }

    private static List<GamePaletteView.PaletteEntry> flatten() {
        List<GamePaletteView.PaletteEntry> entries = new ArrayList<>();
        for (GamePaletteView.PaletteSection section : SECTIONS) entries.addAll(section.entries);
        return List.copyOf(entries);
    }

    private static GamePaletteView.PaletteEntry analogous(String type, String label, String analogousType) {
        return analogous(type, label, analogousType, 0);
    }

    private static GamePaletteView.PaletteEntry analogous(String type, String label, String analogousType,
                                                          @DrawableRes int optionalIcon) {
        for (GamePaletteView.PaletteEntry entry : NATIVE_2D) {
            if (entry.type.equals(analogousType)) {
                return new GamePaletteView.PaletteEntry(type, label,
                        optionalIcon == 0 ? entry.iconRes : optionalIcon, entry.accentColor);
            }
        }
        throw new IllegalStateException("Missing native 2D palette analogue: " + analogousType);
    }
}
