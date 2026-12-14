package dev.kizuna.backpack3d.client;

import dev.kizuna.backpack3d.client.InteriorRenderer.Rect;
import dev.kizuna.backpack3d.protocol.StackCodec;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.Accessory;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.AccessorySlot;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.QuickSlotRef;
import dev.kizuna.backpack3d.protocol.pb.VolumeProtocol.State;
import dev.kizuna.inventoryui.client.InventoryUiClient;
import dev.kizuna.inventoryui.client.component.ItemDrawing;
import dev.kizuna.inventoryui.theme.ThemeTokens;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * 三维页人物脚下的挂件条：每件身上的挂件一个标签（色条、组图标加名字），点开后在标签上方弹出它的一排二维格子。
 *
 * <p>挂件格不是三维内景，物品一格一个、不分朝向。点格子：手上选着东西就整栈放进这一格，没选东西就把格里的取回物品栏。
 * 过滤、容量和是否穿着都由服务器判定，客户端只发意图。
 */
final class AccessoryStrip {
    static final int SLOT_PIXELS = 20;
    private static final int TAB_HEIGHT = 18;
    /** 组图标和格里的物品图标一样大，画在色条和名字之间。 */
    private static final int ICON = 16;
    private static final int ICON_GAP = 2;
    private static final int TAB_GAP = 4;
    private static final int TAB_PADDING = 4;
    private static final int COLOR_BAR = 2;
    private static final int STRIP_GAP = 3;
    private static final int OPAQUE = 0xFF000000;
    private static final int SLOT_SHADE = 0x80000000;

    private final VolumeModule module;
    private final List<Tab> tabs = new ArrayList<>();
    private final Map<String, Rect> slots = new HashMap<>();
    private State decodedFor;
    private final Map<String, List<ItemStack>> contents = new HashMap<>();
    private String open = "";

    AccessoryStrip(VolumeModule module) {
        this.module = module;
    }

    String open() {
        return open;
    }

    void open(String accessory) {
        open = accessory;
    }

    /** 以人物脚下中心为锚，标签一排居中，展开的格条贴在标签上方。 */
    void draw(GuiGraphicsExtractor context, Font font, int centerX, int top, int mouseX, int mouseY) {
        tabs.clear();
        slots.clear();
        State state = module.state();
        decode(state);
        List<Accessory> worn = state.getAccessoriesList();
        if (worn.stream().noneMatch(accessory -> accessory.getId().equals(open))) {
            open = "";
        }
        if (worn.isEmpty()) {
            return;
        }
        int total = -TAB_GAP;
        List<Integer> widths = new ArrayList<>();
        for (Accessory accessory : worn) {
            int width = COLOR_BAR + TAB_PADDING * 2 + iconWidth(accessory) + font.width(title(accessory));
            widths.add(width);
            total += width + TAB_GAP;
        }
        int x = centerX - total / 2;
        for (int index = 0; index < worn.size(); index++) {
            Accessory accessory = worn.get(index);
            Rect rect = new Rect(x, top, widths.get(index), TAB_HEIGHT);
            tabs.add(new Tab(accessory.getId(), rect));
            boolean active = accessory.getId().equals(open);
            boolean hover = rect.contains(mouseX, mouseY);
            context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(),
                    color(active || hover ? ThemeTokens.CONTROL_HOVER : ThemeTokens.PANEL));
            context.fill(rect.x(), rect.y(), rect.x() + COLOR_BAR, rect.bottom(), OPAQUE | accessory.getColor());
            int textX = rect.x() + COLOR_BAR + TAB_PADDING;
            if (!accessory.getIcon().isEmpty()) {
                context.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.parse(accessory.getIcon()),
                        textX, rect.y() + (TAB_HEIGHT - ICON) / 2, ICON, ICON);
            }
            context.text(font, title(accessory), textX + iconWidth(accessory),
                    rect.y() + (TAB_HEIGHT - font.lineHeight) / 2 + 1,
                    color(active ? ThemeTokens.ACCENT : ThemeTokens.TEXT));
            if (active) {
                drawStrip(context, accessory, rect, mouseX, mouseY);
            }
            x += widths.get(index) + TAB_GAP;
        }
    }

    private static String outline(Accessory accessory, int index) {
        for (AccessorySlot slot : accessory.getSlotsList()) {
            if (slot.getIndex() == index) {
                return slot.getSpec().getOutline();
            }
        }
        return "";
    }

    private static int iconWidth(Accessory accessory) {
        return accessory.getIcon().isEmpty() ? 0 : ICON + ICON_GAP;
    }

    private void drawStrip(GuiGraphicsExtractor context, Accessory accessory, Rect tab, int mouseX, int mouseY) {
        int count = accessory.getSlotsCount();
        int width = count * SLOT_PIXELS;
        int left = tab.x() + tab.width() / 2 - width / 2;
        int top = tab.y() - STRIP_GAP - SLOT_PIXELS;
        int border = OPAQUE | accessory.getColor();
        List<ItemStack> stacks = contents.getOrDefault(accessory.getId(), List.of());
        for (int index = 0; index < count; index++) {
            Rect rect = new Rect(left + index * SLOT_PIXELS, top, SLOT_PIXELS, SLOT_PIXELS);
            slots.put(accessory.getId() + "#" + index, rect);
            context.fill(rect.x(), rect.y(), rect.right(), rect.bottom(), SLOT_SHADE);
            if (rect.contains(mouseX, mouseY)) {
                context.fill(rect.x() + 1, rect.y() + 1, rect.right() - 1, rect.bottom() - 1,
                        color(ThemeTokens.CONTROL_HOVER));
            }
            context.outline(rect.x(), rect.y(), rect.width(), rect.height(), border);
            ItemStack stack = index < stacks.size() ? stacks.get(index) : ItemStack.EMPTY;
            String outline = stack.isEmpty() ? outline(accessory, index) : "";
            if (!outline.isEmpty()) {
                // 空格画这一格的底图（和轮盘同一套），一眼看出该放什么。
                context.blitSprite(RenderPipelines.GUI_TEXTURED, Identifier.parse(outline),
                        rect.x() + (SLOT_PIXELS - ICON) / 2, rect.y() + (SLOT_PIXELS - ICON) / 2, ICON, ICON);
            }
            ItemDrawing.drawStack(context, stack, rect.x(), rect.y(), rect.width(), rect.height());
        }
    }

    /** 命中的格；不在格上返回 null。标签命中时切换展开，并返回一个空引用表示已消费。 */
    Hit hit(double x, double y) {
        for (var entry : slots.entrySet()) {
            if (entry.getValue().contains(x, y)) {
                String key = entry.getKey();
                int split = key.lastIndexOf('#');
                var ref = QuickSlotRef.newBuilder()
                        .setAccessory(key.substring(0, split))
                        .setSlot(Integer.parseInt(key.substring(split + 1)))
                        .build();
                return new Hit(ref, stackAt(ref));
            }
        }
        for (Tab tab : tabs) {
            if (tab.rect().contains(x, y)) {
                return new Hit(null, ItemStack.EMPTY, tab.id());
            }
        }
        return null;
    }

    private ItemStack stackAt(QuickSlotRef ref) {
        List<ItemStack> stacks = contents.getOrDefault(ref.getAccessory(), List.of());
        return ref.getSlot() < stacks.size() ? stacks.get(ref.getSlot()) : ItemStack.EMPTY;
    }

    private void decode(State state) {
        // 只在权威快照更新时解码各格物品，渲染帧沿用同一份。
        if (state == decodedFor) {
            return;
        }
        contents.clear();
        var level = Minecraft.getInstance().level;
        if (level != null) {
            for (Accessory accessory : state.getAccessoriesList()) {
                List<ItemStack> stacks = new ArrayList<>();
                for (var slot : accessory.getSlotsList()) {
                    stacks.add(slot.getStackNbt().isEmpty()
                            ? ItemStack.EMPTY
                            : StackCodec.decode(slot.getStackNbt(), level.registryAccess()));
                }
                contents.put(accessory.getId(), stacks);
            }
        }
        decodedFor = state;
    }

    private static int color(String token) {
        return InventoryUiClient.runtime().color(token);
    }

    private record Tab(String id, Rect rect) {}

    /** ref 为 null 时命中的是标签 tab。 */
    record Hit(QuickSlotRef ref, ItemStack stack, String tab) {
        Hit(QuickSlotRef ref, ItemStack stack) {
            this(ref, stack, "");
        }
    }

    private static String title(Accessory accessory) {
        // 直挂物品的名字是那件东西自己的（可能改过名），登记挂件按物品类型查语言键。
        return accessory.getSling() ? accessory.getTitle() : ItemTitles.of(accessory.getItemType(), accessory.getTitle());
    }
}
