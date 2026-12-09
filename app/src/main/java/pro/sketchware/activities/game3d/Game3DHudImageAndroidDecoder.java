package pro.sketchware.activities.game3d;

import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.os.Build;
import java.io.IOException;
import java.nio.ByteBuffer;

/** Android's complete pixel decoder, never a bounds-only MIME probe. Invoke off the UI thread. */
final class Game3DHudImageAndroidDecoder implements Game3DHudImageAssets.Decoder {
    static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
    }

    @Override
    public Game3DHudImageAssets.Dimensions decode(ByteBuffer bytes, Game3DHudImageAssets.Format format,
                                                 Game3DHudImageAssets.Dimensions expected) throws IOException {
        if (!isSupported()) {
            // BitmapFactory can return partial images on API 26–27 without an error callback.
            throw new IOException("A importação segura de Imagem HUD requer Android 9 ou mais recente.");
        }
        return Api28.decode(bytes, format, expected);
    }

    /** Keep references to API 28 classes isolated from pre-28 Android linkage. */
    @android.annotation.TargetApi(Build.VERSION_CODES.P)
    private static final class Api28 {
        static Game3DHudImageAssets.Dimensions decode(ByteBuffer bytes, Game3DHudImageAssets.Format format,
                                                     Game3DHudImageAssets.Dimensions expected) throws IOException {
            Bitmap bitmap = null;
            try {
                bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(bytes), (decoder, info, source) -> {
                    var bounds = info.getSize();
                    if (info.isAnimated() || !format.mime.equals(info.getMimeType())
                            || bounds.getWidth() != expected.width() || bounds.getHeight() != expected.height()) {
                        throw new IllegalArgumentException("Formato, orientação ou tamanho da imagem incompatível.");
                    }
                    decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                    decoder.setOnPartialImageListener(failure -> false);
                });
                return new Game3DHudImageAssets.Dimensions(bitmap.getWidth(), bitmap.getHeight());
            } finally {
                if (bitmap != null) bitmap.recycle();
            }
        }
    }
}
