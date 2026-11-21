package io.farfrontier.palemirror.internal.frontier.v3;

import net.minecraft.world.level.ChunkPos;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.nio.file.DirectoryStream;
import java.util.Iterator;
import java.util.List;
import java.util.regex.Pattern;

/** Read-only inventory streamed in bounded pages, independent of world size. */
final class FrontierV3SavedEntityColumns {
    private static final Pattern NAME = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");
    private FrontierV3SavedEntityColumns() { }

    static Cursor open(Path directory) throws IOException {
        if (Files.notExists(directory, LinkOption.NOFOLLOW_LINKS)) return new Cursor(null);
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) throw new IOException("entity region path is not a directory");
        return new Cursor(Files.newDirectoryStream(directory, "*.mca"));
    }

    /** Owns one directory handle and at most one 4 KiB region header. Only the
     * current page of occupied columns is retained by the asynchronous census. */
    static final class Cursor implements AutoCloseable {
        private final DirectoryStream<Path> directory;
        private final Iterator<Path> regions;
        private ByteBuffer header;
        private int regionX, regionZ, slot;
        private boolean closed;
        private Cursor(DirectoryStream<Path> directory) {
            this.directory=directory;
            this.regions=directory==null ? java.util.Collections.emptyIterator() : directory.iterator();
        }
        List<ChunkPos> next(int maximum) throws IOException {
            if (closed || maximum<1) throw new IllegalArgumentException("invalid entity inventory cursor read");
            var result=new ArrayList<ChunkPos>(maximum);
            while(result.size()<maximum) {
                if(header==null || slot==1_024) {
                    header=null;
                    if(!regions.hasNext())break;
                    var path=regions.next();
                    var name=NAME.matcher(path.getFileName().toString());
                    if(!name.matches() || !Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS))
                        throw new IOException("invalid entity region file");
                    try {
                        regionX=Integer.parseInt(name.group(1));regionZ=Integer.parseInt(name.group(2));
                    } catch(NumberFormatException invalid) { throw new IOException("invalid entity region coordinates",invalid); }
                    long size=Files.size(path);
                    // Vanilla creates empty region placeholders when reading
                    // previously untouched columns. They contain no locations.
                    if(size==0)continue;
                    if(size<8_192)throw new IOException("truncated entity region header");
                    header=ByteBuffer.allocate(4_096).order(ByteOrder.BIG_ENDIAN);
                    try(var file=FileChannel.open(path,StandardOpenOption.READ)) {
                        while(header.hasRemaining() && file.read(header)>0) { }
                    }
                    if(header.hasRemaining())throw new IOException("short entity region location table");
                    header.flip();slot=0;
                }
                int current=slot++, location=header.getInt();
                int sector=location>>>8, count=location & 255;
                if(sector==0 && count==0)continue;
                if(sector<2 || count==0)throw new IOException("invalid occupied entity column");
                try {
                    result.add(new ChunkPos(Math.addExact(Math.multiplyExact(regionX,32),current & 31),
                            Math.addExact(Math.multiplyExact(regionZ,32),current>>>5)));
                } catch(ArithmeticException invalid) { throw new IOException("entity column coordinates overflow",invalid); }
            }
            return List.copyOf(result);
        }
        @Override public void close() throws IOException {
            if(closed)return;
            closed=true;header=null;
            if(directory!=null)directory.close();
        }
    }
}
