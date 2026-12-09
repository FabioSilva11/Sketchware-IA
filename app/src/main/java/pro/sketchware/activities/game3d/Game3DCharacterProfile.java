package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** Native preflight for the deliberately narrow, separate animated-character GLB profile. */
final class Game3DCharacterProfile {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final int MAX_JOINTS = 16, MAX_CLIPS = 8, MAX_KEYS = 128;
    private static final int MAX_JSON = 128 * 1024, MAX_VERTICES = 4096, MAX_ROWS = 128;
    private static final int MAGIC = 0x46546c67, JSON = 0x4e4f534a, BIN = 0x004e4942;
    private static final Pattern NAME = Pattern.compile("[A-Za-z][A-Za-z0-9_]{0,31}");
    private static final Set<String> ROOT = Set.of("asset", "scene", "scenes", "nodes", "meshes",
            "accessors", "bufferViews", "buffers", "materials", "textures", "images", "samplers", "skins", "animations");

    static boolean isClipName(String clip) { return clip != null && NAME.matcher(clip).matches(); }

    record Metadata(int joints, List<String> clips) {
        Metadata { clips = List.copyOf(clips); }
    }
    private record Rig(int joints, int binds) { }
    private record Data(int first, int count, int stride, int component, String type) {
        float value(ByteBuffer data, int i, int axis) { return data.getFloat(first + i * stride + axis * 4); }
        int joint(ByteBuffer data, int i, int axis) {
            int at = first + i * stride;
            return component == 5121 ? Byte.toUnsignedInt(data.get(at + axis))
                    : Short.toUnsignedInt(data.getShort(at + axis * 2));
        }
    }

    static Metadata validate(byte[] bytes) throws IOException {
        check(bytes != null && bytes.length >= 28 && bytes.length <= MAX_BYTES, "Tamanho GLB incompatível.");
        ByteBuffer src = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        check(src.getInt() == MAGIC && src.getInt() == 2 && src.getInt() == bytes.length, "Esperado GLB 2.");
        int length = src.getInt();
        check(src.getInt() == JSON && length > 0 && length <= MAX_JSON && length % 4 == 0
                && length <= src.remaining() - 8, "Bloco JSON GLB inválido.");
        JsonObject doc;
        try (JsonReader reader = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(bytes, 20, length),
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)))) {
            reader.setStrictness(Strictness.STRICT);
            doc = fields(read(reader, 0, new int[1]), ROOT);
            check(reader.peek() == JsonToken.END_DOCUMENT, "JSON com conteúdo extra.");
        } catch (IllegalStateException | NumberFormatException error) {
            throw new IOException("JSON GLB inválido.", error);
        }
        src.position(20 + length);
        int binarySize = src.getInt();
        check(src.getInt() == BIN && binarySize >= 4 && binarySize % 4 == 0 && binarySize == src.remaining(),
                "Esperado um único bloco binário interno.");
        ByteBuffer bin = src.slice().order(ByteOrder.LITTLE_ENDIAN);

        JsonArray accessors = array(doc.get("accessors"), 1, MAX_ROWS);
        JsonArray views = array(doc.get("bufferViews"), 1, MAX_ROWS);
        for (var entry : accessors) {
            var row = fields(entry, Set.of("bufferView", "byteOffset", "componentType", "count", "type", "min", "max"));
            int width = width(text(row.get("type")));
            for (String key : List.of("min", "max")) {
                if (!row.has(key)) continue;
                check(width != 16, "Limite incompatível com matriz de juntas.");
                for (var value : array(row.get(key), width, width)) number(value);
            }
        }
        for (var view : views) fields(view, Set.of("buffer", "byteOffset", "byteLength", "byteStride", "target"));
        Rig rig = rig(doc, accessors);
        JsonObject matrix = object(accessors.get(rig.binds()));
        check(!object(views.get(index(matrix.get("bufferView"), views))).has("byteStride"),
                "Matrizes de juntas devem ser compactas.");

        // Validate the unchanged shared geometry/images via an inert projection.
        // The static importer never sees animated content and stays unchanged.
        var projection = doc.deepCopy();
        projection.remove("animations");
        projection.remove("skins");
        projection.getAsJsonArray("nodes").get(1).getAsJsonObject().remove("skin");
        var flat = projection.getAsJsonArray("accessors").get(rig.binds()).getAsJsonObject();
        flat.addProperty("type", "VEC4");
        flat.addProperty("count", rig.joints() * 4);
        for (var p : primitives(projection)) {
            var attrs = object(object(p).get("attributes"));
            attrs.remove("JOINTS_0");
            attrs.remove("WEIGHTS_0");
        }
        Game3DModelAssets.validateGlb(project(projection, bin.asReadOnlyBuffer()));

        Data[] table = data(bin, accessors, views);
        binds(bin, table[rig.binds()]);
        weights(doc, bin, table, rig);
        return new Metadata(rig.joints(), clips(doc, bin, table, rig));
    }

    private static JsonElement read(JsonReader reader, int depth, int[] count) throws IOException {
        check(depth <= 24 && ++count[0] <= 20_000, "JSON de personagem complexo demais.");
        return switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                var obj = new JsonObject();
                reader.beginObject();
                while (reader.hasNext()) {
                    String key = reader.nextName();
                    check(!obj.has(key) && !key.equals("uri")
                            && !Set.of("extensions", "extensionsUsed", "extensionsRequired").contains(key),
                            "Chave duplicada, URI ou extensão não aceita.");
                    obj.add(key, read(reader, depth + 1, count));
                }
                reader.endObject();
                yield obj;
            }
            case BEGIN_ARRAY -> {
                var arr = new JsonArray();
                reader.beginArray();
                while (reader.hasNext()) arr.add(read(reader, depth + 1, count));
                reader.endArray();
                yield arr;
            }
            case NUMBER -> {
                var val = new JsonPrimitive(new java.math.BigDecimal(reader.nextString()));
                number(val);
                yield val;
            }
            case STRING -> new JsonPrimitive(reader.nextString());
            case BOOLEAN -> new JsonPrimitive(reader.nextBoolean());
            case NULL -> { reader.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IOException("JSON GLB incompleto.");
        };
    }

    private static byte[] project(JsonObject doc, ByteBuffer bin) {
        byte[] json = doc.toString().getBytes(StandardCharsets.UTF_8);
        int padded = (json.length + 3) & ~3;
        int length = 28 + padded + bin.remaining();
        var output = ByteBuffer.allocate(length).order(ByteOrder.LITTLE_ENDIAN);
        output.putInt(MAGIC).putInt(2).putInt(length).putInt(padded).putInt(JSON).put(json);
        for (int i = json.length; i < padded; i++) output.put((byte) ' ');
        output.putInt(bin.remaining()).putInt(BIN).put(bin);
        return output.array();
    }

    private static JsonArray primitives(JsonObject doc) throws IOException {
        var mesh = fields(array(doc.get("meshes"), 1, 1).get(0), Set.of("name", "primitives"));
        return array(mesh.get("primitives"), 1, 8);
    }

    private static Rig rig(JsonObject doc, JsonArray accessors) throws IOException {
        var scene = fields(array(doc.get("scenes"), 1, 1).get(0), Set.of("name", "nodes"));
        integer(array(scene.get("nodes"), 1, 1).get(0), 0, 0);
        optional(doc, "scene", 0, 0, 0);
        var nodes = array(doc.get("nodes"), 4, MAX_JOINTS + 2);
        var skin = fields(array(doc.get("skins"), 1, 1).get(0), Set.of("name", "skeleton", "joints", "inverseBindMatrices"));
        int skeleton = integer(skin.get("skeleton"), 2, nodes.size() - 1);
        int jointCount = nodes.size() - 2;
        var jointIds = new HashSet<Integer>();
        for (var entry : array(skin.get("joints"), jointCount, jointCount)) {
            check(jointIds.add(integer(entry, 2, nodes.size() - 1)), "Junta duplicada.");
        }
        int bind = index(skin.get("inverseBindMatrices"), accessors);
        var matrix = object(accessors.get(bind));
        check("MAT4".equals(text(matrix.get("type"))) && integer(matrix.get("componentType"), 5126, 5126) == 5126
                && integer(matrix.get("count"), jointCount, jointCount) == jointCount, "Matrizes de juntas inválidas.");

        var names = new HashSet<String>();
        int[] parents = new int[nodes.size()];
        Arrays.fill(parents, -1);
        for (int i = 0; i < nodes.size(); i++) {
            var node = fields(nodes.get(i), Set.of("name", "children", "mesh", "skin", "translation", "rotation", "scale"));
            check(names.add(name(node.get("name"))), "Nome de nó duplicado.");
            if (node.has("scale")) {
                for (var axis : array(node.get("scale"), 3, 3)) integer(axis, 1, 1);
            }
            if (node.has("translation")) {
                for (var axis : array(node.get("translation"), 3, 3)) {
                    check(Math.abs(number(axis)) <= 1000, "Posição de nó inválida.");
                }
            }
            if (node.has("rotation")) {
                double norm = 0;
                for (var axis : array(node.get("rotation"), 4, 4)) {
                    double v = number(axis);
                    norm += v * v;
                }
                check(Math.abs(norm - 1) <= .01, "Quaternion de nó inválido.");
            }
            if (i == 1) {
                integer(node.get("mesh"), 0, 0);
                integer(node.get("skin"), 0, 0);
                check(!node.has("children"), "A malha precisa ser uma folha.");
            } else check(!node.has("mesh") && !node.has("skin"), "Somente uma malha na pele.");
            if (node.has("children")) {
                for (var entry : array(node.get("children"), 0, MAX_JOINTS)) {
                    int child = integer(entry, 1, nodes.size() - 1);
                    check(child != i && parents[child] == -1, "Hierarquia do rig inválida.");
                    parents[child] = i;
                }
            }
        }
        check(parents[1] == 0 && parents[skeleton] == 0, "Malha e raiz do rig devem partir da cena.");
        for (int joint : jointIds) {
            int cursor = joint;
            int depth = 0;
            while (cursor != skeleton && cursor >= 0 && depth++ < MAX_JOINTS) cursor = parents[cursor];
            check(cursor == skeleton, "Junta fora do rig ou em ciclo.");
        }
        for (var entry : primitives(doc)) {
            var part = fields(entry, Set.of("attributes", "indices", "material", "mode"));
            for (var attr : object(part.get("attributes")).entrySet()) {
                check(index(attr.getValue(), accessors) != bind, "Matriz não pode ser atributo de vértice.");
            }
        }
        return new Rig(jointCount, bind);
    }

    private static Data[] data(ByteBuffer bin, JsonArray rows, JsonArray views) throws IOException {
        var table = new Data[rows.size()];
        long totalValues = 0;
        for (int i = 0; i < table.length; i++) {
            JsonObject row = object(rows.get(i));
            JsonObject view = object(views.get(index(row.get("bufferView"), views)));
            int offset = optional(view, "byteOffset", 0, bin.capacity(), 0);
            int length = integer(view.get("byteLength"), 1, bin.capacity() - offset);
            int space = optional(row, "byteOffset", 0, length, 0);
            int count = integer(row.get("count"), 1, 240_000);
            int component = integer(row.get("componentType"), 5120, 5126);
            int unit = switch (component) {
                case 5120, 5121 -> 1;
                case 5122, 5123 -> 2;
                case 5125, 5126 -> 4;
                default -> throw new IOException("Componente GLB inválido.");
            };
            String type = text(row.get("type"));
            int width = width(type);
            int packed = width * unit;
            int stride = optional(view, "byteStride", 4, 252, packed);
            check(stride >= packed && (offset + space) % unit == 0
                    && (long) space + (long) (count - 1) * stride + packed <= length, "Accessor fora do buffer.");
            totalValues += (long) count * width;
            check(totalValues <= 3L * 1024 * 1024, "Muitos valores GLB.");
            var item = new Data(offset + space, count, stride, component, type);
            if (component == 5126) {
                for (int r = 0; r < count; r++) for (int k = 0; k < width; k++) {
                    float value = item.value(bin, r, k);
                    check(Float.isFinite(value) && Math.abs(value) <= 10_000, "Valor binário não finito ou fora do limite.");
                }
            }
            table[i] = item;
        }
        return table;
    }

    private static void binds(ByteBuffer bin, Data m) throws IOException {
        for (int i = 0; i < m.count(); i++) {
            double a = m.value(bin, i, 0), b = m.value(bin, i, 4), c = m.value(bin, i, 8);
            double d = m.value(bin, i, 1), e = m.value(bin, i, 5), f = m.value(bin, i, 9);
            double g = m.value(bin, i, 2), h = m.value(bin, i, 6), j = m.value(bin, i, 10);
            double det = a * (e * j - f * h) - b * (d * j - f * g) + c * (d * h - e * g);
            check(Math.abs(det) >= .001 && Math.abs(det) <= 1000 && m.value(bin, i, 3) == 0
                    && m.value(bin, i, 7) == 0 && m.value(bin, i, 11) == 0 && m.value(bin, i, 15) == 1,
                    "Matriz de junta singular ou não afim.");
        }
    }

    private static void weights(JsonObject doc, ByteBuffer bin, Data[] table, Rig rig) throws IOException {
        int total = 0;
        for (var entry : primitives(doc)) {
            var attrs = object(object(entry).get("attributes"));
            var joints = table[integer(attrs.get("JOINTS_0"), 0, table.length - 1)];
            var weights = table[integer(attrs.get("WEIGHTS_0"), 0, table.length - 1)];
            var positions = table[integer(attrs.get("POSITION"), 0, table.length - 1)];
            total += positions.count();
            check(total <= MAX_VERTICES && joints.type().equals("VEC4")
                    && (joints.component() == 5121 || joints.component() == 5123)
                    && weights.type().equals("VEC4") && weights.component() == 5126
                    && joints.count() == positions.count() && weights.count() == positions.count(),
                    "Atributos de pele inválidos.");
            for (int i = 0; i < weights.count(); i++) {
                double sum = 0;
                for (int k = 0; k < 4; k++) {
                    float w = weights.value(bin, i, k);
                    check(joints.joint(bin, i, k) < rig.joints() && w >= 0 && w <= 1, "Índice ou peso de junta inválido.");
                    sum += w;
                }
                check(Math.abs(sum - 1) <= .001, "Pesos de juntas não somam 1.");
            }
        }
    }

    private static List<String> clips(JsonObject doc, ByteBuffer bin, Data[] table, Rig rig) throws IOException {
        var names = new ArrayList<String>();
        for (var entry : array(doc.get("animations"), 1, MAX_CLIPS)) {
            var clip = fields(entry, Set.of("name", "channels", "samplers"));
            String name = name(clip.get("name"));
            check(!names.contains(name), "Nome de clipe duplicado.");
            names.add(name);
            var channels = array(clip.get("channels"), 1, MAX_JOINTS);
            var samplers = array(clip.get("samplers"), channels.size(), channels.size());
            var usedSamples = new HashSet<Integer>();
            var usedBones = new HashSet<Integer>();
            for (var row : channels) {
                var channel = fields(row, Set.of("sampler", "target"));
                var target = fields(channel.get("target"), Set.of("node", "path"));
                int id = index(channel.get("sampler"), samplers);
                check(usedSamples.add(id) && usedBones.add(integer(target.get("node"), 2, rig.joints() + 1))
                        && "rotation".equals(text(target.get("path"))), "Trilha de juntas incompatível.");
                var sampler = fields(samplers.get(id), Set.of("input", "output", "interpolation"));
                if (sampler.has("interpolation")) {
                    check(Set.of("LINEAR", "STEP").contains(text(sampler.get("interpolation"))), "Interpolação incompatível.");
                }
                var times = table[integer(sampler.get("input"), 0, table.length - 1)];
                var values = table[integer(sampler.get("output"), 0, table.length - 1)];
                check(times.component() == 5126 && times.type().equals("SCALAR") && values.component() == 5126
                        && values.type().equals("VEC4") && times.count() >= 2 && times.count() <= MAX_KEYS
                        && times.count() == values.count(), "Chaves de clipe incompatíveis.");
                double before = -1;
                for (int n = 0; n < times.count(); n++) {
                    double time = times.value(bin, n, 0);
                    check(time >= 0 && time > before && time <= 12, "Tempo de clipe inválido.");
                    before = time;
                    double norm = 0;
                    for (int k = 0; k < 4; k++) {
                        double v = values.value(bin, n, k);
                        norm += v * v;
                    }
                    check(Math.abs(norm - 1) <= .01, "Quaternion de clipe inválido.");
                }
            }
        }
        return names;
    }

    private static int width(String type) throws IOException {
        return switch (type) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4" -> 4;
            case "MAT4" -> 16;
            default -> throw new IOException("Tipo GLB incompatível.");
        };
    }

    private static JsonObject object(JsonElement value) throws IOException {
        check(value != null && value.isJsonObject(), "Objeto GLB ausente ou inválido.");
        return value.getAsJsonObject();
    }

    private static JsonObject fields(JsonElement value, Set<String> allowed) throws IOException {
        var object = object(value);
        check(allowed.containsAll(object.keySet()), "Campo GLB incompatível.");
        return object;
    }

    private static JsonArray array(JsonElement value, int min, int max) throws IOException {
        check(value != null && value.isJsonArray(), "Tabela GLB ausente ou inválida.");
        var array = value.getAsJsonArray();
        check(array.size() >= min && array.size() <= max, "Contagem GLB excede o limite.");
        return array;
    }

    private static int index(JsonElement value, JsonArray table) throws IOException {
        return integer(value, 0, table.size() - 1);
    }

    private static String text(JsonElement value) throws IOException {
        check(value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString(), "Texto GLB inválido.");
        return value.getAsString();
    }

    private static String name(JsonElement value) throws IOException {
        String name = text(value);
        check(NAME.matcher(name).matches(), "Nome de nó ou clipe incompatível.");
        return name;
    }

    private static double number(JsonElement value) throws IOException {
        check(value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber(), "Número GLB inválido.");
        double result = value.getAsDouble();
        check(Double.isFinite(result), "Número GLB não finito.");
        return result;
    }

    private static int optional(JsonObject row, String key, int lo, int hi, int fallback) throws IOException {
        return row.has(key) ? integer(row.get(key), lo, hi) : fallback;
    }

    private static int integer(JsonElement value, int lo, int hi) throws IOException {
        number(value);
        try {
            int i = value.getAsBigDecimal().intValueExact();
            check(i >= lo && i <= hi, "Inteiro GLB fora do limite.");
            return i;
        } catch (ArithmeticException e) {
            throw new IOException("Esperado inteiro GLB.", e);
        }
    }

    private static void check(boolean ok, String message) throws IOException {
        if (!ok) throw new IOException(message);
    }

    private Game3DCharacterProfile() {}
}
