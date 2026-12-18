package com.zllcy.zip.password;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Locale;

/**
 * 密码库静态加密：
 * Windows 上使用 DPAPI（CryptProtectData，按当前用户绑定，只有同一 Windows 账户能解密）；
 * 其他系统或 DPAPI 不可用时退回 AES-256-GCM，密钥保存在本机配置目录（权限尽力限制为仅本人可读）。
 * 文件格式：[1 字节模式][数据]；模式 1 = DPAPI，模式 2 = AES-GCM（salt16 + iv12 + 密文）。
 */
final class VaultCrypto {
    private static final byte MODE_DPAPI = 1;
    private static final byte MODE_AES_GCM = 2;
    private static final byte[] ENTROPY = "zllcy-zip-password-vault-v1".getBytes(StandardCharsets.UTF_8);
    private static final int CRYPTPROTECT_UI_FORBIDDEN = 0x1;
    private static final int SALT_LEN = 16;
    private static final int IV_LEN = 12;
    private static final int GCM_TAG_BITS = 128;

    private VaultCrypto() {
    }

    static boolean isWindows() {
        String os = System.getProperty("os.name", "");
        return os.toLowerCase(Locale.ROOT).contains("win");
    }

    static byte[] protect(byte[] plain, Path configDir) throws IOException {
        if (isWindows()) {
            try {
                byte[] blob = dpapiProtect(plain);
                return withMode(MODE_DPAPI, blob);
            } catch (Throwable ignored) {
                // DPAPI 不可用时退回 AES-GCM
            }
        }
        return withMode(MODE_AES_GCM, aesEncrypt(plain, configDir));
    }

    static byte[] unprotect(byte[] data, Path configDir) throws IOException {
        if (data == null || data.length < 2) throw new IOException("密码库文件为空或已损坏");
        byte mode = data[0];
        byte[] body = new byte[data.length - 1];
        System.arraycopy(data, 1, body, 0, body.length);
        if (mode == MODE_DPAPI) {
            try {
                return dpapiUnprotect(body);
            } catch (Throwable t) {
                throw new IOException("无法通过 Windows DPAPI 解密密码库（可能由其他用户或其他电脑创建）：" + t.getMessage(), t);
            }
        }
        if (mode == MODE_AES_GCM) {
            try {
                return aesDecrypt(body, configDir);
            } catch (GeneralSecurityException | RuntimeException e) {
                throw new IOException("无法解密密码库：" + e.getMessage(), e);
            }
        }
        throw new IOException("无法识别的密码库格式");
    }

    private static byte[] withMode(byte mode, byte[] body) {
        byte[] out = new byte[body.length + 1];
        out[0] = mode;
        System.arraycopy(body, 0, out, 1, body.length);
        return out;
    }

    private static byte[] dpapiProtect(byte[] plain) {
        return com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(plain, ENTROPY,
                CRYPTPROTECT_UI_FORBIDDEN, null, null);
    }

    private static byte[] dpapiUnprotect(byte[] blob) {
        return com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(blob, ENTROPY,
                CRYPTPROTECT_UI_FORBIDDEN, null);
    }

    // --------------------------------------------------------------- AES-GCM

    private static Path keyFile(Path configDir) {
        return configDir.resolve("vault.key");
    }

    private static byte[] loadOrCreateKey(Path configDir) throws IOException {
        Path keyPath = keyFile(configDir);
        if (Files.isRegularFile(keyPath)) {
            byte[] key = Files.readAllBytes(keyPath);
            if (key.length == 32) return key;
            throw new IOException("密钥文件损坏");
        }
        Files.createDirectories(configDir);
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        Files.write(keyPath, key, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        try {
            if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
                Files.setPosixFilePermissions(keyPath, PosixFilePermissions.fromString("rw-------"));
            }
        } catch (Exception ignored) {
        }
        return key;
    }

    static byte[] aesEncrypt(byte[] plain, Path configDir) throws IOException {
        try {
            byte[] key = loadOrCreateKey(configDir);
            byte[] salt = new byte[SALT_LEN];
            byte[] iv = new byte[IV_LEN];
            SecureRandom rnd = new SecureRandom();
            rnd.nextBytes(salt);
            rnd.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
            cipher.updateAAD(salt);
            byte[] ct = cipher.doFinal(plain);
            byte[] out = new byte[SALT_LEN + IV_LEN + ct.length];
            System.arraycopy(salt, 0, out, 0, SALT_LEN);
            System.arraycopy(iv, 0, out, SALT_LEN, IV_LEN);
            System.arraycopy(ct, 0, out, SALT_LEN + IV_LEN, ct.length);
            return out;
        } catch (GeneralSecurityException e) {
            throw new IOException("加密失败：" + e.getMessage(), e);
        }
    }

    static byte[] aesDecrypt(byte[] body, Path configDir) throws IOException, GeneralSecurityException {
        if (body.length < SALT_LEN + IV_LEN + 16) throw new IOException("密码库数据不完整");
        byte[] key = loadOrCreateKey(configDir);
        byte[] salt = new byte[SALT_LEN];
        byte[] iv = new byte[IV_LEN];
        System.arraycopy(body, 0, salt, 0, SALT_LEN);
        System.arraycopy(body, SALT_LEN, iv, 0, IV_LEN);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(GCM_TAG_BITS, iv));
        cipher.updateAAD(salt);
        return cipher.doFinal(body, SALT_LEN + IV_LEN, body.length - SALT_LEN - IV_LEN);
    }
}
