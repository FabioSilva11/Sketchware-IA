package pro.sketchware.activities.game3d;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

public final class Game3DCharacterProfileSmoke {
    private static void require(boolean result) {
        if (!result) throw new AssertionError("Character profile assertion failed");
    }

    private interface Throwing { void run() throws IOException; }
    private static void reject(Throwing action) throws IOException {
        try {
            action.run();
            throw new AssertionError("Invalid character asset accepted");
        } catch (IOException expected) {
            // Explicit rejection expected.
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] input = Files.readAllBytes(Path.of(args[0]));
        Path project = Path.of(args[1]);
        var vault = new Game3DCharacterAssets(project);
        var imported = vault.importGlb(new ByteArrayInputStream(input));
        require(imported.clips().equals(List.of("Parado", "Andar")) && imported.joints() == 2);
        require(imported.id().equals("75b3e1d88357c8a5e5a1b4184393ca8833c448a702e94039694dd4fb328baffd"));
        require(vault.importGlb(new ByteArrayInputStream(input)).equals(imported));
        require(vault.load(imported.id()).equals(imported));
        require(Arrays.equals(input, vault.read(imported.id())));
        reject(() -> Game3DModelAssets.validateGlb(input));
        reject(() -> vault.read("0".repeat(64)));
        reject(() -> vault.read("../../model"));
        reject(() -> vault.importGlb(new ByteArrayInputStream(Arrays.copyOf(input, 100))));
        negativeProfiles(input);
        Path saved = project.resolve(Game3DCharacterAssets.DIRECTORY).resolve(imported.id() + ".glb");
        byte[] tampered = input.clone();
        tampered[tampered.length - 1] ^= 1;
        Files.write(saved, tampered);
        reject(() -> vault.read(imported.id()));
        reject(() -> vault.importGlb(new ByteArrayInputStream(input)));
        require(Arrays.equals(Files.readAllBytes(saved), tampered));
        Files.delete(saved);
        Path elsewhere = Files.createTempFile(project, "outside-vault", ".glb");
        Files.write(elsewhere, input);
        Files.createSymbolicLink(saved, elsewhere);
        reject(() -> vault.read(imported.id()));
        reject(() -> vault.importGlb(new ByteArrayInputStream(input)));
        require(Files.isSymbolicLink(saved));
        System.out.println("PASS: native character vault validates, hashes and reuses named clips; rejects tampering, links and 10 malformed profiles");
    }

    private static void negativeProfiles(byte[] bytes) throws IOException {
        ByteBuffer raw = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        int jsonSize = raw.getInt(12);
        var doc = JsonParser.parseString(new String(bytes, 20, jsonSize, StandardCharsets.UTF_8)).getAsJsonObject();
        byte[] bin = Arrays.copyOfRange(bytes, 28 + jsonSize, bytes.length);

        var altered = doc.deepCopy();
        altered.getAsJsonArray("buffers").get(0).getAsJsonObject().addProperty("uri", "file:///external.bin");
        rejectProfile(altered, bin);
        altered = doc.deepCopy();
        animation(altered, 1).addProperty("name", animation(altered, 0).get("name").getAsString());
        rejectProfile(altered, bin);
        altered = doc.deepCopy();
        target(altered).addProperty("node", 1);
        rejectProfile(altered, bin);
        altered = doc.deepCopy();
        target(altered).addProperty("path", "translation");
        rejectProfile(altered, bin);
        altered = doc.deepCopy();
        var skin = altered.getAsJsonArray("skins").get(0).getAsJsonObject();
        skin.getAsJsonArray("joints").set(1, skin.getAsJsonArray("joints").get(0));
        rejectProfile(altered, bin);
        altered = doc.deepCopy();
        int bind = altered.getAsJsonArray("skins").get(0).getAsJsonObject().get("inverseBindMatrices").getAsInt();
        altered.getAsJsonArray("accessors").get(bind).getAsJsonObject().addProperty("byteOffset", 1_000_000);
        rejectProfile(altered, bin);
        var attributes = doc.getAsJsonArray("meshes").get(0).getAsJsonObject().getAsJsonArray("primitives")
                .get(0).getAsJsonObject().getAsJsonObject("attributes");
        byte[] badIndex = bin.clone();
        badIndex[accessorOffset(doc, attributes.get("JOINTS_0").getAsInt())] = (byte) 255;
        rejectProfile(doc, badIndex);
        var sampler = animation(doc, 0).getAsJsonArray("samplers").get(0).getAsJsonObject();
        for (var mutation : List.of(
                new Mutation(attributes.get("WEIGHTS_0").getAsInt(), 0, .4f),
                new Mutation(sampler.get("input").getAsInt(), 4, 0f),
                new Mutation(sampler.get("output").getAsInt(), 12, .1f))) {
            ByteBuffer bad = ByteBuffer.wrap(bin.clone()).order(ByteOrder.LITTLE_ENDIAN);
            bad.putFloat(accessorOffset(doc, mutation.accessor()) + mutation.offset(), mutation.value());
            rejectProfile(doc, bad.array());
        }
    }

    private record Mutation(int accessor, int offset, float value) { }

    private static JsonObject animation(JsonObject doc, int index) {
        return doc.getAsJsonArray("animations").get(index).getAsJsonObject();
    }

    private static JsonObject target(JsonObject doc) {
        return animation(doc, 0).getAsJsonArray("channels").get(0).getAsJsonObject().getAsJsonObject("target");
    }

    private static int accessorOffset(JsonObject doc, int index) {
        var row = doc.getAsJsonArray("accessors").get(index).getAsJsonObject();
        var view = doc.getAsJsonArray("bufferViews").get(row.get("bufferView").getAsInt()).getAsJsonObject();
        return (view.has("byteOffset") ? view.get("byteOffset").getAsInt() : 0)
                + (row.has("byteOffset") ? row.get("byteOffset").getAsInt() : 0);
    }

    private static void rejectProfile(JsonObject doc, byte[] bin) throws IOException {
        byte[] json = doc.toString().getBytes(StandardCharsets.UTF_8);
        int padded = (json.length + 3) & ~3;
        int size = 28 + padded + bin.length;
        var raw = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        raw.putInt(0x46546c67).putInt(2).putInt(size).putInt(padded).putInt(0x4e4f534a).put(json);
        for (int i = json.length; i < padded; i++) raw.put((byte) ' ');
        raw.putInt(bin.length).putInt(0x004e4942).put(bin);
        reject(() -> Game3DCharacterProfile.validate(raw.array()));
    }
}
