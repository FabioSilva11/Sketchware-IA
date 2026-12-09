package pro.sketchware.activities.game3d;

import androidx.annotation.DrawableRes;

import java.util.ArrayList;
import java.util.List;

import pro.sketchware.R;
import pro.sketchware.activities.game.model.GameObjectBean;
import pro.sketchware.activities.game.ui.GamePaletteView;

/** Renderable primitives and scene organization. Uses existing 2D palette entries and installed icons as analogues. */
final class Game3DPaletteCatalog {
    private static final List<GamePaletteView.PaletteEntry> NATIVE_2D = GamePaletteView.getAllPaletteEntries();

    private static final List<GamePaletteView.PaletteEntry> SHAPES = List.of(
            analogous("cube", "Cubo", GameObjectBean.TYPE_PHYSICS_BOX),
            analogous("sphere", "Esfera", GameObjectBean.TYPE_PHYSICS_CIRCLE),
            analogous("cylinder", "Cilindro", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_firebase_storage),
            analogous("capsule", "Cápsula", GameObjectBean.TYPE_HUD_TOGGLE),
            analogous("cone", "Cone", GameObjectBean.TYPE_PHYSICS_CIRCLE, R.drawable.ic_mtrl_category),
            analogous("pyramid", "Pirâmide", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_category),
            analogous("torus", "Toro", GameObjectBean.TYPE_PHYSICS_CIRCLE, R.drawable.ic_mtrl_target),
            analogous("triangular_prism", "Prisma triangular", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_category),
            analogous("hemisphere", "Hemisfério", GameObjectBean.TYPE_PHYSICS_CIRCLE)
    );

    private static final List<GamePaletteView.PaletteEntry> SURFACES = List.of(
            analogous("terrain", "Terreno", GameObjectBean.TYPE_PLATFORM, R.drawable.ic_mtrl_map),
            analogous("plane", "Plano", GameObjectBean.TYPE_HUD_PANEL),
            analogous("platform", "Plataforma", GameObjectBean.TYPE_PLATFORM),
            analogous("ramp", "Rampa", GameObjectBean.TYPE_PLATFORM, R.drawable.ic_mtrl_category)
    );

    private static final List<GamePaletteView.PaletteSection> SECTIONS = List.of(
            new GamePaletteView.PaletteSection("Jogabilidade", List.of(
                    analogous("character", "Personagem", GameObjectBean.TYPE_SPRITE, R.drawable.ic_person_grey600_24dp),
                    analogous("spawn_point", "Ponto de início", GameObjectBean.TYPE_SPRITE, R.drawable.ic_mtrl_target))),
            new GamePaletteView.PaletteSection("Interface do jogo", List.of(
                    analogous("hud_button", "Botão", GameObjectBean.TYPE_HUD_BUTTON),
                    analogous("hud_joystick", "Joystick", GameObjectBean.TYPE_HUD_JOYSTICK),
                    analogous("hud_text", "Texto HUD", GameObjectBean.TYPE_HUD_TEXT),
                    analogous("hud_bar", "Barra HUD", GameObjectBean.TYPE_HUD_BAR),
                    analogous("hud_image", "Imagem HUD", GameObjectBean.TYPE_HUD_IMAGE))),
            new GamePaletteView.PaletteSection("Câmera", List.of(
                    analogous("camera", "Câmera", GameObjectBean.TYPE_SPRITE, R.drawable.ic_mtrl_camera))),
            new GamePaletteView.PaletteSection("Iluminação", List.of(
                    analogous("point_light", "Luz pontual", GameObjectBean.TYPE_SPRITE, R.drawable.ic_mtrl_bulb))),
            new GamePaletteView.PaletteSection("Física", List.of(
                    analogous("collider_box", "Colisor de caixa", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_box),
                    analogous("trigger_box", "Gatilho", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_target),
                    analogous("physics_box", "Corpo físico (caixa)", GameObjectBean.TYPE_PHYSICS_BOX, R.drawable.ic_mtrl_box))),
            new GamePaletteView.PaletteSection("Formas 3D", SHAPES),
            new GamePaletteView.PaletteSection("Elementos da cena", List.of(
                    analogous("world_text", "Texto 3D", GameObjectBean.TYPE_HUD_TEXT, R.drawable.ic_mtrl_formattext),
                    analogous("particles_3d", "Partículas 3D", GameObjectBean.TYPE_PARTICLES))),
            new GamePaletteView.PaletteSection("Superfícies", SURFACES),
            new GamePaletteView.PaletteSection("Organização", List.of(
                    analogous("group", "Objeto vazio", GameObjectBean.TYPE_HUD_PANEL, R.drawable.ic_mtrl_category)))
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
