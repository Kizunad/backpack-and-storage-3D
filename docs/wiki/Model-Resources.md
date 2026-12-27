# 模型、动画与音效导入

适用：`0.1.0-SNAPSHOT`，配置格式 **version = 1**。此功能已实现，模组尚未发布、Java API 尚未冻结。客户端使用本地白名单导入资源，不从网络接收文件路径。

## 目录与注册

BS3D 自带十件 [Bong 收纳装备](Bong-Gear.md)，通过 common JAR 中的物品清单加载，无需复制到配置目录。客户端不生成默认配置或模板模型：没有 `config/bs3d/config.toml` 时只使用自带和附属模型，旋转键为默认 R/T。

需要自定义模型时，在每个游戏实例中自行创建下列目录；这些是玩家文件，模组不改写：

```text
config/bs3d/
  config.toml
  models/
    travel_bag.bbmodel
  sounds/
    travel_open.ogg
    travel_close.ogg
    travel_place.ogg
```

复制 `.bbmodel` 后，必须在 `config.toml` 添加 `[[models]]`。仅复制文件不会启用；未注册的 `.bbmodel` 会在 `logs/latest.log` 输出 WARN。删除注册并按 **F3+T** 后，模型、贴图和自定义声音从当前目录撤销，UI、手持、世界装备及地面渲染不会继续使用旧模型缓存。

完整格式如下，`version` 只在文件开头写一次。示例中的 `travel_bag` 只用来说明格式，BS3D 不附带这份模型。

```toml
version = 1

[[models]]
id = "example:travel_bag"
file = "models/travel_bag.bbmodel"
open_animation = "open"
close_animation = "close"

[models.sounds]
open = "sounds/travel_open.ogg"
close = "sounds/travel_close.ogg"
place = "sounds/travel_place.ogg"
# 可选：收回地面容器、转移开始和完成时接触容器。
# pickup = "sounds/travel_pickup.ogg"
# touch = "sounds/travel_touch.ogg"
```

| 字段 | 约束与默认行为 |
|---|---|
| `version` | 必填整数，目前只能为 `1` |
| `controls` | 可选旋转键表，仅含 `rotate_yaw` 与 `rotate_pitch`，省略采用 R/T；见[操作说明](Interaction.md) |
| `models` | `[[models]]` 数组；`models = []` 表示明确禁用全部导入模型 |
| `id` | 必填、唯一的 `namespace:path`，对应容器类型注册时的模型 ID，不是容器实例 UUID |
| `file` | 必填 `.bbmodel` 相对路径，路径统一使用 `/` |
| `open_animation` | 可省略，自动寻找 `open`；指定其他名称时必须存在；空字符串禁用该方向的片段选择 |
| `close_animation` | 可省略，自动寻找 `close`；规则同上 |
| `mode` | 缺省或 `centered` 为容器居中；`raw_segments` 保留模型原坐标，按具名顶层组输出段视图 |
| `sounds` | 可省略的表，仅允许 `open`、`close`、`place`、`pickup`、`touch`，值为相对 `.ogg` 路径 |

所有路径都相对于 `config/bs3d`，禁止绝对路径或符号链接越出该目录。TOML 不接受未知字段、重复 ID、错误字段类型或版本；整个注册表无效时，日志报告原因并停用全部导入模型。单个已登记模型缺失或解析失败，仅跳过这个模型。可选声音失败则保留该动作的默认声。

配置只是资源登记，不创建物品、不改变容量、不修改装备规则。扩展模组仍需在两端物品注册阶段调用 `ContainerItems.register`，或通过 [Protobuf 物品清单](Item-Registry.md) 登记，将 `model` 设为同一个完整 ID；详见[物品扩展](Extension-Guide.md)。附属也可以在清单的 `container.asset` 中随 JAR 分发模型、动画和音效，玩家无需改 TOML；本文件登记同一 ID 时覆盖附属资源。Java 注册时的短名称（如 `herb_pouch`）兼容为 `bs3d:herb_pouch`，TOML 必须写完整 ID。

## Blockbench 编辑约定

2026-11-03 新增的原坐标模式及公开段 API 见[非容器穿戴与分段模型](Wearables.md)。下述水平居中约定只适用于默认模式；`raw_segments` 不居中、不缩放。

首版支持 **Blockbench 4.x `.bbmodel` 的 cube 模型**：逐面 UV、多张 PNG、面的 90 度 UV 旋转、隐藏面、立方体局部旋转及嵌套分组。推荐把 PNG 嵌入模型；外部 PNG 必须通过 `relative_path` 引用，相对于 `.bbmodel` 所在目录解析，且最终仍在 `config/bs3d` 内。编辑器保存的 `path` 绝对路径不被读取。

立方体可带 Blockbench 的 `light_emission`（0–15，省略为 0）：画的时候这一块的光照不低于这个值，夜里也看得清；只影响画面，不照亮周围。

模型按 **16 像素 = 1 方块** 渲染，参考水平中心为 `(8, 8)`，Y 轴向上。保持与自带 Bong 模型一致的坐标约定；腰部和胸背挂载继续由公共挂点变换控制。贴图原有 UV 不重绘，地面高度按关闭姿态的实际最低点计算。

几何文件最大 16 MiB、4096 个元素、32 层分组；每张 PNG 最大 8 MiB、4096×4096。`mesh`、box UV、`rescale`、`inflate` 和 Blockbench 5.x 当前不支持，会明确报告错误；不要把这类资源当成已支持模型导出格式。

作为物品渲染时，扩展模组还需提供物品定义 `assets/<物品命名空间>/items/<物品路径>.json`：

```json
{"model": {"type": "minecraft:special", "base": "<物品命名空间>:item/<物品路径>", "model": {"type": "bs3d:container"}}}
```

`base` 指向的 `models/item/<物品路径>.json` 不声明 `parent`，仍通过标准 `display` 字段调整原版物品展示变换。未改用三维渲染的容器物品保留标准物品模型。地面容器优先使用已登记的导入模型。

`bs3d:container` 类型经访问器 mixin 加入原版 `SpecialModelRenderers.ID_MAPPER`：Fabric API 0.161 无公开入口，有了就换。

## 放置模型（方块与物品）

2026-11-10 未发布源码新增，供其他模组把随 JAR 分发的 `.bbmodel` 画在自己的方块和物品上，例如炼药附属的铁火盆、铁炉座、药材箱和药刀。入口在客户端 `dev.kizuna.backpack3d.client.PlacedModels`，API 未冻结：

- `PlacedModels.register(ModContainer mod, Identifier id, String path, Vector3fc origin)`：在客户端入口（`ClientModInitializer`）里登记，首次扫描资源时一并加载，F3+T 随其他模型重载。`path` 相对模组 JAR 根目录，必须以 `.bbmodel` 结尾；外部贴图要放在模型同目录并用 `relative_path` 引用。`origin` 是落在方块底面中心的模型点，单位为模型像素：以 `(0, 0, 0)` 为底面中心画的模型写 `(0, 0, 0)`，按 0–16 方块格画的模型写 `(8, 0, 8)`。同一 ID 只能登记一次，重复登记抛出异常。
- `PlacedModels.renderBlockEntity(BlockEntityType<E> type, Function<BlockState, Identifier> model)`：把一种方块实体接到放置模型上，函数按当前方块状态返回模型 ID，可让共用一种方块实体的几个方块各画各的。方块状态带 `BlockStateProperties.HORIZONTAL_FACING` 时随朝向转动，模型正面（-Z）朝该方向；没有朝向属性时按朝北画。
- 物品定义 `assets/<命名空间>/items/<物品>.json` 用 `minecraft:special` 引用 `bs3d:placed`，字段 `model` 是登记的 ID；`base` 指向的物品模型只提供各视角 `display` 变换和破坏粒子。物品按方块朝北时的放法画，手持、物品栏和掉落物共用这一绘制。
- 可选字段 `progress`（0–1，缺省 0）取模型里名为 `open` 的剪辑在该进度的姿态（时间 = 进度 × 剪辑时长）。一个 `bs3d:placed` 只画一个固定进度；要随视角或游戏状态变化，就在外层用原版 `minecraft:display_context`、`minecraft:range_dispatch` 分档，每档各写一个进度。超出 0–1 的值解析失败，该物品定义按原版规则报错。
- 物品的包围盒按模型在该进度下的实际外形算（与绘制同一放法），掉落物按真实最低点贴地；登记的 ID 没加载成功时按一格方块算。原版在第一次用到包围盒时才取值并记住，F3+T 重载后重新取。

```json
{"model": {"type": "minecraft:special", "base": "<命名空间>:item/<物品>", "model": {"type": "bs3d:placed", "model": "<命名空间>:<模型>"}}}
```

放置模型按 `raw_segments` 原坐标模式加载：不居中、不缩放、没有动作音效；只认名为 `open` 的剪辑供物品 `progress` 取样，没有合剪辑，方块里一律画进度 0，格式限制与上节相同（Blockbench 4.x、逐面 UV 的 cube、16 MiB、4096 个元素）。玩家在 `config.toml` 里用同一 ID 登记的模型覆盖几何和贴图，原点仍用模组登记的。没登记或导入失败的 ID 只警告一次、不画，方块其余功能不受影响。方块模型 JSON 只需给出破坏粒子，几何全部由方块实体渲染器绘制；碰撞箱和选择框仍由方块自己的 `VoxelShape` 决定。方块破坏裂纹不叠在放置模型上。`bs3d:placed` 与 `bs3d:container` 一样经访问器写进原版特殊模型类型表。

## 可选开合动画

在 Blockbench 中给盖子建立骨骼分组并设置枢轴，创建 `open`、`close` 两个动画，也可在 TOML 指定其他名称。片段时长读取 `.bbmodel` 的 `length`，单位为秒，支持 `(0, 60]`；内景窗口等待开启动画播放到位后出现。

- 支持骨骼 `position`、`rotation`、`scale` 三通道，数值常量关键帧，以及 `linear`、`step` 插值。
- 位置单位为模型像素，旋转单位为度，缩放为正倍率；关键帧时间必须处于片段时长内。
- 开合为单次动作，支持 `once` / `hold`。开启后保持末帧，关闭后保持关闭姿态。
- 两个动画都没有时使用静态模型，打开内景不额外等待；只提供一个方向时，另一方向反放该片段。
- 播放中途取消会沿当前片段反向回到起点；完全打开后关闭，才选择独立 `close` 片段。`open` 末帧应与 `close` 首帧一致，两个关闭端点也应一致。
- 不执行 Molang、脚本、效果轨道、循环、Bezier 或 Catmull-Rom。显式选择了不支持的片段时拒绝加载该模型，不静默近似动画。

动画仅为个人 UI 预览；世界里背在身上、手持和放到地面的容器显示关闭姿态。UI 开合不向旁观者广播。

## 可选 OGG 音效

音频须为 **Ogg Vorbis**，不是改后缀的 WAV 或 Ogg Opus；每个文件最大 8 MiB、最长 60 秒。推荐单声道短音效，地面放置和收回使用原版距离衰减。音频在导入时用游戏解码器校验，失败时输出包含模型 ID、动作和路径的 WARN。

`open` / `close` 用于实际开合，恢复已打开窗口不会重播开启声；`touch` 用于转移开始和完成时接触容器。物品材质碰撞声继续由服务端 item tag 规则选择，两套配置各司其职。

`place` / `pickup` 在服务器完成实际地面放置或收回后广播，附近玩家都能收到。两端按容器类型登记稳定的 `bs3d:container/<模型命名空间>/<模型路径>/<动作>` SoundEvent，客户端资源配置仅替换它的音频文件。未配置时使用默认的布料、木头或包裹声音。

服务端无需安装 `.bbmodel` 或 OGG，也不读取客户端 TOML。希望所有人看到、听到相同效果，需要给所有客户端分发相同目录；本功能不提供自动下载。新增声音事件要求客户端和服务端同时更新此版本 JAR，协议为 v7，保存格式不变。

## 可选复制工具与迁移

也可以用仓库辅助脚本复制单个模型。它不会修改注册表、不会覆盖目标文件，只输出待追加的 TOML；支持将模型目录内的相对 PNG 嵌入复制件。

```sh
python3 scripts/import_models.py "/path/to/travel_bag.bbmodel" \
  --id "example:travel_bag" --into "/path/to/game/config/bs3d"
```

旧脚本的“两份固定模型目录 → 构建期 JSON”模式已替换；运行时不再读取旧的 `assets/bs3d/models/<名称>.json`。2026-11-01 起不再附带草包、背篓的编辑源和首次启动模板。早期版本生成的 `config.toml` 与 `GrassPouch.bbmodel`、`BackBasket.bbmodel` 留在玩家目录，模组不删除；其中 `bs3d:grass_pouch`、`bs3d:back_basket` 两条登记仍会按普通条目加载，但已没有物品使用，可手动删去。

具体测试证据与限制见[验证状态](Validation.md)。

## 服务端搬运规则

数据包 data/<namespace>/bs3d/handling/*.json 支持 tag、sound、size（宽/高/深，1..3）和 priority；size 缺省为一格。sound 是已注册 SoundEvent，每次成功转移播放一次完成声。duration_ticks 已废弃：只要文件带该字段，即使值为零也整份拒绝并报告“duration_ticks 已废弃”；任何文件失败保留重载前的完整目录。内置金属工具规则已移除旧字段。模型开合动画时长不受影响。
