# 验证状态

适用：`0.1.0-SNAPSHOT`，业务协议 **v10**，玩家保存格式 **5**、地面保存格式 **1**，尚未发布。

## 2026-12-07：挂件佩戴渲染与附属读写挂件格（第 5 刀）

- `WornAccessoriesGameTest.replaceSwapsOnlyWhenTheSlotStillHoldsTheExpectedStack`：`expected` 对不上、不合过滤、格不存在、挂件不在身上都不换且修订号不变；对得上才换，修订号加一；列出的格是副本。
- `WornAccessoriesGameTest.replacingTheHeldSlotChangesTheMainHand`：正当主手的那一格换完，主手就是新物品，原版背包不多不少。
- `WornAccessoriesGameTest.visibleSegmentsFollowTheSlotContents`：登记了可见段的挂件，外观里的组名随格内物品变；没登记的不带组名；重复登记被拒。
- `WornAccessoriesGameTest.backAccessoriesMoveOutwardWhenAPackIsOnTheBack`：背上背篓后，背上的弓在外观里改用 `offset_with_pack`。
- `AccessoryAppearanceTest`（单测）：解析器拿到的是副本；解析器抛错、返回 `null`、名单含 `null` 都照整件画。
- `AccessoryRegistrationsTest`：骨名不在挂件骨表里（例如写成原版部件名 `body`）整份清单拒绝。
- 客户端 `runClientAccessoryStrip` 另截 `worn-accessories-back`、`worn-accessories-front`、`worn-accessories-empty-case`（夹具模型是几块纯色方块）。

## 2026-12-04：云端审查 C1 修复与保存口径

保存口径改了（理由见[通信和持久化](Protocol.md)）：只在玩家身上的转移不再每笔立即写玩家文件，随原版自动存档、下线、停服一起落盘；涉及地面背包的转移仍经地面日志与玩家文件同一笔提交；死亡落包也只改内存，随死者下一次保存或更早的地面日志一起写出，死亡当下不写玩家文件。

新增用例，每条先在撤掉修复的对照树里确认失败：

- `PlayerSaveGameTest`：箱子→随身袋之后不存档，磁盘上的玩家文件与转移前逐字节相同；自动存档、下线保存后读回的库存与内存一致（停服同走 `PlayerList.saveAll`）。
- `DeathDropGameTest.deathWritesNothingUntilPlayerSaveThenBothSidesTogether`：死亡当下玩家文件和地面目录都不变，保存后玩家文件身上已空、地面目录里有落下的包。`groundCommitByAnotherPlayerCarriesDeadPlayersFile`：死者未保存时别人取包，死者的玩家文件随同一笔日志写出。`deathDropAnnouncesEquipmentChangeOnceWithoutCandidateRollback`：装备变更只发一次。
- `GroundJournalTest`：一笔日志写出多位玩家；格式 1 的单人日志照常重放；原子写入后刷新目录。
- `GroundTransferTest.storedItemIdentityIsAssignedByServerNotByClientOperation`：存入物品的实例 ID 由服务端生成，不用客户端操作号。
- `GroundMarkerGameTest`：流体冲不走、凋灵与末影龙毁不掉地面标记；区块重载不覆盖标记格里已放的方块。
- `GroundInventoryTest.catalogIsGroupedByDimensionAndChunkForChunkLoads`：区块载入只看本区块的包。
- `DeathDropGameTest.groundRecoveryDropsOpenBagsWithoutBreakingTheSessionTick`（审查轻 1）：地面库存进恢复态后，开着地面背包的会话 tick 不再抛 `IllegalStateException`，地面窗口作废、快照里不再有它，再开是普通拒绝。
- `WornEquipmentSyncGameTest.trackedPlayerAppearanceReachesTheViewer`（审查轻 3）：外观同步改用世界实体表按 UUID 直取被追踪的玩家（原来逐个扫玩家，总量 O(n³)），看得见的玩家照样收到外观。旧查法这条也过，所以负对照是把查找改成恒找不到；复杂度没有测。
- `WornLidGameTest`（12-22）：本人开身上的包，服务端记到、观察者收到的外观里只有那只 `lid_open`；全部合上、单只合上、不在身上的 ID、倒下（走 `VolumeServer.died`）、下线（会话关闭）、换到下界都不留「开着」。`OpenLidsTest` 测记录本身（上限 8、卸下的顺手清），`WornEquipmentSyncTest.openLidMarksOnlyThatWornContainerAndClosedBytesStayUnchanged` 测合着时外观逐字节不变。

## 2026-12-03：帮助面板里的立体示范

真客户端录像 `:client:runClientHelpDemos`（`HelpDemoRecording`，和死亡掉落录像、挂件条截图同在 `clientTest` 源码集；各段用 `-Dbs3d.clienttest` 点名，各自的运行任务已经带上）：进单机世界打开 3D 背包，点 **i**，正文一屏放不下就用滚轮滚到底再截一张（滚不到底算失败），再把五个示范按钮挨个点一遍。每段从头放到尾、隔 5 刻截一张图（`build/clienttest-help/<运行名>/screenshots/help-<序号>-<名字>.png`），核对画面里有方块或人、出现过按键提示、步数和数据一致，再点一下回到文字；最后 ESC 只关帮助。成功标记 `BS3D_HELP_DEMOS_OK`。

## 2026-11-13：生存合成配方

新增 `server` 的 `gametest` 源集与 `runGametest`（`-PgametestRun=<新名字>` 选新目录新世界，正式包不含这里的代码）。`ContainerRecipeGameTest.everyContainerCraftsFromVanillaMaterialsAndUnlocksOnItsMainMaterial` 在真服务器加载数据包后，对注册表里 `bs3d` 命名空间的十件物品逐件检查：同名配方存在；用配方每格的第一种材料摆满工作台，原版选中的就是这份配方（没有被原版配方抢走），产出本物品；`recipes/tools/` 下的解锁进度存在、发这份配方；一个新玩家背包里进了进度写的主材料后，配方书里出现这份配方。

## 2026-11-13：四阶段验收恢复通过

四阶段 smoke 上一次整跑通过是 2026-11-02，此后坏了三处，都在验收自身，产品行为没有改：

- **第二阶段停在 `BASKET_TO_BACK`**：2026-11-07 起，拖到人物上的释放落点由 `WornPreview.equipmentAt` 决定，只有落在人物或身上容器上才算穿戴（见[非容器穿戴](Wearables.md)）。验收找落点用的 `VolumeScreen.containerPlacementAt` 仍只看躯干挂点盒，选中的第一个点在人物轮廓外，释放后不发任何请求，修订号停在 16。现在该查询与释放用同一条件。
- **第三阶段压在 240 秒总超时上**：地面阶段两次全屏逐像素找模型，每个像素要对身上和地面全部容器的每个方块做命中；2026-11-02 换成 175 个方块的灵草囊后，两次扫描各约 2 分钟，整阶段 233–240 秒，时过时不过。现在与第一、二阶段一样只扫模型投影范围，两步合计约 1 秒。
- **`gradlew` 丢了执行位**（2026-11-07 的提交把模式改成了 100644），`scripts/smoke.py` 直接执行它会报权限错误。已恢复为 100755。

Java 25 `test build :server:compileSmokeJava` 通过：客户端 **50 项**、服务端 **131 项**，无失败、错误或跳过。`scripts/smoke.py` 从头整跑两遍均通过，修订号依次为 **8、24、27、28**，各约 3.5 分钟；运行目录 `build/smoke/3398fc27e92c/`、`build/smoke/058819aa6ed4/`。负对照三条均变红后还原：落点查询不看人物（停在 `BASKET_TO_BACK`）、人物上释放不发穿戴请求（停在 `BASKET_TO_BACK`）、拖到地面模型不收纳（地面阶段停在第 4 步）。日志在远程会话仓库 `handoff/bs3d-basket-20261113/logs/`。没有提交或推送。

## 2026-11-11：放置物品的开合进度与包围盒

已实现：`bs3d:placed` 加可选 `progress`（0–1，缺省 0），按模型 `open` 剪辑取样；`PlacedModels` 的开剪辑改为按约定名自动找，合剪辑仍禁用，方块里画进度 0。放置物品的包围盒改按模型在该进度下的实际外形报（`ModelAsset.corners` 与取景边界共用），修掉物品按一格方块报包围盒、掉落物离地浮起的问题。契约见[模型资源](Model-Resources.md)。业务协议、保存格式不变。

Java 25 `test build :server:compileSmokeJava :client:runResourceSmoke` 通过：客户端 **48 项**（`PlacedModelsTest` 改 1 项为「只按约定名找开剪辑」，新增 2 项：`progress` 缺省 0、超出 0–1 拒绝；一根绕底面转 90° 的立柱在进度 0/1 时包围盒分别为立着和躺平）、服务端 **117 项**，无失败、错误或跳过。资源验收运行目录 `build/smoke/knife-progress-20261111b/resource-client/`，13 项与上一轮相同，末项 `placed-model`。日志为远程会话仓库 `handoff/brewing-models-r2-20261110/wiring/logs/bs3d-test-build-smoke.log`。

已验证（2026-11-11，炼药附属真实客户端截图，远程会话仓库 `handoff/brewing-models-r2-20261110/screenshots/s9-wiring/`）：药刀物品栏、展示框、人偶手持为进度 1（开），掉落物为进度 0（合），手持时随 PA 开刃剪辑的 `open` 轨道由合到开；药刀、晒药匾和两件炉具的掉落物在上下浮动最低点离地约 1/16 格，和同机位的原版炼药锅一样，不再浮起 0.16 格。`git diff --check` 通过。没有提交或推送。

## 2026-11-10：放置模型（方块与物品）

已实现：客户端入口 `PlacedModels`，供其他模组登记随 JAR 分发的 `.bbmodel`，经方块实体渲染器按方块状态和水平朝向画在方块位置上，并以 `bs3d:placed` 特殊物品模型画在手持、物品栏和掉落物上。放置模型按 `raw_segments` 原坐标加载，玩家 `config.toml` 同 ID 覆盖几何与贴图。契约见[模型资源](Model-Resources.md)「放置模型（方块与物品）」。业务协议、保存格式不变。

Java 25 `test build :server:compileSmokeJava :client:runResourceSmoke` 通过：客户端 **46 项**（含新增 `PlacedModelsTest` 3 项：按原坐标分段加载且无动画音效、同 ID 重复登记拒绝、原点落在底面中心且正面随朝向转）、服务端 **117 项**，无失败、错误或跳过。资源验收在 Xvfb、`LIBGL_ALWAYS_SOFTWARE=1`、`ALSOFT_DRIVERS=null` 下运行，运行目录 `build/smoke/placed-20261110/resource-client/`，`resources-ok.txt` 末项为 `placed-model`：验收模组登记的放置模型随首次扫描加载，损坏的 `config.toml` 不连带停用它。日志为远程会话仓库 `handoff/brewing-models-20261110/logs/bs3d-test-build-smoke.log`。

已验证（在炼药附属里）：炼药附属 `clienttest` 的真实客户端截图里，铁火盆、铁炉座、药材箱按 `facing` 四向转动，药刀和三件器具在手持、物品栏、掉落物和创造页都画出，截图存于远程会话仓库 `handoff/brewing-models-20261110/screenshots/`。未验证：方块破坏裂纹（不叠加，按设计）、物品展示框、玩家用 `config.toml` 覆盖放置模型的实际游戏画面、Windows 实例。Wiki 链接检查与 `git diff --check` 通过。没有提交或推送。

## 2026-11-03：非容器穿戴、原坐标分段模型与枯藤腰带

新增 `wearable` 物品种类、骨名与偏移绑定、独立穿戴层、非容器装备保存与同步，以及 UI 层标签；模型增加 `raw_segments` 模式和具名顶层组的段视图。枯藤腰带作为第十件 Bong 容器登记，内部容量 2×1×1、外部占格 2×1×2、使用腰环，原有九件容量与模型不变。公开契约与后续接入边界见[非容器穿戴](Wearables.md)。

Java 25 `test build :server:compileSmokeJava :client:runResourceSmoke` 通过：客户端 **41 项**、服务端 **108 项**，共 **149 项**，无失败、错误或跳过。长期回归覆盖真实栈 UUID/NBT 和占格保留、穿戴与收纳往返、嵌套后再穿戴、同层及肩甲/身甲冲突、伪造落点、重复身份、失败不写库存与收据、光标取出、旧格式 3 容器存档升级、公开外观不泄漏私有字段、分段坐标/UV/命中和独立层标签。最终构建日志为 `/home/kiz/Code-gear/bs3d-g0-final.log`，结果 `BUILD SUCCESSFUL in 2m 2s`。

真实 Fabric 客户端资源验收使用 Xvfb、`LIBGL_ALWAYS_SOFTWARE=1`、`ALSOFT_DRIVERS=null`，运行目录为 `build/smoke/g0-resources-20261103-c/resource-client/`：

- `resources-ok.txt`：原有配置覆盖、撤销、坏文件隔离、声音解码与重载回归通过；十件 Bong 容器和附属 `raw_segments` 夹具加载通过。
- `wearable-slots-ok.txt`：17 个穿戴层分别命中；`wearable-slots.png` 已人工查看，真实字体和主题下标签可读、无重叠，头饰/眼饰/面饰各自独立。
- 客户端正常退出，Gradle 返回 0。前两次默认驱动运行虽然产出资源断言与截图，但退出时发生原生 SIGSEGV（134），均记为失败；最终按既有 Mesa 环境验收记录使用软件渲染复验成功。失败日志为 `/home/kiz/Code-gear/bs3d-g0-resources.log`、`/home/kiz/Code-gear/bs3d-g0-resources-b.log`。

所有 Gradle 调用在检查门闸空闲后串行运行并使用 `--no-daemon`。本轮没有启动 `scripts/smoke.py` 的双 Gradle 四阶段专服/客户端流程；穿脱事务由上述回归测试验证，资源与标签由真实客户端验证，未做联网穿脱的完整鼠标操作验收。没有验收 PA 跟骨、实际穿搭模型、披风动画、War 防御、原版盔甲互斥、负重或 Windows 实例；这些不属于本次上游交付。

`import_bong_gear.py --check`、Wiki 链接检查、`git diff --check` 通过；两端生产 JAR 不含 smoke 类、清单或测试夹具，包含新增协议类与各自负责的腰带资源。没有提交或推送。

## 2026-11-02：移除草包、背篓、收纳箱，新增「背包与收纳」物品栏

删除 `bs3d:grass_pouch`、`bs3d:back_basket`、`bs3d:storage_box` 及其物品模型、贴图、语言键、默认 `config.toml` 与首次启动模板，仓库根 `models/` 一并删除；客户端不再生成任何默认配置。新增创造物品栏 `bs3d:containers`，九件 Bong 装备和省略 `creative_tab` 的附属清单条目都进入这里。玩家保存格式只接受 3，第 1、2 版升级路径删除。旧存档不做兼容：三件的实例与其他未注册物品一样按损坏数据拒绝读取，见[通信和持久化](Protocol.md)。业务协议 v7 不变。

Java 25 `test --rerun build :server:compileSmokeJava :client:compileSmokeJava` 通过：客户端 **37 项**、服务端 **95 项**，共 **132 项**，无失败或跳过。相对 2026-11-01 新增 3 项：物品栏默认归属 1 项（`ItemRegistrationsTest`），旧容器 ID 按损坏数据拒绝 2 项（`TransferServiceTest` 1 项覆盖身上与容器内，`GroundInventoryTest` 1 项覆盖地面目录）；删除 1 项：第 1、2 版存档升级测试随升级路径删除。单元测试夹具改用灵草囊，以及测试专用的 `bs3d_test:basket`（胸前背后两用）和 `bs3d_test:box`（不可穿戴）。原带盖草包、背篓模型改作客户端测试夹具 `client/src/test/resources/fixtures/`。日志为 `build/retire-revert-test-build.log`。

真实 Fabric 专服与 Xvfb 客户端四阶段 smoke 在 `build/smoke/retirerevert/` 全部通过，修订号依次为 **8、24、27、28**，四个阶段的覆盖项与 2026-11-01 记录逐字相同。验收夹具：腰挂用灵草囊；Bong 九件没有可在胸前、背后切换的容器，前后切换改用 smoke 源集登记的验收背篓 `bs3d_smoke:lid_basket`；原收纳箱槽位改为骨币匣。自定义旋转键改为验收临时写入只含 `[controls]` 的 `config.toml`。

资源验收结果 `build/smoke/tabclean2/resource-client/resources-ok.txt` 为 `no-default-config; registered-only; invalid-file-isolation; override-bundled; five-custom-ogg-actions; decode; revoke; malformed-config; restore; bundled-addon-model; nine-bong-containers`，日志为 `build/tabclean-resource-smoke.log`（在撤除旧存档兼容层之前运行；撤除只删去一条客户端语言键，未重跑）：确认首次启动不生成配置，玩家 `config.toml` 以同一 ID 覆盖附带灵草囊模型及五种 OGG，撤销后恢复附带模型和默认声音。

物品栏截图由一次性 Fabric 客户端 gametest 探针（未入库）在 Xvfb 单机创造世界中打开 `bs3d:containers` 页截取，存于远程会话仓库 `handoff/logs/bs3d-tab.png`：中文标题「背包与收纳」、骨架背篓图标与九件 Bong 装备。旧存档按损坏数据拒绝只有单元测试，没有用真实旧版本世界在游戏中加载验证；未启动 Windows Native。Wiki 链接检查与 `git diff --check` 通过。

## 2026-11-01：迁移到 Minecraft 26.2 / Java 25

运行环境改为 Minecraft 26.2、Fabric Loader 0.20.1、Fabric API 0.161.0+26.2、owo 0.13.1+26.2、Java 25，构建使用 Gradle 9.8.0、Fabric Loom 1.19.3。功能、业务协议与保存格式不变；容器数据改存于物品 `minecraft:custom_data` 组件的 `bs3d_container` 子标签，三维物品渲染改用 `items/` 物品定义与 `bs3d:container` 特殊模型。

Java 25 `test build :server:compileSmokeJava :client:compileSmokeJava` 通过：客户端 **37 项**、服务端 **93 项**，共 **130 项测试**，与迁移前相同，无失败或跳过。服务端测试设 `forkEvery = 1`：物品登记须在注册表冻结前、标签绑定须在冻结后，各测试类独占 JVM，服务端测试耗时由约 12 秒增至约 1 分钟。

真实 Fabric 专服与 Xvfb（llvmpipe 软件渲染）客户端四阶段 smoke 在 `build/smoke/bd9dbf7123e0/` 全部通过，修订号依次为 **8、24、27、28**，各阶段覆盖项与 2026-10-30 记录逐项相同。资源验收通过 `registered-only; invalid-file-isolation; five-custom-ogg-actions; decode; revoke; malformed-config; restore; bundled-addon-model; nine-bong-containers`。人物预览遮挡探针改为同一帧并排绘制无遮挡与有遮挡两份预览再比较，三个姿态均通过；26.2 界面先提取后绘制，探针截图改为下一帧截取。

截图与 2026-10-30 对比：世界、人物、内景物品亮度与轮廓线宽一致。`05-cross-container`、`06-basket-filled`、`09-offhand-withdraw`、`workspace-transfer` 截到的是回执到达前的一帧（仍显示待确认占位），断言按状态判断不受影响，完成状态见后续截图。工作台内嵌页面右上角显示操作帮助按钮，此前截图中没有。未在 Windows 实例上验证。

## 2026-10-30：即时转移、双向快捷搬运与模型投放

Java 17 离线 `test build :client:compileSmokeJava :server:compileSmokeJava` 通过：客户端 **37 项**、服务端 **93 项**，共 **130 项测试**，无失败或跳过。覆盖同调用提交、幂等重试、失败不修改库存、旧计时字段非零拒绝、带 `duration_ticks` 的规则整次重载失败并保留旧目录，以及自动寻位、朝向和容量约束。

真实 Fabric 专服与 Xvfb 客户端四阶段 smoke 在 `build/smoke/823cdef4a695/` 全部通过，修订号依次为 **8、24、27、28**。覆盖即时拖放、拒绝原位恢复、完成后关闭不撤销、原有重力属性保留、Shift 双向搬运、随身合盖模型投放、地面放置与附近合盖模型发现、开盖取物后合盖投放、非法落点拒绝、重启后 NBT 与身份恢复及原版潜行收回。B 页面与 I 工作台共用场景入口，地面租约仅在实际打开场景时获取，页内合盖仍可投放，退出页面或超距释放。

构建与烟测日志分别为远程会话仓库的 `handoff/logs/bs3d-instant-core-test-build.log`、`handoff/logs/bs3d-instant-core-smoke.log`。业务协议升级为 v7，客户端与服务端必须同步更新；玩家和地面保存格式不变。规则旧字段会明确报废弃，不再静默采用计时。以下较早记录中的计时、进度和取消行为仅说明对应历史版本。

Vanilla 原版页面的联动验证见附属仓库 `docs/wiki/Validation.md`。本次没有启动 Windows Native，也未单独联调自定义 Pocket 页面；E 键验证范围为真实原版 `InventoryScreen`。模型开合动画及 PA 惯性摆动保持各自原有含义，不包含转移时长动画。

## 2026-10-28：背包局部旋转键

旋转键由背包界面读取，默认 R/T，不再登记为原版全局按键；打开背包的 B 键仍使用原版改键。`config/bs3d/config.toml` 的 `controls` 表支持独立设置两轴按键，F3+T 重读。配置兼容性与用法见[交互](Interaction.md)。

Java 17 `test build :client:compileSmokeJava :server:compileSmokeJava` 通过：客户端 **37 项**、服务端 **86 项**，共 **123 项测试**，无失败或跳过。新增测试覆盖旧配置默认值、单轴覆盖、鼠标键以及非法字段／键值拒绝；日志为 `build/r-key-test-build.log`。

真实 Fabric 客户端／专服四阶段 smoke 在 `build/smoke/fe08c910ea7f/` 完整通过，修订号依次为 **6、16、19、20**，日志为 `build/r-key-four-phase-smoke.log`。输入断言确认未选中物品时不消费 R/T、全局按键表没有旋转条目且仍有 B、从真实 TOML 重读改键后旧 R 不再旋转而新 Y 生效。既有拖放、计时取消、装备、地面背包与重启恢复流程继续通过。

资源重载专项 smoke 通过，结果为 `build/smoke/r-key-resources/resource-client/resources-ok.txt`，日志为 `build/r-key-resource-smoke.log`；覆盖配置损坏／恢复、注册撤销、模型／声音加载以及九件 Bong 容器。Wiki 链接检查与 `git diff --check` 通过。未更新或启动 Windows Native 手动实例。

## 2026-10-23：Bong 九件收纳装备

[九件容器](Bong-Gear.md)已通过现有 Protobuf 物品清单注册，模型和内嵌 PNG 随 common 服务端 JAR 提供。源模型的 Git blob SHA-1 与固定 Bong 提交一致；`scripts/import_bong_gear.py --check` 确认生成资源可重复得到，Wiki 链接检查与 `git diff --check` 通过。

使用 Java 17 直接编译本次修改的 Java 文件，并复用已有构建类和依赖运行 JUnit Platform：服务端 **86 项**、客户端 **34 项**，共 **120 项通过**。日志为 `build/bong-direct-tests.log`。Fabric 测试环境确认自动发现清单并注册全部 9 件物品；新增用例覆盖合法穿戴、错误挂点拒绝、计时准备不改库存、提交存入真实带名字物品、带内容卸装、序列化后重穿与容量保持。客户端用生产解析器从 ZIP 读取九份模型及贴图，并检查静态立即开包、人体尺度和胸背朝向。

本轮完整 Gradle 构建被运行环境的本地 socket 权限阻断（`java.net.SocketException: Operation not permitted`），日志为 `build/bong-gear-build.log`；上述直接编译与测试不等于新的生产 JAR 构建验收。资源 smoke 已补充九件装备在默认、空白名单和损坏配置下的注册、动态物品模型及贴图检查，源码编译通过，尚未启动真实客户端执行。尚未验证游戏内穿戴外观、物品栏显示或更新 Windows Native 实例。

## Protobuf 物品清单

2026-10-16 源码已实现，尚无正式发布版本。Java 17 `test build` 通过；服务端新增 5 项 `ItemRegistrationsTest`，覆盖范围见[物品清单](Item-Registry.md)。真实 Fabric 专用服务器启动日志确认 `bs3d_smoke` 的 `bs3d:item_registries` 清单被自动发现并注册。附属 JAR 自带模型新增服务端 3 项、客户端 2 项测试；Xvfb 真实客户端资源验收结果 `build/smoke/protobuf-assets/resource-client/resources-ok.txt` 含 `bundled-addon-model`，日志为 `build/resource-protobuf-assets-smoke.log`。两端验收模组登记同一清单后，专服加 Xvfb 客户端四阶段回归在 `build/smoke/e0d81273a0bc` 完整通过，修订号仍为 6、16、19、20，日志为 `build/protobuf-four-phase-smoke.log`。协议与保存格式不变。

## 2026-10-23：I 工作台直接操作背包

Java 17 `build` 通过客户端与服务端共 100 项测试。四阶段真实 Fabric 客户端／专服 smoke 在 `build/smoke/19a8f742e652/` 完整通过，落盘修订号依次为 6、16、19、20。

提交前同步远端 Protobuf 物品清单与附属模型支持，保留两端 smoke 的清单及模型资源，同时沿用 common 服务端装配。整合后 Java 17 `build` 通过 110 项测试，四阶段 smoke 在 `build/smoke/3d5c50059296/` 再次完整通过，落盘修订号仍为 6、16、19、20；工作台拖放与退出取消断言包含在同一流程内。

新增回归从实际“功能 → 库存 / 3D 背包”菜单进入，确认仍处于工作台；拖动外框后从模型表面点击开包，再经工作台鼠标路由把真实手持物品拖入内景，确认服务端开始计时。退出工作台后等待超过原转移时长，确认取消、修订号不变、手持 NBT 不变；恢复工作台后旧容器访问已清理。既有双手／盔甲／容器拖放、计时取消、地面存取与重启恢复继续通过。截图为该目录下的 `client/screenshots/workspace-backpack.png` 和 `workspace-transfer.png`。

Windows Native 整套 Meridian 装配在原世界副本 `load-check` 成功加载，通过真实 I 菜单打开背包并点击内容区帮助，未出现玩家 tick 崩溃或新增 NUMERIC_LIMIT。实机截图位于 `D:/Minecraft/Meridian-Animation-Integrated-20261021/evidence/20261023/crash-workspace/` 的 `workspace-backpack.png` 与 `workspace-help.png`。窗口内拖放的完整断言来自上述真实 Fabric smoke；本轮 Windows 验证范围为原世界副本加载、菜单和窗口输入。玩家主存档未迁移或覆盖。

## 物品描述与附属字段

2026-10-14 源码已实现物品描述和必填 `optional` 字段表，尚无正式发布版本。Java 17 `test build` 通过 **93 项**测试（服务端 62，客户端 31）。新增 6 项覆盖注册与读取副本的深拷贝、显式空表与 null 拒绝、原版物品元数据不改栈、重复注册拒绝、容器注册包含描述及字段、非法参数不产生半注册物品。

配套重量附属在真实 Fabric 独服及单机 Xvfb 下通过联调：读取草包注册描述、解析当前语言资源，并确认原版 `ItemStack.getTooltip` 实际包含描述；服务端读取附属注册字段计重，再经 Protobuf 显示。证据在重量附属仓库 `build/smoke/f56921324191-dedicated/` 与 `build/smoke/f56921324191-integrated/`。这验证了 tooltip 内容和联调，不代表完成所有旋转视角下的悬停位置手动验收。

两端生产 JAR 均含共享 `ItemMetadata`，无 smoke 夹具，专服产物无客户端或 owo 类。未启动 Windows Native；协议与保存格式不变。新注册签名及接入迁移见[物品扩展](Extension-Guide.md)。

## 既有功能验证

2026-10-13 已通过 Java 17 `test build`：服务端 56 项、客户端 31 项，共 **87 项测试**。模型导入新增 13 项，覆盖白名单、错误字段/版本/重复身份、未注册文件不解析、路径约束、原模型几何与贴图、动画端点/反放/静态行为、嵌套骨骼、UV 旋转、隐藏面及不支持格式拒绝。中途取消动画继续保持当前姿态。

| 范围 | 验证内容 |
|---|---|
| 转移与保存 | 计时前不提交、取消不修改、磁盘失败原子性、真实 NBT、幂等、旧存档升级 |
| 三维几何 | 24 朝向及逆旋转、同格旋转、边界与碰撞拒绝、全部朝向均放不下背篓的 5×3×2 收纳箱 |
| 可见格层 | 上下界不能交叉、单层容器、容量变化、滑块越界捕获、窗口独立、跨层物品与候选放置范围 |
| 连接轮廓与裁剪 | 相邻物品和多格物品去掉共面接缝、凹角/对角/空洞保留、切面边缘、旋转后按容器高度裁剪、纹理和透明度插值、合法四边形批次 |
| 双手与盔甲 | 双手往返、完整合并、主手切换和来源指纹失效、四类盔甲穿脱与容器往返、鞘翅与南瓜、生存绑定诅咒限制 |
| 容器物品 | 带内容收纳、取回手中再装备、嵌套序列化、自身与子孙拒绝、重复身份、嵌套深度、失败时保留内容 |
| 装备位置 | 腰部默认 2 件、玩家覆盖值序列化、降低至已有装备数以下拒绝、连续角度保存、胸背独占与类型限制 |
| 世界外观 | 只公开已穿戴根容器、内容变化不影响外观消息、腰角保留、卸装清空、玩家身份/实体 ID/维度匹配、移除及断线清理 |
| 地面存取 | 玩家与地面候选共同提交、存取往返、幂等、失去访问/版本变化拒绝、嵌套实物身份保留、保存失败不改库存 |
| 跨文件恢复 | 完整双侧写入、日志提交前失败不改旧文件、注入最终文件写入失败后由新日志对象恢复并可重复执行 |
| 数据包规则 | 默认值、优先级与排序、字段定位、数值类型与边界、读取或重载失败保留旧目录、原版材质回退 |
| 模型资源登记 | 固定 TOML、只加载登记模型、空白名单、撤销加载、坏文件隔离、坏配置关闭加载、恢复配置重载 |
| 动画与资源 | 原草包/背篓迁入 bbmodel 开合片段、静态无等待、单向反放、非法动画明确拒绝、OGG/PNG 校验 |

真实 Fabric 专用服务器和客户端验收运行于 Linux/WSL2 的 Xvfb 隐藏显示，与 Windows Native 手动实例隔离。现有个人库存两阶段修订号为 **6**、**16**；地面放置/转移阶段为 **19**，重启收回阶段为 **20**。每阶段完全停止并重启服务器，断线后的落盘修订号必须相同。

此前地面背包版本在隔离目录 `build/smoke/76ccc88b0c96` 一次完整通过全部 4 个阶段，`ground-access-ok.txt` 同时确认独占访问与超距拒绝。

范围条与连接轮廓版本在 `build/smoke/0e7d16f15608` 通过全部 4 个阶段。真实鼠标依次拖动下界和上界选出第二层，采样确认隐藏层无法命中，另一窗口保持全景，库存修订号不变；恢复全景后原有跨窗口与双手拖放继续通过。另在三个相机姿态下验证只有中间层可命中。截图 `client/screenshots/layer-range-middle.png` 展示单层视图，`04-two-windows-interior.png` 展示完整视图与占用轮廓；连接边的几何规则由上表中的单元测试验证。当前两端生产 JAR 已检查不含 smoke 类和夹具资源。

本轮首个目录 `build/smoke/78edf7e809f9` 的前 3 阶段通过；重启阶段发现区块加载回调同步恢复模型导致自身等待。修复为后续服务器 tick 恢复后，使用同一份已放置的背包存档重跑第 4 阶段通过，确认无需清空地面数据修复启动。

- 三个旋转姿态下，干净深度与被近处深度污染的画面在相同屏幕坐标逐像素比较通过；开盖前后另一容器的投影边界保持一致。
- 真实鼠标完成角色旋转、模型点击开盖、双窗口拖动、最小化恢复、R/T 旋转与临时改绑、跨内景拖放。
- 内景 26 格被占用时中央空格仍可命中；已选物品时拖空白旋转不会开始转移，帮助面板拦截点击与旋转按键。
- 从内景拖到副手、副手拖回内景、切换左利手后从内景拖到主手，再完成双手直接往返，剑的损伤 NBT 保留。
- 实际鼠标将头盔拖到手里并穿回头部；其余三个盔甲部位的事务规则由单元测试覆盖。
- 将身上的草包拖进背篓、从背篓拖回腰部的连续角度，再将胸前背篓拖至背后；挂带顶部对齐腰部，避免以模型中心挂载造成抓取遮挡。
- 计时中发送位移包被服务器位置锁阻止；ESC 中断、开始回执前关闭和运行中断线均没有额外提交，也没有修改原有重力属性。
- 第一阶段保存的容器身份、挂点、物品朝向与 NBT 在第二阶段重启后恢复；带内容容器嵌套后的序列化另有服务端测试覆盖。
- 外观夹具生成另一名服务器玩家实体，实际联网客户端经原版实体跟踪与 Framework 路由接收它的装备；验证换挂点、卸装、重新穿戴、离开跟踪范围再返回及实体移除。该被观察者是夹具实体，不是第二个独立联网客户端。
- 不激活 UI 专用 `WornPreview`，通过真实玩家 RenderLayer 的世界分支逐像素比较有装备和空外观，覆盖本人、远端玩家站姿与蹲姿；截图为 `world-equipment-*.png`。重生/跨维度的缓存身份保护另由单元测试覆盖，尚未进行双人手动联机体验。
- 使用原版潜行与方块交互包，将带铁剑和石头的草包放到地面、右键打开内景、取出并存回石头、取消下一次取出，再重启打开并空手潜行收回；原 UUID、数量、剑耐久和 NBT 保留。地面根容器不会显示为身体装备。
- 服务器夹具使用第二名玩家实体验证独占访问拒绝与超距拒绝；尚未进行两个独立客户端同时操作的人工联机体验。放置音效调用已实现，未做主观听审。

截图保存在对应验收目录的 `client/screenshots/`。README 的 `docs/media/` 图片和动图仍为此前版本，尚未重录本轮新增交互。自动断言覆盖输入、通信和持久化，截图不代替人工审美验收；材质声音 ID 已校验，未做主观听审。

模型资源专项验收在 `build/smoke/bbmodel-reload/resource-client` 使用真实 Fabric 客户端完成：默认模板创建；仅扫描资源包不会提前发布模型目录；未注册的坏 JSON 不解析；已登记坏模型隔离；五种动作的 OGG 都由原版 SoundManager 解析到导入文件并由 Vorbis 解码器读取；F3+T 同一入口执行删除注册、空白名单、坏 TOML 与恢复配置，旧模型/贴图/声音被撤销，默认声音恢复。结果为 `resources-ok.txt`，日志在 `build/resource-reload-smoke.log`。这是格式、加载与解码验收，没有主观听审。

导入模型版本在 `build/smoke/e6554c07cd8e` 通过全部四阶段库存回归，修订号依次为 6、16、19、20；覆盖 UI/世界装备、开合、计时转移、取消、地面放置与重启收回。

2026-10-13 整理模型导入与渲染代码后，Java 17 `test build` 通过全部 87 项测试。资源专项复验通过，证据为 `build/smoke/bbmodel-readability/resource-client/resources-ok.txt`，日志为 `build/resource-readability-smoke.log`；四阶段回归在 `build/smoke/b0470a4f68ef` 完整通过，修订号仍为 6、16、19、20。本次整理分离纹理、声音与数值解析职责，简化动画读取并复用面片命中计算，配置格式、协议及库存规则未变。

辅助导入脚本已验证复制、输出待登记条目、未自动启用及拒绝覆盖已有模型。客户端 JAR 已包含 TOML 解析运行依赖和首次启动模板；两端生产 JAR 不含验收类。模型配置仅作用于客户端资源，未修改库存和协议格式。

## 复验

```sh
./gradlew -Dorg.gradle.java.home="/path/to/jdk21" test build
python3 scripts/wiki.py check
python3 scripts/smoke.py --framework-dir "/path/to/framework" \
  --java-home "/path/to/jdk21"
```

`--java-home` 指定运行 Gradle 的 JDK，Loom 1.13 起须为 Java 21；`--framework-dir` 是 Inventory UI Framework 源码目录。

smoke 在 `build/smoke/<run-id>` 创建隔离世界，生成测试物品并主动模拟输入，验收后退出。Linux 默认使用 Xvfb；显式 `--show-window` 才显示自动操作，Windows 自动验收也需要此参数。它不是手动体验入口，正常生产 JAR 打开容器只播放开盖动画，不自动转移。

2026-10-13 已按用户要求使用含世界外观和地面背包的 v6 生产 JAR 启动 Windows Native 客户端与专用服务器，并核对两端 SHA-256。更新前正常停止并备份原世界、玩家库存和旧 JAR；服务端日志确认玩家进入原测试世界，客户端完成加载。运行环境为 Windows Java 17、Minecraft 1.20.1、Fabric 0.16.10。范围条和连接轮廓版本后续已更新到该手动实例并成功进入原测试世界。本次 bbmodel 导入版本未更新或重启该 WN 实例。玩家保存格式 1/2 自动迁移至 3，详见[通信和持久化](Protocol.md)。

尚未验证第三方资源包与自定义物品渲染器组合；单机内置服务器已于 2026-10-14 适配并验证，见下方记录。多人同时编辑同一容器尚未实现。地面背包没有个人所有权限制，附近玩家可依次使用。API 未冻结，详见[接入说明](Getting-Started.md)。

## 库存页面隐藏 HUD 与最小化按钮

2026-10-13：背包页面接入 Framework `VanillaHudHidden`；最小化卡片提供独立恢复和关闭按钮，关闭继续调用原有取消转移与合盖流程。Java 17 构建及 87 项单测通过，四阶段真实客户端／专服验收通过，修订号仍为 6、16、19、20。证据：`build/smoke/6977f5ad8981/`。Framework 另有帧缓冲对照验证原版 HUD 隐藏和恢复。两端手动 WN 实例尚未更新到本轮 JAR。

## 单机与附属接口

2026-10-14：客户端产物包含逻辑服务器实现、数据包和服务器 mixin；`PlayerAccount` 允许内置服务器主线程提交。房主已有业务 playerdata 优先于可能较旧的 level.dat，沿用原版 DataFixer，避免回滚已提交的库存。没有业务字段时仍走原版加载。

新增只读 `InventoryAccess.snapshot` 和客户端 `ContainerDetails` 提供者，供附属读取授权库存和补充简短容器信息；基础模组没有重量依赖。Java 17 下原有 87 项测试与生产构建通过。

重量附属的真实 Fabric 单机验收已覆盖嵌套容器、计时取消、提交、数据包热重载、断线及同世界重开，并将隔离世界的 level.dat.Player 改旧，确认库存修订号仍为 2。首个完整证据位于附属仓库的 `build/smoke/71dd49e88eac-integrated/`。这是 Linux Xvfb 自动验收，本轮未更新或启动 Windows Native；单机地面容器交互与双人手动体验尚未专项验证。

本轮基础四阶段真实专服回归在 `build/smoke/cee2130840fc/` 全部通过，修订号仍为 6、16、19、20，覆盖身体模型、双手及盔甲拖放、容器嵌套、计时取消、地面背包与重启收回。

2026-10-14 Windows Native 生产 JAR 启动发现客户端复制共享服务器 mixin 配置时没有引用生成的 refmap；开发环境自动验收没有暴露此问题。两端统一映射文件名并在共享配置中显式引用后，Java 17 `test build` 和全部 87 项测试通过，逐项核对生产 JAR 的配置、映射文件和 mixin 条目。随后正常保存并重启专服，客户端成功进入原手动测试世界，两端同时加载独立重量附属。原世界、配置和旧 JAR 已备份；本次未运行自动夹具，尚未进行用户手动交互验收。

## 2026-10-15：原版光标交换扩展

新增光标候选与服务器入口，复用原版关闭和保存生命周期。Java 17 `test build` 全部通过：客户端 31 项、服务器 69 项，共 100 项。新增 7 项覆盖空光标指纹、预览不写入、NBT 完整保留、取放守恒、修订与占格失败、外部身份、嵌套自包含和满容量回退。

配套原版交互附属的真实 Fabric 独服和单机验证了工作台拖放、原版合成扣料、计时取消/提交、熔炉产出及箱子存回；单机重开恢复背包内容。该接口不改变协议 v6 或保存格式，也不扩展到地面容器事务。新增调用约束见[扩展指南](Extension-Guide.md)。
# 2026-11-03：通用模型穿脱

未发布源码，业务协议 v8／保存格式 4 不变。已移除常驻穿搭层标签，改用模型通用落点与
“脱掉 XXX”列表；列表包含所有挂载根容器和非容器穿搭，套装按真实实例只列一次。

JUnit：client 43 项、server 113 项通过；新增目录过滤／刷新与光标穿戴候选回归。
Gear 的真实 GameTest 12/12（包含原版 always_pass）验证全部注册装备自动卸装、重放单计、
他人 UUID／旧修订／满背包拒绝，以及既有双向甲互斥、防御和负重。

Linux Xvfb 集成服务器客户端两轮通过：Gear 工作区的
`build/clienttest/model-equipment-vanilla-i/`（无 PA）和
`build/clienttest/model-equipment-pa-j/`（含 PA），每轮 421 步、21 张截图，已人工查看。
覆盖 14 件 Gear + 10 件 BS3D 容器逐件穿脱、完整列表翻页和满背包拒绝、右拖旋转、
双击手持容器及内景装备拖入，另覆盖工作台、Vanilla E 页、箱子页和创造库存页。
具体命令、XML、哈希见 Gear `build/model-equipment-review/`。

Windows、远程多人和未逐个打开的其他工作站没有本轮实测；第三方宿主须接入共享接口。
最后代码形状整理仅缓存重复读取，随后重新构建和运行单测；截图来自整理前行为相同的源码。
