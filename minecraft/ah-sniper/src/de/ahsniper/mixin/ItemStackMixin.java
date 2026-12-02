package de.ahsniper.mixin;

import de.ahsniper.AhSniper;
import de.ahsniper.Hooks;
import de.ahsniper.Market;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.List;

/** Hängt "AH-Richtwert" und "Ø verkauft" unten an jeden Item-Tooltip (Inventar, Truhen, AH …). */
@Mixin(ItemStack.class)
public abstract class ItemStackMixin {
    @Inject(method = "getTooltipLines(Lnet/minecraft/world/item/Item$TooltipContext;Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/TooltipFlag;)Ljava/util/List;",
            at = @At("RETURN"), cancellable = true)
    private void ahsniper$onTooltip(Item.TooltipContext ctx, Player player, TooltipFlag flag, CallbackInfoReturnable<List<Component>> cir) {
        try {
            Hooks.tooltipSeen = true;
            List<Component> base = cir.getReturnValue();
            if (base == null || base.isEmpty()) return;
            List<String> extra = Market.tooltip((ItemStack) (Object) this);
            if (extra.isEmpty()) return;
            List<Component> out = new ArrayList<>(base);
            for (String s : extra) out.add(Component.literal(s));
            cir.setReturnValue(out);
        } catch (Throwable t) {
            AhSniper.log("Fehler im Tooltip", t);
        }
    }
}
