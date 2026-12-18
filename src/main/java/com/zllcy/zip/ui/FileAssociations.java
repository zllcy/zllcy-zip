package com.zllcy.zip.ui;

import com.sun.jna.Library;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.platform.win32.Advapi32;
import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.Kernel32;
import com.sun.jna.platform.win32.WinBase;
import com.sun.jna.platform.win32.WinNT;
import com.sun.jna.platform.win32.WinReg;
import com.sun.jna.ptr.IntByReference;
import com.zllcy.zip.password.PasswordStore;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;

/**
 * Windows 下为当前用户注册/取消压缩文件后缀关联（写入 HKCU，无需管理员权限）。
 * 关联后双击压缩包会以 "ZLLCY ZIP.exe" "%1" 方式启动本程序。
 *
 * <p>Windows 10/11 会把用户的默认打开方式保存在 FileExts\.ext\UserChoice（Windows 11 24H2 起改由
 * UserChoiceLatest 生效）中，并覆盖 Classes 里的关联。注册时先备份这些键，再写入带有效哈希的
 * UserChoiceLatest，使本程序成为真正的默认打开方式；取消关联时再恢复原来的默认程序。</p>
 */
public final class FileAssociations {
    private static final String PROG_ID = "ZLLCYZip.Archive";
    private static final String PROG_NAME = "ZLLCY ZIP 压缩包";
    private static final String APP_NAME = "ZLLCY ZIP";
    private static final String COMPANY_KEY = "Software\\ZLLCY";
    private static final String CAPABILITIES_KEY = COMPANY_KEY + "\\ZLLCY ZIP\\Capabilities";
    private static final String REGISTERED_APPS = "Software\\RegisteredApplications";
    private static final String CLASSES = "Software\\Classes\\";
    private static final String APPLICATIONS = CLASSES + "Applications\\";
    private static final String FILE_EXTS = "Software\\Microsoft\\Windows\\CurrentVersion\\Explorer\\FileExts\\";
    private static final String BACKUP_FILE = "associations.properties";

    /** 资源管理器右键菜单项：注册表键名、显示文本、命令行参数。 */
    private record ShellVerb(String key, String label, String flag) {
    }

    private static final List<ShellVerb> SHELL_VERBS = List.of(
            new ShellVerb("01extractfiles", "解压文件…", "--extract-files"),
            new ShellVerb("02extracthere", "解压到当前文件夹", "--extract-here"),
            new ShellVerb("03extractsmart", "智能解压", "--extract-smart"));

    /** 任意文件/文件夹右键菜单中的压缩操作。 */
    private record CompressVerb(String key, String label, String flag) {
    }

    private static final List<CompressVerb> COMPRESS_VERBS = List.of(
            new CompressVerb("ZLLCY.Zip.CompressZip", "压缩为 ZIP", "--compress-zip"),
            new CompressVerb("ZLLCY.Zip.CompressDialog", "添加到压缩包…", "--compress-dialog"));

    private static final List<String> COMPRESS_SHELLS = List.of(
            CLASSES + "*\\shell",
            CLASSES + "Directory\\shell");

    /** 支持的常用压缩/归档后缀（不含点）。 */
    private static final List<String> EXTENSIONS = List.of(
            "zip", "zipx", "7z", "rar", "tar", "tgz", "gz", "bz2", "tbz", "tbz2",
            "xz", "txz", "zst", "tzst", "iso", "cab", "arj", "lzh", "lha",
            "wim", "cpio", "rpm", "chm", "xar", "udf", "lzma");

    private FileAssociations() {
    }

    private interface Shell32Ext extends Library {
        Shell32Ext INSTANCE = Native.load("shell32", Shell32Ext.class);

        void SHChangeNotify(int wEventId, int uFlags, Pointer dwItem1, Pointer dwItem2);
    }

    public static boolean isSupported() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    public static List<String> extensions() {
        return EXTENSIONS;
    }

    /** 例如 ".zip、.7z、.rar" 形式的后缀说明。 */
    public static String extensionsLabel() {
        StringBuilder sb = new StringBuilder();
        for (String ext : EXTENSIONS) {
            if (sb.length() > 0) sb.append("、");
            sb.append('.').append(ext);
        }
        return sb.toString();
    }

    /** 当前已关联到本程序的后缀集合（按内置顺序）。 */
    public static Set<String> associatedExtensions() {
        Set<String> set = new LinkedHashSet<>();
        if (!isSupported()) return set;
        for (String ext : EXTENSIONS) {
            if (PROG_ID.equalsIgnoreCase(queryDefault(CLASSES + "." + ext))) set.add(ext);
        }
        return set;
    }

    /** 当前已关联到本程序的后缀数量。 */
    public static int associatedCount() {
        return associatedExtensions().size();
    }

    /** 注册全部常用后缀关联，返回关联的后缀数量。 */
    public static int register() {
        return register(EXTENSIONS);
    }

    /** 注册勾选的后缀关联，返回关联的后缀数量。 */
    public static int register(Collection<String> extensions) {
        if (!isSupported()) throw new IllegalStateException("仅 Windows 支持文件关联");
        List<String> exts = normalizeExtensions(extensions);
        if (exts.isEmpty()) throw new IllegalArgumentException("请至少勾选一个后缀");
        LauncherInfo info = resolveLauncher();
        try {
            setDefault(CLASSES + PROG_ID, PROG_NAME);
            setDefault(CLASSES + PROG_ID + "\\DefaultIcon", quoted(info.iconLocation) + ",0");
            setDefault(CLASSES + PROG_ID + "\\shell", "open");
            setDefault(CLASSES + PROG_ID + "\\shell\\open\\command", info.command);
            writeShellVerbs(info);
            writeCompressVerbs(info);

            // 注册为系统“默认应用”和“打开方式”中可识别的应用
            if (info.exe != null) {
                String appKey = APPLICATIONS + info.exeName;
                setDefault(appKey + "\\shell\\open\\command", info.command);
                setValue(appKey, "FriendlyAppName", APP_NAME);
                setValue(appKey, "ApplicationCompany", "ZLLCY");
                for (String ext : exts) {
                    setValue(appKey + "\\SupportedTypes", "." + ext, "");
                }
            }
            setDefault(CAPABILITIES_KEY, APP_NAME);
            setValue(CAPABILITIES_KEY, "ApplicationName", APP_NAME);
            setValue(CAPABILITIES_KEY, "ApplicationDescription", "ZLLCY ZIP 压缩/解压工具");
            setValue(CAPABILITIES_KEY, "ApplicationIcon", quoted(info.iconLocation) + ",0");
            for (String ext : exts) {
                setValue(CAPABILITIES_KEY + "\\FileAssociations", "." + ext, PROG_ID);
            }
            setValue(REGISTERED_APPS, APP_NAME, CAPABILITIES_KEY);
        } catch (RuntimeException e) {
            throw new IllegalStateException("无法写入注册表：" + e.getMessage(), e);
        }

        Properties backup = loadBackup();
        boolean backupChanged = false;
        for (String ext : exts) {
            String extKey = CLASSES + "." + ext;
            String current = queryDefault(extKey);
            if (!backup.containsKey("ext." + ext)) {
                backup.setProperty("ext." + ext, current == null || PROG_ID.equalsIgnoreCase(current) ? "" : current);
                backupChanged = true;
            }
            // Windows 10/11 的默认程序选择保存在 UserChoice / UserChoiceLatest 中，会覆盖 Classes 中的关联；
            // 先备份，再写入指向本程序的有效默认选择，取消关联时恢复备份。
            backupChanged |= snapshotIfAbsent(backup, "uc", ext, FILE_EXTS + "." + ext + "\\UserChoice");
            backupChanged |= snapshotIfAbsent(backup, "ucl", ext, FILE_EXTS + "." + ext + "\\UserChoiceLatest");
            deleteKeyTree(FILE_EXTS + "." + ext + "\\UserChoice");
            deleteKeyTree(FILE_EXTS + "." + ext + "\\UserChoiceLatest");
            setDefault(extKey, PROG_ID);
            setValue(extKey + "\\OpenWithProgids", PROG_ID, "");
            setValue(FILE_EXTS + "." + ext + "\\OpenWithProgids", PROG_ID, "");
        }
        if (backupChanged) saveBackup(backup);
        for (String ext : exts) {
            try {
                writeLatestChoice(ext, PROG_ID);
            } catch (RuntimeException e) {
                throw new IllegalStateException("无法设为默认打开方式（." + ext + "）：" + e.getMessage(), e);
            }
        }
        notifyShell();
        return exts.size();
    }

    /** 取消本程序注册的全部后缀关联，并尽量恢复关联前的默认程序。 */
    public static int unregister() {
        return unregister(EXTENSIONS);
    }

    /** 取消勾选后缀的关联，并尽量恢复关联前的默认程序；返回实际取消的后缀数量。 */
    public static int unregister(Collection<String> extensions) {
        if (!isSupported()) return 0;
        List<String> exts = normalizeExtensions(extensions);
        if (exts.isEmpty()) return 0;
        LauncherInfo info = resolveLauncher();
        Properties backup = loadBackup();
        int done = 0;
        for (String ext : exts) {
            String extKey = CLASSES + "." + ext;
            String current = queryDefault(extKey);
            deleteValue(extKey + "\\OpenWithProgids", PROG_ID);
            deleteValue(FILE_EXTS + "." + ext + "\\OpenWithProgids", PROG_ID);
            deleteValue(CAPABILITIES_KEY + "\\FileAssociations", "." + ext);
            if (info.exe != null) {
                deleteValue(APPLICATIONS + info.exeName + "\\SupportedTypes", "." + ext);
            }
            if (!PROG_ID.equalsIgnoreCase(current)) continue;
            done++;
            String prev = backup.getProperty("ext." + ext);
            if (prev == null || prev.isEmpty()) {
                deleteValue(extKey, null);
            } else {
                setDefault(extKey, prev);
            }
            restoreTree("uc", ext, FILE_EXTS + "." + ext + "\\UserChoice", backup);
            restoreTree("ucl", ext, FILE_EXTS + "." + ext + "\\UserChoiceLatest", backup);
            refreshRestoredLatestChoice(ext);
        }
        if (associatedCount() == 0) {
            removeCompressVerbs();
            deleteKeyTree(CLASSES + PROG_ID);
            if (info.exe != null) deleteKeyTree(APPLICATIONS + info.exeName);
            deleteValue(REGISTERED_APPS, APP_NAME);
            deleteKeyTree(COMPANY_KEY + "\\ZLLCY ZIP");
            deleteKeyTree(COMPANY_KEY);
            try {
                Files.deleteIfExists(backupPath());
            } catch (IOException ignored) {
            }
        }
        notifyShell();
        return done;
    }

    /** 在 ProgId 下写入资源管理器右键菜单项。 */
    private static void writeShellVerbs(LauncherInfo info) {
        String shell = CLASSES + PROG_ID + "\\shell";
        Set<String> keep = new LinkedHashSet<>();
        keep.add("open");
        for (ShellVerb verb : SHELL_VERBS) keep.add(verb.key());
        // 清理旧版本注册过、当前不再提供的菜单项
        if (keyExists(shell)) {
            try {
                for (String child : Advapi32Util.registryGetKeys(WinReg.HKEY_CURRENT_USER, shell)) {
                    if (!keep.contains(child)) deleteKeyTree(shell + "\\" + child);
                }
            } catch (Exception ignored) {
            }
        }
        String placeholder = "\"%1\"";
        String icon = quoted(info.iconLocation) + ",0";
        for (ShellVerb verb : SHELL_VERBS) {
            String key = shell + "\\" + verb.key();
            setDefault(key, verb.label());
            setValue(key, "Icon", icon);
            setDefault(key + "\\command", verbCommand(info, verb.flag(), placeholder));
        }
    }

    /** 在任意文件/文件夹（Directory）右键菜单下写入压缩操作。 */
    private static void writeCompressVerbs(LauncherInfo info) {
        String placeholder = "\"%1\"";
        String icon = quoted(info.iconLocation) + ",0";
        Set<String> keep = new LinkedHashSet<>();
        for (CompressVerb verb : COMPRESS_VERBS) keep.add(verb.key());
        for (String shell : COMPRESS_SHELLS) {
            // 清理旧版本注册过、当前不再提供的菜单项（如“压缩为 7Z”）
            if (keyExists(shell)) {
                try {
                    for (String child : Advapi32Util.registryGetKeys(WinReg.HKEY_CURRENT_USER, shell)) {
                        if (child.startsWith("ZLLCY.Zip.") && !keep.contains(child)) {
                            deleteKeyTree(shell + "\\" + child);
                        }
                    }
                } catch (Exception ignored) {
                }
            }
            for (CompressVerb verb : COMPRESS_VERBS) {
                String key = shell + "\\" + verb.key();
                setDefault(key, verb.label());
                setValue(key, "Icon", icon);
                setDefault(key + "\\command", verbCommand(info, verb.flag(), placeholder));
            }
        }
    }

    private static void removeCompressVerbs() {
        for (String shell : COMPRESS_SHELLS) {
            deleteKeyTree(shell + "\\ZLLCY.Zip.Compress7z");
            for (CompressVerb verb : COMPRESS_VERBS) {
                deleteKeyTree(shell + "\\" + verb.key());
            }
        }
    }

    private static String verbCommand(LauncherInfo info, String flag, String placeholder) {
        return info.command.contains(placeholder)
                ? info.command.replace(placeholder, flag + " " + placeholder)
                : info.command + " " + flag;
    }

    private static List<String> normalizeExtensions(Collection<String> extensions) {
        Set<String> result = new LinkedHashSet<>();
        if (extensions != null) {
            for (String ext : extensions) {
                if (ext == null) continue;
                String e = ext.trim().toLowerCase(Locale.ROOT);
                if (e.startsWith(".")) e = e.substring(1);
                if (EXTENSIONS.contains(e)) result.add(e);
            }
        }
        List<String> ordered = new ArrayList<>();
        for (String ext : EXTENSIONS) {
            if (result.contains(ext)) ordered.add(ext);
        }
        return ordered;
    }

    /** 当前将要写入注册表（或已写入）的启动命令，主要用于诊断与显示。 */
    public static String launchCommand() {
        return resolveLauncher().command;
    }

    // ================================================================ 启动命令解析

    private record LauncherInfo(String command, String iconLocation, Path exe, String exeName) {
    }

    private static LauncherInfo resolveLauncher() {
        Path exe = findPackagedExe();
        if (exe != null) {
            String q = quoted(exe.toAbsolutePath().toString());
            return new LauncherInfo(q + " \"%1\"", q, exe, exe.getFileName().toString());
        }
        Path javaw = javaw();
        Path jar = codeSourceJar();
        if (jar != null) {
            String cmd = quoted(javaw.toString()) + " -jar " + quoted(jar.toAbsolutePath().toString()) + " \"%1\"";
            return new LauncherInfo(cmd, quoted(javaw.toString()), null, null);
        }
        String cp = System.getProperty("java.class.path", "");
        String cmd = quoted(javaw.toString()) + " -cp " + quoted(cp) + " com.zllcy.zip.Launcher \"%1\"";
        return new LauncherInfo(cmd, quoted(javaw.toString()), null, null);
    }

    private static Path findPackagedExe() {
        String appPath = System.getProperty("jpackage.app-path");
        if (appPath != null && !appPath.isBlank()) {
            Path p = Path.of(appPath);
            if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe")) {
                return p;
            }
        }
        Path jar = codeSourceJar();
        if (jar != null) {
            Path appDir = jar.getParent();
            if (appDir != null && appDir.getFileName() != null
                    && appDir.getFileName().toString().equalsIgnoreCase("app")) {
                Path root = appDir.getParent();
                if (root != null && Files.isDirectory(root)) {
                    try (var stream = Files.list(root)) {
                        List<Path> exes = new ArrayList<>();
                        stream.filter(f -> Files.isRegularFile(f)
                                && f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".exe"))
                                .forEach(exes::add);
                        for (Path e : exes) {
                            if (e.getFileName().toString().toLowerCase(Locale.ROOT).contains("zllcy")) return e;
                        }
                        if (!exes.isEmpty()) return exes.get(0);
                    } catch (IOException ignored) {
                    }
                }
            }
        }
        return null;
    }

    private static Path codeSourceJar() {
        try {
            URL loc = FileAssociations.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc == null) return null;
            Path p = Path.of(loc.toURI());
            if (Files.isRegularFile(p) && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                return p;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static Path javaw() {
        Path home = Path.of(System.getProperty("java.home", "."));
        Path javaw = home.resolve("bin").resolve("javaw.exe");
        if (Files.isRegularFile(javaw)) return javaw;
        Path java = home.resolve("bin").resolve("java.exe");
        return Files.isRegularFile(java) ? java : javaw;
    }

    private static String quoted(String s) {
        return "\"" + s.replace("\"", "") + "\"";
    }

    // ================================================================ 注册表读写

    private static void notifyShell() {
        try {
            // SHCNE_ASSOCCHANGED = 0x08000000
            Shell32Ext.INSTANCE.SHChangeNotify(0x08000000, 0, null, null);
        } catch (Throwable ignored) {
        }
    }

    private static Path backupPath() {
        return PasswordStore.defaultConfigDir().resolve(BACKUP_FILE);
    }

    private static Properties loadBackup() {
        Properties p = new Properties();
        Path f = backupPath();
        if (Files.isRegularFile(f)) {
            try (InputStream in = Files.newInputStream(f)) {
                p.load(in);
            } catch (Exception ignored) {
            }
        }
        return p;
    }

    private static void saveBackup(Properties p) {
        Path f = backupPath();
        try {
            Files.createDirectories(f.getParent());
            try (OutputStream out = Files.newOutputStream(f)) {
                p.store(out, "Previous file associations before ZLLCY ZIP registration");
            }
        } catch (Exception ignored) {
        }
    }

    /** 打开（不存在则创建）HKCU 下的子键。 */
    private static WinReg.HKEY createKey(String subKey) {
        WinReg.HKEYByReference hk = new WinReg.HKEYByReference();
        IntByReference disp = new IntByReference();
        int rc = Advapi32.INSTANCE.RegCreateKeyEx(WinReg.HKEY_CURRENT_USER, subKey, 0, null, 0,
                WinNT.KEY_READ | WinNT.KEY_WRITE, null, hk, disp);
        if (rc != 0) throw new IllegalStateException("RegCreateKeyEx(" + subKey + ")=" + rc);
        return hk.getValue();
    }

    /** 设置字符串值；name 为 null 或空串时写默认值。 */
    private static void setValue(String subKey, String name, String value) {
        WinReg.HKEY key = createKey(subKey);
        try {
            String valueName = (name == null || name.isEmpty()) ? null : name;
            byte[] data = (value + "\0").getBytes(StandardCharsets.UTF_16LE);
            int rc = Advapi32.INSTANCE.RegSetValueEx(key, valueName, 0, WinNT.REG_SZ, data, data.length);
            if (rc != 0) throw new IllegalStateException("RegSetValueEx(" + subKey + ")=" + rc);
        } finally {
            Advapi32.INSTANCE.RegCloseKey(key);
        }
    }

    private static void setDefault(String subKey, String value) {
        setValue(subKey, null, value);
    }

    private static String queryDefault(String subKey) {
        return queryValue(WinReg.HKEY_CURRENT_USER, subKey, null);
    }

    private static String queryValue(WinReg.HKEY root, String subKey, String valueName) {
        WinReg.HKEYByReference hk = new WinReg.HKEYByReference();
        int rc = Advapi32.INSTANCE.RegOpenKeyEx(root, subKey, 0, WinNT.KEY_READ, hk);
        if (rc != 0) return null;
        try {
            String name = (valueName == null || valueName.isEmpty()) ? null : valueName;
            IntByReference type = new IntByReference();
            IntByReference size = new IntByReference();
            rc = Advapi32.INSTANCE.RegQueryValueEx(hk.getValue(), name, 0, type, (byte[]) null, size);
            if (rc != 0 || size.getValue() <= 0) return null;
            byte[] buf = new byte[size.getValue()];
            IntByReference actual = new IntByReference(buf.length);
            rc = Advapi32.INSTANCE.RegQueryValueEx(hk.getValue(), name, 0, type, buf, actual);
            if (rc != 0) return null;
            int len = Math.min(buf.length, actual.getValue());
            while (len >= 2 && buf[len - 1] == 0 && buf[len - 2] == 0) len -= 2;
            return new String(buf, 0, len, StandardCharsets.UTF_16LE);
        } finally {
            Advapi32.INSTANCE.RegCloseKey(hk.getValue());
        }
    }

    // ================================================================ 默认打开方式（UserChoiceLatest）

    /** 写入指向指定 ProgId 的 UserChoiceLatest（含与 ProgId 子键时间戳绑定的哈希）。 */
    private static void writeLatestChoice(String ext, String progId) {
        String root = FILE_EXTS + "." + ext + "\\UserChoiceLatest";
        deleteKeyTree(root);
        setValue(root + "\\ProgId", "ProgId", progId);
        refreshLatestHash(ext, progId);
        String stored = queryValue(WinReg.HKEY_CURRENT_USER, root, "Hash");
        if (stored == null || stored.isEmpty()) {
            throw new IllegalStateException("写入默认打开方式失败");
        }
    }

    /** 恢复备份的 UserChoiceLatest 后，按新键时间戳重算哈希，使原默认程序重新生效。 */
    private static void refreshRestoredLatestChoice(String ext) {
        String root = FILE_EXTS + "." + ext + "\\UserChoiceLatest";
        String progId = queryValue(WinReg.HKEY_CURRENT_USER, root + "\\ProgId", "ProgId");
        String hash = queryValue(WinReg.HKEY_CURRENT_USER, root, "Hash");
        if (progId == null || progId.isEmpty() || hash == null || hash.isEmpty()) return;
        try {
            refreshLatestHash(ext, progId);
        } catch (RuntimeException ignored) {
        }
    }

    private static void refreshLatestHash(String ext, String progId) {
        String root = FILE_EXTS + "." + ext + "\\UserChoiceLatest";
        String progKey = root + "\\ProgId";
        long ticks = keyLastWriteTicks(WinReg.HKEY_CURRENT_USER, progKey);
        String sid = currentUserSid();
        String machine = machineId();
        String timestamp = UserChoiceHash.timestampHex(ticks);
        String canonical = UserChoiceHash.canonicalInput("." + ext, progId, sid, machine, timestamp);
        String hash = UserChoiceHash.computeHash(canonical);
        setValue(root, "Hash", hash);
    }

    private static long keyLastWriteTicks(WinReg.HKEY root, String subKey) {
        WinReg.HKEYByReference hk = new WinReg.HKEYByReference();
        int rc = Advapi32.INSTANCE.RegOpenKeyEx(root, subKey, 0, WinNT.KEY_READ, hk);
        if (rc != 0) throw new IllegalStateException("打开注册表键失败：" + subKey);
        try {
            WinBase.FILETIME ft = new WinBase.FILETIME();
            rc = Advapi32.INSTANCE.RegQueryInfoKey(hk.getValue(), null, null, null,
                    null, null, null, null, null, null, null, ft);
            if (rc != 0) throw new IllegalStateException("读取注册表键时间失败：" + subKey);
            return (Integer.toUnsignedLong(ft.dwHighDateTime) << 32)
                    | Integer.toUnsignedLong(ft.dwLowDateTime);
        } finally {
            Advapi32.INSTANCE.RegCloseKey(hk.getValue());
        }
    }

    private static String currentUserSid() {
        WinNT.HANDLEByReference token = new WinNT.HANDLEByReference();
        if (!Advapi32.INSTANCE.OpenProcessToken(Kernel32.INSTANCE.GetCurrentProcess(),
                WinNT.TOKEN_QUERY, token)) {
            throw new IllegalStateException("无法打开当前用户令牌");
        }
        try {
            String sid = Advapi32Util.getTokenAccount(token.getValue()).sidString;
            if (sid == null || sid.isEmpty()) throw new IllegalStateException("无法读取当前用户 SID");
            return sid;
        } finally {
            Kernel32.INSTANCE.CloseHandle(token.getValue());
        }
    }

    private static String machineId() {
        int keyWow6464 = 0x0100;
        String value = queryValue(WinReg.HKEY_LOCAL_MACHINE,
                "SOFTWARE\\Microsoft\\SQMClient", "MachineID");
        if (value == null || value.isEmpty()) {
            // 某些系统 32 位视图下也注册了 MachineID，换 64 位视图重试
            WinReg.HKEYByReference hk = new WinReg.HKEYByReference();
            int rc = Advapi32.INSTANCE.RegOpenKeyEx(WinReg.HKEY_LOCAL_MACHINE,
                    "SOFTWARE\\Microsoft\\SQMClient", 0, WinNT.KEY_READ | keyWow6464, hk);
            if (rc != 0) throw new IllegalStateException("无法读取 Windows MachineID");
            try {
                IntByReference type = new IntByReference();
                IntByReference size = new IntByReference();
                rc = Advapi32.INSTANCE.RegQueryValueEx(hk.getValue(), "MachineID", 0, type, (byte[]) null, size);
                if (rc != 0 || size.getValue() <= 0) throw new IllegalStateException("无法读取 Windows MachineID");
                byte[] buf = new byte[size.getValue()];
                IntByReference actual = new IntByReference(buf.length);
                rc = Advapi32.INSTANCE.RegQueryValueEx(hk.getValue(), "MachineID", 0, type, buf, actual);
                if (rc != 0) throw new IllegalStateException("无法读取 Windows MachineID");
                int len = Math.min(buf.length, actual.getValue());
                while (len >= 2 && buf[len - 1] == 0 && buf[len - 2] == 0) len -= 2;
                value = new String(buf, 0, len, StandardCharsets.UTF_16LE);
            } finally {
                Advapi32.INSTANCE.RegCloseKey(hk.getValue());
            }
        }
        String trimmed = UserChoiceHash.stripOuterBraces(value);
        if (trimmed.isEmpty()) throw new IllegalStateException("Windows MachineID 为空");
        return trimmed;
    }

    private static void deleteValue(String subKey, String name) {
        WinReg.HKEYByReference hk = new WinReg.HKEYByReference();
        int rc = Advapi32.INSTANCE.RegOpenKeyEx(WinReg.HKEY_CURRENT_USER, subKey, 0,
                WinNT.KEY_READ | WinNT.KEY_WRITE, hk);
        if (rc != 0) return;
        try {
            String valueName = (name == null || name.isEmpty()) ? null : name;
            Advapi32.INSTANCE.RegDeleteValue(hk.getValue(), valueName);
        } finally {
            Advapi32.INSTANCE.RegCloseKey(hk.getValue());
        }
    }

    private static void deleteKeyTree(String subKey) {
        String[] children;
        try {
            children = Advapi32Util.registryGetKeys(WinReg.HKEY_CURRENT_USER, subKey);
        } catch (Exception e) {
            children = new String[0];
        }
        for (String child : children) {
            deleteKeyTree(subKey + "\\" + child);
        }
        try {
            Advapi32Util.registryDeleteKey(WinReg.HKEY_CURRENT_USER, subKey);
        } catch (Exception ignored) {
            // 原本不存在或系统保护导致无法删除
        }
    }

    // ================================================================ 键树备份/恢复（UserChoice / UserChoiceLatest）

    private record RegValue(String name, int type, byte[] data) {
    }

    private record RegNode(String relPath, List<RegValue> values) {
    }

    private static boolean snapshotIfAbsent(Properties backup, String tag, String ext, String subKey) {
        String countKey = "bak." + tag + "." + ext + ".nodes";
        if (backup.containsKey(countKey)) return false;
        List<RegNode> nodes = readTree(subKey, "", 0);
        backup.setProperty(countKey, String.valueOf(nodes.size()));
        for (int i = 0; i < nodes.size(); i++) {
            RegNode node = nodes.get(i);
            String p = "bak." + tag + "." + ext + ".n" + i + ".";
            backup.setProperty(p + "path", node.relPath);
            backup.setProperty(p + "vcount", String.valueOf(node.values.size()));
            for (int j = 0; j < node.values.size(); j++) {
                RegValue v = node.values.get(j);
                String vp = p + "v" + j + ".";
                backup.setProperty(vp + "name", v.name);
                backup.setProperty(vp + "type", String.valueOf(v.type));
                backup.setProperty(vp + "data", Base64.getEncoder().encodeToString(v.data));
            }
        }
        return true;
    }

    private static void restoreTree(String tag, String ext, String subKey, Properties backup) {
        String countKey = "bak." + tag + "." + ext + ".nodes";
        String countStr = backup.getProperty(countKey);
        if (countStr == null) return;
        int nodeCount;
        try {
            nodeCount = Integer.parseInt(countStr);
        } catch (NumberFormatException e) {
            return;
        }
        if (nodeCount == 0) return;
        try {
            deleteKeyTree(subKey);
            for (int i = 0; i < nodeCount; i++) {
                String p = "bak." + tag + "." + ext + ".n" + i + ".";
                String relPath = backup.getProperty(p + "path", "");
                WinReg.HKEY key = createKey(relPath.isEmpty() ? subKey : subKey + relPath);
                try {
                    int vcount = Integer.parseInt(backup.getProperty(p + "vcount", "0"));
                    for (int j = 0; j < vcount; j++) {
                        String vp = p + "v" + j + ".";
                        String name = backup.getProperty(vp + "name", "");
                        int type = Integer.parseInt(backup.getProperty(vp + "type", "1"));
                        byte[] data = Base64.getDecoder().decode(backup.getProperty(vp + "data", ""));
                        Advapi32.INSTANCE.RegSetValueEx(key, name.isEmpty() ? null : name, 0, type, data, data.length);
                    }
                } finally {
                    Advapi32.INSTANCE.RegCloseKey(key);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static List<RegNode> readTree(String subKey, String relPath, int depth) {
        List<RegNode> nodes = new ArrayList<>();
        List<RegValue> values = readValues(subKey);
        if (values.isEmpty() && queryDefault(subKey) == null && !keyExists(subKey)) {
            return nodes;
        }
        nodes.add(new RegNode(relPath, values));
        if (depth >= 4) return nodes;
        try {
            String[] children = Advapi32Util.registryGetKeys(WinReg.HKEY_CURRENT_USER, subKey);
            for (String child : children) {
                nodes.addAll(readTree(subKey + "\\" + child, relPath + "\\" + child, depth + 1));
            }
        } catch (Exception ignored) {
        }
        return nodes;
    }

    private static boolean keyExists(String subKey) {
        WinReg.HKEYByReference hk = new WinReg.HKEYByReference();
        int rc = Advapi32.INSTANCE.RegOpenKeyEx(WinReg.HKEY_CURRENT_USER, subKey, 0, WinNT.KEY_READ, hk);
        if (rc != 0) return false;
        Advapi32.INSTANCE.RegCloseKey(hk.getValue());
        return true;
    }

    private static List<RegValue> readValues(String subKey) {
        List<RegValue> list = new ArrayList<>();
        WinReg.HKEYByReference hk = new WinReg.HKEYByReference();
        if (Advapi32.INSTANCE.RegOpenKeyEx(WinReg.HKEY_CURRENT_USER, subKey, 0, WinNT.KEY_READ, hk) != 0) {
            return list;
        }
        try {
            for (int i = 0; i < 64; i++) {
                char[] nameBuf = new char[512];
                IntByReference nameLen = new IntByReference(nameBuf.length);
                IntByReference type = new IntByReference();
                byte[] dataBuf = new byte[8192];
                IntByReference dataLen = new IntByReference(dataBuf.length);
                int rc = Advapi32.INSTANCE.RegEnumValue(hk.getValue(), i, nameBuf, nameLen,
                        null, type, dataBuf, dataLen);
                if (rc == 259) break; // ERROR_NO_MORE_ITEMS
                if (rc != 0) continue;
                String name = new String(nameBuf, 0, Math.max(0, nameLen.getValue()));
                byte[] data = Arrays.copyOf(dataBuf, Math.max(0, dataLen.getValue()));
                list.add(new RegValue(name, type.getValue(), data));
            }
        } finally {
            Advapi32.INSTANCE.RegCloseKey(hk.getValue());
        }
        return list;
    }
}
