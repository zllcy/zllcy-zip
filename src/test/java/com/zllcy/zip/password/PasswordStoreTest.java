package com.zllcy.zip.password;

import com.zllcy.zip.settings.AppConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PasswordStoreTest {

    @TempDir
    Path tmp;

    @Test
    void crudAndPersistence() throws Exception {
        PasswordStore store = new PasswordStore(tmp.resolve("config"));
        assertNull(store.loadWarning());
        store.add("工作压缩包", "pass-1", "备注");
        PasswordEntry second = store.add("游戏", "pass-2", "");
        store.touch(second.getId());
        assertEquals(2, store.size());

        // 文件内容不应包含明文密码
        byte[] raw = Files.readAllBytes(store.vaultPath());
        String asText = new String(raw, StandardCharsets.ISO_8859_1);
        assertFalse(asText.contains("pass-1"));
        assertFalse(asText.contains("pass-2"));

        // 重新加载
        PasswordStore reloaded = new PasswordStore(tmp.resolve("config"));
        reloaded.load();
        assertEquals(2, reloaded.size());
        List<PasswordEntry> candidates = reloaded.autoTryCandidates();
        assertEquals("pass-2", candidates.get(0).getPassword());

        // 查找与更新
        PasswordEntry found = reloaded.findByPassword("pass-1");
        assertNotNull(found);
        PasswordEntry updated = reloaded.update(found.getId(), "工作", "pass-3", "新备注");
        assertEquals("pass-3", updated.getPassword());
        assertEquals("工作", updated.getLabel());
        assertEquals("pass-3", reloaded.findByPassword("pass-3").getPassword());

        // 删除
        PasswordEntry del = reloaded.findByPassword("pass-2");
        assertTrue(reloaded.delete(del.getId()));
        assertEquals(1, reloaded.size());
    }

    @Test
    void rememberAfterSuccessReusesExistingPassword() {
        PasswordStore store = new PasswordStore(tmp.resolve("cfg2"));
        PasswordEntry saved = store.rememberAfterSuccess("secret", "项目资料.zip");
        assertEquals("项目资料", saved.getLabel());
        assertEquals(1, saved.getUseCount());
        PasswordEntry again = store.rememberAfterSuccess("secret", "另一个.7z");
        assertEquals(saved.getId(), again.getId());
        assertEquals(2, again.getUseCount());
        assertEquals(1, store.size());

        PasswordEntry other = store.rememberAfterSuccess("other", "项目资料.7z");
        assertEquals("项目资料 (2)", other.getLabel());
        assertEquals(2, store.size());
    }

    @Test
    void corruptVaultIsBackedUpAndReset() throws Exception {
        Path cfg = tmp.resolve("cfg3");
        Files.createDirectories(cfg);
        Files.write(cfg.resolve("vault.dat"), new byte[]{1, 2, 3, 4, 5});
        PasswordStore store = new PasswordStore(cfg);
        store.load();
        assertNotNull(store.loadWarning());
        assertEquals(0, store.size());
        try (var s = Files.list(cfg)) {
            assertTrue(s.anyMatch(p -> p.getFileName().toString().startsWith("vault.dat.corrupt-")));
        }
    }

    @Test
    void dpapiOrAesRoundTrip() throws Exception {
        Path cfg = tmp.resolve("cfg4");
        byte[] plain = "{\"entries\":[]}".getBytes(StandardCharsets.UTF_8);
        byte[] protectedBytes = VaultCrypto.protect(plain, cfg);
        assertArrayEquals(plain, VaultCrypto.unprotect(protectedBytes, cfg));
        if (VaultCrypto.isWindows()) {
            assertEquals(1, protectedBytes[0], "Windows 上应优先使用 DPAPI");
        }
    }

    @Test
    void aesFallbackRoundTripAndTamperDetection() throws Exception {
        Path cfg = tmp.resolve("cfg5");
        byte[] plain = "hello vault".getBytes(StandardCharsets.UTF_8);
        byte[] enc = VaultCrypto.aesEncrypt(plain, cfg);
        assertArrayEquals(plain, VaultCrypto.aesDecrypt(enc, cfg));
        enc[enc.length - 1] ^= 0x01;
        assertThrows(Exception.class, () -> VaultCrypto.aesDecrypt(enc, cfg));
    }

    @Test
    void emptyPasswordNotRemembered() {
        PasswordStore store = new PasswordStore(tmp.resolve("cfg6"));
        assertNull(store.rememberAfterSuccess("", "a.zip"));
        assertNull(store.rememberAfterSuccess(null, "a.zip"));
        assertEquals(0, store.size());
    }

    @Test
    void settingsRoundTrip() {
        Path file = tmp.resolve("config.json");
        AppConfig s = AppConfig.load(file);
        assertTrue(s.isOpenFolderAfterExtract());
        s.setAutoSavePasswords(false);
        s.setOverwriteMode(com.zllcy.zip.core.OverwriteMode.RENAME);
        s.setTheme("system");
        s.setLastDirectory("C:\\Temp");
        s.setWindowWidth(1280);
        s.save(file);
        AppConfig loaded = AppConfig.load(file);
        assertFalse(loaded.isAutoSavePasswords());
        assertEquals(com.zllcy.zip.core.OverwriteMode.RENAME, loaded.getOverwriteMode());
        assertEquals("system", loaded.getTheme());
        assertEquals("C:\\Temp", loaded.getLastDirectory());
        assertEquals(1280, loaded.getWindowWidth());
    }
}
