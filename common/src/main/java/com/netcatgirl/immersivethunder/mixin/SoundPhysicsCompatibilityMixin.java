package com.netcatgirl.immersivethunder.mixin;

import com.netcatgirl.immersivethunder.Constants;
import com.netcatgirl.immersivethunder.ThunderSoundInterface;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.sonicether.soundphysics.SoundPhysics", remap = false)
public abstract class SoundPhysicsCompatibilityMixin {

    // Sound Physics measures obstruction in occlusion units, not block count.
    @Unique
    private static final double HEAVY_OCCLUSION = 4.0D;

    @Unique
    private static final double MAX_OCCLUSION_REDUCTION = 0.30D;

    // Reuse Sound Physics' world snapshot, collision shapes and material settings.
    @Shadow(remap = false)
    private static double runOcclusion(Vec3 from, Vec3 to) {
        throw new AssertionError();
    }

    @Inject(
            method = "calculateOcclusion",
            at = @At("RETURN"),
            cancellable = true,
            require = 0,
            remap = false
    )
    private static void immersivethunder$adjustThunderOcclusion(
            Vec3 soundPosition,
            Vec3 playerPosition,
            SoundSource soundSource,
            @Coerce Object soundEvent,
            CallbackInfoReturnable<Double> callback
    ) {
        double occlusion = callback.getReturnValueD();
        if (!Double.isFinite(occlusion) || occlusion <= 0.0D
                || !immersivethunder$isReplacementThunder(soundEvent)) {
            return;
        }

        double distance = soundPosition.distanceTo(playerPosition);
        if (!Double.isFinite(distance) || distance >= ThunderSoundInterface.closeDistance) {
            return;
        }

        double proximity = 1.0D - distance / ThunderSoundInterface.closeDistance;
        double transmission = Math.max(0.0D, 1.0D - occlusion / HEAVY_OCCLUSION);
        double direct = occlusion * (1.0D - MAX_OCCLUSION_REDUCTION * proximity * transmission);

        // The strike point can be hidden behind a sill while the bolt is visible.
        // Keep a single sound, using the clearest path only for its filter.
        double alternate = immersivethunder$openPath(soundPosition, playerPosition);
        if (alternate < direct) {
            double t = Math.min(1.0D, 2.0D * proximity);
            direct += (alternate - direct) * t * t * (3.0D - 2.0D * t);
        }
        if (direct < occlusion) {
            callback.setReturnValue(direct);
        }
    }

    @Unique
    private static double immersivethunder$openPath(Vec3 strike, Vec3 listener) {
        // Higher parts of the lightning channel contribute progressively less clarity.
        for (int height = 2; height <= 16; height *= 2) {
            if (runOcclusion(listener, strike.add(0, height, 0)) == 0.0D) {
                return 0.05D + height * 0.01D;
            }
        }

        // Check for a short path around a door frame. Both legs must be clear,
        // so an air pocket on the other side of a solid wall cannot transmit sound.
        Vec3 channel = strike.add(0, 10, 0);
        // Sample at one-block intervals so a doorway still works off-centre.
        final int radius = 3;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                    continue;
                }
                Vec3 opening = listener.add(dx, 0, dz);
                if (runOcclusion(listener, opening) == 0.0D && runOcclusion(channel, opening) == 0.0D) {
                    return 0.35D;
                }
            }
        }
        return Double.POSITIVE_INFINITY;
    }

    @Unique
    private static boolean immersivethunder$isReplacementThunder(Object soundEvent) {
        if (soundEvent instanceof SoundEvent event) {
            soundEvent = event.location();
        }
        if (soundEvent instanceof String id) {
            return Constants.THUNDER_CLOSE.toString().equals(id)
                    || Constants.THUNDER_MEDIUM.toString().equals(id)
                    || Constants.THUNDER_FAR.toString().equals(id);
        }
        return Constants.THUNDER_CLOSE.equals(soundEvent)
                || Constants.THUNDER_MEDIUM.equals(soundEvent)
                || Constants.THUNDER_FAR.equals(soundEvent);
    }
}
