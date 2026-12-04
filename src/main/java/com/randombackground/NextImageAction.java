package com.randombackground;

import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import org.jetbrains.annotations.NotNull;

/**
 * 立即切换下一张背景图。挂载于编辑器右键菜单、编辑器选项卡右键菜单与 View 菜单。
 */
public final class NextImageAction extends AnAction {

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        BackgroundSettings.State s = BackgroundSettings.getInstance().snapshot();
        e.getPresentation().setEnabled(s.enabled && !s.imagePath.isBlank());
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        RotationService.getInstance().nextImage();
    }
}
