package com.zllcy.zip.core;

import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.CompressionMethod;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ArchiveServiceTest {

    @TempDir
    Path tmp;

    @Test
    void extractsNamelessLzmaStream() throws Exception {
        Path archive = tmp.resolve("sample.txt.lzma");
        byte[] data = "archive check".getBytes(StandardCharsets.UTF_8);
        try (var out = new org.tukaani.xz.LZMAOutputStream(Files.newOutputStream(archive),
                new org.tukaani.xz.LZMA2Options(1), -1L)) {
            out.write(data);
        }
        Path dest = tmp.resolve("out");
        var result = ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
        assertEquals(1, result.filesExtracted());
        assertArrayEquals(data, Files.readAllBytes(dest.resolve("sample.txt")));
    }

    @Test
    void extractsJarWithManifest() throws Exception {
        Path archive = tmp.resolve("demo.JAR");
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().putValue("Manifest-Version", "1.0");
        try (JarOutputStream jar = new JarOutputStream(Files.newOutputStream(archive), manifest)) {
            jar.putNextEntry(new JarEntry("assets/message.txt"));
            jar.write("hello".getBytes(StandardCharsets.UTF_8));
            jar.closeEntry();
        }
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.fromName("demo.JAR"));
        assertEquals("demo", ArchiveFormat.baseName(archive));
        Path dest = tmp.resolve("out");
        ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
        assertTrue(Files.exists(dest.resolve("META-INF/MANIFEST.MF")));
        assertEquals("hello", Files.readString(dest.resolve("assets/message.txt")));
    }

    private Path makeTree() throws IOException {
        Path root = tmp.resolve("src");
        Path docs = root.resolve("docs");
        Files.createDirectories(docs);
        Files.createDirectories(root.resolve("empty"));
        Files.writeString(root.resolve("readme.txt"), "hello world\n".repeat(200), StandardCharsets.UTF_8);
        Files.writeString(docs.resolve("笔记.txt"), "中文内容测试", StandardCharsets.UTF_8);
        byte[] random = new byte[200_000];
        new Random(42).nextBytes(random);
        Files.write(root.resolve("docs/data.bin"), random);
        return root;
    }

    private void assertExtracted(Path dest) throws IOException {
        assertEquals("hello world\n".repeat(200), Files.readString(dest.resolve("src/readme.txt"), StandardCharsets.UTF_8));
        assertEquals("中文内容测试", Files.readString(dest.resolve("src/docs/笔记.txt"), StandardCharsets.UTF_8));
        assertEquals(200_000, Files.size(dest.resolve("src/docs/data.bin")));
        assertTrue(Files.isDirectory(dest.resolve("src/empty")));
    }

    // ------------------------------------------------------------------ 7z

    @Test
    void sevenZipVolumesRoundTrip() throws Exception {
        Path archive = tmp.resolve("数学.7z");
        ArchiveService.compress(archive, ArchiveFormat.SEVEN_Z, new CompressionOptions(), List.of(makeTree()), null, null);
        byte[] data = Files.readAllBytes(archive);
        for (int i = 0; i < 3; i++) {
            Files.write(tmp.resolve("数学.7z.00" + (i + 1)),
                    java.util.Arrays.copyOfRange(data, i * data.length / 3, (i + 1) * data.length / 3));
        }
        Files.delete(archive);
        Path first = tmp.resolve("数学.7z.001");
        assertEquals("数学", ArchiveFormat.baseName(first.getFileName().toString()));
        assertEquals(data.length, ArchiveService.list(first).archiveSize());
        assertEquals(3, ArchiveService.extract(tmp.resolve("数学.7z.002"),
                new ExtractionOptions(tmp.resolve("split-out")), null, null, null).filesExtracted());
        Files.delete(tmp.resolve("数学.7z.002"));
        assertThrows(ArchiveException.class, () -> ArchiveService.list(first));
    }

    @Test
    void sevenZipPlainRoundTrip() throws Exception {
        Path src = makeTree();
        Path archive = tmp.resolve("plain.7z");
        CompressResult cr = ArchiveService.compress(archive, ArchiveFormat.SEVEN_Z,
                new CompressionOptions().level(CompressionLevel.FAST), List.of(src), null, null);
        assertTrue(Files.isRegularFile(archive));
        assertEquals(3, cr.files());
        ArchiveListing listing = ArchiveService.list(archive);
        assertEquals(ArchiveFormat.SEVEN_Z, listing.format());
        assertFalse(listing.hasEncryptedEntries());
        assertEquals(3, listing.fileCount());

        Path dest = tmp.resolve("out7z");
        ExtractResult er = ArchiveService.extract(archive, new ExtractionOptions(dest).overwriteMode(OverwriteMode.OVERWRITE),
                null, null, null);
        assertEquals(3, er.filesExtracted());
        assertExtracted(dest);

        TestResult tr = ArchiveService.test(archive, null, null, null);
        assertTrue(tr.ok(), String.valueOf(tr.errors()));
    }

    @Test
    void sevenZipDataEncrypted() throws Exception {
        Path src = makeTree();
        Path archive = tmp.resolve("enc.7z");
        char[] pwd = "s3cret-密码".toCharArray();
        ArchiveService.compress(archive, ArchiveFormat.SEVEN_Z,
                new CompressionOptions().level(CompressionLevel.FAST).password(pwd), List.of(src), null, null);

        // 未加密文件头：无密码可列出内容，但标记为已加密
        ArchiveListing listing = ArchiveService.list(archive);
        assertTrue(listing.hasEncryptedEntries());
        assertFalse(listing.openedWithPassword());
        assertFalse(ArchiveService.verifyPassword(archive, "wrong".toCharArray(), listing));
        assertTrue(ArchiveService.verifyPassword(archive, pwd, listing));

        Path dest = tmp.resolve("outEnc");
        ArchiveException noPwd = assertThrows(ArchiveException.class, () -> ArchiveService.extract(archive,
                new ExtractionOptions(dest), null, null, null));
        assertEquals(ArchiveException.Kind.PASSWORD_REQUIRED, noPwd.getKind());

        ArchiveException wrong = assertThrows(ArchiveException.class, () -> ArchiveService.extract(archive,
                new ExtractionOptions(dest).overwriteMode(OverwriteMode.OVERWRITE), "wrong".toCharArray(), null, null));
        assertEquals(ArchiveException.Kind.WRONG_PASSWORD, wrong.getKind());

        ExtractResult er = ArchiveService.extract(archive,
                new ExtractionOptions(dest).overwriteMode(OverwriteMode.OVERWRITE), pwd, null, null);
        assertEquals(3, er.filesExtracted());
        assertExtracted(dest);

        assertTrue(ArchiveService.test(archive, pwd, null, null).ok());
        ArchiveException testWrong = assertThrows(ArchiveException.class,
                () -> ArchiveService.test(archive, "wrong".toCharArray(), null, null));
        assertEquals(ArchiveException.Kind.WRONG_PASSWORD, testWrong.getKind());
    }

    @Test
    void sevenZipHeaderEncrypted() throws Exception {
        Path src = makeTree();
        Path archive = tmp.resolve("header.7z");
        char[] pwd = "head-pass".toCharArray();
        ArchiveService.compress(archive, ArchiveFormat.SEVEN_Z,
                new CompressionOptions().password(pwd).encryptFileNames(true).level(CompressionLevel.FAST),
                List.of(src), null, null);

        ArchiveException need = assertThrows(ArchiveException.class, () -> ArchiveService.list(archive));
        assertEquals(ArchiveException.Kind.PASSWORD_REQUIRED, need.getKind());
        ArchiveException wrong = assertThrows(ArchiveException.class, () -> ArchiveService.list(archive, "bad".toCharArray()));
        assertEquals(ArchiveException.Kind.WRONG_PASSWORD, wrong.getKind());

        ArchiveListing listing = ArchiveService.list(archive, pwd);
        assertTrue(listing.openedWithPassword());
        assertTrue(listing.hasEncryptedEntries());
        assertTrue(ArchiveService.verifyPassword(archive, pwd, listing));
        assertFalse(ArchiveService.verifyPassword(archive, "bad".toCharArray(), listing));

        Path dest = tmp.resolve("outHeader");
        ArchiveService.extract(archive, new ExtractionOptions(dest), pwd, null, null);
        assertExtracted(dest);
    }

    // ----------------------------------------------------------------- zip

    @Test
    void zipPlainAndStoreRoundTrip() throws Exception {
        Path src = makeTree();
        for (CompressionLevel level : new CompressionLevel[]{CompressionLevel.NORMAL, CompressionLevel.STORE}) {
            Path archive = tmp.resolve("plain-" + level + ".zip");
            ArchiveService.compress(archive, ArchiveFormat.ZIP, new CompressionOptions().level(level),
                    List.of(src), null, null);
            ArchiveListing listing = ArchiveService.list(archive);
            assertEquals(ArchiveFormat.ZIP, listing.format());
            assertEquals(3, listing.fileCount());
            Path dest = tmp.resolve("outzip-" + level);
            ExtractResult er = ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
            assertEquals(3, er.filesExtracted());
            assertExtracted(dest);
            assertTrue(ArchiveService.test(archive, null, null, null).ok());
        }
    }

    @Test
    void zipEncryptedAes() throws Exception {
        Path src = makeTree();
        Path archive = tmp.resolve("enc.zip");
        char[] pwd = "zip-pass-123".toCharArray();
        ArchiveService.compress(archive, ArchiveFormat.ZIP, new CompressionOptions().password(pwd),
                List.of(src), null, null);

        ArchiveListing listing = ArchiveService.list(archive);
        assertTrue(listing.hasEncryptedEntries());
        assertFalse(listing.openedWithPassword());
        assertTrue(ArchiveService.verifyPassword(archive, pwd, listing));
        assertFalse(ArchiveService.verifyPassword(archive, "bad".toCharArray(), listing));

        Path dest = tmp.resolve("outZipEnc");
        ArchiveException noPwd = assertThrows(ArchiveException.class,
                () -> ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null));
        assertEquals(ArchiveException.Kind.PASSWORD_REQUIRED, noPwd.getKind());

        ArchiveException wrong = assertThrows(ArchiveException.class, () -> ArchiveService.extract(archive,
                new ExtractionOptions(dest).overwriteMode(OverwriteMode.OVERWRITE), "bad".toCharArray(), null, null));
        assertEquals(ArchiveException.Kind.WRONG_PASSWORD, wrong.getKind());

        // 清理错误密码尝试留下的内容
        PathUtil.deleteRecursively(dest);
        ArchiveService.extract(archive, new ExtractionOptions(dest), pwd, null, null);
        assertExtracted(dest);
        assertTrue(ArchiveService.test(archive, pwd, null, null).ok());
    }

    @Test
    void zipLegacyGbkFileName() throws Exception {
        // 用 GBK 编码且不设置 UTF-8 标志生成旧式中文文件名 ZIP
        Path archive = tmp.resolve("gbk.zip");
        net.lingala.zip4j.io.outputstream.ZipOutputStream zos =
                new net.lingala.zip4j.io.outputstream.ZipOutputStream(Files.newOutputStream(archive), Charset.forName("GBK"));
        ZipParameters p = new ZipParameters();
        p.setFileNameInZip("中文目录/测试文件.txt");
        p.setCompressionMethod(CompressionMethod.DEFLATE);
        zos.putNextEntry(p);
        zos.write("内容abc".getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
        zos.close();

        ArchiveListing listing = ArchiveService.list(archive);
        ArchiveEntry e = listing.entries().stream().filter(x -> !x.directory()).findFirst().orElseThrow();
        assertEquals("中文目录/测试文件.txt", e.path());
        Path dest = tmp.resolve("outGbk");
        ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
        assertEquals("内容abc", Files.readString(dest.resolve("中文目录/测试文件.txt"), StandardCharsets.UTF_8));
    }

    @Test
    void zipSlipIsContained() throws Exception {
        Path archive = tmp.resolve("evil.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(archive))) {
            zos.putNextEntry(new ZipEntry("../../escape.txt"));
            zos.write("bad".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("..\\..\\escape2.txt"));
            zos.write("bad2".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("ok/good.txt"));
            zos.write("good".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Path dest = tmp.resolve("sandbox/inner");
        ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
        assertFalse(Files.exists(tmp.resolve("escape.txt")));
        assertFalse(Files.exists(tmp.resolve("sandbox/escape.txt")));
        assertFalse(Files.exists(tmp.resolve("escape2.txt")));
        assertTrue(Files.isRegularFile(dest.resolve("ok/good.txt")));
        // 路径清洗后条目被收容在目标目录内
        try (var walk = Files.walk(tmp.resolve("sandbox"))) {
            assertTrue(walk.filter(Files::isRegularFile).allMatch(p -> p.startsWith(dest)));
        }
    }

    @Test
    void tarSlipIsContained() throws Exception {
        Path archive = tmp.resolve("evil.tar");
        try (TarArchiveOutputStream tos = new TarArchiveOutputStream(Files.newOutputStream(archive))) {
            for (String name : new String[]{"../evil.txt", "/abs/evil2.txt", "sub/ok.txt"}) {
                byte[] data = ("data:" + name).getBytes(StandardCharsets.UTF_8);
                TarArchiveEntry te = new TarArchiveEntry(name);
                te.setSize(data.length);
                tos.putArchiveEntry(te);
                tos.write(data);
                tos.closeArchiveEntry();
            }
        }
        Path dest = tmp.resolve("tarsandbox/inner");
        ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
        assertFalse(Files.exists(tmp.resolve("evil.txt")));
        assertFalse(Files.exists(tmp.resolve("tarsandbox/evil.txt")));
        assertTrue(Files.isRegularFile(dest.resolve("sub/ok.txt")));
        try (var walk = Files.walk(tmp.resolve("tarsandbox"))) {
            assertTrue(walk.filter(Files::isRegularFile).allMatch(p -> p.startsWith(dest)));
        }
    }

    // ------------------------------------------------------- streams / tar

    @Test
    void tarFamilyRoundTrip() throws Exception {
        Path src = makeTree();
        ArchiveFormat[] formats = {ArchiveFormat.TAR, ArchiveFormat.TAR_GZ, ArchiveFormat.TAR_BZ2,
                ArchiveFormat.TAR_XZ, ArchiveFormat.TAR_ZST};
        for (ArchiveFormat f : formats) {
            Path archive = tmp.resolve("bundle." + f.extension());
            ArchiveService.compress(archive, f, new CompressionOptions().level(CompressionLevel.FASTEST),
                    List.of(src), null, null);
            ArchiveListing listing = ArchiveService.list(archive);
            assertEquals(f, listing.format());
            assertEquals(3, listing.fileCount());
            Path dest = tmp.resolve("out-" + f.extension());
            ExtractResult er = ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
            assertEquals(3, er.filesExtracted());
            assertExtracted(dest);
            assertTrue(ArchiveService.test(archive, null, null, null).ok());
        }
    }

    @Test
    void singleFileCompressorsRoundTrip() throws Exception {
        Path file = tmp.resolve("sample-中文.txt");
        Files.writeString(file, "single file content 你好\n".repeat(500), StandardCharsets.UTF_8);
        for (ArchiveFormat f : new ArchiveFormat[]{ArchiveFormat.GZ, ArchiveFormat.BZ2, ArchiveFormat.XZ, ArchiveFormat.ZST}) {
            Path archive = tmp.resolve("sample-中文.txt." + f.extension());
            ArchiveService.compress(archive, f, new CompressionOptions().level(CompressionLevel.NORMAL),
                    List.of(file), null, null);
            ArchiveListing listing = ArchiveService.list(archive);
            assertEquals(f, listing.format());
            assertEquals(1, listing.fileCount());
            Path dest = tmp.resolve("out-single-" + f.extension());
            ArchiveService.extract(archive, new ExtractionOptions(dest), null, null, null);
            Path extracted = dest.resolve(listing.entries().get(0).path());
            assertTrue(Files.isRegularFile(extracted), "extracted file missing: " + extracted);
            assertEquals(Files.readString(file, StandardCharsets.UTF_8), Files.readString(extracted, StandardCharsets.UTF_8));
            assertTrue(ArchiveService.test(archive, null, null, null).ok());
        }
    }

    @Test
    void singleFileFormatRejectsMultipleSources() throws Exception {
        Path a = tmp.resolve("a.txt");
        Path b = tmp.resolve("b.txt");
        Files.writeString(a, "a");
        Files.writeString(b, "b");
        ArchiveException e = assertThrows(ArchiveException.class, () -> ArchiveService.compress(tmp.resolve("ab.gz"),
                ArchiveFormat.GZ, new CompressionOptions(), List.of(a, b), null, null));
        assertEquals(ArchiveException.Kind.OTHER, e.getKind());
    }

    @Test
    void nonCreatableFormatRejected() throws Exception {
        Files.writeString(tmp.resolve("x.txt"), "x");
        ArchiveException e = assertThrows(ArchiveException.class, () -> ArchiveService.compress(tmp.resolve("x.rar"),
                ArchiveFormat.RAR, new CompressionOptions(), List.of(tmp.resolve("x.txt")), null, null));
        assertEquals(ArchiveException.Kind.UNSUPPORTED, e.getKind());
    }

    // ------------------------------------------------------ conflict modes

    @Test
    void overwriteModes() throws Exception {
        Path srcDir = tmp.resolve("csrc");
        Files.createDirectories(srcDir);
        Path file = srcDir.resolve("a.txt");
        Files.writeString(file, "new-content");
        Path archive = tmp.resolve("c.zip");
        ArchiveService.compress(archive, ArchiveFormat.ZIP, new CompressionOptions(), List.of(file), null, null);

        // SKIP
        Path skipDest = tmp.resolve("dest-skip");
        Files.createDirectories(skipDest);
        Files.writeString(skipDest.resolve("a.txt"), "old");
        ExtractResult skip = ArchiveService.extract(archive,
                new ExtractionOptions(skipDest).overwriteMode(OverwriteMode.SKIP), null, null, null);
        assertEquals(1, skip.filesSkipped());
        assertEquals(0, skip.filesExtracted());
        assertEquals("old", Files.readString(skipDest.resolve("a.txt")));

        // RENAME
        Path renDest = tmp.resolve("dest-ren");
        Files.createDirectories(renDest);
        Files.writeString(renDest.resolve("a.txt"), "old");
        ExtractResult ren = ArchiveService.extract(archive,
                new ExtractionOptions(renDest).overwriteMode(OverwriteMode.RENAME), null, null, null);
        assertEquals(1, ren.filesExtracted());
        assertEquals("old", Files.readString(renDest.resolve("a.txt")));
        assertEquals("new-content", Files.readString(renDest.resolve("a (1).txt")));

        // OVERWRITE
        Path overDest = tmp.resolve("dest-over");
        Files.createDirectories(overDest);
        Files.writeString(overDest.resolve("a.txt"), "old");
        ExtractResult over = ArchiveService.extract(archive,
                new ExtractionOptions(overDest).overwriteMode(OverwriteMode.OVERWRITE), null, null, null);
        assertEquals(1, over.filesExtracted());
        assertEquals("new-content", Files.readString(overDest.resolve("a.txt")));
    }

    @Test
    void folderConflictRenameAndModes() throws Exception {
        Path src = makeTree(); // src/{readme.txt, docs/..., empty}
        Path archive = tmp.resolve("folder-conflict.zip");
        ArchiveService.compress(archive, ArchiveFormat.ZIP, new CompressionOptions(), List.of(src), null, null);

        // RENAME 模式：整个文件夹重命名为 src (1)，现有 src 保持不变
        Path renDest = tmp.resolve("folder-ren");
        Files.createDirectories(renDest.resolve("src/docs"));
        Files.writeString(renDest.resolve("src/readme.txt"), "old");
        Files.writeString(renDest.resolve("src/docs/old.txt"), "keep");
        ArchiveService.extract(archive, new ExtractionOptions(renDest).overwriteMode(OverwriteMode.RENAME), null, null, null);
        assertEquals("old", Files.readString(renDest.resolve("src/readme.txt")));
        assertEquals("keep", Files.readString(renDest.resolve("src/docs/old.txt")));
        assertEquals("hello world\n".repeat(200), Files.readString(renDest.resolve("src (1)/readme.txt")));
        assertEquals("中文内容测试", Files.readString(renDest.resolve("src (1)/docs/笔记.txt")));
        assertTrue(Files.isDirectory(renDest.resolve("src (1)/empty")));

        // ASK + 文件夹重命名：只询问一次文件夹，后续内容全部进入新文件夹
        Path askDest = tmp.resolve("folder-ask-rename");
        Files.createDirectories(askDest.resolve("src"));
        Files.writeString(askDest.resolve("src/readme.txt"), "old");
        List<String> asked = new ArrayList<>();
        ExtractionOptions askRename = new ExtractionOptions(askDest).overwriteMode(OverwriteMode.ASK)
                .conflictResolver((target, targetIsDir, incomingDir) -> {
                    asked.add(target.getFileName() + ":" + targetIsDir + ":" + incomingDir);
                    return ConflictChoice.RENAME;
                });
        ArchiveService.extract(archive, askRename, null, null, null);
        assertEquals(List.of("src:true:true"), asked);
        assertEquals("old", Files.readString(askDest.resolve("src/readme.txt")));
        assertEquals("中文内容测试", Files.readString(askDest.resolve("src (1)/docs/笔记.txt")));

        // ASK + 文件夹覆盖：合并到现有文件夹并覆盖其中的同名文件，不再逐个询问
        Path overDest = tmp.resolve("folder-ask-overwrite");
        Files.createDirectories(overDest.resolve("src/docs"));
        Files.writeString(overDest.resolve("src/readme.txt"), "old");
        Files.writeString(overDest.resolve("src/docs/old.txt"), "keep");
        List<String> askedOver = new ArrayList<>();
        ExtractionOptions askOver = new ExtractionOptions(overDest).overwriteMode(OverwriteMode.ASK)
                .conflictResolver((target, targetIsDir, incomingDir) -> {
                    askedOver.add(target.getFileName().toString());
                    return ConflictChoice.OVERWRITE;
                });
        ArchiveService.extract(archive, askOver, null, null, null);
        assertEquals(List.of("src"), askedOver);
        assertEquals("hello world\n".repeat(200), Files.readString(overDest.resolve("src/readme.txt")));
        assertEquals("keep", Files.readString(overDest.resolve("src/docs/old.txt")));
        assertEquals("中文内容测试", Files.readString(overDest.resolve("src/docs/笔记.txt")));

        // ASK + 文件夹跳过：整个文件夹跳过
        Path skipAskDest = tmp.resolve("folder-ask-skip");
        Files.createDirectories(skipAskDest.resolve("src"));
        Files.writeString(skipAskDest.resolve("src/readme.txt"), "old");
        ArchiveService.extract(archive,
                new ExtractionOptions(skipAskDest).overwriteMode(OverwriteMode.ASK)
                        .conflictResolver((t, td, id) -> ConflictChoice.SKIP),
                null, null, null);
        assertFalse(Files.exists(skipAskDest.resolve("src/docs")));
        assertEquals("old", Files.readString(skipAskDest.resolve("src/readme.txt")));

        // SKIP 模式：文件夹合并，仅跳过已存在的同名文件，仍解压新增文件
        Path skipDest = tmp.resolve("folder-skip");
        Files.createDirectories(skipDest.resolve("src"));
        Files.writeString(skipDest.resolve("src/readme.txt"), "old");
        ExtractResult skipRes = ArchiveService.extract(archive,
                new ExtractionOptions(skipDest).overwriteMode(OverwriteMode.SKIP), null, null, null);
        assertEquals("old", Files.readString(skipDest.resolve("src/readme.txt")));
        assertEquals("中文内容测试", Files.readString(skipDest.resolve("src/docs/笔记.txt")));
        assertEquals(1, skipRes.filesSkipped());
    }

    @Test
    void implicitFolderConflictWithoutDirectoryEntries() throws Exception {
        Path archive = tmp.resolve("implicit-dir.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(archive))) {
            zos.putNextEntry(new ZipEntry("folder/a.txt"));
            zos.write("new-a".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.putNextEntry(new ZipEntry("folder/sub/b.txt"));
            zos.write("new-b".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Path dest = tmp.resolve("implicit-dest");
        Files.createDirectories(dest.resolve("folder"));
        Files.writeString(dest.resolve("folder/old.txt"), "keep");
        List<String> asked = new ArrayList<>();
        ArchiveService.extract(archive, new ExtractionOptions(dest).overwriteMode(OverwriteMode.ASK)
                .conflictResolver((target, targetIsDir, incomingDir) -> {
                    asked.add(target.getFileName() + ":" + targetIsDir + ":" + incomingDir);
                    return ConflictChoice.RENAME;
                }), null, null, null);
        assertEquals(List.of("folder:true:true"), asked);
        assertEquals("new-a", Files.readString(dest.resolve("folder (1)/a.txt")));
        assertEquals("new-b", Files.readString(dest.resolve("folder (1)/sub/b.txt")));
        assertEquals("keep", Files.readString(dest.resolve("folder/old.txt")));
    }

    // ---------------------------------------------------------- cancel etc

    @Test
    void cancellationStopsAndCleansUp() throws Exception {
        Path big = tmp.resolve("big.bin");
        byte[] data = new byte[4 * 1024 * 1024];
        new Random(7).nextBytes(data);
        Files.write(big, data);

        CancellationToken token = new CancellationToken();
        token.cancel();
        Path archive = tmp.resolve("cancel.zip");
        assertThrows(OperationCancelledException.class, () -> ArchiveService.compress(archive, ArchiveFormat.ZIP,
                new CompressionOptions().level(CompressionLevel.STORE), List.of(big), token, null));
        assertFalse(Files.exists(archive));
        try (var list = Files.list(tmp)) {
            assertTrue(list.noneMatch(p -> p.getFileName().toString().endsWith(".part")));
        }
    }

    @Test
    void sourcePlannerDeduplicatesRootNames() throws Exception {
        Path d1 = tmp.resolve("d1");
        Path d2 = tmp.resolve("d2");
        Files.createDirectories(d1);
        Files.createDirectories(d2);
        Path f1 = d1.resolve("data.txt");
        Path f2 = d2.resolve("data.txt");
        Files.writeString(f1, "one");
        Files.writeString(f2, "two");
        Path archive = tmp.resolve("dupe.zip");
        ArchiveService.compress(archive, ArchiveFormat.ZIP, new CompressionOptions(), List.of(f1, f2), null, null);
        ArchiveListing listing = ArchiveService.list(archive);
        List<String> names = listing.entries().stream().filter(e -> !e.directory()).map(ArchiveEntry::path).sorted().toList();
        assertEquals(List.of("data (2).txt", "data.txt"), names);
    }

    @Test
    void detectByMagicOverridesWrongExtension() throws Exception {
        Path src = makeTree();
        Path archive = tmp.resolve("actual.zip");
        ArchiveService.compress(archive, ArchiveFormat.ZIP, new CompressionOptions(), List.of(src), null, null);
        Path renamed = tmp.resolve("misleading.bin");
        Files.move(archive, renamed);
        assertEquals(ArchiveFormat.ZIP, ArchiveFormat.detect(renamed));
        assertEquals(ArchiveFormat.ZIP, ArchiveService.resolveFormat(renamed));

        char[] pwd = "p".toCharArray();
        Path seven = tmp.resolve("real.7z");
        ArchiveService.compress(seven, ArchiveFormat.SEVEN_Z, new CompressionOptions().password(pwd).level(CompressionLevel.FAST),
                List.of(src), null, null);
        ArchiveListing l = ArchiveService.list(seven, pwd);
        assertTrue(l.hasEncryptedEntries());
    }

    @Test
    void verifyPasswordForWrongListingDoesNotThrow() throws Exception {
        Path src = makeTree();
        Path archive = tmp.resolve("v.7z");
        ArchiveService.compress(archive, ArchiveFormat.SEVEN_Z,
                new CompressionOptions().password("right".toCharArray()).level(CompressionLevel.FASTEST),
                List.of(src), null, null);
        ArchiveListing listing = ArchiveService.list(archive);
        assertTrue(ArchiveService.verifyPassword(archive, "right".toCharArray(), listing));
        assertFalse(ArchiveService.verifyPassword(archive, "nope".toCharArray(), listing));
        assertFalse(ArchiveService.verifyPassword(archive, new char[0], listing));
    }
}
