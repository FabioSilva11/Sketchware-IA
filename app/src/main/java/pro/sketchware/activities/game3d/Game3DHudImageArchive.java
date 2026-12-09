package pro.sketchware.activities.game3d;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Prepare and hold only verified, referenced immutable image bytes before replacing ZIP output. */
final class Game3DHudImageArchive {
    private static final int MAX_ASSETS = 64;
    private static final long MAX_TOTAL_BYTES = 12L * 1024 * 1024;

    private Game3DHudImageArchive() {}

    static List<Game3DHudImageAssets.Verified> prepare(Game3DSceneCollection collection, Game3DHudImageAssets images)
            throws IOException {
        var references = new TreeMap<String, String>();
        for (var scene : collection.listScenes()) {
            for (var item : collection.readScene(scene.id()).getAsJsonArray("objects")) {
                var node = item.getAsJsonObject();
                if (!"hud_image".equals(node.get("shape").getAsString())) continue;
                var config = node.getAsJsonObject("hud_image");
                String id = config.get("asset_id").getAsString(), format = config.get("format").getAsString();
                String prior = references.putIfAbsent(id, format);
                if (prior != null && !prior.equals(format)) throw new IOException("Uma Imagem HUD tem formatos incompatíveis.");
                if (references.size() > MAX_ASSETS) throw new IOException("A exportação tem Imagens HUD demais.");
            }
        }
        if (!references.isEmpty() && images == null) throw new IOException("As Imagens HUD do projeto não estão acessíveis.");
        var entries = new ArrayList<Game3DHudImageAssets.Verified>();
        long size = 0;
        for (var ref : references.entrySet()) {
            var image = images.read(ref.getKey());
            if (!ref.getValue().equals(image.asset().format().extension)) {
                throw new IOException("O tipo de uma Imagem HUD mudou.");
            }
            size += image.asset().size();
            if (size > MAX_TOTAL_BYTES) throw new IOException("As Imagens HUD excedem o tamanho de exportação.");
            entries.add(image);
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
