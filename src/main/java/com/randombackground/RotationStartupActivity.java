package com.randombackground;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.StartupActivity;
import org.jetbrains.annotations.NotNull;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * IDE 启动后恢复轮换。仅首个项目打开时初始化一次，避免多项目重复重建定时器。
 */
public final class RotationStartupActivity implements StartupActivity {

    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);

    @Override
    public void runActivity(@NotNull Project project) {
        if (INITIALIZED.compareAndSet(false, true)) {
            RotationService.getInstance().initialize();
        }
    }
}
