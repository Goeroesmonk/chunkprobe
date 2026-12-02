package com.example.chunkprobe.mixin;

import com.example.chunkprobe.ChunkProbeClient;
import net.minecraft.client.network.ClientPlayNetworkHandler;
import net.minecraft.network.packet.s2c.play.BlockUpdateS2CPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayNetworkHandler.class)
public class ClientPlayNetworkHandlerMixin {
    @Inject(method = "onBlockUpdate", at = @At("HEAD"))
    private void chunkprobe$onBlockUpdate(BlockUpdateS2CPacket packet, CallbackInfo ci) {
        ChunkProbeClient.onBlockUpdate(packet.getPos(), packet.getState());
    }
}
