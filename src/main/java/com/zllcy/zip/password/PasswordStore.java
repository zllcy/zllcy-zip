package com.zllcy.zip.password;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.zllcy.zip.core.ArchiveFormat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * 常用解压密码库。数据静态加密保存在配置目录的 vault.dat 中。
 */
public final class PasswordStore {
    public static final String APP_DIR_NAME = ".zllcy-zip";
    private static final String VAULT_FILE = "vault.dat";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path configDir;
    private final Path vaultPath;
    private final List<PasswordEntry> entries = new ArrayList<>();
    private String loadWarning;
    private boolean loaded;

    public static Path defaultConfigDir() {
        return Path.of(System.getProperty("user.home"), APP_DIR_NAME);
    }

    public PasswordStore() {
        this(defaultConfigDir());
    }

    public PasswordStore(Path configDir) {
        this.configDir = configDir.toAbsolutePath().normalize();
        this.vaultPath = this.configDir.resolve(VAULT_FILE);
    }

    public Path configDir() {
        return configDir;
    }

    public Path vaultPath() {
        return vaultPath;
    }

    /** 上次加载时的警告（如密码库损坏并已备份）。 */
    public synchronized String loadWarning() {
        return loadWarning;
    }

    private static final class VaultData {
        int version = 1;
        List<PasswordEntry> entries = new ArrayList<>();
    }

    public synchronized void load() {
        entries.clear();
        loadWarning = null;
        loaded = true;
        if (!Files.isRegularFile(vaultPath)) return;
        try {
            byte[] raw = Files.readAllBytes(vaultPath);
            if (raw.length == 0) return;
            byte[] json = VaultCrypto.unprotect(raw, configDir);
            VaultData data = GSON.fromJson(new String(json, StandardCharsets.UTF_8), VaultData.class);
            if (data != null && data.entries != null) {
                for (PasswordEntry e : data.entries) {
                    if (e == null || e.getId() == null || e.getPassword().isEmpty()) continue;
                    entries.add(e);
                }
            }
        } catch (Exception e) {
            backupCorruptVault();
            loadWarning = "密码库无法读取，已备份原文件并重置：" + e.getMessage();
        }
    }

    private void backupCorruptVault() {
        try {
            String ts = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
            Path backup = configDir.resolve(VAULT_FILE + ".corrupt-" + ts + ".bak");
            Files.copy(vaultPath, backup, StandardCopyOption.REPLACE_EXISTING);
            Files.deleteIfExists(vaultPath);
        } catch (IOException ignored) {
        }
    }

    private void ensureLoaded() {
        if (!loaded) load();
    }

    public synchronized void save() throws IOException {
        ensureLoaded();
        Files.createDirectories(configDir);
        VaultData data = new VaultData();
        data.entries = new ArrayList<>(entries);
        byte[] json = GSON.toJson(data).getBytes(StandardCharsets.UTF_8);
        byte[] blob = VaultCrypto.protect(json, configDir);
        Path tmp = configDir.resolve(VAULT_FILE + ".tmp");
        Files.write(tmp, blob);
        try {
            Files.move(tmp, vaultPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            Files.move(tmp, vaultPath, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void saveQuietly() {
        try {
            save();
        } catch (IOException ignored) {
        }
    }

    public synchronized List<PasswordEntry> entries() {
        ensureLoaded();
        List<PasswordEntry> out = new ArrayList<>(entries.size());
        for (PasswordEntry e : entries) out.add(e.copy());
        return out;
    }

    public synchronized int size() {
        ensureLoaded();
        return entries.size();
    }

    /** 自动尝试顺序：最近使用过的优先，其次使用次数多的优先。 */
    public synchronized List<PasswordEntry> autoTryCandidates() {
        ensureLoaded();
        List<PasswordEntry> out = entries();
        out.sort(Comparator.comparingLong(PasswordEntry::getLastUsedAt).reversed()
                .thenComparing(Comparator.comparingInt(PasswordEntry::getUseCount).reversed())
                .thenComparing(PasswordEntry::getLabel, String.CASE_INSENSITIVE_ORDER));
        return out;
    }

    public synchronized PasswordEntry findById(String id) {
        ensureLoaded();
        for (PasswordEntry e : entries) {
            if (e.getId().equals(id)) return e.copy();
        }
        return null;
    }

    public synchronized PasswordEntry findByPassword(String password) {
        ensureLoaded();
        if (password == null || password.isEmpty()) return null;
        for (PasswordEntry e : entries) {
            if (e.getPassword().equals(password)) return e.copy();
        }
        return null;
    }

    public synchronized PasswordEntry add(String label, String password, String note) {
        ensureLoaded();
        String cleanLabel = label == null || label.isBlank() ? "未命名" : label.trim();
        PasswordEntry e = new PasswordEntry(UUID.randomUUID().toString(), uniqueLabel(cleanLabel), password, note,
                System.currentTimeMillis());
        entries.add(e);
        saveQuietly();
        return e.copy();
    }

    /** 更新标签/密码/备注；若把密码改成与另一条记录相同，则合并（删除当前条目）并返回被合并到的条目。 */
    public synchronized PasswordEntry update(String id, String label, String password, String note) {
        ensureLoaded();
        PasswordEntry target = null;
        for (PasswordEntry e : entries) {
            if (e.getId().equals(id)) {
                target = e;
                break;
            }
        }
        if (target == null) return null;
        String cleanLabel = label == null || label.isBlank() ? target.getLabel() : label.trim();
        PasswordEntry dup = null;
        for (PasswordEntry e : entries) {
            if (!e.getId().equals(id) && e.getPassword().equals(password)) {
                dup = e;
                break;
            }
        }
        if (dup != null) {
            dup.setLabel(cleanLabel);
            if (note != null) dup.setNote(note);
            entries.remove(target);
            saveQuietly();
            return dup.copy();
        }
        target.setLabel(cleanLabel);
        target.setPassword(password);
        target.setNote(note == null ? "" : note);
        saveQuietly();
        return target.copy();
    }

    public synchronized boolean delete(String id) {
        ensureLoaded();
        boolean removed = entries.removeIf(e -> e.getId().equals(id));
        if (removed) saveQuietly();
        return removed;
    }

    public synchronized void touch(String id) {
        ensureLoaded();
        for (PasswordEntry e : entries) {
            if (e.getId().equals(id)) {
                e.setLastUsedAt(System.currentTimeMillis());
                e.setUseCount(e.getUseCount() + 1);
                saveQuietly();
                return;
            }
        }
    }

    /**
     * 密码验证成功后记录：若库中已有相同密码则更新使用时间；否则以压缩包名作为标签新增一条。
     * 返回对应的密码条目（若 password 为空则返回 null）。
     */
    public synchronized PasswordEntry rememberAfterSuccess(String password, String archiveFileName) {
        ensureLoaded();
        if (password == null || password.isEmpty()) return null;
        long now = System.currentTimeMillis();
        for (PasswordEntry e : entries) {
            if (e.getPassword().equals(password)) {
                e.setLastUsedAt(now);
                e.setUseCount(e.getUseCount() + 1);
                saveQuietly();
                return e.copy();
            }
        }
        String base = archiveFileName == null ? "" : ArchiveFormat.baseName(archiveFileName);
        if (base.isBlank()) base = "常用密码";
        PasswordEntry e = new PasswordEntry(UUID.randomUUID().toString(), uniqueLabel(base), password,
                archiveFileName == null ? "" : "保存自 " + archiveFileName, now);
        e.setLastUsedAt(now);
        e.setUseCount(1);
        entries.add(e);
        saveQuietly();
        return e.copy();
    }

    public synchronized String uniqueLabel(String base) {
        ensureLoaded();
        String clean = base == null || base.isBlank() ? "未命名" : base.trim();
        boolean exists = entries.stream().anyMatch(e -> e.getLabel().equalsIgnoreCase(clean));
        if (!exists) return clean;
        for (int i = 2; i < 10000; i++) {
            String candidate = clean + " (" + i + ")";
            final String c = candidate;
            if (entries.stream().noneMatch(e -> e.getLabel().equalsIgnoreCase(c))) return candidate;
        }
        return clean + " " + System.currentTimeMillis();
    }
}
