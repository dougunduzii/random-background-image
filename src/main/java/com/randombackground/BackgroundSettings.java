package com.randombackground;

import com.intellij.openapi.application.ApplicationManager;
import com.intellij.openapi.components.PersistentStateComponent;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.components.State;
import com.intellij.openapi.components.Storage;
import org.jetbrains.annotations.NotNull;

/**
 * 应用级持久化设置。XML bean 序列化要求 State 为可变的公有字段类；
 * 对外通过快照读写，运行期状态不可变。
 */
@Service(Service.Level.APP)
@State(name = "RandomBackgroundSettings", storages = @Storage("randomBackground.xml"))
public final class BackgroundSettings implements PersistentStateComponent<BackgroundSettings.State> {

    public enum Scope {
        EDITOR, FRAME, BOTH
    }

    public static final class State {
        public boolean enabled = true;
        public String imagePath = "";
        public boolean recursive = true;
        public boolean randomOrder = true;
        public int intervalSeconds = 300;
        public int opacityPercent = 15;
        public Scope scope = Scope.EDITOR;

        public State copy() {
            State s = new State();
            s.enabled = enabled;
            s.imagePath = imagePath;
            s.recursive = recursive;
            s.randomOrder = randomOrder;
            s.intervalSeconds = intervalSeconds;
            s.opacityPercent = opacityPercent;
            s.scope = scope;
            return s;
        }
    }

    private volatile State state = new State();

    public static @NotNull BackgroundSettings getInstance() {
        return ApplicationManager.getApplication().getService(BackgroundSettings.class);
    }

    @Override
    public @NotNull State getState() {
        return state.copy();
    }

    @Override
    public void loadState(@NotNull State state) {
        this.state = state;
    }

    /** 当前生效设置的快照（线程安全） */
    public @NotNull State snapshot() {
        return state;
    }

    /** 替换全部设置（设置界面 Apply 时调用） */
    public void update(@NotNull State newState) {
        state = newState.copy();
    }
}
