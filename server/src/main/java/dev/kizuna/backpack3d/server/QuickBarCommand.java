package dev.kizuna.backpack3d.server;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.service.ContainerTree;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * 切换自己的快捷栏：/bs3d bar vanilla、/bs3d bar accessory [格]。格从 1 数，按挂件栏的顺序。
 * 和切换键走同一个服务端入口，挂件栏界面做好之前用它联调。
 */
public final class QuickBarCommand {
    // 挂件栏最多画 16 格，数字超出时照样交给服务端核对后拒绝。
    private static final int MAX_SLOT_NUMBER = 64;

    private QuickBarCommand() {}

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
            var slot = Commands.argument("slot", IntegerArgumentType.integer(1, MAX_SLOT_NUMBER))
                    .executes(QuickBarCommand::selectSlot);
            var accessory = Commands.literal("accessory")
                    .executes(context -> run(context, true, null))
                    .then(slot);
            var vanilla = Commands.literal("vanilla").executes(context -> run(context, false, null));
            var bar = Commands.literal("bar").then(vanilla).then(accessory);
            dispatcher.register(Commands.literal("bs3d").then(bar));
        });
    }

    private static int selectSlot(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        int number = IntegerArgumentType.getInteger(context, "slot");
        List<QuickSlotRef> order = new ContainerTree(player.registryAccess(),
                ((PlayerStorage) player).bs3d$getInventory(), new ArrayList<>()).barOrder();
        if (number > order.size()) {
            context.getSource().sendFailure(Component.literal("挂件栏没有第 " + number + " 格"));
            return 0;
        }
        return run(context, true, order.get(number - 1));
    }

    private static int run(CommandContext<CommandSourceStack> context, boolean accessory, QuickSlotRef select)
            throws CommandSyntaxException {
        ServerPlayer player = context.getSource().getPlayerOrException();
        try {
            HeldRedirect.switchBar(player, accessory, select);
        } catch (IllegalArgumentException refused) {
            context.getSource().sendFailure(Component.literal(refused.getMessage()));
            return 0;
        }
        return 1;
    }
}
