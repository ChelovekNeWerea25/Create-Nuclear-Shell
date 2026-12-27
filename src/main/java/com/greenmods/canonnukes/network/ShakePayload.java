package com.greenmods.canonnukes.network;

import com.greenmods.canonnukes.CanonNukes;

import io.netty.buffer.ByteBuf;

import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Tells the client to shake its camera.
 *
 * @param intensity 0..1, how hard the camera should shake
 * @param duration  how long the shake lasts, in ticks
 */
public record ShakePayload(float intensity, int duration) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<ShakePayload> TYPE = new CustomPacketPayload.Type<>(
            ResourceLocation.fromNamespaceAndPath(CanonNukes.MODID, "screen_shake"));

    public static final StreamCodec<ByteBuf, ShakePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.FLOAT, ShakePayload::intensity,
            ByteBufCodecs.VAR_INT, ShakePayload::duration,
            ShakePayload::new
    );

    @Override
    public CustomPacketPayload.Type<ShakePayload> type() {
        return TYPE;
    }
}
