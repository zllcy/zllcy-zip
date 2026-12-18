package com.zllcy.zip.settings;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.zllcy.zip.core.OverwriteMode;
import com.zllcy.zip.password.PasswordStore;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** 应用设置，保存在 ~/.zllcy-zip/settings.json。 */
public final class AppSettings {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private boolean openFolderAfterExtract = true;
    private boolean autoSavePasswords = true;
    private boolean autoTryPasswords = true;
    private boolean showHiddenFiles = false;
    private boolean confirmBeforeDelete = true;
    private boolean preserveTimestamps = true;
    private String overwriteMode = OverwriteMode.ASK.name();
    private String lastDirectory = "";
    private String lastExtractDirectory = "";
    private String lastCompressFormat = "ZIP";
    private double windowWidth = 1160;
    private double windowHeight = 740;
    private boolean windowMaximized = false;

    private static Path defaultFile() {
        return PasswordStore.defaultConfigDir().resolve("settings.json");
    }

    public static AppSettings load() {
        return load(defaultFile());
    }

    public static AppSettings load(Path file) {
        try {
            if (Files.isRegularFile(file)) {
                byte[] bytes = Files.readAllBytes(file);
                AppSettings s = GSON.fromJson(new String(bytes, StandardCharsets.UTF_8), AppSettings.class);
                if (s != null) return s.sanitize();
            }
        } catch (Exception ignored) {
        }
        return new AppSettings();
    }

    private AppSettings sanitize() {
        if (windowWidth < 820) windowWidth = 1160;
        if (windowHeight < 520) windowHeight = 740;
        if (lastDirectory == null) lastDirectory = "";
        if (lastExtractDirectory == null) lastExtractDirectory = "";
        if (lastCompressFormat == null || lastCompressFormat.isBlank()) lastCompressFormat = "ZIP";
        return this;
    }

    public void save() {
        save(defaultFile());
    }

    public void save(Path file) {
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) Files.createDirectories(parent);
            byte[] bytes = GSON.toJson(this).getBytes(StandardCharsets.UTF_8);
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.write(tmp, bytes);
            try {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException e) {
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
        }
    }

    public boolean isOpenFolderAfterExtract() {
        return openFolderAfterExtract;
    }

    public void setOpenFolderAfterExtract(boolean v) {
        this.openFolderAfterExtract = v;
    }

    public boolean isAutoSavePasswords() {
        return autoSavePasswords;
    }

    public void setAutoSavePasswords(boolean v) {
        this.autoSavePasswords = v;
    }

    public boolean isAutoTryPasswords() {
        return autoTryPasswords;
    }

    public void setAutoTryPasswords(boolean v) {
        this.autoTryPasswords = v;
    }

    public boolean isShowHiddenFiles() {
        return showHiddenFiles;
    }

    public void setShowHiddenFiles(boolean v) {
        this.showHiddenFiles = v;
    }

    public boolean isConfirmBeforeDelete() {
        return confirmBeforeDelete;
    }

    public void setConfirmBeforeDelete(boolean v) {
        this.confirmBeforeDelete = v;
    }

    public boolean isPreserveTimestamps() {
        return preserveTimestamps;
    }

    public void setPreserveTimestamps(boolean v) {
        this.preserveTimestamps = v;
    }

    /** 解压遇到同名文件 / 文件夹时的默认处理方式。 */
    public OverwriteMode getOverwriteMode() {
        if (overwriteMode == null || overwriteMode.isBlank()) return OverwriteMode.ASK;
        try {
            return OverwriteMode.valueOf(overwriteMode);
        } catch (IllegalArgumentException e) {
            return OverwriteMode.ASK;
        }
    }

    public void setOverwriteMode(OverwriteMode mode) {
        this.overwriteMode = (mode == null ? OverwriteMode.ASK : mode).name();
    }

    public String getLastDirectory() {
        return lastDirectory == null ? "" : lastDirectory;
    }

    public void setLastDirectory(String v) {
        this.lastDirectory = v == null ? "" : v;
    }

    public String getLastExtractDirectory() {
        return lastExtractDirectory == null ? "" : lastExtractDirectory;
    }

    public void setLastExtractDirectory(String v) {
        this.lastExtractDirectory = v == null ? "" : v;
    }

    public String getLastCompressFormat() {
        return lastCompressFormat == null ? "ZIP" : lastCompressFormat;
    }

    public void setLastCompressFormat(String v) {
        this.lastCompressFormat = v == null || v.isBlank() ? "ZIP" : v;
    }

    public double getWindowWidth() {
        return windowWidth;
    }

    public void setWindowWidth(double v) {
        this.windowWidth = v;
    }

    public double getWindowHeight() {
        return windowHeight;
    }

    public void setWindowHeight(double v) {
        this.windowHeight = v;
    }

    public boolean isWindowMaximized() {
        return windowMaximized;
    }

    public void setWindowMaximized(boolean v) {
        this.windowMaximized = v;
    }
}
