package smp.ranked.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import smp.ranked.RankedSmp;

@Mixin(LivingEntity.class)
public class PotionMixin {
    @ModifyVariable(method = "addEffect(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), argsOnly = true)
    private MobEffectInstance rankedSmp$longerEffects(MobEffectInstance effect) {
        if (!((Object) this instanceof ServerPlayer player)) return effect;
        // Only helpful, timed effects get longer.
        if (effect.isInfiniteDuration() || effect.isAmbient() || !effect.getEffect().value().isBeneficial()) return effect;
        int duration = (int) Math.round(effect.getDuration() * RankedSmp.potionMultiplier(player));
        return new MobEffectInstance(effect.getEffect(), duration, effect.getAmplifier(),
                effect.isAmbient(), effect.isVisible(), effect.showIcon());
    }
}
