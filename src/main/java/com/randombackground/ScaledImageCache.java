package com.randombackground;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.GraphicsDevice;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * 预缩放图片磁盘缓存。
 * <p>
 * 原图一次性缩放到目标尺寸（通常为屏幕物理分辨率的 cover-fit），写入缓存目录，
 * 之后平台管线加载小图而非原图——这是内存优化的核心。
 * 解码使用 ImageIO 子采样，避免全分辨率解码的内存尖峰（24MP 原图 ~96MB → ~12MB）。
 * <p>
 * 缓存文件名 = sha256(绝对路径|文件大小|mtime|目标宽x高).png/jpg，内容变化自然产生新 key，
 * 旧文件由 LRU 上限清理。
 */
public final class ScaledImageCache {

    /** 缓存总大小上限（字节），超出后按最旧修改时间淘汰 */
    private static final long MAX_TOTAL_BYTES = 500L * 1024 * 1024;
    /** 缓存文件数量上限 */
    private static final int MAX_FILE_COUNT = 300;
    /** 输出长边相对于目标长边的上限倍数，防止全景图等极端宽高比撑爆内存 */
    private static final double MAX_EDGE_RATIO = 2.0;
    private static final float JPEG_QUALITY = 0.85f;

    static {
        // webp-imageio 的 SPI 自动发现依赖线程上下文 ClassLoader，
        // 在 IDE 插件类加载隔离下不可靠，这里显式注册到全局 registry。
        // native 库在首次解码时才加载，注册本身无副作用；
        // 若注册失败，webp 文件会按不可解码文件跳过，不影响其他格式。
        try {
            javax.imageio.spi.IIORegistry.getDefaultInstance()
                    .registerServiceProvider(new com.luciad.imageio.webp.WebPImageReaderSpi());
        }
        catch (Throwable ignored) {
        }
    }

    private final Path cacheDir;

    public ScaledImageCache(@NotNull Path cacheDir) {
        this.cacheDir = cacheDir;
    }

    /**
     * 返回 source 缩放后的缓存文件路径；解码失败/文件不可读时返回 null。
     * 可能阻塞数百毫秒（首次缩放），必须在后台线程调用。
     */
    public @Nullable Path getScaled(@NotNull Path source, int targetW, int targetH) {
        try {
            if (!Files.isRegularFile(source)) {
                return null;
            }
            long size = Files.size(source);
            long mtime = Files.getLastModifiedTime(source).toMillis();
            String key = key(source, size, mtime, targetW, targetH);
            Path jpg = cacheDir.resolve(key + ".jpg");
            if (Files.isRegularFile(jpg)) {
                return jpg;
            }
            Path png = cacheDir.resolve(key + ".png");
            if (Files.isRegularFile(png)) {
                return png;
            }
            return scaleAndStore(source, key, targetW, targetH);
        }
        catch (IOException | SecurityException e) {
            return null;
        }
    }

    private @Nullable Path scaleAndStore(@NotNull Path source, @NotNull String key, int targetW, int targetH) {
        try {
            Files.createDirectories(cacheDir);
            BufferedImage decoded = decodeSubsampled(source, targetW, targetH);
            if (decoded == null) {
                return null;
            }
            boolean alpha = decoded.getColorModel().hasAlpha();
            Dimension out = coverFit(decoded.getWidth(), decoded.getHeight(), targetW, targetH);
            BufferedImage scaled = new BufferedImage(out.width, out.height,
                    alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
            Graphics2D g = scaled.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(decoded, 0, 0, out.width, out.height, null);
            }
            finally {
                g.dispose();
            }
            decoded.flush();

            String ext = alpha ? "png" : "jpg";
            Path tmp = cacheDir.resolve(key + "." + ext + ".tmp");
            Path dst = cacheDir.resolve(key + "." + ext);
            if (alpha) {
                ImageIO.write(scaled, "png", tmp.toFile());
            }
            else {
                writeJpeg(scaled, tmp);
            }
            scaled.flush();
            try {
                Files.move(tmp, dst, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            catch (IOException e) {
                Files.move(tmp, dst, StandardCopyOption.REPLACE_EXISTING);
            }
            evictIfNeeded();
            return dst;
        }
        catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /**
     * 子采样解码：按整数倍降采样直接读出低分辨率图像，避免全分辨率内存尖峰。
     * 返回值不小于 cover-fit 目标尺寸（比例相近），调用方再做精确缩放。
     */
    static @Nullable BufferedImage decodeSubsampled(@NotNull Path source, int targetW, int targetH) {
        String name = source.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String ext = dot < 0 ? "" : name.substring(dot + 1).toLowerCase(Locale.ROOT);
        Iterator<ImageReader> readers = ImageIO.getImageReadersBySuffix(ext);
        while (readers.hasNext()) {
            ImageReader reader = readers.next();
            try (ImageInputStream in = ImageIO.createImageInputStream(source.toFile())) {
                if (in == null) {
                    return null;
                }
                reader.setInput(in, true, false);
                int fullW = reader.getWidth(0);
                int fullH = reader.getHeight(0);
                if (fullW <= 0 || fullH <= 0) {
                    return null;
                }
                Dimension out = coverFit(fullW, fullH, targetW, targetH);
                int n = (int) Math.floor(Math.min(fullW / (double) out.width, fullH / (double) out.height));
                ImageReadParam param = reader.getDefaultReadParam();
                if (n > 1) {
                    try {
                        param.setSourceSubsampling(n, n, 0, 0);
                    }
                    catch (UnsupportedOperationException e) {
                        // webp 等 JNI reader 不支持子采样：回退全尺寸解码，后续在 Java 层缩放
                        param = reader.getDefaultReadParam();
                    }
                }
                return reader.read(0, param);
            }
            catch (IOException | RuntimeException e) {
                // 尝试下一个 reader
            }
            finally {
                reader.dispose();
            }
        }
        return null;
    }

    /**
     * cover-fit：等比缩放至完全覆盖 targetW×targetH（多出的部分由平台绘制时裁剪）。
     * 长边限制在 MAX_EDGE_RATIO 倍目标长边内，防止极端宽高比撑爆内存。
     */
    static @NotNull Dimension coverFit(int imgW, int imgH, int targetW, int targetH) {
        if (imgW <= 0 || imgH <= 0) {
            return new Dimension(Math.max(targetW, 1), Math.max(targetH, 1));
        }
        double scale = Math.max(targetW / (double) imgW, targetH / (double) imgH);
        // 不放大：小图保持原尺寸，平台绘制时再放大（避免无谓的磁盘/内存开销）
        scale = Math.min(scale, 1.0);
        int w = Math.max(1, (int) Math.ceil(imgW * scale));
        int h = Math.max(1, (int) Math.ceil(imgH * scale));
        int maxEdge = (int) (Math.max(targetW, targetH) * MAX_EDGE_RATIO);
        int longEdge = Math.max(w, h);
        if (longEdge > maxEdge) {
            double shrink = maxEdge / (double) longEdge;
            w = Math.max(1, (int) (w * shrink));
            h = Math.max(1, (int) (h * shrink));
        }
        return new Dimension(w, h);
    }

    private static void writeJpeg(@NotNull BufferedImage image, @NotNull Path out) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (OutputStream fos = Files.newOutputStream(out);
             ImageOutputStream ios = ImageIO.createImageOutputStream(fos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(JPEG_QUALITY);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        }
        finally {
            writer.dispose();
        }
    }

    private void evictIfNeeded() {
        try {
            if (!Files.isDirectory(cacheDir)) {
                return;
            }
            List<Path> files = new ArrayList<>();
            try (var stream = Files.list(cacheDir)) {
                stream.filter(Files::isRegularFile).forEach(files::add);
            }
            if (files.size() <= MAX_FILE_COUNT) {
                long total = 0;
                for (Path f : files) {
                    total += Files.size(f);
                }
                if (total <= MAX_TOTAL_BYTES) {
                    return;
                }
            }
            files.sort(Comparator.comparingLong(ScaledImageCache::mtimeQuietly));
            long total = 0;
            for (Path f : files) {
                total += Files.size(f);
            }
            int count = files.size();
            for (Path f : files) {
                if (total <= MAX_TOTAL_BYTES && count <= MAX_FILE_COUNT) {
                    break;
                }
                long size = Files.size(f);
                Files.deleteIfExists(f);
                total -= size;
                count--;
            }
        }
        catch (IOException | RuntimeException ignored) {
            // 清理失败不影响功能
        }
    }

    private static long mtimeQuietly(@NotNull Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        }
        catch (IOException e) {
            return 0;
        }
    }

    static @NotNull String key(@NotNull Path source, long size, long mtime, int targetW, int targetH) {
        String raw = source.toAbsolutePath().normalize() + "|" + size + "|" + mtime + "|" + targetW + "x" + targetH;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(32);
            for (int i = 0; i < 16; i++) {
                sb.append(Character.forDigit((digest[i] >> 4) & 0xF, 16));
                sb.append(Character.forDigit(digest[i] & 0xF, 16));
            }
            return sb.toString();
        }
        catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * 所有显示器中最大的物理分辨率，作为预缩放目标尺寸。无显示环境时退回 1920×1080。
     */
    public static @NotNull Dimension screenTarget() {
        int w = 1920;
        int h = 1080;
        try {
            GraphicsEnvironment env = GraphicsEnvironment.getLocalGraphicsEnvironment();
            for (GraphicsDevice device : env.getScreenDevices()) {
                var mode = device.getDisplayMode();
                if (mode != null) {
                    w = Math.max(w, mode.getWidth());
                    h = Math.max(h, mode.getHeight());
                }
            }
        }
        catch (Throwable ignored) {
            // headless 等异常环境使用默认值
        }
        return new Dimension(w, h);
    }
}
