package com.example.chunkprobe;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.client.network.PendingUpdateManager;
import net.minecraft.network.packet.c2s.play.PlayerActionC2SPacket;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayDeque;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentHashMap;

/**
 * /chunkprobe <chunkX> <chunkZ> [radius]
 *
 * For each target chunk, sends a START_DESTROY_BLOCK action at the chunk's centre on the
 * world's bottom layer (solid bedrock in the Overworld/Nether). The position is far outside
 * interaction range so the server rejects the action, but it replies with a block update
 * for that position. Non-air in the reply => the chunk is loaded server-side.
 * Air/no reply => unloaded (or void dimension, where results are ambiguous).
 */
public class ChunkProbeClient implements ClientModInitializer {
    private static final int PER_TICK = 4;          // packets per tick (rate limit)
    private static final int TIMEOUT_TICKS = 100;
    private static final int MIN_DISTANCE = 16;     // never probe near the player (could really break blocks)

    private static final Queue<BlockPos> queue = new ArrayDeque<>();
    private static final Map<BlockPos, Integer> awaiting = new ConcurrentHashMap<>();
    private static int tickCounter, sent, loaded, empty, noReply;
    private static boolean active;

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(ChunkProbeClient::tick);
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) ->
            dispatcher.register(ClientCommandManager.literal("chunkprobe")
                .then(ClientCommandManager.literal("stop").executes(c -> { stop(); return 1; }))
                .then(ClientCommandManager.argument("cx", IntegerArgumentType.integer())
                    .then(ClientCommandManager.argument("cz", IntegerArgumentType.integer())
                        .executes(c -> start(c, 0))
                        .then(ClientCommandManager.argument("radius", IntegerArgumentType.integer(0, 16))
                            .executes(c -> start(c, IntegerArgumentType.getInteger(c, "radius"))))))));
    }

    private static int start(CommandContext<FabricClientCommandSource> ctx, int radius) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientWorld world = mc.world;
        if (world == null || mc.player == null) return 0;
        int cx = IntegerArgumentType.getInteger(ctx, "cx"), cz = IntegerArgumentType.getInteger(ctx, "cz");
        int y = world.getBottomY();
        queue.clear(); awaiting.clear();
        sent = loaded = empty = noReply = 0;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                BlockPos pos = new BlockPos((cx + dx) * 16 + 8, y, (cz + dz) * 16 + 8);
                if (pos.getSquaredDistance(mc.player.getPos()) < MIN_DISTANCE * MIN_DISTANCE) continue;
                queue.add(pos);
            }
        }
        active = true;
        msg("Probing " + queue.size() + " chunk(s)...");
        return 1;
    }

    private static void stop() { queue.clear(); awaiting.clear(); active = false; msg("Stopped."); }

    private static void tick(MinecraftClient mc) {
        tickCounter++;
        if (!active) return;
        ClientPlayNetworkHandler handler = mc.getNetworkHandler();
        ClientWorld world = mc.world;
        if (handler == null || world == null) { active = false; return; }

        for (int i = 0; i < PER_TICK && !queue.isEmpty(); i++) {
            BlockPos pos = queue.poll();
            int seq;
            // Same sequencing the vanilla interaction manager uses, so real actions stay in sync.
            try (PendingUpdateManager pum = world.getPendingUpdateManager().incrementSequence()) {
                seq = pum.getSequence();
            }
            awaiting.put(pos, tickCounter);
            handler.sendPacket(new PlayerActionC2SPacket(
                PlayerActionC2SPacket.Action.START_DESTROY_BLOCK, pos, Direction.UP, seq));
            sent++;
        }

        awaiting.entrySet().removeIf(e -> {
            if (tickCounter - e.getValue() > TIMEOUT_TICKS) { noReply++; return true; }
            return false;
        });

        if (queue.isEmpty() && awaiting.isEmpty()) {
            active = false;
            msg("Done. sent=" + sent + " loaded=" + loaded + " empty/unloaded=" + empty + " noReply=" + noReply);
        }
    }

    /** Called from the mixin on any network thread. */
    public static void onBlockUpdate(BlockPos pos, BlockState state) {
        if (awaiting.remove(pos) == null) return;
        if (state.isAir()) { empty++; return; }
        loaded++;
        int cx = pos.getX() >> 4, cz = pos.getZ() >> 4;
        msg("Chunk [" + cx + ", " + cz + "] LOADED (" + state.getBlock().getName().getString() + ")");
    }

    private static void msg(String s) {
        MinecraftClient mc = MinecraftClient.getInstance();
        mc.execute(() -> { if (mc.player != null) mc.player.sendMessage(Text.literal("[ChunkProbe] " + s), false); });
    }
}
