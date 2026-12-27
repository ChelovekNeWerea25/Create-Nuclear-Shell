package com.greenmods.canonnukes.client;

import com.greenmods.canonnukes.CanonNukes;
import com.greenmods.canonnukes.network.ShakePayload;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;

/**
 * Camera shake for nuclear blasts. The server only sends a {@link ShakePayload},
 * the actual wobble is computed here so it is smooth and frame-rate independent.
 */
@EventBusSubscriber(modid = CanonNukes.MODID, value = Dist.CLIENT)
public final class ClientShakeHandler {

    /** Maximum camera rotation the shake can add, in degrees. */
    private static final float MAX_YAW = 7.0F;
    private static final float MAX_PITCH = 5.5F;
    private static final float MAX_ROLL = 5.0F;

    private static float intensity;
    private static int remainingTicks;
    private static int durationTicks = 1;

    private ClientShakeHandler() {
    }

    /** Called from the network thread-free handler of {@link com.greenmods.canonnukes.network.ShakePayload}. */
    public static void shake(float strength, int duration) {
        if (strength <= 0.0F || duration <= 0) return;

        // Keep the stronger of the running and the new shake instead of stacking them
        intensity = Math.max(intensity * (remainingTicks / (float) durationTicks), Math.min(1.0F, strength));
        durationTicks = duration;
        remainingTicks = duration;
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        if (remainingTicks > 0) {
            remainingTicks--;
            if (remainingTicks == 0) {
                intensity = 0.0F;
            }
        }
    }

    @SubscribeEvent
    public static void onCameraAngles(ViewportEvent.ComputeCameraAngles event) {
        if (remainingTicks <= 0 || intensity <= 0.0F) return;

        float fade = remainingTicks / (float) durationTicks;
        // ease out, the shake gets calmer towards the end
        float amplitude = intensity * fade * fade;

        double time = (System.nanoTime() / 1.0e9) * 38.0;
        float yaw = (float) (Math.sin(time * 1.31) * 0.6 + Math.sin(time * 2.83 + 1.1) * 0.4) * MAX_YAW * amplitude;
        float pitch = (float) (Math.sin(time * 1.73 + 0.4) * 0.6 + Math.sin(time * 3.17 + 2.2) * 0.4) * MAX_PITCH * amplitude;
        float roll = (float) Math.sin(time * 0.97 + 0.7) * MAX_ROLL * amplitude;

        event.setYaw(event.getYaw() + yaw);
        event.setPitch(event.getPitch() + pitch);
        event.setRoll(event.getRoll() + roll);
    }
}
