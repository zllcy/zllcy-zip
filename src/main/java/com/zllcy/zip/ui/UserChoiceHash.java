package com.zllcy.zip.ui;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Windows 11 24H2+（HashVersion=1）UserChoiceLatest 哈希计算。
 *
 * <p>算法为 7D60 编码器 + MD5 + 两个自定义 32 位混合器，表数据来自
 * UserChoiceLatestHash 项目的公开实现（见 userchoice-tables.txt 资源）。</p>
 */
final class UserChoiceHash {
    private static final long REPEAT_SENTINEL = 0xFBFFFFFFFFFFFFFFL;
    private static final long REPEAT_TOKEN_A = 0xFE00000000000000L;
    private static final long REPEAT_TOKEN_B = 0xFE00800000000000L;
    private static final long REPEAT_TOKEN_C = 0xFF00000000000000L;
    private static final long REPEAT_TOKEN_D = 0xFE007DFFFFFFFFFFL;
    private static final long REPEAT_TOKEN_E = 0xFE00801F7FFFFFFFL;
    private static final int SEEN_MODULO = 0x2803;
    private static final int SEEN_QWORD_COUNT = 161;

    private static final int[] SEED_A = {0x69FB0000, 0x79F8A395, 0x3CE8EC25, 0x10FA9605};
    private static final int[] SEED_B = {0x12CEB96D, 0x2B890000, 0x5B9F0000, 0x2C7C6901};

    private static final String SALT_0 = "Copyright (C) Microsoft. All rights reserved {3822B7CA-C2F4-4889-B8CC-4CE39A8FB81C}";
    private static final String SALT_1 = "Copyright (C) Microsoft. All rights reserved {D185E0A1-E265-4724-AA21-3A17B038D72E}";
    private static final String SALT_2 = "Copyright (C) Microsoft. All rights reserved {97B6BCF4-C367-4577-95BE-73BD3053A5E0}";

    private static volatile Tables tables;

    private UserChoiceHash() {
    }

    private static final class Tables {
        final int[] tokenRegion;
        final int[] longRewind;
        final int[] fallbackTokenCode;
        final int[] byteClass;
        final int[] tokenBitWidth;
        final int[] shortRewind;

        Tables(Map<String, int[]> m) {
            tokenRegion = m.get("kTokenRegionHex");
            longRewind = m.get("kLongRewindTableHex");
            fallbackTokenCode = m.get("kFallbackTokenCodeTableHex");
            byteClass = m.get("kByteClassTableHex");
            tokenBitWidth = m.get("kTokenBitWidthTableHex");
            shortRewind = m.get("kShortRewindTableHex");
            if (tokenRegion == null || longRewind == null || fallbackTokenCode == null
                    || byteClass == null || tokenBitWidth == null || shortRewind == null) {
                throw new IllegalStateException("缺少 UserChoiceLatest 哈希表资源");
            }
        }
    }

    private static Tables tables() {
        Tables t = tables;
        if (t == null) {
            synchronized (UserChoiceHash.class) {
                t = tables;
                if (t == null) {
                    t = loadTables();
                    tables = t;
                }
            }
        }
        return t;
    }

    private static Tables loadTables() {
        Map<String, int[]> map = new HashMap<>();
        try (InputStream in = UserChoiceHash.class.getResourceAsStream("userchoice-tables.txt")) {
            if (in == null) throw new IllegalStateException("缺少 userchoice-tables.txt");
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII));
            String line;
            while ((line = reader.readLine()) != null) {
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String name = line.substring(0, eq).trim();
                String hex = line.substring(eq + 1).trim();
                int[] bytes = new int[hex.length() / 2];
                for (int i = 0; i < bytes.length; i++) {
                    bytes[i] = Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
                }
                map.put(name, bytes);
            }
        } catch (Exception e) {
            throw new IllegalStateException("无法加载 UserChoiceLatest 哈希表：" + e.getMessage(), e);
        }
        return new Tables(map);
    }

    // ================================================================ 外部接口

    /** 规范化时间戳：注册表 FILETIME 经 SYSTEMTIME 往返后保留毫秒精度，输出 16 位十六进制（高 32 位在前）。 */
    static String timestampHex(long fileTimeTicks) {
        long normalized = fileTimeTicks - Math.floorMod(fileTimeTicks, 10_000L);
        long high = (normalized >>> 32) & 0xFFFFFFFFL;
        long low = normalized & 0xFFFFFFFFL;
        return String.format(Locale.ROOT, "%08x%08x", high, low);
    }

    static String canonicalInput(String extension, String progId, String sid,
                                 String machineIdTrimmed, String timestampHex) {
        String machine = stripOuterBraces(machineIdTrimmed);
        int modClass = machine.charAt(machine.length() - 1) % 3;
        if (modClass == 0) {
            return SALT_0 + extension + timestampHex + machine + progId + sid;
        }
        if (modClass == 1) {
            return SALT_1 + timestampHex + extension + sid + machine + progId;
        }
        return sid + timestampHex + SALT_2 + extension + machine + progId;
    }

    static String stripOuterBraces(String value) {
        if (value.length() >= 2 && value.charAt(0) == '{' && value.charAt(value.length() - 1) == '}') {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    /** 计算 UserChoiceLatest 哈希（大小写敏感的 Base64 输出）。 */
    static String computeHash(String canonicalInput) {
        Tables t = tables();
        String lowered = canonicalInput.toLowerCase(Locale.ROOT);
        int charCount = lowered.length();
        char[] input = new char[charCount];
        lowered.getChars(0, charCount, input, 0);

        EncoderState state = new EncoderState();
        int firstPassChars = firstPass(state, t, input, charCount);
        secondPass(state, t, input, firstPassChars, charCount);

        state.entries[0] = (state.totalUnits & 0xFFFFFFFFL) | (state.count << 32);

        int[] packed = new int[512];
        int packedSize = 0;
        for (long idx = 0; idx < state.count; idx++) {
            long value = state.entries[(int) idx];
            for (int shift = 0; shift < 64; shift += 16) {
                int part = (int) ((value >>> shift) & 0xFFFFL);
                if (part != 0) {
                    if (packedSize == packed.length) packed = Arrays.copyOf(packed, packed.length * 2);
                    packed[packedSize++] = part;
                }
            }
        }
        if (packedSize == packed.length) packed = Arrays.copyOf(packed, packed.length + 1);
        packed[packedSize++] = 0;

        byte[] md5Input = new byte[packedSize * 2];
        for (int i = 0; i < packedSize; i++) {
            md5Input[i * 2] = (byte) (packed[i] & 0xFF);
            md5Input[i * 2 + 1] = (byte) ((packed[i] >>> 8) & 0xFF);
        }
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("MD5").digest(md5Input);
        } catch (Exception e) {
            throw new IllegalStateException("MD5 不可用", e);
        }
        int[] md5Words = new int[4];
        for (int i = 0; i < 4; i++) {
            md5Words[i] = readLe32(digest, i * 4);
        }

        int byteLen = packedSize * 2;
        int dwordLen = byteLen >>> 2;
        int mixCount = ((byteLen & 4) == 0) ? dwordLen : dwordLen - 1;
        int[] dwords = new int[(packedSize + 1) / 2];
        for (int i = 0; i < dwords.length; i++) {
            int lo = packed[i * 2] & 0xFFFF;
            int hi = (i * 2 + 1 < packedSize) ? packed[i * 2 + 1] & 0xFFFF : 0;
            dwords[i] = lo | (hi << 16);
        }

        int[] pairA = new int[2];
        int[] pairB = new int[2];
        if (mixCount >= 2) {
            mixA(dwords, mixCount, md5Words, SEED_A, pairA);
            mixB(dwords, mixCount, md5Words, SEED_B, pairB);
        }

        byte[] final8 = new byte[8];
        int low = pairA[0] ^ pairB[0];
        int high = pairA[1] ^ pairB[1];
        final8[0] = (byte) (low & 0xFF);
        final8[1] = (byte) ((low >>> 8) & 0xFF);
        final8[2] = (byte) ((low >>> 16) & 0xFF);
        final8[3] = (byte) ((low >>> 24) & 0xFF);
        final8[4] = (byte) (high & 0xFF);
        final8[5] = (byte) ((high >>> 8) & 0xFF);
        final8[6] = (byte) ((high >>> 16) & 0xFF);
        final8[7] = (byte) ((high >>> 24) & 0xFF);
        return Base64.getEncoder().encodeToString(final8);
    }

    private static int readLe32(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    // ================================================================ 编码器

    private static final class EncoderState {
        long[] entries = new long[4096];
        final long[] seen = new long[SEEN_QWORD_COUNT];
        long count = 1;
        long last = REPEAT_SENTINEL;
        int repeat;
        long totalUnits;

        void markSeen(long value) {
            int idx = (int) Long.remainderUnsigned(value, SEEN_MODULO);
            seen[idx >>> 6] |= 1L << (idx & 63);
        }

        boolean testSeen(long value) {
            int idx = (int) Long.remainderUnsigned(value, SEEN_MODULO);
            return (seen[idx >>> 6] & (1L << (idx & 63))) != 0;
        }

        void pushEntry(long value) {
            if (count >= entries.length) {
                entries = Arrays.copyOf(entries, entries.length + 1024);
            }
            entries[(int) count++] = value;
        }

        boolean findPrevious(long value, long[] distanceOut) {
            if (!testSeen(value) || count == 0) return false;
            long start = count > 0x400 ? count - 0x400 : 0;
            for (long idx = count - 1; ; idx--) {
                if (entries[(int) idx] == value) {
                    distanceOut[0] = count - idx;
                    return true;
                }
                if (idx == start) break;
            }
            return false;
        }
    }

    private static final class Token {
        final long token;
        final int kind;
        final int len;

        Token(long token, int kind, int len) {
            this.token = token;
            this.kind = kind;
            this.len = len;
        }
    }

    private static int classFromWord(Tables t, char ch) {
        int hi = ch >>> 8;
        if (hi != 0) return (t.byteClass[hi] + 8) & 0xFF;
        return t.byteClass[ch & 0xFF];
    }

    private static Token buildToken(Tables t, char[] input, int cursor, int end) {
        int code = t.tokenRegion[classFromWord(t, input[cursor]) + 256];
        int tokenLen = t.tokenRegion[code];
        if (cursor + tokenLen > end) return null;
        int base = 168 * code;
        while (true) {
            int pos = 0;
            if (tokenLen == 0) break;
            int probe = cursor;
            boolean gotoDone = false;
            while ((long) input[probe] < (1L << t.tokenBitWidth[base + pos])) {
                pos++;
                probe++;
                if (pos >= tokenLen) {
                    gotoDone = true;
                    break;
                }
            }
            if (gotoDone) break;
            code++;
            base = 168 * code;
            tokenLen = t.tokenRegion[code];
            if (tokenLen > end - cursor) break;
        }
        long token = ((long) (code & 0xFF)) << 56;
        int shift = 56;
        for (int i = 0; i < (tokenLen & 0xFF); i++) {
            shift -= t.tokenBitWidth[base + i];
            token |= ((long) input[cursor + i]) << shift;
        }
        return new Token(token, code & 0xFF, tokenLen & 0xFF);
    }

    private static Token buildTokenSecondPass(Tables t, char[] input, int cursor, int end) {
        int remain = end - cursor;
        int code = t.tokenRegion[classFromWord(t, input[cursor]) + 256];
        int tokenLen = t.tokenRegion[code];
        if (tokenLen > remain) {
            code = t.fallbackTokenCode[remain];
            tokenLen = t.tokenRegion[code];
        }
        int base = 168 * code;
        while (true) {
            int pos = 0;
            if (tokenLen != 0) {
                int probe = cursor;
                boolean retry = false;
                boolean stop = false;
                while (probe < end) {
                    if ((long) input[probe] >= (1L << t.tokenBitWidth[base + pos])) {
                        code++;
                        base = 168 * code;
                        tokenLen = t.tokenRegion[code];
                        if (tokenLen <= remain) {
                            retry = true;
                        } else {
                            stop = true;
                        }
                        break;
                    }
                    pos++;
                    probe++;
                    if (pos >= tokenLen) {
                        stop = true;
                        break;
                    }
                }
                if (retry) continue;
                if (stop) break;
            }
            break;
        }
        long token = ((long) (code & 0xFF)) << 56;
        int shift = 56;
        for (int i = 0; i < (tokenLen & 0xFF); i++) {
            if (cursor + i >= end) break;
            shift -= t.tokenBitWidth[base + i];
            token |= ((long) input[cursor + i]) << shift;
        }
        return new Token(token, code & 0xFF, tokenLen & 0xFF);
    }

    private static int emitFirstPass(EncoderState state, Tables t, char[] input, int cursor, int end,
                                     long token, int tokenKind) {
        if (token == state.last && state.repeat < 0xFF) {
            state.repeat++;
            return cursor;
        }
        if (state.repeat != 0) {
            long[] dist = new long[1];
            if (state.findPrevious(state.last, dist)) {
                long distance = dist[0];
                int repMinusOne = state.repeat - 1;
                long entry;
                if (distance >= 0x800) {
                    long packed = (token >>> 17) | ((long) repMinusOne << 48) | REPEAT_TOKEN_A;
                    state.markSeen(packed);
                    state.pushEntry(packed);
                    entry = state.last;
                } else {
                    long low = ((distance - 1) & 0x3FF) | ((long) repMinusOne << 11);
                    entry = (token >>> 27) | (low << 37) | REPEAT_TOKEN_B;
                }
                state.markSeen(entry);
                state.pushEntry(entry);
                state.last = REPEAT_SENTINEL;
                state.repeat = 0;
                cursor -= (distance >= 0x800) ? t.longRewind[tokenKind] : t.shortRewind[tokenKind];
                return cursor;
            }
        } else {
            long[] dist = new long[1];
            if (state.findPrevious(token, dist) && cursor < end) {
                long distance = dist[0];
                int nextKind = t.tokenRegion[classFromWord(t, input[cursor]) + 256];
                long entry = (distance >= 0x800)
                        ? token
                        : ((token >>> 18) | ((distance - 1) << 46) | REPEAT_TOKEN_C);
                state.markSeen(entry);
                state.pushEntry(entry);
                if (distance < 0x800) {
                    cursor -= t.shortRewind[nextKind + 256];
                }
                state.last = token;
                return cursor;
            }
        }
        state.markSeen(token);
        state.pushEntry(token);
        state.last = token;
        return cursor;
    }

    private static int emitSecondPass(EncoderState state, Tables t, int cursor,
                                      long token, int tokenKind) {
        if (token == state.last && state.repeat < 0xFF) {
            state.repeat++;
            return cursor;
        }
        if (state.repeat != 0) {
            long[] dist = new long[1];
            if (state.findPrevious(state.last, dist)) {
                long distance = dist[0];
                int repMinusOne = state.repeat - 1;
                long entry;
                if (distance >= 0x800) {
                    long packed = (token >>> 17) | ((long) repMinusOne << 48) | REPEAT_TOKEN_A;
                    state.markSeen(packed);
                    state.pushEntry(packed);
                    entry = state.last;
                } else {
                    long low = ((distance - 1) & 0x3FF) | ((long) repMinusOne << 11);
                    entry = (token >>> 27) | (low << 37) | REPEAT_TOKEN_B;
                }
                state.markSeen(entry);
                state.pushEntry(entry);
                state.last = REPEAT_SENTINEL;
                state.repeat = 0;
                cursor -= (distance >= 0x800) ? t.longRewind[tokenKind] : t.shortRewind[tokenKind];
                return cursor;
            }
        }
        state.markSeen(token);
        state.pushEntry(token);
        state.last = token;
        return cursor;
    }

    private static void flushSecondPass(EncoderState state) {
        if (state.repeat == 0) return;
        long entry;
        if (state.last == REPEAT_SENTINEL) {
            entry = ((long) state.repeat << 48) | REPEAT_TOKEN_D;
        } else {
            long[] dist = new long[1];
            if (state.findPrevious(state.last, dist) && dist[0] != 0) {
                long low = ((dist[0] - 1) & 0x3FF) | ((long) (state.repeat - 1) << 11);
                entry = (low << 37) | REPEAT_TOKEN_E;
            } else {
                long repeatToken = ((long) state.repeat << 48) | REPEAT_TOKEN_D;
                state.markSeen(repeatToken);
                state.pushEntry(repeatToken);
                entry = state.last;
            }
        }
        state.markSeen(entry);
        state.pushEntry(entry);
        state.repeat = 0;
        state.last = REPEAT_SENTINEL;
    }

    private static int firstPass(EncoderState state, Tables t, char[] input, int charCount) {
        int end = charCount;
        int cursor = 0;
        int consumed = 0;
        long result = (2249744775L * (long) charCount) >>> 32;
        long quota = (result + ((charCount - result) >>> 1)) >>> 7;
        while ((quota & 0xFFFFFFFFL) > 1) {
            int limit = (int) ((quota - 1) & 0xFFFFFFFFL);
            int processed = 0;
            while (processed < limit) {
                Token tok = buildToken(t, input, cursor, end);
                if (tok == null) break;
                consumed += tok.len;
                cursor += tok.len;
                cursor = emitFirstPass(state, t, input, cursor, end, tok.token, tok.kind);
                processed++;
            }
            long remaining = end - cursor;
            result = (2249744775L * remaining) >>> 32;
            long r = result & 0xFFFFFFFFL;
            long rem = remaining & 0xFFFFFFFFL;
            quota = ((r + ((rem - r) >>> 1)) & 0xFFFFFFFFL) >>> 7;
        }
        return consumed;
    }

    private static void secondPass(EncoderState state, Tables t, char[] input, int start, int charCount) {
        int cursor = start;
        int end = charCount;
        while (cursor < end) {
            Token tok = buildTokenSecondPass(t, input, cursor, end);
            state.totalUnits += tok.len;
            cursor += tok.len;
            cursor = emitSecondPass(state, t, cursor, tok.token, tok.kind);
        }
        flushSecondPass(state);
    }

    private static void mixA(int[] words, int dwordCount, int[] md5, int[] seed, int[] outPair) {
        if ((dwordCount & 1) != 0) return;
        int md0 = md5[0] | 1;
        int md1 = (md5[1] | 1) + 0x13DB0000;
        int seed0 = seed[0];
        int seed1 = seed[1];
        int seed2 = seed[2];
        int seed3 = seed[3];
        int sum = 0;
        int acc = 0;
        int p = 0;
        int remaining = dwordCount;
        int loops = ((remaining - 2) >>> 1) + 1;
        if (loops != 0) {
            int mul = md0 + seed0;
            while (loops-- != 0) {
                acc += words[p];
                remaining -= 2;
                int x = acc;
                int hi = x >>> 16;
                p += 2;
                int tt = x * mul - hi * seed3;
                mul = md0 + seed0;
                int s = tt * seed1 + (tt >>> 16) * 0x689B6B9F;
                int part1 = s * 0xEA970001 - (s >>> 16) * 0x3C101569;
                int w = words[p - 1] + part1;
                int t2 = w * md1 - (w >>> 16) * seed2;
                int temp = t2 * 0x59C3AF2D - (t2 >>> 16) * 0x2232E0F1;
                acc = (temp >>> 16) * 0x35BD1EC9 + temp * 0x1EC90001;
                sum += part1 + acc;
            }
        }
        if (remaining == 1) {
            acc += words[p];
            int tt = acc * (md0 + seed0) - (acc >>> 16) * seed3;
            int part = tt * seed1 - (tt >>> 16) * 0x689B6B9F;
            part += (tt >>> 16) * 0x39646B9F;
            int t2 = part * md1 - (part >>> 16) * seed2;
            int temp = t2 * 0x59C3AF2D - (t2 >>> 16) * 0x2232E0F1;
            int extra = t2 * 0x2A18AF2D + (t2 >>> 16) * 0x02941F0F + (temp >>> 16) * 0x35BD1EC9;
            acc = extra;
            sum += part + acc;
        }
        outPair[0] = acc;
        outPair[1] = sum;
    }

    private static void mixB(int[] words, int dwordCount, int[] md5, int[] seed, int[] outPair) {
        if ((dwordCount & 1) != 0) return;
        int seed0 = seed[0];
        int seed1 = seed[1];
        int seed2 = seed[2];
        int seed3 = seed[3];
        int md1 = md5[1] | 1;
        int md0 = md5[0] | 1;
        int sum = 0;
        int acc = 0;
        int p = 0;
        int remaining = dwordCount;
        int loops = ((remaining - 2) >>> 1) + 1;
        if (loops != 0) {
            while (loops-- != 0) {
                int x = words[p] + acc;
                remaining -= 2;
                p += 2;
                int tt = x * md0;
                int a = tt * 0xB1110000 - (tt >>> 16) * 0x30674EEF;
                int b = a * seed2;
                int c = b - (a >>> 16) * 0x78F7A461;
                c = (c >>> 16) * seed0 - (a >>> 16) * 0x164D0000 - b * 0x46930000;
                int d = (c >>> 16) * 0x257E1D83 + c * 0x1D830000;
                int e = words[p - 1] + d;
                int f = e * md1;
                int g = f * 0x16F50000 - (f >>> 16) * 0x5D8BE90B;
                int h = (g >>> 16) * seed3;
                int i = g * 0x69010000 + h;
                int j = i * seed1;
                int k = ((0 - h) - g * 0x69010000) >>> 16;
                int m = k * 0x7C932B89 - j;
                int n = k * 0xF2310000 - (m >>> 16) * 0x405B6097;
                n += j * 0x60970000;
                acc = n;
                sum += d + acc;
            }
        }
        if (remaining == 1) {
            int x = words[p] + acc;
            int tt = x * md0;
            int a = tt * 0xB1110000 - (tt >>> 16) * 0x30674EEF;
            int b = a * seed2;
            int c = (a >>> 16) * 0xE9B30000 - b * 0x46930000
                    + ((b - (a >>> 16) * 0x78F7A461) >>> 16) * seed0;
            int d = (c >>> 16) * 0x257E1D83 + c * 0x1D830000;
            int e = d * md1;
            int f = e * 0x16F50000 - (e >>> 16) * 0x5D8BE90B;
            int h = (f >>> 16) * seed3;
            int i = f * 0x69010000 + h;
            int j = i * seed1;
            int k = ((0 - h) - f * 0x69010000) >>> 16;
            int m = k * 0x7C932B89 - j;
            int n = k * 0xF2310000 - (m >>> 16) * 0x405B6097;
            n += j * 0x60970000;
            acc = n;
            sum += d + acc;
        }
        outPair[0] = acc;
        outPair[1] = sum;
    }
}
