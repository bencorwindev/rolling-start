package io.rollingstart;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;

// Generated short labels: three-letter driver codes and series and pyramid abbreviations.
final class Labels {
    private Labels(){}

    static boolean isDriverCode(String code){
        return code != null && code.matches("[A-Z]{3}");
    }

    static boolean isAbbreviation(String abbreviation){
        return abbreviation != null && abbreviation.matches("[A-Z0-9]{2,6}");
    }

    // Letters only, accents removed, upper case
    static String letters(String text){
        String folded = Normalizer.normalize(text, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return folded.toUpperCase(Locale.ROOT).replaceAll("[^A-Z ]", "");
    }

    // The surname's first three letters; if taken, its first two plus a later letter,
    // then its first letter plus two later letters, then letters from the whole name,
    // then any free code
    static String driverCode(String name, Set<String> taken){
        String[] words = letters(name).trim().split(" +");
        String surname = words[words.length - 1];
        String all = String.join("", words);
        String base = (surname + all + "XXX");
        String first = base.substring(0, 3);
        if(!taken.contains(first))
            return first;
        String pool = surname.length() >= 2 ? surname : base;
        for(int i = 2; i < pool.length(); i++){
            String code = pool.substring(0, 2) + pool.charAt(i);
            if(!taken.contains(code))
                return code;
        }
        for(int i = 1; i < pool.length(); i++)
            for(int j = i + 1; j < pool.length(); j++){
                String code = "" + pool.charAt(0) + pool.charAt(i) + pool.charAt(j);
                if(!taken.contains(code))
                    return code;
            }
        for(int i = 0; i < all.length(); i++)
            for(int j = i + 1; j < all.length(); j++)
                for(int k = j + 1; k < all.length(); k++){
                    String code = "" + all.charAt(i) + all.charAt(j) + all.charAt(k);
                    if(!taken.contains(code))
                        return code;
                }
        for(char a = 'A'; a <= 'Z'; a++)
            for(char b = 'A'; b <= 'Z'; b++)
                for(char c = 'A'; c <= 'Z'; c++){
                    String code = "" + a + b + c;
                    if(!taken.contains(code))
                        return code;
                }
        throw new IllegalStateException("Every three-letter code is in use");
    }

    // Initials of a name of two or more words (up to six), else the first three letters;
    // a number is added if that's taken
    static String abbreviation(String name, Set<String> taken){
        String[] words = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toUpperCase(Locale.ROOT)
            .replaceAll("[^A-Z0-9 ]", " ").trim().split(" +");
        StringBuilder base = new StringBuilder();
        if(words.length >= 2)
            for(String word : words)
                if(!word.isEmpty() && base.length() < 6)
                    base.append(word.charAt(0));
        if(base.length() < 2){
            base = new StringBuilder(String.join("", words));
            if(base.length() > 3)
                base.setLength(3);
            while(base.length() < 2)
                base.append('X');
        }
        String candidate = base.toString();
        for(int n = 2; taken.contains(candidate); n++){
            String suffix = Integer.toString(n);
            candidate = base.substring(0, Math.min(base.length(), 6 - suffix.length())) + suffix;
        }
        return candidate;
    }
}
