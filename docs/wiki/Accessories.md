# 挂件与挂件栏主手

2026-12-07，未发布源码：业务协议 v10、玩家保存格式 5。本文描述 BS3D 的挂件契约（第 3 刀）、挂件栏主手重定向（第 4 刀）和身上的挂件怎么画（第 5 刀）。
挂件栏界面、切换键、取用耗时与动作在 bs3d-Quickbar-Addon 的后续分刀里加入，第一批挂件物品也在那个仓。

## 挂件是什么

挂件是挂在身上固定部位的小件：剑匣、工具套、食物囊、医药匣。它有几个**快捷格**，格里的东西不进三维内景，一格一个栈，
从挂件栏直接拿到手上用。挂件自己不是收纳容器：普通物品不能「收进」挂件，只能放进它的某一格，过滤不合就拒绝。

九个挂件层，每层同时只能挂一件：

| 层 | 部位 | 挂件栏顺序 |
| --- | --- | --- |
| `acc_back_right` | 背后右侧 | 1 |
| `acc_back_left` | 背后左侧 | 2 |
| `acc_right_thigh` | 右大腿 | 3 |
| `acc_left_hip` | 左后腰 | 4 |
| `acc_left_arm` | 左上臂 | 5 |
| `acc_back_long` | 背后长兵（矛、棍、三叉戟） | 6 |
| `acc_left_thigh` | 左大腿（镖囊一类） | 7 |
| `acc_right_forearm` | 右小臂（袖箭筒一类） | 8 |
| `acc_left_forearm` | 左小臂（袖箭筒一类） | 9 |

挂件层不属于穿戴物的层：穿戴物清单写挂件层会被拒绝，反过来也一样。

## 清单写法

物品清单（见[Protobuf 物品清单](Item-Registry.md)）新增 `accessory` 种类：

```text
items {
  id: "bs3d_quickbar:tool_roll"
  accessory {
    title: "工具套"
    model: "bs3d_quickbar:tool_roll"
    binding { layer: "acc_right_thigh" bone: "r_thigh" offset { x: 0.14 } }
    offset_with_pack { x: 0.3 }                 # 可选：背后有背包时改用这组偏移
    rotation_with_pack { z: 0 }                 # 可选：背后有背包时改用这组旋转；省略照 binding.rotation
    # 可选：右侧垂着斜挎包时改用这组偏移和旋转；side 必填左或右，offset 必填，rotation 省略照 binding.rotation；
    # draw_animation、draw_ticks 是让位后换用的取用剪辑，要写就一起写，省略照下面挂件自己的
    beside_sling { side: SLING_SIDE_RIGHT offset { z: -0.2 } rotation { y: 90 }
      draw_animation: "bs3d_quickbar:draw_tool_roll_beside" draw_ticks: 19 }
    slots { filter { tag: "minecraft:pickaxes" } max_count: 1 outline: "bs3d_quickbar:slot/pickaxe" }
    slots { filter { item: "minecraft:shears" } max_count: 1 }
    slots { filter { component: "minecraft:food" } }
    color: "#E0B040"                            # 挂件栏格边色
    icon: "bs3d_quickbar:group/tool_roll"       # 组图标
    draw_ticks: 6                               # 基础取用刻数 1..200
    draw_animation: "bs3d_quickbar:draw_tool_roll"
    draw_muscles: "right_biceps_brachii"        # 取用动作参与的肌肉，至少一项
  }
}
```

- 格数 1..9。每格的 `filter` 三选一：物品标签 `tag`、物品 ID `item`、数据组件 `component`（组件必须是已注册的组件类型）。
- `max_count` 0 表示照物品自己的堆叠上限，最大 64。
- 容器、穿戴物、挂件本身一律放不进任何快捷格。
- 层、骨、格、过滤、颜色、图标、剪辑、肌肉任一项不合法，**整份清单一件都不登记**，错误带清单位置。
- 每件挂件的图标、取用剪辑、模型、空格底图各用各的，不借别件的（Quickbar 仓的单测会查）。
- `icon` 和 `outline` 是 GUI 图集里的精灵 ID，客户端用 `blitSprite` 取：`<命名空间>:group/x` 对应 `assets/<命名空间>/textures/gui/sprites/group/x.png`。组图标 9×9，空格底图 16×16。
- `draw_animation` 的路径部分就是 PA 的剪辑 ID（PA 剪辑 ID 全局唯一、不带命名空间），命名空间写挂件所属的模组：`bs3d_quickbar:draw_tool_roll` 播 PA 的 `draw_tool_roll`。

### 可选：收回动作、戴在手臂上用、两侧都能戴

```text
    stow_animation: "my_mod:sheathe"   # 从轮盘收回时播的剪辑
    stow_ticks: 20                     # 常人从开始收到东西回到挂件上的刻数 1..200
    worn_use: true                     # 戴在哪条手臂上就用哪条手臂
    other_side {                       # 同一件也能戴到另一侧
      binding { layer: "acc_right_forearm" bone: "r_forearm" offset { x: -0.1 } }
      draw_animation: "my_mod:raise_right" draw_ticks: 14
      stow_animation: "my_mod:lower_right" stow_ticks: 8
      draw_muscles: "right_deltoid"    # 省略照挂件自己的
    }
```

- `stow_animation` 和 `stow_ticks` 要写就一起写，省略就立刻收回。**`stow_ticks` 和 `draw_ticks` 不是一个意思**：
  `draw_ticks` 是取用剪辑整段的长度，到手时刻由剪辑的 `equip` 事件定；`stow_ticks` 就是剪辑里 `release` 那一刻。
- `beside_sling` 里也能写这一对。让了位、`beside_sling` 却没写收回的，立刻收回，不播会伸到旧位置去的那段。
- 直挂规则写 `"stow_animation"`、`"stow_ticks"`；没有 `worn_use` 和 `other_side`。
- `worn_use` 只能写给绑在手臂骨上的挂件。左臂的算左手、右臂的算右手，再按玩家的惯用手换成主手或副手；
  另一只手照旧拿原版的东西。那只手不能用就选不了，不换另一只手；用着时不能用了就回原版栏，东西留在挂件里、不掉地上。
  手里不画东西（本人和别人都看不见），手臂上的挂件照画。格空了也能选中，照样播取用动作。
- `other_side` 的层和骨必须是另一个挂件层；带 `worn_use` 的必须在另一条手臂上。拖到身体哪一侧就戴哪一侧，
  没拖在两侧上就先戴清单自己的那一侧，占了戴另一侧。不能和 `beside_sling` 一起写。
- 惯用左手的人，PA 播的剪辑左右镜像。`worn_use` 的挂件因此给他另一侧那段，镜像过来动的正是戴着它的手臂；
  没写 `other_side` 就不播、立刻到手。

## 直挂规则：背上的弓

有些物品不用另做挂件，自己挂到身上就是一格，例如弓和弩。规则在数据包 `data/<命名空间>/bs3d/slings/*.json`：

```json
{
  "item": "minecraft:bow",
  "binding": {"layer": "acc_back_left", "bone": "chest", "offset": [0, -0.125, 0.344], "rotation": [14, -14, -79]},
  "offset_with_pack": [0, -0.125, 0.719],
  "color": "#4FA3D9",
  "icon": "bs3d_quickbar:group/bow",
  "draw_ticks": 10,
  "draw_animation": "bs3d_quickbar:draw_bow",
  "draw_muscles": ["left_pectoralis_major", "left_biceps_brachii"]
}
```

- `item` 和 `tag` 二选一。规则按文件 ID 排序，第一条命中的生效；`/reload` 后整份替换。
- 直挂的物品不改写物品数据：服务端给它一个实例 ID，只记在存档里，取下来就是一把普通的弓。
- 规则被数据包撤掉后，身上已经挂着的照存档里的层留着，存档照样读得进来，玩家能取下；不能再挂新的。
- 服务端把「物品 ID → 挂件层」随快照发给客户端（`State.sling_layers`），拖到人物身上时据此选层。

## 存放与身份

- 挂件内容存在挂件物品自己的 `custom_data.bs3d_accessory`：实例 UUID 加 `AccessoryContents`（每格一个栈）。
- 所以挂件连同里面的东西可以放进物品栏、收进容器、掉在地上，身份和内容都不变。
- 身上挂着的挂件存在 `SavedInventory.worn_accessories`；挂件栏状态存在 `SavedInventory.bar`。
- 死亡且 `keepInventory` 关着时，身上的挂件连同格里的东西照原版掉成掉落物，挂件栏清空。
- 计重（Weights）：挂件自身和格内物品都算实重；身上的挂件走新的 `accessories` 负重系数，缺省 1。

## 转移请求

`MoveRequest` 新增两个字段：

| 字段 | 含义 |
| --- | --- |
| `quick_target = 15` | 目标为 `quick` 时必填：放进哪件挂件的第几格。整栈放入，不拆分；种类不同或放不下都拒绝。 |
| `quick_source = 14` | 从挂件的某一格取出；不能同时写 `item`。直挂的弓从自己的格取出就是把它取下。 |

穿上挂件、直挂物品照旧走 `target = worn`、`worn_target.wearable_layer = <挂件层>`。脱下照旧是把挂件实例 ID 移回 `player`。

## 挂件栏主手重定向（第 4 刀）

玩家有两个栏：原版快捷栏和挂件栏。挂件栏的格按挂件层顺序、再按格序排成一排。

- 挂件栏激活时，原版所有「主手」读写（`Inventory.getSelectedItem`、`setSelectedItem`、`removeFromSelected`）
  都转到挂件栏选中的那一格：挖方块的耐久、吃东西减一、拉弓射箭、工具用坏、Q 丢出，全照原版逻辑在那一格上发生。
- 手上的栈是同一个对象，原版「正在使用的物品是不是还是手上那个」的判断照常成立。改动先留在内存里，
  在玩家打开库存、保存、每个服务端 tick 末尾写回挂件，不每刻提交文件。
- 格里放进了不合过滤的东西（例如原版逻辑把别的物品塞进主手），写回时这件挪到原版物品栏，满了就掉在脚下。
- F 换副手：从挂件拿到手里的东西是绑定的，一律不换（第 7 刀起；第 4 刀时按过滤换）。
- 切栏或换选中格时，正在用的物品（进食、拉弓）中断。
- 存档里记当前栏和挂件栏选中格，重新登录后照旧。脱下挂件后选中格自动挪到相邻的格，挂件全脱光就回原版栏。
- 客户端发 `bs3d:bar`（`BarRequest{accessory, select}`）切栏。选中格必须在当前挂件栏里：伪造的格序号、
  没挂着的挂件一律拒绝，状态不变。
- 玩家用挂件轮盘（第 7 刀）取、收；指令 `/bs3d bar vanilla`、`/bs3d bar accessory [格 1..64]` 留给调试。

## 取用：切格到拿在手里（第 6 刀）

清单的 `draw_ticks`、`draw_animation`、`draw_muscles` 解析成 `AccessoryType.drawTicks()`、`drawAnimation()`、
`drawMuscles()`。BS3D 自己不认身体、不播动作，只在挂件栏换到有东西的格时问一次登记的附属：

```java
AccessoryDraw.register(new AccessoryDraw.Handler() {
    public int begin(ServerPlayer player, AccessoryDraw.Draw draw) { return 8; } // 几刻后到手，0 为立刻
    public void cancelled(ServerPlayer player, AccessoryDraw.Draw draw) { }      // 没到手就中断
});
```

- 全服只能登记一个（Quickbar 登记了它：按肌肉此刻的爆发定快慢，播 `draw_animation`）。没人登记就立刻到手。
- 挂件正给同侧的斜挎包让位、清单又写了 `beside_sling.draw_animation` 和 `draw_ticks` 时，`draw.type()` 里的
  `drawAnimation()`、`drawTicks()` 已经换成那一组（肌肉不变），处理者不用自己判断；没写的照旧。
- 到手前主手为空，东西仍在挂件里、身上照画；攻击实体被拒，F 换副手不换，别的逻辑塞进主手的东西进原版物品栏。
- 换格、切回原版栏、挂件离身、格空了、人死了都取消。空格不耗时（`worn_use` 的除外），不算取用；同一格重复选不重来。
- 不存档：重新登录时选中格里的东西直接在手上。
- 客户端从 `QuickBar.drawing = 3`（只在 `State` 里有）知道还没到手。
- 到手以后，身上不再画手里那件：背上的弓不画，登记挂件的那一格对 `AccessoryAppearance` 报空（剑鞘只剩鞘）。

## 收回：从手里回到挂件上

轮盘上再选一次手里那格，清单写了 `stow_*` 时先问处理者的 `stow(player, draw)`：返回几刻后收好，缺省 0 是立刻。

- 收的途中东西仍在手里，挂件栏照旧激活，身上那一格照旧画空；到点切回原版栏，剪辑余下的收势照播。
- 被打、出手、用东西、数字键换格、轮盘再选、换拿另一格、那只手不能用了、东西丢掉、死亡、下线都立刻收完，
  并调一次 `stowCancelled(player, draw)`。出手那一下仍算手里这件打的，收回放在那一刻末尾。
- 不经过原版攻击和使用的动作由附属告诉 BS3D：用手里的东西出的招调 `AccessoryDraw.strikeWith(player, hand)`，
  正在收的就是这件时不收了、留在手里（招式有前摇，打出去那一下还要读手里的兵器），也调一次 `stowCancelled`；
  其余的调 `AccessoryDraw.interruptStow(player)`，立刻收完。功法的式由 Quickbar 附属在起式处统一调，写招式的人不用管。
- 客户端从 `QuickBar.stowing = 5`（只在 `State` 里有）知道正在收。

## 挂件轮盘（第 7 刀）

按住「挂件轮盘」键（缺省 C，在按键设置的「3D 背包」组里可改）弹出轮盘，松开键确认。不开界面：移动照常、游戏不暂停，
只有转视角的鼠标移动被拿去当轮盘光标（`WheelMouseMixin`），左右键在轮盘开着时作废。

- 每个挂件格一个扇区，按挂件栏顺序从正上方顺时针排，挂件之间多留一段空；格框是原版快捷栏的格，
  里面一圈描清单的格边色，组图标（清单 `icon`，9×9 精灵，画成 18×18）画在这组的外侧。
- 空格画清单的空格底图（`outline`），不可选；光标停在中心松开不选；当前拿在手里的那格提亮。
- 选中的不是手里那格：取它（发 `BarRequest{accessory=true, select}`，服务端播取用动作，到手刻进手）。
  拿着 A 选 B 直接换，中间不经过原版栏。选中的正是手里那格（含取用途中）：收回，回到原版栏（`accessory=false`）。
  收回不播动作，东西直接回挂件。
- 一次性：格里的东西带 `minecraft:consumable` 组件（食物、药水），或在物品标签 `bs3d:one_shot_use` 里时，选中就是
  用一次：到手刻服务端照右键走 `ServerPlayerGameMode.useItem`，使用时长照物品自己的；用完、用不了或被打断都自动回原版栏。
  不另加清单字段。标签给附属登记自己的「一次右键就能用」的物品（例如医疗附属的布条、绷带：右键自己挑伤处），
  在自己的仓写 `data/bs3d/tags/item/one_shot_use.json`（`"replace": false`）；要再对着方块或实体点的东西不要登记。
- 拿着挂件里的东西时按原版数字键或滚轮：先收回，再照原版换格（服务端收到原版换格包就收回，`CarriedSlotMixin`；
  按的正是原版当前格时原版不发包，客户端补发一次收回）。
- 身上没有挂件时按键不弹轮盘，动作栏提示一句。
- Q 照原版丢得出去：丢出的是普通物品，挂件那格变空。F 不和副手互换。拿在手里的那件不在原版背包里，界面里拖不走；
  换装只能在 BS3D 界面里放进、取出挂件。

### 持物手：`HandUse`

BS3D 自己不认身体。「这只手现在能不能拿东西」由一个附属登记（伤势由人体附属判定）：

```java
HandUse.register("meridian_human", (ServerPlayer player, InteractionHand hand) ->
        broken(player, hand) ? HandUse.Verdict.blocked("meridian_human.hand.broken") : HandUse.Verdict.USABLE);
```

- 签名：`Verdict check(ServerPlayer player, InteractionHand hand)`，不得返回 null；拿不住时给原因的**翻译键**
  （客户端照键显示，没有译文就露出键名）。全服只能登记一个，重复登记抛 `IllegalStateException`，消息里写出两边模组名。
  没人登记时两只手都算能用。
- 线程与时机：只在服务端主线程调用。① 轮盘取一格时（`HeldRedirect.switchBar`）先问主手、再问副手；
  ② 每个服务端刻末对正拿着挂件物品的那只手问一次；③ 给本人发背包快照时（`VolumeSession.tick`）两只手各问一次，
  结果随 `State.main_hand_blocked`、`off_hand_blocked` 发给客户端。每刻每位玩家最多三次，判定要便宜、不改状态。
- 主手拿不住、副手能用：用副手取。副手重定向（`OffhandRedirectMixin`）让 `getItemBySlot(OFFHAND)`、`setItemSlot(OFFHAND)`
  落到挂件格，原版副手格里的东西原地不动（界面里看到的副手格还是它），收回后照旧在副手。`QuickBar.off_hand = 4` 记用的是副手。
  取用动作该是镜像的同一段；PA 现在只按玩家自己的惯用手镜像、没有「这一段镜像播」的口，所以副手暂时不播动作、立刻到手。
- 两只手都拿不住：服务端拒绝取，轮盘整个置灰，中心显示主手的原因。
- 拿着的那只手变成拿不住（判定由能变不能）：下一个刻末东西脱手掉在脚边，挂件那格变空，回原版栏，动作栏显示原因。
  取用途中就只是取消，东西留在挂件里。普通主手、副手物品拿不住时怎么办不归 BS3D 管。

## 身上怎么画（第 5 刀）

- BS3D 客户端的人物渲染层按权威外观画挂件，不看本地库存猜别人身上有什么。每件挂件画在 `binding.bone` 上：
  骨跟着人物这一帧的姿势动（走路、蹲下、挥臂、取用动作都跟着），再加 `binding.offset`（单位方块），再按 `binding.rotation` 转。
- 跟骨变换由附属登记：`WornPreview.registerBoneTransform(modId, (state, model, bone) -> Matrix4f)`（客户端初始化时调），返回人物根矩阵到骨枢轴的变换，
  出来的单位是模型像素、y 向上。**整个客户端只许一个，现在由 Quickbar（`bs3d_quickbar`）登记**，接的是 Gear 的
  `RigidBindings`（取 PA 这一帧的骨骼），别的附属不用也不能再登记：第二个登记的抛 `IllegalStateException`，
  消息里带双方的模组 ID，不会覆盖前一个。没人登记就跟原版人物部件；那时 PA 播动作，身体动了挂件不动。
- 坐标系：骨枢轴为原点，y 向上，**+x 是人物左侧**，+z 是背后（躯干背面在 z = 2 像素）。层名的左右以人物自己为准，
  `acc_back_left` 的东西就画在 +x 一侧。
- `binding.rotation` 是欧拉角，单位为度，和 Blockbench 一样按 ZYX 合成：顶点先绕 x、再绕 y、最后绕 z 转，
  转轴过偏移后的点。z 为正时，模型的 +y 端转向人物右侧。清单写 `rotation { z: 34 }`，直挂规则写 `"rotation": [x, y, z]`。
  省略即不转；非有限数值整份拒绝。穿戴物（`wearable.slots`）不读旋转，写了也拒绝。
- 背上斜背的约定（Quickbar 的剑匣和弓照此摆，交叉成 X）：剑匣 `acc_back_right` 从右肩斜到左腰，剑柄在右肩后上方，
  贴背一层；弓 `acc_back_left` 从左肩斜到右腰，在剑匣外层，弓弦一侧贴背、弓背朝外。别的附属的背挂件也按这两层分里外。
- 骨表与 Gear 穿搭骨架同名：`head`、`chest`、`waist`、`pelvis`、`r_upper_arm`、`l_upper_arm`、`r_forearm`、
  `l_forearm`、`r_thigh`、`l_thigh`、`r_shin`、`l_shin`、`r_foot`、`l_foot`。写别的名字（包括原版部件名 `body`）
  整份清单拒绝。
- 模型按骨枢轴为原点、像素为单位画；要按组选段，`asset.mode` 写 `MODEL_RENDER_MODE_RAW_SEGMENTS`，
  可见立方体都放在具名顶层组里。
- 背后背着容器（`TORSO_BACK`）时，服务端把外观里的偏移换成 `offset_with_pack`，挂件挪到背包外面；
  写了 `rotation_with_pack`（清单）或 `"rotation_with_pack": [x, y, z]`（直挂规则）的，旋转也一起换，
  例如长兵从斜背改成竖插在背包侧面；没写的只换偏移、旋转照旧，外观字节和以前一样。换好的旋转照旧放在外观的
  `WearableSlot.rotation` 里，没升级的客户端不用认新字段。
- 身侧垂着斜挎包时，清单写了 `beside_sling`、而且 `side` 和那只包的 `container.sling_side` 相同的挂件，
  由服务端改用 `beside_sling` 的偏移（写了 `rotation` 的连旋转一起换）；同时背着背包的，以 `beside_sling` 为准。
  不写这一项的挂件、不写 `sling_side` 的包，外观字节和以前一样。外观协议和存档不变，直挂规则没有这一项。
- 背后长兵 `acc_back_long` 在弓外面一层：杆头在右肩后上方、杆尾斜到左小腿，比剑匣陡，和剑匣在腰下交叉；
  剑匣、弓、长兵三件可以同时挂。
- 直挂物品（背上的弓）画原版物品模型本身（`FIXED` 展示变换，0.9 格见方，中心在偏移点）；旁观者只知道物品种类，
  不画附魔光效和耐久。原版弓贴图的两个弓梢在右上、左下，经 `FIXED` 转身后上梢朝人物右侧，所以左肩到右腰要 z 约 -79°。
- 直挂物品想在身上画成别的样子（例如背包和展示框里是平面图标，背上是立体模型），资源包另交一份物品定义
  `assets/<命名空间>/items/bs3d_worn/<物品路径>.json`，里面直接指立体模型；仍按模型的 `fixed` 展示变换摆。
  没有这份文件的物品照旧。只影响身上，背包、手里和展示框仍用原来那份。
- 隐身、旁观者模式不画。三维页里的人物预览暂不画挂件（只画容器）。

### 可见段：按格内物品换模型的样子

服务端可以给一种登记挂件定「画哪几个顶层组」，结果随外观广播（`WornModel.visible_segments = 6`）。
旁观者的客户端拿不到格内物品的耐久和组件，所以判断都放在服务端：

```java
AccessoryAppearance.register(Identifier.parse("meridian_story:grave_scabbard"), contents -> {
    ItemStack blade = contents.get(0);            // 按格序，空格是 ItemStack.EMPTY；拿到的是副本
    if (blade.isEmpty()) return List.of("sheath");
    return List.of("sheath", blade.getDamageValue() * 5 >= blade.getMaxDamage() * 4 ? "sword_cracked" : "sword");
});
```

- 没登记或返回空名单：整件画。同一种挂件只能登记一次，重复登记抛 `IllegalStateException`。
- 解析器抛错、返回 `null` 或名单里有 `null`：照整件画，记一条错误日志，不打断每刻的外观同步。
- 名单里的组在模型里不存在（或模型不是 raw_segments）：那一段不画，客户端警告一次。

### 附属读写挂件格

`dev.kizuna.backpack3d.api.WornAccessories`（服务端）：

- `slots(player)`：按挂件栏顺序列出身上每件挂件的每一格，`Slot(accessoryId, type, layer, index, stack, held)`；
  `stack` 是副本，`held` 表示这一格此刻正被挂件栏当主手。直挂物品的 `type` 是物品本身的 ID。
- `replace(player, accessoryId, index, expected, replacement)`：格里现在的物品与 `expected` 完全相同
  （数量和全部组件，含耐久）才换；对不上、挂件不在身上、格序不存在、`replacement` 不合这一格的过滤或上限都返回
  `false`，什么都不改。换成功走正常的存档修订号、保存和外观广播；这一格正当主手时主手跟着换。
  直挂物品换成空就整件离身。
- `selected(player)`：挂件栏此刻选中的那一格 `SelectedAccessory(accessoryId, type, layer, index, stack, hand, wornUse, ready)`，
  用着原版栏时为空。格空了也有值，`ready` 在取用和收回途中为 `false`。
  客户端同名入口是 `dev.kizuna.backpack3d.client.ClientHeldHand.selected()`，照最近一份快照。

## 协议与存档版本

- 第 7 刀只加字段、不改版本号：`State.main_hand_blocked = 13`、`off_hand_blocked = 14`、`QuickBar.off_hand = 4`（存档里也有）。
  旧客户端不认这几个字段：照常能用，只是不会置灰；旧版 BS3D 读到 `off_hand` 的存档会把那件当主手。

- 收回动作和 `worn_use` 只加字段、不改版本号：`BarRequest.immediate = 4`（数字键，不播收回动作）、`QuickBar.stowing = 5`、
  `Accessory.worn_use = 13`、`EquipmentAppearance.main_hand_hidden = 6` 和 `off_hand_hidden = 7`。
  旧客户端照常能用，只是会在手里多画一件。身上戴了新挂件层的存档，旧版 BS3D 读不进来。

- 业务协议 v9 → v10（v9 被简化页先占用）：`State.accessories = 10`、`State.bar = 11`、`State.sling_layers = 12`、`MoveRequest.quick_source = 14` 和 `quick_target = 15`、`WornModel.visible_segments = 6`、`WearableSlot.rotation = 5`（新消息 `WearableRotation`），新消息 `bs3d:bar`。
- 保存格式 4 → 5：`SavedInventory.worn_accessories = 9`、`bar = 10`。格式 4（以及 3）的存档照旧读入，
  下一次转移时写成 5。版本号低于 5 却带挂件或挂件栏的存档拒绝读入。
