package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Prepare and hold only verified, referenced immutable image bytes before replacing ZIP output. */
final class Game3DHudImageArchive {
    private static final int MAX_ASSETS = Game3DHudImageAssets.MAX_SCENE_IMAGES;
    private static final long MAX_TOTAL_BYTES = 12L * 1024 * 1024;

    private Game3DHudImageArchive() {}

    static List<Game3DHudImageAssets.Verified> prepare(Game3DSceneCollection collection, Game3DHudImageAssets images)
            throws IOException {
        var references = new TreeMap<String, String>();
        var texturedScenes = new ArrayList<Map<String, String>>();
        for (var scene : collection.listScenes()) {
            var document = collection.readScene(scene.id());
            var sceneImages = Game3DHudImageAssets.sceneImageReferences(document, 0, null);
            if (document.getAsJsonArray("objects").asList().stream()
                    .anyMatch(node -> node.getAsJsonObject().has("surface_texture"))) {
                texturedScenes.add(sceneImages);
            }
            for (var image : sceneImages.entrySet()) {
                Game3DHudImageAssets.addImageReference(references, image.getKey(), image.getValue());
                if (references.size() > MAX_ASSETS) throw new IOException("A exportação tem imagens demais.");
            }
        }
        if (!references.isEmpty() && images == null) throw new IOException("As imagens do projeto não estão acessíveis.");
        var entries = new ArrayList<Game3DHudImageAssets.Verified>();
        var metadata = new HashMap<String, Game3DHudImageAssets.Asset>();
        long size = 0;
        for (var ref : references.entrySet()) {
            var image = images.read(ref.getKey());
            if (!ref.getValue().equals(image.asset().format().extension)) {
                throw new IOException("O tipo de uma imagem do projeto mudou.");
            }
            size += image.asset().size();
            if (size > MAX_TOTAL_BYTES) throw new IOException("As imagens excedem o tamanho de exportação.");
            entries.add(image);
            metadata.put(ref.getKey(), image.asset());
        }
        for (var sceneImages : texturedScenes) {
            if (!Game3DHudImageAssets.fitsSceneImageBudget(sceneImages, metadata::get)) {
                throw new IOException("As texturas e as imagens HUD da mesma cena excedem o limite da prévia.");
            }
        }
        return List.copyOf(entries);
    }

    static void writeTo(ZipOutputStream zip, List<Game3DHudImageAssets.Verified> images) throws IOException {
        for (var content : images) {
            var asset = content.asset();
            var entry = new ZipEntry(Game3DHudImageAssets.DIRECTORY + "/" + asset.id() + "." + asset.format().extension);
            entry.setSize(asset.size());
            entry.setTime(0);
            zip.putNextEntry(entry);
            zip.write(content.bytes());
            zip.closeEntry();
        }
    }
}
