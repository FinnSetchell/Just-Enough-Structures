package com.finndog.justenoughstructures.client;

//? if >=26.4 {
/*import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.util.function.Supplier;
import net.minecraft.client.renderer.texture.TextureResources;

/^*
 * A thumbnail's picture on the GPU, with its pixels, for Minecraft 26.4 and later, which has no
 * texture class that keeps both. Thumbnails uses it as it uses the game's own one on earlier versions.
 ^/
final class ThumbnailTexture implements AutoCloseable {
    private final NativeImage pixels;
    private final TextureResources texture;

    ThumbnailTexture(Supplier<String> label, NativeImage pixels) {
        this.pixels = pixels;
        this.texture = TextureResources.from2dImage(label, pixels);
    }

    GpuTextureView getTextureView() {
        return texture.textureView();
    }

    NativeImage getPixels() {
        return pixels;
    }

    @Override
    public void close() {
        texture.close();
        pixels.close();
    }
}
*///?}
