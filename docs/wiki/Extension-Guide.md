# 物品与声音扩展

适用：`0.1.0-SNAPSHOT`。真实 ItemStack 保留原版和模组的数据组件、模型、名称及附魔。缺少专用尺寸规则时按 `1×1×1` 格处理。

## 工作台场景

2026-10-23：`bs3d:open` 仍映射到 `bs3d:launcher`，窗口工厂直接返回 `VolumeComponent`。它在工作台内容区复用 `VolumeScreen` 的相机、容器内景、命中和操作请求；窗口平移由统一模型视图处理，鼠标保持场景局部坐标，内景裁剪使用屏幕绝对坐标。工厂不切换全局 Screen，窗口 scope 释放时结束地面访问和鼠标捕获，不撤销已提交的转移。退出工作台也会结束访问，最小化保留会话。

本次不改变业务协议 v7、库存保存格式或 Inventory UI Framework 公共接口。开发客户端与 smoke 的运行 classpath 同时装配 common 服务端源集，由 common 入口完成物品和方块注册，与完整客户端安装一致。

## 物品描述与附属字段

状态：2026-10-14 源码已实现并验证，尚无正式发布版本，API 未冻结。新容器注册签名为：

```java
ContainerItems.register(
        Identifier id,
        String title,
        String descriptionTranslationKey,
        String model,
        Size inside,
        Size outside,
        List<Mount> mounts,
        Map<Identifier, JsonObject> optional);
```

`descriptionTranslationKey` 是简介的语言键，空字符串表示无补充简介。扩展模组在 `assets/<命名空间>/lang/zh_cn.json`、`en_us.json` 等资源中提供文案。客户端会在原版物品 tooltip 与 BS3D 模型悬停 tooltip 中追加该描述，保留原物品名称、Lore、附魔及其他模组提示；拖放、相机拖动和帮助面板捕获期间不显示悬停提示。

`optional` 参数**必须显式传入**且不能为 `null`；没有附属配置时传 `Map.of()`。它是附属扩展字段表，键为带命名空间的 `Identifier`，值为 `JsonObject`。字段结构、单位、合法范围和回退由对应附属定义；BS3D 不解析重量或其他附属业务，也不要求安装对应附属。未安装的附属字段不会参与基础库存逻辑。

例如在注册阶段准备重量附属的单件自重（单位克），无需引用重量附属 Java 类：

```java
var weight = new JsonObject();
weight.addProperty("grams", 250);
var optional = Map.of(Identifier.fromNamespaceAndPath("bs3d_weights", "weight"), weight);

ContainerItems.register(
        Identifier.fromNamespaceAndPath("example", "pouch"),
        "示例腰包",
        "item.example.pouch.description",
        "example:pouch",
        Volumes.size(1, 2, 2),
        Volumes.size(2, 2, 2),
        List.of(Mount.WAIST_RIGHT_FRONT),
        optional);
```

该片段仅展示当前源码注册入口，需要在两端初始化、注册表冻结前调用，并另行提供模型及语言资源。

2026-11-11：八参数入口登记的腰挂容器一律按挂包画。整圈腰带等需要声明贴合方式的类型改用
`ContainerItems.register(Definition definition, String descriptionTranslationKey, Map<Identifier, JsonObject> optional)`，
`Definition` 的最后一项是 `WaistFit`，含义同[物品清单](Item-Registry.md)的 `container.waist_fit`。
八参数入口保留不变，已有附属不用改。注册时复制整个字段对象，读取时也返回副本，注册方和附属不能通过修改 JSON 悄悄改写已有配置。

原版及第三方已注册物品通过 `ItemMetadata.register(Item item, String descriptionTranslationKey, Map<Identifier, JsonObject> optional)` 补充描述和附属字段，例如 `ItemMetadata.register(Items.IRON_SWORD, "item.example.iron_sword.description", optional)`。该入口不创建或替换真实物品；每个物品类型只允许登记一次，容器注册已自动登记，不要重复调用。查询入口为 `ItemMetadata.of(ItemStack)`，手上没有栈时用 `ItemMetadata.of(Item)`，其 `descriptionTranslationKey()` 返回语言键，`optional(Identifier)` 返回 `Optional<JsonObject>`；未登记类型按无描述和空字段表处理。字段属于物品类型，不是容器 UUID，也不会写入物品数据或由客户端请求上报。

重量附属在逻辑服务器匹配 `bs3d_weights:weight`：合法 `grams` 优先；缺失或无效字段记录 WARN 后回退到现有数据包规则，无匹配时使用 100 克。每个物品类型在一次成功规则加载周期中只警告一次。内置容器传空 `optional`，不在 BS3D 中硬编码附属业务重量，默认值仍由重量附属数据包提供。

迁移：旧的六参数 `ContainerItems.register` 已替换。第三方源码需要在 `title` 后补上描述键，并在最后补上 `optional`；无描述传 `""`，无附属配置传 `Map.of()`，重新编译后两端一起更新。当前没有静默省略 `optional` 的旧签名。此改动不改变业务协议 v7 或库存保存格式。

附属也可以不写 Java，在 `fabric.mod.json` 中声明 protobuf 清单，于启动时注册普通物品与容器，见 [Protobuf 物品清单](Item-Registry.md)。

## 创造模式物品栏

2026-11-01：BS3D 注册专属物品栏 `bs3d:containers`（「背包与收纳」，图标为骨架背篓），不再往原版“工具与实用物品”加物品。附属的物品按注册方式归栏：

- protobuf 清单（推荐）：条目省略 `creative_tab` 即进入 `bs3d:containers`；显式写别的栏（如 `minecraft:natural`）时只进那个栏。
- Java 直接调用 `ContainerItems.register` 或自行注册的物品不会自动进栏，在 `main` 入口按 Fabric 写法加入，例如：

```java
CreativeModeTabEvents.modifyOutputEvent(ContainerItems.TAB).register(entries -> entries.accept(item));
```

当前 Pocket、Weights、Burden、Vanilla 不注册物品；PA-bs3d 的摆动容器经 protobuf 清单登记，省略 `creative_tab`，进入本栏。

## 使用标准 item tag

在数据包中定义 `data/example/tags/item/metal_equipment.json`：

```json
{"replace": false, "values": ["minecraft:iron_sword", "minecraft:iron_pickaxe"]}
```

在 `data/example/bs3d/handling/metal_equipment.json` 注册规则：

```json
{
  "tag": "example:metal_equipment",
  "sound": "minecraft:block.chain.hit",
  "size": [1, 2, 1],
  "priority": 100
}
```

`size` 顺序为宽、高、深，必须恰好包含三个数值，每维 1..3；省略时使用 `1×1×1`。`duration_ticks` 已废弃，出现该字段会拒绝整次加载。声音必须是服务器注册表中存在的 SoundEvent。`priority` 默认 0，优先级越高越先匹配，相同优先级按资源 ID 排序。

规则先完整读取并校验，再整体替换当前目录。任一文件失败都会中止本次规则重载并保留旧目录；错误包含资源 ID 和出错字段，例如 `size.高` 或废弃字段 `duration_ticks`。2026-10-13 的可读性整理同时明确了配置类型：数值字段使用 JSON 数值，不接受数字字符串；`size` 多余的轴也会报错，之前版本会忽略第三轴之后的值。旧规则须删除 duration_ticks。

原版 `/reload` 重新加载这些规则。新尺寸用于之后存入的物品，已存实例保留未旋转原始尺寸，放置时根据朝向置换轴，避免重载造成重叠或丢失。规则允许匹配第三方模组的物品 tag。

未命中规则时，方块使用该方块自己的放置音效；其他物品使用轻触声。内置 `bs3d:metal_tools` 将金属工具关联到链条碰撞声和两格高度。当前选择依据是被转移物品的材质，尚无两种不同材质的组合音效矩阵。

## 模型资产

通用模型穿脱入口为 `WornPreview.equipmentAt` 与菜单系列方法，挂载根目录为
`ModelEquipment.worn`。嵌入原版菜单的宿主通过 `WornPreview.EquipmentActions` 保留自己的
菜单事务与光标校验，不应直接调用独立页面的移动接口。光标穿戴候选入口为
`CursorTransfer.Request.wear`；完整契约见[非容器穿戴与分段模型](Wearables.md)。

2026-11-03：独立非容器类型 `WearableItems`、骨名挂点、层规则及 `ModelAsset.segment(name)` 已加入未发布源码，详见[非容器穿戴与分段模型](Wearables.md)。容器 API 和腰环/胸背挂点继续保留；新业务协议为 v8，保存格式为 4。

客户端直接导入 `config/bs3d/config.toml` 登记的 `.bbmodel`，支持可选开合关键帧与五类自定义 OGG 音效。未登记文件不加载并输出 WARN；F3+T 同时重读注册表、模型、贴图和音效。固定格式、Blockbench 支持范围、默认行为和旧导入脚本迁移见[模型资源导入](Model-Resources.md)。

容器规格集中在 `ContainerItems`，使用上方带描述与 `optional` 的八参数入口同时注册真实不可堆叠物品及类型定义。两端必须在物品注册表冻结前注册相同类型；空挂点列表表示仅可收纳。当前 API 未冻结。新增模型还需提供对应客户端资源；类型的内部容量与外部占格不受普通 item tag 尺寸规则覆盖。UI 颜色来自 Framework 当前主题的语义令牌。

`ContainerItems.Definition.mounts()` 定义每类容器支持的挂点，UI 与世界玩家外观通过 `WornModelTransform` 共用 body 骨架的局部变换。新增挂点需要同步 protobuf 枚举、服务端合法列表与此变换；当前有腰部与胸背两类挂载，不能仅添加枚举而不实现变换。腰部按类型的 `waistFit` 分挂包和整圈腰带两种画法，由 `WornModelTransform.Fit.of(definition)` 选择；附属计算共穿边界时传入 `Definition` 即可，不要自己判断。人物转动不改变持久化挂点；物品朝向使用共享 `OrthogonalRotation`，详见[协议](Protocol.md)。

世界外观由 `WorldEquipmentRenderer` 按服务器下发的注册物品 ID 选择资产，复用同一模型与纹理；未知或不可装备的类型跳过。环境光和受伤叠色由原版传入，F3+T 后重新解析世界模型。扩展方无需注册第二个网络通道；`bs3d:appearance` 经 Framework 统一路由，且只携带外观字段。UI 的开盖与鼠标命中留在 `WornPreview`，不向旁观者广播个人操作界面。

内景通过 Framework `UiWindowManager` 复用身份、置顶、拖动捕获、最小化及视口约束；各窗口持有独立相机和可见格层范围。范围使用容器 Y 轴的零起点半开区间，至少保留一层，仅存在于客户端窗口内，不修改协议、容量或存档。不要在子模块另起全局窗口路由。

切片对标准 `QUADS` 物品模型做几何裁剪，同时插值纹理、颜色和光照；旋转相机不改变切片所在的容器格层。使用其他图元或绕开原版顶点消费者的自定义物品渲染不在当前裁剪支持范围内。占用轮廓根据服务器快照中的实际朝向后尺寸合并，不依赖物品纹理；相邻物品与同一物品的多格体积遵循相同连接规则。绘制颜色复用主题的 `accent`、`inventory.border` 和范围条的 `progress.track` / `progress.fill`。

## 玩家腰部上限

`PlayerContainerLimits.set(ServerPlayer player, int limit)` 在逻辑服务器主线程修改并原子保存玩家变量，支持 0..16，缺省为 2。上限只数挂包；整圈腰带不计入，另限每人一条（`ContainerItems.MAX_WAIST_RINGS`）。已挂挂包数大于新上限或转移仍在运行时拒绝修改。管理员可用 `/bs3d waist-limit <玩家选择器> <数量>`，例如 `/bs3d waist-limit @s 2`；命令要求权限等级 2，普通业务消息不提供改写上限的入口。

## 附属只读数据与界面信息

2026-10-14 未发布源码增加 `InventoryAccess.snapshot(ServerPlayer)`：仅服务端主线程调用，返回不可变穿戴存档及原版槽位、已授权地面容器的栈副本；不提供事务写入权限。地面键是实例 UUID，取快照时重新验证租约、维度和距离；地面物品不属于随身库存。

客户端 `ContainerDetails.register(Identifier, Provider)` 在初始化时登记短文本提供者；`summary()` 显示背包页总览，`container(String containerId)` 根据容器 UUID 提供标题附加文字。空文本不增加占位，绘制沿用当前主题；宿主统一裁切标题，附属不接管场景或输入。身份重复时拒绝注册。API 未冻结，接入方必须使用包含这些入口的新产物。

要自己排版、上色的界面读数值而不是文字：`Provider.load()` 返回 `Optional<Load>`（实重、负重各多少克，加一组档位线 `Tier(fromGrams, level)`，`level` 是 NORMAL、HEAVY、OVERLOADED 之一），`Provider.containerGrams(String containerId)` 返回单件容器的总重。两个方法都有缺省实现（空），不提供重量的附属不用写。界面经 `ContainerDetails.load()`、`ContainerDetails.containerGrams(id)` 读，取第一个给出读数的提供者；还没同步或算不出时为空，界面不显示数字。档位线为空表时界面只显示两个数，不画负重条。

## 让生物穿上背包、挂件和穿戴物

服务端用 `NpcEquipment`（`dev.kizuna.backpack3d.api`）：

- `wear(生物, 物品)` 按物品登记的位置穿上一件，`wear(生物, 物品, 挂点)` 指定容器挂在哪。位置被占、和原版盔甲抢同一部位，或物品本来就穿不上时抛 `IllegalArgumentException`，身上原来的不变。
- `worn(生物)` 列出身上的真实物品和占用的层，给护甲结算、遮脸判断、伤口遮挡这类功能读；`clear(生物)` 全部脱下并把物品交还调用方。登记它的附属卸掉以后读不出来的那件，`worn` 不列，存档里原样留着。
- `replaceWearables(生物, 编号 → 物品)` 按 `worn` 给的编号换掉某几件穿戴物，用来写回耐久和附魔；给空栈就是这件碎了。`NpcEquipment.CHANGED` 在穿、脱、换、碎和带着装备载入时触发，给附属重算属性。
- 真实物品随生物存档。别人只收到物品种类、挂点和可见段，和玩家外观一样不带名字、附魔和容器内容；只在变化时发送。没有这份数据的旧客户端照常能连，只是看不见。
- 生物主手拿着和挂件里同一种兵器时，挂件里那件不画。玩家不走这个入口。

客户端用 `WornLayers`：用玩家身体模型画生物的渲染器，在构造时调一次 `addLayer(WornLayers.npc(this))`。要画自己的穿戴物，在客户端初始化时 `WornLayers.register(模组 ID, 画法)`。挂件超过 24 格不画，背包和穿戴物超过 48 格不画。正式包里某个画法出错时，这一部分不画，只记一次警告。

`WornPreview` 的两种跟骨变换（`AttachmentTransform`、`BoneTransform`）参数改为 `HumanoidRenderState` 和 `HumanoidModel<?>`，玩家和生物共用；登记过它们的附属要重新编译。

## 简化视图的入口与固定镜头内景

- `VolumeModule.simplePage(SimplePage)`：登记简化视图的页面。`available(Minecraft)` 说现在能不能开（Vanilla 附属在创造模式和服务器接管背包页时返回 false），`open(Minecraft)` 把页面打开。整个客户端只登记一个；没有登记时 B 一律打开完整视图。
- `VolumeModule.bagView()`、`bagView(BagView)`：读写玩家上次用的视图，写的时候落盘到 `config/bs3d/view.toml`。`switchToFull()` 记下完整视图并打开独立三维页，调用方先把自己的页面照原版规则关掉。
- `VolumeModule.preferredContainer()`、`togglePreferredContainer(String)`：「优先存入」的容器，只记在这次连接里；`quickStore` 发请求时自动带上。
- `InteriorRenderer.drawFixed(context, module, container, bounds, mouseX, mouseY, selected, cellPixels)`：固定镜头画一件容器的内景，每格 `cellPixels` 个 GUI 像素，不随视口大小变。`InteriorRenderer.fixedExtent(Size)` 给出这个镜头下外框投影的宽高（单位是格），用来给每件容器留地方。`itemAt(x, y)` 照常命中物品，`itemCenter(item)` 给出物品投影的中心。
- `ViewGlyphs`：两个换视图按钮的图形和悬停提示，两边的页面画同一套。

2026-11-11 未发布源码增加 `InventoryAccess.rewriteStored(ServerPlayer, long revision, Map<String, ItemStack>)`，供附属从随身树里扣掉一部分物品（Structure Placer 用它扣建材）。键是 `snapshot` 里的容器内 `Item.id`，值是同种物品的较少数量、同一件改了内容的栈（如少了东西的潜影盒、收纳袋），或空栈表示整件取走；格位、朝向和 UUID 不变，BS3D 容器和穿戴物品本身不能经此改写。修订号与快照不符、玩家死亡或旁观、任一项不合规则时抛异常，库存不动；整笔通过才写入内存里的玩家对象，随原版背包一起保存，返回新的修订号。组件内容是否只少不多由调用方保证；地面背包不在随身树里，不能经此改写。

2026-12-06 未发布源码增加 `InventoryAccess.takeStored(ServerPlayer, long revision, String item, int count)`，供附属做「按数量取出」：从随身树里的一组普通物品中取出 `count` 个放进原版物品栏，先并进同种没满的栈，再占空格（先上面三排、再快捷栏，和原版 Shift 点击同一个顺序）；剩下的留在原来的格位，朝向和 UUID 不变，`count` 等于这组的数量时整件取走。返回取出的那一部分的副本。物品栏放不下 `count` 个就整笔拒绝、不少取，异常的原因写「物品栏最多还能放 N 个」（一个都放不下是「物品栏没有空位」）；修订号与快照不符、物品已不在、数量不在 1 到这组的数量之间、取的是 BS3D 容器或穿戴物品、玩家死亡或旁观时同样抛异常，库存不动。地面背包不在随身树里，不能经此取。不走线上协议，业务协议版本不变；`StoredTakeGameTest` 六条在真服务器上验。

容器物品的 UUID 和内容属于保存契约。集成方应移动真实 ItemStack，不能复用同一 UUID 创建多份库存；嵌套限制和字段说明见[通信契约](Protocol.md)。

2026-12-26 未发布源码增加 `dev.kizuna.backpack3d.api.WornPouches`，给自带写前日志的附属（货币结算）读写挂在腰上的小袋：

- `cells(player, types, contents)`：正挂在腰上、类型合 `types` 的袋子，逐格列出空格和装着 `contents` 所认物品的单位格（`PouchCell(container, x, y, z, stack)`，`stack` 是副本）。装着别的东西的格不列；塞在别的包里、拿在手里、放在地上的不算。
- `image(player, inventory, cells)`：算出「原版格换成 `inventory`、这些袋格换成 `cells`」以后的整份随身存档，经过与正常转移相同的身份、容量和占层校验，不合就抛 `IllegalArgumentException`。不改真实库存。随身容器有变化时修订号加一。
- `restore(player, data)`：换入 `image` 给出的存档并发一次装备变更。调用方先把同一份 `Image.inventory` 写进原版格。玩家文件比附属流水旧时，重登可以照流水里的存档补。

## 地面容器接入

注册的容器物品共用潜行右键放置入口；可穿戴类型使用同一份模型资产，不可穿戴类型使用注册物品的原版模型。`GroundBagBlockEntity` 只承载公开外观，禁止向它塞入另一份权威库存。地面目录、访问权、距离检查与跨文件恢复由 `GroundInventory` 管理，物品树和即时转移仍复用 `ContainerTree` 与 `TransferService`。

自定义账户不支持地面库存时保留 `Account.ground()` 的空默认值。实现地面库存时必须在 `ground()` 中仅提供当前已授权根容器副本，在 `groundRevisions()` 中提供版本，并实现三参数 `commit` 的联合提交；不能先保存个人库存、稍后再依赖区块自动保存地面内容。现有 Fabric 实现使用 `GroundJournal` 完成恢复，协议与保存版本见[通信和持久化](Protocol.md)。

## 原版页面的光标交换

2026-10-15 未发布源码增加 `CursorTransfer` 和 `InventoryAccess.previewCursor` / `exchangeCursor`，用于随身容器与当前原版 `AbstractContainerMenu` 的光标栈交换。`CursorTransfer.Request.take(revision, item)` 取出实例，`store(revision, container, cell, orientation)` 按格坐标存入整个光标栈。空槽指纹用新增的 `StackCodec.fingerprint(ItemStack)` 计算，空栈仍不能通过 `StackCodec.encode` 写为物品。

所有实际访问必须在服务器主线程进行；只接受真实玩家与期望指纹。预览不写库存，提交重新校验当前树、修订号、光标、玩家及容器可用性。调用附属负责原版页面身份、幂等、即时点击及失败恢复，不得绕过这些检查使用旧候选。

此入口沿用原版光标关闭与存档生命周期，在同一服务器调用内应用背包和光标变更；不声明玩家与方块跨文件崩溃原子性，也不提供访问未授权地面背包的能力。原有 `TransferService` 和地面日志不变，协议 v6 与保存格式不变。

客户端 `BagAnimation.configure(ModelAsset)` 以及 `LayerRangeSlider` 的构造、布局、输入和绘制入口改为公开，供组合原版页面时复用既有模型和格层筛选。它们只管理展示，不提交库存请求。新附属必须使用包含这些 Java API 的配套 JAR。
