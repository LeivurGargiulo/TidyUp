package dev.leivur.tidyup.mixin;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Window position/size (moves with the recipe book) and the slot under the cursor. */
@Mixin(AbstractContainerScreen.class)
public interface AbstractContainerScreenAccessor {
    @Accessor("leftPos") int tidyup$leftPos();
    @Accessor("topPos") int tidyup$topPos();
    @Accessor("imageWidth") int tidyup$imageWidth();
    @Accessor("imageHeight") int tidyup$imageHeight();
    @Accessor("hoveredSlot") Slot tidyup$hoveredSlot();
}
