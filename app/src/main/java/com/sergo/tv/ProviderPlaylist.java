package com.sergo.tv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class ProviderPlaylist {
    static final int MAX_EXTRA = 5000;
    private static final int MAX_CHARS = 16_000_000;
    private ProviderPlaylist() {}

    static final class Result {
        final Map<String,String> known = new LinkedHashMap<>();
        final Map<String,String> extra = new LinkedHashMap<>();
        int skipped, http, capped;
        boolean hls, html, header;
        boolean fileLimit;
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
    static Result read(Reader source, Map<String,String> builtins) throws IOException {
        Result result = new Result();
        BufferedReader br = new BufferedReader(source);
        String name = null;
        int remaining = MAX_CHARS;
        while (remaining > 0) {
            String line = br.readLine();
            if (line == null) break;
            remaining -= line.length()+1;
            if (remaining <= 0) { result.fileLimit = true; break; }
            line = line.trim();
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
                String k = key(name);
                String known = channel(name);
                if (known == null) known = builtins.get(k);
                if (known != null) {
                    result.known.putIfAbsent(known,line);
                }
                // Catalogue matches also belong in the playlist tab. Preserve distinct imported
                // variants (HD/SD etc.), but suppress exact duplicate channel/source pairs.
                if (!k.isEmpty()) {
                    String entry = name.toUpperCase(Locale.ROOT) + "\n" + line;
                    if (result.extra.size() >= MAX_EXTRA) result.capped++;
                    else result.extra.putIfAbsent(entry,name+"\n"+line);
                }
                name = null;
            }
        }
        if (result.hls || result.html) { result.known.clear(); result.extra.clear(); }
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
