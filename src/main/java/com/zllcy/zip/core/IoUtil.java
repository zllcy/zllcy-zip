package com.zllcy.zip.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.zip.CRC32;

/** 带取消检查的流拷贝工具。 */
final class IoUtil {
    static final int BUFFER_SIZE = 64 * 1024;

    private IoUtil() {
    }

    @FunctionalInterface
    interface ChunkListener {
        void onChunk(int bytes) throws IOException;
    }

    static long copy(InputStream in, OutputStream out, CancellationToken token, CRC32 crc,
                     ChunkListener listener) throws IOException, OperationCancelledException {
        byte[] buf = new byte[BUFFER_SIZE];
        long total = 0;
        int n;
        while ((n = in.read(buf)) != -1) {
            if (n == 0) continue;
            if (token != null && token.isCancelled()) throw new OperationCancelledException();
            out.write(buf, 0, n);
            if (crc != null) crc.update(buf, 0, n);
            total += n;
            if (listener != null) listener.onChunk(n);
        }
        return total;
    }

    /** 限速上报进度，避免高频回调淹没界面线程。 */
    static final class Throttle {
        private long last = 0;

        void report(ProgressListener listener, long completed, long total, String current) {
            long now = System.currentTimeMillis();
            if (now - last >= 60) {
                last = now;
                listener.onProgress(completed, total, current);
            }
        }
    }
}
