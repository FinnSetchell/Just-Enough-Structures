package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.client.render.EditBar;
import com.finndog.justenoughstructures.client.render.EditOutlines;
import com.finndog.justenoughstructures.client.screen.EditContainerScreen;
import com.finndog.justenoughstructures.client.screen.EditSpawnerScreen;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.Codecs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.overrides.LootOverrides;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Handles each packet the server sends, the same on every loader. Each one is read on the thread the
 * loader delivers it on, then handed to the game thread. The loaders only connect their networking
 * to these.
 */
public final class ClientPackets {
    private static final Map<ResourceLocation, Handler> HANDLERS = new LinkedHashMap<>();

    static {
        on(JesNetwork.TRANSFER, (client, buf) -> {
            Blobs.Part part = Blobs.Part.read(buf);
            client.execute(() -> ClientRequests.onTransferPart(part));
        });

        on(JesNetwork.LOOT, (client, buf) -> {
            int requestId = buf.readVarInt();
            List<ItemStack> items = Codecs.readItems(buf);
            client.execute(() -> ClientRequests.onLoot(requestId, items));
        });

        on(JesNetwork.ODDS, (client, buf) -> {
            int requestId = buf.readVarInt();
            LootOdds odds = Codecs.readOdds(buf);
            client.execute(() -> ClientRequests.onOdds(requestId, odds));
        });

        on(JesNetwork.INDEX_PROGRESS, (client, buf) -> {
            Codecs.IndexProgress progress = Codecs.readIndexProgress(buf);
            client.execute(() -> ClientRequests.onIndexProgress(progress.done(), progress.total(), progress.failed(), progress.chestItems(),
                    progress.firstComing()));
        });

        on(JesNetwork.LOCATE, (client, buf) -> {
            Codecs.LocateReply reply = Codecs.readLocateReply(buf);
            client.execute(() -> ClientRequests.onLocate(reply.requestId(), reply.reply()));
        });

        on(JesNetwork.OPEN_BROWSER, (client, buf) -> {
            ResourceLocation structure = Codecs.readOpenBrowser(buf);
            client.execute(() -> JesClient.openBrowser(client, structure));
        });

        on(JesNetwork.EDIT_BOXES, (client, buf) -> {
            List<Codecs.EditBox> boxes = Codecs.readEditBoxes(buf);
            client.execute(() -> EditOutlines.set(client, boxes));
        });

        on(JesNetwork.EDIT_VOIDS, (client, buf) -> {
            Codecs.EditVoids voids = Codecs.readEditVoids(buf);
            client.execute(() -> EditOutlines.setVoids(client, voids));
        });

        on(JesNetwork.EDIT_BAR, (client, buf) -> {
            Codecs.EditBar bar = Codecs.readEditBar(buf);
            client.execute(() -> EditBar.set(client, bar));
        });

        on(JesNetwork.EDIT_SPAWNER, (client, buf) -> {
            Codecs.EditSpawner spawner = Codecs.readEditSpawner(buf);
            client.execute(() -> EditSpawnerScreen.open(client, spawner));
        });
        on(JesNetwork.EDIT_CONTAINER, (client, buf) -> {
            Codecs.EditContainer container = Codecs.readEditContainer(buf);
            client.execute(() -> EditContainerScreen.open(client, container));
        });

        on(JesNetwork.SETTINGS, (client, buf) -> {
            Codecs.BrowserSettings settings = Codecs.readBrowserSettings(buf);
            client.execute(() -> ClientRequests.onSettings(settings));
        });

        on(JesNetwork.OVERRIDES, (client, buf) -> {
            Map<ResourceLocation, LootOverrides.Status> statuses = Codecs.readOverrides(buf);
            client.execute(() -> ClientRequests.onOverrides(statuses));
        });

        on(JesNetwork.EDIT_REPLY, (client, buf) -> {
            Codecs.EditReply reply = Codecs.readEditReply(buf);
            client.execute(() -> ClientRequests.onEditReply(reply.requestId(), reply.message(), reply.odds()));
        });
    }

    private ClientPackets() {
    }

    private static void on(ResourceLocation channel, Handler handler) {
        HANDLERS.put(channel, handler);
    }

    /** Every channel the server can send on, and its handler. */
    public static Map<ResourceLocation, Handler> handlers() {
        return Collections.unmodifiableMap(HANDLERS);
    }

    @FunctionalInterface
    public interface Handler {
        /** Called where the packet arrives, with it still readable, which may be off the game thread. */
        void handle(Minecraft client, FriendlyByteBuf buf);
    }
}
