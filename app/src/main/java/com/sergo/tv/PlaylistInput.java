package com.sergo.tv;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

final class PlaylistInput {
    private PlaylistInput() {}
    static Reader open(InputStream source) throws IOException {
        if (source==null) throw new IOException("Empty input");
        BufferedInputStream wire=new BufferedInputStream(source,32768);
        wire.mark(2);
        int first=wire.read(), second=wire.read();
        wire.reset();
        BufferedInputStream bytes=first==0x1f && second==0x8b
            ?new BufferedInputStream(new GZIPInputStream(wire,32768),32768):wire;
        byte[] start=new byte[8192];
        bytes.mark(start.length+1);
        int n=0;
        while (n<start.length) {
            int k=bytes.read(start,n,start.length-n);
            if (k<0) break;
            n+=k;
        }
        bytes.reset();
        Charset encoding=StandardCharsets.UTF_8;
        if (n>=2 && ((start[0]==(byte)0xff && start[1]==(byte)0xfe) ||
                     (start[0]==(byte)0xfe && start[1]==(byte)0xff))) {
            encoding=StandardCharsets.UTF_16;
        } else if (!(n>=3 && start[0]==(byte)0xef && start[1]==(byte)0xbb && start[2]==(byte)0xbf)
            && StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(start,0,n),
                CharBuffer.allocate(start.length),false).isError()) {
            encoding=Charset.forName("windows-1251");
        }
        return new InputStreamReader(bytes,encoding);
    }
}
