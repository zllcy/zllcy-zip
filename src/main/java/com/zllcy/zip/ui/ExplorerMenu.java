package com.zllcy.zip.ui;

import com.sun.jna.platform.win32.Advapi32Util;
import com.sun.jna.platform.win32.WinReg;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static com.zllcy.zip.ui.FileAssociations.*;

/** 当前用户的经典资源管理器菜单，独立于默认打开方式。 */
public final class ExplorerMenu {
    private ExplorerMenu() {}

    private static String shell(String ext) {
        return CLASSES + "SystemFileAssociations\\." + ext + "\\shell\\ZLLCY.Zip.";
    }

    public static Set<String> selectedExtensions() {
        Set<String> selected = new LinkedHashSet<>();
        if (!isSupported()) return selected;
        if (keyExists(CLASSES + PROG_ID + "\\shell\\01extractfiles")) {
            selected.addAll(associatedExtensions());
        }
        for (String ext : extensions()) {
            if (keyExists(shell(ext) + "extract-files\\command")) selected.add(ext);
        }
        return selected;
    }

    public static boolean compressionEnabled() {
        return isSupported() && keyExists(COMPRESS_SHELLS.getFirst() + "\\ZLLCY.Zip.CompressZip\\command");
    }

    public static void configure(Set<String> selected, boolean compress) {
        if (!isSupported()) throw new IllegalStateException("仅支持 Windows");
        LauncherInfo info = resolveLauncher();
        for (String ext : extensions()) {
            boolean enable = selected.contains(ext);
            for (ShellVerb verb : SHELL_VERBS) {
                String key = shell(ext) + verb.flag().substring(2);
                if (enable) {
                    setDefault(key, verb.label());
                    setValue(key, "Icon", quoted(info.iconLocation()) + ",0");
                    setDefault(key + "\\command", verbCommand(info, verb.flag(), "\"%1\""));
                } else {
                    remove(key);
                }
            }
        }
        if (compress) writeCompressVerbs(info);
        else removeCompressVerbs();
        for (ShellVerb verb : SHELL_VERBS) {
            remove(CLASSES + PROG_ID + "\\shell\\" + verb.key());
        }
        notifyShell();
    }

    private static void remove(String key) {
        if (!keyExists(key)) return;
        deleteKeyTree(key);
        if (keyExists(key)) throw new IllegalStateException("无法移除菜单项 " + key);
    }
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

    /** 在任意文件/文件夹（Directory）右键菜单下写入压缩操作。 */
    private static void writeCompressVerbs(LauncherInfo info) {
        String placeholder = "\"%1\"";
        String icon = quoted(info.iconLocation()) + ",0";
        Set<String> keep = new LinkedHashSet<>();
        for (CompressVerb verb : COMPRESS_VERBS) keep.add(verb.key());
        for (String shell : COMPRESS_SHELLS) {
            // 清理旧版本注册过、当前不再提供的菜单项（如“压缩为 7Z”）
            if (keyExists(shell)) {
                try {
                    for (String child : Advapi32Util.registryGetKeys(WinReg.HKEY_CURRENT_USER, shell)) {
                        if (child.startsWith("ZLLCY.Zip.") && !keep.contains(child)) {
                            remove(shell + "\\" + child);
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
            remove(shell + "\\ZLLCY.Zip.Compress7z");
            for (CompressVerb verb : COMPRESS_VERBS) {
                remove(shell + "\\" + verb.key());
            }
        }
    }

    private static String verbCommand(LauncherInfo info, String flag, String placeholder) {
        return info.command().contains(placeholder)
                ? info.command().replace(placeholder, flag + " " + placeholder)
                : info.command() + " " + flag;
    }

}
