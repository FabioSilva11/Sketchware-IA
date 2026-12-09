package pro.sketchware.activities.game3d;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/** Local authoring-only block checkpoints, never part of a project scene, preview, or ZIP. */
final class Game3DBlockDraftStore {
    private static final String FORMAT = "sketchware-3d-block-checkpoint";
    private static final int VERSION = 1;
    private static final int MAX_PAYLOAD_BYTES = 180_000;
    // JSON escapes for quotes, backslashes, and Gson's two JavaScript line separators.
    private static final int MAX_FILE_BYTES = MAX_PAYLOAD_BYTES * 2 + 1_024;
    private static final int MAX_DEPTH = 32;
    private static final int MAX_NODES = 16_384;
    private static final Pattern PROJECT = Pattern.compile("[0-9]{1,18}");
    private static final Pattern HASH = Pattern.compile("[a-f0-9]{64}");
    private static final Pattern GENERATION = Pattern.compile("[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");
    private static final Set<String> FIELDS = Set.of("format", "version", "project", "scene", "event",
            "base", "generation", "workspace", "integrity");
    private static final Object IN_PROCESS_LOCK = new Object();
    private final Path directory;

    Game3DBlockDraftStore(Path existingPrivateRoot) {
        directory = Objects.requireNonNull(existingPrivateRoot).toAbsolutePath().normalize().resolve("game-3d-block-drafts");
    }

    record Scope(String projectId, int sceneId, String event) {
        Scope {
            if (projectId == null || !PROJECT.matcher(projectId).matches() || sceneId <= 0
                    || event == null || Game3DBlockCatalog.findEvent(event) == null) {
                throw new IllegalArgumentException("Identificação do rascunho 3D inválida.");
            }
        }

        private String key() { return projectId + "\n" + sceneId + "\n" + event; }
    }

    static final class Checkpoint {
        private final String generation;
        private final JsonObject workspace;

        private Checkpoint(String generation, JsonObject workspace) {
            this.generation = generation;
            this.workspace = workspace;
        }

        String generation() { return generation; }
        JsonObject workspace() { return workspace.deepCopy(); }
    }

    static final class ConflictException extends IOException {
        ConflictException() { super("Este rascunho de blocos pertence a outra revisão."); }
    }

    static final class CorruptException extends IOException {
        CorruptException(Throwable cause) {
            super("O rascunho de blocos está inválido. O arquivo foi preservado.", cause);
        }
    }

    static String fingerprint(String baseIdentity) {
        byte[] digest = sha256().digest(Objects.requireNonNull(baseIdentity).getBytes(StandardCharsets.UTF_8));
        var result = new StringBuilder(64);
        for (byte value : digest) {
            result.append(Character.forDigit((value & 0xf0) >>> 4, 16));
            result.append(Character.forDigit(value & 0x0f, 16));
        }
        return result.toString();
    }

    Optional<Checkpoint> load(Scope scope, String baseHash) throws IOException {
        checkHash(baseHash);
        return locked(() -> read(scope, baseHash));
    }

    Checkpoint save(Scope scope, String baseHash, String expectedGeneration, JsonObject workspace) throws IOException {
        checkHash(baseHash);
        if (expectedGeneration != null) checkGeneration(expectedGeneration);
        String payload = checkedPayload(workspace);
        JsonObject validated = parse(payload); // Reject malformed serialized caller input before any disk write.
        return locked(() -> {
            var before = read(scope, baseHash);
            if (!Objects.equals(expectedGeneration, before.map(Checkpoint::generation).orElse(null))) {
                throw new ConflictException();
            }
            String generation = UUID.randomUUID().toString();
            var envelope = new JsonObject();
            envelope.addProperty("format", FORMAT);
            envelope.addProperty("version", VERSION);
            envelope.addProperty("project", scope.projectId());
            envelope.addProperty("scene", scope.sceneId());
            envelope.addProperty("event", scope.event());
            envelope.addProperty("base", baseHash);
            envelope.addProperty("generation", generation);
            envelope.addProperty("workspace", payload);
            envelope.addProperty("integrity", checksum(scope, baseHash, generation, payload));
            writeAtomically(file(scope), envelope);
            return new Checkpoint(generation, validated);
        });
    }

    boolean delete(Scope scope, String baseHash, String exactGeneration) throws IOException {
        checkHash(baseHash);
        checkGeneration(exactGeneration);
        return locked(() -> {
            var checkpoint = read(scope, baseHash);
            if (checkpoint.isEmpty()) return false;
            if (!exactGeneration.equals(checkpoint.get().generation())) throw new ConflictException();
            Files.delete(file(scope));
            return true;
        });
    }

    private Optional<Checkpoint> read(Scope scope, String baseHash) throws IOException {
        Path path = file(scope);
        if (Files.notExists(path, LinkOption.NOFOLLOW_LINKS)) return Optional.empty();
        String savedBase;
        Checkpoint checkpoint;
        try {
            var disk = parse(readFile(path));
            if (!disk.keySet().equals(FIELDS) || !FORMAT.equals(string(disk, "format"))
                    || !integer(disk, "version", VERSION) || !scope.projectId().equals(string(disk, "project"))
                    || !integer(disk, "scene", scope.sceneId()) || !scope.event().equals(string(disk, "event"))) {
                throw new IOException("Unknown checkpoint format or scope.");
            }
            savedBase = string(disk, "base");
            checkHash(savedBase);
            String generation = string(disk, "generation");
            checkGeneration(generation);
            String payload = string(disk, "workspace");
            if (encoded(payload).remaining() > MAX_PAYLOAD_BYTES
                    || !checksum(scope, savedBase, generation, payload).equals(string(disk, "integrity"))) {
                throw new IOException("Checkpoint integrity check failed.");
            }
            checkpoint = new Checkpoint(generation, parse(payload));
        } catch (RuntimeException | IOException invalid) {
            throw new CorruptException(invalid);
        }
        if (!baseHash.equals(savedBase)) throw new ConflictException();
        return Optional.of(checkpoint);
    }

    private Path file(Scope scope) { return directory.resolve(fingerprint(scope.key()) + ".json"); }

    private <T> T locked(IoAction<T> action) throws IOException {
        synchronized (IN_PROCESS_LOCK) {
            try {
                Files.createDirectory(directory);
            } catch (FileAlreadyExistsException present) {
                if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw present;
            }
            // One private lock and one recoverable temp per store, not per scene or generation.
            Path lock = directory.resolve("write.lock");
            if (!Files.notExists(lock, LinkOption.NOFOLLOW_LINKS)
                    && !Files.isRegularFile(lock, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid draft lock file.");
            try (var channel = FileChannel.open(lock, StandardOpenOption.CREATE, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS); var ignored = channel.lock()) {
                return action.run();
            }
        }
    }

    private void writeAtomically(Path path, JsonObject envelope) throws IOException {
        Path temporary = directory.resolve("unfinished.tmp");
        if (!Files.notExists(temporary, LinkOption.NOFOLLOW_LINKS)) {
            if (!Files.isRegularFile(temporary, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Invalid draft temp file.");
            Files.delete(temporary);
        }
        ByteBuffer bytes = encoded(envelope.toString());
        if (bytes.remaining() > MAX_FILE_BYTES) throw new IOException("Rascunho de blocos grande demais.");
        try {
            try (var output = FileChannel.open(temporary, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE,
                    LinkOption.NOFOLLOW_LINKS)) {
                while (bytes.hasRemaining()) output.write(bytes);
                output.force(true);
            }
            Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String readFile(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Draft must be a regular file.");
        try (var input = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
             var data = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8_192];
            for (int count; (count = input.read(buffer)) != -1; ) {
                if (count > MAX_FILE_BYTES - data.size()) throw new IOException("Draft file too large.");
                data.write(buffer, 0, count);
            }
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data.toByteArray())).toString();
        }
    }

    private static String checkedPayload(JsonObject workspace) throws IOException {
        if (workspace == null) throw new IllegalArgumentException("Missing block workspace.");
        int[] budget = {MAX_NODES, MAX_PAYLOAD_BYTES};
        checkTree(workspace, 1, budget);
        String payload = workspace.toString();
        if (encoded(payload).remaining() > MAX_PAYLOAD_BYTES) throw new IOException("Rascunho de blocos grande demais.");
        return payload;
    }

    private static void checkTree(JsonElement value, int depth, int[] budget) throws IOException {
        if (depth > MAX_DEPTH || --budget[0] < 0) throw new IOException("Área de blocos grande demais.");
        if (value.isJsonObject()) {
            for (var entry : value.getAsJsonObject().entrySet()) {
                countText(entry.getKey(), budget);
                checkTree(entry.getValue(), depth + 1, budget);
            }
        } else if (value.isJsonArray()) {
            for (var item : value.getAsJsonArray()) checkTree(item, depth + 1, budget);
        } else if (value.isJsonPrimitive()) {
            var primitive = value.getAsJsonPrimitive();
            if (primitive.isNumber()) checkNumber(primitive.getAsString());
            if (primitive.isString()) countText(primitive.getAsString(), budget);
        }
    }

    private static void countText(String text, int[] budget) throws IOException {
        if (text.length() > budget[1] || text.codePoints().anyMatch(cp -> cp >= 0xd800 && cp <= 0xdfff)) {
            throw new IOException("Texto inválido ou grande demais no rascunho.");
        }
        budget[1] -= text.length();
    }

    private static JsonObject parse(String source) throws IOException {
        var count = new int[]{MAX_NODES};
        try (var input = new JsonReader(new StringReader(source))) {
            input.setStrictness(Strictness.STRICT);
            JsonElement value = parseValue(input, 1, count);
            if (!value.isJsonObject() || input.peek() != JsonToken.END_DOCUMENT) throw new IOException("Invalid draft JSON.");
            return value.getAsJsonObject();
        }
    }

    private static JsonElement parseValue(JsonReader input, int depth, int[] count) throws IOException {
        if (depth > MAX_DEPTH || --count[0] < 0) throw new IOException("Draft graph too large.");
        return switch (input.peek()) {
            case BEGIN_OBJECT -> {
                var object = new JsonObject();
                input.beginObject();
                while (input.hasNext()) {
                    String key = validString(input.nextName());
                    if (object.has(key)) throw new IOException("Duplicate draft key.");
                    object.add(key, parseValue(input, depth + 1, count));
                }
                input.endObject();
                yield object;
            }
            case BEGIN_ARRAY -> {
                var array = new JsonArray();
                input.beginArray();
                while (input.hasNext()) array.add(parseValue(input, depth + 1, count));
                input.endArray();
                yield array;
            }
            case NUMBER -> {
                String value = input.nextString();
                checkNumber(value);
                yield new JsonPrimitive(new BigDecimal(value));
            }
            case STRING -> new JsonPrimitive(validString(input.nextString()));
            case BOOLEAN -> new JsonPrimitive(input.nextBoolean());
            case NULL -> { input.nextNull(); yield JsonNull.INSTANCE; }
            default -> throw new IOException("Invalid draft JSON token.");
        };
    }

    private static String validString(String text) throws IOException {
        if (text.codePoints().anyMatch(cp -> cp >= 0xd800 && cp <= 0xdfff)) throw new IOException("Invalid draft text.");
        return text;
    }

    private static void checkNumber(String value) throws IOException {
        if (value.length() > 128 || !Double.isFinite(Double.parseDouble(value))) throw new IOException("Invalid draft number.");
    }

    private static ByteBuffer encoded(String value) throws IOException {
        return StandardCharsets.UTF_8.newEncoder().encode(CharBuffer.wrap(value));
    }

    private static boolean integer(JsonObject object, String key, int expected) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && Integer.toString(expected).equals(value.getAsString());
    }

    private static String string(JsonObject object, String key) throws IOException {
        var value = object.get(key);
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) {
            throw new IOException("Invalid checkpoint field.");
        }
        return value.getAsString();
    }

    private static void checkHash(String hash) {
        if (hash == null || !HASH.matcher(hash).matches()) throw new IllegalArgumentException("Invalid checkpoint base hash.");
    }

    private static void checkGeneration(String generation) {
        if (generation == null || !GENERATION.matcher(generation).matches()) {
            throw new IllegalArgumentException("Invalid checkpoint generation.");
        }
    }

    private static String checksum(Scope scope, String base, String generation, String payload) {
        return fingerprint(FORMAT + "\n" + VERSION + "\n" + scope.key() + "\n" + base + "\n" + generation + "\n" + payload);
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException unavailable) { throw new AssertionError(unavailable); }
    }

    @FunctionalInterface private interface IoAction<T> { T run() throws IOException; }
}
