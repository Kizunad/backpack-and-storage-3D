package dev.kizuna.backpack3d.client;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** 附属为总览和容器补充短文本；布局与主题仍由 BS3D 控制。 */
public final class ContainerDetails {
    private static final Map<Identifier, Provider> PROVIDERS = new LinkedHashMap<>();

    private ContainerDetails() {}

    public static void register(Identifier id, Provider provider) {
        // 注册发生在客户端初始化阶段，重复身份明确失败，避免一个附属覆盖另一个。
        Objects.requireNonNull(id);
        Objects.requireNonNull(provider);
        if (PROVIDERS.putIfAbsent(id, provider) != null) {
            throw new IllegalArgumentException("重复容器信息提供者：" + id);
        }
    }

    static Component summary() {
        // 没有信息时返回空文本，基础模组不因此增加面板或占位。
        var text = Component.empty();
        for (var provider : PROVIDERS.values()) {
            append(text, provider.summary());
        }
        return text;
    }

    static Component container(String id) {
        // 只聚合指定实例的信息，同类型的两个背包不能共用一份明细。
        var text = Component.empty();
        for (var provider : PROVIDERS.values()) {
            append(text, provider.container(id));
        }
        return text;
    }

    /**
     * 随身重量的数值读数，供要自己排版、上色的界面用（简化视图的顶行和负重条）。
     * 没有附属提供、还没同步或算不出时为空，界面不显示数字，不把未知当成零。
     */
    public static Optional<Load> load() {
        for (var provider : PROVIDERS.values()) {
            var load = provider.load();
            if (load.isPresent()) {
                return load;
            }
        }
        return Optional.empty();
    }

    /** 指定容器实例的总重（自重加内容），克；未知时为空。 */
    public static OptionalLong containerGrams(String id) {
        for (var provider : PROVIDERS.values()) {
            var grams = provider.containerGrams(id);
            if (grams.isPresent()) {
                return grams;
            }
        }
        return OptionalLong.empty();
    }

    /** 负重档位的轻重程度，界面按它给负重条和数字选颜色。 */
    public enum Level {
        NORMAL,
        HEAVY,
        OVERLOADED
    }

    /**
     * 一条档位线：有效负重达到 fromGrams 起算这一档。
     *
     * @param fromGrams 起算的有效负重，克
     */
    public record Tier(long fromGrams, Level level) {}

    /**
     * 随身重量读数。
     *
     * @param totalGrams 实重，克
     * @param effectiveGrams 按来源系数加权后的负重，克
     * @param tiers 档位线，按 fromGrams 从小到大；做惩罚的附属还没登记档位时为空，界面只显示两个数
     */
    public record Load(long totalGrams, long effectiveGrams, List<Tier> tiers) {
        public Load {
            tiers = List.copyOf(tiers);
        }

        /** 现在落在哪一档；没有档位时算正常。 */
        public Level level() {
            Level level = Level.NORMAL;
            for (Tier tier : tiers) {
                if (effectiveGrams >= tier.fromGrams()) {
                    level = tier.level();
                }
            }
            return level;
        }
    }

    private static void append(net.minecraft.network.chat.MutableComponent target, Component detail) {
        // 附属返回短文本，由宿主统一分隔，空文本不留下空白条。
        if (!detail.getString().isBlank()) {
            if (!target.getString().isEmpty()) {
                target.append(" · ");
            }
            target.append(detail);
        }
    }

    public interface Provider {
        Component summary();

        /** 参数是容器实例 UUID；未知或尚未同步时返回空文本。 */
        Component container(String containerId);

        /** 随身重量的数值读数；不提供重量的附属保持缺省。 */
        default Optional<Load> load() {
            return Optional.empty();
        }

        /** 指定容器实例的总重，克；不提供重量的附属保持缺省。 */
        default OptionalLong containerGrams(String containerId) {
            return OptionalLong.empty();
        }
    }
}
