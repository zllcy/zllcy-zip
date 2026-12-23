package com.zllcy.zip.ui;

import com.zllcy.zip.core.ArchiveFormat;
import com.zllcy.zip.core.ArchiveService;
import com.zllcy.zip.core.CompressionOptions;
import com.zllcy.zip.core.ExtractionOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ExplorerMenuTest {
    @Test
    void presetIsLimitedToCommonArchivesAndPreservesCustomChoices() {
        assertEquals(java.util.Set.of("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz"),
                FileAssociations.COMMON);
        assertTrue(FileAssociations.extensions().containsAll(FileAssociations.COMMON));
        var custom = java.util.Set.of("zip", "zst");
        assertEquals(custom, FileAssociations.initialSelection(custom));
    }

    @Test
    void checksDecodersAndExtractsEveryWritableAlias(@TempDir Path root) throws Exception {
        Path input = Files.writeString(root.resolve("payload.txt"), "archive check");
        for (ArchiveFormat format : ArchiveFormat.values()) {
            if (format.backend() == ArchiveFormat.Backend.SEVENZIP) {
                net.sf.sevenzipjbinding.ArchiveFormat.valueOf(format.sevenZipName());
            }
            for (String ext : format.extensions()) {
                Path archive = root.resolve("payload.txt." + ext);
                assertEquals(format, ArchiveFormat.fromName(archive.getFileName().toString()), ext);
                if (!format.canCreate()) continue;
                ArchiveService.compress(archive, format, new CompressionOptions(), List.of(input), null, null);
                assertEquals(format, ArchiveService.resolveFormat(archive), ext);
                Path out = root.resolve("out-" + ext);
                ArchiveService.extract(archive, new ExtractionOptions(out), null, null, null);
                assertEquals("archive check", Files.readString(out.resolve("payload.txt")), ext);
            }
        }
    }

    @Test
    void coversAllExplorerSuffixes() {
        var extensions = FileAssociations.extensions();
        assertTrue(extensions.contains("jar"));
        assertEquals(extensions.size(), extensions.stream().distinct().count());
        assertFalse(extensions.contains("tar.gz"));
        for (var format : ArchiveFormat.values()) {
            for (var ext : format.extensions()) {
                assertTrue(extensions.contains(ext.substring(ext.lastIndexOf('.') + 1)), ext);
            }
        }
    }
}
