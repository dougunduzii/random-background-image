package com.randombackground;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class PlayOrderTest {

    private static List<Path> paths(int n) {
        List<Path> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            list.add(Path.of("img" + i + ".png"));
        }
        return list;
    }

    @Test
    void sequentialKeepsInputOrder() {
        List<Path> items = paths(5);
        List<Path> order = PlayOrder.build(items, false, null, new Random(42));
        assertEquals(items, order);
    }

    @Test
    void randomContainsAllElementsExactlyOnce() {
        List<Path> items = paths(20);
        List<Path> order = PlayOrder.build(items, true, null, new Random(42));
        assertEquals(20, order.size());
        assertEquals(new HashSet<>(items), new HashSet<>(order));
    }

    @Test
    void randomAvoidsFirstCollisionAcrossCycles() {
        List<Path> items = paths(5);
        Path lastPlayed = items.get(2);
        // 多次重验：洗牌结果变化时仍保证首元素不是上一轮最后一张
        for (long seed = 0; seed < 200; seed++) {
            List<Path> order = PlayOrder.build(items, true, lastPlayed, new Random(seed));
            assertNotEquals(lastPlayed, order.get(0), "seed=" + seed);
        }
    }

    @Test
    void singleElementNeverCollides() {
        List<Path> items = paths(1);
        List<Path> order = PlayOrder.build(items, true, items.get(0), new Random(1));
        assertEquals(1, order.size());
    }
}
