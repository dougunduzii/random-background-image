package com.randombackground;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ImageScannerTest {

    @TempDir
    Path tempDir;

    private void touch(String relative) throws Exception {
        Path p = tempDir.resolve(relative);
        Files.createDirectories(p.getParent());
        Files.write(p, new byte[]{1, 2, 3});
    }

    @Test
    void scansImagesSortedAndFiltersExtensions() throws Exception {
        touch("b.png");
        touch("a.jpg");
        touch("c.txt");
        touch("noext");
        touch("d.JPEG"); // 大小写不敏感
        List<Path> result = ImageScanner.scan(tempDir, false);
        assertEquals(3, result.size());
        String first = result.get(0).getFileName().toString().toLowerCase();
        assertEquals("a.jpg", first);
    }

    @Test
    void recursionIncludesSubdirectories() throws Exception {
        touch("root.png");
        touch("sub/deep/child.png");
        List<Path> flat = ImageScanner.scan(tempDir, false);
        assertEquals(1, flat.size());
        List<Path> recursive = ImageScanner.scan(tempDir, true);
        assertEquals(2, recursive.size());
    }

    @Test
    void singleFilePathReturnsSingleton() throws Exception {
        touch("only.png");
        Path file = tempDir.resolve("only.png");
        List<Path> result = ImageScanner.scan(file, true);
        assertEquals(List.of(file), result);
    }

    @Test
    void singleFileWithWrongExtensionReturnsEmpty() throws Exception {
        touch("not-image.txt");
        List<Path> result = ImageScanner.scan(tempDir.resolve("not-image.txt"), true);
        assertTrue(result.isEmpty());
    }

    @Test
    void nonexistentPathReturnsEmpty() {
        assertTrue(ImageScanner.scan(tempDir.resolve("does-not-exist"), true).isEmpty());
    }

    @Test
    void garbagePathStringReturnsEmpty() {
        assertTrue(ImageScanner.scan("\u0000invalid", true).isEmpty());
        assertTrue(ImageScanner.scan("   ", true).isEmpty());
    }
}
