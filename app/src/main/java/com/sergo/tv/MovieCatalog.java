package com.sergo.tv;
import java.net.URI;
import java.util.Locale;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

final class MovieCatalog {
    static final Set<String> HOSTS=new HashSet<>(Arrays.asList(
        "mosfilm.ru","www.mosfilm.ru","cinema.mosfilm.ru","ntv.ru","www.ntv.ru",
        "smotrim.ru","www.smotrim.ru","rutube.ru","www.rutube.ru"));
    static boolean allowed(String url) {
        try {
            URI u=new URI(url);
            return "https".equalsIgnoreCase(u.getScheme()) && u.getHost()!=null
                && u.getUserInfo()==null && (u.getPort()==-1 || u.getPort()==443)
                && HOSTS.contains(u.getHost().toLowerCase(Locale.ROOT));
        } catch(Exception e) { return false; }
    }
    static String normalize(String s) {
        return s.toLowerCase(Locale.ROOT).replace('ё','е')
          .replaceAll("[^\\p{L}\\p{N}]+"," ").trim();
    }
    static boolean matches(String title, String year, String genre, String provider, String query) {
        String text=normalize(title+" "+year+" "+genre+" "+provider);
        for(String token:normalize(query).split(" ")) if(!text.contains(token)) return false;
        return true;
    }
}
