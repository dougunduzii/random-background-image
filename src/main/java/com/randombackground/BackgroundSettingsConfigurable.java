package com.randombackground;

import com.intellij.openapi.fileChooser.FileChooserDescriptor;
import com.intellij.openapi.options.Configurable;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.components.JBCheckBox;
import com.intellij.ui.components.JBLabel;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.Nls;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;
import java.awt.FlowLayout;

/**
 * Settings → Appearance & Behavior → Random Background Image
 */
public final class BackgroundSettingsConfigurable implements Configurable {

    private static final String[] SCOPE_LABELS = {"Editor area only", "Entire IDE window", "Editor and IDE window"};
    private static final BackgroundSettings.Scope[] SCOPE_VALUES = {
            BackgroundSettings.Scope.EDITOR, BackgroundSettings.Scope.FRAME, BackgroundSettings.Scope.BOTH
    };

    private final JBCheckBox enabledCheck = new JBCheckBox("Enable background rotation");
    private final TextFieldWithBrowseButton pathField = new TextFieldWithBrowseButton();
    private final JBCheckBox recursiveCheck = new JBCheckBox("Include subfolders");
    private final JBCheckBox randomCheck = new JBCheckBox("Random order (uncheck to play in filename order)");
    private final JSpinner intervalSpinner = new JSpinner(new SpinnerNumberModel(300, 1, 86400, 1));
    private final JSpinner opacitySpinner = new JSpinner(new SpinnerNumberModel(15, 0, 100, 1));
    private final JComboBox<String> scopeCombo = new JComboBox<>(SCOPE_LABELS);
    private JPanel panel;

    public BackgroundSettingsConfigurable() {
        FileChooserDescriptor descriptor = new FileChooserDescriptor(true, true, false, false, false, false)
                .withTitle("Select Image Path")
                .withDescription("Select an image file or a folder containing images");
        // 原生 AWT 文件对话框在"文件+文件夹"混合模式下选择文件夹会直接关闭且不回填路径，
        // 强制使用 IDE 内置 Swing 选择器规避
        descriptor.setForcedToUseIdeaFileChooser(true);
        pathField.addBrowseFolderListener(null, descriptor);
    }

    @Override
    public @Nls String getDisplayName() {
        return "Random Background Image";
    }

    @Override
    public @Nullable JComponent createComponent() {
        opacitySpinner.setToolTipText("0 = fully transparent (invisible), 100 = fully opaque. Recommended: 10-30");
        JPanel nextPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        JButton nextNowButton = new JButton("Switch to Next Image Now");
        nextNowButton.addActionListener(e -> RotationService.getInstance().nextImage());
        nextPanel.add(nextNowButton);

        panel = FormBuilder.createFormBuilder()
                .addComponent(enabledCheck)
                .addLabeledComponent(new JBLabel("Image path (file or folder):"), pathField, 0, false)
                .addComponent(recursiveCheck)
                .addComponent(randomCheck)
                .addLabeledComponent(new JBLabel("Rotation interval (seconds):"), intervalSpinner, 0, false)
                .addLabeledComponent(new JBLabel("Opacity (%):"), opacitySpinner, 0, false)
                .addLabeledComponent(new JBLabel("Apply to:"), scopeCombo, 0, false)
                .addComponent(nextPanel)
                .addComponentFillVertically(new JPanel(), 0)
                .getPanel();
        reset();
        return panel;
    }

    @Override
    public boolean isModified() {
        BackgroundSettings.State s = BackgroundSettings.getInstance().snapshot();
        return enabledCheck.isSelected() != s.enabled
                || !pathField.getText().trim().equals(s.imagePath)
                || recursiveCheck.isSelected() != s.recursive
                || randomCheck.isSelected() != s.randomOrder
                || ((Number) intervalSpinner.getValue()).intValue() != s.intervalSeconds
                || ((Number) opacitySpinner.getValue()).intValue() != s.opacityPercent
                || SCOPE_VALUES[scopeCombo.getSelectedIndex()] != s.scope;
    }

    @Override
    public void apply() {
        BackgroundSettings.State s = new BackgroundSettings.State();
        s.enabled = enabledCheck.isSelected();
        s.imagePath = pathField.getText().trim();
        s.recursive = recursiveCheck.isSelected();
        s.randomOrder = randomCheck.isSelected();
        s.intervalSeconds = ((Number) intervalSpinner.getValue()).intValue();
        s.opacityPercent = ((Number) opacitySpinner.getValue()).intValue();
        int scopeIndex = Math.max(0, scopeCombo.getSelectedIndex());
        s.scope = SCOPE_VALUES[Math.min(scopeIndex, SCOPE_VALUES.length - 1)];
        BackgroundSettings.getInstance().update(s);
        RotationService.getInstance().applySettings();
    }

    @Override
    public void reset() {
        BackgroundSettings.State s = BackgroundSettings.getInstance().snapshot();
        enabledCheck.setSelected(s.enabled);
        pathField.setText(s.imagePath);
        recursiveCheck.setSelected(s.recursive);
        randomCheck.setSelected(s.randomOrder);
        intervalSpinner.setValue(s.intervalSeconds);
        opacitySpinner.setValue(s.opacityPercent);
        for (int i = 0; i < SCOPE_VALUES.length; i++) {
            if (SCOPE_VALUES[i] == s.scope) {
                scopeCombo.setSelectedIndex(i);
                break;
            }
        }
    }

    @Override
    public void disposeUIResources() {
        panel = null;
    }
}
