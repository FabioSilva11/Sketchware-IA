package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Builds a portable 3D project archive from a fixed, allow-listed set of inputs. */
final class GodotProjectArchive {
    static final long MAX_SCENE_BYTES = 4L * 1024 * 1024;
    // Keep these constraints aligned with game3d/scene_model.gd.
    private static final int MAX_OBJECTS = 64;
    private static final int CUBE_LIMIT = 8;
    private static final int GOAL_LIMIT = 5;
    private static final int MAX_BLOCKS = 12;
    private static final int MAX_MESSAGE_LENGTH = 80;
    private static final Set<String> SHAPES = Set.of("platform", "sphere", "cylinder");
    private static final Set<String> DIRECTIONS = Set.of("north", "east", "south", "west");
    private static final Set<String> V3_FIELDS = Set.of("version", "cubes", "goal", "shapes", "scripts");
    private static final long MAX_ASSET_BYTES = 4L * 1024 * 1024;
    private static final String[][] BUNDLED_FILES = {
            {"project.godot", "game3d/export/project.godot"},
            {"game3d/play.tscn", "game3d/export/play.tscn"},
            {"game3d/editor.gd", "game3d/editor.gd"},
            {"game3d/scene_model.gd", "game3d/scene_model.gd"},
            {"game3d/editor_shell.gd", "game3d/editor_shell.gd"},
            {"game3d/editor_logic.gd", "game3d/editor_logic.gd"},
            {"Godot-LICENSE.txt", "game3d/Godot-LICENSE.txt"},
            {"Godot-COPYRIGHT.txt", "game3d/Godot-COPYRIGHT.txt"}
    };

    private static final String[][] GRAPH_RUNTIME_FILES = {
            {"project.godot", "game3d/export/graph_project.godot"},
            {"game3d/workbench_play.tscn", "game3d/workbench_play.tscn"},
            {"game3d/workbench_play.gd", "game3d/workbench_play.gd"},
            {"game3d/scene_graph.gd", "game3d/scene_graph.gd"},
            {"game3d/terrain_mesh.gd", "game3d/terrain_mesh.gd"},
            {"game3d/editor_scene_storage.gd", "game3d/editor_scene_storage.gd"},
            {"game3d/scene_model.gd", "game3d/scene_model.gd"},
            {"game3d/scene_playtest.gd", "game3d/scene_playtest.gd"},
            {"game3d/scene_hud_overlay.gd", "game3d/scene_hud_overlay.gd"},
            {"game3d/scene_block_program.gd", "game3d/scene_block_program.gd"},
            {"game3d/glb_static_model_loader.gd", "game3d/glb_static_model_loader.gd"},
            {"game3d/glb_character_loader.gd", "game3d/glb_character_loader.gd"},
            {"game3d/editor_scene_renderer.gd", "game3d/editor_scene_renderer.gd"},
            {"game3d/demo_3d.tscn", "game3d/demo_3d.tscn"},
            {"game3d/demo_3d.gd", "game3d/demo_3d.gd"},
            {"Godot-LICENSE.txt", "game3d/Godot-LICENSE.txt"},
            {"Godot-COPYRIGHT.txt", "game3d/Godot-COPYRIGHT.txt"}
    };

    interface AssetSource {
        InputStream open(String name) throws IOException;
    }

    private GodotProjectArchive() {}

    static void write(Path destination, Path scene, AssetSource assets) throws IOException {
        if (!Files.isRegularFile(scene, LinkOption.NOFOLLOW_LINKS)) {
            throw new MissingSceneException();
        }
        // Godot saves by atomically replacing the old scene. Validate and archive the
        // identical bytes read from one open descriptor, even if another save happens.
        byte[] snapshot;
        try (InputStream input = Files.newInputStream(scene, LinkOption.NOFOLLOW_LINKS);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            copy(input, bytes, MAX_SCENE_BYTES, "scene3d.json");
            snapshot = bytes.toByteArray();
        }
        int version = validateScene(snapshot);
        try (OutputStream output = Files.newOutputStream(destination);
             ZipOutputStream zip = new ZipOutputStream(output)) {
            writeEntry(zip, "scene3d.json", new ByteArrayInputStream(snapshot), MAX_SCENE_BYTES);
            for (String[] mapping : version == 4 ? GRAPH_RUNTIME_FILES : BUNDLED_FILES) {
                try (InputStream input = assets.open(mapping[1])) {
                    writeEntry(zip, mapping[0], input, MAX_ASSET_BYTES);
                }
            }
        }
    }

    private static void writeEntry(ZipOutputStream zip, String name, InputStream input, long limit)
            throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        if (copy(input, zip, limit, name) == 0) {
            throw new IOException("Godot archive input is empty: " + name);
        }
        zip.closeEntry();
    }

    private static long copy(InputStream input, OutputStream output, long limit, String name)
            throws IOException {
        byte[] buffer = new byte[8192];
        long total = 0;
        for (int count; (count = input.read(buffer)) != -1; ) {
            if ((total += count) > limit) {
                throw new IOException("Godot archive input exceeds limit: " + name);
            }
            output.write(buffer, 0, count);
        }
        return total;
    }

    private static int validateScene(byte[] snapshot) throws IOException {
        try (JsonReader reader = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(snapshot), StandardCharsets.UTF_8.newDecoder()))) {
            reader.setStrictness(Strictness.STRICT);
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject() || reader.peek() != JsonToken.END_DOCUMENT) {
                throw new InvalidSceneException();
            }
            JsonObject scene = parsed.getAsJsonObject();
            int version = wholeNumber(scene.get("version"), 4);
            if (version == 4) {
                JsonObject graph = GodotSceneGraphValidator.parse(snapshot);
                if (Game3DBlockAstCodec.hasAuthoringBlock(graph)) throw new InvalidSceneException();
                GodotSceneCollectionArchive.requirePortable(graph);
                return version;
            }
            JsonElement cubesValue = scene.get("cubes");
            if (version < 1 || cubesValue == null || !cubesValue.isJsonArray()) {
                throw new InvalidSceneException();
            }
            JsonArray cubes = cubesValue.getAsJsonArray();
            if (cubes.size() > MAX_OBJECTS) throw new InvalidSceneException();
            Set<String> occupied = new HashSet<>();
            for (JsonElement cube : cubes) {
                if (!occupied.add(groundCell(cube, CUBE_LIMIT))) throw new InvalidSceneException();
            }
            if ((version == 2 || (version == 3 && scene.has("goal")))
                    && occupied.contains(groundCell(scene.get("goal"), GOAL_LIMIT))) {
                throw new InvalidSceneException();
            }
            if (version == 3) validateVersionThree(scene, occupied);
            return version;
        } catch (InvalidSceneException | GodotSceneCollectionArchive.UnsupportedModelException invalid) {
            throw invalid;
        } catch (IOException | JsonParseException | NumberFormatException malformed) {
            throw new InvalidSceneException();
        }
    }

    private static void validateVersionThree(JsonObject scene, Set<String> occupied)
            throws InvalidSceneException {
        if (!V3_FIELDS.containsAll(scene.keySet())) throw new InvalidSceneException();
        if (scene.has("shapes")) {
            JsonObject shapes = requireObject(scene.get("shapes"));
            for (Map.Entry<String, JsonElement> entry : shapes.entrySet()) {
                if (!occupied.contains(entry.getKey()) || !SHAPES.contains(requireString(entry.getValue()))) {
                    throw new InvalidSceneException();
                }
            }
        }
        if (scene.has("scripts")) {
            JsonObject scripts = requireObject(scene.get("scripts"));
            for (Map.Entry<String, JsonElement> event : scripts.entrySet()) {
                boolean start = "start".equals(event.getKey());
                if ((!start && !"goal".equals(event.getKey())) || !event.getValue().isJsonArray()) {
                    throw new InvalidSceneException();
                }
                JsonArray blocks = event.getValue().getAsJsonArray();
                if (blocks.size() > MAX_BLOCKS) throw new InvalidSceneException();
                for (JsonElement entry : blocks) {
                    validateBlock(requireObject(entry), start);
                }
            }
        }
    }

    private static void validateBlock(JsonObject block, boolean start) throws InvalidSceneException {
        String op = requireString(block.get("op"));
        if ("win".equals(op)) {
            if (!start || block.size() != 1) throw new InvalidSceneException();
            return;
        }
        if (block.size() != 2) throw new InvalidSceneException();
        String arg = requireString(block.get("arg"));
        boolean valid = switch (op) {
            case "move" -> DIRECTIONS.contains(arg);
            case "message" -> arg.codePointCount(0, arg.length()) <= MAX_MESSAGE_LENGTH;
            default -> false;
        };
        if (!valid) throw new InvalidSceneException();
    }

    private static JsonObject requireObject(JsonElement token) throws InvalidSceneException {
        if (token == null || !token.isJsonObject()) throw new InvalidSceneException();
        return token.getAsJsonObject();
    }

    private static String requireString(JsonElement token) throws InvalidSceneException {
        if (token == null || !token.isJsonPrimitive() || !token.getAsJsonPrimitive().isString()) {
            throw new InvalidSceneException();
        }
        return token.getAsString();
    }

    private static String groundCell(JsonElement xyz, int limit) throws InvalidSceneException {
        if (xyz == null || !xyz.isJsonArray()) throw new InvalidSceneException();
        JsonArray axes = xyz.getAsJsonArray();
        if (axes.size() != 3) throw new InvalidSceneException();
        int x = wholeNumber(axes.get(0), limit);
        if (wholeNumber(axes.get(1), 0) != 0) throw new InvalidSceneException();
        int z = wholeNumber(axes.get(2), limit);
        return x + ",0," + z;
    }

    private static int wholeNumber(JsonElement token, int limit) throws InvalidSceneException {
        if (token == null || !token.isJsonPrimitive() || !token.getAsJsonPrimitive().isNumber()) {
            throw new InvalidSceneException();
        }
        double number = token.getAsDouble();
        if (!Double.isFinite(number) || Math.abs(number) > limit || number != Math.floor(number)) {
            throw new InvalidSceneException();
        }
        return (int) number;
    }

    static final class InvalidSceneException extends IOException {
        InvalidSceneException() {
            super("A valid saved 3D scene is required");
        }
    }

    static final class MissingSceneException extends IOException {
        MissingSceneException() {
            super("A saved 3D scene is required");
        }
    }
}
