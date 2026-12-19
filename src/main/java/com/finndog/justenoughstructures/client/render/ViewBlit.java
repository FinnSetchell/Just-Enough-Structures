package com.finndog.justenoughstructures.client.render;

//? if >=1.21.11 && <26.1 {
/*import com.finndog.justenoughstructures.JustEnoughStructures;
import com.mojang.blaze3d.textures.GpuSampler;
import com.mojang.blaze3d.textures.GpuTextureView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;

/^*
 * Draws a texture the mod made itself into a screen on 1.21.11, whose GuiGraphics only draws textures
 * the texture manager has under an id. One stand-in is kept there, and each draw points it at the
 * texture first: the draw reads the texture straight away, so the next draw can point it elsewhere.
 * From 26.1 GuiGraphics draws a texture as it is.
 ^/
public final class ViewBlit {
    private static final ResourceLocation ID = JustEnoughStructures.id("view_blit");
    private static final StandIn STAND_IN = new StandIn();
    private static boolean registered;

    private ViewBlit() {
    }

    /^* As 26.1's {@code GuiGraphics.blit(view, sampler, x0, y0, x1, y1, u0, u1, v0, v1)}. ^/
    public static void blit(GuiGraphics g, GpuTextureView view, GpuSampler sampler, int x0, int y0, int x1, int y1,
                            float u0, float u1, float v0, float v1) {
        if (!registered) {
            Minecraft.getInstance().getTextureManager().register(ID, STAND_IN);
            registered = true;
        }
        STAND_IN.point(view, sampler);
        g.blit(ID, x0, y0, x1, y1, u0, u1, v0, v1);
    }

    // Owns nothing, so closing it leaves the texture it points at alone.
    private static final class StandIn extends AbstractTexture {
        void point(GpuTextureView view, GpuSampler sampler) {
            this.textureView = view;
            this.sampler = sampler;
        }

        @Override
        public void close() {
            textureView = null;
        }
    }
}
*///?}
