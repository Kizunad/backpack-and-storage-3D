package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;

/** 由服务器玩家 mixin 提供，随原版玩家存档读取与写入。 */
public interface PlayerStorage {
    String NBT_KEY = "backpack_storage_3d";

    /** 读之前先把挂件栏活栈的变化写回，读到的总是最新内容。 */
    SavedInventory bs3d$getInventory();

    void bs3d$setInventory(SavedInventory inventory);

    /** 只换入、不发 {@link WearableEquipment#CHANGED}：事务生成存档快照时临时换入候选，随后换回或正式提交。 */
    void bs3d$stageInventory(SavedInventory inventory);

    /** 不先写回挂件栏活栈的原始存档，只供 {@link HeldRedirect} 用。 */
    SavedInventory bs3d$storedInventory();

    /** 挂件栏激活时主手的活栈状态，只供 {@link HeldRedirect} 用；不保存。 */
    Object bs3d$hand();

    void bs3d$setHand(Object hand);
}
