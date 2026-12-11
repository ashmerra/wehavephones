package com.wehavephones.mobile;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

/**
 * Rewrites a PE executable so that each section starts on a 4 KiB file
 * boundary. The runtime's Wine maps an image listed in
 * {@code WINE_IMAGE_FILE_MAP} from its file, which lets every process share
 * its pages, but only when the sections are page-aligned in the file.
 * Electron's executables use the usual 512-byte file alignment, so without
 * this each of their processes reads its own copy (about 235 MB for
 * CurseForge). Section contents and virtual layout are unchanged. The
 * Authenticode signature, which covers the old layout, is dropped. Kept free
 * of Android classes for the host self-test.
 */
public final class PeImageAligner {
    public static final int PAGE = 0x1000;
    private static final int MAX_HEADER = 64 * 1024;
    private static final int DIR_SECURITY = 4;
    private static final int DIR_DEBUG = 6;

    private PeImageAligner() {}

    /** Parsed layout of a PE file's headers. */
    static final class Layout {
        int sectionTable;
        int sectionCount;
        int headerSize;
        int dataDirectories;
        int directoryCount;
        int[] rawPointer;
        int[] rawSize;
        int[] virtualAddress;
        int[] virtualSize;
    }

    /** True when every section with file data starts on a page boundary. */
    public static boolean isAligned(File exe) throws IOException {
        try (RandomAccessFile file = new RandomAccessFile(exe, "r")) {
            ByteBuffer header = readHeader(file);
            Layout layout = parse(header, file.length());
            if (layout == null) throw new IOException("not a supported PE file");
            return aligned(layout);
        }
    }

    static boolean aligned(Layout layout) {
        for (int i = 0; i < layout.sectionCount; i++) {
            if (layout.rawSize[i] != 0 && layout.rawPointer[i] % PAGE != 0) return false;
        }
        return true;
    }

    /**
     * Aligns {@code exe} in place through a temporary file next to it. Returns
     * false, leaving the file unchanged, when it is already aligned.
     */
    public static boolean align(File exe) throws IOException {
        File temp = new File(exe.getPath() + ".wehavephones-align");
        boolean changed;
        try (RandomAccessFile in = new RandomAccessFile(exe, "r")) {
            ByteBuffer header = readHeader(in);
            long length = in.length();
            Layout layout = parse(header, length);
            if (layout == null) throw new IOException("not a supported PE file");
            if (aligned(layout)) return false;
            long[] newPointer = plan(layout, header, length);
            if (newPointer == null) throw new IOException("unexpected data outside the sections");
            changed = true;
            rewriteHeader(header, layout, newPointer);
            try (RandomAccessFile out = new RandomAccessFile(temp, "rw")) {
                out.setLength(0);
                FileChannel source = in.getChannel();
                FileChannel target = out.getChannel();
                header.position(0).limit(layout.headerSize);
                target.write(header, 0);
                for (int i = 0; i < layout.sectionCount; i++) {
                    if (layout.rawSize[i] == 0) continue;
                    long done = 0;
                    while (done < layout.rawSize[i]) {
                        long sent = source.transferTo(layout.rawPointer[i] + done, layout.rawSize[i] - done,
                                target.position(newPointer[i] + done));
                        if (sent <= 0) throw new IOException("short copy");
                        done += sent;
                    }
                }
                fixDebugDirectory(target, header, layout, newPointer);
                long end = target.size();
                out.setLength((end + PAGE - 1) / PAGE * PAGE);
                target.force(true);
            }
        }
        catch (IOException e) {
            temp.delete();
            throw e;
        }
        if (changed && !temp.renameTo(exe)) {
            temp.delete();
            throw new IOException("could not replace " + exe.getName());
        }
        return changed;
    }

    private static ByteBuffer readHeader(RandomAccessFile file) throws IOException {
        int size = (int)Math.min(MAX_HEADER, file.length());
        byte[] bytes = new byte[size];
        file.seek(0);
        file.readFully(bytes);
        return ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
    }

    static Layout parse(ByteBuffer b, long fileLength) {
        if (b.limit() < 0x40 || b.getShort(0) != 0x5a4d) return null;
        int nt = b.getInt(0x3c);
        if (nt < 0 || nt + 24 > b.limit() || b.getInt(nt) != 0x00004550) return null;
        int count = b.getShort(nt + 6) & 0xffff;
        int optionalSize = b.getShort(nt + 20) & 0xffff;
        int optional = nt + 24;
        if (optional + optionalSize > b.limit()) return null;
        int magic = b.getShort(optional) & 0xffff;
        int directories;
        if (magic == 0x20b) directories = optional + 112;
        else if (magic == 0x10b) directories = optional + 96;
        else return null;
        Layout layout = new Layout();
        layout.directoryCount = b.getInt(directories - 4);
        if (layout.directoryCount < 0 || directories + 8L * layout.directoryCount > optional + optionalSize) return null;
        layout.dataDirectories = directories;
        layout.headerSize = b.getInt(optional + 60);
        layout.sectionTable = optional + optionalSize;
        layout.sectionCount = count;
        if (count == 0 || count > 96 || layout.sectionTable + 40L * count > layout.headerSize
                || layout.headerSize > b.limit()) {
            return null;
        }
        layout.rawPointer = new int[count];
        layout.rawSize = new int[count];
        layout.virtualAddress = new int[count];
        layout.virtualSize = new int[count];
        for (int i = 0; i < count; i++) {
            int entry = layout.sectionTable + 40 * i;
            layout.virtualSize[i] = b.getInt(entry + 8);
            layout.virtualAddress[i] = b.getInt(entry + 12);
            layout.rawSize[i] = b.getInt(entry + 16);
            layout.rawPointer[i] = b.getInt(entry + 20);
            if (layout.rawSize[i] < 0 || layout.rawPointer[i] < 0
                    || (layout.rawSize[i] != 0 && (layout.rawPointer[i] < layout.headerSize
                    || (long)layout.rawPointer[i] + layout.rawSize[i] > fileLength))) {
                return null;
            }
        }
        return layout;
    }

    /**
     * New file offsets for the sections, or null when the file holds data the
     * rewrite would lose: overlapping or out-of-order sections, or trailing
     * data other than the signature.
     */
    static long[] plan(Layout layout, ByteBuffer header, long fileLength) {
        long[] pointer = new long[layout.sectionCount];
        long next = (layout.headerSize + PAGE - 1L) / PAGE * PAGE;
        long previousEnd = layout.headerSize;
        for (int i = 0; i < layout.sectionCount; i++) {
            if (layout.rawSize[i] == 0) continue;
            if (layout.rawPointer[i] < previousEnd) return null;
            previousEnd = (long)layout.rawPointer[i] + layout.rawSize[i];
            pointer[i] = next;
            next = (next + layout.rawSize[i] + PAGE - 1) / PAGE * PAGE;
        }
        if (next > Integer.MAX_VALUE) return null;
        long trailing = fileLength - previousEnd;
        if (trailing > 0) {
            long certificates = layout.directoryCount > DIR_SECURITY
                    ? header.getInt(layout.dataDirectories + 8 * DIR_SECURITY) & 0xffffffffL : 0;
            long certificateSize = layout.directoryCount > DIR_SECURITY
                    ? header.getInt(layout.dataDirectories + 8 * DIR_SECURITY + 4) & 0xffffffffL : 0;
            // Only the signature (8-byte aligned after the last section) may follow.
            if (certificates < previousEnd || certificates - previousEnd >= 8
                    || certificates + certificateSize != fileLength) {
                return null;
            }
        }
        return pointer;
    }

    private static void rewriteHeader(ByteBuffer b, Layout layout, long[] pointer) {
        for (int i = 0; i < layout.sectionCount; i++) {
            if (layout.rawSize[i] == 0) continue;
            b.putInt(layout.sectionTable + 40 * i + 20, (int)pointer[i]);
        }
        if (layout.directoryCount > DIR_SECURITY) {
            b.putLong(layout.dataDirectories + 8 * DIR_SECURITY, 0L);
        }
    }

    /**
     * Debug directory entries store the file offset of their data. The
     * directory lives inside a section, so it is fixed in the new file.
     */
    private static void fixDebugDirectory(FileChannel target, ByteBuffer header, Layout layout, long[] pointer)
            throws IOException {
        if (layout.directoryCount <= DIR_DEBUG) return;
        int rva = header.getInt(layout.dataDirectories + 8 * DIR_DEBUG);
        int size = header.getInt(layout.dataDirectories + 8 * DIR_DEBUG + 4);
        if (rva == 0 || size <= 0 || size % 28 != 0 || size > 28 * 64) return;
        long at = -1;
        for (int i = 0; i < layout.sectionCount; i++) {
            if (layout.rawSize[i] != 0 && rva >= layout.virtualAddress[i]
                    && (long)rva + size <= (long)layout.virtualAddress[i] + layout.rawSize[i]) {
                at = pointer[i] + (rva - layout.virtualAddress[i]);
            }
        }
        if (at < 0) return;
        ByteBuffer entries = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
        if (target.read(entries, at) != size) return;
        for (int entry = 0; entry < size; entry += 28) {
            long old = entries.getInt(entry + 24) & 0xffffffffL;
            entries.putInt(entry + 24, (int)newOffset(layout, pointer, old));
        }
        entries.position(0);
        target.write(entries, at);
    }

    /** Where a file offset inside a section moved to, or 0 when it is in no section. */
    static long newOffset(Layout layout, long[] pointer, long old) {
        for (int i = 0; i < layout.sectionCount; i++) {
            if (layout.rawSize[i] != 0 && old >= layout.rawPointer[i]
                    && old < (long)layout.rawPointer[i] + layout.rawSize[i]) {
                return pointer[i] + (old - layout.rawPointer[i]);
            }
        }
        return 0;
    }
}
