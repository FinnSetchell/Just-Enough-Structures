package com.finndog.justenoughstructures.client;

import com.finndog.justenoughstructures.client.render.EditBar;
import com.finndog.justenoughstructures.client.render.EditOutlines;
import com.finndog.justenoughstructures.client.screen.EditContainerScreen;
import com.finndog.justenoughstructures.client.screen.EditSpawnerScreen;
import com.finndog.justenoughstructures.loot.LootOdds;
import com.finndog.justenoughstructures.network.Blobs;
import com.finndog.justenoughstructures.network.JesNetwork;
import com.finndog.justenoughstructures.network.LootCodecs;
import com.finndog.justenoughstructures.network.Messages;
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
            List<ItemStack> items = LootCodecs.readItems(buf);
            client.execute(() -> ClientRequests.onLoot(requestId, items));
        });

        on(JesNetwork.ODDS, (client, buf) -> {
            int requestId = buf.readVarInt();
            LootOdds odds = LootCodecs.readOdds(buf);
            client.execute(() -> ClientRequests.onOdds(requestId, odds));
        });

        on(JesNetwork.INDEX_PROGRESS, (client, buf) -> {
            Messages.IndexProgress progress = Messages.readIndexProgress(buf);
            client.execute(() -> ClientIndex.onIndexProgress(progress.done(), progress.total(), progress.failed(), progress.chestItems(),
                    progress.firstComing()));
        });

        on(JesNetwork.LOCATE, (client, buf) -> {
            Messages.LocateReply reply = Messages.readLocateReply(buf);
            client.execute(() -> ClientRequests.onLocate(reply.requestId(), reply.reply()));
        });

        on(JesNetwork.OPEN_BROWSER, (client, buf) -> {
            ResourceLocation structure = Messages.readOpenBrowser(buf);
            client.execute(() -> JesClient.openBrowser(client, structure));
        });

        on(JesNetwork.EDIT_BOXES, (client, buf) -> {
            List<Messages.EditBox> boxes = Messages.readEditBoxes(buf);
            client.execute(() -> EditOutlines.set(client, boxes));
        });

        on(JesNetwork.EDIT_VOIDS, (client, buf) -> {
            Messages.EditVoids voids = Messages.readEditVoids(buf);
            client.execute(() -> EditOutlines.setVoids(client, voids));
        });

        on(JesNetwork.EDIT_BAR, (client, buf) -> {
            Messages.EditBar bar = Messages.readEditBar(buf);
            client.execute(() -> EditBar.set(client, bar));
        });

        on(JesNetwork.EDIT_SPAWNER, (client, buf) -> {
            Messages.EditSpawner spawner = Messages.readEditSpawner(buf);
            client.execute(() -> EditSpawnerScreen.open(client, spawner));
        });
        on(JesNetwork.EDIT_CONTAINER, (client, buf) -> {
            Messages.EditContainer container = Messages.readEditContainer(buf);
            client.execute(() -> EditContainerScreen.open(client, container));
        });

        on(JesNetwork.SETTINGS, (client, buf) -> {
            Messages.BrowserSettings settings = Messages.readBrowserSettings(buf);
            client.execute(() -> ClientRequests.onSettings(settings));
        });

        on(JesNetwork.OVERRIDES, (client, buf) -> {
            Map<ResourceLocation, LootOverrides.Status> statuses = Messages.readOverrides(buf);
            client.execute(() -> PackToolsRequests.onOverrides(statuses));
        });

        on(JesNetwork.EDIT_REPLY, (client, buf) -> {
            Messages.EditReply reply = Messages.readEditReply(buf);
            client.execute(() -> PackToolsRequests.onEditReply(reply.requestId(), reply.message(), reply.odds()));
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
