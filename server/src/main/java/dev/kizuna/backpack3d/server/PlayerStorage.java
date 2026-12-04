package dev.kizuna.backpack3d.server;

import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.SavedInventory;

/** 由服务器玩家 mixin 提供，随原版玩家存档读取与写入。 */
public interface PlayerStorage {
    String NBT_KEY = "backpack_storage_3d";

    SavedInventory bs3d$getInventory();

    void bs3d$setInventory(SavedInventory inventory);

    /** 只换入、不发 {@link WearableEquipment#CHANGED}：事务生成存档快照时临时换入候选，随后换回或正式提交。 */
    void bs3d$stageInventory(SavedInventory inventory);
}
