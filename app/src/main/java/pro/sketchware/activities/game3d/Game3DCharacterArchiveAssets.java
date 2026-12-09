package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Portable, content-addressed copies of only the rigs referenced by validated scene snapshots. */
final class Game3DCharacterArchiveAssets {
    private static final long MAX_TOTAL_BYTES = 12L * 1024 * 1024;

    private Game3DCharacterArchiveAssets() {}

    static List<Game3DCharacterAssets.Verified> prepare(Game3DSceneCollection collection, Path project)
            throws IOException {
        var references = new TreeMap<String, Set<String>>();
        for (var entry : collection.listScenes()) {
            var scene = collection.readScene(entry.id());
            var actors = new java.util.HashMap<String, String>();
            for (var value : scene.getAsJsonArray("objects")) {
                var actor = value.getAsJsonObject();
                if (!actor.has("character_visual")) continue;
                String hash = actor.getAsJsonObject("character_visual").get("asset_id").getAsString();
                references.computeIfAbsent(hash, ignored -> new LinkedHashSet<>());
                actors.put(actor.get("id").getAsString(), hash);
            }
            if (scene.has("program")) {
                var workspace = Game3DBlockAstCodec.decode(scene.getAsJsonObject("program"));
                for (var block : workspace.blocks()) {
                    boolean play = "play_character_animation".equals(block.opCode());
                    if (!play && !"stop_character_animation".equals(block.opCode())) continue;
                    String hash = actors.get(block.parameters().get(0));
                    if (hash == null) throw new IOException("Um bloco de animação precisa de um Personagem com GLB.");
                    if (play) references.get(hash).add(block.parameters().get(1));
                }
            }
        }
        if (references.isEmpty()) return List.of();
        if (project == null) throw new IOException("Os personagens animados do projeto não estão acessíveis.");
        var store = new Game3DCharacterAssets(project);
        var result = new ArrayList<Game3DCharacterAssets.Verified>();
        long bytes = 0;
        for (var record : references.entrySet()) {
            var verified = store.readVerified(record.getKey());
            if (!verified.asset().clips().containsAll(record.getValue())) {
                throw new IOException("Uma animação do personagem não existe no arquivo GLB.");
            }
            bytes += verified.asset().size();
            if (bytes > MAX_TOTAL_BYTES) throw new IOException("Os personagens excedem o tamanho de exportação.");
            result.add(verified);
        }
        return List.copyOf(result);
    }

    static void writeTo(ZipOutputStream zip, List<Game3DCharacterAssets.Verified> assets) throws IOException {
        for (var verified : assets) {
            var asset = verified.asset();
            var entry = new ZipEntry(Game3DCharacterAssets.DIRECTORY + "/" + asset.id() + ".glb");
            entry.setSize(asset.size());
            entry.setTime(0);
            zip.putNextEntry(entry);
            zip.write(verified.bytes());
            zip.closeEntry();
        }
    }
}
