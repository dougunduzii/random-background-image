package com.randombackground;

import com.intellij.ide.IdeEventQueue;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.Disposable;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.application.PathManager;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.wm.impl.IdeBackgroundUtil;
import org.jetbrains.annotations.NotNull;

import java.awt.Dimension;
import java.util.List;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.nio.file.Path;

/**
 * 轮换核心。所有状态变更都发生在唯一的守护调度线程上（actor 模型），
 * 因此无需任何锁；定时器在设置变更时先取消再重建，杜绝多重定时器叠加。
 * <p>
 * 每次轮换只做：取下一战 → 确保已预缩放（磁盘缓存命中时零解码）→ 写 spec → 触发重绘。
 * 绘制本身完全交给平台管线。
 */
public final class RotationService implements Disposable {

    private static final Logger LOG = Logger.getInstance(RotationService.class);
    private static final int MAX_ATTEMPTS_PER_ROTATION = 3;
    /**
     * 无键鼠输入达到该时长即暂停轮换。锁屏/离开/睡眠期间轮换毫无意义，
     * 反而会在图形管线脆弱期（唤醒瞬间 volatile image 失效重建）持续制造
     * 渲染压力——实机曾因此出现唤醒后 repaint 积压淹没 EDT 的事故。
     * 阈值取 10 分钟：覆盖纯阅读场景（滚屏/击键即重置），整夜挂机可省 97% 无谓开销。
     * 可用 -Drandombackground.idle.minutes=N 覆盖（沙箱测试取小值）。
     */
    private static final long IDLE_TIMEOUT_MS =
            Long.parseLong(System.getProperty("randombackground.idle.minutes", "10")) * 60_000L;

    private final ScheduledExecutorService executor;
    private final ScaledImageCache cache;
    private final Random rng = new Random();

    // ---- 以下状态仅在 executor 线程上访问 ----
    private ScheduledFuture<?> tickFuture;
    private List<Path> playOrder = List.of();
    private int index;
    private Path lastPlayed;

    public static @NotNull RotationService getInstance() {
        return ApplicationManager.getApplication().getService(RotationService.class);
    }

    public RotationService() {
        ThreadFactory factory = r -> {
            Thread t = new Thread(r, "RandomBackground-Rotation");
            t.setDaemon(true);
            return t;
        };
        executor = Executors.newSingleThreadScheduledExecutor(factory);
        cache = new ScaledImageCache(java.nio.file.Paths.get(PathManager.getSystemPath()).resolve("random-background-cache"));
    }

    /** IDE 启动后调用一次，恢复轮换 */
    public void initialize() {
        executeSafely(this::rebuild);
    }

    /** 设置变更后调用（可在任意线程） */
    public void applySettings() {
        executeSafely(this::rebuild);
    }

    /** 手动切换下一张（可在任意线程）；重置轮换计时 */
    public void nextImage() {
        executeSafely(() -> {
            rotate();
            reschedule();
        });
    }

    private void executeSafely(@NotNull Runnable task) {
        try {
            executor.execute(() -> {
                try {
                    task.run();
                }
                catch (Throwable t) {
                    LOG.warn("RandomBackground: task failed", t);
                }
            });
        }
        catch (RuntimeException e) {
            LOG.warn("RandomBackground: executor rejected task", e);
        }
    }

    // ---------- executor 线程内部逻辑 ----------

    private void rebuild() {
        cancelTick();
        BackgroundSettings.State s = BackgroundSettings.getInstance().snapshot();
        if (!s.enabled || s.imagePath.isBlank()) {
            playOrder = List.of();
            index = 0;
            lastPlayed = null;
            clearSpecs();
            return;
        }
        List<Path> scanned = ImageScanner.scan(s.imagePath, s.recursive);
        if (scanned.isEmpty()) {
            LOG.info("RandomBackground: no images found at " + s.imagePath);
            playOrder = List.of();
            index = 0;
            // 不清除已显示的背景：可能是网络盘暂时不可用等情况
            reschedule();
            return;
        }
        playOrder = PlayOrder.build(scanned, s.randomOrder, lastPlayed, rng);
        index = 0;
        if (lastPlayed != null && scanned.contains(lastPlayed)) {
            // 当前图片仍然有效：保留当前图，只按新设置重写 spec（透明度/范围即时生效），不打断视觉连续性
            Dimension target = ScaledImageCache.screenTarget();
            Path scaled = cache.getScaled(lastPlayed, target.width, target.height);
            if (scaled != null) {
                applySpec(scaled, s);
            }
        }
        else {
            rotate();
        }
        reschedule();
    }

    private void rotate() {
        BackgroundSettings.State s = BackgroundSettings.getInstance().snapshot();
        if (!s.enabled || s.imagePath.isBlank()) {
            return;
        }
        long idleMs = IdeEventQueue.getInstance().getIdleTime();
        if (idleMs >= IDLE_TIMEOUT_MS) {
            // 用户离开：跳过本次轮换。播放位置不动，恢复活动后由下一次 tick 自然接续
            return;
        }
        Dimension target = ScaledImageCache.screenTarget();
        for (int attempt = 0; attempt < MAX_ATTEMPTS_PER_ROTATION; attempt++) {
            if (index >= playOrder.size()) {
                // 一轮播放完毕：重新扫描（捕捉新增/删除的文件）并重建播放顺序
                List<Path> scanned = ImageScanner.scan(s.imagePath, s.recursive);
                if (scanned.isEmpty()) {
                    return;
                }
                playOrder = PlayOrder.build(scanned, s.randomOrder, lastPlayed, rng);
                index = 0;
            }
            Path candidate = playOrder.get(index);
            index++;
            long startNanos = System.nanoTime();
            Path scaled = cache.getScaled(candidate, target.width, target.height);
            if (scaled != null) {
                applySpec(scaled, s);
                lastPlayed = candidate;
                prefetchUpcoming(target);
                long costMs = (System.nanoTime() - startNanos) / 1_000_000;
                LOG.info("RandomBackground: rotated to " + candidate.getFileName()
                        + " (decode+cache " + costMs + " ms, position " + index + "/" + playOrder.size() + ")");
                return;
            }
            LOG.info("RandomBackground: skipping undecodable file " + candidate);
        }
    }

    /** 预取下一张到磁盘缓存，使下次轮换零解码成本 */
    private void prefetchUpcoming(@NotNull Dimension target) {
        if (index < playOrder.size()) {
            cache.getScaled(playOrder.get(index), target.width, target.height);
        }
    }

    private void reschedule() {
        cancelTick();
        BackgroundSettings.State s = BackgroundSettings.getInstance().snapshot();
        if (!s.enabled || s.imagePath.isBlank()) {
            return;
        }
        int interval = Math.max(1, s.intervalSeconds);
        tickFuture = executor.scheduleWithFixedDelay(this::rotateSafely, interval, interval, TimeUnit.SECONDS);
    }

    private void cancelTick() {
        if (tickFuture != null) {
            tickFuture.cancel(false);
            tickFuture = null;
        }
    }

    private void rotateSafely() {
        try {
            rotate();
        }
        catch (Throwable t) {
            // 周期性任务一旦抛异常会被静默取消，必须兜底
            LOG.warn("RandomBackground: rotation tick failed", t);
        }
    }

    // ---------- spec 写入（EDT） ----------

    private void applySpec(@NotNull Path scaledFile, @NotNull BackgroundSettings.State s) {
        String spec = scaledFile.toAbsolutePath().toString().replace('\\', '/')
                + "," + Math.max(0, Math.min(100, s.opacityPercent)) + ",SCALE,CENTER";
        boolean editor = s.scope == BackgroundSettings.Scope.EDITOR || s.scope == BackgroundSettings.Scope.BOTH;
        boolean frame = s.scope == BackgroundSettings.Scope.FRAME || s.scope == BackgroundSettings.Scope.BOTH;
        ApplicationManager.getApplication().invokeLater(() -> {
            PropertiesComponent pc = PropertiesComponent.getInstance();
            pc.setValue(IdeBackgroundUtil.EDITOR_PROP, editor ? spec : null);
            pc.setValue(IdeBackgroundUtil.FRAME_PROP, frame ? spec : null);
            IdeBackgroundUtil.repaintAllWindows();
        });
    }

    private void clearSpecs() {
        ApplicationManager.getApplication().invokeLater(() -> {
            PropertiesComponent pc = PropertiesComponent.getInstance();
            pc.setValue(IdeBackgroundUtil.EDITOR_PROP, null);
            pc.setValue(IdeBackgroundUtil.FRAME_PROP, null);
            IdeBackgroundUtil.repaintAllWindows();
        });
    }

    @Override
    public void dispose() {
        executor.shutdownNow();
    }
}
