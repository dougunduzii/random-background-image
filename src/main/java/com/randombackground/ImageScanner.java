package com.randombackground;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 扫描图片路径（单文件或文件夹），返回有序图片文件列表。纯逻辑，无平台依赖。
 */
public final class ImageScanner {

    static final Set<String> EXTENSIONS = Set.of("png", "jpg", "jpeg", "gif", "bmp", "webp");

    private ImageScanner() {
    }

    /**
     * 扫描给定路径。文件路径直接校验扩展名；文件夹按 recursive 决定是否递归。
     * 任何 IO 错误/非法路径都返回空列表而不是抛出——轮换不应因扫描失败而中断。
     */
    public static @NotNull List<Path> scan(@NotNull String rawPath, boolean recursive) {
        String trimmed = rawPath.trim();
        if (trimmed.isEmpty()) {
            return List.of();
        }
        final Path root;
        try {
            root = Path.of(trimmed);
        }
        catch (RuntimeException e) {
            return List.of();
        }
        return scan(root, recursive);
    }

    public static @NotNull List<Path> scan(@NotNull Path root, boolean recursive) {
        try {
            if (Files.isRegularFile(root)) {
                return isImageFile(root) ? List.of(root) : List.of();
            }
            if (!Files.isDirectory(root)) {
                return List.of();
            }
            int depth = recursive ? Integer.MAX_VALUE : 1;
            List<Path> result = new ArrayList<>();
            try (Stream<Path> stream = Files.walk(root, depth)) {
                stream.filter(Files::isRegularFile)
                        .filter(ImageScanner::isImageFile)
                        .forEach(result::add);
            }
            result.sort(Comparator.comparing(p -> p.toString().toLowerCase(Locale.ROOT)));
            return result;
        }
        catch (IOException | UncheckedIOException | SecurityException e) {
            return List.of();
        }
    }

    static boolean isImageFile(@NotNull Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) {
            return false;
        }
        String ext = name.substring(dot + 1).toLowerCase(Locale.ROOT);
        return EXTENSIONS.contains(ext);
    }
}
