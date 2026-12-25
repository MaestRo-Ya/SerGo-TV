package com.sergo.tv;

import java.util.ArrayList;
import java.util.Locale;

final class TvExperience {
    private TvExperience() {}
    static final int MAX_SOURCES=3;
    static final int NORMAL=0, ECONOMY=1, MAXIMUM=2;
    static String channelKey(String name, boolean external, boolean radio) {
        return (radio?"radio:":external?"m3u:":"tv:")+name.trim().toLowerCase(Locale.ROOT);
    }
    static String effectiveSource(String manual, String imported, String builtIn) {
        if (ProviderPlaylist.isHttps(manual)) return manual;
        if (ProviderPlaylist.isHttps(imported)) return imported;
        return ProviderPlaylist.isHttps(builtIn)?builtIn:"";
    }
    static String resolution(int width, int height) {
        return width>0 && height>0 ?width+" × "+height:"";
    }
    static int[] quality(int profile) {
        if (profile==ECONOMY) return new int[]{854,480};
        if (profile==MAXIMUM) return new int[]{Integer.MAX_VALUE,Integer.MAX_VALUE};
        return new int[]{1920,1080};
    }
    static String httpError(int code) {
        switch (code) {
            case 401: return "Ссылка требует авторизации. Обнови плейлист у провайдера (401).";
            case 403: case 451: return "Источник ограничивает доступ к эфиру ("+code+").";
            case 404: case 410: return "Эта ссылка больше не работает ("+code+"). Обнови плейлист.";
            case 429: return "Слишком много запросов к источнику (429). Попробуй позже.";
            default: return code>=500?"У провайдера неполадки ("+code+"). Попробуй позже.":
                "Источник не открыл эфир (HTTP "+code+").";
        }
    }
    static final class Sources {
        private final ArrayList<String> links=new ArrayList<>(MAX_SOURCES);
        private int index=0;
        void add(String link) {
            if (links.size()<MAX_SOURCES && ProviderPlaylist.isHttps(link) && !links.contains(link))
                links.add(link);
        }
        int count() { return links.size(); }
        int number() { return index+1; }
        String current() { return index<links.size()?links.get(index):""; }
        boolean advance() {
            if (index+1>=links.size()) return false;
            index++; return true;
        }
    }
}
