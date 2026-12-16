/* Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later */
package com.igareck.antidpi;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Reads the small binary manifest at the start of the project's release APK. */
final class ApkVersion {
    static final int PREFIX_LIMIT = 256 * 1024;
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    final String packageName, name;
    final long code;
    final int minSdk;

    ApkVersion(String packageName, String name, long code, int minSdk) {
        this.packageName = packageName;
        this.name = name;
        this.code = code;
        this.minSdk = minSdk;
    }

    static ApkVersion fromPrefix(byte[] prefix) throws IOException {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(prefix))) {
            ZipEntry entry;
            int expanded = 0;
            while ((entry = zip.getNextEntry()) != null) {
                byte[] data = readBounded(zip, PREFIX_LIMIT - expanded);
                if ("AndroidManifest.xml".equals(entry.getName())) return fromManifest(data);
                expanded += data.length;
            }
        }
        throw new IOException("APK manifest absent from release prefix");
    }

    static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        for (int count; (count = input.read(buffer)) != -1;) {
            if (count > limit - out.size()) throw new IOException("Update metadata is too large");
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }

    private static ApkVersion fromManifest(byte[] bytes) throws IOException {
        ByteBuffer xml = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        try {
            int header = u16(xml, 2), end = xml.getInt(4);
            if (u16(xml, 0) != 0x0003 || header < 8 || end < header || end > bytes.length) throw badManifest();
            StringPool pool = null;
            String name = null, packageName = null;
            long code = 0, major = 0;
            int minSdk = 1;
            for (int start = header; start < end;) {
                int type = u16(xml, start), size = xml.getInt(start + 4);
                int chunkHeader = u16(xml, start + 2);
                if (chunkHeader < 8 || size < chunkHeader || size > end - start) throw badManifest();
                if (type == 1) pool = new StringPool(xml, start, chunkHeader, size);
                else if (type == 0x0102 && pool != null) {
                    int element = start + chunkHeader;
                    if (chunkHeader < 16 || element + 20 > start + size) throw badManifest();
                    String tag = pool.get(xml.getInt(element + 4));
                    if ("manifest".equals(tag) || "uses-sdk".equals(tag)) {
                        int offset = u16(xml, element + 8), step = u16(xml, element + 10);
                        int count = u16(xml, element + 12);
                        if (offset < 20 || step < 20 || element + offset + count * (long) step > start + size) {
                            throw badManifest();
                        }
                        for (int i = 0; i < count; i++) {
                            int attribute = element + offset + i * step;
                            String key = pool.get(xml.getInt(attribute + 4));
                            int namespace = xml.getInt(attribute), raw = xml.getInt(attribute + 8);
                            int valueType = bytes[attribute + 15] & 255, data = xml.getInt(attribute + 16);
                            if ("manifest".equals(tag) && "package".equals(key) && namespace == -1) {
                                packageName = pool.get(valueType == 3 ? data : raw);
                            } else if (namespace >= 0 && ANDROID_NS.equals(pool.get(namespace))) {
                                if ("manifest".equals(tag) && "versionName".equals(key)) {
                                    name = pool.get(valueType == 3 ? data : raw);
                                } else if ("manifest".equals(tag) && "versionCode".equals(key)) {
                                    if (valueType != 16 && valueType != 17) throw badManifest();
                                    code = Integer.toUnsignedLong(data);
                                } else if ("manifest".equals(tag) && "versionCodeMajor".equals(key)) {
                                    if (valueType != 16 && valueType != 17) throw badManifest();
                                    major = data;
                                } else if ("uses-sdk".equals(tag) && "minSdkVersion".equals(key)) {
                                    if (valueType != 16 && valueType != 17) throw badManifest();
                                    minSdk = data;
                                }
                            }
                        }
                    }
                }
                start += size;
            }
            if (packageName == null || name == null || !name.matches("[A-Za-z0-9][A-Za-z0-9.+_ -]{0,62}")
                    || code == 0 || major < 0 || minSdk < 1) throw badManifest();
            return new ApkVersion(packageName, name, (major << 32) | code, minSdk);
        } catch (IndexOutOfBoundsException | IllegalArgumentException e) {
            throw badManifest();
        }
    }

    private static int u16(ByteBuffer bytes, int position) {
        return Short.toUnsignedInt(bytes.getShort(position));
    }

    private static IOException badManifest() { return new IOException("Invalid update APK manifest"); }

    private static final class StringPool {
        final ByteBuffer xml;
        final int index, count, strings, end;
        final boolean utf8;

        StringPool(ByteBuffer xml, int start, int header, int size) throws IOException {
            if (header < 28) throw badManifest();
            this.xml = xml;
            index = start + header;
            count = xml.getInt(start + 8);
            int stringOffset = xml.getInt(start + 20);
            int styleOffset = xml.getInt(start + 24);
            utf8 = (xml.getInt(start + 16) & 0x100) != 0;
            if (count < 0 || stringOffset < header + count * 4L || stringOffset > size
                    || (styleOffset != 0 && (styleOffset < stringOffset || styleOffset > size))) throw badManifest();
            strings = start + stringOffset;
            end = start + (styleOffset == 0 ? size : styleOffset);
        }

        String get(int id) throws IOException {
            if (id < 0 || id >= count) throw badManifest();
            int offset = xml.getInt(index + id * 4);
            if (offset < 0 || offset >= end - strings) throw badManifest();
            int at = strings + offset;
            int length;
            if (utf8) {
                at += (xml.get(at) & 0x80) == 0 ? 1 : 2;
                length = xml.get(at++) & 255;
                if ((length & 0x80) != 0) length = ((length & 0x7f) << 8) | (xml.get(at++) & 255);
            } else {
                length = u16(xml, at);
                at += 2;
                if ((length & 0x8000) != 0) {
                    length = ((length & 0x7fff) << 16) | u16(xml, at);
                    at += 2;
                }
                if (length > (end - at) / 2) throw badManifest();
                length *= 2;
            }
            if (length < 0 || length > end - at) throw badManifest();
            return new String(xml.array(), at, length, utf8 ? StandardCharsets.UTF_8 : StandardCharsets.UTF_16LE);
        }
    }
}
