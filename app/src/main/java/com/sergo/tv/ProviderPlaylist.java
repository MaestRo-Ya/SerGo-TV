package com.sergo.tv;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class ProviderPlaylist {
    static final int MAX_ENTRIES = 50_000;
    private static final int MAX_LINE = 16_384;
    private ProviderPlaylist() {}

    static final class Result {
        final Map<String,String> known = new LinkedHashMap<>();
        int entries, skipped, http, capped;
        boolean hls, html, header;
    }
    static boolean isHttps(String url) {
        if (url == null || url.length() > 4096) return false;
        try {
            URI u = URI.create(url);
            return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null
                    && u.getRawUserInfo() == null && u.getRawFragment() == null;
        } catch (IllegalArgumentException e) { return false; }
    }
    static String key(String name) {
        return name.trim().toUpperCase(Locale.ROOT).replace('Ё','Е')
                .replaceAll("\\b(?:HD|FHD|UHD|SD|4K|1080P|720P|576P)\\b", " ")
                .replaceAll("[^\\p{L}0-9]+", " ").trim().replaceAll(" +", " ");
    }
    private static String tidy(String s) {
        s = s.replaceAll("[\\p{Cntrl}\\u200E\\u200F\\u202A-\\u202E\\u2066-\\u2069]", "").trim();
        return s.length() > 88 ? s.substring(0,88) : s;
    }
    interface Sink {
        boolean add(String name, String url) throws IOException;
    }
    private static final class Lines {
        final Reader source;
        final char[] page = new char[16384];
        final StringBuilder line = new StringBuilder();
        int pos, end;
        boolean oversized, skipLf;
        Lines(Reader source) { this.source=source; }
        String next() throws IOException {
            line.setLength(0); oversized=false;
            for (;;) {
                if (pos>=end) {
                    end=source.read(page); pos=0;
                    if (end<0) return line.length()==0&&!oversized?null:line.toString();
                    if (end==0) continue;
                }
                char c=page[pos++];
                if (skipLf) { skipLf=false; if (c=='\n') continue; }
                if (c=='\r'||c=='\n') { skipLf=c=='\r'; return line.toString(); }
                if (line.length()<MAX_LINE) line.append(c); else oversized=true;
            }
        }
    }
    static Result read(Reader source, Map<String,String> builtins, Sink sink) throws IOException {
        return read(source,builtins,sink,MAX_ENTRIES);
    }
    static Result read(Reader source, Map<String,String> builtins, Sink sink, int limit) throws IOException {
        Result result = new Result();
        Lines lines=new Lines(source);
        String name = null, line;
        while ((line=lines.next())!=null) {
            if (lines.oversized) { result.skipped++; name=null; continue; }
            line=line.trim();
            if (line.startsWith("\uFEFF")) line = line.substring(1).trim();
            if (line.regionMatches(true,0,"#EXTM3U",0,7)) result.header = true;
            if (line.startsWith("#EXT-X-TARGETDURATION:") || line.startsWith("#EXT-X-STREAM-INF:") ||
                    line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) result.hls = true;
            if (line.regionMatches(true,0,"<!doctype html",0,14) ||
                    line.regionMatches(true,0,"<html",0,5)) result.html = true;
            if (line.regionMatches(true,0,"#EXTINF:",0,8)) {
                name = tidy(displayName(line));
                if (name.isEmpty() && !result.hls) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)(?:^|\\s)tvg-name=\"([^\"]+)\"").matcher(line);
                    if (m.find()) name = tidy(m.group(1));
                }
            } else if (!line.isEmpty() && !line.startsWith("#")) {
                if (name == null || name.isEmpty()) { name = null; continue; }
                if (!isHttps(line)) {
                    if (line.regionMatches(true,0,"http://",0,7)) result.http++;
                    else result.skipped++;
                    name = null; continue;
                }
                URI u = URI.create(line);
                String path = u.getPath() == null ? "" : u.getPath().toLowerCase(Locale.ROOT);
                // Do not carry links to websites or known non-live catalogue paths.
                if (path.matches(".*\\.(?:html?|m3u|json|mp4|mkv|avi|mov|jpg|png)$")
                        || path.matches(".*/(?:movie|series|vod)/.*")) {
                    result.skipped++; name = null; continue;
                }
                if (result.entries>=limit) { result.capped++; name=null; continue; }
                if (sink.add(name,line)) result.entries++;
                String known = channel(name);
                if (known == null) known = builtins.get(key(name));
                if (known != null) result.known.putIfAbsent(known,line);
                name = null;
            }
        }
        if (result.hls || result.html) { result.known.clear(); result.entries=0; }
        return result;
    }
    private static String displayName(String s) {
        boolean quoted = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') quoted = !quoted;
            else if (c == ',' && !quoted) return s.substring(i+1).trim();
        }
        return "";
    }

    static String channel(String label) {
        switch (key(label)) {
            case "СТС": case "CTC": case "STS":
            case "СТС I": case "СТС INTERNATIONAL": case "CTC INTERNATIONAL": case "STS INTERNATIONAL":
                return "СТС";
            case "ТНТ": case "TNT": case "ТНТ INTERNATIONAL": case "TNT INTERNATIONAL":
                return "ТНТ";
            case "ТВ3": case "ТВ 3": case "TV3": case "TV 3":
                return "ТВ-3";
            case "РЕН ТВ": case "РЕНТВ": case "РЕН": case "REN TV": case "RENTV":
            case "REN TV INTERNATIONAL": case "РЕН ТВ INTERNATIONAL":
                return "РЕН ТВ";
            case "TV1000 ACTION": case "TV 1000 ACTION": case "VIJU TV1000 ACTION":
                return "viju TV1000 action";
            case "TV1000 РУССКОЕ": case "TV1000 РУССКОЕ КИНО": case "TV 1000 РУССКОЕ КИНО":
            case "VIJU TV1000 РУССКОЕ": case "VIJU TV1000 РУССКОЕ КИНО":
                return "viju TV1000 русское";
            case "TV1000 НОВЕЛЛА": case "TV 1000 НОВЕЛЛА": case "VIJU TV1000 НОВЕЛЛА":
                return "viju TV1000 новелла";
            case "TV1000 ROMANTICA": case "TV 1000 ROMANTICA": case "VIJU TV1000 ROMANTICA":
                return "viju TV1000 romantica";
            case "TV1000": case "TV 1000": case "VIJU TV1000":
                return "viju TV1000";
            default: return null;
        }
    }
}
