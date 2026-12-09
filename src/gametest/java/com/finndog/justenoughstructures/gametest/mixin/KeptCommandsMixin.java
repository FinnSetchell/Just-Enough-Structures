package com.finndog.justenoughstructures.gametest.mixin;

//? if >=26.4 {
/*import com.finndog.justenoughstructures.gametest.KeptCommands;
import com.finndog.justenoughstructures.server.JesCommands;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/^* Keeps the command tree JES registers its commands in: see {@link KeptCommands}. ^/
@Mixin(JesCommands.class)
abstract class KeptCommandsMixin {
    @Inject(method = "register", at = @At("HEAD"))
    private static void jesTest$keep(CommandDispatcher<CommandSourceStack> dispatcher, CallbackInfo ci) {
        KeptCommands.dispatcher = dispatcher;
    }
}
*///?}
