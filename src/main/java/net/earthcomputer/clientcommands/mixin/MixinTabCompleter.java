package net.earthcomputer.clientcommands.mixin;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Set;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.earthcomputer.clientcommands.command.CommandManager;
import net.minecraft.util.TabCompleter;

/**
 * Adds client commands to the completions the server sends back.
 *
 * Method names are written out (remap = false): the first is the name in the
 * vanilla game, the second is the one used when running under Forge.
 */
@Mixin(TabCompleter.class)
public abstract class MixinTabCompleter {
    @Unique
    private String clientcommandsPrefix = "";

    // requestCompletions: receives the text left of the cursor
    @Inject(method = { "a(Ljava/lang/String;)V", "func_186838_a(Ljava/lang/String;)V" }, at = @At("HEAD"), remap = false)
    private void rememberPrefix(String prefix, CallbackInfo ci) {
        clientcommandsPrefix = prefix;
    }

    // setCompletions
    @ModifyVariable(method = { "a([Ljava/lang/String;)V", "func_186840_a([Ljava/lang/String;)V" }, at = @At("HEAD"), argsOnly = true, remap = false)
    private String[] addClientCompletions(String[] fromServer) {
        Set<String> all = new LinkedHashSet<>();
        Collections.addAll(all, fromServer);
        all.addAll(CommandManager.complete(clientcommandsPrefix));
        return all.toArray(new String[0]);
    }
}
