package dev.kizuna.backpack3d.api;

import com.google.protobuf.ByteString;
import com.google.protobuf.InvalidProtocolBufferException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import dev.kizuna.backpack3d.item.ContainerItems;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Mount;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Placement;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.WearableSlot;
import dev.kizuna.backpack3d.server.NpcWorn;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.HolderLookup;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 给附属用：让生物穿上背包、挂件和穿戴物（Gear 的甲、蒙面、夹板等）。真实物品随生物存档，外观同步给看得见它的人；
 * 同层互斥、和原版盔甲抢部位的规则都和玩家一样。玩家身上的装备不走这里，传玩家进来直接抛异常。
 */
public final class NpcEquipment {
    private static final Logger LOG = LoggerFactory.getLogger("backpack_storage_3d");
    /** 真实物品，只存在服务端，随生物存档。 */
    private static final AttachmentType<SavedInventory> WORN = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("bs3d", "npc_worn"), builder -> builder.persistent(
                    Codec.BYTE_BUFFER.comapFlatMap(NpcEquipment::parse,
                            saved -> ByteBuffer.wrap(saved.toByteArray()))));
    /** 别人看到的样子。不存档：载入时按真实物品重算，物品登记改了也不会留着旧样子。 */
    private static final AttachmentType<NpcAppearance> APPEARANCE = AttachmentRegistry.create(
            Identifier.fromNamespaceAndPath("bs3d", "npc_appearance"), builder -> builder.syncWith(
                    NpcAppearance.STREAM_CODEC, AttachmentSyncPredicate.all()));

    /** 服务端：生物身上的装备换了、磨了、碎了，或带着装备载入。给附属重算属性用；回调里不要再改同一个生物的装备。 */
    public static final Event<Changed> CHANGED = EventFactory.createArrayBacked(Changed.class,
            listeners -> npc -> {
                for (Changed listener : listeners) {
                    listener.changed(npc);
                }
            });

    @FunctionalInterface
    public interface Changed {
        void changed(LivingEntity npc);
    }

    private NpcEquipment() {}

    /**
     * 身上的一件。
     *
     * @param id 这一件在这个生物身上的编号，{@link #replaceWearables} 按它认
     * @param stack 真实物品的副本，改它不影响身上的
     * @param layers 占用的层（例如 armor_body、遮脸层、挂件层）；容器没有层，为空
     * @param mount 容器的挂点；不是容器时为 {@link Mount#MOUNT_DEFAULT}
     */
    public record Piece(String id, ItemStack stack, List<String> layers, Mount mount) {}

    /** 模组初始化时调一次：登记两份附加数据，并在生物载入、换主手时重算外观。 */
    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof LivingEntity living && living.hasAttached(WORN)) {
                refresh(living);
                CHANGED.invoker().changed(living);
            }
        });
        ServerEntityEvents.EQUIPMENT_CHANGE.register((living, slot, before, after) -> {
            // 从匣里、背上拿到手里的那件，身上不再画一份；放回去再画出来。
            if (slot == EquipmentSlot.MAINHAND && living.hasAttached(WORN)) {
                refresh(living);
            }
        });
    }

    /** 按物品登记的位置穿上一件（数量按一件算）。穿不上抛 {@link IllegalArgumentException}，身上原来的不变。 */
    public static void wear(LivingEntity npc, ItemStack stack) {
        put(npc, stack, null);
    }

    /** 同 {@link #wear(LivingEntity, ItemStack)}，容器指定挂在哪（胸前、背后、腰上哪一侧）。 */
    public static void wear(LivingEntity npc, ItemStack stack, Mount mount) {
        put(npc, stack, Placement.newBuilder().setMount(Objects.requireNonNull(mount, "mount")).build());
    }

    private static void put(LivingEntity npc, ItemStack stack, Placement placement) {
        requireNpc(npc);
        if (stack.isEmpty()) {
            throw new IllegalArgumentException("空物品穿不到身上");
        }
        store(npc, NpcWorn.wear(npc, saved(npc), stack, placement));
    }

    /**
     * 身上全部装备，先容器、再穿戴物、再挂件；没有时为空列表。只在服务端有内容。
     * 读不出来的那件（登记它的附属卸掉了）不列，存档里原样留着；结算伤害、算负重每刻都读这里，不能因为它抛异常。
     */
    public static List<Piece> worn(LivingEntity npc) {
        SavedInventory saved = saved(npc);
        var registries = npc.registryAccess();
        List<Piece> result = new ArrayList<>();
        for (var worn : saved.getWornList()) {
            ItemStack stack = readable(worn.getStackNbt(), registries);
            if (!stack.isEmpty()) {
                result.add(new Piece(ContainerItems.identity(stack), stack, List.of(), worn.getMount()));
            }
        }
        for (var worn : saved.getWornWearablesList()) {
            ItemStack stack = readable(worn.getStackNbt(), registries);
            if (!stack.isEmpty()) {
                result.add(new Piece(worn.getId(), stack,
                        worn.getSlotsList().stream().map(WearableSlot::getLayer).distinct().toList(),
                        Mount.MOUNT_DEFAULT));
            }
        }
        for (var worn : saved.getWornAccessoriesList()) {
            ItemStack stack = readable(worn.getStackNbt(), registries);
            if (!stack.isEmpty()) {
                result.add(new Piece(worn.getId(), stack, List.of(worn.getLayer()), Mount.MOUNT_DEFAULT));
            }
        }
        return List.copyOf(result);
    }

    private static ItemStack readable(ByteString stackNbt, HolderLookup.Provider registries) {
        try {
            return StackCodec.decode(stackNbt, registries);
        } catch (RuntimeException unreadable) {
            // 认不出的物品抛 IllegalArgumentException，截断或损坏的 NBT 抛 UncheckedIOException 或原版的 NBT 异常。
            // 载入重算外观时已经警告过，这里每刻都可能走到，不再写日志。
            return ItemStack.EMPTY;
        }
    }

    /** 全部脱下并返回脱下的真实物品，由调用方处置。 */
    public static List<ItemStack> clear(LivingEntity npc) {
        requireNpc(npc);
        List<ItemStack> removed = worn(npc).stream().map(Piece::stack).toList();
        npc.removeAttached(WORN);
        npc.removeAttached(APPEARANCE);
        if (!removed.isEmpty()) {
            CHANGED.invoker().changed(npc);
        }
        return removed;
    }

    /**
     * 按 {@link Piece#id} 换掉身上的穿戴物（磨了耐久、改了附魔）；空栈表示这件没了，从层上卸下销毁。
     * 只管穿戴物，容器和挂件不动；表里认不出的编号不理。
     */
    public static void replaceWearables(LivingEntity npc, Map<String, ItemStack> replacements) {
        requireNpc(npc);
        SavedInventory before = saved(npc);
        var next = before.toBuilder().clearWornWearables();
        for (var worn : before.getWornWearablesList()) {
            ItemStack replacement = replacements.get(worn.getId());
            if (replacement == null) {
                next.addWornWearables(worn);
            } else if (!replacement.isEmpty()) {
                next.addWornWearables(worn.toBuilder()
                        .setStackNbt(StackCodec.encode(replacement, npc.registryAccess())));
            }
        }
        SavedInventory after = next.build();
        if (!after.equals(before)) {
            store(npc, after);
        }
    }

    /** 看得见的样子，两端都能读；没穿东西时为 null。 */
    public static NpcAppearance appearance(LivingEntity npc) {
        return npc.getAttached(APPEARANCE);
    }

    private static void requireNpc(LivingEntity npc) {
        if (npc instanceof Player) {
            throw new IllegalArgumentException("玩家的装备走背包界面，不走生物的入口");
        }
        if (npc.level().isClientSide()) {
            throw new IllegalStateException("生物的装备只能在服务端改");
        }
    }

    private static SavedInventory saved(LivingEntity npc) {
        return npc.getAttachedOrElse(WORN, SavedInventory.getDefaultInstance());
    }

    private static void store(LivingEntity npc, SavedInventory saved) {
        npc.setAttached(WORN, saved);
        refresh(npc);
        CHANGED.invoker().changed(npc);
    }

    private static void refresh(LivingEntity npc) {
        NpcAppearance next = null;
        try {
            next = NpcWorn.appearance(saved(npc), npc.getMainHandItem(), npc.registryAccess());
        } catch (RuntimeException failure) {
            // 装它的附属卸掉，或存档里的物品坏了：这个生物照常在，只是身上不画，存档原样留着。
            LOG.warn("{} 身上的装备读不出来，不画", npc, failure);
        }
        if (next == null) {
            npc.removeAttached(APPEARANCE);
        } else if (!next.equals(npc.getAttached(APPEARANCE))) {
            // 没变就不写，写一次就要给每个看得见它的人发一次。
            npc.setAttached(APPEARANCE, next);
        }
    }

    private static DataResult<SavedInventory> parse(ByteBuffer bytes) {
        try {
            return DataResult.success(SavedInventory.parseFrom(bytes.duplicate()));
        } catch (InvalidProtocolBufferException failure) {
            return DataResult.error(() -> "生物装备存档读不出来：" + failure.getMessage());
        }
    }
}
