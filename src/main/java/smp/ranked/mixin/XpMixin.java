package smp.ranked.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import smp.ranked.RankedSmp;

@Mixin(ServerPlayer.class)
public class XpMixin {
    @ModifyVariable(method = "giveExperiencePoints", at = @At("HEAD"), argsOnly = true)
    private int rankedSmp$boostXp(int points) {
        if (points <= 0) return points;
        return (int) Math.round(points * RankedSmp.xpMultiplier((ServerPlayer) (Object) this));
    }
}
