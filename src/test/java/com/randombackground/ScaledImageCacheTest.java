package com.randombackground;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ScaledImageCacheTest {

    @TempDir
    Path tempDir;

    private static Path writeImage(Path dir, String name, int w, int h, boolean alpha) throws Exception {
        BufferedImage img = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                img.setRGB(x, y, alpha ? 0x80FF0000 : 0xFF336699);
            }
        }
        Path out = dir.resolve(name);
        String format = name.endsWith(".jpg") || name.endsWith(".jpeg") ? "jpg" : "png";
        ImageIO.write(img, format, out.toFile());
        return out;
    }

    // ---------- coverFit 几何计算 ----------

    @Test
    void coverFitScalesToCoverTarget() {
        // 4000x3000 → 目标 1920x1080：cover 需覆盖宽度，缩放比 0.48 → 1920x1440
        Dimension d = ScaledImageCache.coverFit(4000, 3000, 1920, 1080);
        assertEquals(1920, d.width);
        assertEquals(1440, d.height);
    }

    @Test
    void coverFitNeverUpscalesSmallImages() {
        Dimension d = ScaledImageCache.coverFit(800, 600, 1920, 1080);
        assertEquals(800, d.width);
        assertEquals(600, d.height);
    }

    @Test
    void coverFitCapsExtremeAspectRatio() {
        // 极端全景图：长边必须被封顶
        Dimension d = ScaledImageCache.coverFit(100000, 100, 1920, 1080);
        assertTrue(Math.max(d.width, d.height) <= Math.max(1920, 1080) * 2.0 + 1);
    }

    // ---------- key 稳定性 ----------

    @Test
    void keyIsDeterministicAndSensitiveToInputs() {
        Path p = Path.of("some/img.png");
        String k1 = ScaledImageCache.key(p, 100, 5, 1920, 1080);
        String k2 = ScaledImageCache.key(p, 100, 5, 1920, 1080);
        assertEquals(k1, k2);
        assertNotEquals(k1, ScaledImageCache.key(p, 100, 6, 1920, 1080)); // mtime 变化
        assertNotEquals(k1, ScaledImageCache.key(p, 101, 5, 1920, 1080)); // size 变化
        assertNotEquals(k1, ScaledImageCache.key(p, 100, 5, 2560, 1440)); // 目标尺寸变化
        assertFalse(k1.contains(","), "缓存文件名不得包含逗号（spec 以逗号分隔）");
    }

    // ---------- 端到端缩放缓存 ----------

    @Test
    void getScaledProducesDownscaledImageAndCachesIt() throws Exception {
        Path source = writeImage(tempDir, "big.jpg", 4000, 3000, false);
        ScaledImageCache cache = new ScaledImageCache(tempDir.resolve("cache"));

        Path scaled = cache.getScaled(source, 1920, 1080);
        assertNotNull(scaled);
        assertTrue(Files.isRegularFile(scaled));

        BufferedImage result = ImageIO.read(scaled.toFile());
        assertEquals(1920, result.getWidth());
        assertEquals(1440, result.getHeight());

        // 第二次调用命中缓存：同一个文件，且内容不被重写
        long mtime = Files.getLastModifiedTime(scaled).toMillis();
        Path again = cache.getScaled(source, 1920, 1080);
        assertEquals(scaled, again);
        assertEquals(mtime, Files.getLastModifiedTime(scaled).toMillis());
    }

    @Test
    void pngKeepsAlphaChannel() throws Exception {
        Path source = writeImage(tempDir, "alpha.png", 3000, 2000, true);
        ScaledImageCache cache = new ScaledImageCache(tempDir.resolve("cache"));
        Path scaled = cache.getScaled(source, 1920, 1080);
        assertNotNull(scaled);
        assertTrue(scaled.getFileName().toString().endsWith(".png"), "含透明通道必须用 PNG 保存");
    }

    @Test
    void webpIsDecodable() throws Exception {
        // test-sample.webp 为 800x600 RGB 样例；webp-imageio SPI 在 ScaledImageCache 静态块中显式注册
        Path source = tempDir.resolve("sample.webp");
        try (var in = getClass().getResourceAsStream("/test-sample.webp")) {
            assertNotNull(in, "测试资源 test-sample.webp 缺失");
            Files.copy(in, source);
        }
        ScaledImageCache cache = new ScaledImageCache(tempDir.resolve("cache"));
        Path scaled = cache.getScaled(source, 1920, 1080);
        assertNotNull(scaled, "webp 必须可解码");
        BufferedImage result = ImageIO.read(scaled.toFile());
        assertNotNull(result);
        // 800x600 小于目标尺寸，coverFit 不放大，输出保持原尺寸
        assertEquals(800, result.getWidth());
        assertEquals(600, result.getHeight());
    }

    @Test
    void brokenFileReturnsNull() throws Exception {
        Path broken = tempDir.resolve("broken.png");
        Files.write(broken, new byte[]{0, 1, 2, 3, 4, 5});
        ScaledImageCache cache = new ScaledImageCache(tempDir.resolve("cache"));
        assertNull(cache.getScaled(broken, 1920, 1080));
    }

    @Test
    void missingFileReturnsNull() {
        ScaledImageCache cache = new ScaledImageCache(tempDir.resolve("cache"));
        assertNull(cache.getScaled(tempDir.resolve("ghost.png"), 1920, 1080));
    }

    @Test
    void mtimeChangeProducesNewCacheFile() throws Exception {
        Path source = writeImage(tempDir, "changing.jpg", 3000, 2000, false);
        ScaledImageCache cache = new ScaledImageCache(tempDir.resolve("cache"));
        Path first = cache.getScaled(source, 1920, 1080);
        assertNotNull(first);
        // 重写文件内容并改变 mtime
        writeImage(tempDir, "changing.jpg", 3000, 2000, false);
        Thread.sleep(20);
        Files.setLastModifiedTime(source, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + 5000));
        Path second = cache.getScaled(source, 1920, 1080);
        assertNotNull(second);
        assertNotEquals(first.getFileName(), second.getFileName());
    }
}
