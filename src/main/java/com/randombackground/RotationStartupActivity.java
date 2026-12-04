package com.randombackground;

import com.intellij.openapi.project.Project;
import com.intellij.openapi.startup.ProjectActivity;
import kotlin.Unit;
import kotlin.coroutines.Continuation;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * IDE 启动后恢复轮换。仅首个项目打开时初始化一次，避免多项目重复重建定时器。
 * ProjectActivity 是 Kotlin suspend 接口；Java 侧以 Continuation 形参实现，
 * 因无需真正挂起，直接同步执行并返回 Unit。
 */
public final class RotationStartupActivity implements ProjectActivity {

    private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);

    @Override
    public @Nullable Object execute(@NotNull Project project, @NotNull Continuation<? super Unit> continuation) {
        if (INITIALIZED.compareAndSet(false, true)) {
            RotationService.getInstance().initialize();
        }
        return Unit.INSTANCE;
    }
}
