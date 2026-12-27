package dev.kizuna.backpack3d.client;

import com.mojang.blaze3d.platform.InputConstants;
import dev.kizuna.backpack3d.item.AccessoryType;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Accessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.AccessorySlot;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

/**
 * 挂件轮盘：按住切换键（缺省 C）弹出，身上每个挂件格一个扇区，鼠标移到哪格哪格高亮，松开键就选它；
 * 停在中心松开不选。不开界面：移动照常、游戏不暂停，只把转视角的鼠标移动拿来当轮盘光标。
 *
 * <p>选中的不是手里那格就取它（服务端播取用动作，到手刻进主手；吃的喝的到手就用掉一次）；
 * 选中的正是手里那格就收回、回到原版快捷栏。服务器判定一切，客户端只发切栏请求。
 */
public final class AccessoryWheel {
    private static final Identifier ELEMENT = Identifier.fromNamespaceAndPath("bs3d", "accessory_wheel");
    private static final Identifier SLOT_FRAME = Identifier.withDefaultNamespace("hud/hotbar");
    private static final Identifier SELECTION = Identifier.withDefaultNamespace("hud/hotbar_selection");
    // 原版快捷栏贴图 182×22：取最左一格（21 像素宽，含左边框）再补右边框 1 像素，拼成一格独立的框。
    private static final int FRAME_WIDTH = 182;
    private static final int FRAME_HEIGHT = 22;
    private static final int ITEM_INSET = 3;
    private static final int ITEM = 16;
    private static final int SELECTION_WIDTH = 24;
    private static final int SELECTION_HEIGHT = 23;
    // 组图标是 9×9 精灵，画成两倍大放在组的外侧。
    /** 组图标按原版物品图标的大小画，和格里的物品一样大。 */
    private static final int ICON = 16;
    private static final int ICON_GAP = 6;
    private static final int OPAQUE = 0xFF000000;
    private static final int HELD_TINT = 0x60FFFFFF;
    private static final int BLOCKED_SHADE = 0xA0000000;
    private static final int CURSOR = 0xFFFFFFFF;
    private static final int CURSOR_SIZE = 3;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int NAME_GAP = 4;
    // 屏幕底部留给快捷栏、血条饥饿、经验条和身体状态一排的高度（界面像素），轮盘不进这一块。
    private static final int HUD_RESERVE = 56;
    /** 原版聊天框底边离屏幕底边的距离（ChatComponent.BOTTOM_MARGIN，私有）。 */
    private static final int CHAT_BOTTOM = 40;
    private static final int MARGIN = 2;
    /** 聊天框设得很高时轮盘不再往下缩，宁可压一点聊天也要格子看得清。 */
    private static final float MIN_SCALE = 0.55F;
    /** 「身上没有挂件」在准星上方停留的刻数，最后一段淡出。 */
    private static final int NONE_TICKS = 40;
    private static final int NONE_FADE = 10;
    private static final int NONE_ABOVE_CROSSHAIR = 20;
    // 鼠标移动（窗口像素）折成轮盘光标（界面像素）时再乘的灵敏度。
    private static final double SENSITIVITY = 0.6;

    private static AccessoryWheel instance;

    private final VolumeModule module;
    private final Map<String, ItemStack> stacks = new HashMap<>();
    private State decodedFor;
    private KeyMapping key;
    private WheelLayout layout;
    private boolean open;
    private long retractSentAt = -1;
    private double cursorX;
    private double cursorY;
    private int noneTicks;

    AccessoryWheel(VolumeModule module) {
        this.module = module;
    }

    /** 轮盘开着的那个实例；鼠标钩子据此把转视角的移动交给轮盘。 */
    public static AccessoryWheel instance() {
        return instance;
    }

    void register() {
        instance = this;
        key = KeyMappingHelper.registerKeyMapping(new KeyMapping(
                "key.bs3d.accessory_wheel",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_C,
                VolumeModule.keyCategory()));
        ClientTickEvents.START_CLIENT_TICK.register(this::beforeInput);
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
        HudElementRegistry.addLast(ELEMENT, this::extract);
    }

    public KeyMapping key() {
        return key;
    }

    public boolean isOpen() {
        return open;
    }

    /** 当前光标（相对轮盘中心，界面像素）；验收用。 */
    public double[] cursor() {
        return new double[] {cursorX, cursorY};
    }

    /** 把光标直接放到某一格的方向上，验收录像用；格不在轮盘上时不动。 */
    public void point(QuickSlotRef ref) {
        if (layout == null) {
            return;
        }
        for (WheelLayout.Sector sector : layout.sectors()) {
            if (sector.ref().equals(ref)) {
                cursorX = sector.x(layout.radius());
                cursorY = sector.y(layout.radius());
            }
        }
    }

    /** 光标回到中心，验收录像用。 */
    public void center() {
        cursorX = 0;
        cursorY = 0;
    }

    /** 鼠标钩子：轮盘开着时把这一帧的鼠标移动（窗口像素）记到光标上，视角不转。 */
    public void move(double dx, double dy) {
        var window = Minecraft.getInstance().getWindow();
        double scale = SENSITIVITY / Math.max(1, window.getGuiScale());
        double limit = layout == null ? 0 : layout.radius() + WheelLayout.CELL;
        double[] next = WheelLayout.clamp(cursorX + dx * scale, cursorY + dy * scale, limit);
        cursorX = next[0];
        cursorY = next[1];
    }

    /** 光标此刻指着、松开就会选的格；没有为 null。 */
    public QuickSlotRef hovered() {
        if (!open || layout == null) {
            return null;
        }
        WheelLayout.Sector sector = layout.hit(cursorX, cursorY);
        State state = module.state();
        if (sector == null || !blockedReason(state, state.getAccessories(sector.group())).isEmpty()) {
            return null;
        }
        return sector.ref();
    }

    private void beforeInput(Minecraft client) {
        if (client.player == null || !module.ready()) {
            return;
        }
        if (open) {
            // 轮盘开着时鼠标归轮盘，左右键不打、不用。
            while (client.options.keyAttack.consumeClick()) {
                // 丢掉
            }
            while (client.options.keyUse.consumeClick()) {
                // 丢掉
            }
        }
        // 拿着挂件里的东西时按数字键：先收回挂件，原版再换到那一格。
        // 换到别的格时服务端收到原版换格包也会收回；按的正是原版当前格时原版不发包，这里补一个请求。
        State state = module.state();
        if (state.getBar().getAccessory() && client.gui.screen() == null && retractSentAt != state.getRevision()) {
            for (KeyMapping slot : client.options.keyHotbarSlots) {
                if (slot.isDown()) {
                    // 同一份快照只发一次，等服务端回来。
                    retractSentAt = state.getRevision();
                    module.retractNow();
                    break;
                }
            }
        }
    }

    private void tick(Minecraft client) {
        if (noneTicks > 0) {
            noneTicks--;
        }
        boolean usable = client.player != null && module.ready() && client.gui.screen() == null
                && !client.player.isSpectator();
        boolean down = key.isDown();
        if (open && (!usable || !down)) {
            // 开着界面打断的不算选；松开键才确认。
            QuickSlotRef chosen = usable ? hovered() : null;
            close();
            if (chosen != null) {
                confirm(chosen);
            }
            return;
        }
        boolean pressed = false;
        while (key.consumeClick()) {
            pressed = true;
        }
        if (!open && usable && down && pressed) {
            if (module.state().getAccessoriesCount() == 0) {
                // 不走原版动作栏：那里正好写着手里物品的名字，两行会叠在一起。改在轮盘本该出现的准星上方写一句。
                noneTicks = NONE_TICKS;
                return;
            }
            open = true;
            cursorX = 0;
            cursorY = 0;
        }
    }

    private void close() {
        open = false;
        layout = null;
    }

    private void confirm(QuickSlotRef chosen) {
        State state = module.state();
        for (WheelLayout.Sector sector : new WheelLayout(state.getAccessoriesList()).sectors()) {
            if (sector.ref().equals(chosen)) {
                WheelLayout.Choice choice = WheelLayout.choose(state.getBar(), sector);
                if (choice != null) {
                    module.switchBar(choice.accessory(), choice.select());
                }
                return;
            }
        }
    }

    private void extract(GuiGraphicsExtractor graphics, DeltaTracker delta) {
        Minecraft client = Minecraft.getInstance();
        if (!open) {
            if (noneTicks > 0) {
                extractNone(graphics, client);
            }
            return;
        }
        State state = module.state();
        decode(state, client);
        layout = new WheelLayout(state.getAccessoriesList());
        double radius = layout.radius();
        // 轮盘放在 HUD 下方几行（快捷栏、血条、身体状态）和左下聊天框以上的空当正中；放不下就整体缩小，
        // 免得下沿的格子和组图标压到 HUD 和聊天、教程提示上。光标仍按轮盘自己的单位算，缩放不影响选择。
        int above = graphics.guiHeight() - bottomReserve(client);
        double extent = radius + WheelLayout.CELL / 2.0 + ICON_GAP + ICON;
        float scale = (float) Math.max(MIN_SCALE, Math.min(1.0, (above / 2.0 - MARGIN) / extent));
        int screenX = graphics.guiWidth() / 2;
        // 缩到下限仍放不下时贴着顶边放，只让下沿压一点。
        int screenY = (int) Math.max(above / 2.0, MARGIN + extent * scale);
        graphics.pose().pushMatrix();
        graphics.pose().translate(screenX, screenY);
        graphics.pose().scale(scale, scale);
        int centerX = 0;
        int centerY = 0;
        QuickSlotRef hovered = hovered();
        QuickSlotRef held = state.getBar().getAccessory() ? state.getBar().getSelected() : null;
        for (WheelLayout.Group group : layout.groups()) {
            double distance = radius + WheelLayout.CELL / 2.0 + ICON_GAP + ICON / 2.0;
            int x = centerX + (int) Math.round(Math.sin(group.angle()) * distance) - ICON / 2;
            int y = centerY - (int) Math.round(Math.cos(group.angle()) * distance) - ICON / 2;
            if (!group.accessory().getIcon().isEmpty()) {
                graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.parse(group.accessory().getIcon()),
                        x, y, ICON, ICON);
            }
        }
        String hoveredName = null;
        WheelLayout.Sector pointed = layout.hit(cursorX, cursorY);
        for (WheelLayout.Sector sector : layout.sectors()) {
            Accessory accessory = state.getAccessoriesList().get(sector.group());
            int x = centerX + (int) Math.round(sector.x(radius)) - WheelLayout.CELL / 2;
            int y = centerY + (int) Math.round(sector.y(radius)) - WheelLayout.CELL / 2;
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_FRAME, FRAME_WIDTH, FRAME_HEIGHT, 0, 0,
                    x, y, WheelLayout.CELL - 1, WheelLayout.CELL);
            graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SLOT_FRAME, FRAME_WIDTH, FRAME_HEIGHT,
                    FRAME_WIDTH - 1, 0, x + WheelLayout.CELL - 1, y, 1, WheelLayout.CELL);
            graphics.outline(x + 1, y + 1, WheelLayout.CELL - 2, WheelLayout.CELL - 2, OPAQUE | accessory.getColor());
            if (sector.ref().equals(held)) {
                graphics.fill(x + 2, y + 2, x + WheelLayout.CELL - 2, y + WheelLayout.CELL - 2, HELD_TINT);
            }
            ItemStack stack = stacks.getOrDefault(cellKey(sector.ref()), ItemStack.EMPTY);
            if (stack.isEmpty()) {
                String outline = slot(accessory, sector.ref().getSlot()).getSpec().getOutline();
                if (!outline.isEmpty()) {
                    graphics.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.parse(outline),
                            x + ITEM_INSET, y + ITEM_INSET, ITEM, ITEM);
                }
            } else {
                graphics.item(stack, x + ITEM_INSET, y + ITEM_INSET);
                graphics.itemDecorations(client.font, stack, x + ITEM_INSET, y + ITEM_INSET);
            }
            String reason = blockedReason(state, accessory);
            if (!reason.isEmpty()) {
                if (sector == pointed || handsBlocked(state)) {
                    // 原因由登记判定的附属给出（翻译键）。
                    hoveredName = Component.translatable(reason).getString();
                }
                graphics.fill(x + 1, y + 1, x + WheelLayout.CELL - 1, y + WheelLayout.CELL - 1, BLOCKED_SHADE);
            }
            if (sector.ref().equals(hovered)) {
                graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SELECTION, x - 1, y - 1,
                        SELECTION_WIDTH, SELECTION_HEIGHT);
                // 戴在手臂上用的空格也能选，写挂件自己的名字。
                hoveredName = stack.isEmpty() && accessory.getWornUse()
                        ? ItemTitles.of(accessory.getItemType(), accessory.getTitle())
                        : stack.getHoverName().getString();
            }
        }
        int dotX = centerX + (int) Math.round(cursorX);
        int dotY = centerY + (int) Math.round(cursorY);
        graphics.fill(dotX - CURSOR_SIZE / 2, dotY - CURSOR_SIZE / 2,
                dotX + CURSOR_SIZE / 2 + 1, dotY + CURSOR_SIZE / 2 + 1, CURSOR);
        graphics.pose().popMatrix();
        if (hoveredName != null) {
            int width = client.font.width(hoveredName);
            // 名字不跟着缩小，照旧写在轮盘中心下方。
            graphics.text(client.font, hoveredName, screenX - width / 2, screenY + CURSOR_SIZE + NAME_GAP, TEXT);
        }
    }

    /** 屏幕底下要让出来的高度：HUD 几行，和没打开聊天时也会显示消息的聊天框，取高的那个。 */
    private static int bottomReserve(Minecraft client) {
        int reserve = HUD_RESERVE;
        if (client.options.chatVisibility().get() != ChatVisiblity.HIDDEN) {
            double chat = ChatComponent.getHeight(client.options.chatHeightUnfocused().get())
                    * client.options.chatScale().get();
            reserve = Math.max(reserve, CHAT_BOTTOM + (int) Math.ceil(chat) + MARGIN);
        }
        return reserve;
    }

    private void extractNone(GuiGraphicsExtractor graphics, Minecraft client) {
        String text = Component.translatable("bs3d.accessory_wheel.none").getString();
        int alpha = Math.min(255, 255 * noneTicks / NONE_FADE);
        int width = client.font.width(text);
        graphics.text(client.font, text, graphics.guiWidth() / 2 - width / 2,
                graphics.guiHeight() / 2 - NONE_ABOVE_CROSSHAIR, (alpha << 24) | (TEXT & 0xFFFFFF));
    }

    /** 两只手都拿不住东西：除了戴在手臂上用的，整个轮盘置灰、选不了。只有一只手拿不住时服务端用另一只手取。 */
    static boolean handsBlocked(State state) {
        return !state.getMainHandBlocked().isEmpty() && !state.getOffHandBlocked().isEmpty();
    }

    /** 这件挂件此刻选不了的原因（翻译键）；能选为空串。戴在手臂上用的只看那只手，别的要两只手都拿不住才算。 */
    static String blockedReason(State state, Accessory accessory) {
        var player = Minecraft.getInstance().player;
        if (accessory.getWornUse() && player != null) {
            boolean main = AccessoryType.armOf(accessory.getBinding()) == player.getMainArm();
            return main ? state.getMainHandBlocked() : state.getOffHandBlocked();
        }
        // 两只手的原因可能不同，显示主手的。
        return handsBlocked(state) ? state.getMainHandBlocked() : "";
    }

    private static AccessorySlot slot(Accessory accessory, int index) {
        for (AccessorySlot slot : accessory.getSlotsList()) {
            if (slot.getIndex() == index) {
                return slot;
            }
        }
        return AccessorySlot.getDefaultInstance();
    }

    private void decode(State state, Minecraft client) {
        // 只在权威快照更新时解码各格物品，渲染帧沿用同一份。
        if (state == decodedFor || client.level == null) {
            return;
        }
        stacks.clear();
        for (Accessory accessory : state.getAccessoriesList()) {
            for (AccessorySlot slot : accessory.getSlotsList()) {
                if (!slot.getStackNbt().isEmpty()) {
                    QuickSlotRef ref = QuickSlotRef.newBuilder()
                            .setAccessory(accessory.getId()).setSlot(slot.getIndex()).build();
                    stacks.put(cellKey(ref), StackCodec.decode(slot.getStackNbt(), client.level.registryAccess()));
                }
            }
        }
        decodedFor = state;
    }

    private static String cellKey(QuickSlotRef ref) {
        return ref.getAccessory() + "#" + ref.getSlot();
    }
}
