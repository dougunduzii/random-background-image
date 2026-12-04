package com.randombackground;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 构建播放顺序。纯函数，无平台依赖。
 * 顺序模式：按输入顺序循环。
 * 随机模式：洗牌遍历，一轮内不重复；新一轮首张避免与上一轮最后一张重复（洗牌边界不连播同一张）。
 */
public final class PlayOrder {

    private PlayOrder() {
    }

    public static @NotNull List<Path> build(@NotNull List<Path> items,
                                            boolean random,
                                            @Nullable Path avoidFirst,
                                            @NotNull Random rng) {
        List<Path> order = new ArrayList<>(items);
        if (!random || order.size() < 2) {
            return order;
        }
        for (int i = order.size() - 1; i > 0; i--) {
            int j = rng.nextInt(i + 1);
            Path tmp = order.get(i);
            order.set(i, order.get(j));
            order.set(j, tmp);
        }
        if (avoidFirst != null && order.get(0).equals(avoidFirst)) {
            int swapWith = 1 + rng.nextInt(order.size() - 1);
            Path tmp = order.get(0);
            order.set(0, order.get(swapWith));
            order.set(swapWith, tmp);
        }
        return order;
    }
}
