package com.zllcy.zip.ui;

import com.zllcy.zip.core.ArchiveEntry;
import com.zllcy.zip.core.ArchiveListing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 把扁平的压缩包条目列表整理成可按目录浏览的树。 */
public final class ArchiveTree {
    private final Map<String, List<FileItem>> children = new LinkedHashMap<>();

    private ArchiveTree() {
    }

    public static ArchiveTree build(ArchiveListing listing) {
        ArchiveTree tree = new ArchiveTree();
        Map<String, LinkedHashMap<String, FileItem>> temp = new LinkedHashMap<>();
        for (ArchiveEntry e : listing.entries()) {
            String rel = e.path();
            if (rel.isEmpty()) continue;
            if (e.directory()) {
                ensureDir(temp, rel);
                String parent = parentOf(rel);
                LinkedHashMap<String, FileItem> map = temp.computeIfAbsent(parent, k -> new LinkedHashMap<>());
                String name = nameOf(rel);
                FileItem existing = map.get(name);
                long modified = e.modified() > 0 ? e.modified() : existing == null ? 0 : existing.modified();
                map.put(name, FileItem.dir(name, rel, modified, existing != null && existing.isSynthetic()));
            } else {
                String parent = parentOf(rel);
                if (!parent.isEmpty()) {
                    ensureDir(temp, parent.isEmpty() ? "" : parent.substring(0, parent.length() - 1));
                }
                LinkedHashMap<String, FileItem> map = temp.computeIfAbsent(parent, k -> new LinkedHashMap<>());
                String name = nameOf(rel);
                FileItem item = FileItem.archiveFile(name, rel, Math.max(0, e.size()), e.packedSize(),
                        e.modified(), e, listing.format(), false);
                map.put(name, item);
            }
        }
        // 聚合目录大小
        long[] totals = aggregate(temp, "");
        // 排序并输出
        for (Map.Entry<String, LinkedHashMap<String, FileItem>> en : temp.entrySet()) {
            List<FileItem> list = new ArrayList<>(en.getValue().values());
            list.sort(ITEM_ORDER);
            tree.children.put(en.getKey(), List.copyOf(list));
        }
        return tree;
    }

    private static final Comparator<FileItem> ITEM_ORDER = (a, b) -> {
        if (a.isDirectory() != b.isDirectory()) return a.isDirectory() ? -1 : 1;
        return String.CASE_INSENSITIVE_ORDER.compare(a.name(), b.name());
    };

    /** @return {size, packed} */
    private static long[] aggregate(Map<String, LinkedHashMap<String, FileItem>> temp, String dirPrefix) {
        LinkedHashMap<String, FileItem> map = temp.get(dirPrefix);
        if (map == null) return new long[]{0, 0};
        long totalSize = 0;
        long totalPacked = 0;
        for (Map.Entry<String, FileItem> en : map.entrySet()) {
            FileItem item = en.getValue();
            if (item.isDirectory()) {
                String childPrefix = dirPrefix + item.name() + "/";
                // 对于以 "/" 结尾的父路径，map key 的子目录 key 形如 dirPrefix + name + "/"
                long[] child = aggregate(temp, item.path().endsWith("/") ? item.path() : item.path() + "/");
                if (item.isSynthetic() && item.modified() == 0) {
                    long maxMod = maxModified(temp, item.path().endsWith("/") ? item.path() : item.path() + "/");
                    if (maxMod > 0) {
                        item = new FileItem(item.name(), item.path(), true, child[0], child[1], maxMod,
                                item.kind(), false, false, null, true);
                        en.setValue(item);
                    }
                }
                if (child[0] > 0 || child[1] > 0 || item.size() == 0) {
                    FileItem updated = new FileItem(item.name(), item.path(), true, child[0], child[1],
                            item.modified(), item.kind(), false, false, null, item.isSynthetic());
                    en.setValue(updated);
                }
                totalSize += child[0];
                totalPacked += child[1];
            } else {
                if (item.size() > 0) totalSize += item.size();
                if (item.packedSize() > 0) totalPacked += item.packedSize();
            }
        }
        return new long[]{totalSize, totalPacked};
    }

    private static long maxModified(Map<String, LinkedHashMap<String, FileItem>> temp, String dirPrefix) {
        LinkedHashMap<String, FileItem> map = temp.get(dirPrefix);
        if (map == null) return 0;
        long max = 0;
        for (FileItem item : map.values()) {
            if (item.modified() > max) max = item.modified();
        }
        return max;
    }

    private static void ensureDir(Map<String, LinkedHashMap<String, FileItem>> temp, String dirRelNoTrailingSlash) {
        String rel = trimSlashes(dirRelNoTrailingSlash);
        if (rel.isEmpty()) return;
        String parent = parentOf(rel);
        if (!parent.isEmpty()) {
            ensureDir(temp, parent.substring(0, parent.length() - 1));
        }
        LinkedHashMap<String, FileItem> map = temp.computeIfAbsent(parent, k -> new LinkedHashMap<>());
        String name = nameOf(rel);
        map.computeIfAbsent(name, k -> FileItem.dir(name, rel, 0, true));
    }

    private static String trimSlashes(String s) {
        int start = 0;
        int end = s.length();
        while (start < end && s.charAt(start) == '/') start++;
        while (end > start && s.charAt(end - 1) == '/') end--;
        return s.substring(start, end);
    }

    /** 返回父目录前缀（带结尾 "/"，根目录为 ""）。 */
    private static String parentOf(String rel) {
        int idx = rel.lastIndexOf('/');
        return idx < 0 ? "" : rel.substring(0, idx + 1);
    }

    private static String nameOf(String rel) {
        int idx = rel.lastIndexOf('/');
        return idx < 0 ? rel : rel.substring(idx + 1);
    }

    /** @param innerPath "" 或 "docs" 或 "docs/sub" */
    public List<FileItem> children(String innerPath) {
        String key = innerPath == null ? "" : trimSlashes(innerPath);
        if (!key.isEmpty()) key = key + "/";
        return children.getOrDefault(key, List.of());
    }

    public boolean hasDirectory(String innerPath) {
        String key = innerPath == null ? "" : trimSlashes(innerPath);
        if (key.isEmpty()) return true;
        return children.containsKey(key + "/");
    }
}
