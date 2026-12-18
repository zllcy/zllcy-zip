package com.zllcy.zip.ui;

import com.zllcy.zip.core.ArchiveException;
import com.zllcy.zip.core.ArchiveListing;
import com.zllcy.zip.core.ArchiveService;
import com.zllcy.zip.core.OperationCancelledException;
import com.zllcy.zip.password.PasswordEntry;
import com.zllcy.zip.password.PasswordStore;
import com.zllcy.zip.settings.AppSettings;
import com.zllcy.zip.ui.dialogs.PasswordPromptDialog;
import javafx.stage.Window;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 密码解析流程：先尝试已有密码（提示/会话），再自动尝试密码库中保存的常用密码（最近使用优先），
 * 最后才在界面线程弹窗让用户输入。所有方法都在后台线程中调用（内部会同步等待界面弹窗）。
 */
public final class PasswordFlow {
    public record OpenedArchive(ArchiveListing listing, char[] password) {
    }

    private PasswordFlow() {
    }

    public static void clear(char[] password) {
        if (password != null) java.util.Arrays.fill(password, '\0');
    }

    /**
     * 打开压缩包并列出内容；如果文件头已加密（无法无密码列出），自动走密码解析流程。
     * 返回的 password 仅在使用了密码打开时非空。
     */
    public static OpenedArchive openArchive(Window owner, Path archive, char[] hint, AppSettings settings,
                                            PasswordStore store, Consumer<String> notifier) throws ArchiveException {
        try {
            ArchiveListing listing = ArchiveService.list(archive);
            return new OpenedArchive(listing, null);
        } catch (ArchiveException e) {
            if (e.getKind() != ArchiveException.Kind.PASSWORD_REQUIRED) throw e;
        }
        // 文件头已加密
        String fileName = archive.getFileName() == null ? archive.toString() : archive.getFileName().toString();
        Set<String> tried = new HashSet<>();
        if (hint != null && hint.length > 0) {
            String hs = new String(hint);
            tried.add(hs);
            try {
                ArchiveListing l = ArchiveService.list(archive, hint);
                recordUsage(hs, fileName, settings, store, false, notifier);
                return new OpenedArchive(l, hint);
            } catch (ArchiveException e) {
                if (e.getKind() != ArchiveException.Kind.WRONG_PASSWORD && e.getKind() != ArchiveException.Kind.PASSWORD_REQUIRED) {
                    throw e;
                }
            }
        }
        int autoTried = 0;
        if (settings.isAutoTryPasswords()) {
            for (PasswordEntry cand : store.autoTryCandidates()) {
                String cs = cand.getPassword();
                if (cs.isEmpty() || !tried.add(cs)) continue;
                char[] cp = cs.toCharArray();
                try {
                    ArchiveListing l = ArchiveService.list(archive, cp);
                    store.touch(cand.getId());
                    notifier.accept("已使用保存的密码「" + cand.getLabel() + "」");
                    return new OpenedArchive(l, cp);
                } catch (ArchiveException e) {
                    if (e.getKind() != ArchiveException.Kind.WRONG_PASSWORD && e.getKind() != ArchiveException.Kind.PASSWORD_REQUIRED) {
                        throw e;
                    }
                }
            }
        }
        boolean firstPrompt = true;
        String error = autoTried > 0 ? "已自动尝试 " + autoTried + " 个已保存的常用密码，均不正确，请手动输入密码。" : null;
        while (true) {
            final String msg = error;
            final int at = firstPrompt ? autoTried : 0;
            Optional<PasswordPromptDialog.Result> res = PasswordPromptDialog.show(owner, fileName, msg, at,
                    settings.isAutoSavePasswords());
            firstPrompt = false;
            if (res.isEmpty()) throw new OperationCancelledException();
            char[] pwd = res.get().password();
            if (pwd.length == 0) continue;
            try {
                ArchiveListing l = ArchiveService.list(archive, pwd);
                String ps = new String(pwd);
                if (res.get().remember()) {
                    PasswordEntry saved = store.rememberAfterSuccess(ps, fileName);
                    notifier.accept("已记住密码，标签：「" + saved.getLabel() + "」");
                }
                return new OpenedArchive(l, pwd);
            } catch (ArchiveException e) {
                if (e.getKind() != ArchiveException.Kind.WRONG_PASSWORD && e.getKind() != ArchiveException.Kind.PASSWORD_REQUIRED) {
                    throw e;
                }
                error = "密码不正确，请重试。";
            }
        }
    }

    /**
     * 确保拿到解压/测试所需的密码。若压缩包没有加密条目则返回 null。
     * 在返回前密码已经过验证。
     *
     * @param hint          已知密码（会话或解压对话框输入），可为 null
     * @param allowAutoSave 使用 hint 验证成功后，是否允许在设置开启时自动保存到密码库
     * @param excluded      已尝试过且已确认不可用（或导致解压失败）的密码集合，可为 null
     * @param initialError  首次弹窗时显示的错误信息，可为 null
     */
    public static char[] ensureDataPassword(Window owner, ArchiveListing listing, char[] hint, AppSettings settings,
                                            PasswordStore store, boolean allowAutoSave, Set<String> excluded,
                                            String initialError, Consumer<String> notifier) throws ArchiveException {
        boolean needsPassword = listing.hasEncryptedEntries() || listing.openedWithPassword();
        if (!needsPassword) return null;
        Path archive = listing.archive();
        String fileName = archive.getFileName() == null ? archive.toString() : archive.getFileName().toString();
        Set<String> tried = excluded == null ? new HashSet<>() : excluded;

        if (hint != null && hint.length > 0) {
            String hs = new String(hint);
            if (!tried.contains(hs)) {
                if (ArchiveService.verifyPassword(archive, hint, listing)) {
                    recordUsage(hs, fileName, settings, store, allowAutoSave, notifier);
                    return hint;
                }
                tried.add(hs);
            }
        }
        int autoTried = 0;
        if (settings.isAutoTryPasswords()) {
            for (PasswordEntry cand : store.autoTryCandidates()) {
                String cs = cand.getPassword();
                if (cs.isEmpty() || !tried.add(cs)) continue;
                char[] cp = cs.toCharArray();
                if (ArchiveService.verifyPassword(archive, cp, listing)) {
                    store.touch(cand.getId());
                    notifier.accept("已使用保存的密码「" + cand.getLabel() + "」");
                    return cp;
                }
                autoTried++;
            }
        }
        boolean firstPrompt = (initialError == null || initialError.isBlank());
        String error = firstPrompt
                ? (autoTried > 0 ? "已自动尝试 " + autoTried + " 个已保存的常用密码，均不正确，请手动输入密码。" : null)
                : initialError;
        while (true) {
            final String msg = error;
            final int at = firstPrompt ? autoTried : 0;
            Optional<PasswordPromptDialog.Result> res = PasswordPromptDialog.show(owner, fileName, msg, at,
                    settings.isAutoSavePasswords());
            firstPrompt = false;
            if (res.isEmpty()) throw new OperationCancelledException();
            char[] pwd = res.get().password();
            if (pwd.length == 0) continue;
            String ps = new String(pwd);
            if (ArchiveService.verifyPassword(archive, pwd, listing)) {
                if (res.get().remember()) {
                    PasswordEntry saved = store.rememberAfterSuccess(ps, fileName);
                    notifier.accept("已记住密码，标签：「" + saved.getLabel() + "」");
                } else {
                    PasswordEntry existing = store.findByPassword(ps);
                    if (existing != null) store.touch(existing.getId());
                }
                return pwd;
            }
            tried.add(ps);
            error = "密码不正确，请重试。";
        }
    }

    private static void recordUsage(String password, String archiveFileName, AppSettings settings, PasswordStore store,
                                    boolean allowAutoSave, Consumer<String> notifier) {
        PasswordEntry existing = store.findByPassword(password);
        if (existing != null) {
            store.touch(existing.getId());
            return;
        }
        if (allowAutoSave && settings.isAutoSavePasswords()) {
            PasswordEntry saved = store.rememberAfterSuccess(password, archiveFileName);
            notifier.accept("已验证并保存密码，标签：「" + saved.getLabel() + "」");
        }
    }
}
