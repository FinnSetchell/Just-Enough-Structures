plugins {
    id("dev.kikugie.stonecutter")
}

// Must stay a string literal: Stonecutter rewrites this line when switching versions.
stonecutter active "1.20.1-fabric"

stonecutter parameters {
    val (version, loader) = current.project.split('-', limit = 2)

    // Lets `[fabric."1.20.1"]` tables in stonecutter.properties.toml resolve for this node.
    properties {
        tags(version, loader)
    }

    // `//? if fabric {` and the like, for loader code in a shared file. `//? if cloth_config {` and the
    // like, one per integration: true when its deps.* version is set for this node in
    // stonecutter.properties.toml.
    constants {
        match(loader, "fabric", "forge", "neoforge")
        for (mod in listOf("jei", "emi", "rei", "cloth_config", "explorers_compass", "modmenu", "ftbquests")) {
            put(mod, !properties.getOrNull<String>("deps.$mod").isNullOrEmpty())
        }
    }

    replacements {
        // 1.21.11 renamed ResourceLocation to Identifier across the whole codebase. Below that it runs
        // the other way, which would also catch names that merely contain Identifier, like REI's
        // CategoryIdentifier, so those lines turn it off with `//~ !identifier`.
        string(current.parsed >= "1.21.11", "!identifier") {
            replace("ResourceLocation", "Identifier")
        }

        // 1.20.2 added a horizontal amount to mouseScrolled and a select flag to moveCursorToEnd. Gated
        // on 1.21, the first node after 1.20.1.
        string(current.parsed >= "1.21") {
            replace("mouseScrolled(double mouseX, double mouseY, double delta)", "mouseScrolled(double mouseX, double mouseY, double scrollX, double delta)")
            replace("super.mouseScrolled(mouseX, mouseY, delta)", "super.mouseScrolled(mouseX, mouseY, scrollX, delta)")
            replace(".moveCursorToEnd()", ".moveCursorToEnd(false)")
        }

        // Classes that only moved package.
        string(current.parsed >= "1.21") {
            replace("net.minecraft.world.level.chunk.ChunkStatus;", "net.minecraft.world.level.chunk.status.ChunkStatus;")
        }

        // 1.21.2 renamed getting a registry out of the game's registries. What else it renamed on
        // registries is in Regs, as those names now mean something else.
        string(current.parsed >= "1.21.2") {
            replace(".registryOrThrow(", ".lookupOrThrow(")
            replace(".registryAccess().registry(", ".registryAccess().lookup(")
        }

        // 1.21.11 moved Util, and from 1.21.6 a screen's tooltip is set for the next frame rather than drawn.
        string(current.parsed >= "1.21.11") {
            replace("net.minecraft.Util", "net.minecraft.util.Util")
            replace("g.renderTooltip(", "g.setTooltipForNextFrame(")
            replace("g.renderComponentTooltip(", "g.setComponentTooltipForNextFrame(")
        }

        // On 1.21.11 a vanilla button's renderWidget is final and draws through renderContents, so the
        // buttons here draw in renderButton (see JesButton). From 26.1 renderWidget is gone and the name is
        // free again. Only the files that draw a JesButton turn this on, with `//~ button_hook`. Every node
        // has the flag, as a file can't turn on one its node lacks; elsewhere it runs backwards, which does
        // nothing, as those files never say renderButton.
        string(current.parsed >= "1.21.11" && current.parsed < "26.1", "button_hook") {
            replace("void renderWidget(GuiGraphics", "void renderButton(GuiGraphics")
            replace("super.renderWidget(", "super.renderButton(")
        }

        // Where 1.21.11 has what 26.1 has under another name, in code 1.21.11 shares with 26.1. Only on
        // this node, as elsewhere Stonecutter would run the rules backwards.
        if (current.parsed >= "1.21.11" && current.parsed < "26.1") string(true) {
            replace("import net.minecraft.client.renderer.ProjectionMatrixBuffer;", "import net.minecraft.client.renderer.PerspectiveProjectionMatrixBuffer;")
            replace("ProjectionMatrixBuffer projectionBuffer", "PerspectiveProjectionMatrixBuffer projectionBuffer")
            replace("new ProjectionMatrixBuffer(", "new PerspectiveProjectionMatrixBuffer(")
            replace("net.minecraft.client.renderer.state.level.CameraRenderState", "net.minecraft.client.renderer.state.CameraRenderState")
            // Its camera state has no rotation angles, only the orientation, which is set too.
            replace("state.xRot = pitch;", "// No pitch angle on 1.21.11")
            replace("state.yRot = yaw;", "// No yaw angle on 1.21.11")
            replace("features.clearSubmitNodes();", "features.getSubmitNodeStorage().clear();")
            // Game test environments take no type parameter, and a test has no padding around it.
            replace("TestEnvironmentDefinition<?>", "TestEnvironmentDefinition")
            replace("Rotation.NONE, false, 1, 1, false, 1)", "Rotation.NONE, false, 1, 1, false)")
        }

        // 26.1 screens collect what to draw rather than drawing it, so the
        // graphics they're handed got a new name and its methods new names. These only catch calls
        // on a graphics named g, which every screen here uses. What changed more than its name is
        // in Gui and the bridges in BackdropScreen and JesButton.
        string(current.parsed >= "26.1") {
            replace("GuiGraphics", "GuiGraphicsExtractor")
            replace("g.drawString(", "g.text(")
            replace("g.drawCenteredString(", "g.centeredText(")
            replace("g.drawWordWrap(", "g.textWithWordWrap(")
            replace("g.renderItem(", "g.item(")
            replace("g.renderFakeItem(", "g.fakeItem(")
            replace("g.renderItemDecorations(", "g.itemDecorations(")
            replace("g.hLine(", "g.horizontalLine(")
            replace("g.vLine(", "g.verticalLine(")
            replace("g.renderOutline(", "g.outline(")
        }

        // 26.2 moved the current screen into Gui (the HUD is Gui.hud), some registry constants into
        // new classes, and GPU primitives out of VertexFormat. Mobs that are only displayed are created
        // on any difficulty. Only on these nodes, as elsewhere Stonecutter would run the rules
        // backwards, and BlendFactor can't map back to both SourceFactor and DestFactor.
        if (current.parsed >= "26.2") string(true) {
            // 26.3 moved these classes again. Stonecutter makes all replacements in one pass, so the
            // 26.3 package is picked here, not by a second rule.
            val renderpearl = current.parsed >= "26.3"
            replace("minecraft.setScreen(", "minecraft.gui.setScreen(")
            replace("mc.setScreen(", "mc.gui.setScreen(")
            replace("Minecraft.getInstance().setScreen(", "Minecraft.getInstance().gui.setScreen(")
            replace("minecraft.screen", "minecraft.gui.screen()")
            replace("mc.screen", "mc.gui.screen()")
            replace("Minecraft.getInstance().screen", "Minecraft.getInstance().gui.screen()")
            replace("mc.getOverlay()", "mc.gui.overlay()")
            replace("mc.getMainRenderTarget()", "mc.gameRenderer.mainRenderTarget()")
            replace("minecraft.gui.setOverlayMessage(", "minecraft.gui.hud.setOverlayMessage(")
            replace("minecraft.gui.extractDeferredSubtitles(", "minecraft.gui.hud.extractDeferredSubtitles(")
            replace("EntityType.ARMOR_STAND", "net.minecraft.world.entity.EntityTypes.ARMOR_STAND")
            replace("EntityType.PIG", "net.minecraft.world.entity.EntityTypes.PIG")
            replace("BlockEntityType.MOB_SPAWNER", "net.minecraft.world.level.block.entity.BlockEntityTypes.MOB_SPAWNER")
            replace(".markPosForPostprocessing(", ".markPosForPostProcessing(")
            replace("EntitySpawnReason.LOAD)", "new net.minecraft.world.entity.EntitySpawnRequest(EntitySpawnReason.LOAD, true))")
            replace("VertexFormat.Mode", if (renderpearl) "com.mojang.renderpearl.api.pipeline.PrimitiveTopology" else "com.mojang.blaze3d.PrimitiveTopology")
            replace("VertexFormat.IndexType", if (renderpearl) "com.mojang.renderpearl.api.pipeline.IndexType" else "com.mojang.blaze3d.IndexType")
            replace("drawState().mode()", "drawState().primitiveTopology()")
            // BlendFactor replaces SourceFactor and DestFactor, a render pass clears to a colour, not a
            // packed int, vertex buffers bind as slices, draw calls take the count before the offset,
            // and buffers map themselves.
            val blendFactor = if (renderpearl) "com.mojang.renderpearl.api.pipeline.BlendFactor" else "com.mojang.blaze3d.platform.BlendFactor"
            replace("com.mojang.blaze3d.platform.SourceFactor", blendFactor)
            replace("com.mojang.blaze3d.platform.DestFactor", blendFactor)
            replace("SourceFactor.", "BlendFactor.")
            replace("DestFactor.", "BlendFactor.")
            replace("OptionalInt.empty(), depth, OptionalDouble.empty()", "java.util.Optional.empty(), depth, OptionalDouble.empty()")
            replace("pass.setVertexBuffer(0, buffer.vertices())", "pass.setVertexBuffer(0, buffer.vertices().slice())")
            replace("pass.setVertexBuffer(0, fill.vertices())", "pass.setVertexBuffer(0, fill.vertices().slice())")
            replace("pass.setVertexBuffer(0, edges.vertices())", "pass.setVertexBuffer(0, edges.vertices().slice())")
            replace("pass.drawIndexed(0, 0, buffer.indexCount(), 1)", "pass.drawIndexed(buffer.indexCount(), 1, 0, 0, 0)")
            replace("pass.drawIndexed(0, 0, fill.count(), 1)", "pass.drawIndexed(fill.count(), 1, 0, 0, 0)")
            replace("pass.draw(0, edges.count())", "pass.draw(edges.count(), 1, 0, 0)")
            replace("getFormat().pixelSize()", "getFormat().blockSize()")
            replace("GpuBuffer.MappedView read = encoder.mapBuffer(buffer, true, false)",
                    (if (renderpearl) "com.mojang.renderpearl.api" else "com.mojang.blaze3d") + ".buffers.GpuBufferSlice.MappedView read = buffer.map(true, false)")
        }

        // 26.3 moved the GPU classes to com.mojang.renderpearl and binds projection and model-view
        // separately. Input moved from GLFW to SDL, so GLFW key constants become InputConstants.
        // getStructureManager became getStructureTemplateManager. Only on these nodes, as elsewhere
        // Stonecutter would run the rules backwards.
        if (current.parsed >= "26.3") string(true) {
            // 26.4 moved RenderPipeline and VertexFormat back, and takes a compiled pipeline for a step of
            // a render pass.
            val before264 = current.parsed < "26.4"
            val subpass = if (before264) "" else ", net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH.subpass(0)"
            replace("import com.mojang.blaze3d.buffers.GpuBuffer;", "import com.mojang.renderpearl.api.buffers.GpuBuffer;")
            replace("import com.mojang.blaze3d.buffers.GpuBufferSlice;", "import com.mojang.renderpearl.api.buffers.GpuBufferSlice;")
            if (before264) replace("import com.mojang.blaze3d.pipeline.RenderPipeline;", "import com.mojang.renderpearl.api.pipeline.RenderPipeline;")
            replace("import com.mojang.blaze3d.pipeline.BlendFunction;", "import com.mojang.renderpearl.api.pipeline.BlendFunction;")
            replace("import com.mojang.blaze3d.pipeline.ColorTargetState;", "import com.mojang.renderpearl.api.pipeline.ColorTargetState;")
            replace("import com.mojang.blaze3d.pipeline.DepthStencilState;", "import com.mojang.renderpearl.api.pipeline.DepthStencilState;")
            replace("import com.mojang.blaze3d.platform.CompareOp;", "import com.mojang.renderpearl.api.pipeline.CompareOp;")
            replace("import com.mojang.blaze3d.shaders.UniformType;", "import com.mojang.renderpearl.api.pipeline.UniformType;")
            replace("import com.mojang.blaze3d.systems.RenderPass;", "import com.mojang.renderpearl.api.commands.RenderPass;")
            replace("import com.mojang.blaze3d.systems.CommandEncoder;", "import com.mojang.renderpearl.api.commands.CommandEncoder;")
            replace("import com.mojang.blaze3d.systems.GpuDevice;", "import com.mojang.renderpearl.api.device.GpuDevice;")
            replace("import com.mojang.blaze3d.textures.", "import com.mojang.renderpearl.api.textures.")
            replace("import com.mojang.blaze3d.GpuFormat;", "import com.mojang.renderpearl.api.GpuFormat;")
            if (before264) replace("import com.mojang.blaze3d.vertex.VertexFormat;", "import com.mojang.renderpearl.api.vertex.VertexFormat;")
            replace(".withBindGroupLayout(BindGroupLayouts.MATRICES_PROJECTION)",
                    ".withBindGroupLayout(BindGroupLayouts.PROJECTION).withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)")
            replace("import org.lwjgl.glfw.GLFW;", "import com.mojang.blaze3d.platform.InputConstants;")
            replace("GLFW.GLFW_KEY_LEFT_SUPER", "InputConstants.KEY_LGUI")
            replace("GLFW.GLFW_KEY_RIGHT_SUPER", "InputConstants.KEY_RGUI")
            replace("GLFW.GLFW_MOUSE_BUTTON_4", "InputConstants.MOUSE_BUTTON_4")
            replace("GLFW.GLFW_MOUSE_BUTTON_5", "InputConstants.MOUSE_BUTTON_5")
            replace("GLFW.GLFW_MOD_SHIFT", "InputConstants.MOD_SHIFT")
            replace("GLFW.glfwHideWindow(", "org.lwjgl.sdl.SDLVideo.SDL_HideWindow(")
            replace("InputConstants.Type.KEYSYM", "InputConstants.Type.KEYBOARD")
            replace(".getStructureManager()", ".getStructureTemplateManager()")
            replace("VanillaRegistries.createLookup()", "VanillaRegistries.createWorldLookup()")
            // A pass takes a pipeline once it's compiled, and textures as uniforms. A key event names the
            // key's code rather than its scancode, and whether a key is down needs no window.
            replace("pass.setPipeline(seen ? FACES_SEEN : FACES_THROUGH)", "pass.setPipeline(RenderSystem.getCompiledPipeline(seen ? FACES_SEEN : FACES_THROUGH$subpass))")
            replace("pass.setPipeline(seen ? EDGES_SEEN : EDGES_THROUGH)", "pass.setPipeline(RenderSystem.getCompiledPipeline(seen ? EDGES_SEEN : EDGES_THROUGH$subpass))")
            replace("pass.setPipeline(MeshQuads.pipeline(layer))", "pass.setPipeline(RenderSystem.getCompiledPipeline(MeshQuads.pipeline(layer)$subpass))")
            replace("pass.bindTexture(", "pass.setUniform(")
            replace("event.scancode()", "event.keycode()")
            replace("InputConstants.isKeyDown(window, ", "InputConstants.isKeyDown(")
            replace("packs.get(0).open()", "packs.get(0).open().findFirst().orElseThrow()")
            // A test names the dimension it runs in.
            replace("new TestData<>(holder, Ids.parse(test.structure())", "new TestData<>(holder, net.minecraft.world.level.Level.OVERWORLD, Ids.parse(test.structure())")
        }

        // 26.4 names the layout of a render pass, and textures are handles. Chunk sections have a packed
        // vertex format of their own, so the preview builds its meshes in BlockMesh (see MeshQuads). Widgets hide their
        // visible flag, screens and widgets read the mouse from the graphics (see the bridges in
        // BackdropScreen, JesButton and Gui), and a few classes moved or lost an argument. Only on these
        // nodes, as elsewhere Stonecutter would run the rules backwards.
        if (current.parsed >= "26.4") string(true) {
            val layout = "net.minecraft.client.renderer.RenderPassLayouts.COLOR_DEPTH, color,"
            replace("\"Just Enough Structures preview\", color,", "\"Just Enough Structures preview\", $layout")
            replace("\"Just Enough Structures highlight\", color,", "\"Just Enough Structures highlight\", $layout")
            replace("getTexture(TextureAtlas.LOCATION_BLOCKS).getTextureView()", "getTexture(TextureAtlas.LOCATION_BLOCKS).textureView()")
            replace("import net.minecraft.client.renderer.RenderPipelines;", "import net.minecraft.client.renderer.pipeline.RenderPipelines;")
            replace("RenderPipelines.GUI_TEXTURED", "net.minecraft.client.gui.GuiPipeline.TEXTURED")
            replace("DynamicTexture", "ThumbnailTexture")
            replace("encoder.copyTextureToBuffer(source, buffer, 0L, () -> {", "encoder.copyTextureToBuffer(source, buffer, 0L, 0);\n        RenderSystem.queueFencedTask(() -> {")
            replace("}, 0);", "});")
            replace("SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F)", "SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK)")
            replace("minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth()", "minecraft.mouseHandler.getScaledXPos(minecraft.getWindow())")
            replace("minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight()", "minecraft.mouseHandler.getScaledYPos(minecraft.getWindow())")
            replace("mc.mouseHandler.xpos()", "mc.mouseHandler.getScaledXPos(mc.getWindow())")
            replace("mc.mouseHandler.ypos()", "mc.mouseHandler.getScaledYPos(mc.getWindow())")
            replace(".map(FormattedText::getString)", ".map(text -> text.getString(Integer.MAX_VALUE))")
            replace("line -> line.getString().strip()", "line -> line.getString(Integer.MAX_VALUE).strip()")
            replace("Item bucket = block.defaultBlockState().getFluidState().getType().getBucket();",
                    "Item bucket = net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(block.defaultBlockState().getFluidState().getType().getBucket());")
            replace("isHoveredOrFocused()", "(isHovered() || isFocused())")
            replace("import net.minecraft.commands.SharedSuggestionProvider;", "import net.minecraft.commands.suggestions.SuggestionContext;")
            replace("SharedSuggestionProvider.suggestResource(", "SuggestionContext.suggestResource(")
            replace("Blobs.buffer(source.registryAccess())", "Blobs.buffer(source.getServer().registryAccess())")
            replace("RegistryAccess registries = ((RegistryFriendlyByteBuf) buf).registryAccess();",
                    "net.minecraft.core.HolderGetter.Provider registries = ((RegistryFriendlyByteBuf) buf).registries();")
            replace("import net.minecraft.world.level.NoiseColumn;", "import net.minecraft.world.level.levelgen.NoiseColumn;")
            replace("public int getBaseHeight(int x, int z,", "public int getFirstFreeHeight(int x, int z,")
            replace("RandomState.create(Regs.getter(", "RandomState.createForTesting(Regs.getter(")
            replace("seed, chunk, 0, level, b -> true)", "seed, chunk, level, b -> true)")
            replace("place).isValid();", "place) != null;")
            replace("if (!start.isValid()) {", "if (start == null) {")
            // In the game tests: Fabric's screen and HUD hooks read the mouse from the graphics too, the
            // test mod keeps the command tree, a template is copied by loading it, and a fluid fails a quad.
            replace("(s, graphics, mouseX, mouseY, partial) -> run.afterScreen(graphics)", "(s, graphics) -> run.afterScreen(graphics)")
            replace("(graphics, delta) -> run.afterHud(graphics)", "graphics -> run.afterHud(graphics)")
            replace("server.getCommands().getDispatcher()", "com.finndog.justenoughstructures.gametest.KeptCommands.dispatcher")
            replace("StructureTemplate copy = new StructureTemplate();", "StructureTemplate copy;")
            replace("copy.load(Regs.getter(BuiltInRegistries.BLOCK), ", "copy = StructureTemplate.load(Regs.getter(BuiltInRegistries.BLOCK), ")
            replace("FaultyFluids.tesselate(output.getBuilder(ChunkSectionLayer.TRANSLUCENT));", "FaultyFluids.tesselate(output);")
            replace("chestPrev.visible = chestNext.visible = steps;", "chestPrev.setVisible(steps);\n        chestNext.setVisible(steps);")
        }
        if (current.parsed >= "26.4") regex(true) {
            // A widget's visible flag is set and read through methods. The chained one above is left alone.
            replace("""([\w.]+)\.visible = (?!=)(?![^;]*\.visible = )([^;]+);""", "$1.setVisible($2);", "^$", "")
            replace("""\.visible\b(?!\s*=[^=])(?!\s*\()""", ".isVisible()", "^$", "")
            // A key event says whether it's a key held down repeating, which these never are.
            // Only the closing bracket is matched, as other rules change what's inside.
            replace("""(?<=new KeyEvent\([^()]{1,200})\)""", ", false)", "^$", "")
        }

        // Fabric API for 26.1 took the game's own names for these.
        if (loader == "fabric") {
            string(current.parsed >= "26.1") {
                replace("PayloadTypeRegistry.playC2S()", "PayloadTypeRegistry.serverboundPlay()")
                replace("PayloadTypeRegistry.playS2C()", "PayloadTypeRegistry.clientboundPlay()")
                replace("client.keybinding.v1.KeyBindingHelper", "client.keymapping.v1.KeyMappingHelper")
                replace("KeyBindingHelper.registerKeyBinding(", "KeyMappingHelper.registerKeyMapping(")
                replace("Screens.getButtons(", "Screens.getWidgets(")
            }
            // From 1.21.5 its game tests take Fabric's own annotation, with the vanilla one's settings under
            // new names. A test's batch becomes the environment it runs in, one for each batch.
            string(current.parsed >= "1.21.11") {
                replace("import net.minecraft.gametest.framework.GameTest;", "import net.fabricmc.fabric.api.gametest.v1.GameTest;")
                replace("@GameTest(template = ", "@GameTest(structure = ")
                replace("timeoutTicks = ", "maxTicks = ")
                replace("batch = \"", "environment = \"justenoughstructures_gametest:")
            }
        }
        // Forge for 26.1 made ModList all static. Only on these nodes, as elsewhere Stonecutter would run
        // the rules backwards.
        if (loader == "forge" && current.parsed >= "26.1") {
            string(true) {
                replace("ModList.get().", "ModList.")
            }
        }
        // Forge from 1.21.11 puts its own game test annotation where the game had one, with Fabric's
        // settings. Only on these nodes, as elsewhere Stonecutter would run the rules backwards.
        if (loader == "forge" && current.parsed >= "1.21.11") {
            string(true) {
                replace("import net.minecraft.gametest.framework.GameTest;", "import net.minecraftforge.gametest.GameTest;")
                replace("@GameTest(template = ", "@GameTest(structure = ")
                replace("timeoutTicks = ", "maxTicks = ")
                replace("batch = \"", "environment = \"justenoughstructures_gametest:")
            }
        }
        // NeoForge from 1.21.5 has no annotation for game tests, so the test mod has one of its own, with
        // the same settings as Fabric's, and registers what it marks. Only on these nodes, as elsewhere
        // Stonecutter would run the rules backwards.
        if (loader == "neoforge" && current.parsed >= "1.21.11") {
            string(true) {
                replace("import net.minecraft.gametest.framework.GameTest;", "import com.finndog.justenoughstructures.gametest.neoforge.GameTest;")
                replace("@GameTest(template = ", "@GameTest(structure = ")
                replace("timeoutTicks = ", "maxTicks = ")
                replace("batch = \"", "environment = \"justenoughstructures_gametest:")
            }
        }

        // Explorer's Compass names a few things differently from its Fabric 1.20.1 build. Only the files
        // that use it turn these on, with `//~ compass_names`. Each loader only gets its own: Stonecutter
        // also matches a rule's other side, which would get in the way of another loader's rule. Its
        // NeoForge build names them as its Forge one does, before 1.21.11.
        if (loader == "forge" || loader == "neoforge" && current.parsed < "1.21.11") {
            string(true, "compass_names") {
                replace("EXPLORERS_COMPASS_ITEM", "explorersCompass")
                replace("getAllowedStructureIDs", "getAllowedStructureKeys")
                replace("allowedStructureIDs", "allowedStructureKeys")
                replace("getStructureName", "getPrettyStructureName")
                replace("getStructureID", "getStructureKey")
            }
        }
        if (loader == "fabric") {
            string(current.parsed >= "1.21", "compass_names") {
                replace("getStructureID()", "getStructureId()")
                replace("compass.getState(", "compass.getCompassState(")
            }
            // Its builds from 1.21.11 moved its item to another package, and spell ID as Id.
            string(current.parsed >= "1.21.11", "compass_names") {
                replace("explorerscompass.items.", "explorerscompass.item.")
                replace("getAllowedStructureIDs", "getAllowedStructureIds")
                replace("ExplorersCompass.allowedStructureIDs", "ExplorersCompass.allowedStructures")
            }
        }
        // Its NeoForge builds from 1.21.11 took the Fabric build's names, keeping only its item's own. Only on
        // these nodes, as run backwards on older NeoForge ones it would undo the rule above.
        if (loader == "neoforge" && current.parsed >= "1.21.11") {
            string(true, "compass_names") {
                replace("EXPLORERS_COMPASS_ITEM", "explorersCompass")
                replace("explorerscompass.items.", "explorerscompass.item.")
                replace("getAllowedStructureIDs", "getAllowedStructureIds")
                replace("ExplorersCompass.allowedStructureIDs", "ExplorersCompass.allowedStructures")
                replace("getStructureID()", "getStructureId()")
                replace("compass.getState(", "compass.getCompassState(")
            }
        }
    }
}
