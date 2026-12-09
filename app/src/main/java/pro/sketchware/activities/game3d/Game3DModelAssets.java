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
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Content-addressed, project-local storage for a deliberately bounded static GLB 2 profile. */
final class Game3DModelAssets {
    static final String DIRECTORY = "game3d-models";
    static final int MAX_BYTES = 8 * 1024 * 1024;
    static final int MAX_NODES = 128;
    static final int MAX_VERTICES = 80_000;
    static final int MAX_INDICES = 240_000;
    static final int MAX_IMAGE_DIMENSION = 2_048;
    static final int MAX_IMAGE_PIXELS = 4 * 1024 * 1024;
    private static final int MAX_JSON = 1024 * 1024;
    private static final int MAX_VIEWS = 512;
    private static final int MAX_DEPTH = 16;
    private static final int MAX_IMAGES = 8;
    private static final int GLB_MAGIC = 0x46546c67, JSON_CHUNK = 0x4e4f534a, BIN_CHUNK = 0x004e4942;
    private static final int MAX_NAME_BYTES = 256 + 4;
    private static final Pattern ID = Pattern.compile("[0-9a-f]{64}");
    private static final Set<String> ATTRIBUTE_NAMES = Set.of("POSITION", "NORMAL", "TANGENT", "TEXCOORD_0", "TEXCOORD_1", "COLOR_0");

    record Asset(String id, String displayName, Path path, int size) { }
    private record BufferView(int offset, int length, int stride) { }
    private record Accessor(int offset, int count, int stride, int component, int width, String type) { }

    private final Path project;

    Game3DModelAssets(Path projectDirectory) {
        this.project = projectDirectory.toAbsolutePath().normalize();
    }

    /** Does not close caller-owned streams. Invalid content never creates or overwrites an asset. */
    Asset importGlb(InputStream source, String displayName) throws IOException {
        byte[] bytes = readBounded(source);
        validateGlb(bytes);
        String id = digest(bytes);
        Path directory = directory(true);
        Path target = directory.resolve(id + ".glb");
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
            readVerified(target, id);
        } else {
            Path temporary = Files.createTempFile(directory, ".import-", ".tmp");
            try {
                Files.write(temporary, bytes);
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(temporary);
            }
        }
        String label = displayName(displayName);
        rememberLabel(directory, id, label);
        return new Asset(id, label, target, bytes.length);
    }

    /** Lists only models owned by this project. Contents are verified on selection, not while scrolling. */
    List<Asset> list() throws IOException {
        Path directory = project.resolve(DIRECTORY);
        check(Files.isDirectory(project, LinkOption.NOFOLLOW_LINKS), "Pasta do projeto inválida.");
        if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) return List.of();
        directory = directory(false);
        List<Asset> result = new ArrayList<>();
        try (var entries = Files.newDirectoryStream(directory, "*.glb")) {
            for (Path path : entries) {
                String name = path.getFileName().toString();
                String id = name.substring(0, name.length() - 4);
                if (!isAssetId(id)) continue;
                BasicFileAttributes attrs;
                try {
                    attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (NoSuchFileException removed) {
                    continue;
                }
                long length = attrs.size();
                if (attrs.isRegularFile() && length >= 28 && length <= MAX_BYTES) {
                    result.add(new Asset(id, readLabel(directory, id), path, (int) length));
                }
            }
        } catch (java.nio.file.DirectoryIteratorException error) {
            throw error.getCause();
        }
        result.sort(Comparator.comparing(Asset::displayName, String.CASE_INSENSITIVE_ORDER).thenComparing(Asset::id));
        return List.copyOf(result);
    }

    Asset loadForPlacement(String id) throws IOException {
        assetId(id);
        Path directory = directory(false);
        Path path = directory.resolve(id + ".glb");
        int bytes = readVerified(path, id).length;
        return new Asset(id, readLabel(directory, id), path, bytes);
    }

    private static void rememberLabel(Path directory, String id, String label) {
        Path target = directory.resolve(id + ".name");
        try {
            if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) return;
            Path stage = Files.createTempFile(directory, ".model-name-", ".tmp");
            try {
                // Retain the extension so re-sanitizing a name ending in ".glb" is lossless.
                Files.write(stage, (label + ".glb").getBytes(StandardCharsets.UTF_8));
                Files.move(stage, target, StandardCopyOption.ATOMIC_MOVE);
            } finally {
                Files.deleteIfExists(stage);
            }
        } catch (IOException | SecurityException ignored) {
            // The label is optional. A valid, committed model remains usable by its hash.
        }
    }

    private static String readLabel(Path directory, String id) {
        Path path = directory.resolve(id + ".name");
        if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            try (InputStream stream = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
                byte[] buffer = new byte[MAX_NAME_BYTES + 1];
                int count = 0;
                while (count < buffer.length) {
                    int n = stream.read(buffer, count, buffer.length - count);
                    if (n <= 0) break;
                    count += n;
                }
                if (count > 0 && count <= MAX_NAME_BYTES) {
                    String label = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(buffer, 0, count)).toString();
                    return displayName(label);
                }
            } catch (IOException | SecurityException ignored) {
                // A missing or damaged label never hides a model from the library.
            }
        }
        return "Modelo " + id.substring(0, 8);
    }

    /** A successful lookup proves both the address and the current contents, not just the filename. */
    Path find(String id) throws IOException {
        assetId(id);
        Path path = directory(false).resolve(id + ".glb");
        readVerified(path, id);
        return path;
    }

    /** Prefer this to reopening find() when emitting a verified archive entry. */
    byte[] read(String id) throws IOException {
        assetId(id);
        return readVerified(directory(false).resolve(id + ".glb"), id);
    }

    /** Godot receives a validated blob or an empty buffer, never a user-controlled path. */
    static byte[] renderBytes(Game3DModelAssets store, String id) {
        if (store == null || !isAssetId(id)) return new byte[0];
        try {
            return store.read(id);
        } catch (IOException | SecurityException unavailable) {
            return new byte[0];
        }
    }

    private Path directory(boolean create) throws IOException {
        check(Files.isDirectory(project, LinkOption.NOFOLLOW_LINKS), "Pasta do projeto inválida.");
        // Existing parents are controlled by the validated project ID. Refuse a redirected project/store.
        Path directory = project.resolve(DIRECTORY);
        if (create && !Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
            try { Files.createDirectory(directory); }
            catch (java.nio.file.FileAlreadyExistsException concurrent) { /* verify below */ }
        }
        check(Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS), "Pasta de modelos inválida.");
        return directory;
    }

    private static byte[] readVerified(Path path, String id) throws IOException {
        check(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS), "Modelo não encontrado.");
        byte[] bytes;
        try (InputStream input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) {
            bytes = readBounded(input);
        }
        check(id.equals(digest(bytes)), "O arquivo do modelo não corresponde ao seu identificador.");
        validateGlb(bytes);
        return bytes;
    }

    private static byte[] readBounded(InputStream input) throws IOException {
        check(input != null, "Sem arquivo para importar.");
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        while (true) {
            int count = input.read(buffer);
            if (count < 0) break;
            if (count == 0) {
                int value = input.read();
                if (value < 0) break;
                check(result.size() < MAX_BYTES, "O modelo excede 8 MiB.");
                result.write(value);
                continue;
            }
            check(result.size() <= MAX_BYTES - count, "O modelo excede 8 MiB.");
            result.write(buffer, 0, count);
        }
        return result.toByteArray();
    }

    static boolean isAssetId(String id) { return id != null && ID.matcher(id).matches(); }

    private static void assetId(String id) throws IOException {
        check(isAssetId(id), "Identificador de modelo inválido.");
    }

    private static String digest(byte[] bytes) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(bytes);
            char[] hex = "0123456789abcdef".toCharArray();
            StringBuilder result = new StringBuilder(64);
            for (byte value : hash) {
                result.append(hex[(value & 0xff) >>> 4]).append(hex[value & 15]);
            }
            return result.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static String displayName(String proposed) {
        if (proposed == null) return "Modelo 3D";
        String value = Normalizer.normalize(proposed.replace('\\', '/'), Normalizer.Form.NFC);
        value = value.substring(value.lastIndexOf('/') + 1)
                .replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}]", "").trim();
        if (value.toLowerCase(java.util.Locale.ROOT).endsWith(".glb")) value = value.substring(0, value.length() - 4).trim();
        if (value.isEmpty() || ".".equals(value) || "..".equals(value)) return "Modelo 3D";
        return value.codePointCount(0, value.length()) <= 64 ? value : value.substring(0, value.offsetByCodePoints(0, 64));
    }

    static void validateGlb(byte[] bytes) throws IOException {
        check(bytes != null && bytes.length >= 28 && bytes.length <= MAX_BYTES, "Tamanho GLB inválido.");
        ByteBuffer stream = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        check(stream.getInt() == GLB_MAGIC && stream.getInt() == 2 && stream.getInt() == bytes.length, "Esperado GLB versão 2.");
        int jsonLength = stream.getInt();
        check(stream.getInt() == JSON_CHUNK && jsonLength > 0 && jsonLength <= MAX_JSON
                && jsonLength % 4 == 0 && jsonLength <= stream.remaining() - 8, "Bloco JSON GLB inválido.");
        int binaryAt = stream.position() + jsonLength;
        JsonObject model;
        try (JsonReader reader = new JsonReader(new InputStreamReader(
                new ByteArrayInputStream(bytes, stream.position(), jsonLength),
                StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)))) {
            reader.setStrictness(Strictness.STRICT);
            model = object(readJson(reader, 0, new int[]{0}));
            check(reader.peek() == JsonToken.END_DOCUMENT, "Conteúdo inesperado no JSON GLB.");
        } catch (IllegalStateException malformed) {
            throw new IOException("JSON GLB inválido.", malformed);
        }
        stream.position(binaryAt);
        int binaryLength = stream.getInt();
        check(stream.getInt() == BIN_CHUNK && binaryLength > 0 && binaryLength % 4 == 0
                && binaryLength == stream.remaining(), "Bloco binário GLB inválido.");
        ByteBuffer data = stream.slice().order(ByteOrder.LITTLE_ENDIAN);
        check("2.0".equals(text(object(model.get("asset")).get("version"))), "Versão glTF incompatível.");
        for (String excluded : new String[]{"animations", "skins", "cameras"}) {
            check(table(model, excluded, 0).isEmpty(), "O importador inicial aceita apenas modelos estáticos.");
        }
        JsonArray buffers = table(model, "buffers", 1);
        check(buffers.size() == 1, "O GLB deve ter um único buffer interno.");
        int declared = number(object(buffers.get(0)).get("byteLength"), 1, binaryLength);
        check(binaryLength - declared <= 3, "Comprimento do buffer glTF inconsistente.");
        for (int i = declared; i < binaryLength; i++) check(data.get(i) == 0, "Padding binário GLB inválido.");
        BufferView[] views = views(table(model, "bufferViews", MAX_VIEWS), declared);
        Accessor[] accessors = accessors(table(model, "accessors", MAX_VIEWS), views, data);
        JsonArray meshes = table(model, "meshes", MAX_NODES);
        check(!meshes.isEmpty(), "O GLB não contém malha.");
        validateTextures(model, data, views);
        validateMeshes(meshes, accessors, model, data);
        validateNodes(model, meshes.size());
    }

    private static JsonElement readJson(JsonReader input, int depth, int[] count) throws IOException {
        check(depth <= 32 && ++count[0] <= 40_000, "Estrutura GLB complexa demais.");
        return switch (input.peek()) {
            case BEGIN_OBJECT -> {
                JsonObject object = new JsonObject();
                input.beginObject();
                while (input.hasNext()) {
                    String key = input.nextName();
                    check(!object.has(key) && key.length() <= 128 && !"uri".equals(key),
                            "O GLB contém campos duplicados ou arquivos externos.");
                    JsonElement value = readJson(input, depth + 1, count);
                    if ("extensions".equals(key) || "extensionsUsed".equals(key) || "extensionsRequired".equals(key)) {
                        check(value.isJsonArray() && value.getAsJsonArray().isEmpty()
                                || value.isJsonObject() && value.getAsJsonObject().size() == 0,
                                "Extensões e compressão glTF não disponíveis neste importador.");
                    }
                    object.add(key, value);
                }
                input.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                JsonArray array = new JsonArray();
                input.beginArray();
                while (input.hasNext()) array.add(readJson(input, depth + 1, count));
                input.endArray();
                yield array;
            }
            case STRING -> {
                String value = input.nextString();
                check(value.length() <= 4096, "Texto glTF grande demais.");
                yield new JsonPrimitive(value);
            }
            case NUMBER -> {
                String token = input.nextString();
                check(token.length() <= 48, "Número glTF inválido.");
                double value;
                try { value = Double.parseDouble(token); }
                catch (NumberFormatException invalid) { throw new IOException("Número glTF inválido.", invalid); }
                check(Double.isFinite(value), "Número glTF inválido.");
                yield new JsonPrimitive(value);
            }
            case BOOLEAN -> new JsonPrimitive(input.nextBoolean());
            case NULL -> { input.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IOException("JSON GLB inválido.");
        };
    }

    private static BufferView[] views(JsonArray tables, int declared) throws IOException {
        BufferView[] result = new BufferView[tables.size()];
        for (int i = 0; i < result.length; i++) {
            JsonObject row = object(tables.get(i));
            number(row.get("buffer"), 0, 0);
            int offset = opt(row, "byteOffset", 0, declared, 0);
            int length = number(row.get("byteLength"), 1, declared - offset);
            int stride = opt(row, "byteStride", 4, 252, 0);
            check(stride % 4 == 0, "Stride glTF desalinhado.");
            result[i] = new BufferView(offset, length, stride);
        }
        return result;
    }

    private static Accessor[] accessors(JsonArray table, BufferView[] views, ByteBuffer data) throws IOException {
        Accessor[] result = new Accessor[table.size()];
        long scannedFloats = 0;
        for (int i = 0; i < result.length; i++) {
            JsonObject row = object(table.get(i));
            check(!row.has("sparse"), "Accessors esparsos não disponíveis.");
            BufferView view = views[number(row.get("bufferView"), 0, views.length - 1)];
            int offset = opt(row, "byteOffset", 0, view.length(), 0);
            int count = number(row.get("count"), 1, MAX_INDICES);
            int component = number(row.get("componentType"), 5120, 5126);
            int componentBytes = switch (component) {
                case 5120, 5121 -> 1;
                case 5122, 5123 -> 2;
                case 5125, 5126 -> 4;
                default -> throw new IOException("Componente glTF não suportado.");
            };
            String type = text(row.get("type"));
            int components = switch (type) {
                case "SCALAR" -> 1;
                case "VEC2" -> 2;
                case "VEC3" -> 3;
                case "VEC4" -> 4;
                default -> throw new IOException("Accessor glTF não suportado.");
            };
            int width = componentBytes * components;
            int stride = view.stride() == 0 ? width : view.stride();
            check((view.offset() + offset) % componentBytes == 0 && stride >= width
                    && (long) offset + (long) stride * (count - 1) + width <= view.length(), "Accessor GLB fora do buffer.");
            int start = view.offset() + offset;
            if (component == 5126) {
                scannedFloats += (long) count * components;
                check(scannedFloats <= 2L * 1024 * 1024, "Malha glTF complexa demais.");
                for (int j = 0; j < count; j++) {
                    for (int k = 0; k < components; k++) {
                        float value = data.getFloat(start + j * stride + k * 4);
                        check(Float.isFinite(value) && Math.abs(value) <= 1_000_000, "Vértice glTF fora dos limites.");
                    }
                }
            }
            result[i] = new Accessor(start, count, stride, component, width, type);
        }
        return result;
    }

    private static void validateTextures(JsonObject model, ByteBuffer data, BufferView[] views) throws IOException {
        JsonArray images = table(model, "images", MAX_IMAGES);
        JsonArray textures = table(model, "textures", MAX_IMAGES);
        JsonArray samplers = table(model, "samplers", MAX_IMAGES);
        long pixels = 0;
        for (JsonElement element : images) {
            JsonObject image = object(element);
            BufferView view = views[number(image.get("bufferView"), 0, views.length - 1)];
            check(view.stride() == 0, "Imagem GLB com stride inválido.");
            String mime = text(image.get("mimeType"));
            ByteBuffer imageBytes = data.duplicate();
            imageBytes.position(view.offset()).limit(view.offset() + view.length());
            ByteBuffer payload = imageBytes.slice().order(ByteOrder.BIG_ENDIAN);
            pixels += switch (mime) {
                case "image/png" -> png(payload);
                case "image/jpeg" -> jpeg(payload);
                default -> throw new IOException("A textura embutida deve ser PNG ou JPEG.");
            };
            check(pixels <= MAX_IMAGE_PIXELS, "Texturas GLB grandes demais.");
        }
        for (JsonElement element : textures) {
            JsonObject texture = object(element);
            number(texture.get("source"), 0, images.size() - 1);
            opt(texture, "sampler", 0, samplers.size() - 1, -1);
        }
        for (JsonElement element : table(model, "materials", 32)) {
            JsonObject row = object(element);
            for (String key : new String[]{"normalTexture", "occlusionTexture", "emissiveTexture"}) {
                if (row.has(key)) textureIndex(row.get(key), textures.size());
            }
            if (row.has("pbrMetallicRoughness")) {
                JsonObject pbr = object(row.get("pbrMetallicRoughness"));
                for (String key : new String[]{"baseColorTexture", "metallicRoughnessTexture"}) {
                    if (pbr.has(key)) textureIndex(pbr.get(key), textures.size());
                }
            }
        }
    }

    private static void textureIndex(JsonElement value, int total) throws IOException {
        JsonObject info = object(value);
        number(info.get("index"), 0, total - 1);
        opt(info, "texCoord", 0, 1, 0);
    }

    private static long png(ByteBuffer png) throws IOException {
        check(png.remaining() >= 45 && png.getLong() == 0x89504e470d0a1a0aL, "PNG embutido inválido.");
        boolean imageData = false, endedData = false;
        long pixels = 0;
        int rows = 0, scanline = 0;
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        while (png.remaining() >= 12) {
            int length = png.getInt();
            check(length >= 0 && length <= png.remaining() - 8, "Chunk PNG inválido.");
            int typeAt = png.position();
            int type = png.getInt();
            int start = png.position();
            if (pixels == 0) {
                check(type == 0x49484452 && length == 13, "Cabeçalho PNG inválido.");
                int width = png.getInt();
                rows = png.getInt();
                pixels = imagePixels(width, rows);
                int depth = png.get() & 255, color = png.get() & 255;
                check(depth == 8 && (color == 0 || color == 2 || color == 3 || color == 4 || color == 6)
                        && png.get() == 0 && png.get() == 0 && png.get() == 0, "Formato PNG não suportado.");
                int channels = switch (color) { case 0, 3 -> 1; case 2 -> 3; case 4 -> 2; default -> 4; };
                scanline = width * channels + 1;
            } else if (type == 0x49444154) { // IDAT
                check(!endedData && length > 0, "Dados PNG inválidos.");
                imageData = true;
                packed.write(png.array(), png.arrayOffset() + start, length);
            } else if (type != 0x49454e44) { // only bounded, plain ancillary metadata
                check(type == 0x504c5445 || type == 0x74524e53 || type == 0x73524742 || type == 0x67414d41
                        || type == 0x6348524d || type == 0x70485973, "PNG contém chunk não suportado.");
                endedData = imageData;
            }
            png.position(start + length);
            long expected = Integer.toUnsignedLong(png.getInt());
            CRC32 crc = new CRC32();
            ByteBuffer crcBytes = png.duplicate();
            crcBytes.position(typeAt).limit(start + length);
            crc.update(crcBytes);
            check(crc.getValue() == expected, "CRC da textura PNG inválido.");
            if (type == 0x49454e44) {
                check(length == 0 && imageData && !png.hasRemaining(), "Fim PNG inválido.");
                verifyPngRows(packed.toByteArray(), scanline, rows);
                return pixels;
            }
        }
        throw new IOException("PNG embutido incompleto.");
    }

    private static void verifyPngRows(byte[] compressed, int scanline, int rows) throws IOException {
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed);
            int expected = scanline * rows, total = 0;
            byte[] output = new byte[8192];
            while (!inflater.finished()) {
                int count = inflater.inflate(output);
                check(count > 0 || inflater.finished(), "Dados PNG inválidos.");
                check(total <= expected - count, "PNG descompactado excede o tamanho da imagem.");
                int firstRow = (scanline - total % scanline) % scanline;
                for (int offset = firstRow; offset < count; offset += scanline) {
                    check((output[offset] & 255) <= 4, "Filtro PNG inválido.");
                }
                total += count;
            }
            check(total == expected && inflater.getRemaining() == 0, "Comprimento descompactado PNG inválido.");
        } catch (DataFormatException corrupted) {
            throw new IOException("Dados PNG inválidos.", corrupted);
        } finally {
            inflater.end();
        }
    }

    private static long jpeg(ByteBuffer jpeg) throws IOException {
        check(jpeg.remaining() >= 22 && (jpeg.getShort() & 0xffff) == 0xffd8
                && (jpeg.getShort(jpeg.limit() - 2) & 0xffff) == 0xffd9, "JPEG embutido inválido.");
        long pixels = 0;
        while (jpeg.remaining() >= 4) {
            check((jpeg.get() & 255) == 0xff, "Marcador JPEG inválido.");
            int marker = jpeg.get() & 255;
            while (marker == 255 && jpeg.hasRemaining()) marker = jpeg.get() & 255;
            check(jpeg.remaining() >= 2 && marker != 0 && marker != 0xd8 && marker != 0xd9, "Marcador JPEG inválido.");
            int length = jpeg.getShort() & 0xffff;
            check(length >= 2 && length - 2 <= jpeg.remaining(), "Segmento JPEG inválido.");
            int offset = jpeg.position();
            if (marker == 0xc0) { // baseline only
                check(pixels == 0 && length >= 11 && (jpeg.get() & 255) == 8, "JPEG não é baseline de 8 bits.");
                int h = jpeg.getShort() & 0xffff, w = jpeg.getShort() & 0xffff;
                int bands = jpeg.get() & 255;
                check((bands == 1 || bands == 3) && length == 8 + 3 * bands, "Canais JPEG inválidos.");
                pixels = imagePixels(w, h);
            } else if (marker == 0xda) {
                check(pixels > 0 && jpeg.remaining() > length, "JPEG sem dados de imagem.");
                return pixels;
            } else {
                check(marker >= 0xe0 && marker <= 0xef || marker == 0xdb || marker == 0xc4
                        || marker == 0xdd || marker == 0xfe, "Segmento JPEG não suportado.");
            }
            jpeg.position(offset + length - 2);
        }
        throw new IOException("JPEG embutido incompleto.");
    }

    private static long imagePixels(int width, int height) throws IOException {
        check(width >= 1 && height >= 1 && width <= MAX_IMAGE_DIMENSION && height <= MAX_IMAGE_DIMENSION,
                "Textura GLB excede 2048 px por eixo.");
        return (long) width * height;
    }

    private static void validateMeshes(JsonArray meshes, Accessor[] accessors, JsonObject model, ByteBuffer data) throws IOException {
        int materialCount = table(model, "materials", 32).size();
        long vertices = 0, indexCount = 0;
        int primitiveCount = 0;
        for (JsonElement element : meshes) {
            JsonObject mesh = object(element);
            JsonArray primitives = table(mesh, "primitives", MAX_NODES);
            check(!primitives.isEmpty() && !mesh.has("weights"), "Malha GLB inválida.");
            for (JsonElement part : primitives) {
                check(++primitiveCount <= MAX_NODES, "O GLB tem primitivas demais.");
                JsonObject primitive = object(part);
                opt(primitive, "mode", 4, 4, 4); // triangles only
                opt(primitive, "material", 0, materialCount - 1, -1);
                check(!primitive.has("targets"), "Morph targets não disponíveis no importador estático.");
                JsonObject attributes = object(primitive.get("attributes"));
                check(ATTRIBUTE_NAMES.containsAll(attributes.keySet()), "Atributo de vértice GLB não disponível.");
                Accessor position = accessors[number(attributes.get("POSITION"), 0, accessors.length - 1)];
                check(position.component() == 5126 && "VEC3".equals(position.type()), "Posições de vértice GLB inválidas.");
                vertices += position.count();
                check(vertices <= MAX_VERTICES, "O modelo excede 80 mil vértices.");
                for (var attribute : attributes.entrySet()) {
                    Accessor accessor = accessors[number(attribute.getValue(), 0, accessors.length - 1)];
                    check(accessor.count() == position.count() && validVertexAttribute(attribute.getKey(), accessor),
                            "Tipo ou contagem de atributo GLB incompatível.");
                }
                if (primitive.has("indices")) {
                    Accessor index = accessors[number(primitive.get("indices"), 0, accessors.length - 1)];
                    check("SCALAR".equals(index.type()) && index.count() % 3 == 0 && index.width() == index.stride()
                            && (index.component() == 5121 || index.component() == 5123 || index.component() == 5125), "Índices GLB inválidos.");
                    indexCount += index.count();
                    check(indexCount <= MAX_INDICES, "O modelo excede 240 mil índices.");
                    for (int i = 0; i < index.count(); i++) {
                        int at = index.offset() + i * index.stride();
                        long entry = switch (index.component()) {
                            case 5121 -> data.get(at) & 255;
                            case 5123 -> data.getShort(at) & 0xffff;
                            default -> Integer.toUnsignedLong(data.getInt(at));
                        };
                        check(entry < position.count(), "Índice GLB aponta fora da malha.");
                    }
                } else {
                    check(position.count() % 3 == 0, "O GLB não forma triângulos completos.");
                }
            }
        }
    }

    private static boolean validVertexAttribute(String name, Accessor accessor) {
        boolean fraction = accessor.component() == 5126;
        boolean unsigned = accessor.component() == 5121 || accessor.component() == 5123;
        return switch (name) {
            case "POSITION", "NORMAL" -> fraction && "VEC3".equals(accessor.type());
            case "TANGENT" -> fraction && "VEC4".equals(accessor.type());
            case "TEXCOORD_0", "TEXCOORD_1" -> (fraction || unsigned) && "VEC2".equals(accessor.type());
            case "COLOR_0" -> (fraction || unsigned) && ("VEC3".equals(accessor.type()) || "VEC4".equals(accessor.type()));
            default -> false;
        };
    }

    private static void validateNodes(JsonObject model, int meshCount) throws IOException {
        JsonArray nodes = table(model, "nodes", MAX_NODES);
        JsonArray scenes = table(model, "scenes", 1);
        check(!nodes.isEmpty() && scenes.size() == 1, "O GLB deve conter uma cena.");
        opt(model, "scene", 0, 0, 0);
        int[] visited = new int[nodes.size()];
        boolean[] meshesUsed = new boolean[meshCount];
        for (JsonElement value : table(object(scenes.get(0)), "nodes", MAX_NODES)) {
            visitNode(number(value, 0, visited.length - 1), nodes, visited, meshesUsed, 0);
        }
        boolean found = false;
        for (boolean used : meshesUsed) found |= used;
        check(found, "Cena GLB sem malha visível.");
        for (int state : visited) check(state == 1, "O GLB tem nós fora de sua cena.");
    }

    private static void visitNode(int index, JsonArray nodes, int[] visited, boolean[] meshesUsed, int depth) throws IOException {
        check(depth <= MAX_DEPTH && visited[index] == 0, "Hierarquia GLB cíclica, compartilhada ou profunda demais.");
        visited[index] = 1;
        JsonObject node = object(nodes.get(index));
        check(!node.has("skin") && !node.has("camera") && !node.has("weights"), "Nó GLB não suportado.");
        if (node.has("mesh")) {
            int mesh = number(node.get("mesh"), 0, meshesUsed.length - 1);
            check(!meshesUsed[mesh], "Instâncias repetidas de malha GLB não suportadas.");
            meshesUsed[mesh] = true;
        }
        for (String key : new String[]{"translation", "rotation", "scale", "matrix"}) {
            if (!node.has(key)) continue;
            int length = "matrix".equals(key) ? 16 : "rotation".equals(key) ? 4 : 3;
            JsonArray vector = table(node, key, length);
            check(vector.size() == length, "Transformação GLB inválida.");
            for (JsonElement entry : vector) {
                check(entry.isJsonPrimitive() && entry.getAsJsonPrimitive().isNumber()
                        && Math.abs(entry.getAsDouble()) <= 10_000, "Transformação GLB fora dos limites.");
            }
        }
        for (JsonElement child : table(node, "children", MAX_NODES)) {
            visitNode(number(child, 0, visited.length - 1), nodes, visited, meshesUsed, depth + 1);
        }
    }

    private static JsonObject object(JsonElement value) throws IOException {
        check(value != null && value.isJsonObject(), "Objeto JSON GLB inválido.");
        return value.getAsJsonObject();
    }

    private static JsonArray table(JsonObject parent, String name, int limit) throws IOException {
        JsonElement value = parent.get(name);
        if (value == null) return new JsonArray();
        check(value.isJsonArray() && value.getAsJsonArray().size() <= limit, "Tabela GLB inválida: " + name);
        return value.getAsJsonArray();
    }

    private static String text(JsonElement value) throws IOException {
        check(value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString(), "Texto GLB inválido.");
        return value.getAsString();
    }

    private static int opt(JsonObject object, String field, int min, int max, int fallback) throws IOException {
        return object.has(field) ? number(object.get(field), min, max) : fallback;
    }

    private static int number(JsonElement value, int min, int max) throws IOException {
        check(value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber(), "Número GLB ausente.");
        double n = value.getAsDouble();
        check(n >= min && n <= max && n == Math.rint(n), "Número GLB fora dos limites.");
        return (int) n;
    }

    private static void check(boolean accepted, String reason) throws IOException {
        if (!accepted) throw new IOException(reason);
    }
}
