package com.zllcy.zip.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class UserChoiceHashTest {
    @Test
    void matchesKnownCanonicalSample() {
        String canonical = "copyright (c) microsoft. all rights reserved "
                + "{3822b7ca-c2f4-4889-b8cc-4ce39a8fb81c}"
                + ".pdd01dcb06ea49f32a0b4deb148-0249-44c4-a8d3-5409e822c599msedgepdf"
                + "s-1-5-21-673349297-2269585490-1023937497-500";
        assertEquals("JOBZ2dl4dKM=", UserChoiceHash.computeHash(canonical));
    }

    @Test
    void timestampKeepsMillisecondPrecision() {
        assertEquals("0000000100011c00",
                UserChoiceHash.timestampHex((0x1L << 32) | 0x12345L));
    }

    @Test
    void buildsCanonicalInputByMachineClass() {
        String sid = "S-1-5-21-1-2-3-500";
        String ts = "01dd8ebf21786920";
        // 末位字符 '3'(51) % 3 == 0：盐值 + 后缀 + 时间 + 机器码 + ProgId + SID
        String c0 = UserChoiceHash.canonicalInput(".zip", "ProgId.X", sid, "{ABC123}", ts);
        assertEquals("Copyright (C) Microsoft. All rights reserved "
                + "{3822B7CA-C2F4-4889-B8CC-4CE39A8FB81C}"
                + ".zip" + ts + "ABC123" + "ProgId.X" + sid, c0);
    }
}
