package io.rollingstart.engine;

import io.rollingstart.DiceRoller;
import io.rollingstart.Nationality;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

// Generates driver names from per-country pools bundled with the game
// (names/<ISO code>.txt, built from Wikidata by tools/names). Each pool has
// [male], [female] and [surname] sections of "Name<TAB>weight" lines; common
// names are picked more often. A full name matching a real racing driver
// (names/blocklist.txt) is rolled again.
public final class NameGenerator {
    static final int MAX_ATTEMPTS = 100;

    private final Map<Nationality, Pool> pools = new EnumMap<>(Nationality.class);
    private final Set<String> blocklist;

    public NameGenerator(){
        blocklist = loadBlocklist();
    }

    public String name(Nationality nationality, boolean female, DiceRoller dice){
        Pool pool = pool(nationality);
        List<Entry> firstNames = female ? pool.female : pool.male;
        for(int attempt = 0; attempt < MAX_ATTEMPTS; attempt++){
            String name = pickName(firstNames, dice) + " " + pickName(pool.surnames, dice);
            if(!isBlocked(name))
                return name;
        }
        throw new IllegalStateException("Could not generate an unused " + nationality.getDisplayName() + " name");
    }

    // 2.0: someone from a family, with another first name than `unlike` (a full name, or null)
    public String relative(String surname, Nationality nationality, boolean female, String unlike, DiceRoller dice){
        Pool pool = pool(nationality);
        String name = null;
        for(int attempt = 0; attempt < MAX_ATTEMPTS; attempt++){
            name = pickName(female ? pool.female : pool.male, dice) + " " + surname;
            if(!isBlocked(name) && !name.equalsIgnoreCase(unlike))
                return name;
        }
        return name;
    }

    // The family an organization is named after: the Smith in Smith Motorsport, or the second word
    // of John Smith Racing
    public Optional<String> familyIn(String organization, Nationality nationality){
        String[] words = organization.strip().split("\\s+");
        Pool pool = pool(nationality);
        boolean fullName = words.length > 2 && java.util.stream.Stream.concat(pool.male.stream(), pool.female.stream()).anyMatch(e -> e.name().equals(words[0]));
        return Optional.of(words[fullName ? 1 : 0]).filter(w -> isSurname(w, nationality));
    }

    public boolean isSurname(String word, Nationality nationality){
        return pool(nationality).surnames.stream().anyMatch(e -> e.name().equals(word));
    }

    // The family name in a full name: the longest ending this country's list has, else the last
    // word with any small ones before it ("van der Berg"); "Jr." and the like left out
    public String surnameOf(String fullName, Nationality nationality){
        List<String> words = new ArrayList<>(List.of(fullName.strip().split("\\s+")));
        while(words.size() > 2 && words.get(words.size() - 1).matches("(?i)(jr|sr)\\.?|[IVX]+"))
            words.remove(words.size() - 1);
        for(int from = 1; from < words.size(); from++){
            String ending = String.join(" ", words.subList(from, words.size()));
            if(isSurname(ending, nationality))
                return ending;
        }
        int from = words.size() - 1;
        while(from > 1 && Character.isLowerCase(words.get(from - 1).charAt(0)))
            from--;
        return String.join(" ", words.subList(from, words.size()));
    }

    public boolean isBlocked(String fullName){
        return blocklist.contains(fullName.toLowerCase(Locale.ROOT));
    }

    // First names times surnames for one gender, the pool's number of distinct full names
    public long combinations(Nationality nationality, boolean female){
        Pool pool = pool(nationality);
        return (long) (female ? pool.female : pool.male).size() * pool.surnames.size();
    }

    private record Entry(String name, int weight){}

    private static final class Pool {
        final List<Entry> male = new ArrayList<>();
        final List<Entry> female = new ArrayList<>();
        final List<Entry> surnames = new ArrayList<>();
    }

    private static String pickName(List<Entry> entries, DiceRoller dice){
        return entries.get(Weighted.pick(dice, entries.stream().map(Entry::weight).toList())).name();
    }

    private synchronized Pool pool(Nationality nationality){
        if(nationality == null)
            throw new IllegalArgumentException("Nationality must not be null");
        return pools.computeIfAbsent(nationality, NameGenerator::loadPool);
    }

    private static Pool loadPool(Nationality nationality){
        String path = "names/" + nationality.name() + ".txt";
        Pool pool = new Pool();
        List<Entry> section = null;
        try(BufferedReader reader = open(path)){
            String line;
            while((line = reader.readLine()) != null){
                if(line.isBlank() || line.startsWith("#"))
                    continue;
                switch(line.trim()){
                    case "[male]" -> section = pool.male;
                    case "[female]" -> section = pool.female;
                    case "[surname]" -> section = pool.surnames;
                    default -> {
                        if(section == null)
                            throw new IllegalStateException(path + ": name before any section");
                        String[] parts = line.split("\t");
                        section.add(new Entry(parts[0], parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 1));
                    }
                }
            }
        }
        catch(IOException e){
            throw new UncheckedIOException(e);
        }
        if(pool.male.isEmpty() || pool.female.isEmpty() || pool.surnames.isEmpty())
            throw new IllegalStateException(path + " needs male, female and surname names");
        return pool;
    }

    private static Set<String> loadBlocklist(){
        Set<String> names = new HashSet<>();
        try(BufferedReader reader = open("names/blocklist.txt")){
            String line;
            while((line = reader.readLine()) != null)
                if(!line.isBlank() && !line.startsWith("#"))
                    names.add(line.trim().toLowerCase(Locale.ROOT));
        }
        catch(IOException e){
            throw new UncheckedIOException(e);
        }
        return names;
    }

    private static BufferedReader open(String path){
        InputStream in = NameGenerator.class.getClassLoader().getResourceAsStream(path);
        if(in == null)
            throw new IllegalStateException("Missing name file " + path);
        return new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
    }
}
