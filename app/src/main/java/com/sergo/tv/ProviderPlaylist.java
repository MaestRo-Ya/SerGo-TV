package com.sergo.tv;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

final class ProviderPlaylist {
    private ProviderPlaylist() {}

    static Map<String,String> read(Reader source) throws IOException {
        Map<String,String> found = new LinkedHashMap<>();
        BufferedReader br = new BufferedReader(source);
        String current = null;
        int remaining = 3_000_000;
        while (remaining > 0) {
            String line = br.readLine();
            if (line == null) break;
            remaining -= line.length()+1;
            if (remaining <= 0) break;
            line = line.trim();
            if (line.startsWith("#EXTINF:")) {
                current = channel(displayName(line));
            } else if (!line.isEmpty() && !line.startsWith("#")) {
                if (current != null && line.length() <= 4096 &&
                        MainActivity.type(line) != null && !found.containsKey(current))
                    found.put(current, line);
                current = null;
            }
        }
        return found;
    }

    private static String displayName(String s) {
        boolean quoted = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"') quoted = !quoted;
            else if (ch == ',' && !quoted) return s.substring(i + 1).trim();
        }
        return "";
    }

    static String channel(String label) {
        String s = label.toUpperCase(Locale.ROOT).replace('Ё','Е')
                .replaceAll("\\b(?:HD|FHD|UHD|SD|4K|1080P|720P|576P)\\b", " ")
                .replaceAll("[^\\p{L}0-9]+", " ").trim().replaceAll(" +", " ");
        switch (s) {
            case "СТС": case "CTC": case "STS":
            case "СТС I": case "СТС INTERNATIONAL": case "CTC INTERNATIONAL": case "STS INTERNATIONAL":
                return "СТС";
            case "ТНТ": case "TNT": case "ТНТ INTERNATIONAL": case "TNT INTERNATIONAL":
                return "ТНТ";
            case "ТВ3": case "ТВ 3": case "TV3": case "TV 3":
                return "ТВ-3";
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
            default:
                return null;
        }
    }
}
